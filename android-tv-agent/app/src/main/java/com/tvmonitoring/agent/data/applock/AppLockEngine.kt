package com.tvmonitoring.agent.data.applock

import com.tvmonitoring.agent.data.parent.AppPolicy
import com.tvmonitoring.agent.data.parent.ParentResult
import com.tvmonitoring.agent.data.parent.PolicyType
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal data class PolicyKey(val packageName: String, val revision: Long, val createdAt: Long,
    val generation: Long = 0, val remoteId: Long? = null)

internal val AppPolicy.lockKey: PolicyKey
    get() = PolicyKey(packageName, revision, createdAt, pairingGeneration, backendPolicyId)

internal data class UnlockGrant(val key: PolicyKey, val expiresAt: Long) {
    fun covers(policy: AppPolicy, now: Long): Boolean = key == policy.lockKey && now < expiresAt
}

internal enum class RestrictionReason(val label: String) {
    DailyLimit("Daily Time Limit"), AlwaysRestricted("Always Restricted")
}

internal sealed interface LockDecision {
    data object Allowed : LockDecision
    data object Unavailable : LockDecision
    data class TemporarilyAllowed(val grant: UnlockGrant) : LockDecision
    data class Warning(val key: PolicyKey, val day: LocalDate, val minutes: Int, val remaining: Long) : LockDecision
    data class Restricted(
        val key: PolicyKey,
        val reason: RestrictionReason,
        val limit: Long? = null,
        val recorded: Long? = null,
    ) : LockDecision
}

internal data class EnforcementInput(
    val packageName: String?,
    val policy: AppPolicy?,
    val protected: Boolean,
    val connected: Boolean,
    val monitoring: Boolean,
    val usageAccess: Boolean,
    val day: LocalDate,
    val recordedDay: LocalDate?,
    val recorded: Long?,
    val grant: UnlockGrant?,
    val elapsed: Long,
)

internal fun evaluateAppLock(input: EnforcementInput): LockDecision {
    val policy = input.policy ?: return LockDecision.Allowed
    if (!policy.isEnabled || input.protected || input.packageName != policy.packageName) return LockDecision.Allowed
    if (!input.connected) return LockDecision.Unavailable
    val key = policy.lockKey
    val grant = input.grant?.takeIf { it.covers(policy, input.elapsed) }
    if (policy.policyType == PolicyType.ALWAYS_RESTRICTED.name) {
        return grant?.let { LockDecision.TemporarilyAllowed(it) }
            ?: LockDecision.Restricted(key, RestrictionReason.AlwaysRestricted)
    }
    val limit = policy.dailyLimitMillis ?: return LockDecision.Unavailable
    if (policy.policyType != PolicyType.DAILY_TIME_LIMIT.name || limit !in 60_000L..86_400_000L ||
        !input.monitoring || !input.usageAccess || input.recordedDay != input.day) return LockDecision.Unavailable
    if (grant != null) return LockDecision.TemporarilyAllowed(grant)
    val recorded = input.recorded ?: return LockDecision.Allowed
    if (recorded < 0L) return LockDecision.Unavailable
    val remaining = limit - recorded
    if (remaining <= 0) return LockDecision.Restricted(key, RestrictionReason.DailyLimit, limit, recorded)
    val minutes = when {
        remaining <= 60_000 -> 1
        remaining <= 300_000 -> 5
        else -> return LockDecision.Allowed
    }
    return LockDecision.Warning(key, input.day, minutes, remaining)
}

internal enum class AccessibilityAccess(val label: String) {
    NotEnabled("Not Enabled"), Disconnected("Enabled but Disconnected"),
    Connected("Connected"), Unavailable("Unavailable")
}

internal enum class EnforcementEventType(val label: String) {
    Warning("Warning issued"), Detected("Restriction detected"), Attempted("Enforcement attempted"),
    Displayed("Lock UI displayed"), Failed("Enforcement unavailable"),
    Granted("Parent unlock granted"), Expired("Temporary unlock expired")
}

internal data class EnforcementEvent(val type: EnforcementEventType, val packageName: String, val at: Long, val detail: String)
internal data class AppLockState(
    val connected: Boolean = false,
    val policies: List<AppPolicy>? = null,
    val recordedAvailable: Boolean = false,
    val grants: Map<String, UnlockGrant> = emptyMap(),
    val history: List<EnforcementEvent> = emptyList(),
)

internal class AppLockStore {
    private data class WarningKey(val key: PolicyKey, val day: LocalDate, val minutes: Int)
    private val warned = LinkedHashSet<WarningKey>()
    private val mutableState = MutableStateFlow(AppLockState())
    val state = mutableState.asStateFlow()

    fun update(transform: (AppLockState) -> AppLockState) = mutableState.update(transform)

    // All enforcement calls are serialized by the service on the main dispatcher.
    fun rememberWarning(warning: LockDecision.Warning): Boolean {
        val added = warned.add(WarningKey(warning.key, warning.day, warning.minutes))
        if (warning.minutes == 1) warned.add(WarningKey(warning.key, warning.day, 5))
        while (warned.size > 2048) warned.remove(warned.first())
        return added
    }

    fun log(type: EnforcementEventType, packageName: String, detail: String) {
        val event = EnforcementEvent(type, packageName, System.currentTimeMillis(), detail)
        update { it.copy(history = (listOf(event) + it.history).take(60)) }
    }
}

internal data class UnlockChallenge(val key: PolicyKey, val generation: Long, val expiresAt: Long) {
    fun isCurrent(active: UnlockChallenge?, current: PolicyKey?, now: Long): Boolean =
        this == active && key == current && now < expiresAt

    fun accepts(result: ParentResult, active: UnlockChallenge?, current: PolicyKey?, now: Long): Boolean =
        result == ParentResult.Success && isCurrent(active, current, now)
}

internal class RestrictionEpisode {
    private var attempted: PolicyKey? = null

    fun start(key: PolicyKey): Boolean {
        if (attempted == key) return false
        attempted = key
        return true
    }

    fun reset() { attempted = null }
}

package com.tvmonitoring.agent.data.parent

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.room.withTransaction
import com.tvmonitoring.agent.data.applock.PolicyKey
import com.tvmonitoring.agent.data.applock.lockKey
import com.tvmonitoring.agent.data.model.MonitoringStatus
import com.tvmonitoring.agent.data.model.MonitoringUiState
import com.tvmonitoring.agent.data.model.UsageAccessStatus
import com.tvmonitoring.agent.data.statistics.DailyAppUsage
import com.tvmonitoring.agent.data.statistics.UsageStatisticsDatabase
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

internal data class PolicySnapshot(
    val day: String, val policies: List<AppPolicy>, val recorded: Map<String, DailyAppUsage>,
    val sources: List<AppPolicy> = policies,
)
internal sealed interface PolicyState {
    data object Loading : PolicyState
    data object Error : PolicyState
    data class Ready(val snapshot: PolicySnapshot, val violations: Int) : PolicyState
}

@OptIn(ExperimentalCoroutinesApi::class)
internal class PolicyRepository(
    private val context: Context,
    private val database: () -> UsageStatisticsDatabase,
    private val session: ParentSession,
) {
    private val refreshes = MutableStateFlow(0L)
    private val day = MutableStateFlow(LocalDate.now().toString())
    private val snapshots: Flow<PolicySnapshot?> = combine(day, refreshes) { date, _ -> date }
        .flatMapLatest { date ->
            flow<PolicySnapshot?> {
                val db = database()
                emitAll(combine(db.policies().observeSources(), db.usage().observe(date, date)) { policies, rows ->
                    PolicySnapshot(date, effectivePolicies(policies), rows.associateBy { it.packageName }, policies)
                })
            }.catch { emit(null) }
        }.flowOn(Dispatchers.IO)

    val state: Flow<PolicyState> = snapshots.flatMapLatest { snapshot ->
        if (snapshot == null) kotlinx.coroutines.flow.flowOf(PolicyState.Error)
        else flow<PolicyState> {
            emitAll(database().policies().violationCount(snapshot.day).let { violations ->
                combine(violations, kotlinx.coroutines.flow.flowOf(snapshot)) { count, value ->
                    PolicyState.Ready(value, count)
                }
            })
        }.catch { emit(PolicyState.Error) }
    }.flowOn(Dispatchers.IO)

    fun updateDay() { day.value = LocalDate.now().toString() }
    fun protectedApps() = protectedPackages(context)
    fun refresh() { updateDay(); refreshes.update { it + 1 } }

    val enforcementPolicies: Flow<List<AppPolicy>?> = refreshes.flatMapLatest {
        flow<List<AppPolicy>?> { emitAll(database().policies().observe()) }.catch { emit(null) }
    }.flowOn(Dispatchers.IO)

    val enforcementUsage: Flow<Pair<LocalDate, Map<String, Long>>?> = combine(day, refreshes) { date, _ -> date }
        .flatMapLatest { date ->
            flow<Pair<LocalDate, Map<String, Long>>?> {
                emitAll(database().usage().observe(date, date).map { rows ->
                    LocalDate.parse(date) to rows.associate { it.packageName to it.totalForegroundMillis }
                })
            }.catch { emit(null) }
        }.flowOn(Dispatchers.IO)

    suspend fun withCurrentLockPolicy(key: PolicyKey, action: () -> Unit) {
        val db = database()
        db.withTransaction {
            val policy = db.policies().find(key.packageName)
            if (policy?.isEnabled == true && policy.lockKey == key) {
                withContext(Dispatchers.Main.immediate) { action() }
            }
        }
    }

    suspend fun save(
        packageName: String, type: PolicyType, minutes: Long?, enabled: Boolean, expectedRevision: Long?,
    ) {
        val ticket = session.ticket()
        withContext(Dispatchers.IO) {
            check(session.authorized() && session.current(ticket))
            require(packageName.isNotBlank() && packageName !in protectedPackages(context)) { "Protected app" }
            val limit = if (type == PolicyType.DAILY_TIME_LIMIT) {
                require(minutes != null && minutes in 1..1440) { "Choose 1–1440 minutes" }
                minutes * 60_000
            } else null
            database().policies().save(packageName, type, limit, enabled, expectedRevision, System.currentTimeMillis()) {
                session.current(ticket) && session.authorized()
            }
        }
    }

    suspend fun resolve(draft: AppPolicy, server: AppPolicy?, retry: Boolean) {
        val ticket = session.ticket()
        withContext(Dispatchers.IO) {
            if (retry) require(draft.packageName !in protectedPackages(context)) { "Protected app" }
            database().policies().resolve(draft, server, retry) {
                session.current(ticket) && session.authorized()
            }
        }
    }

    suspend fun delete(policy: AppPolicy) {
        val ticket = session.ticket()
        withContext(Dispatchers.IO) {
            database().policies().deleteCurrent(policy.packageName, policy.revision) {
                session.current(ticket) && session.authorized()
            }
        }
    }

    suspend fun evaluateWhileRunning(
        monitoring: Flow<MonitoringUiState>,
        access: Flow<UsageAccessStatus?>,
        stillRunning: () -> Boolean,
    ) {
        combine(snapshots, monitoring, access) { snapshot, state, permission ->
            if (snapshot == null || permission != UsageAccessStatus.GRANTED) emptyList()
            else violationsFor(snapshot, state, System.currentTimeMillis(), ZoneId.systemDefault())
        }.collect { entries ->
            if (entries.isEmpty() || !stillRunning()) return@collect
            try {
                withContext(Dispatchers.IO) {
                    currentCoroutineContext().ensureActive()
                    database().policies().recordCurrent(
                        entries, stillRunning,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: RuntimeException) {
                // A later committed poll or policy change can retry the same deduplicated entries.
            }
        }
    }
}

internal fun violationsFor(
    snapshot: PolicySnapshot, monitoring: MonitoringUiState, now: Long, zone: ZoneId,
): List<PolicyViolation> {
    val start = monitoring.startedAt ?: return emptyList()
    if (monitoring.status != MonitoringStatus.RUNNING) return emptyList()
    return buildList {
        for (policy in snapshot.policies) {
            if (!policy.isEnabled) continue
            val row = snapshot.recorded[policy.packageName]
            val used = row?.totalForegroundMillis ?: 0
            val owner = policy.pairingGeneration
            val earliest = maxOf(start, policy.updatedAt)
            when (evaluatePolicy(policy, used, incomplete = true)) {
                Evaluation.LIMIT_REACHED -> if ((row?.lastUsedAt ?: Long.MIN_VALUE) >= earliest) {
                    add(PolicyViolation(
                        packageName = policy.packageName, policyRevision = policy.revision,
                        violationType = "LIMIT_REACHED", usageDate = snapshot.day, usedMillis = used,
                        limitMillis = policy.dailyLimitMillis, detectedAt = now,
                        deduplicationKey = "limit:${policy.packageName}:${policy.revision}:${snapshot.day}",
                        pairingGeneration = owner,
                    ))
                }
                Evaluation.RESTRICTED -> for (entry in monitoring.transitions) {
                    if (monitoring.screenInteractive == false) continue
                    if (entry.newPackage != policy.packageName || entry.eventTimestamp < earliest) continue
                    val observedDay = Instant.ofEpochMilli(entry.eventTimestamp).atZone(zone).toLocalDate().toString()
                    if (observedDay != snapshot.day) continue
                    add(PolicyViolation(
                        packageName = policy.packageName, policyRevision = policy.revision,
                        violationType = "RESTRICTED", usageDate = observedDay, usedMillis = used,
                        limitMillis = null, detectedAt = now,
                        deduplicationKey = "restricted:${policy.packageName}:${policy.revision}:${entry.eventTimestamp}",
                        pairingGeneration = owner,
                    ))
                }
                else -> Unit
            }
        }
    }
}

@Suppress("DEPRECATION")
internal fun protectedPackages(context: Context): Set<String> = buildSet {
    add(context.packageName)
    add("android")
    add("com.android.systemui")
    add("com.android.settings")
    add("com.android.tv.settings")
    add("com.android.permissioncontroller")
    add("com.google.android.permissioncontroller")
    val manager = context.packageManager
    val intents = listOf(
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
        Intent(Settings.ACTION_SETTINGS),
        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS),
        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
        Intent(Settings.ACTION_APPLICATION_SETTINGS),
    )
    for (intent in intents) {
        manager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName?.let(::add)
        manager.queryIntentActivities(intent, PackageManager.MATCH_SYSTEM_ONLY).mapNotNullTo(this) {
            it.activityInfo?.packageName
        }
    }
}

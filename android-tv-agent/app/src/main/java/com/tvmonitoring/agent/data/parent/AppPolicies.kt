package com.tvmonitoring.agent.data.parent

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal enum class PolicyType { DAILY_TIME_LIMIT, ALWAYS_RESTRICTED }
internal enum class PolicySource { LOCAL, REMOTE, BOTH }
internal enum class Evaluation { NO_POLICY, DISABLED, ALLOWED, LIMIT_REACHED, RESTRICTED, UNKNOWN }

@Entity(tableName = "app_policy", primaryKeys = ["packageName", "source"])
internal data class AppPolicy(
    val packageName: String,
    val policyType: String,
    val dailyLimitMillis: Long?,
    val isEnabled: Boolean,
    val revision: Long,
    val createdAt: Long,
    val updatedAt: Long,
    val source: String = PolicySource.LOCAL.name,
    val pairingGeneration: Long = 0L,
    val backendPolicyId: Long? = null,
)

@Entity(tableName = "policy_violation", indices = [
    Index(value = ["deduplicationKey"], unique = true), Index("usageDate"), Index("packageName"),
])
internal data class PolicyViolation(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    val policyRevision: Long,
    val violationType: String,
    val usageDate: String,
    val usedMillis: Long,
    val limitMillis: Long?,
    val detectedAt: Long,
    val deduplicationKey: String,
    val pairingGeneration: Long = 0L,
)

/** Choose one whole rule so its revision, evidence and pairing identity stay together. */
internal fun effectivePolicies(rows: List<AppPolicy>): List<AppPolicy> =
    rows.groupBy { it.packageName }.values.map { rules ->
        val local = rules.firstOrNull { it.source == "LOCAL" }
        val remote = rules.firstOrNull { it.source == "REMOTE" }
        when {
            local == null -> remote ?: rules.single() // unresolved V3 BOTH, never upload
            remote == null -> local
            !remote.isEnabled -> local
            !local.isEnabled -> remote
            remote.policyType == "ALWAYS_RESTRICTED" -> remote
            local.policyType == "ALWAYS_RESTRICTED" -> local
            else -> if (requireNotNull(remote.dailyLimitMillis) <= requireNotNull(local.dailyLimitMillis)) remote else local
        }
    }

@Dao
internal abstract class PolicyDao {
    @Query("SELECT * FROM app_policy ORDER BY packageName")
    abstract fun observeSources(): Flow<List<AppPolicy>>

    fun observe(): Flow<List<AppPolicy>> = observeSources().map(::effectivePolicies)

    @Query("SELECT COUNT(*) FROM policy_violation WHERE usageDate = :day")
    abstract fun violationCount(day: String): Flow<Int>

    @Query("SELECT * FROM app_policy WHERE packageName = :packageName")
    abstract suspend fun sources(packageName: String): List<AppPolicy>

    suspend fun find(packageName: String): AppPolicy? = effectivePolicies(sources(packageName)).singleOrNull()

    @Query("SELECT * FROM app_policy")
    abstract suspend fun all(): List<AppPolicy>

    @Query("SELECT MAX(policyRevision) FROM policy_violation WHERE packageName = :packageName")
    abstract suspend fun lastViolationRevision(packageName: String): Long?

    @Query("SELECT * FROM policy_violation WHERE pairingGeneration = :generation ORDER BY id LIMIT :limit")
    abstract suspend fun pendingViolations(generation: Long, limit: Int): List<PolicyViolation>

    // Generation zero is local history. Retain the unique key and daily count after acknowledgement.
    @Query("UPDATE policy_violation SET pairingGeneration = 0 WHERE id = :id AND pairingGeneration = :generation")
    abstract suspend fun acknowledgeViolation(id: Long, generation: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun write(policy: AppPolicy)

    @Query("DELETE FROM app_policy WHERE packageName = :packageName AND revision = :revision AND source = 'LOCAL'")
    abstract suspend fun remove(packageName: String, revision: Long): Int

    @Transaction
    open suspend fun deleteCurrent(packageName: String, revision: Long, authorized: () -> Boolean) {
        check(authorized()) { "Parent session is locked" }
        check(remove(packageName, revision) == 1) { "Policy has changed" }
    }

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertViolations(entries: List<PolicyViolation>)

    @Transaction
    open suspend fun save(
        packageName: String, type: PolicyType, limit: Long?, enabled: Boolean,
        expectedRevision: Long?, now: Long, authorized: () -> Boolean,
    ) {
        val previous = sources(packageName).firstOrNull { it.source == "LOCAL" }
        val revision = maxOf(now, (previous?.revision ?: 0L) + 1, (lastViolationRevision(packageName) ?: 0L) + 1)
        check(previous?.revision == expectedRevision) { "Policy has changed" }
        check(authorized()) { "Parent session is locked" }
        write(AppPolicy(packageName, type.name, limit, enabled, revision, previous?.createdAt ?: now, now))
    }

    @Query("DELETE FROM app_policy WHERE source != 'LOCAL'")
    abstract suspend fun clearRemote()

    @Transaction
    open suspend fun applyRemoteSnapshot(generation: Long, incoming: List<AppPolicy>, now: Long) {
        val old = all().filter { it.source == "REMOTE" }.associateBy { it.packageName }
        clearRemote()
        for (remote in incoming) {
            val prior = old[remote.packageName]
            val next = remote.copy(source = "REMOTE", pairingGeneration = generation, updatedAt = now)
            // Preserve unlock identity and detection window across unrelated snapshot changes.
            write(if (prior != null && prior.copy(createdAt = next.createdAt, updatedAt = now) == next) prior else next)
        }
    }

    @Query("SELECT totalForegroundMillis FROM pairing_usage_baseline WHERE generation = :owner AND packageName = :pkg AND usageDate = :day")
    abstract suspend fun priorUsage(owner: Long, pkg: String, day: String): Long?

    @Transaction
    open suspend fun recordCurrent(entries: List<PolicyViolation>, active: () -> Boolean) {
        val current = entries.mapNotNull { entry ->
            val policy = find(entry.packageName)
            if (policy?.isEnabled != true || policy.revision != entry.policyRevision ||
                policy.pairingGeneration != entry.pairingGeneration) return@mapNotNull null
            if (policy.source != PolicySource.REMOTE.name) return@mapNotNull entry.copy(pairingGeneration = 0)
            if (policy.backendPolicyId == null || entry.limitMillis != policy.dailyLimitMillis ||
                entry.violationType != (if (policy.policyType == "ALWAYS_RESTRICTED") "RESTRICTED" else "LIMIT_REACHED")
            ) return@mapNotNull null
            val owner = policy.pairingGeneration
            val prior = priorUsage(owner, entry.packageName, entry.usageDate) ?: 0L
            val observed = (entry.usedMillis - prior).coerceAtLeast(0)
            if (entry.limitMillis != null && observed < entry.limitMillis) return@mapNotNull entry.copy(pairingGeneration = 0)
            entry.copy(usedMillis = observed,
                deduplicationKey = "$owner:${entry.deduplicationKey}")
        }
        if (active() && current.isNotEmpty()) insertViolations(current)
    }
}

internal fun evaluatePolicy(policy: AppPolicy?, used: Long?, incomplete: Boolean): Evaluation = when {
    policy == null -> Evaluation.NO_POLICY
    !policy.isEnabled -> Evaluation.DISABLED
    policy.policyType == PolicyType.ALWAYS_RESTRICTED.name -> Evaluation.RESTRICTED
    policy.policyType != PolicyType.DAILY_TIME_LIMIT.name || policy.dailyLimitMillis == null ||
        policy.dailyLimitMillis <= 0 -> Evaluation.UNKNOWN
    used != null && used >= policy.dailyLimitMillis -> Evaluation.LIMIT_REACHED
    used == null || incomplete -> Evaluation.UNKNOWN
    else -> Evaluation.ALLOWED
}

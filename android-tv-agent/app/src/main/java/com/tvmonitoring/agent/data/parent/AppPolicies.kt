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

internal enum class PolicyType { DAILY_TIME_LIMIT, ALWAYS_RESTRICTED }
internal enum class Evaluation { NO_POLICY, DISABLED, ALLOWED, LIMIT_REACHED, RESTRICTED, UNKNOWN }

@Entity(tableName = "app_policy")
internal data class AppPolicy(
    @PrimaryKey val packageName: String,
    val policyType: String,
    val dailyLimitMillis: Long?,
    val isEnabled: Boolean,
    val revision: Long,
    val createdAt: Long,
    val updatedAt: Long,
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
)

@Dao
internal abstract class PolicyDao {
    @Query("SELECT * FROM app_policy ORDER BY packageName")
    abstract fun observe(): Flow<List<AppPolicy>>

    @Query("SELECT COUNT(*) FROM policy_violation WHERE usageDate = :day")
    abstract fun violationCount(day: String): Flow<Int>

    @Query("SELECT * FROM app_policy WHERE packageName = :packageName")
    abstract suspend fun find(packageName: String): AppPolicy?

    @Query("SELECT MAX(policyRevision) FROM policy_violation WHERE packageName = :packageName")
    abstract suspend fun lastViolationRevision(packageName: String): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun write(policy: AppPolicy)

    @Query("DELETE FROM app_policy WHERE packageName = :packageName AND revision = :revision")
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
        val previous = find(packageName)
        val revision = maxOf(now, (previous?.revision ?: 0L) + 1, (lastViolationRevision(packageName) ?: 0L) + 1)
        check(previous?.revision == expectedRevision) { "Policy has changed" }
        check(authorized()) { "Parent session is locked" }
        write(AppPolicy(packageName, type.name, limit, enabled, revision, previous?.createdAt ?: now, now))
    }

    @Transaction
    open suspend fun recordCurrent(entries: List<PolicyViolation>, active: () -> Boolean) {
        val current = entries.filter { entry ->
            val policy = find(entry.packageName)
            policy?.isEnabled == true && policy.revision == entry.policyRevision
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

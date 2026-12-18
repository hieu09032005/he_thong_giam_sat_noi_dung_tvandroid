package com.tvmonitoring.agent.data.statistics

import android.content.Context
import java.io.File
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.tvmonitoring.agent.data.parent.AppPolicy
import com.tvmonitoring.agent.data.parent.PolicyDao
import com.tvmonitoring.agent.data.parent.PolicyViolation
import com.tvmonitoring.agent.data.backend.BackendSyncDao
import com.tvmonitoring.agent.data.backend.BackendSyncStateEntity
import com.tvmonitoring.agent.data.backend.PairingUsageBaselineEntity
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "daily_app_usage",
    primaryKeys = ["packageName", "usageDate"],
    indices = [Index("usageDate")],
)
internal data class DailyAppUsage(
    val packageName: String,
    val usageDate: String,
    val totalForegroundMillis: Long,
    val launchCount: Long,
    val lastUsedAt: Long?,
    val updatedAt: Long,
)

@Entity(tableName = "usage_checkpoint")
internal data class UsageCheckpoint(
    @PrimaryKey val sessionId: String,
    val sequence: Long,
)

internal data class UsageBatch(
    val sessionId: String, val sequence: Long, val rows: List<DailyAppUsage>,
    val sessionGeneration: Long = 0L,
)

@Dao
internal abstract class UsageStatisticsDao {
    @Query("SELECT * FROM daily_app_usage WHERE usageDate BETWEEN :from AND :through")
    abstract fun observe(from: String, through: String): Flow<List<DailyAppUsage>>

    @Query("SELECT * FROM daily_app_usage WHERE usageDate BETWEEN :from AND :through")
    abstract suspend fun read(from: String, through: String): List<DailyAppUsage>

    @Query("SELECT * FROM daily_app_usage")
    abstract suspend fun readAll(): List<DailyAppUsage>

    @Query("SELECT * FROM usage_checkpoint WHERE sessionId = :sessionId")
    abstract suspend fun checkpoint(sessionId: String): UsageCheckpoint?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insert(row: DailyAppUsage): Long

    @Query("""
        UPDATE daily_app_usage SET
          totalForegroundMillis = totalForegroundMillis + :duration,
          launchCount = launchCount + :launches,
          lastUsedAt = CASE WHEN lastUsedAt IS NULL OR lastUsedAt < :lastUsed THEN :lastUsed ELSE lastUsedAt END,
          updatedAt = MAX(updatedAt, :updated)
        WHERE packageName = :packageName AND usageDate = :date
    """)
    abstract suspend fun increment(
        packageName: String, date: String, duration: Long, launches: Long, lastUsed: Long?, updated: Long,
    )

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun writeCheckpoint(checkpoint: UsageCheckpoint)

    // Late writes from a session started under another owner remain local. Advance the
    // baseline in the same checkpoint transaction so replay cannot subtract them twice.
    @Query("""
        INSERT OR REPLACE INTO pairing_usage_baseline
        SELECT s.generation, :pkg, :day, COALESCE(b.totalForegroundMillis,0) + :duration,
               COALESCE(b.launchCount,0) + :launches
        FROM backend_sync_state s LEFT JOIN pairing_usage_baseline b
          ON b.generation = s.generation AND b.packageName = :pkg AND b.usageDate = :day
        WHERE s.id = 1 AND s.deviceId IS NOT NULL AND s.generation != :sessionGeneration
    """)
    abstract suspend fun excludePriorSession(
        sessionGeneration: Long, pkg: String, day: String, duration: Long, launches: Long,
    )

    @Transaction
    open suspend fun apply(batch: UsageBatch) {
        val sequence = checkpoint(batch.sessionId)?.sequence ?: 0L
        if (sequence >= batch.sequence) return
        check(batch.sequence == sequence + 1) { "Usage batch arrived out of order" }
        for (row in batch.rows) {
            excludePriorSession(batch.sessionGeneration, row.packageName, row.usageDate,
                row.totalForegroundMillis, row.launchCount)
            if (insert(row) == -1L) {
                increment(
                    row.packageName, row.usageDate, row.totalForegroundMillis,
                    row.launchCount, row.lastUsedAt, row.updatedAt,
                )
            }
        }
        writeCheckpoint(UsageCheckpoint(sessionId = batch.sessionId, sequence = batch.sequence))
    }
}

@Database(entities = [DailyAppUsage::class, UsageCheckpoint::class, AppPolicy::class, PolicyViolation::class,
    BackendSyncStateEntity::class, PairingUsageBaselineEntity::class], version = 5)
internal abstract class UsageStatisticsDatabase : RoomDatabase() {
    abstract fun usage(): UsageStatisticsDao
    abstract fun policies(): PolicyDao
    abstract fun backend(): BackendSyncDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS app_policy (packageName TEXT NOT NULL PRIMARY KEY, policyType TEXT NOT NULL, dailyLimitMillis INTEGER, isEnabled INTEGER NOT NULL, revision INTEGER NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS policy_violation (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, packageName TEXT NOT NULL, policyRevision INTEGER NOT NULL, violationType TEXT NOT NULL, usageDate TEXT NOT NULL, usedMillis INTEGER NOT NULL, limitMillis INTEGER, detectedAt INTEGER NOT NULL, deduplicationKey TEXT NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_policy_violation_deduplicationKey ON policy_violation (deduplicationKey)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_policy_violation_usageDate ON policy_violation (usageDate)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_policy_violation_packageName ON policy_violation (packageName)")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE app_policy ADD COLUMN source TEXT NOT NULL DEFAULT 'LOCAL'")
                db.execSQL("ALTER TABLE app_policy ADD COLUMN pairingGeneration INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE app_policy ADD COLUMN backendPolicyId INTEGER")
                db.execSQL("ALTER TABLE policy_violation ADD COLUMN pairingGeneration INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE TABLE IF NOT EXISTS backend_sync_state (id INTEGER NOT NULL PRIMARY KEY, generation INTEGER NOT NULL, backendUrl TEXT, deviceId INTEGER, agentId TEXT, policyRevision INTEGER NOT NULL, lastSyncAt INTEGER, lastVerifiedAt INTEGER, status TEXT NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS pairing_usage_baseline (generation INTEGER NOT NULL, packageName TEXT NOT NULL, usageDate TEXT NOT NULL, totalForegroundMillis INTEGER NOT NULL, launchCount INTEGER NOT NULL, PRIMARY KEY(generation, packageName, usageDate))")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE policy_sources (
                    packageName TEXT NOT NULL, policyType TEXT NOT NULL, dailyLimitMillis INTEGER,
                    isEnabled INTEGER NOT NULL, revision INTEGER NOT NULL, createdAt INTEGER NOT NULL,
                    updatedAt INTEGER NOT NULL, source TEXT NOT NULL, pairingGeneration INTEGER NOT NULL,
                    backendPolicyId INTEGER, PRIMARY KEY(packageName, source))""")
                db.execSQL("INSERT INTO policy_sources SELECT packageName, policyType, dailyLimitMillis, isEnabled, revision, createdAt, updatedAt, source, pairingGeneration, backendPolicyId FROM app_policy")
                // BOTH has no recoverable original local fields. Keep its offline safeguard
                // until an authoritative refresh or unlink, and request a fresh snapshot.
                db.execSQL("UPDATE backend_sync_state SET policyRevision=0 WHERE EXISTS (SELECT 1 FROM app_policy WHERE source='BOTH')")
                db.execSQL("DROP TABLE app_policy")
                db.execSQL("ALTER TABLE policy_sources RENAME TO app_policy")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE app_policy ADD COLUMN mutationId TEXT")
                db.execSQL("ALTER TABLE app_policy ADD COLUMN expectedVersion INTEGER")
                db.execSQL("ALTER TABLE app_policy ADD COLUMN baseRevision INTEGER")
                db.execSQL("ALTER TABLE app_policy ADD COLUMN deleting INTEGER NOT NULL DEFAULT 0")
                // Preserve the old effective protection until transactional import before first sync.
                db.execSQL("UPDATE app_policy SET source='IMPORT' WHERE source='LOCAL' AND EXISTS (SELECT 1 FROM backend_sync_state WHERE deviceId IS NOT NULL)")
            }
        }

        fun open(context: Context, name: String = "usage_statistics.db"): UsageStatisticsDatabase =
            Room.databaseBuilder(
                context, UsageStatisticsDatabase::class.java,
                File(context.noBackupFilesDir, name).absolutePath,
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5).build()
    }
}

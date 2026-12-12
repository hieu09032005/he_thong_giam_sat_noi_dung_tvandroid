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

internal data class UsageBatch(val sessionId: String, val sequence: Long, val rows: List<DailyAppUsage>)

@Dao
internal abstract class UsageStatisticsDao {
    @Query("SELECT * FROM daily_app_usage WHERE usageDate BETWEEN :from AND :through")
    abstract fun observe(from: String, through: String): Flow<List<DailyAppUsage>>

    @Query("SELECT * FROM daily_app_usage WHERE usageDate BETWEEN :from AND :through")
    abstract suspend fun read(from: String, through: String): List<DailyAppUsage>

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

    @Transaction
    open suspend fun apply(batch: UsageBatch) {
        val sequence = checkpoint(batch.sessionId)?.sequence ?: 0L
        if (sequence >= batch.sequence) return
        check(batch.sequence == sequence + 1) { "Usage batch arrived out of order" }
        for (row in batch.rows) {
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

@Database(entities = [DailyAppUsage::class, UsageCheckpoint::class], version = 1)
internal abstract class UsageStatisticsDatabase : RoomDatabase() {
    abstract fun usage(): UsageStatisticsDao

    companion object {
        fun open(context: Context, name: String = "usage_statistics.db"): UsageStatisticsDatabase =
            Room.databaseBuilder(
                context, UsageStatisticsDatabase::class.java,
                File(context.noBackupFilesDir, name).absolutePath,
            ).build()
    }
}

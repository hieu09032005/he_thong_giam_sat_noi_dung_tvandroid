package com.tvmonitoring.agent.data.backend

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction

@Entity(tableName = "backend_sync_state")
internal data class BackendSyncStateEntity(
    @androidx.room.PrimaryKey val id: Int = 1,
    val generation: Long = 0L,
    val backendUrl: String? = null,
    val deviceId: Long? = null,
    val agentId: String? = null,
    val policyRevision: Long = 0L,
    val lastSyncAt: Long? = null,
    val lastVerifiedAt: Long? = null,
    val status: String = "NOT_PAIRED",
)

@Entity(
    tableName = "pairing_usage_baseline",
    primaryKeys = ["generation", "packageName", "usageDate"],
)
internal data class PairingUsageBaselineEntity(
    val generation: Long,
    val packageName: String,
    val usageDate: String,
    val totalForegroundMillis: Long,
    val launchCount: Long,
)

@Dao
internal abstract class BackendSyncDao {
    @Query("SELECT * FROM backend_sync_state WHERE id = 1")
    abstract suspend fun state(): BackendSyncStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun writeState(state: BackendSyncStateEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun writeBaselines(rows: List<PairingUsageBaselineEntity>)

    @Query("SELECT * FROM pairing_usage_baseline WHERE generation = :generation")
    abstract suspend fun baselines(generation: Long): List<PairingUsageBaselineEntity>

    @Query("DELETE FROM pairing_usage_baseline WHERE generation != :generation")
    abstract suspend fun clearOldBaselines(generation: Long)

    @Transaction
    open suspend fun beginPairing(state: BackendSyncStateEntity, rows: List<PairingUsageBaselineEntity>) {
        clearOldBaselines(state.generation)
        writeBaselines(rows)
        writeState(state)
    }
}

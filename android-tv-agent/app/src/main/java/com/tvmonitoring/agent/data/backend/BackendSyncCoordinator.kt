package com.tvmonitoring.agent.data.backend

import com.tvmonitoring.agent.data.model.ApplicationsUiState
import com.tvmonitoring.agent.data.model.DeviceInfo
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import com.tvmonitoring.agent.data.parent.PolicyRepository
import com.tvmonitoring.agent.data.statistics.UsageStatisticsDatabase
import java.io.IOException
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import org.json.JSONObject

internal enum class PairingStatus {
    NOT_PAIRED, VERIFYING, PAIRED, SYNCING, OFFLINE, AUTH_INVALID, RATE_LIMITED, SERVER_ERROR, STORAGE_ERROR,
}

internal val PairingStatus.label: String
    get() = when (this) {
        PairingStatus.NOT_PAIRED -> "Not paired"
        PairingStatus.VERIFYING -> "Verifying"
        PairingStatus.PAIRED -> "Paired"
        PairingStatus.SYNCING -> "Syncing"
        PairingStatus.OFFLINE -> "Offline"
        PairingStatus.AUTH_INVALID -> "Authentication invalid"
        PairingStatus.RATE_LIMITED -> "Rate limited"
        PairingStatus.SERVER_ERROR -> "Server error"
        PairingStatus.STORAGE_ERROR -> "Storage error"
    }

internal data class BackendSyncState(
    val status: PairingStatus = PairingStatus.NOT_PAIRED,
    val deviceId: Long? = null,
    val deviceName: String? = null,
    val generation: Long = 0L,
    val lastVerifiedAt: Long? = null,
    val lastSyncAt: Long? = null,
    val policyRevision: Long = 0L,
    val pendingViolations: Int = 0,
    val error: String? = null,
) {
    val registration: String get() = when {
        status == PairingStatus.AUTH_INVALID -> status.label
        deviceId == null -> "Not registered"
        else -> "Paired"
    }
}

internal class BackendSyncCoordinator(
    private val scope: CoroutineScope,
    private val url: () -> HttpUrl?,
    private val credentialStore: BackendCredentialStore,
    private val client: BackendAgentClient,
    private val database: () -> UsageStatisticsDatabase,
    private val policies: PolicyRepository,
    private val deviceInfo: () -> DeviceInfo,
    private val applications: () -> ApplicationsUiState,
    private val agentId: suspend () -> String?,
    private val networkAvailable: () -> Boolean,
    private val authorized: () -> Boolean,
    private val generationChanged: (Long) -> Unit = {},
    private val wallClock: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()
    private val mutableState = MutableStateFlow(BackendSyncState())
    val state = mutableState.asStateFlow()
    private var periodic: Job? = null
    private val syncing = AtomicBoolean(false)
    private var consecutiveFailures = 0
    @Volatile private var nextAttemptAt = 0L

    private val restored = scope.launch(Dispatchers.IO) {
        try {
            restore()
        } catch (failure: Exception) {
            if (failure is CancellationException) throw failure
            mutableState.value = BackendSyncState(PairingStatus.STORAGE_ERROR, error = "Cannot restore local association.")
        }
    }

    private fun matches(saved: BackendCredential, local: BackendSyncStateEntity?) =
        local != null && local.deviceId == saved.deviceId && local.generation == saved.generation &&
            local.agentId == saved.agentId && local.backendUrl == saved.backendUrl

    private suspend fun credential(): BackendCredential {
        val saved = credentialStore.read() ?: throw BackendCredentialUnavailable()
        val local = database().backend().state()
        if (!matches(saved, local) || saved.agentId != agentId() || saved.backendUrl != url()?.toString()) {
            throw BackendCredentialUnavailable()
        }
        if (local?.status == "AUTH_INVALID") throw BackendHttpFailure(401)
        return saved
    }

    private suspend fun serialized(action: suspend () -> Result<Unit>): Result<Unit> = withContext(Dispatchers.IO) {
        restored.join()
        mutex.withLock {
            try {
                action()
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                if (failure is BackendHttpFailure && failure.code == 401) return@withLock Result.failure(failure)
                mutableState.value = state.value.copy(status = PairingStatus.STORAGE_ERROR,
                    error = "Check saved Backend URL and local credentials.")
                Result.failure(failure)
            }
        }
    }

    private suspend fun restore() {
        val saved = credentialStore.read()
        val local = database().backend().state()
        check(if (saved == null) local?.deviceId == null else matches(saved, local) && saved.agentId == agentId())
        if (local?.status == "AUTH_INVALID") nextAttemptAt = Long.MAX_VALUE
        mutableState.value = if (saved == null || local == null) BackendSyncState()
        else BackendSyncState(
            status = when (local.status) {
                "AUTH_INVALID" -> PairingStatus.AUTH_INVALID
                else -> PairingStatus.PAIRED
            },
            deviceId = saved.deviceId, generation = saved.generation,
            lastVerifiedAt = local.lastVerifiedAt, lastSyncAt = local.lastSyncAt,
            policyRevision = local.policyRevision,
            pendingViolations = database().policies().pendingViolations(saved.generation, 101).size,
        )
        generationChanged(saved?.generation ?: 0L)
    }

    fun startWhileMonitoring(active: () -> Boolean) {
        if (periodic?.isActive == true) return
        periodic = scope.launch(Dispatchers.IO) {
            while (true) {
                delay(SYNC_INTERVAL_MILLIS)
                if (state.value.deviceId != null && wallClock() >= nextAttemptAt) synchronize(active())
            }
        }
    }

    fun stopPeriodic() { periodic?.cancel(); periodic = null }

    suspend fun pair(code: String, requestedDeviceName: String): Result<Unit> = serialized {
        if (!authorized() || state.value.deviceId != null) return@serialized Result.failure(IllegalStateException("Unlock and clear the existing association first"))
        if (!code.matches(Regex("[0-9]{6}"))) return@serialized Result.failure(IllegalArgumentException("Pairing code must contain 6 digits"))
        val endpoint = url() ?: return@serialized Result.failure(IllegalStateException("Backend URL is not configured"))
        val id = agentId() ?: return@serialized Result.failure(IllegalStateException("Agent ID is unavailable"))
        mutableState.value = mutableState.value.copy(status = PairingStatus.VERIFYING, error = null)
        try {
            val generation = (database().backend().state()?.generation ?: 0L) + 1
            val candidate = client.pair(endpoint, code, id, requestedDeviceName.take(100))
                .copy(generation = generation)
            val profile = client.verify(candidate)
            check(authorized() && endpoint == url())
            credentialStore.write(candidate)
            val db = database()
            db.withTransaction {
                val rows = db.usage().readAll().map { row ->
                    PairingUsageBaselineEntity(generation, row.packageName, row.usageDate,
                        row.totalForegroundMillis, row.launchCount)
                }
                db.backend().beginPairing(BackendSyncStateEntity(generation = generation, backendUrl = candidate.backendUrl,
                    deviceId = profile.deviceId, agentId = profile.agentId, lastVerifiedAt = wallClock(), status = "PAIRED"), rows)
                db.policies().clearRemote()
                db.policies().importRules()
            }
            generationChanged(generation)
            consecutiveFailures = 0
            nextAttemptAt = 0
            mutableState.value = BackendSyncState(PairingStatus.PAIRED, profile.deviceId, profile.deviceName, generation, wallClock(), null, 0L)
            scope.launch(Dispatchers.IO) { syncNow() }
            Result.success(Unit)
        } catch (failure: Exception) {
            val status = failureStatus(failure)
            mutableState.value = mutableState.value.copy(status = status, error = safeMessage(failure))
            Result.failure(failure)
        }
    }

    suspend fun verify(): Result<Unit> = serialized {
        val credential = credential()
        mutableState.value = state.value.copy(status = PairingStatus.VERIFYING, error = null)
        try {
            val profile = client.verify(credential)
            val verified = wallClock()
            val dao = database().backend()
            dao.writeState(checkNotNull(dao.state()).copy(lastVerifiedAt = verified, status = "PAIRED"))
            mutableState.value = state.value.copy(status = PairingStatus.PAIRED, deviceName = profile.deviceName,
                lastVerifiedAt = verified)
            Result.success(Unit)
        } catch (failure: Exception) {
            recordFailure(failure)
        }
    }

    suspend fun syncNow(): Result<Unit> = synchronize(true)

    private suspend fun synchronize(includeMonitoring: Boolean): Result<Unit> {
        if (!syncing.compareAndSet(false, true)) return Result.success(Unit)
        return try { serialized { syncLocked(includeMonitoring) } } finally { syncing.set(false) }
    }

    suspend fun clearAssociation(): Result<Unit> = serialized {
        check(authorized())
        val db = database()
        val generation = db.backend().state()?.generation ?: 0L
        check(credentialStore.clear(authorized))
        db.withTransaction {
            db.policies().clearRemote()
            db.backend().writeState(BackendSyncStateEntity(generation = generation))
        }
        generationChanged(0L)
        mutableState.value = BackendSyncState()
        Result.success(Unit)
    }

    private suspend fun syncLocked(includeMonitoring: Boolean): Result<Unit> {
        val credential = credential()
        if (!networkAvailable()) {
            mutableState.value = mutableState.value.copy(status = PairingStatus.OFFLINE)
            return Result.failure(IOException("Network unavailable"))
        }
        mutableState.value = mutableState.value.copy(status = PairingStatus.SYNCING, error = null)
        return try {
            database().policies().importRules()
            val localState = database().backend().state()
            val request = JSONObject().put("knownPolicyRevision", localState?.policyRevision ?: 0L)
            val captured = Instant.ofEpochMilli(wallClock()).toString()
            if (includeMonitoring) request.put("deviceInfo", client.deviceInfo(deviceInfo(), captured))
            val drafts = database().policies().pending(credential.generation)
            val apps = if (includeMonitoring || drafts.any { it.expectedVersion == 0L })
                (applications() as? ApplicationsUiState.Ready)?.snapshot?.apps else null
            if (apps != null) {
                if (apps.size > 500) throw IOException("Complete inventory exceeds Backend limit (500 applications)")
                request.put("applicationInventory", client.inventory(apps, captured))
            }
            val db = database()
            val rows = if (!includeMonitoring) emptyList() else db.withTransaction {
                val baseline = db.backend().baselines(credential.generation).associateBy { it.packageName to it.usageDate }
                db.usage().readAll().mapNotNull { row ->
                    val base = baseline[row.packageName to row.usageDate]
                    val duration = row.totalForegroundMillis - (base?.totalForegroundMillis ?: 0L)
                    val launches = row.launchCount - (base?.launchCount ?: 0L)
                    if (duration < 0 || launches < 0 || (duration == 0L && launches == 0L)) return@mapNotNull null
                    row.copy(totalForegroundMillis = duration, launchCount = launches)
                }
            }
            val pending = if (!includeMonitoring) emptyList() else db.policies().pendingViolations(credential.generation, 100)
            mutableState.value = state.value.copy(pendingViolations = pending.size)
            if (pending.isNotEmpty()) request.put("policyViolations", org.json.JSONArray().also { array -> pending.forEach { violation ->
                array.put(JSONObject().apply {
                    put("deduplicationKey", violation.deduplicationKey); put("packageName", violation.packageName)
                    put("policyRevision", violation.policyRevision); put("violationType", violation.violationType)
                    put("usageDate", violation.usageDate); put("usedMillis", violation.usedMillis)
                    if (violation.limitMillis == null) put("limitMillis", JSONObject.NULL) else put("limitMillis", violation.limitMillis)
                    put("detectedAt", violation.detectedAt)
                })
            } })
            val usageBatches = rows.chunked(500).ifEmpty { listOf(emptyList()) }
            var result: BackendSyncResult? = null
            for ((index, batch) in usageBatches.withIndex()) {
                val batchRequest = JSONObject(request.toString())
                if (batch.isNotEmpty()) batchRequest.put("dailyUsage", client.usage(batch))
                if (index > 0) {
                    batchRequest.remove("deviceInfo")
                    batchRequest.remove("applicationInventory")
                    batchRequest.remove("policyViolations")
                }
                val response = client.sync(credential, batchRequest)
                check(response.policyRevision >= (result?.policyRevision ?: 0L))
                result = response
            }
            val accepted = mutableListOf<String>()
            val conflicts = mutableListOf<String>()
            val protectedApps = policies.protectedApps()
            for (draft in drafts) {
                if (draft.expectedVersion == 0L && apps == null) continue
                val id = checkNotNull(draft.mutationId)
                if (draft.packageName in protectedApps) {
                    conflicts.add(id)
                    continue
                }
                val mutation = JSONObject().put("mutationId", id).put("packageName", draft.packageName)
                    .put("operation", when {
                        draft.deleting -> "DELETE"
                        draft.expectedVersion == 0L -> "CREATE"
                        else -> "UPDATE"
                    }).put("baseRevision", draft.baseRevision).put("expectedVersion", draft.expectedVersion)
                if (!draft.deleting) {
                    mutation.put("policyType", draft.policyType).put("enabled", draft.isEnabled)
                    draft.dailyLimitMillis?.let { mutation.put("dailyLimitMinutes", it / 60_000L) }
                }
                // Omit knownPolicyRevision to receive a full authoritative snapshot even on replay.
                try {
                    val response = client.sync(credential, JSONObject().put("policyMutation", mutation))
                    check(response.policyRevision >= checkNotNull(result).policyRevision && response.policies != null)
                    result = response
                    accepted.add(id)
                } catch (failure: BackendHttpFailure) {
                    if (failure.code !in listOf(400, 404, 409, 422)) throw failure
                    conflicts.add(id)
                    val latest = client.sync(credential, JSONObject().put("knownPolicyRevision", 0L))
                    check(latest.policyRevision >= checkNotNull(result).policyRevision)
                    result = latest
                }
            }
            val syncResult = result ?: throw IOException("No synchronization result")
            if (syncResult.policyRevision < (localState?.policyRevision ?: 0L)) {
                throw IOException("Stale policy revision from Backend")
            }
            database().withTransaction {
                if (syncResult.policiesChanged && syncResult.policies != null) {
                    val protected = policies.protectedApps()
                    val remote = syncResult.policies.filterNot { it.packageName in protected }.map { policy ->
                        com.tvmonitoring.agent.data.parent.AppPolicy(
                            packageName = policy.packageName, policyType = policy.policyType,
                            dailyLimitMillis = policy.dailyLimitMinutes?.times(60_000L), isEnabled = policy.enabled,
                            revision = policy.version, createdAt = wallClock(), updatedAt = wallClock(),
                            backendPolicyId = policy.id,
                        )
                    }
                    database().policies().applyRemoteSnapshot(credential.generation, remote, wallClock())
                }
                accepted.forEach { check(db.policies().finish(it) == 1) }
                conflicts.forEach { db.policies().conflict(it) }
                pending.forEach { database().policies().acknowledgeViolation(it.id, credential.generation) }
                database().backend().writeState((localState ?: BackendSyncStateEntity(generation = credential.generation)).copy(
                    generation = credential.generation, backendUrl = credential.backendUrl, deviceId = credential.deviceId,
                    agentId = credential.agentId, policyRevision = syncResult.policyRevision, lastSyncAt = wallClock(), status = "PAIRED",
                ))
            }
            mutableState.value = mutableState.value.copy(status = PairingStatus.PAIRED, lastSyncAt = wallClock(),
                policyRevision = syncResult.policyRevision,
                pendingViolations = db.policies().pendingViolations(credential.generation, 101).size, error = null)
            consecutiveFailures = 0
            nextAttemptAt = 0L
            policies.refresh()
            Result.success(Unit)
        } catch (failure: Exception) {
            recordFailure(failure)
        }
    }

    private suspend fun recordFailure(failure: Exception): Result<Unit> {
        if (failure is CancellationException) throw failure
        val status = failureStatus(failure)
        mutableState.value = state.value.copy(status = status, error = safeMessage(failure))
        database().backend().state()?.let { saved ->
            database().backend().writeState(saved.copy(status = status.name))
        }
        if (status == PairingStatus.AUTH_INVALID) {
            nextAttemptAt = Long.MAX_VALUE
        } else {
            consecutiveFailures = (consecutiveFailures + 1).coerceAtMost(6)
            val base = 5_000L * (1L shl (consecutiveFailures - 1))
            val jitter = (wallClock() and 0x3FFL) * 4L
            val retryAfter = (failure as? BackendHttpFailure)?.retryAfterMillis
            nextAttemptAt = wallClock() + (retryAfter
                ?: (base.coerceAtMost(300_000L) + jitter))
        }
        return Result.failure(failure)
    }

    private fun failureStatus(failure: Exception): PairingStatus = when (failure) {
        is BackendCredentialUnavailable, is BackendCredentialCorrupt, is android.database.sqlite.SQLiteException -> PairingStatus.STORAGE_ERROR
        is BackendHttpFailure -> when (failure.code) { 401 -> PairingStatus.AUTH_INVALID; 429 -> PairingStatus.RATE_LIMITED; else -> PairingStatus.SERVER_ERROR }
        else -> if (!networkAvailable()) PairingStatus.OFFLINE else PairingStatus.SERVER_ERROR
    }

    private fun safeMessage(failure: Exception): String = when (failure) {
        is BackendHttpFailure -> "Backend returned HTTP ${failure.code}."
        else -> "Backend operation failed. Check the connection and pairing on the parent account."
    }

    private companion object { const val SYNC_INTERVAL_MILLIS = 45_000L }
}

package com.tvmonitoring.agent.data.repository

import com.tvmonitoring.agent.data.model.UsageAccessInfo
import com.tvmonitoring.agent.data.model.UsageAccessStatus
import com.tvmonitoring.agent.data.provider.UsageAccessProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class PermissionsUiState(
    val snapshot: UsageAccessInfo? = null,
    val checking: Boolean = false,
    val settingsNotice: SettingsNotice? = null,
) {
    val statusLabel: String
        get() = if (checking || snapshot == null) "Checking…" else snapshot.status.label
}

internal enum class SettingsNotice {
    UsageSettingsUnavailable,
    AndroidSettingsUnavailable,
}

internal class UsageAccessRepository(private val provider: UsageAccessProvider) {
    private val checkLock = Mutex()
    private val mutableState = MutableStateFlow(PermissionsUiState())
    val state = mutableState.asStateFlow()

    suspend fun refresh() = checkLock.withLock {
        mutableState.update { it.copy(checking = true) }
        try {
            val status = withContext(Dispatchers.IO) { provider.check() }
            saveResult(status)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: RuntimeException) {
            saveResult(UsageAccessStatus.UNKNOWN)
        } finally {
            mutableState.update { it.copy(checking = false) }
        }
    }

    fun reportSettingsNotice(notice: SettingsNotice?) {
        mutableState.update { it.copy(settingsNotice = notice) }
    }

    private fun saveResult(status: UsageAccessStatus) {
        val snapshot = UsageAccessInfo(status, System.currentTimeMillis())
        mutableState.update { it.copy(snapshot = snapshot) }
    }
}

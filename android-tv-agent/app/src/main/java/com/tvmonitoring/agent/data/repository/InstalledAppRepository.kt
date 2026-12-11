package com.tvmonitoring.agent.data.repository

import com.tvmonitoring.agent.data.model.ApplicationsSnapshot
import com.tvmonitoring.agent.data.model.ApplicationsUiState
import com.tvmonitoring.agent.data.model.InstalledAppInfo
import com.tvmonitoring.agent.data.provider.InstalledAppProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

internal class InstalledAppRepository(private val provider: InstalledAppProvider) {
    private val refreshLock = Mutex()
    private val mutableState = MutableStateFlow<ApplicationsUiState>(ApplicationsUiState.Loading)
    val state = mutableState.asStateFlow()

    suspend fun refresh() {
        if (!refreshLock.tryLock()) return
        val previous = mutableState.value
        try {
            mutableState.value = previous.snapshot?.let(ApplicationsUiState::Refreshing)
                ?: ApplicationsUiState.Loading
            mutableState.value = withContext(Dispatchers.IO) {
                val apps = provider.load().sortedWith(
                    compareBy(String.CASE_INSENSITIVE_ORDER, InstalledAppInfo::displayName)
                        .thenBy(InstalledAppInfo::packageName),
                )
                ApplicationsUiState.Ready(ApplicationsSnapshot(apps))
            }
        } catch (cancelled: CancellationException) {
            mutableState.value = previous
            throw cancelled
        } catch (_: Exception) {
            mutableState.value = ApplicationsUiState.Error(previous.snapshot)
        } finally {
            refreshLock.unlock()
        }
    }
}

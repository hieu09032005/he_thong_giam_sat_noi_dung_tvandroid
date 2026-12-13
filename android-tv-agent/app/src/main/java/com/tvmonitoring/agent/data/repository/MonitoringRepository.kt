package com.tvmonitoring.agent.data.repository

import com.tvmonitoring.agent.data.model.MonitoringDataStatus
import com.tvmonitoring.agent.data.model.MonitoringStatus
import com.tvmonitoring.agent.data.model.MonitoringUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class MonitoringRepository {
    private val mutableState = MutableStateFlow(MonitoringUiState())
    val state = mutableState.asStateFlow()
    private var generation = java.security.SecureRandom().nextLong().ushr(2)
    private var requestedAt = 0L

    @Synchronized
    fun reserve(startedAt: Long): Long? {
        if (state.value.active) return null
        val token = ++generation
        requestedAt = startedAt
        mutableState.value = MonitoringUiState(MonitoringStatus.STARTING)
        return token
    }

    @Synchronized
    fun active(token: Long): Boolean = generation == token && state.value.active

    @Synchronized
    fun currentToken(): Long? = generation.takeIf { state.value.active }

    @Synchronized
    fun running(token: Long): Boolean {
        if (!active(token) || state.value.status != MonitoringStatus.STARTING) return false
        mutableState.value = state.value.copy(status = MonitoringStatus.RUNNING, startedAt = requestedAt)
        return true
    }

    @Synchronized
    fun publish(token: Long, next: MonitoringUiState) {
        if (active(token) && state.value.status == MonitoringStatus.RUNNING) {
            mutableState.value = next.copy(status = MonitoringStatus.RUNNING)
        }
    }

    @Synchronized
    fun stop(token: Long? = null, status: MonitoringStatus = MonitoringStatus.STOPPED, error: String? = null) {
        if (!state.value.active || (token != null && generation != token)) return
        val previous = state.value
        mutableState.value = previous.copy(
            status = status,
            error = error,
            dataStatus = if (previous.foreground != null) MonitoringDataStatus.Stale else MonitoringDataStatus.Unavailable,
        )
    }
}

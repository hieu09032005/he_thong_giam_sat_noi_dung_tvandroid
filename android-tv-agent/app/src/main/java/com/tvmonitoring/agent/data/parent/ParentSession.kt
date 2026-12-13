package com.tvmonitoring.agent.data.parent

import android.os.SystemClock
import com.tvmonitoring.agent.data.repository.MonitoringRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class ParentSession(private val elapsed: () -> Long = SystemClock::elapsedRealtime) {
    private val mutableDeadline = MutableStateFlow(0L)
    val deadline = mutableDeadline.asStateFlow()
    private var epoch = 0L

    @Synchronized fun ticket(): Long = epoch
    @Synchronized fun current(ticket: Long): Boolean = ticket == epoch

    @Synchronized fun unlock(ticket: Long): Boolean {
        if (!current(ticket)) return false
        mutableDeadline.value = elapsed() + TIMEOUT
        return true
    }

    @Synchronized fun authorized(): Boolean = elapsed() < mutableDeadline.value

    @Synchronized fun touch() {
        if (authorized()) mutableDeadline.value = elapsed() + TIMEOUT
    }

    @Synchronized fun lock() {
        epoch++
        mutableDeadline.value = 0L
    }

    companion object { const val TIMEOUT = 300_000L }
}

internal class ParentStopController(
    private val auth: ParentAuthentication,
    private val parentSession: ParentSession,
    private val monitoring: MonitoringRepository,
) {
    suspend fun authenticate(pin: CharArray, token: Long, challengeIsCurrent: () -> Boolean): ParentResult {
        val ticket = parentSession.ticket()
        val result = auth.verify(pin)
        if (result == ParentResult.Success && parentSession.current(ticket) && challengeIsCurrent()) {
            monitoring.stop(token)
        }
        return result
    }
}

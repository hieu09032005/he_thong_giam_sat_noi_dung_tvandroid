package com.tvmonitoring.agent.data.monitoring

import com.tvmonitoring.agent.data.model.AppUsageEvent
import com.tvmonitoring.agent.data.model.MonitoringDataStatus
import com.tvmonitoring.agent.data.model.MonitoringStatus
import com.tvmonitoring.agent.data.model.UsageAccessStatus
import com.tvmonitoring.agent.data.repository.MonitoringRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class MonitoringPoller(
    private val sessions: MonitoringRepository,
    private val permission: suspend () -> UsageAccessStatus,
    private val query: (Long, Long) -> List<AppUsageEvent>,
    private val wallClock: () -> Long,
    private val elapsedClock: () -> Long,
) {
    private val queryLock = Mutex()

    suspend fun run(token: Long, startedAt: Long) {
        val processor = UsageEventProcessor(startedAt)
        val windows = UsageQueryWindow(startedAt)
        while (sessions.active(token) && poll(token, processor, windows)) {
            delay(UsageQueryWindow.POLL_INTERVAL)
        }
    }

    private suspend fun poll(token: Long, processor: UsageEventProcessor, windows: UsageQueryWindow): Boolean {
        if (!verifyPermission(token)) return false
        val window = windows.next(wallClock(), elapsedClock())
        if (window.clockChanged) processor.rebase(window.end)
        val previous = sessions.state.value
        try {
            val result = queryLock.withLock {
                withContext(Dispatchers.IO) {
                    ensureActive()
                    if (!sessions.active(token)) return@withContext null
                    val events = query(window.start, window.end)
                    ensureActive()
                    processor.process(events, wallClock(), previous)
                }
            } ?: return false
            windows.commit(window)
            sessions.publish(token, result)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: RuntimeException) {
            if (failure is SecurityException && !verifyPermission(token)) return false
            sessions.publish(token, previous.copy(
                dataStatus = if (previous.foreground == null) MonitoringDataStatus.Unavailable else MonitoringDataStatus.Stale,
                error = "Usage events could not be read. Retrying while monitoring is running.",
            ))
        }
        return true
    }

    private suspend fun verifyPermission(token: Long): Boolean {
        val access = permission()
        if (access == UsageAccessStatus.GRANTED) return sessions.active(token)
        sessions.stop(token, MonitoringStatus.PERMISSION_REQUIRED, access.monitoringMessage())
        return false
    }
}

internal fun UsageAccessStatus.monitoringMessage(): String = if (this == UsageAccessStatus.UNKNOWN) {
    "Usage Access could not be verified."
} else {
    "Usage Access is required to monitor app activity."
}

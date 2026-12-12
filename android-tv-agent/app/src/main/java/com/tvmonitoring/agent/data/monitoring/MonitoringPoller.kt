package com.tvmonitoring.agent.data.monitoring

import com.tvmonitoring.agent.data.model.AppUsageEvent
import com.tvmonitoring.agent.data.model.MonitoringDataStatus
import com.tvmonitoring.agent.data.model.MonitoringStatus
import com.tvmonitoring.agent.data.model.UsageAccessStatus
import com.tvmonitoring.agent.data.repository.MonitoringRepository
import com.tvmonitoring.agent.data.statistics.UsageStatisticsSession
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
    private val statistics: ((Long) -> UsageStatisticsSession)? = null,
) {
    private val queryLock = Mutex()

    suspend fun run(token: Long, startedAt: Long) {
        val processor = UsageEventProcessor(startedAt)
        val windows = UsageQueryWindow(startedAt)
        val statisticsSession = statistics?.invoke(startedAt)
        while (sessions.active(token) && queryLock.withLock { poll(token, processor, windows, statisticsSession) }) {
            delay(UsageQueryWindow.POLL_INTERVAL)
        }
    }

    private suspend fun poll(
        token: Long, processor: UsageEventProcessor, windows: UsageQueryWindow, statisticsSession: UsageStatisticsSession?,
    ): Boolean {
        if (!sessions.active(token)) return false
        if (!verifyPermission(token)) {
            statisticsSession?.onGap()
            return false
        }
        val window = windows.next(wallClock(), elapsedClock())
        if (window.clockChanged) processor.rebase(window.end)
        val previous = sessions.state.value
        try {
            val result = withContext(Dispatchers.IO) {
                ensureActive()
                if (!sessions.active(token)) return@withContext null
                val events = query(window.start, window.end)
                ensureActive()
                events to processor.process(events, wallClock(), previous)
            } ?: return false
            windows.commit(window)
            sessions.publish(token, result.second)
            if (sessions.active(token) && statisticsSession != null) {
                try {
                    withContext(Dispatchers.IO) {
                        if (sessions.active(token)) {
                            statisticsSession.accept(
                                result.first, window.start, window.end, UsageQueryWindow.OVERLAP, window.clockChanged,
                            )
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: RuntimeException) {
                    statisticsSession.onGap()
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: RuntimeException) {
            statisticsSession?.onGap()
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

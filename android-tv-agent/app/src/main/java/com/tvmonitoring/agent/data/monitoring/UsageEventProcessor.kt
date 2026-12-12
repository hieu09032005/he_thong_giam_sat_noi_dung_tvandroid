package com.tvmonitoring.agent.data.monitoring

import com.tvmonitoring.agent.data.model.AppTransition
import com.tvmonitoring.agent.data.model.AppUsageEvent
import com.tvmonitoring.agent.data.model.AppUsageEventType
import com.tvmonitoring.agent.data.model.ForegroundAppInfo
import com.tvmonitoring.agent.data.model.MonitoringDataStatus
import com.tvmonitoring.agent.data.model.MonitoringUiState

internal class UsageEventProcessor(private var transitionBoundary: Long) {
    private val seen = LinkedHashSet<AppUsageEvent>()
    private val recent = ArrayDeque<AppTransition>()
    private var discardedThrough = Long.MIN_VALUE
    private var nextId = 0L
    private var foreground: ForegroundAppInfo? = null
    private var screenInteractive: Boolean? = null
    private var lastScreenEvent: Long? = null
    val retainedEventCount: Int get() = seen.size

    fun rebase(now: Long) {
        transitionBoundary = now
        seen.clear()
        discardedThrough = Long.MIN_VALUE
        foreground = null
        screenInteractive = null
        lastScreenEvent = null
    }

    fun process(events: List<AppUsageEvent>, observedAt: Long, state: MonitoringUiState): MonitoringUiState {
        for (event in events.sortedBy { it.timestamp }) {
            if (event.timestamp <= discardedThrough) continue
            if (!seen.add(event)) continue
            if (seen.size > MAX_SEEN) {
                val evicted = seen.first()
                seen.remove(evicted)
                discardedThrough = maxOf(discardedThrough, evicted.timestamp)
            }
            when (event.type) {
                AppUsageEventType.Foreground -> applyForeground(event, observedAt)
                AppUsageEventType.Background -> Unit
                AppUsageEventType.ScreenInteractive, AppUsageEventType.ScreenNonInteractive -> {
                    if (event.timestamp >= (lastScreenEvent ?: Long.MIN_VALUE)) {
                        lastScreenEvent = event.timestamp
                        screenInteractive = event.type == AppUsageEventType.ScreenInteractive
                    }
                }
            }
        }
        return state.copy(
            foreground = foreground,
            transitions = recent.reversed(),
            screenInteractive = screenInteractive,
            lastChecked = observedAt,
            dataStatus = if (foreground == null) MonitoringDataStatus.Unavailable else MonitoringDataStatus.Fresh,
            error = null,
        )
    }

    private fun applyForeground(event: AppUsageEvent, observedAt: Long) {
        val packageName = event.packageName ?: return
        val previous = foreground
        if (previous != null && event.timestamp < previous.eventTimestamp) return
        if (event.timestamp >= transitionBoundary && previous?.packageName != packageName) {
            recent.addLast(AppTransition(++nextId, previous?.packageName, packageName, event.timestamp))
            if (recent.size > MAX_TRANSITIONS) recent.removeFirst()
        }
        foreground = ForegroundAppInfo(packageName, event.className, event.timestamp, observedAt)
    }

    companion object {
        const val MAX_SEEN = 4096
        const val MAX_TRANSITIONS = 100
    }
}

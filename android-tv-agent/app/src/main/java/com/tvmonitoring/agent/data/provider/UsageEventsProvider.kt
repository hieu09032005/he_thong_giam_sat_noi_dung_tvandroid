package com.tvmonitoring.agent.data.provider

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import com.tvmonitoring.agent.data.model.AppUsageEvent
import com.tvmonitoring.agent.data.model.AppUsageEventType

internal class UsageEventsProvider(private val context: Context) {
    fun query(start: Long, end: Long): List<AppUsageEvent> {
        val manager = context.getSystemService(UsageStatsManager::class.java)
            ?: error("Usage statistics service is unavailable")
        val events = manager.queryEvents(start, end) ?: error("Usage events are unavailable")
        val event = UsageEvents.Event()
        return buildList {
            while (events.hasNextEvent() && events.getNextEvent(event)) {
                normalizeUsageEvent(event.eventType, event.timeStamp, event.packageName, event.className)
                    ?.let(::add)
            }
        }
    }
}

internal fun normalizeUsageEvent(type: Int, timestamp: Long, packageName: String?, className: String?): AppUsageEvent? {
    // MOVE_TO_FOREGROUND/BACKGROUND are aliases of RESUMED/PAUSED on API 28.
    val normalized = when (type) {
        UsageEvents.Event.ACTIVITY_RESUMED -> AppUsageEventType.Foreground
        UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> AppUsageEventType.Background
        UsageEvents.Event.SCREEN_INTERACTIVE -> AppUsageEventType.ScreenInteractive
        UsageEvents.Event.SCREEN_NON_INTERACTIVE -> AppUsageEventType.ScreenNonInteractive
        else -> return null
    }
    val packageId = packageName?.takeIf(String::isNotBlank)
    if (normalized == AppUsageEventType.Foreground && packageId == null) return null
    return AppUsageEvent(normalized, timestamp, packageId, className?.takeIf(String::isNotBlank))
}

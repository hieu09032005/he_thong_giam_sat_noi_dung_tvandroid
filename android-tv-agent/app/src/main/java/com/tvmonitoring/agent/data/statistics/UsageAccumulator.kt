package com.tvmonitoring.agent.data.statistics

import com.tvmonitoring.agent.data.model.AppUsageEvent
import com.tvmonitoring.agent.data.model.AppUsageEventType
import java.time.Instant
import java.time.ZoneId

internal class UsageAccumulator(startedAt: Long, private var zone: ZoneId) {
    private var floor = startedAt
    private var cursor: Long? = null
    private val pending = LinkedHashSet<AppUsageEvent>()
    private var foreground: String? = null
    private val activities = mutableSetOf<String?>()
    private var interactive: Boolean? = null
    private var lastPaused: AppUsageEvent? = null

    fun discardGap(end: Long, newZone: ZoneId) {
        floor = end
        cursor = end
        zone = newZone
        pending.clear()
        clearForeground()
        interactive = null
        lastPaused = null
    }

    fun consume(
        events: List<AppUsageEvent>, settledThrough: Long, updatedAt: Long,
    ): List<DailyAppUsage>? {
        for (event in events) {
            if (cursor?.let { event.timestamp < it } == true) continue
            pending.add(event)
            if (pending.size > MAX_BUFFERED_EVENTS) return null
        }
        if (cursor?.let { settledThrough <= it } == true) return emptyList()
        val ready = pending.filter { it.timestamp < settledThrough }.sortedBy { it.timestamp }
        val rows = linkedMapOf<Pair<String, String>, DailyAppUsage>()

        for (event in ready) {
            advance(event.timestamp, updatedAt, rows)
            when (event.type) {
                AppUsageEventType.Foreground -> {
                    val pkg = event.packageName
                    if (pkg != null && interactive != false) {
                        if (foreground != pkg) {
                            val paused = lastPaused
                            val handoff = foreground == null && paused?.packageName == pkg &&
                                paused.className != null && event.className != null &&
                                (paused.className != event.className || paused.timestamp == event.timestamp) &&
                                event.timestamp - paused.timestamp in 0..ACTIVITY_HANDOFF_MILLIS
                            if (!handoff && event.timestamp >= floor) {
                                add(rows, pkg, dayOf(event.timestamp), 0, 1, event.timestamp, updatedAt)
                            }
                            clearForeground()
                            foreground = pkg
                        }
                        activities.add(event.className)
                        lastPaused = null
                    }
                }
                AppUsageEventType.Background -> if (event.packageName != null && event.packageName == foreground) {
                    if (event.className == null || activities == setOf(null)) activities.clear()
                    else activities.remove(event.className)
                    if (activities.isEmpty()) {
                        foreground = null
                        lastPaused = event
                    }
                }
                AppUsageEventType.ScreenNonInteractive -> {
                    interactive = false
                    clearForeground()
                    lastPaused = null
                }
                AppUsageEventType.ScreenInteractive -> interactive = true
            }
        }
        advance(settledThrough, updatedAt, rows)
        pending.removeAll { it.timestamp < settledThrough }
        return rows.values.toList()
    }

    private fun clearForeground() {
        foreground = null
        activities.clear()
    }

    private fun advance(
        until: Long, updatedAt: Long, rows: MutableMap<Pair<String, String>, DailyAppUsage>,
    ) {
        var start = maxOf(floor, cursor ?: until)
        val pkg = foreground
        if (pkg != null && interactive != false) {
            while (start < until) {
                val day = Instant.ofEpochMilli(start).atZone(zone).toLocalDate()
                val midnight = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                val end = minOf(until, midnight)
                add(rows, pkg, day.toString(), end - start, 0, end - 1, updatedAt)
                start = end
            }
        }
        cursor = until
    }

    private fun dayOf(time: Long): String = Instant.ofEpochMilli(time).atZone(zone).toLocalDate().toString()

    private fun add(
        rows: MutableMap<Pair<String, String>, DailyAppUsage>,
        pkg: String, day: String, duration: Long, launches: Long, lastUsed: Long, updatedAt: Long,
    ) {
        val key = pkg to day
        val previous = rows[key]
        rows[key] = DailyAppUsage(
            pkg, day, (previous?.totalForegroundMillis ?: 0) + duration,
            (previous?.launchCount ?: 0) + launches, lastUsed, updatedAt,
        )
    }

    companion object {
        private const val MAX_BUFFERED_EVENTS = 8_192
        private const val ACTIVITY_HANDOFF_MILLIS = 1_000L
    }
}

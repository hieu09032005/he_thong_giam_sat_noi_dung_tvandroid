package com.tvmonitoring.agent.data.statistics

import com.tvmonitoring.agent.data.model.AppUsageEvent
import java.time.ZoneId
import java.util.UUID

internal class UsageStatisticsSession(
    startedAt: Long,
    private val save: suspend (UsageBatch) -> Unit,
    private val markIncomplete: () -> Unit,
    private val readZone: () -> ZoneId = ZoneId::systemDefault,
) {
    private val id = UUID.randomUUID().toString()
    private var sequence = 0L
    private var zone = readZone()
    private val accumulator = UsageAccumulator(startedAt, zone)
    private var pendingWrite: UsageBatch? = null
    private var gap = false
    private var settled: Long? = null

    fun onGap() {
        gap = true
        markIncomplete()
    }

    suspend fun accept(events: List<AppUsageEvent>, start: Long, end: Long, overlap: Long, clockChanged: Boolean) {
        val newZone = readZone()
        if (gap || clockChanged || newZone != zone || settled?.let { start > it } == true) {
            zone = newZone
            accumulator.discardGap(end, zone)
            settled = end
            markIncomplete()
            flush()
            gap = false
            return
        }

        flush()
        val rows = accumulator.consume(events, end - overlap, end)
        settled = maxOf(settled ?: Long.MIN_VALUE, end - overlap)
        if (rows == null) {
            accumulator.discardGap(end, zone)
            settled = end
            markIncomplete()
        } else if (rows.isNotEmpty()) {
            pendingWrite = UsageBatch(id, ++sequence, rows)
            flush()
        }
    }

    private suspend fun flush() {
        val batch = pendingWrite ?: return
        save(batch)
        pendingWrite = null
    }
}

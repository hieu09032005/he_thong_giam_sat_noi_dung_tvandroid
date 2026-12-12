package com.tvmonitoring.agent.data.monitoring

import kotlin.math.abs

internal class UsageQueryWindow(private val startedAt: Long) {
    data class Window(val start: Long, val end: Long, val clockChanged: Boolean)

    var cursor: Long? = null
        private set
    private var previousWall: Long? = null
    private var previousElapsed: Long? = null
    private var initialAnchor = startedAt
    private var rebasing = false

    fun next(wall: Long, elapsed: Long): Window {
        val wallBefore = previousWall
        val elapsedBefore = previousElapsed
        val initialJump = wallBefore == null && (wall < startedAt || wall - startedAt > LOOKBACK)
        val changed = initialJump || (wallBefore != null && elapsedBefore != null &&
            abs((wall - wallBefore) - (elapsed - elapsedBefore)) > CLOCK_JUMP) ||
            (!rebasing && (cursor?.let { wall < it } ?: false))
        previousWall = wall
        previousElapsed = elapsed
        if (changed) {
            // Keep the committed cursor until the next successful query.
            initialAnchor = wall
            rebasing = true
        }
        val end = wall.coerceAtLeast(1)
        val anchor = if (rebasing || cursor == null) initialAnchor - LOOKBACK else checkNotNull(cursor) - OVERLAP
        val start = maxOf(0, end - LOOKBACK, minOf(end - 1, anchor))
        return Window(start, end, changed)
    }

    fun commit(window: Window) {
        cursor = window.end
        rebasing = false
    }

    companion object {
        const val POLL_INTERVAL = 3_000L
        private const val LOOKBACK = 60_000L
        private const val OVERLAP = 5_000L
        private const val CLOCK_JUMP = 5_000L
    }
}

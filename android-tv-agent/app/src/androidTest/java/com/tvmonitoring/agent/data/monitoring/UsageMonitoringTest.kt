package com.tvmonitoring.agent.data.monitoring

import android.app.usage.UsageEvents
import com.tvmonitoring.agent.data.model.AppUsageEvent
import com.tvmonitoring.agent.data.model.AppUsageEventType
import com.tvmonitoring.agent.data.model.ForegroundAppInfo
import com.tvmonitoring.agent.data.model.MonitoringDataStatus
import com.tvmonitoring.agent.data.model.MonitoringStatus
import com.tvmonitoring.agent.data.model.MonitoringUiState
import com.tvmonitoring.agent.data.model.UsageAccessStatus
import com.tvmonitoring.agent.data.provider.normalizeUsageEvent
import com.tvmonitoring.agent.data.repository.MonitoringRepository
import com.tvmonitoring.agent.ui.screen.withAppMetadata
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

@Suppress("DEPRECATION")
class UsageMonitoringTest {
    @Test fun legacyForeground() = assertEquals(AppUsageEventType.Foreground,
        normalizeUsageEvent(UsageEvents.Event.MOVE_TO_FOREGROUND, 1, "a", "A")?.type)
    @Test fun modernForeground() = assertEquals(AppUsageEventType.Foreground,
        normalizeUsageEvent(UsageEvents.Event.ACTIVITY_RESUMED, 1, "a", "A")?.type)
    @Test fun background() = assertEquals(AppUsageEventType.Background,
        normalizeUsageEvent(UsageEvents.Event.ACTIVITY_PAUSED, 1, "a", null)?.type)
    @Test fun unsupported() = assertNull(normalizeUsageEvent(Int.MAX_VALUE, 1, "a", null))
    @Test fun missingPackage() = assertNull(normalizeUsageEvent(UsageEvents.Event.ACTIVITY_RESUMED, 1, null, null))
    @Test fun firstObservation() {
        val snapshot = process(event("a", 100))
        assertEquals("a", snapshot.foreground?.packageName)
        assertNull(snapshot.transitions.single().previousPackage)
    }
    @Test fun packageChange() {
        val snapshot = process(event("a", 100), event("b", 101))
        assertEquals("a", snapshot.transitions.first().previousPackage)
        assertEquals("b", snapshot.transitions.first().newPackage)
    }
    @Test fun unchangedPackage() = assertEquals(1, process(event("a", 100), event("a", 101)).transitions.size)
    @Test fun multipleActivities() {
        val snapshot = process(event("a", 100), event("a", 101).copy(className = "Other"))
        assertEquals("Other", snapshot.foreground?.className)
        assertEquals(1, snapshot.transitions.size)
    }
    @Test fun overlappingEvents() {
        val processor = UsageEventProcessor(100)
        val events = listOf(event("a", 100), event("b", 100))
        val first = processor.process(events, 101, MonitoringUiState())
        val second = processor.process(events, 102, first)
        assertEquals(first.foreground, second.foreground)
        assertEquals(first.transitions, second.transitions)
    }
    @Test fun outOfOrderBatch() = assertEquals("b", process(event("b", 101), event("a", 100)).foreground?.packageName)
    @Test fun olderObservationDoesNotOverwrite() {
        val processor = UsageEventProcessor(100)
        val first = processor.process(listOf(event("b", 101)), 102, MonitoringUiState())
        val second = processor.process(listOf(event("a", 100)), 103, first)
        assertEquals(first.foreground, second.foreground)
        assertEquals(first.transitions, second.transitions)
    }
    @Test fun severalTransitionsInBatch() = assertEquals(listOf("c", "b", "a"),
        process(event("a", 100), event("b", 101), event("c", 102)).transitions.map { it.newPackage })
    @Test fun emptyEventsAreUnavailable() {
        val snapshot = process()
        assertEquals(MonitoringDataStatus.Unavailable, snapshot.dataStatus)
        assertTrue(snapshot.transitions.isEmpty())
        assertNotNull(snapshot.lastChecked)
    }
    @Test fun queryFailureIsDistinctFromSuccessfulEmpty() = runBlocking {
        val sessions = MonitoringRepository()
        val token = checkNotNull(sessions.reserve(100))
        sessions.running(token)
        val job = launch { poller(sessions) { _, _ -> error("Unavailable") }.run(token, 100) }
        try {
            val failed = withTimeout(5_000) { sessions.state.first { it.error != null } }
            assertNull(failed.lastChecked)
            assertEquals(MonitoringStatus.RUNNING, failed.status)
        } finally {
            job.cancel()
        }
    }
    @Test fun securityFailureChecksPermissionAgain() = runBlocking {
        val sessions = MonitoringRepository()
        val token = checkNotNull(sessions.reserve(100))
        sessions.running(token)
        var checks = 0
        poller(sessions, permission = {
            if (++checks == 1) UsageAccessStatus.GRANTED else UsageAccessStatus.NOT_GRANTED
        }) { _, _ -> throw SecurityException() }.run(token, 100)
        assertEquals(2, checks)
        assertEquals(MonitoringStatus.PERMISSION_REQUIRED, sessions.state.value.status)
    }
    @Test fun permissionDeniedBeforeStart() {
        val sessions = MonitoringRepository()
        val token = checkNotNull(sessions.reserve(100))
        sessions.stop(token, MonitoringStatus.PERMISSION_REQUIRED)
        assertFalse(sessions.running(token))
        assertEquals(MonitoringStatus.PERMISSION_REQUIRED, sessions.state.value.status)
        assertNull(sessions.state.value.startedAt)
    }
    @Test fun revokedDuringSessionStopsBeforeQuery() = runBlocking {
        val sessions = MonitoringRepository()
        val token = checkNotNull(sessions.reserve(100))
        sessions.running(token)
        poller(sessions, permission = { UsageAccessStatus.NOT_GRANTED }) { _, _ ->
            throw AssertionError("Unexpected query")
        }.run(token, 100)
        assertEquals(MonitoringStatus.PERMISSION_REQUIRED, sessions.state.value.status)
    }
    @Test fun repeatedStartHasOneOwner() {
        val sessions = MonitoringRepository()
        val token = checkNotNull(sessions.reserve(100))
        assertNull(sessions.reserve(101))
        assertTrue(sessions.running(token))
        assertFalse(sessions.running(token))
    }
    @Test fun repeatedStopIsSafe() {
        val sessions = MonitoringRepository()
        sessions.reserve(100)
        sessions.stop()
        sessions.stop()
        assertEquals(MonitoringStatus.STOPPED, sessions.state.value.status)
    }
    @Test fun quickStopRejectsPendingStart() {
        val sessions = MonitoringRepository()
        val token = checkNotNull(sessions.reserve(100))
        sessions.stop()
        assertFalse(sessions.running(token))
    }
    @Test fun oldSessionCannotPublish() {
        val sessions = MonitoringRepository()
        val token = checkNotNull(sessions.reserve(100))
        sessions.running(token)
        sessions.stop()
        val next = checkNotNull(sessions.reserve(101))
        sessions.running(next)
        sessions.publish(token, MonitoringUiState(lastChecked = 999))
        assertEquals(101L, sessions.state.value.startedAt)
        assertNull(sessions.state.value.lastChecked)
    }
    @Test fun transitionLimit() {
        assertEquals(100, process(*(100L..305L).map { event("app$it", it) }.toTypedArray()).transitions.size)
    }
    @Test fun dedupLimit() {
        val processor = UsageEventProcessor(100)
        processor.process((100L..5_000L).map { event("a", it) }, 5_001, MonitoringUiState())
        assertEquals(UsageEventProcessor.MAX_SEEN, processor.retainedEventCount)
    }
    @Test fun cursorAdvancesOnCommit() {
        val windows = UsageQueryWindow(100_000)
        val first = windows.next(100_100, 1_000)
        windows.commit(first)
        assertEquals(100_100L, windows.cursor)
        assertEquals(95_100L, windows.next(103_100, 4_000).start)
    }
    @Test fun cursorStaysAfterFailureAndWindowIsBounded() {
        val windows = UsageQueryWindow(100_000)
        windows.commit(windows.next(100_100, 1_000))
        val failed = windows.next(220_100, 121_000)
        assertEquals(100_100L, windows.cursor)
        assertEquals(60_000L, failed.end - failed.start)
    }
    @Test fun clockMovementRebasesAndRetainsCommittedCursorUntilSuccess() {
        val windows = UsageQueryWindow(100_000)
        windows.commit(windows.next(100_100, 1_000))
        val backward = windows.next(70_000, 4_000)
        assertTrue(backward.clockChanged)
        assertEquals(100_100L, windows.cursor)
        assertFalse(windows.next(73_000, 7_000).clockChanged)
        val forward = windows.next(480_000, 10_000)
        assertTrue(forward.clockChanged)
        windows.commit(forward)
        assertEquals(480_000L, windows.cursor)
    }
    @Test fun screenOffDoesNotFabricateForeground() {
        val state = process(AppUsageEvent(AppUsageEventType.ScreenNonInteractive, 101, null, null))
        assertEquals(false, state.screenInteractive)
        assertNull(state.foreground)
        assertTrue(state.transitions.isEmpty())
    }
    @Test fun missingMetadataPreservesPackage() {
        val foreground = ForegroundAppInfo("a", null, 1, 2)
        val state = MonitoringUiState(foreground = foreground).withAppMetadata(emptyMap())
        assertEquals(foreground, state.foreground)
    }
    @Test fun lookbackSeedsWithoutCreatingTransitions() {
        val state = process(event("before", 99), event("after", 101))
        assertEquals("before", state.transitions.single().previousPackage)
        assertEquals("after", state.transitions.single().newPackage)
    }

    private fun event(pkg: String, timestamp: Long) = AppUsageEvent(AppUsageEventType.Foreground, timestamp, pkg, null)
    private fun process(vararg events: AppUsageEvent) =
        UsageEventProcessor(100).process(events.toList(), 1_000, MonitoringUiState())
    private fun poller(
        sessions: MonitoringRepository,
        permission: suspend () -> UsageAccessStatus = { UsageAccessStatus.GRANTED },
        query: (Long, Long) -> List<AppUsageEvent>,
    ) = MonitoringPoller(sessions, permission, query, { 102 }, { 1 })
}

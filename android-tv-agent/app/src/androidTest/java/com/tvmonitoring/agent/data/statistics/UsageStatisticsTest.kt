package com.tvmonitoring.agent.data.statistics

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import com.tvmonitoring.agent.data.model.AppUsageEvent
import com.tvmonitoring.agent.data.model.AppUsageEventType
import com.tvmonitoring.agent.data.model.UsageAccessStatus
import com.tvmonitoring.agent.data.monitoring.MonitoringPoller
import com.tvmonitoring.agent.data.repository.MonitoringRepository
import com.tvmonitoring.agent.ui.screen.formatUsageDuration
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class UsageStatisticsTest {
    private val utc = ZoneId.of("UTC")

    @Test fun durationAndLaunch() {
        val rows = tracker().consume(listOf(front("a", 100), back("a", 400)), 500, 500)!!
        assertEquals(300L, rows.single().totalForegroundMillis)
        assertEquals(1L, rows.single().launchCount)
    }

    @Test fun multipleForegroundIntervalsOfOnePackage() {
        val rows = tracker().consume(
            listOf(front("a", 100), back("a", 200), front("a", 300), back("a", 400)), 500, 500,
        )!!
        assertEquals(200L, rows.single().totalForegroundMillis)
        assertEquals(2L, rows.single().launchCount)
    }

    @Test fun packageSwitchClosesPreviousAndLateBackgroundDoesNotCloseNewApp() {
        val rows = tracker().consume(listOf(front("a", 100), front("b", 300), back("a", 400)), 500, 500)!!
        assertEquals(mapOf("a" to 200L, "b" to 200L), rows.associate { it.packageName to it.totalForegroundMillis })
    }

    @Test fun backgroundWithoutResumedActivityDoesNotInventUsage() {
        assertTrue(tracker().consume(listOf(back("a", 101)), 500, 500)!!.isEmpty())
    }

    @Test fun duplicateEventsAreIgnored() {
        val event = front("a", 100)
        val rows = tracker().consume(listOf(event, event, back("a", 200)), 500, 500)!!
        assertEquals(100L, rows.single().totalForegroundMillis)
        assertEquals(1L, rows.single().launchCount)
    }

    @Test fun overlapAndOutOfOrderEventsAreSettledOnce() {
        val tracker = tracker()
        val a = front("a", 100)
        val b = front("b", 300)
        val first = tracker.consume(listOf(b, a), 200, 400)!!
        val second = tracker.consume(listOf(back("b", 450), b, a), 500, 550)!!
        assertEquals(200L, (first + second).filter { it.packageName == "a" }.sumOf { it.totalForegroundMillis })
        assertEquals(150L, second.single { it.packageName == "b" }.totalForegroundMillis)
        assertEquals(2L, (first + second).sumOf { it.launchCount })
    }

    @Test fun samePackageActivityChangeDoesNotCreateLaunch() {
        val rows = tracker().consume(
            listOf(front("a", 100, "A"), back("a", 200, "A"), front("a", 200, "B"), back("a", 400, "B")),
            500, 500,
        )!!
        assertEquals(300L, rows.single().totalForegroundMillis)
        assertEquals(1L, rows.single().launchCount)
    }

    @Test fun overlappingActivitiesStayForegroundUntilLastActivityPauses() {
        val rows = tracker().consume(
            listOf(front("a", 100, "A"), front("a", 200, "B"), back("a", 300, "A"), back("a", 400, "B")),
            500, 500,
        )!!
        assertEquals(300L, rows.single().totalForegroundMillis)
        assertEquals(1L, rows.single().launchCount)
    }

    @Test fun baselineClipsAtSessionStartWithoutLaunch() {
        val rows = tracker().consume(listOf(front("a", 20), back("a", 200)), 500, 500)!!
        assertEquals(100L, rows.single().totalForegroundMillis)
        assertEquals(0L, rows.single().launchCount)
    }

    @Test fun screenOffClosesIntervalAndInteractiveAloneDoesNotReopen() {
        val events = listOf(
            front("a", 100), screen(AppUsageEventType.ScreenNonInteractive, 200),
            front("b", 250), screen(AppUsageEventType.ScreenInteractive, 300),
        )
        val rows = tracker().consume(events, 500, 500)!!
        assertEquals("a", rows.single().packageName)
        assertEquals(100L, rows.single().totalForegroundMillis)
    }

    @Test fun freshResumeAfterScreenInteractiveCanRecordAgain() {
        val events = listOf(
            front("a", 100), screen(AppUsageEventType.ScreenNonInteractive, 200),
            screen(AppUsageEventType.ScreenInteractive, 300), front("a", 350),
        )
        val rows = tracker().consume(events, 500, 500)!!
        assertEquals(250L, rows.single().totalForegroundMillis)
        assertEquals(2L, rows.single().launchCount)
    }

    @Test fun stoppingLeavesOnlyCommittedWindows() = runBlocking {
        val batches = mutableListOf<UsageBatch>()
        val session = UsageStatisticsSession(100, { batches.add(it) }, {}, { utc })
        session.accept(listOf(front("a", 100), front("b", 450)), 0, 500, 100, false)
        assertEquals("a", batches.single().rows.single().packageName)
        assertEquals(300L, batches.single().rows.single().totalForegroundMillis)
    }

    @Test fun revocationPreventsQueryAndMarksIncomplete() = runBlocking {
        val sessions = MonitoringRepository()
        val token = checkNotNull(sessions.reserve(100))
        sessions.running(token)
        var incomplete = false
        MonitoringPoller(
            sessions, { UsageAccessStatus.NOT_GRANTED }, { _, _ -> error("Unexpected query") },
            { 500 }, { 1 }, { UsageStatisticsSession(it, { error("Unexpected write") }, { incomplete = true }) },
        ).run(token, 100)
        assertTrue(incomplete)
    }

    @Test fun queryGapDropsUnconfirmedInterval() = runBlocking {
        val batches = mutableListOf<UsageBatch>()
        val session = UsageStatisticsSession(100, { batches.add(it) }, {}, { utc })
        session.accept(listOf(front("a", 100)), 0, 500, 100, false)
        session.onGap()
        session.accept(listOf(front("b", 600)), 400, 900, 100, false)
        session.accept(emptyList(), 800, 1_200, 100, false)
        assertEquals(300L, batches.single().rows.single().totalForegroundMillis)
    }

    @Test fun storageFailureRetriesExactlyTheSameBatch() = runBlocking {
        val batches = mutableListOf<UsageBatch>()
        val session = UsageStatisticsSession(100, {
            batches.add(it)
            if (batches.size == 1) error("Storage failure after an ambiguous commit")
        }, {}, { utc })
        assertTrue(runCatching { session.accept(listOf(front("a", 100)), 0, 500, 100, false) }.isFailure)
        session.onGap()
        session.accept(emptyList(), 400, 900, 100, false)
        assertEquals(2, batches.size)
        assertEquals(batches.first(), batches.last())
    }

    @Test fun midnightSplitsDurationAndLaunchOnlyBelongsToFirstDay() {
        val midnight = Instant.parse("2026-12-12T00:00:00Z").toEpochMilli()
        val tracker = UsageAccumulator(midnight - 200, utc)
        val rows = tracker.consume(listOf(front("a", midnight - 100)), midnight + 150, midnight + 150)!!
        assertEquals(listOf("2026-12-11", "2026-12-12"), rows.map { it.usageDate })
        assertEquals(listOf(100L, 150L), rows.map { it.totalForegroundMillis })
        assertEquals(listOf(1L, 0L), rows.map { it.launchCount })
    }

    @Test fun dayAndSevenDaySummariesAreCalendarRanges() {
        val today = LocalDate.parse("2026-12-12")
        val rows = listOf(row("a", "2026-12-12", 120), row("a", "2026-12-06", 130), row("b", "2026-12-05", 999))
        assertEquals(120L, summarize(rows, today, today).durationMillis)
        val week = summarize(rows, today.minusDays(6), today)
        assertEquals(250L, week.durationMillis)
        assertEquals(2L, week.launches)
    }

    @Test fun timezoneChangePreservesOldDayAndUsesNewZoneAfterGap() = runBlocking {
        val time = Instant.parse("2026-12-12T01:00:00Z").toEpochMilli()
        var zone = utc
        val batches = mutableListOf<UsageBatch>()
        val session = UsageStatisticsSession(time, { batches.add(it) }, {}, { zone })
        session.accept(listOf(front("a", time)), time, time + 300, 100, false)
        zone = ZoneId.of("America/New_York")
        session.accept(emptyList(), time + 200, time + 500, 100, false)
        session.accept(listOf(front("b", time + 600)), time + 400, time + 900, 100, false)
        assertEquals(listOf("2026-12-12", "2026-12-11"), batches.map { it.rows.single().usageDate })
    }

    @Test fun clockRollbackAndForwardDoNotManufactureDuration() = runBlocking {
        val batches = mutableListOf<UsageBatch>()
        val session = UsageStatisticsSession(1_000, { batches.add(it) }, {}, { utc })
        session.accept(listOf(front("a", 1_000)), 0, 1_500, 100, false)
        session.accept(emptyList(), 0, 800, 100, true)
        session.accept(emptyList(), 0, 900_000, 100, true)
        session.accept(listOf(front("b", 900_100)), 899_900, 900_500, 100, false)
        assertEquals(listOf(400L, 300L), batches.map { it.rows.single().totalForegroundMillis })
    }

    @Test fun daylightSavingDayUsesActualElapsedMillis() {
        val zone = ZoneId.of("America/New_York")
        val day = LocalDate.parse("2026-03-08")
        val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val rows = UsageAccumulator(start, zone).consume(listOf(front("a", start)), end, end)!!
        assertEquals(23 * 3_600_000L, rows.single().totalForegroundMillis)
    }

    @Test fun mostUsedTieIsStableAndMissingMetadataDoesNotExcludePackage() {
        val today = LocalDate.parse("2026-12-12")
        val summary = summarize(listOf(row("z.unknown", today.toString(), 500), row("a.unknown", today.toString(), 500)), today, today)
        assertEquals("a.unknown", summary.mostUsed?.packageName)
        assertEquals(2, summary.apps.size)
        assertEquals("<1s", formatUsageDuration(500))
    }

    @Test fun databasePersistsAndRetryCannotReapplyAnOlderSessionsBatch() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "usage-test-${UUID.randomUUID()}.db"
        val file = File(context.noBackupFilesDir, name)
        try {
            val batch = UsageBatch("first", 1, listOf(row("a", "2026-12-12", 500)))
            UsageStatisticsDatabase.open(context, name).withDatabase { db ->
                assertTrue(db.usage().read("2026-12-12", "2026-12-12").isEmpty())
                db.usage().apply(batch)
                db.usage().apply(UsageBatch("second", 1, listOf(row("a", "2026-12-12", 100))))
            }
            assertTrue(file.exists())
            UsageStatisticsDatabase.open(context, name).withDatabase { db ->
                db.usage().apply(batch)
                val row = db.usage().read("2026-12-12", "2026-12-12").single()
                assertEquals(600L, row.totalForegroundMillis)
                assertEquals(2L, row.launchCount)
            }
        } finally {
            context.deleteDatabase(file.absolutePath)
        }
    }

    @Test fun concurrentTransactionsDoNotLoseIncrements() = runBlocking {
        val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
        androidx.room.Room.inMemoryDatabaseBuilder(context, UsageStatisticsDatabase::class.java).build().withDatabase { db ->
            val jobs = (1..12).map { id ->
                launch(Dispatchers.IO) {
                    val batch = UsageBatch("session-$id", 1, listOf(row("a", "2026-12-12", 250)))
                    db.usage().apply(batch)
                    db.usage().apply(batch)
                }
            }
            jobs.forEach { it.join() }
            val row = db.usage().read("2026-12-12", "2026-12-12").single()
            assertEquals(3_000L, row.totalForegroundMillis)
            assertEquals(12L, row.launchCount)
        }
    }

    private fun tracker() = UsageAccumulator(100, utc)
    private fun front(pkg: String, at: Long, activity: String = "A") = AppUsageEvent(AppUsageEventType.Foreground, at, pkg, activity)
    private fun back(pkg: String, at: Long, activity: String = "A") = AppUsageEvent(AppUsageEventType.Background, at, pkg, activity)
    private fun screen(type: AppUsageEventType, at: Long) = AppUsageEvent(type, at, null, null)
    private fun row(pkg: String, day: String, duration: Long) = DailyAppUsage(pkg, day, duration, 1, null, 1)

    private inline fun <T> UsageStatisticsDatabase.withDatabase(block: (UsageStatisticsDatabase) -> T): T =
        try {
            block(this)
        } finally {
            close()
        }
}

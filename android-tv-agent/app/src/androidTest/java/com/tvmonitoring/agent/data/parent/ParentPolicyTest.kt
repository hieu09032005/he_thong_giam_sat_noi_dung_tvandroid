package com.tvmonitoring.agent.data.parent

import android.database.sqlite.SQLiteDatabase
import androidx.test.platform.app.InstrumentationRegistry
import com.tvmonitoring.agent.data.model.AppTransition
import com.tvmonitoring.agent.data.model.MonitoringStatus
import com.tvmonitoring.agent.data.model.MonitoringUiState
import com.tvmonitoring.agent.data.model.UsageAccessStatus
import com.tvmonitoring.agent.data.repository.MonitoringRepository
import com.tvmonitoring.agent.data.statistics.DailyAppUsage
import com.tvmonitoring.agent.data.statistics.UsageStatisticsDatabase
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ParentPolicyTest {
    private val valid = "618204".toCharArray()
    private val other = "731602".toCharArray()
    private val day = "2026-12-13"
    private val time = Instant.parse("2026-12-13T00:00:00Z").toEpochMilli()

    @Test fun setupRejectsNonAsciiMismatchAndReplacement() = runBlocking {
        val storage = MemoryStorage()
        val auth = ParentAuthentication(storage, { 1 })
        assertEquals(ParentResult.Setup, auth.status())
        assertEquals(ParentResult.Invalid, auth.setup("１２３４５６".toCharArray(), valid))
        assertEquals(ParentResult.Mismatch, auth.setup(valid, other))
        assertNull(storage.state)
        assertEquals(ParentResult.Success, auth.setup(valid, valid))
        assertEquals(ParentResult.Locked, auth.setup(other, other))
        assertEquals(ParentResult.Success, auth.verify(valid))
    }

    @Test fun distinctSaltWithSamePinAndNoPlaintextVerifier() = runBlocking {
        val first = MemoryStorage()
        val second = MemoryStorage()
        assertEquals(ParentResult.Success, ParentAuthentication(first, { 1 }).setup(valid, valid))
        assertEquals(ParentResult.Success, ParentAuthentication(second, { 1 }).setup(valid, valid))
        assertFalse(first.state!!.salt.contentEquals(second.state!!.salt))
        assertFalse(first.state!!.verifier.contentEquals(second.state!!.verifier))
        assertEquals(32, first.state!!.verifier.size)
    }

    @Test fun failedChangeKeepsOldPinAndSuccessfulChangeReplacesIt() = runBlocking {
        val storage = MemoryStorage()
        val auth = ParentAuthentication(storage, { 1 })
        auth.setup(valid, valid)
        storage.writeFails = true
        assertEquals(ParentResult.StorageFailure, auth.change(valid, other, other))
        assertEquals(ParentResult.StorageFailure, auth.verify(valid))
        storage.writeFails = false
        assertEquals(ParentResult.Success, auth.verify(valid))
        assertEquals(ParentResult.Success, auth.change(valid, other, other))
        assertEquals(ParentResult.Incorrect, auth.verify(valid))
        assertEquals(ParentResult.Success, auth.verify(other))
    }

    @Test fun corruptAndMissingKeyNeverBecomeSetup() = runBlocking {
        val bad = MemoryStorage().apply { readFailure = BadCredential() }
        val missingKey = MemoryStorage().apply { readFailure = UnavailableParentKey() }
        val first = ParentAuthentication(bad, { 1 })
        val second = ParentAuthentication(missingKey, { 1 })
        assertEquals(ParentResult.Corrupt, first.status())
        assertEquals(ParentResult.Corrupt, first.setup(valid, valid))
        assertEquals(ParentResult.KeyUnavailable, second.status())
        assertEquals(ParentResult.KeyUnavailable, second.setup(valid, valid))
    }

    @Test fun lockoutSurvivesRecreationAndBootAndUsesElapsedTime() = runBlocking {
        val storage = MemoryStorage()
        var boot = 1
        var elapsed = 1_000L
        fun auth() = ParentAuthentication(storage, { boot }, { elapsed })
        auth().setup(valid, valid)
        repeat(4) { assertEquals(ParentResult.Incorrect, auth().verify(other)) }
        assertEquals(ParentResult.RateLimited, auth().verify(other))
        assertEquals(ParentResult.RateLimited, auth().verify(valid))
        boot++
        elapsed = 300
        assertEquals(ParentResult.RateLimited, auth().verify(valid))
        elapsed += ParentAuthentication.LOCK_MILLIS
        assertEquals(ParentResult.Success, auth().verify(valid))
        assertEquals(0, storage.state!!.failures)
    }

    @Test fun concurrentWrongPinsAreSerialized() = runBlocking {
        val storage = MemoryStorage()
        val auth = ParentAuthentication(storage, { 1 }, { 10 })
        auth.setup(valid, valid)
        val results = (1..6).map { async(Dispatchers.Default) { auth.verify(other) } }.map { it.await() }
        assertEquals(4, results.count { it == ParentResult.Incorrect })
        assertEquals(2, results.count { it == ParentResult.RateLimited })
        assertEquals(5, storage.state!!.failures)
    }

    @Test fun sessionExpiresAndBackgroundInvalidatesPendingAuthentication() {
        var now = 100L
        val session = ParentSession { now }
        assertFalse(session.authorized())
        val ticket = session.ticket()
        assertTrue(session.unlock(ticket))
        now += ParentSession.TIMEOUT
        assertFalse(session.authorized())
        session.lock()
        assertFalse(session.unlock(ticket))
        assertTrue(session.unlock(session.ticket()))
        session.lock()
        assertFalse(session.authorized())
    }

    @Test fun evaluationUsesRecordedMillisecondsAndHonorsDisabledAndUnknown() {
        val limited = policy()
        assertEquals(Evaluation.NO_POLICY, evaluatePolicy(null, 0, false))
        assertEquals(Evaluation.DISABLED, evaluatePolicy(limited.copy(isEnabled = false), 60_000, false))
        assertEquals(Evaluation.UNKNOWN, evaluatePolicy(limited, 59_999, true))
        assertEquals(Evaluation.ALLOWED, evaluatePolicy(limited, 59_999, false))
        assertEquals(Evaluation.LIMIT_REACHED, evaluatePolicy(limited, 60_000, true))
        assertEquals(Evaluation.LIMIT_REACHED, evaluatePolicy(limited, 60_001, true))
        assertEquals(Evaluation.RESTRICTED, evaluatePolicy(policy(PolicyType.ALWAYS_RESTRICTED), null, true))
    }

    @Test fun restrictionRequiresObservedAppAndProducesStableEpisodeKey() {
        val state = MonitoringUiState(MonitoringStatus.RUNNING, startedAt = time)
        val snapshot = PolicySnapshot(day, listOf(policy(PolicyType.ALWAYS_RESTRICTED)), emptyMap())
        val zone = ZoneId.of("UTC")
        assertTrue(violationsFor(snapshot, state, time, zone).isEmpty())
        val observed = state.copy(transitions = listOf(AppTransition(1, null, "example.app", time + 10)))
        val first = violationsFor(snapshot, observed, time + 20, zone).single()
        assertEquals(first.deduplicationKey, violationsFor(snapshot, observed, time + 30, zone).single().deduplicationKey)
        assertTrue(violationsFor(snapshot, observed.copy(status = MonitoringStatus.PERMISSION_REQUIRED), time + 30, zone).isEmpty())
        assertTrue(violationsFor(snapshot, observed.copy(screenInteractive = false), time + 30, zone).isEmpty())
        assertTrue(violationsFor(snapshot.copy(day = "2026-12-14"), observed, time + 30, zone).isEmpty())
    }

    @Test fun dailyViolationRequiresCommittedEvidenceDuringCurrentSession() {
        val snapshot = PolicySnapshot(day, listOf(policy()), mapOf(
            "example.app" to DailyAppUsage("example.app", day, 60_000, 1, time + 10, time + 11),
        ))
        val zone = ZoneId.of("UTC")
        val running = MonitoringUiState(MonitoringStatus.RUNNING, startedAt = time)
        assertEquals("LIMIT_REACHED", violationsFor(snapshot, running, time + 20, zone).single().violationType)
        assertTrue(violationsFor(snapshot, running.copy(startedAt = time + 11), time + 20, zone).isEmpty())
    }

    @Test fun systemStopDoesNotNeedAParentSession() {
        val repository = MonitoringRepository()
        val token = checkNotNull(repository.reserve(time))
        repository.running(token)
        repository.stop(token, MonitoringStatus.PERMISSION_REQUIRED)
        assertEquals(MonitoringStatus.PERMISSION_REQUIRED, repository.state.value.status)
    }

    @Test fun stopNeedsCorrectPinAndLiveChallengeForThatMonitoringSession() = runBlocking {
        val auth = ParentAuthentication(MemoryStorage(), { 1 })
        auth.setup(valid, valid)
        val monitoring = MonitoringRepository()
        val controller = ParentStopController(auth, ParentSession { 1 }, monitoring)
        val first = checkNotNull(monitoring.reserve(time))
        monitoring.running(first)
        assertEquals(ParentResult.Incorrect, controller.authenticate(other, first) { true })
        assertTrue(monitoring.active(first))
        assertEquals(ParentResult.Success, controller.authenticate(valid, first) { false })
        assertTrue(monitoring.active(first))
        monitoring.stop(first)
        val second = checkNotNull(monitoring.reserve(time))
        monitoring.running(second)
        assertEquals(ParentResult.Success, controller.authenticate(valid, first) { true })
        assertTrue(monitoring.active(second))
        assertEquals(ParentResult.Success, controller.authenticate(valid, second) { true })
        assertFalse(monitoring.active(second))
    }

    @Test fun migrationPreservesUsageAndCheckpointAndPolicyChangesAreGuarded() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "policy-test-${UUID.randomUUID()}.db"
        val path = File(context.noBackupFilesDir, name)
        try {
            SQLiteDatabase.openOrCreateDatabase(path, null).use { old ->
                old.execSQL("CREATE TABLE daily_app_usage (packageName TEXT NOT NULL, usageDate TEXT NOT NULL, totalForegroundMillis INTEGER NOT NULL, launchCount INTEGER NOT NULL, lastUsedAt INTEGER, updatedAt INTEGER NOT NULL, PRIMARY KEY(packageName,usageDate))")
                old.execSQL("CREATE INDEX index_daily_app_usage_usageDate ON daily_app_usage (usageDate)")
                old.execSQL("CREATE TABLE usage_checkpoint (sessionId TEXT NOT NULL PRIMARY KEY, sequence INTEGER NOT NULL)")
                old.execSQL("INSERT INTO daily_app_usage VALUES ('example.app', '2026-12-13', 60000, 2, 100, 200)")
                old.execSQL("INSERT INTO usage_checkpoint VALUES ('session', 4)")
                old.version = 1
            }
            val db = UsageStatisticsDatabase.open(context, name)
            try {
                assertEquals(60_000L, db.usage().read(day, day).single().totalForegroundMillis)
                assertEquals(4L, db.usage().checkpoint("session")?.sequence)
                val session = ParentSession { 1 }
                val repo = PolicyRepository(context, { db }, session)
                assertTrue(runCatching { repo.save("example.app", PolicyType.DAILY_TIME_LIMIT, 1, true, null) }.isFailure)
                session.unlock(session.ticket())
                assertTrue(runCatching { repo.save(context.packageName, PolicyType.ALWAYS_RESTRICTED, null, true, null) }.isFailure)
                assertTrue(runCatching { repo.save("example.app", PolicyType.DAILY_TIME_LIMIT, 0, true, null) }.isFailure)
                repo.save("example.app", PolicyType.DAILY_TIME_LIMIT, 1, true, null)
                assertTrue(runCatching { repo.save("example.app", PolicyType.DAILY_TIME_LIMIT, 2, true, null) }.isFailure)
                val saved = checkNotNull(db.policies().find("example.app"))
                repo.save(saved.packageName, PolicyType.ALWAYS_RESTRICTED, null, false, saved.revision)
                val edited = checkNotNull(db.policies().find(saved.packageName))
                assertFalse(edited.isEnabled)
                assertTrue(edited.revision > saved.revision)
                repo.delete(edited)
                assertNull(db.policies().find(saved.packageName))
            } finally { db.close() }
        } finally { context.deleteDatabase(path.absolutePath) }
    }

    @Test fun concurrentViolationInsertionPersistsOneRowWithoutUnlockedUi() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "violations-test-${UUID.randomUUID()}.db"
        val path = File(context.noBackupFilesDir, name)
        try {
            val db = UsageStatisticsDatabase.open(context, name)
            try {
                val policy = policy(PolicyType.ALWAYS_RESTRICTED)
                db.policies().write(policy)
                val state = MonitoringUiState(
                    MonitoringStatus.RUNNING, startedAt = time,
                    transitions = listOf(AppTransition(1, null, policy.packageName, time + 10)),
                )
                val entries = violationsFor(PolicySnapshot(day, listOf(policy), emptyMap()), state, time, ZoneId.of("UTC"))
                val writes = (1..8).map { async(Dispatchers.IO) { db.policies().recordCurrent(entries) { true } } }
                writes.forEach { it.await() }
                assertEquals(1, db.policies().violationCount(day).first())
            } finally { db.close() }
            val reopened = UsageStatisticsDatabase.open(context, name)
            try { assertEquals(1, reopened.policies().violationCount(day).first()) }
            finally { reopened.close() }
        } finally { context.deleteDatabase(path.absolutePath) }
    }

    @Test fun serviceEvaluationObservesPolicyUpdatesWhileManagementIsLocked() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, UsageStatisticsDatabase::class.java).build()
        val parent = ParentSession { 1 }
        val repository = PolicyRepository(context, { db }, parent)
        val now = System.currentTimeMillis()
        val currentDay = LocalDate.now().toString()
        val monitoring = MutableStateFlow(MonitoringUiState(
            MonitoringStatus.RUNNING, startedAt = now - 100,
            transitions = listOf(AppTransition(1, null, "example.app", now)),
        ))
        val access = MutableStateFlow<UsageAccessStatus?>(UsageAccessStatus.GRANTED)
        val job = launch { repository.evaluateWhileRunning(monitoring, access) { true } }
        try {
            assertFalse(parent.authorized())
            db.policies().write(policy(PolicyType.ALWAYS_RESTRICTED).copy(updatedAt = now - 50))
            assertEquals(1, withTimeout(10_000) { db.policies().violationCount(currentDay).first { it == 1 } })
            monitoring.value = monitoring.value.copy(lastChecked = now + 1)
            assertEquals(1, db.policies().violationCount(currentDay).first())
        } finally {
            job.cancel()
            job.join()
            db.close()
        }
    }

    private fun policy(type: PolicyType = PolicyType.DAILY_TIME_LIMIT) =
        AppPolicy("example.app", type.name, if (type == PolicyType.DAILY_TIME_LIMIT) 60_000L else null,
            true, 1, time, time)

    private class MemoryStorage : ParentStorage {
        var state: PinRecord? = null
        var writeFails = false
        var readFailure: Exception? = null
        override fun read(): PinRecord? = readFailure?.let { throw it } ?: state
        override fun write(record: PinRecord) {
            if (writeFails) throw IOException()
            state = record
        }
    }
}

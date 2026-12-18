package com.tvmonitoring.agent.data.backend

import androidx.test.platform.app.InstrumentationRegistry
import com.tvmonitoring.agent.data.model.ApplicationsSnapshot
import com.tvmonitoring.agent.data.model.ApplicationsUiState
import com.tvmonitoring.agent.data.model.UsageAccessStatus
import com.tvmonitoring.agent.data.monitoring.MonitoringPoller
import com.tvmonitoring.agent.data.provider.UsageAccessProvider
import com.tvmonitoring.agent.data.provider.UsageEventsProvider
import com.tvmonitoring.agent.data.repository.MonitoringRepository
import com.tvmonitoring.agent.data.statistics.UsageStatisticsSession
import com.tvmonitoring.agent.data.parent.Evaluation
import com.tvmonitoring.agent.data.parent.ParentSession
import com.tvmonitoring.agent.data.parent.PolicyRepository
import com.tvmonitoring.agent.data.parent.PolicyViolation
import com.tvmonitoring.agent.data.parent.evaluatePolicy
import com.tvmonitoring.agent.data.provider.DeviceInfoProvider
import com.tvmonitoring.agent.data.provider.PackageManagerInstalledAppProvider
import com.tvmonitoring.agent.data.statistics.DailyAppUsage
import com.tvmonitoring.agent.data.statistics.UsageBatch
import com.tvmonitoring.agent.data.statistics.UsageStatisticsDatabase
import java.io.File
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BackendCoordinatorTest {
    // The optional host fixture owns both parent accounts. The TV receives only one-time codes.
    @Test fun syncOfflineRevocationAndNewOwner() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val live = args.containsKey("be05First")
        val observe = live && args.getString("be05Observe") == "true"
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val id = UUID.randomUUID().toString()
        val name = "be05-$id"
        val vault = BackendCredentialStore(context, name)
        val db = UsageStatisticsDatabase.open(context, "$name.db")
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val server = if (live) null else MockWebServer()
        val endpoint = server?.url("/") ?: "http://10.0.2.2:18085/".toHttpUrl()
        var address = endpoint
        val parent = ParentSession()
        val repo = PolicyRepository(context, { db }, parent)
        val apps = PackageManagerInstalledAppProvider(context.packageManager).load()
        val metrics = context.resources.displayMetrics
        val info = DeviceInfoProvider(context).read(metrics.widthPixels, metrics.heightPixels)
        var online = true
        fun coordinator() = BackendSyncCoordinator(scope, { address }, vault, BackendAgentClient(),
            { db }, repo, { info }, { ApplicationsUiState.Ready(ApplicationsSnapshot(apps)) },
            { id }, { online }, parent::authorized)
        fun respond(body: String) = server?.enqueue(MockResponse().setBody(body))
        fun preparePair(device: Int) {
            respond("""{"deviceId":$device,"agentId":"$id","deviceToken":"dev_${"a".repeat(43)}","tokenType":"Bearer"}""")
            respond("""{"id":$device,"agentId":"$id","deviceName":"Test TV"}""")
            respond("""{"status":"SYNCED","deviceId":$device,"policyRevision":0,"policiesChanged":false}""")
        }
        suspend fun pair(client: BackendSyncCoordinator, code: String) {
            client.pair(code, info.model).getOrThrow()
            val result = withTimeout(25_000) { client.state.first { it.lastSyncAt != null || it.error != null } }
            assertEquals(result.error, PairingStatus.PAIRED, result.status)
        }
        try {
            val day = LocalDate.now().toString()
            val now = System.currentTimeMillis()
            fun batch(key: String, owner: Long, millis: Long) = UsageBatch(key, 1,
                listOf(DailyAppUsage("com.example.usage", day, millis, 1, now, now)), owner)
            db.usage().apply(batch("before", 0, 7000))
            val first = coordinator()
            assertTrue(first.pair("001234", info.model).isFailure)
            parent.unlock(parent.ticket())
            preparePair(7)
            pair(first, args.getString("be05First") ?: "001234")
            val firstId = first.state.value.deviceId
            assertTrue(first.pair("001234", info.model).isFailure)
            val restored = coordinator()
            withTimeout(10_000) { restored.state.first { it.deviceId == firstId } }
            address = "https://other.example/".toHttpUrl()
            assertTrue(restored.verify().isFailure)
            address = endpoint
            respond("""{"id":7,"agentId":"$id","deviceName":"Test TV"}""")
            restored.verify().getOrThrow()
            db.usage().apply(batch("late", 0, 2000))
            db.usage().apply(batch("late", 0, 2000))
            if (!observe) db.usage().apply(batch("new", 1, 1234))
            respond("""{"status":"SYNCED","deviceId":7,"policyRevision":1,"policiesChanged":true,"policies":[{"id":3,"packageName":"org.example.video","policyType":"ALWAYS_RESTRICTED","enabled":true,"version":1}]}""")
            withTimeout(60_000) {
                while (db.policies().all().isEmpty()) {
                    restored.syncNow().getOrThrow()
                    if (live) delay(600)
                }
            }
            val policy = db.policies().all().single()
            online = false
            assertTrue(restored.syncNow().isFailure)
            assertEquals(PairingStatus.OFFLINE, restored.state.value.status)
            assertEquals(Evaluation.RESTRICTED, evaluatePolicy(db.policies().find(policy.packageName), 0, false))
            val event = if (observe) {
                // Launch the test package from the host. Only observe this test window and this package.
                val access = UsageAccessProvider(context)
                assertEquals(UsageAccessStatus.GRANTED, access.check())
                val provider = UsageEventsProvider(context)
                val sessions = MonitoringRepository()
                val start = System.currentTimeMillis()
                val token = checkNotNull(sessions.reserve(start))
                check(sessions.running(token))
                val poller = MonitoringPoller(sessions, { access.check() }, { from, to ->
                    provider.query(maxOf(start, from), to).filter {
                        it.packageName == policy.packageName || it.packageName == null
                    }
                }, System::currentTimeMillis, android.os.SystemClock::elapsedRealtime) {
                    UsageStatisticsSession(it, { b -> db.usage().apply(b.copy(sessionGeneration = 1)) }, {})
                }
                val monitor = scope.launch { poller.run(token, start) }
                val evaluator = scope.launch {
                    repo.evaluateWhileRunning(sessions.state, flowOf(access.check())) { sessions.active(token) }
                }
                try {
                    withTimeout(45_000) {
                        db.usage().observe(day, day).first { rows ->
                            rows.any { it.packageName == policy.packageName && it.launchCount > 0 && it.totalForegroundMillis > 0 }
                        }
                        while (db.policies().pendingViolations(1, 10).isEmpty()) delay(200)
                    }
                    null
                } finally {
                    sessions.stop(token)
                    monitor.cancelAndJoin()
                    evaluator.cancelAndJoin()
                }
            } else {
                PolicyViolation(packageName = policy.packageName, policyRevision = policy.revision,
                    violationType = "RESTRICTED", usageDate = day, usedMillis = 0, limitMillis = null,
                    detectedAt = System.currentTimeMillis(), deduplicationKey = id, pairingGeneration = 1)
                    .also { db.policies().recordCurrent(listOf(it)) { true } }
            }
            online = true
            respond("""{"status":"SYNCED","deviceId":7,"policyRevision":1,"policiesChanged":false}""")
            restored.syncNow().getOrThrow()
            if (event != null) db.policies().recordCurrent(listOf(event)) { true }
            assertTrue(db.policies().pendingViolations(1, 10).isEmpty())
            server?.enqueue(MockResponse().setResponseCode(401))
            withTimeout(60_000) {
                while (restored.state.value.status != PairingStatus.AUTH_INVALID) {
                    if (live) delay(700)
                    restored.syncNow()
                }
            }
            assertTrue(restored.syncNow().isFailure)
            assertEquals(policy, db.policies().find(policy.packageName))
            restored.clearAssociation().getOrThrow()
            preparePair(8)
            pair(restored, args.getString("be05Second") ?: "000002")
            assertNotEquals(firstId, restored.state.value.deviceId)
            assertEquals(2L, restored.state.value.generation)
            assertTrue(db.policies().all().isEmpty())
            assertEquals(if (observe) 9000L else 10234L,
                db.usage().readAll().single { it.packageName == "com.example.usage" }.totalForegroundMillis)
            if (server != null) {
                val calls = List(server.requestCount) { server.takeRequest() }
                val syncs = calls.filter { it.path!!.endsWith("/sync") }.map { JSONObject(it.body.readUtf8()) }
                assertFalse(syncs.first().has("dailyUsage"))
                assertEquals(1234L, syncs[1].getJSONArray("dailyUsage").getJSONObject(0).getLong("totalForegroundMillis"))
                assertEquals(1, syncs[2].getJSONArray("policyViolations").length())
                assertFalse(syncs.last().has("dailyUsage"))
                assertFalse(syncs.last().has("policyViolations"))
                assertEquals(5, syncs.size)

                // An offline TV edit must survive a dropped ACK and be retried with the same ID.
                val pkg = "org.example.video"
                online = false
                repo.save(pkg, com.tvmonitoring.agent.data.parent.PolicyType.ALWAYS_RESTRICTED, null, true, null)
                assertTrue(restored.syncNow().isFailure)
                val draft = db.policies().pending(2).single()
                online = true
                val unchanged = """{"status":"SYNCED","deviceId":8,"policyRevision":0,"policiesChanged":false}"""
                val snapshot = """{"status":"SYNCED","deviceId":8,"policyRevision":1,"policiesChanged":true,"policies":[{"id":13,"packageName":"$pkg","policyType":"ALWAYS_RESTRICTED","enabled":true,"version":1}]}"""
                respond(unchanged)
                respond(snapshot)
                assertTrue(restored.syncNow().isFailure)
                assertEquals(draft, db.policies().pending(2).single())
                respond(snapshot)
                respond(JSONObject(snapshot).put("acknowledgedMutationId", draft.mutationId).toString())
                restored.syncNow().getOrThrow()
                repeat(2) {
                    server.takeRequest()
                    val mutation = JSONObject(server.takeRequest().body.readUtf8()).getJSONObject("policyMutation")
                    assertEquals("CREATE", mutation.getString("operation"))
                    assertEquals(draft.mutationId, mutation.getString("mutationId"))
                }
                assertTrue(db.policies().pending(2).isEmpty())
                val confirmed = checkNotNull(db.policies().find(pkg))
                assertEquals(13L, confirmed.backendPolicyId)
                repo.delete(confirmed)
                val deleted = """{"status":"SYNCED","deviceId":8,"policyRevision":2,"policiesChanged":true,"policies":[]}"""
                respond(deleted)
                server.enqueue(MockResponse().setResponseCode(409))
                respond(deleted)
                restored.syncNow().getOrThrow()
                val conflict = db.policies().sources(pkg).single()
                assertEquals("CONFLICT", conflict.source)
                repo.resolve(conflict, null, false)
                assertTrue(db.policies().all().isEmpty())
            }
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
            server?.shutdown()
            db.close()
            vault.clear { true }
            context.deleteDatabase(File(context.noBackupFilesDir, "$name.db").absolutePath)
        }
    }
}

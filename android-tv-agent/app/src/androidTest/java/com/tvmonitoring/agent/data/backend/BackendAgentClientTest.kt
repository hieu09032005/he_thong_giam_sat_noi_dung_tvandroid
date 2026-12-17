package com.tvmonitoring.agent.data.backend

import com.tvmonitoring.agent.data.model.DeviceInfo
import com.tvmonitoring.agent.data.model.InstalledAppInfo
import com.tvmonitoring.agent.data.statistics.DailyAppUsage
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
class BackendAgentClientTest {
    @Test fun pairingVerificationAndSyncUseTheActualContracts() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"deviceId":7,"agentId":"11111111-1111-4111-8111-111111111111","deviceToken":"dev_test","tokenType":"Bearer"}"""))
            server.enqueue(MockResponse().setBody("""{"id":7,"agentId":"11111111-1111-4111-8111-111111111111","deviceName":"Living room"}"""))
            server.enqueue(MockResponse().setBody("""{"status":"SYNCED","deviceId":7,"serverTime":"2026-12-18T00:00:00Z","policyRevision":3,"policiesChanged":true,"policies":[{"id":9,"packageName":"com.example.tv","policyType":"DAILY_TIME_LIMIT","dailyLimitMinutes":30,"enabled":true,"version":2}]}"""))
            val client = BackendAgentClient()
            val url = server.url("/prefix/")
            val agent = "11111111-1111-4111-8111-111111111111"
            val credential = client.pair(url, "001234", agent, "Living room")
            assertEquals(7L, credential.deviceId)
            val pairRequest = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS))
            assertEquals("001234", JSONObject(pairRequest.body.readUtf8()).getString("pairingCode"))
            assertNull(pairRequest.getHeader("Authorization"))
            client.verify(credential)
            assertFalse(requireNotNull(server.takeRequest(2, TimeUnit.SECONDS)).getHeader("Authorization").isNullOrBlank())
            val result = client.sync(credential, JSONObject().put("knownPolicyRevision", 2))
            assertEquals(3L, result.policyRevision)
            assertTrue(result.policiesChanged)
            assertEquals(1, result.policies?.size)
        }
    }

    @Test fun payloadUsesRequestTimestampTypesAndKeepsEmptyInventoryComplete() {
        val client = BackendAgentClient()
        val info = client.deviceInfo(
            DeviceInfo("Google", "google", "TV", "raven", "16", 36, listOf("x86_64"), 4,
                1_000L, 500L, 2_000L, 1_000L, 1920, 1080, true),
            "2026-12-18T00:00:00Z",
        )
        val inventory = client.inventory(
            listOf(InstalledAppInfo("TV", "com.example.tv", "1.0", 1, false, false, true, 1_000L, 2_000L, true, false)),
            "2026-12-18T00:00:00Z",
        )
        assertEquals("2026-12-18T00:00:00Z", info.getString("capturedAt"))
        val app = inventory.getJSONArray("applications").getJSONObject(0)
        assertEquals(1000L, app.getLong("firstInstallAt"))
        assertEquals(2000L, app.getLong("lastUpdateAt"))
        val row = DailyAppUsage("com.example.tv", "1970-01-01", 500, 1, 1000, 2000)
        assertEquals("1970-01-01T00:00:01Z", client.usage(listOf(row)).getJSONObject(0).getString("lastUsedAt"))
        assertEquals("2026-12-18T00:00:00Z", client.inventory(emptyList(), "2026-12-18T00:00:00Z").getString("capturedAt"))
        assertEquals(0, client.inventory(emptyList(), "2026-12-18T00:00:00Z").getJSONArray("applications").length())
    }
}

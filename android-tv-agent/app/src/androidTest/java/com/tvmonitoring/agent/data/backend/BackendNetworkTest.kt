package com.tvmonitoring.agent.data.backend

import android.security.NetworkSecurityPolicy
import androidx.test.platform.app.InstrumentationRegistry
import com.tvmonitoring.agent.data.parent.ParentSession
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.*
import org.junit.Test

class BackendNetworkTest {
    private val release = BackendUrlPolicy(false)
    private val debug = BackendUrlPolicy(true)

    @Test fun validatesHttpsAndNormalizesPath() {
        assertEquals("https://example.test:8443/prefix/", release.normalize(" https://example.test:8443/prefix ")?.toString())
        assertEquals("https://192.0.2.4/", release.normalize("https://192.0.2.4")?.toString())
    }

    @Test fun debugHttpIsRestrictedToLocalHostsByAppAndAndroid() {
        assertNotNull(debug.normalize("http://10.0.2.2:8181"))
        assertNotNull(debug.normalize("http://127.0.0.1:8181/"))
        assertNull(debug.normalize("http://example.test/"))
        assertNull(release.normalize("http://localhost/"))
        val security = NetworkSecurityPolicy.getInstance()
        assertTrue(security.isCleartextTrafficPermitted("localhost"))
        assertTrue(security.isCleartextTrafficPermitted("10.0.2.2"))
        assertFalse(security.isCleartextTrafficPermitted("example.test"))
    }

    @Test fun rejectsMalformedUrlsSchemesUserInfoQueriesAndFragments() {
        listOf(
            "no url", "https://", "ftp://example.test/", "https://example.test:99999",
            "https://user:password@example.test", "https://@example.test", "https://example.test?",
            "https://example.test#top", "https://example.test/a b", "https://example.test\\other",
        ).forEach { assertNull(it, debug.normalize(it)) }
    }

    @Test fun healthUsesOnlyAnAnonymousGetAndChecksTheNormalizedBasePath() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"status":"UP","ignored":true}"""))
            val url = server.url("/prefix/")
            assertEquals(HealthStatus.Connected, BackendHealthClient().check(url).status)
            val request = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS))
            assertEquals("GET", request.method)
            assertEquals("/prefix/api/v1/health", request.path)
            assertEquals(0L, request.bodySize)
            assertNull(request.getHeader("Authorization"))
            assertNull(request.getHeader("Cookie"))
            assertNull(request.getHeader("X-Agent-ID"))
        }
    }

    @Test fun mapsServerErrorsAndDoesNotFollowRedirects() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(503))
            server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", server.url("/other")))
            val client = BackendHealthClient()
            assertEquals(HealthResult(HealthStatus.ServerError, 503), client.check(server.url("/")))
            assertEquals(HealthResult(HealthStatus.ServerError, 302), client.check(server.url("/")))
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun rejectsInvalidJsonHtmlOversizedResponsesAndWrongHealthStatus() = runBlocking {
        MockWebServer().use { server ->
            val client = BackendHealthClient()
            for (body in listOf("{bad", "<html>UP</html>", """{"status":"DOWN"}""", """{"status":true}""", " ".repeat(8_193))) {
                server.enqueue(MockResponse().setBody(body))
                assertEquals(HealthStatus.InvalidResponse, client.check(server.url("/")).status)
            }
        }
    }

    @Test fun timeoutAndRefusedConnectionAreDistinct() = runBlocking {
        val server = MockWebServer()
        val url = server.url("/")
        server.use {
            it.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            assertEquals(HealthStatus.Timeout, BackendHealthClient(900).check(url).status)
        }
        assertEquals(HealthStatus.ConnectionFailed, BackendHealthClient(900).check(url).status)
    }

    @Test fun cancelsNetworkRequestWhileReadingResponse() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"status":"UP"}""").setBodyDelay(5, TimeUnit.SECONDS))
            val job = async(Dispatchers.IO) { BackendHealthClient().check(server.url("/")) }
            assertNotNull(withContext(Dispatchers.IO) { server.takeRequest(3, TimeUnit.SECONDS) })
            withTimeout(2_000) { job.cancelAndJoin() }
            assertTrue(job.isCancelled)
        }
    }

    @Test fun persistsUrlOnlyWhileAuthorizedAndNeverTestsOnSave() = runBlocking(Dispatchers.Main) {
        val file = fixture()
        try {
            var calls = 0
            val session = ParentSession()
            val connection = BackendConnection(this, debug, BackendUrlStorage(file), session,
                { calls++; HealthResult(HealthStatus.Connected) }, { NetworkStatus.LocalOrUnvalidated })
            withTimeout(2_000) { connection.state.first { !it.loading } }
            val address = "https://example.test:8443"
            connection.save(address)
            assertNull(connection.state.value.url)
            session.unlock(session.ticket())
            connection.save(address)
            val saved = withTimeout(2_000) { connection.state.first { it.url != null } }
            assertEquals("https://example.test:8443/", saved.url.toString())
            assertEquals(0, calls)
            val restarted = BackendConnection(this, debug, BackendUrlStorage(file), session,
                { calls++; HealthResult(HealthStatus.Connected) }, { NetworkStatus.LocalOrUnvalidated })
            assertEquals(saved.url, withTimeout(2_000) { restarted.state.first { !it.loading } }.url)
        } finally {
            file.delete()
        }
    }

    @Test fun connectionStateIgnoresCancelledOldUrlAndCanRetryWithoutValidatedInternet() = runBlocking(Dispatchers.Main) {
        val file = fixture()
        try {
            val oldStarted = CompletableDeferred<Unit>()
            val oldReply = CompletableDeferred<Unit>()
            val session = ParentSession().also { it.unlock(it.ticket()) }
            val connection = BackendConnection(this, debug, BackendUrlStorage(file), session, { url ->
                if (url.host == "old.example.test") {
                    oldStarted.complete(Unit)
                    withContext(NonCancellable) { oldReply.await() }
                }
                HealthResult(HealthStatus.Connected)
            }, { NetworkStatus.LocalOrUnvalidated }, { 123L })
            val old = "https://old.example.test/"
            val next = "https://new.example.test/"
            withTimeout(2_000) { connection.state.first { !it.loading } }
            connection.save(old)
            try {
                withTimeout(2_000) { connection.state.first { it.url.toString() == old && !it.saving } }
                connection.test(old)
                withTimeout(2_000) { oldStarted.await() }
                assertEquals(HealthStatus.Checking, connection.state.value.health.status)
                assertFalse(canTestBackend(connection.state.value, debug.normalize(old)))
                connection.save(next)
                val reset = withTimeout(2_000) { connection.state.first { it.url.toString() == next && !it.saving } }
                assertEquals(HealthStatus.NotTested, reset.health.status)
                assertNull(reset.lastSuccess)
                assertFalse(canTestBackend(reset, debug.normalize(old)))
                assertTrue(canTestBackend(reset, debug.normalize(next)))
                oldReply.complete(Unit)
                connection.test(next)
                assertEquals(123L, withTimeout(2_000) { connection.state.first { it.health.status == HealthStatus.Connected } }.lastSuccess)
            } finally {
                oldReply.complete(Unit)
            }
        } finally {
            file.delete()
        }
    }

    private fun fixture(): File = File.createTempFile(
        "backend-test", ".url", InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,
    )
}

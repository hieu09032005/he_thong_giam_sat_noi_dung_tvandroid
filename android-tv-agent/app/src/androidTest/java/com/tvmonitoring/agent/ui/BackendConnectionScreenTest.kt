package com.tvmonitoring.agent.ui

import android.net.ConnectivityManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import com.tvmonitoring.agent.data.backend.BackendConnection
import com.tvmonitoring.agent.MonitoringDependencies
import com.tvmonitoring.agent.data.backend.BackendNetwork
import com.tvmonitoring.agent.data.backend.BackendUrlPolicy
import com.tvmonitoring.agent.data.backend.BackendUrlStorage
import com.tvmonitoring.agent.data.backend.HealthResult
import com.tvmonitoring.agent.data.backend.HealthStatus
import com.tvmonitoring.agent.data.backend.NetworkStatus
import com.tvmonitoring.agent.data.parent.ParentSession
import com.tvmonitoring.agent.ui.screen.BackendConnectionScreen
import com.tvmonitoring.agent.ui.theme.TVMonitoringAgentTheme
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Rule
import org.junit.Test

class BackendConnectionScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test fun testButtonRequiresSavedUrlAndIsDisabledWhileChecking() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fixture = File.createTempFile("backend-ui", ".url", context.cacheDir)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val reply = CompletableDeferred<HealthResult>()
        val session = ParentSession().also { it.unlock(it.ticket()) }
        val connection = BackendConnection(scope, BackendUrlPolicy(false), BackendUrlStorage(fixture), session,
            { reply.await() }, { NetworkStatus.Validated })
        val network = BackendNetwork(context.getSystemService(ConnectivityManager::class.java))
        val first = FocusRequester()
        val sidebar = FocusRequester()
        try {
            compose.setContent {
                TVMonitoringAgentTheme {
                    BackendConnectionScreen(connection, network, MonitoringDependencies.get(context).backendSync(),
                        android.os.Build.MODEL, first, sidebar)
                }
            }
            compose.waitUntil { !connection.state.value.loading }
            compose.onNodeWithText("Test Connection").assertIsNotEnabled()
            val url = "https://example.test/"
            compose.runOnIdle { connection.save(url) }
            compose.waitUntil { connection.state.value.url != null && !connection.state.value.saving }
            compose.onNodeWithText("Test Connection").assertIsEnabled()
            compose.runOnIdle { connection.test(url) }
            compose.onNodeWithText("Test Connection").assertIsNotEnabled()
            reply.complete(HealthResult(HealthStatus.ConnectionFailed))
            compose.waitUntil { connection.state.value.health.status == HealthStatus.ConnectionFailed }
            compose.onNodeWithText("Test Connection").assertIsEnabled()
        } finally {
            scope.cancel()
            fixture.delete()
        }
    }
}

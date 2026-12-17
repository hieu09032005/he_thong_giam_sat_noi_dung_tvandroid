package com.tvmonitoring.agent

import android.os.Bundle
import android.content.Intent
import android.os.SystemClock
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import com.tvmonitoring.agent.data.model.AgentIdentity
import com.tvmonitoring.agent.data.applock.AccessibilityAccess
import com.tvmonitoring.agent.data.model.MonitoringStatus
import com.tvmonitoring.agent.data.model.UsageAccessStatus
import com.tvmonitoring.agent.data.monitoring.monitoringMessage
import com.tvmonitoring.agent.data.provider.DeviceInfoProvider
import com.tvmonitoring.agent.data.provider.AppIconProvider
import com.tvmonitoring.agent.data.provider.PackageManagerInstalledAppProvider
import com.tvmonitoring.agent.data.parent.ParentResult
import com.tvmonitoring.agent.data.repository.AgentIdentityRepository
import com.tvmonitoring.agent.data.repository.InstalledAppRepository
import com.tvmonitoring.agent.data.repository.SettingsNotice
import com.tvmonitoring.agent.service.AppUsageMonitoringService
import com.tvmonitoring.agent.service.readAccessibilityAccess
import com.tvmonitoring.agent.ui.navigation.UsageAccessSettingsNavigator
import com.tvmonitoring.agent.ui.navigation.AgentDestination
import com.tvmonitoring.agent.ui.screen.AgentMainScreen
import com.tvmonitoring.agent.ui.screen.GateMode
import com.tvmonitoring.agent.ui.screen.ParentGateScreen
import com.tvmonitoring.agent.ui.theme.TVMonitoringAgentTheme
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private var identityResult by mutableStateOf<Result<AgentIdentity>?>(null)
    private val monitoring by lazy { MonitoringDependencies.get(this) }
    private val usageAccess get() = monitoring.usageAccess
    private val usageSettings by lazy { UsageAccessSettingsNavigator(::startActivity) }
    private val parentSession get() = monitoring.parentSession
    private var credential by mutableStateOf<ParentResult?>(null)
    private var gateError by mutableStateOf<ParentResult?>(null)
    private var challenge by mutableStateOf<GateMode?>(null)
    private var gateVersion by mutableStateOf(0)
    private var busy by mutableStateOf(false)
    private var changeReady by mutableStateOf(false)
    private var stopToken: Long? = null
    private var accessibility by mutableStateOf(AccessibilityAccess.Unavailable)
    private var accessibilityNotice by mutableStateOf<String?>(null)

    companion object {
        internal const val ACTION_AUTHENTICATE_STOP = "com.tvmonitoring.agent.AUTHENTICATE_STOP"
        internal const val EXTRA_MONITORING_TOKEN = "monitoring_token"
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleStopRequest(intent)
    }

    private fun handleStopRequest(intent: Intent?) {
        if (intent?.action != ACTION_AUTHENTICATE_STOP || credential == ParentResult.Setup) return
        val token = intent.getLongExtra(EXTRA_MONITORING_TOKEN, 0)
        if (monitoring.sessions.active(token)) {
            stopToken = token
            challenge = GateMode.Stop
            gateError = null
            gateVersion++
        }
    }

    override fun onPause() {
        lockParent()
        super.onPause()
    }

    override fun onDestroy() {
        monitoring.backendSync().stopPeriodic()
        super.onDestroy()
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        parentSession.touch()
    }

    private fun lockParent() {
        parentSession.lock()
        monitoring.cancelBackendCheck()
        resetChallenge()
    }

    private fun resetChallenge() {
        challenge = null
        gateError = null
        stopToken = null
        changeReady = false
        gateVersion++
    }

    private fun loadCredential() {
        if (busy) return
        lifecycleScope.launch {
            credential = monitoring.parentAuth.status()
            if (credential == ParentResult.Setup) resetChallenge()
        }
    }

    private fun submitPin(mode: GateMode, current: CharArray, first: CharArray, repeat: CharArray) {
        if (busy) {
            current.fill(' '); first.fill(' '); repeat.fill(' ')
            return
        }
        val ticket = parentSession.ticket()
        val request = gateVersion
        val requestedStop = stopToken
        busy = true
        gateError = null
        lifecycleScope.launch {
            try {
                val result = when (mode) {
                    GateMode.Setup -> monitoring.parentAuth.setup(first, repeat)
                    GateMode.Change -> {
                        if (!changeReady || !parentSession.authorized()) return@launch
                        monitoring.parentAuth.change(current, first, repeat)
                    }
                    GateMode.Stop -> monitoring.parentStop.authenticate(current, requestedStop ?: return@launch) {
                        gateVersion == request && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                    }
                    GateMode.Unlock -> monitoring.parentAuth.verify(current)
                }
                if (mode == GateMode.Setup && result == ParentResult.Success) credential = ParentResult.Locked
                if (gateVersion != request || !parentSession.current(ticket) ||
                    !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@launch
                if (result == ParentResult.Success) {
                    when (mode) {
                        GateMode.Stop -> Unit
                        GateMode.Change -> Toast.makeText(this@MainActivity, "PIN changed", Toast.LENGTH_SHORT).show()
                        else -> parentSession.unlock(ticket)
                    }
                    resetChallenge()
                } else {
                    if (mode == GateMode.Change) changeReady = false
                    if (result == ParentResult.Corrupt || result == ParentResult.KeyUnavailable ||
                        result == ParentResult.StorageFailure) {
                        lockParent()
                        credential = result
                    }
                    gateError = result
                }
            } finally {
                current.fill(' ')
                first.fill(' ')
                repeat.fill(' ')
                busy = false
            }
        }
    }

    private fun verifyCurrentPin(pin: CharArray) {
        if (busy || challenge != GateMode.Change || !parentSession.authorized()) {
            pin.fill(' ')
            return
        }
        val request = gateVersion
        busy = true
        gateError = null
        lifecycleScope.launch {
            try {
                val result = monitoring.parentAuth.verify(pin)
                if (request != gateVersion || !parentSession.authorized()) return@launch
                if (result == ParentResult.Success) {
                    changeReady = true
                } else {
                    if (result == ParentResult.Corrupt || result == ParentResult.KeyUnavailable ||
                        result == ParentResult.StorageFailure) {
                        lockParent()
                        credential = result
                    }
                    gateError = result
                }
            } finally {
                pin.fill(' ')
                busy = false
            }
        }
    }

    override fun onResume() {
        super.onResume()
        monitoring.statistics.updateDay()
        monitoring.policies.updateDay()
        refreshUsageAccess()
        refreshAccessibility()
        monitoring.backendSync().startWhileMonitoring { monitoring.sessions.state.value.active }
    }

    private fun refreshAccessibility() {
        accessibility = readAccessibilityAccess(this, monitoring.appLock.state.value.connected)
    }

    private fun openAccessibilitySettings(fallback: Boolean) {
        if (!parentSession.authorized()) return
        val opened = if (fallback) usageSettings.openAndroidSettings() else usageSettings.openAccessibility()
        accessibilityNotice = when {
            opened -> null
            fallback -> "Android Settings could not be opened. Use your TV's Settings menu."
            else -> "Accessibility Settings could not be opened from the agent."
        }
    }

    private fun refreshUsageAccess() {
        lifecycleScope.launch { usageAccess.refresh() }
    }

    private fun toggleMonitoring() {
        if (!parentSession.authorized()) return
        val sessions = monitoring.sessions
        if (sessions.state.value.active) {
            stopToken = sessions.currentToken()
            challenge = GateMode.Stop
            gateVersion++
            return
        }
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        val token = sessions.reserve(System.currentTimeMillis()) ?: return
        lifecycleScope.launch {
            var sent = false
            try {
                val permission = monitoring.checkAccess()
                if (!sessions.active(token)) return@launch
                if (permission != UsageAccessStatus.GRANTED) {
                    sessions.stop(token, MonitoringStatus.PERMISSION_REQUIRED, permission.monitoringMessage())
                } else if (parentSession.authorized() && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    sent = startForegroundService(AppUsageMonitoringService.startIntent(this@MainActivity, token)) != null
                    if (!sent) sessions.stop(token, MonitoringStatus.ERROR, "Android could not start the monitoring service.")
                }
            } catch (_: SecurityException) {
                sessions.stop(token, MonitoringStatus.ERROR, "Android denied the monitoring service start.")
            } catch (_: IllegalStateException) {
                sessions.stop(token, MonitoringStatus.ERROR, "Android did not allow the monitoring service to start.")
            } finally {
                if (!sent) sessions.stop(token)
            }
        }
    }

    private fun openUsageSettings() {
        if (!parentSession.authorized()) return
        val opened = usageSettings.openUsageAccess()
        usageAccess.reportSettingsNotice(if (opened) null else SettingsNotice.UsageSettingsUnavailable)
    }

    private fun openAndroidSettings() {
        if (!parentSession.authorized()) return
        val opened = usageSettings.openAndroidSettings()
        usageAccess.reportSettingsNotice(
            if (opened) null else SettingsNotice.AndroidSettingsUnavailable,
        )
    }

    @OptIn(ExperimentalTvMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        loadCredential()
        handleStopRequest(intent)
        val provider = DeviceInfoProvider(this)
        val applications = InstalledAppRepository(PackageManagerInstalledAppProvider(packageManager))
        monitoring.setApplicationState { applications.state.value }
        val appIcons = AppIconProvider(packageManager)
        val refreshApplications: () -> Unit = { lifecycleScope.launch { applications.refresh() } }
        refreshApplications()
        val identityRepository = AgentIdentityRepository.getInstance(applicationContext)
        lifecycleScope.launch {
            identityResult = identityRepository.load()
        }

        setContent {
            var destination by rememberSaveable { mutableStateOf(AgentDestination.Dashboard) }
            val deadline by parentSession.deadline.collectAsState()
            LaunchedEffect(deadline) {
                if (deadline > 0L) {
                    delay((deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
                    if (!parentSession.authorized()) lockParent()
                }
            }
            if (deadline == 0L || !parentSession.authorized() || challenge != null) {
                val mode = if (credential == ParentResult.Setup) GateMode.Setup else challenge ?: GateMode.Unlock
                TVMonitoringAgentTheme {
                    Surface(modifier = Modifier.fillMaxSize(), shape = RectangleShape) {
                        key(gateVersion) {
                            ParentGateScreen(
                                mode, credential, gateError, busy,
                                changeReady = changeReady,
                                verifyCurrentPin = ::verifyCurrentPin,
                                onSubmit = { current, first, repeat -> submitPin(mode, current, first, repeat) },
                                onCancel = {
                                    if (challenge != null) resetChallenge()
                                    else { lockParent(); moveTaskToBack(true) }
                                },
                                onRetry = { gateError = null; loadCredential() },
                            )
                        }
                    }
                }
                return@setContent
            }
            var displaySize by remember { mutableStateOf(IntSize.Zero) }
            val configuration = LocalConfiguration.current
            val applicationsState by applications.state.collectAsState()
            val permissionsState by usageAccess.state.collectAsState()
            val monitoringState by monitoring.sessions.state.collectAsState()
            val statisticsState by monitoring.statistics.state.collectAsState()
            val incompleteStatistics by monitoring.statistics.incomplete.collectAsState()
            val appLockState by monitoring.appLock.state.collectAsState()
            LaunchedEffect(appLockState.connected) { refreshAccessibility() }

            TVMonitoringAgentTheme {
                Surface(
                    modifier = Modifier.fillMaxSize().onSizeChanged { displaySize = it },
                    shape = RectangleShape,
                ) {
                    if (displaySize.width > 0 && displaySize.height > 0) {
                        val info = remember(displaySize, configuration) {
                            provider.read(displaySize.width, displaySize.height)
                        }
                        AgentMainScreen(
                            info, identityResult, applicationsState, appIcons, refreshApplications,
                            permissionsState, ::openUsageSettings, ::refreshUsageAccess, ::openAndroidSettings,
                            monitoringState, ::toggleMonitoring,
                            statisticsState, incompleteStatistics, monitoring.statistics::refresh,
                            monitoring.policies,
                            changePin = { if (parentSession.authorized()) { challenge = GateMode.Change; gateVersion++ } },
                            lockParent = ::lockParent,
                            destination = destination,
                            onDestinationChange = { destination = it },
                            accessibility = accessibility,
                            accessibilityNotice = accessibilityNotice,
                            openAccessibility = ::openAccessibilitySettings,
                            refreshAccessibility = ::refreshAccessibility,
                            appLockState = appLockState,
                            backendConnection = monitoring::backend,
                            backendNetwork = { monitoring.backendNetwork },
                            backendSync = monitoring::backendSync,
                            deviceName = info.model,
                        )
                    }
                }
            }
        }
    }
}

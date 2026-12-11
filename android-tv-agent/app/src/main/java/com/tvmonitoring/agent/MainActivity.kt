package com.tvmonitoring.agent

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.lifecycleScope
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import com.tvmonitoring.agent.data.model.AgentIdentity
import com.tvmonitoring.agent.data.provider.DeviceInfoProvider
import com.tvmonitoring.agent.data.provider.AppIconProvider
import com.tvmonitoring.agent.data.provider.PackageManagerInstalledAppProvider
import com.tvmonitoring.agent.data.provider.UsageAccessProvider
import com.tvmonitoring.agent.data.repository.AgentIdentityRepository
import com.tvmonitoring.agent.data.repository.InstalledAppRepository
import com.tvmonitoring.agent.data.repository.SettingsNotice
import com.tvmonitoring.agent.data.repository.UsageAccessRepository
import com.tvmonitoring.agent.ui.navigation.UsageAccessSettingsNavigator
import com.tvmonitoring.agent.ui.screen.AgentMainScreen
import com.tvmonitoring.agent.ui.theme.TVMonitoringAgentTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var identityResult by mutableStateOf<Result<AgentIdentity>?>(null)
    private val usageAccess by lazy { UsageAccessRepository(UsageAccessProvider(applicationContext)) }
    private val usageSettings by lazy { UsageAccessSettingsNavigator(::startActivity) }

    override fun onResume() {
        super.onResume()
        refreshUsageAccess()
    }

    private fun refreshUsageAccess() {
        lifecycleScope.launch { usageAccess.refresh() }
    }

    private fun openUsageSettings() {
        val opened = usageSettings.openUsageAccess()
        usageAccess.reportSettingsNotice(if (opened) null else SettingsNotice.UsageSettingsUnavailable)
    }

    private fun openAndroidSettings() {
        val opened = usageSettings.openAndroidSettings()
        usageAccess.reportSettingsNotice(
            if (opened) SettingsNotice.UsageSettingsUnavailable else SettingsNotice.AndroidSettingsUnavailable,
        )
    }

    @OptIn(ExperimentalTvMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val provider = DeviceInfoProvider(this)
        val applications = InstalledAppRepository(PackageManagerInstalledAppProvider(packageManager))
        val appIcons = AppIconProvider(packageManager)
        val refreshApplications: () -> Unit = { lifecycleScope.launch { applications.refresh() } }
        refreshApplications()
        val identityRepository = AgentIdentityRepository.getInstance(applicationContext)
        lifecycleScope.launch {
            identityResult = identityRepository.load()
        }

        setContent {
            var displaySize by remember { mutableStateOf(IntSize.Zero) }
            val configuration = LocalConfiguration.current
            val applicationsState by applications.state.collectAsState()
            val permissionsState by usageAccess.state.collectAsState()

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
                        )
                    }
                }
            }
        }
    }
}

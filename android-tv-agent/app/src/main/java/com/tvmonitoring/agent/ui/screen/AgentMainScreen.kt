package com.tvmonitoring.agent.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.tvmonitoring.agent.data.model.AgentIdentity
import com.tvmonitoring.agent.data.model.ApplicationsUiState
import com.tvmonitoring.agent.data.model.DeviceInfo
import com.tvmonitoring.agent.data.model.InstalledAppInfo
import com.tvmonitoring.agent.data.model.MonitoringUiState
import com.tvmonitoring.agent.data.provider.AppIconProvider
import com.tvmonitoring.agent.data.repository.PermissionsUiState
import com.tvmonitoring.agent.data.statistics.UsageStatisticsState
import com.tvmonitoring.agent.ui.component.AgentSidebar
import com.tvmonitoring.agent.ui.navigation.AgentDestination

internal const val REGISTRATION_STATUS = "Not registered"

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun AgentMainScreen(
    info: DeviceInfo,
    identityResult: Result<AgentIdentity>?,
    applicationsState: ApplicationsUiState,
    appIcons: AppIconProvider,
    refreshApplications: () -> Unit,
    permissionsState: PermissionsUiState,
    openUsageSettings: () -> Unit,
    refreshUsageAccess: () -> Unit,
    openAndroidSettings: () -> Unit,
    monitoringState: MonitoringUiState,
    toggleMonitoring: () -> Unit,
    statisticsState: UsageStatisticsState,
    incompleteStatistics: Boolean,
    refreshStatistics: () -> Unit,
) {
    val agentId = identityResult?.getOrNull()?.agentId
        ?: if (identityResult == null) "Loading…" else "Unavailable"
    var destination by rememberSaveable { mutableStateOf(AgentDestination.Dashboard) }
    val sidebarFocus = remember { AgentDestination.entries.associateWith { FocusRequester() } }
    val contentFocus = remember(destination) { FocusRequester() }
    val selectedSidebarFocus = sidebarFocus.getValue(destination)
    val inventory = remember(applicationsState.snapshot) {
        applicationsState.snapshot?.apps.orEmpty().associateBy { it.packageName }
    }
    val monitoring = monitoringState.withAppMetadata(inventory)

    LaunchedEffect(Unit) {
        selectedSidebarFocus.requestFocus()
    }
    BackHandler(enabled = destination == AgentDestination.UsageStatistics) {
        sidebarFocus.getValue(AgentDestination.Dashboard).requestFocus()
        destination = AgentDestination.Dashboard
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 40.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = "TVMonitoring Agent",
            style = MaterialTheme.typography.headlineMedium,
        )
        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            AgentSidebar(
                destination = destination,
                onSelect = { destination = it },
                itemFocus = sidebarFocus,
                contentFocus = contentFocus,
                modifier = Modifier.width(168.dp),
            )

            val contentModifier = Modifier.weight(1f)
            when (destination) {
                AgentDestination.Dashboard -> DashboardScreen(
                    info = info,
                    agentId = agentId,
                    applicationsState = applicationsState,
                    usageAccessLabel = permissionsState.statusLabel,
                    monitoring = monitoring,
                    statistics = statisticsState,
                    mostUsedAppName = (statisticsState as? UsageStatisticsState.Ready)
                        ?.today?.mostUsed?.packageName?.let { inventory[it]?.appName ?: it },
                    firstCardFocus = contentFocus,
                    sidebarFocus = selectedSidebarFocus,
                    modifier = contentModifier,
                )
                AgentDestination.DeviceInfo -> DeviceInfoScreen(
                    info = info,
                    agentId = agentId,
                    modifier = contentModifier,
                    firstRowFocus = contentFocus,
                    sidebarFocus = selectedSidebarFocus,
                )
                AgentDestination.Applications -> ApplicationsScreen(
                    state = applicationsState,
                    icons = appIcons,
                    onRefresh = refreshApplications,
                    contentFocus = contentFocus,
                    sidebarFocus = selectedSidebarFocus,
                    modifier = contentModifier,
                )
                AgentDestination.Permissions -> PermissionsScreen(
                    state = permissionsState,
                    openUsageSettings = openUsageSettings,
                    refresh = refreshUsageAccess,
                    openAndroidSettings = openAndroidSettings,
                    contentFocus = contentFocus,
                    sidebarFocus = selectedSidebarFocus,
                    modifier = contentModifier,
                )
                AgentDestination.Monitoring -> MonitoringScreen(
                    state = monitoring,
                    permissions = permissionsState,
                    inventory = inventory,
                    icons = appIcons,
                    toggle = toggleMonitoring,
                    openPermissions = {
                        sidebarFocus.getValue(AgentDestination.Permissions).requestFocus()
                        destination = AgentDestination.Permissions
                    },
                    contentFocus = contentFocus,
                    sidebarFocus = selectedSidebarFocus,
                    modifier = contentModifier,
                )
                AgentDestination.UsageStatistics -> UsageStatisticsScreen(
                    state = statisticsState,
                    status = monitoring.status,
                    incomplete = incompleteStatistics,
                    inventory = inventory,
                    icons = appIcons,
                    refresh = refreshStatistics,
                    contentFocus = contentFocus,
                    sidebarFocus = selectedSidebarFocus,
                    modifier = contentModifier,
                )
            }
        }
    }
}

internal fun MonitoringUiState.withAppMetadata(inventory: Map<String, InstalledAppInfo>): MonitoringUiState {
    val app = foreground ?: return this
    return copy(foreground = app.copy(appName = inventory[app.packageName]?.appName))
}

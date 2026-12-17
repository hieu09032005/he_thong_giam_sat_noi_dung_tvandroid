package com.tvmonitoring.agent.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.tvmonitoring.agent.data.model.ApplicationsUiState
import com.tvmonitoring.agent.data.model.DeviceInfo
import com.tvmonitoring.agent.data.model.MonitoringUiState
import com.tvmonitoring.agent.data.backend.BackendSyncState
import com.tvmonitoring.agent.data.backend.label
import com.tvmonitoring.agent.data.statistics.UsageStatisticsState
import com.tvmonitoring.agent.data.parent.PolicyState
import com.tvmonitoring.agent.ui.component.DashboardInfoCard
import com.tvmonitoring.agent.ui.component.formatBytes

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun DashboardScreen(
    info: DeviceInfo,
    agentId: String,
    applicationsState: ApplicationsUiState,
    usageAccessLabel: String,
    monitoring: MonitoringUiState,
    statistics: UsageStatisticsState,
    policies: PolicyState,
    backendSync: BackendSyncState,
    mostUsedAppName: String?,
    firstCardFocus: FocusRequester,
    sidebarFocus: FocusRequester,
    modifier: Modifier = Modifier,
) {
    val cards = remember(info) {
        listOf(
            "Agent UI Status" to listOf(null to "Dashboard displayed"),
            "Android version" to listOf(null to info.androidVersion, "SDK" to info.sdkVersion.toString()),
            "Device model" to listOf(null to info.model),
            "Available processors" to listOf(null to info.availableProcessors.toString()),
            "RAM" to listOf(
                "Total" to formatBytes(info.totalRamBytes),
                "Available" to formatBytes(info.availableRamBytes),
            ),
            "Data partition storage" to listOf(
                "Total" to formatBytes(info.totalDataStorageBytes),
                "Available" to formatBytes(info.availableDataStorageBytes),
            ),
        ).chunked(2)
    }

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(text = "Dashboard", style = MaterialTheme.typography.headlineSmall)
        cards.forEachIndexed { rowIndex, row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                row.forEachIndexed { columnIndex, (title, values) ->
                    val cardModifier = when {
                        rowIndex == 0 && columnIndex == 0 ->
                            Modifier.focusRequester(firstCardFocus).focusProperties { left = sidebarFocus }
                        columnIndex == 0 -> Modifier.focusProperties { left = sidebarFocus }
                        else -> Modifier
                    }
                    DashboardInfoCard(title, values, cardModifier.weight(1f))
                }
            }
        }
        DashboardInfoCard(
            title = "Agent ID",
            values = listOf(null to agentId, "Registration Status" to backendSync.registration),
            modifier = Modifier.fillMaxWidth().focusProperties { left = sidebarFocus },
        )
        DashboardInfoCard(
            title = "Backend Synchronization",
            values = listOf(
                "Status" to backendSync.status.label,
                "Device" to (backendSync.deviceId?.toString() ?: "Not paired"),
                "Last sync" to (monitoringTime(backendSync.lastSyncAt) ?: "Never"),
                "Pending violations" to backendSync.pendingViolations.toString(),
            ),
            modifier = Modifier.fillMaxWidth().focusProperties { left = sidebarFocus },
        )
        val snapshot = applicationsState.snapshot
        val counts = if (snapshot == null) {
            listOf(null to if (applicationsState is ApplicationsUiState.Error) "Unavailable" else "Loading…")
        } else {
            listOf(
                "Total launchable" to snapshot.total.toString(),
                "User" to snapshot.user.toString(),
                "System" to snapshot.system.toString(),
            ) + when (applicationsState) {
                is ApplicationsUiState.Refreshing -> listOf(null to "Refreshing…")
                is ApplicationsUiState.Error -> listOf(null to "Refresh failed. Showing the previous results.")
                else -> emptyList()
            }
        }
        DashboardInfoCard(
            title = "Applications",
            values = counts,
            modifier = Modifier.fillMaxWidth().focusProperties { left = sidebarFocus },
        )
        DashboardInfoCard(
            title = "Usage Access",
            values = listOf(null to usageAccessLabel),
            modifier = Modifier.fillMaxWidth().focusProperties { left = sidebarFocus },
        )
        DashboardInfoCard(
            title = "App Monitoring",
            values = listOf(
                "Status" to monitoring.status.label,
                "Last observed app" to (monitoring.foreground?.let { it.appName ?: it.packageName } ?: "None"),
                "Last checked" to monitoringTime(monitoring.lastChecked),
                "Recent transitions" to monitoring.transitions.size.toString(),
            ),
            modifier = Modifier.fillMaxWidth().focusProperties { left = sidebarFocus },
        )
        val today = (statistics as? UsageStatisticsState.Ready)?.today
        val pendingLabel = if (statistics == UsageStatisticsState.Loading) "Loading…" else "Unavailable"
        DashboardInfoCard(
            title = "Today's Usage",
            values = listOf(null to (today?.durationMillis?.let(::formatUsageDuration) ?: pendingLabel)),
            modifier = Modifier.fillMaxWidth().focusProperties { left = sidebarFocus },
        )
        DashboardInfoCard(
            title = "Most Used App",
            values = listOf(null to (if (today == null) pendingLabel else mostUsedAppName ?: "None today")),
            modifier = Modifier.fillMaxWidth().focusProperties { left = sidebarFocus },
        )
        val policyData = policies as? PolicyState.Ready
        val policyPlaceholder = if (policies == PolicyState.Loading) "Loading…" else "Unavailable"
        DashboardInfoCard(
            "Active Policies",
            listOf(null to (policyData?.snapshot?.policies?.count { it.isEnabled }?.toString() ?: policyPlaceholder)),
            Modifier.fillMaxWidth().focusProperties { left = sidebarFocus },
        )
        DashboardInfoCard(
            "Today's Violations",
            listOf(null to (policyData?.violations?.toString() ?: policyPlaceholder)),
            Modifier.fillMaxWidth().focusProperties { left = sidebarFocus },
        )
    }
}

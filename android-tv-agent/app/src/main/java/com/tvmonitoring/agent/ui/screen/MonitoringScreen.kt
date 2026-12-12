package com.tvmonitoring.agent.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.tvmonitoring.agent.data.model.InstalledAppInfo
import com.tvmonitoring.agent.data.model.MonitoringDataStatus
import com.tvmonitoring.agent.data.model.MonitoringUiState
import com.tvmonitoring.agent.data.model.UsageAccessStatus
import com.tvmonitoring.agent.data.provider.AppIconProvider
import com.tvmonitoring.agent.data.repository.PermissionsUiState
import com.tvmonitoring.agent.ui.component.ApplicationIcon
import com.tvmonitoring.agent.ui.component.DashboardInfoCard
import java.util.Date

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun MonitoringScreen(
    state: MonitoringUiState,
    permissions: PermissionsUiState,
    inventory: Map<String, InstalledAppInfo>,
    icons: AppIconProvider,
    toggle: () -> Unit,
    openPermissions: () -> Unit,
    contentFocus: FocusRequester,
    sidebarFocus: FocusRequester,
    modifier: Modifier = Modifier,
) {
    val left = Modifier.focusProperties { left = sidebarFocus }
    val access = permissions.snapshot?.status
    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Monitoring", style = MaterialTheme.typography.headlineSmall)
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ApplicationAction(
                if (state.active) "Stop Monitoring" else "Start Monitoring",
                toggle,
                left.focusRequester(contentFocus),
            )
            if (access != UsageAccessStatus.GRANTED) {
                ApplicationAction("Open Permissions", openPermissions)
            }
            Text(state.status.label, style = MaterialTheme.typography.titleMedium)
        }
        MonitoringDetails(state, access, inventory, icons, sidebarFocus, Modifier.weight(1f))
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun MonitoringDetails(
    state: MonitoringUiState,
    access: UsageAccessStatus?,
    inventory: Map<String, InstalledAppInfo>,
    icons: AppIconProvider,
    sidebarFocus: FocusRequester,
    modifier: Modifier,
) {
    val observation = state.foreground
    val left = Modifier.focusProperties { left = sidebarFocus }
    LazyColumn(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item("status") {
            DashboardInfoCard(
                "Session Details",
                listOf(
                    "Usage Access" to (access?.label ?: "Checking…"),
                    "Session started" to (monitoringTime(state.startedAt) ?: "No session"),
                    "Last checked" to (monitoringTime(state.lastChecked) ?: "No successful check"),
                    "Screen" to when (state.screenInteractive) {
                        true -> "Interactive at last screen event"
                        false -> "Non-interactive at last screen event"
                        null -> "Unknown"
                    },
                    "Data" to when (state.dataStatus) {
                        MonitoringDataStatus.Unavailable -> "Unavailable"
                        MonitoringDataStatus.Fresh -> "Last successful observation"
                        MonitoringDataStatus.Stale -> "Stale • showing the last observation"
                    },
                ) + listOfNotNull(state.error?.let { null to it }),
                Modifier.fillMaxWidth().then(left),
            )
        }
        item("observed") {
            if (observation != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    val app = inventory[observation.packageName]
                    if (app != null) ApplicationIcon(app, icons) else Text("?", style = MaterialTheme.typography.titleLarge)
                    DashboardInfoCard(
                        "Last Observed Foreground App",
                        listOf(
                            null to (observation.appName ?: observation.packageName),
                            "Package" to observation.packageName,
                            "Event time" to monitoringTime(observation.eventTimestamp),
                            if (state.screenInteractive == false) null to "Screen was non-interactive at the last screen event."
                            else null to "This is an event-based observation.",
                        ),
                        Modifier.weight(1f).then(left),
                    )
                }
            } else {
                Text("Last Observed Foreground App: No application observed")
            }
        }
        item("history") {
            Text("Recent App Transitions", style = MaterialTheme.typography.titleLarge)
        }
        if (state.transitions.isEmpty()) {
            item("empty") { Text("No transitions in this session.") }
        }
        items(state.transitions, key = { it.id }) { transition ->
            DashboardInfoCard(
                title = transition.newPackage,
                values = listOf(
                    "From" to (transition.previousPackage ?: "Unknown"),
                    "Event time" to monitoringTime(transition.eventTimestamp),
                ),
                modifier = Modifier.fillMaxWidth().then(left),
            )
        }
    }
}

@Composable
internal fun monitoringTime(timestamp: Long?): String? {
    if (timestamp == null) return null
    val context = LocalContext.current
    val date = Date(timestamp)
    val day = android.text.format.DateFormat.getMediumDateFormat(context).format(date)
    val time = java.text.DateFormat.getTimeInstance(java.text.DateFormat.MEDIUM).format(date)
    return "$day $time"
}

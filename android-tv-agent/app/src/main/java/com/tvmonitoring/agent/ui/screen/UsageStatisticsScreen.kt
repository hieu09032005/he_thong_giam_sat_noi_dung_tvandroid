package com.tvmonitoring.agent.ui.screen

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.SelectableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.tvmonitoring.agent.data.model.InstalledAppInfo
import com.tvmonitoring.agent.data.model.MonitoringStatus
import com.tvmonitoring.agent.data.provider.AppIconProvider
import com.tvmonitoring.agent.data.statistics.UsageStatisticsState
import com.tvmonitoring.agent.ui.component.ApplicationIcon
import com.tvmonitoring.agent.ui.component.DashboardInfoCard

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun UsageStatisticsScreen(
    state: UsageStatisticsState,
    status: MonitoringStatus,
    incomplete: Boolean,
    inventory: Map<String, InstalledAppInfo>,
    icons: AppIconProvider,
    refresh: () -> Unit,
    contentFocus: FocusRequester,
    sidebarFocus: FocusRequester,
    modifier: Modifier = Modifier,
) {
    var week by rememberSaveable { mutableStateOf(false) }
    val left = Modifier.focusProperties { left = sidebarFocus }
    val summary = (state as? UsageStatisticsState.Ready)?.let { if (week) it.week else it.today }
    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Usage Statistics", style = MaterialTheme.typography.headlineSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            RangeButton("Today", !week, { week = false }, left.focusRequester(contentFocus))
            RangeButton("Last 7 Days", week, { week = true })
            ApplicationAction("Refresh", refresh)
        }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item("summary") {
                DashboardInfoCard(
                    "Total Usage",
                    listOf(
                        null to (summary?.durationMillis?.let(::formatUsageDuration)
                            ?: if (state == UsageStatisticsState.Loading) "Loading…" else "Unavailable"),
                        "Most Used App" to (summary?.mostUsed?.packageName?.let { inventory[it]?.appName ?: it } ?: "None"),
                        "Apps Used" to summary?.apps?.size?.toString(),
                        "Observed Launches" to summary?.launches?.toString(),
                        "Monitoring Status" to status.label,
                        "Last Updated" to (monitoringTime(summary?.updatedAt) ?: "No recorded usage"),
                        null to "Recorded foreground usage. Gaps and unconfirmed events may be omitted.",
                    ) + if (incomplete) listOf(null to "Data is incomplete after an interruption.") else emptyList(),
                    Modifier.fillMaxWidth().then(left),
                )
            }
            if (state == UsageStatisticsState.Error) {
                item("error") { Text("Statistics could not be read. Select Refresh to retry.") }
            }
            if (summary?.apps?.isEmpty() == true) {
                item("empty") { Text("No recorded usage for this period.") }
            }
            items(summary?.apps.orEmpty(), key = { "usage:${it.packageName}" }) { app ->
                val metadata = inventory[app.packageName]
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (metadata != null) ApplicationIcon(metadata, icons)
                    else Text("?", style = MaterialTheme.typography.titleLarge)
                    val name = metadata?.appName ?: app.packageName
                    val values = listOf(
                        "Recorded foreground" to formatUsageDuration(app.durationMillis),
                        "Observed launches" to app.launches.toString(),
                    )
                    DashboardInfoCard(
                        name,
                        if (metadata?.appName != null) listOf(null to app.packageName) + values else values,
                        Modifier.weight(1f).then(left),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun RangeButton(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val border = Border(BorderStroke(2.dp, colors.primary), shape = MaterialTheme.shapes.medium)
    Surface(
        selected = selected,
        onClick = onClick,
        modifier = modifier,
        scale = SelectableSurfaceDefaults.scale(focusedScale = 1f),
        border = SelectableSurfaceDefaults.border(focusedBorder = border, focusedSelectedBorder = border),
        colors = SelectableSurfaceDefaults.colors(
            selectedContainerColor = colors.secondaryContainer,
            selectedContentColor = colors.onSecondaryContainer,
            focusedSelectedContainerColor = colors.secondaryContainer,
            focusedSelectedContentColor = colors.onSecondaryContainer,
        ),
    ) {
        Text(label, modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp))
    }
}

internal fun formatUsageDuration(millis: Long): String {
    val seconds = millis / 1_000
    if (seconds == 0L && millis > 0) return "<1s"
    return when {
        seconds >= 3600 -> "${seconds / 3600}h ${seconds / 60 % 60}m"
        seconds >= 60 -> "${seconds / 60}m ${seconds % 60}s"
        else -> "${seconds}s"
    }
}

package com.tvmonitoring.agent.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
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
import com.tvmonitoring.agent.data.provider.AppIconProvider
import com.tvmonitoring.agent.ui.component.ApplicationIcon
import com.tvmonitoring.agent.ui.component.DashboardInfoCard
import java.util.Date

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun ApplicationDetailScreen(
    app: InstalledAppInfo,
    icons: AppIconProvider,
    backFocus: FocusRequester,
    sidebarFocus: FocusRequester,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val fields = remember(app, context) {
        val date = android.text.format.DateFormat.getMediumDateFormat(context)
        val time = android.text.format.DateFormat.getTimeFormat(context)
        listOf(
            "Package name" to app.packageName,
            "Version name" to app.versionName,
            "Version code" to app.versionCode?.toString(),
            "Application type" to app.typeLabel,
            "Enabled status" to app.isEnabled?.let { if (it) "Enabled" else "Disabled" },
            "TV launcher" to if (app.hasTvLauncher) "Available" else "Unavailable",
            "Standard launcher" to if (app.hasStandardLauncher) "Available" else "Unavailable",
            "First install time" to app.firstInstallTime?.let { "${date.format(Date(it))} ${time.format(Date(it))}" },
            "Last update time" to app.lastUpdateTime?.let { "${date.format(Date(it))} ${time.format(Date(it))}" },
        ) + if (app.isUpdatedSystemApp) listOf("Updated system app" to "Yes") else emptyList()
    }

    LaunchedEffect(app.packageName) { backFocus.requestFocus() }

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Application details", style = MaterialTheme.typography.headlineSmall)
        ApplicationAction("Back", onBack, Modifier.focusRequester(backFocus).focusProperties { left = sidebarFocus })
        Column(
            modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ApplicationIcon(app, icons)
                Text(app.displayName, style = MaterialTheme.typography.titleLarge)
            }
            fields.forEach { (label, value) ->
                DashboardInfoCard(
                    title = label,
                    values = listOf(null to value),
                    modifier = Modifier.fillMaxWidth().focusProperties { left = sidebarFocus },
                )
            }
        }
    }
}

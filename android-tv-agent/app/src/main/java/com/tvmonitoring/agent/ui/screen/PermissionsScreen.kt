package com.tvmonitoring.agent.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.tvmonitoring.agent.data.model.UsageAccessStatus
import com.tvmonitoring.agent.data.applock.AccessibilityAccess
import com.tvmonitoring.agent.data.repository.PermissionsUiState
import com.tvmonitoring.agent.data.repository.SettingsNotice
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun PermissionsScreen(
    state: PermissionsUiState,
    openUsageSettings: () -> Unit,
    refresh: () -> Unit,
    openAndroidSettings: () -> Unit,
    accessibility: AccessibilityAccess,
    accessibilityNotice: String?,
    openAccessibility: (Boolean) -> Unit,
    refreshAccessibility: () -> Unit,
    contentFocus: FocusRequester,
    sidebarFocus: FocusRequester,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Permissions", style = MaterialTheme.typography.headlineSmall)
        Text("Usage Access", style = MaterialTheme.typography.titleLarge)
        Text(state.statusLabel, style = MaterialTheme.typography.titleMedium)
        Text("Usage Access prepares this agent for future app usage monitoring.")
        state.snapshot?.let { snapshot ->
            val timestamp = Date(snapshot.checkedAtMillis)
            val date = android.text.format.DateFormat.getMediumDateFormat(context).format(timestamp)
            val locale = Locale.getDefault()
            val clock = if (android.text.format.DateFormat.is24HourFormat(context)) "Hms" else "hms"
            val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, clock)
            val time = SimpleDateFormat(pattern, locale).format(timestamp)
            Text("Last checked: $date $time")
        }
        if (!state.checking && state.snapshot?.status == UsageAccessStatus.UNKNOWN) {
            Text("Could not determine Usage Access. Select Refresh Status to try again.")
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ApplicationAction(
                label = "Open Settings",
                onClick = openUsageSettings,
                modifier = Modifier.focusRequester(contentFocus).focusProperties { left = sidebarFocus },
            )
            ApplicationAction("Refresh Status", refresh)
        }

        Text("In Android Settings, look for Usage Access under Apps or Special app access. Select TVMonitoringAgent and use the system toggle. Menu names vary by TV.")
        if (state.settingsNotice != null) {
            Text(
                if (state.settingsNotice == SettingsNotice.AndroidSettingsUnavailable) {
                    "Android Settings could not be opened. Use your TV's Settings menu."
                } else {
                    "Usage Access Settings could not be opened from the agent."
                },
            )
            ApplicationAction(
                "Open Android Settings",
                openAndroidSettings,
                Modifier.focusProperties { left = sidebarFocus },
            )
        }
        Text("Accessibility Access", style = MaterialTheme.typography.titleLarge)
        Text(accessibility.label, style = MaterialTheme.typography.titleMedium)
        Text("Enable TVMonitoring App Lock in Android Settings to apply app restrictions. The service uses the foreground app package and does not read window contents.")
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ApplicationAction("Open Accessibility Settings", { openAccessibility(false) },
                Modifier.focusProperties { left = sidebarFocus })
            ApplicationAction("Refresh Accessibility", refreshAccessibility)
        }
        accessibilityNotice?.let {
            Text(it)
            ApplicationAction("Open Android Settings", { openAccessibility(true) },
                Modifier.focusProperties { left = sidebarFocus })
        }
    }
}

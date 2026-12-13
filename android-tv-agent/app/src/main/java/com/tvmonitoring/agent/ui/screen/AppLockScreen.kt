package com.tvmonitoring.agent.ui.screen

import android.os.SystemClock
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.tvmonitoring.agent.data.applock.*
import com.tvmonitoring.agent.data.model.InstalledAppInfo
import com.tvmonitoring.agent.data.model.MonitoringStatus
import com.tvmonitoring.agent.data.model.UsageAccessStatus
import com.tvmonitoring.agent.data.parent.AppPolicy
import com.tvmonitoring.agent.data.parent.PolicyType
import com.tvmonitoring.agent.service.UnlockStage
import com.tvmonitoring.agent.service.appLabel
import com.tvmonitoring.agent.ui.component.DashboardInfoCard
import com.tvmonitoring.agent.ui.component.NumericKeypad
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun ApplicationLockOverlay(
    restriction: LockDecision.Restricted,
    stage: UnlockStage,
    busy: Boolean,
    message: String?,
    onParentUnlock: () -> Unit,
    onPin: (CharArray) -> Unit,
    onAllow: (Int) -> Unit,
    onBack: () -> Unit,
    onHome: () -> Unit,
) {
    val context = LocalContext.current
    val name = restriction.key.packageName
    val metadata by produceState(name to null as android.graphics.Bitmap?, name) {
        value = withContext(Dispatchers.IO) {
            val icon = try { context.packageManager.getApplicationIcon(name).toBitmap(96, 96) }
            catch (_: RuntimeException) { null }
            catch (_: android.content.pm.PackageManager.NameNotFoundException) { null }
            appLabel(context, name) to icon
        }
    }
    Surface(Modifier.fillMaxSize(), shape = RectangleShape) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 8.dp)) {
            val height = maxHeight
            val width = maxWidth
            val first = remember(stage) { FocusRequester() }
            LaunchedEffect(stage, busy) { if (!busy) first.requestFocus() }
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = height),
                verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("TVMonitoring Agent", style = MaterialTheme.typography.titleMedium)
                Text("Application Locked", style = MaterialTheme.typography.headlineSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    metadata.second?.let { Image(it.asImageBitmap(), null, Modifier.size(32.dp)) }
                    Text(metadata.first, style = MaterialTheme.typography.titleMedium)
                }
                if (stage == UnlockStage.Locked) {
                    Text(restriction.reason.label, style = MaterialTheme.typography.titleMedium)
                    if (restriction.reason == RestrictionReason.AlwaysRestricted) {
                        Text("A parent has restricted access to this application.")
                    } else {
                        Text("Daily limit: ${restriction.limit?.let(::formatUsageDuration) ?: "Unavailable"}")
                        Text("Recorded today: ${restriction.recorded?.let(::formatUsageDuration) ?: "Unavailable"}")
                        Text("Remaining time: 0s")
                    }
                }
                when (stage) {
                    UnlockStage.Locked -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ApplicationAction("Parent Unlock", onParentUnlock, Modifier.focusRequester(first), enabled = !busy)
                        ApplicationAction("Return Home", onHome)
                    }
                    UnlockStage.Pin -> {
                        var pin by remember(restriction.key) { mutableStateOf("") }
                        Text("Enter the 6-digit parent PIN")
                        Text("●".repeat(pin.length).padEnd(6, '○'), style = MaterialTheme.typography.titleLarge)
                        NumericKeypad(
                            "Continue", pin.length == 6 && !busy,
                            onDigit = { if (!busy && pin.length < 6) pin += it },
                            onErase = { if (!busy) pin = pin.dropLast(1) },
                            onSubmit = {
                                if (pin.length == 6 && !busy) {
                                    first.requestFocus()
                                    val input = pin.toCharArray()
                                    pin = ""
                                    onPin(input)
                                }
                            },
                            firstKey = first,
                            modifier = Modifier.widthIn(max = 360.dp).fillMaxWidth(),
                            keyHeight = if (height < 460.dp) 36.dp else 44.dp,
                        )
                        ApplicationAction("Cancel", onBack)
                    }
                    UnlockStage.Duration -> {
                        Text("Choose how long to allow this application.")
                        val rows = if (width > 660.dp) listOf(listOf(5, 15, 30, 60)) else listOf(listOf(5, 15), listOf(30, 60))
                        rows.forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEach { minutes ->
                                    ApplicationAction(
                                        "Allow $minutes minutes", { onAllow(minutes) },
                                        if (minutes == 5) Modifier.focusRequester(first) else Modifier,
                                        enabled = !busy,
                                    )
                                }
                            }
                        }
                        ApplicationAction("Cancel", onBack)
                    }
                }
                if (busy) Text("Checking…") else message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun AppLockScreen(
    accessibility: AccessibilityAccess,
    state: AppLockState,
    policies: List<AppPolicy>?,
    monitoring: MonitoringStatus,
    hasUsageAccess: Boolean,
    incomplete: Boolean,
    inventory: Map<String, InstalledAppInfo>,
    firstFocus: FocusRequester,
    sidebarFocus: FocusRequester,
    modifier: Modifier = Modifier,
) {
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(state.grants) {
        now = SystemClock.elapsedRealtime()
        while (state.grants.values.any { it.expiresAt > now }) {
            delay(1_000)
            now = SystemClock.elapsedRealtime()
        }
    }
    val left = Modifier.focusProperties { left = sidebarFocus }
    val dailyStatus = when {
        accessibility != AccessibilityAccess.Connected -> "Unavailable · Accessibility is disconnected"
        !hasUsageAccess -> "Unavailable · Usage Access is required"
        monitoring != MonitoringStatus.RUNNING -> "Unavailable · Monitoring is stopped"
        !state.recordedAvailable || state.policies == null -> "Unavailable · Recorded usage or policies are unavailable"
        incomplete -> "Degraded · Recorded coverage may be incomplete"
        else -> "Ready · Uses recorded daily usage"
    }
    val alwaysStatus = when {
        accessibility != AccessibilityAccess.Connected -> "Unavailable · Accessibility is disconnected"
        state.policies == null -> "Unavailable · Policies could not be read"
        else -> "Ready · Applies to observed foreground apps"
    }
    val currentPolicies = state.policies ?: policies
    LazyColumn(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            DashboardInfoCard(
                "App Lock",
                listOf("Accessibility" to accessibility.label, "Daily Limit enforcement" to dailyStatus,
                    "Always Restricted enforcement" to alwaysStatus),
                Modifier.fillMaxWidth().focusRequester(firstFocus).then(left),
            )
        }
        item { Text("Applications with enabled policies", style = MaterialTheme.typography.titleMedium) }
        val enabled = currentPolicies.orEmpty().filter(AppPolicy::isEnabled)
        if (enabled.isEmpty()) item {
            Text(if (currentPolicies == null) "Policies unavailable." else "No enabled policies.")
        }
        items(enabled, key = AppPolicy::packageName) { policy ->
            val name = policy.packageName
            val reason = if (policy.policyType == PolicyType.ALWAYS_RESTRICTED.name) "Always Restricted" else "Daily Time Limit"
            val grant = state.grants[name]?.takeIf { it.covers(policy, now) }
            val recent = state.history.firstOrNull { it.packageName == name }
            DashboardInfoCard(
                inventory[name]?.displayName ?: name,
                listOf(null to "Policy enabled", "Reason" to reason,
                    "Temporary unlock" to (grant?.let { "Temporarily allowed · " + formatUsageDuration(it.expiresAt - now) } ?: "None"),
                    "Last enforcement event" to (recent?.type?.label ?: "None")),
                Modifier.fillMaxWidth().then(left),
            )
        }
        item { Text("Recent enforcement history", style = MaterialTheme.typography.titleMedium) }
        if (state.history.isEmpty()) item { Text("No events in this process.") }
        items(state.history.take(20)) { event ->
            DashboardInfoCard(
                event.type.label,
                listOf(
                    "Application" to (inventory[event.packageName]?.displayName ?: event.packageName),
                    null to event.detail,
                    null to java.text.DateFormat.getDateTimeInstance().format(java.util.Date(event.at)),
                ),
                Modifier.fillMaxWidth().then(left),
            )
        }
    }
}

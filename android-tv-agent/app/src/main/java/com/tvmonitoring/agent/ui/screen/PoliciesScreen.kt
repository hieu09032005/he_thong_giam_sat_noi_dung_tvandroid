package com.tvmonitoring.agent.ui.screen

import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.tvmonitoring.agent.data.model.InstalledAppInfo
import com.tvmonitoring.agent.data.parent.*
import com.tvmonitoring.agent.data.provider.AppIconProvider
import com.tvmonitoring.agent.ui.component.ApplicationIcon
import com.tvmonitoring.agent.ui.component.DashboardInfoCard
import com.tvmonitoring.agent.ui.component.NumericKeypad
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun PoliciesScreen(
    state: PolicyState, repository: PolicyRepository, inventory: Map<String, InstalledAppInfo>,
    icons: AppIconProvider, firstFocus: FocusRequester, sidebarFocus: FocusRequester,
    incomplete: Boolean,
    modifier: Modifier = Modifier,
) {
    var selecting by remember { mutableStateOf(false) }
    var editingPackage by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val snapshot = (state as? PolicyState.Ready)?.snapshot
    val left = Modifier.focusProperties { left = sidebarFocus }
    val editing = editingPackage
    val backToList = {
        selecting = false
        editingPackage = null
        error = null
    }
    BackHandler(selecting || editing != null, onBack = backToList)
    LaunchedEffect(editing, selecting) { firstFocus.requestFocus() }

    fun runChange(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                action()
                backToList()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IllegalArgumentException) {
                error = if (failure.message == "Protected app") "This app is protected." else "Enter 1–1440 minutes."
            } catch (_: RuntimeException) {
                error = "Policy change could not be saved. Refresh and try again."
            } finally {
                busy = false
            }
        }
    }

    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Policies", style = MaterialTheme.typography.headlineSmall)
        error?.let { Text(it) }
        if (editing != null) {
            val existing = remember(editing) { snapshot?.policies?.find { it.packageName == editing } }
            PolicyEditor(
                name = inventory[editing]?.displayName ?: editing,
                app = inventory[editing],
                icons = icons,
                existing = existing,
                firstFocus = firstFocus,
                sidebarFocus = sidebarFocus,
                cancel = backToList,
                save = { type, minutes, enabled ->
                    runChange { repository.save(editing, type, minutes, enabled, existing?.revision) }
                },
                delete = { if (existing != null) runChange { repository.delete(existing) } },
                modifier = Modifier.weight(1f),
            )
        } else if (selecting) {
            ApplicationAction("Back", backToList, Modifier.focusRequester(firstFocus).then(left))
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(inventory.values.filter { app ->
                    snapshot?.policies?.none { it.packageName == app.packageName } == true
                }, key = { it.packageName }) { app ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ApplicationIcon(app, icons)
                        ApplicationAction(
                            app.displayName,
                            { editingPackage = app.packageName; selecting = false },
                            Modifier.weight(1f).then(left),
                        )
                    }
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ApplicationAction("Add Policy", { if (snapshot != null) selecting = true }, Modifier.focusRequester(firstFocus).then(left))
                ApplicationAction("Refresh", repository::refresh)
            }
            when (state) {
                PolicyState.Loading -> Text("Loading policies…")
                PolicyState.Error -> Text("Policies could not be read. Select Refresh.")
                is PolicyState.Ready -> if (state.snapshot.policies.isEmpty()) Text("No policies configured.")
            }
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(snapshot?.policies.orEmpty(), key = { it.packageName }) { policy ->
                    val metadata = inventory[policy.packageName]
                    val rules = snapshot?.sources.orEmpty().filter { it.packageName == policy.packageName }
                    val draft = rules.firstOrNull { it.mutationId != null }
                    val server = rules.firstOrNull { it.source == "REMOTE" }
                    val used = snapshot?.recorded?.get(policy.packageName)?.totalForegroundMillis
                    val remaining = used?.let { recorded ->
                        policy.dailyLimitMillis?.let { (it - recorded).coerceAtLeast(0) }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (metadata != null) ApplicationIcon(metadata, icons)
                        DashboardInfoCard(
                            metadata?.displayName ?: policy.packageName,
                            listOf(
                                null to if (policy.isEnabled) "Enabled" else "Disabled",
                                "Sync" to when {
                                    draft?.source == "CONFLICT" -> "Conflict: confirm a version"
                                    draft?.deleting == true -> "Pending deletion"
                                    draft != null || policy.source == "IMPORT" -> "Pending sync"
                                    policy.source == "REMOTE" -> "Synced"
                                    policy.source == "BOTH" -> "Legacy: review after sync"
                                    else -> "On this TV"
                                },
                                "Version" to policy.revision.toString(),
                                "Type" to if (policy.policyType == PolicyType.DAILY_TIME_LIMIT.name) "Daily Time Limit" else "Always Restricted",
                                "Daily limit" to (policy.dailyLimitMillis?.let(::formatUsageDuration) ?: "Not applicable"),
                                "Recorded today" to used?.let(::formatUsageDuration),
                                "Remaining recorded allowance" to if (policy.dailyLimitMillis == null) "Not applicable" else remaining?.let(::formatUsageDuration),
                                "Evaluation" to evaluatePolicy(
                                    policy, used, incomplete,
                                ).label(),
                                null to "Recorded coverage may be incomplete.",
                            ), Modifier.weight(1f).then(left),
                        )
                        when {
                            draft?.source == "CONFLICT" -> Column {
                                Text("TV: " + if (draft.deleting) "Delete" else draft.summary())
                                Text("Server: " + (server?.summary() ?: "Absent"))
                                ApplicationAction("Confirm TV version", {
                                    runChange { repository.resolve(draft, server, true) }
                                })
                                ApplicationAction("Use server version", {
                                    runChange { repository.resolve(draft, server, false) }
                                })
                            }
                            draft == null && policy.source in listOf("LOCAL", "REMOTE") ->
                                ApplicationAction("Edit", { editingPackage = policy.packageName })
                            else -> Text("Waiting for sync")
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun PolicyEditor(
    name: String, app: InstalledAppInfo?, icons: AppIconProvider, existing: AppPolicy?,
    firstFocus: FocusRequester, sidebarFocus: FocusRequester, cancel: () -> Unit,
    save: (PolicyType, Long?, Boolean) -> Unit, delete: () -> Unit, modifier: Modifier = Modifier,
) {
    val left = Modifier.focusProperties { left = sidebarFocus }
    var type by remember(name) { mutableStateOf(
        if (existing?.policyType == PolicyType.ALWAYS_RESTRICTED.name) PolicyType.ALWAYS_RESTRICTED
        else PolicyType.DAILY_TIME_LIMIT,
    ) }
    var minutes by remember(name) { mutableStateOf(existing?.dailyLimitMillis?.div(60_000)?.toString() ?: "") }
    var enabled by remember(name) { mutableStateOf(existing?.isEnabled ?: true) }
    var confirmDelete by remember(name) { mutableStateOf(false) }
    val firstKey = remember { FocusRequester() }
    val saveFocus = remember { FocusRequester() }
    val minutesValue = minutes.toLongOrNull()?.takeIf { it in 1..1440 }
    val canSave = type == PolicyType.ALWAYS_RESTRICTED || minutesValue != null
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (existing == null) "Add Policy" else "Edit Policy", style = MaterialTheme.typography.titleLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ApplicationAction("Cancel", cancel, Modifier.focusRequester(firstFocus).then(left))
            ApplicationAction("Daily Limit", { type = PolicyType.DAILY_TIME_LIMIT }, selected = type == PolicyType.DAILY_TIME_LIMIT)
            ApplicationAction("Always Restricted", { type = PolicyType.ALWAYS_RESTRICTED }, selected = type == PolicyType.ALWAYS_RESTRICTED)
        }
        val details: @Composable (Modifier) -> Unit = { detailsModifier ->
            Column(detailsModifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (app != null) ApplicationIcon(app, icons)
                    Text(name, style = MaterialTheme.typography.titleLarge)
                }
                if (type == PolicyType.DAILY_TIME_LIMIT) {
                    Text("Quick Presets", style = MaterialTheme.typography.titleMedium)
                    listOf(listOf(15, 30, 45), listOf(60, 90, 120)).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEachIndexed { column, value ->
                                ApplicationAction(
                                    "$value min", { minutes = value.toString() },
                                    Modifier.weight(1f).then(if (column == 0) left else Modifier),
                                    selected = minutesValue == value.toLong(),
                                )
                            }
                        }
                    }
                }
                ApplicationAction(if (enabled) "Enabled · Disable" else "Disabled · Enable", { enabled = !enabled }, left)
            }
        }
        val custom: @Composable (Modifier) -> Unit = { customModifier ->
            Column(customModifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Custom Minutes", style = MaterialTheme.typography.titleMedium)
                Text("Minutes: ${minutes.ifEmpty { "—" }}", style = MaterialTheme.typography.titleLarge)
                Text(
                    if (minutesValue == null) "Enter 1–1440 minutes." else "Allowed range: 1–1440 minutes.",
                    color = if (minutesValue == null && minutes.isNotEmpty()) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurface,
                )
                NumericKeypad(
                    submitLabel = "Done",
                    submitEnabled = minutesValue != null,
                    onDigit = { if (minutes.length < 4) minutes += it },
                    onErase = { minutes = minutes.dropLast(1) },
                    onSubmit = {
                        minutesValue?.let {
                            minutes = it.toString()
                            saveFocus.requestFocus()
                        }
                    },
                    firstKey = firstKey,
                    modifier = Modifier.widthIn(max = 350.dp).fillMaxWidth(),
                    leftEdge = firstFocus,
                )
            }
        }
        if (type == PolicyType.DAILY_TIME_LIMIT) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                if (maxWidth >= 540.dp) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        details(Modifier.weight(1.15f))
                        custom(Modifier.weight(1f))
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        details(Modifier.fillMaxWidth())
                        custom(Modifier.fillMaxWidth())
                    }
                }
            }
        } else {
            details(Modifier.fillMaxWidth())
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ApplicationAction("Save Policy", { if (canSave) save(type, minutesValue, enabled) },
                Modifier.focusRequester(saveFocus).then(left), enabled = canSave)
            if (existing != null) ApplicationAction("Delete", { confirmDelete = true })
        }
        if (confirmDelete) {
            Text("Delete this policy?")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ApplicationAction("Confirm Delete", delete, left)
                ApplicationAction("Keep Policy", { confirmDelete = false })
            }
        }
    }
}

private fun Evaluation.label(): String = when (this) {
    Evaluation.NO_POLICY -> "No Policy"
    Evaluation.DISABLED -> "Disabled"
    Evaluation.ALLOWED -> "Allowed"
    Evaluation.LIMIT_REACHED -> "Limit Reached"
    Evaluation.RESTRICTED -> "Restricted"
    Evaluation.UNKNOWN -> "Unknown"
}

private fun AppPolicy.summary(): String = when {
    !isEnabled -> "Disabled"
    dailyLimitMillis != null -> "${dailyLimitMillis / 60_000} min/day"
    else -> "Always restricted"
}

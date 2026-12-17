package com.tvmonitoring.agent.ui.screen

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.tvmonitoring.agent.data.backend.BackendConnection
import com.tvmonitoring.agent.data.backend.BackendNetwork
import com.tvmonitoring.agent.data.backend.BackendSyncCoordinator
import com.tvmonitoring.agent.data.backend.PairingStatus
import com.tvmonitoring.agent.data.backend.label
import com.tvmonitoring.agent.data.backend.HealthStatus
import com.tvmonitoring.agent.data.backend.canTestBackend
import java.util.Date
import kotlinx.coroutines.launch
import com.tvmonitoring.agent.ui.component.NumericKeypad

@Composable
internal fun BackendConnectionScreen(
    connection: BackendConnection,
    network: BackendNetwork,
    sync: BackendSyncCoordinator,
    deviceName: String,
    firstFocus: FocusRequester,
    sidebarFocus: FocusRequester,
    modifier: Modifier = Modifier,
) {
    val state by connection.state.collectAsState()
    val availability by network.changes.collectAsState(initial = network.current())
    var draft by remember(state.url) { mutableStateOf(state.url?.toString().orEmpty()) }
    val normalized = remember(draft) { connection.addressPolicy.normalize(draft) }
    val keyboard = LocalSoftwareKeyboardController.current
    val editorFocus = remember { FocusRequester() }
    var editing by remember { mutableStateOf(false) }
    var returnFocus by remember { mutableStateOf(false) }
    var pairingCode by remember { mutableStateOf("") }
    var pairingMessage by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    val syncState by sync.state.collectAsState()
    val coroutineScope = rememberCoroutineScope()
    val keypadFocus = remember { FocusRequester() }
    val finish = {
        keyboard?.hide()
        editing = false
        returnFocus = true
    }
    BackHandler(enabled = editing, onBack = finish)
    LaunchedEffect(editing, returnFocus) {
        if (editing) {
            editorFocus.requestFocus()
            keyboard?.show()
        } else if (returnFocus) {
            firstFocus.requestFocus()
            returnFocus = false
        }
    }
    DisposableEffect(connection) {
        onDispose { connection.cancelCheck() }
    }

    val left = Modifier.focusProperties { left = sidebarFocus }
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val lastSuccess = state.lastSuccess?.let {
        val date = Date(it)
        DateFormat.getMediumDateFormat(context).format(date) + " " + DateFormat.getTimeFormat(context).format(date)
    } ?: "None"
    val invalidDraft = draft.isNotBlank() && normalized == null
    val status = if (invalidDraft) HealthStatus.InvalidUrl else state.health.status

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Backend Connection", style = MaterialTheme.typography.headlineSmall)
        Text("Backend URL", style = MaterialTheme.typography.titleMedium)
        if (editing) {
            BasicTextField(
                value = draft,
                onValueChange = { if (it.length <= 2_048) draft = it },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done, autoCorrectEnabled = false,
                ),
                keyboardActions = KeyboardActions(onDone = { finish() }),
                modifier = Modifier.fillMaxWidth().focusRequester(editorFocus)
                    .border(2.dp, colors.primary, MaterialTheme.shapes.medium).padding(10.dp),
            )
            ApplicationAction("Done editing", finish, left)
        } else {
            Text(draft.ifBlank { "No URL saved" }, style = MaterialTheme.typography.bodyLarge)
            ApplicationAction("Edit URL", { editing = true }, Modifier.focusRequester(firstFocus).then(left))
        }
        if (invalidDraft) {
            Text("Enter an HTTPS URL without credentials, a query or a fragment.", color = colors.error)
        } else if (normalized != null && normalized != state.url) {
            Text("Save this URL before testing.")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ApplicationAction(
                "Save URL", { firstFocus.requestFocus(); connection.save(draft) }, left,
                enabled = !editing && !state.loading && !state.saving && normalized != null && normalized != state.url,
            )
            ApplicationAction(
                "Test Connection", { firstFocus.requestFocus(); connection.test(draft) },
                enabled = !editing && canTestBackend(state, normalized),
            )
        }
        Text("Network Status: ${availability.label}")
        Text("Connection Status: ${status.label}", style = MaterialTheme.typography.titleMedium)
        Text("Last Successful Check: $lastSuccess")
        val details = state.error ?: when (status) {
            HealthStatus.Connected -> "The last health check succeeded."
            HealthStatus.NoNetwork -> "Connect the TV to a network and try again."
            HealthStatus.ConnectionFailed -> "The server could not be reached."
            HealthStatus.InvalidResponse -> "The server did not return the expected health JSON."
            HealthStatus.ServerError -> state.health.httpCode?.let { "The server returned HTTP $it." }
            HealthStatus.Timeout -> "The health check timed out."
            HealthStatus.TlsError -> "The secure connection could not be verified."
            HealthStatus.InvalidUrl -> if (!invalidDraft) "Replace the saved URL with a supported address." else null
            else -> null
        }
        details?.let { Text(it) }

        Text("Pairing", style = MaterialTheme.typography.titleMedium)
        Text("Enter a six-digit code issued by the Backend for your parent account.")
        Text("Pairing code: ${pairingCode.ifEmpty { "—" }}", style = MaterialTheme.typography.titleLarge)
        NumericKeypad(
            submitLabel = "Pair Device", submitEnabled = pairingCode.length == 6 && normalized != null &&
                normalized == state.url && syncState.deviceId == null && syncState.status != PairingStatus.VERIFYING,
            onDigit = { if (pairingCode.length < 6) pairingCode += it },
            onErase = { pairingCode = pairingCode.dropLast(1) },
            onSubmit = {
                pairingMessage = "Verifying pairing…"
                coroutineScope.launch {
                    val result = sync.pair(pairingCode, deviceName)
                    pairingMessage = if (result.isSuccess) "Device paired and verified."
                        else "Pairing failed. Check the parent device list before requesting another code."
                    pairingCode = ""
                }
            },
            firstKey = keypadFocus,
            modifier = Modifier.widthIn(max = 350.dp).fillMaxWidth(),
            leftEdge = sidebarFocus,
        )
        Text("Pairing status: ${syncState.status.label}")
        syncState.deviceId?.let { Text("Device ID: $it") }
        syncState.deviceName?.let { Text("Device name: $it") }
        syncState.error?.let { Text(it, color = colors.error) }
        syncState.lastVerifiedAt?.let { Text("Last verified: ${DateFormat.getTimeFormat(context).format(Date(it))}") }
        syncState.lastSyncAt?.let { Text("Last successful sync: ${DateFormat.getTimeFormat(context).format(Date(it))}") }
        Text("Policy revision: ${syncState.policyRevision}")
        Text("Pending violations: ${syncState.pendingViolations}")
        pairingMessage?.let { Text(it, color = if (syncState.error != null) colors.error else colors.onSurface) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ApplicationAction("Verify Device", { coroutineScope.launch { sync.verify() } }, left,
                enabled = syncState.status != PairingStatus.VERIFYING && syncState.deviceId != null)
            ApplicationAction("Sync Now", { coroutineScope.launch { sync.syncNow() } }, left,
                enabled = syncState.status != PairingStatus.SYNCING && syncState.deviceId != null)
        }
        ApplicationAction("Clear Association", { confirmClear = true }, left,
            enabled = syncState.deviceId != null || syncState.status == PairingStatus.STORAGE_ERROR)
        if (confirmClear) {
            Text("Remove local credentials and remote policies? Unpair separately on the parent account to revoke access.")
            ApplicationAction("Cancel", { confirmClear = false }, left)
            ApplicationAction("Confirm local removal", {
                firstFocus.requestFocus()
                confirmClear = false
                pairingMessage = null
                coroutineScope.launch { sync.clearAssociation() }
            }, left)
        }
    }
}

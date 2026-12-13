package com.tvmonitoring.agent.ui.screen

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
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
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import com.tvmonitoring.agent.data.parent.ParentResult
import com.tvmonitoring.agent.ui.component.DashboardInfoCard
import com.tvmonitoring.agent.ui.component.NumericKeypad
import kotlinx.coroutines.delay

internal enum class GateMode { Setup, Unlock, Stop, Change }

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun ParentGateScreen(
    mode: GateMode, state: ParentResult?, error: ParentResult?, busy: Boolean,
    changeReady: Boolean, verifyCurrentPin: (CharArray) -> Unit,
    onSubmit: (CharArray, CharArray, CharArray) -> Unit, onCancel: () -> Unit, onRetry: () -> Unit,
) {
    var input by remember(mode) { mutableStateOf("") }
    var current by remember(mode) { mutableStateOf("") }
    var first by remember(mode) { mutableStateOf("") }
    var step by remember(mode) { mutableStateOf(0) }
    val initialFocus = remember { FocusRequester() }
    val recoveryFocus = remember { FocusRequester() }
    var showingLockout by remember(error) { mutableStateOf(error == ParentResult.RateLimited) }
    val keypadAvailable = !showingLockout && (state == ParentResult.Setup || state == ParentResult.Locked)
    val header = when (mode) {
        GateMode.Setup -> "Parent Setup"
        GateMode.Unlock -> "Parent Authentication"
        GateMode.Stop -> "Authenticate to stop monitoring"
        GateMode.Change -> "Change PIN"
    }
    val prompt = when {
        mode == GateMode.Change && step == 0 -> "Enter current PIN"
        mode == GateMode.Change && step == 1 -> "Enter new PIN"
        mode == GateMode.Change && step == 2 -> "Confirm new PIN"
        mode == GateMode.Setup && step == 1 -> "Confirm your PIN"
        else -> "Enter your 6-digit PIN"
    }
    val append: (String) -> Unit = { digit -> if (!busy && input.length < 6) input += digit }

    BackHandler(onBack = onCancel)
    LaunchedEffect(error) {
        if (error == ParentResult.RateLimited) {
            delay(60_000)
            showingLockout = false
        }
    }
    LaunchedEffect(keypadAvailable, busy, prompt, error, state) {
        if (!busy) {
            if (keypadAvailable) initialFocus.requestFocus() else recoveryFocus.requestFocus()
        }
    }
    LaunchedEffect(changeReady, error) {
        if (mode == GateMode.Change && changeReady && step == 0) step = 1
        if (mode == GateMode.Change && !changeReady && error != null) {
            current = ""
            first = ""
            step = 0
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 8.dp)) {
        val availableHeight = maxHeight
        val keyHeight = if (availableHeight < 460.dp) 36.dp else 46.dp
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = availableHeight),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        ) {
            Text("TVMonitoring Agent", style = MaterialTheme.typography.titleMedium)
            Text(header, style = MaterialTheme.typography.headlineSmall)
            if (keypadAvailable) {
                Text(prompt)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(6) { position ->
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            colors = SurfaceDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        ) {
                            Box(Modifier.size(width = 32.dp, height = 26.dp), contentAlignment = Alignment.Center) {
                                Text(if (position < input.length) "●" else "○")
                            }
                        }
                    }
                }
                NumericKeypad(
                    submitLabel = "Continue",
                    submitEnabled = !busy && input.length == 6,
                    onDigit = append,
                    onErase = { if (!busy) input = input.dropLast(1) },
                    onSubmit = continuePin@{
                        if (busy || input.length != 6) return@continuePin
                        initialFocus.requestFocus()
                        if (mode == GateMode.Setup && step == 0) {
                            first = input
                            step = 1
                        } else if (mode == GateMode.Change && step < 2) {
                            if (step == 0) {
                                current = input
                                verifyCurrentPin(input.toCharArray())
                            } else {
                                first = input
                                step = 2
                            }
                        } else {
                            onSubmit(
                                if (mode == GateMode.Change) current.toCharArray() else input.toCharArray(),
                                first.toCharArray(), input.toCharArray(),
                            )
                            current = ""
                            first = ""
                            step = 0
                        }
                        input = ""
                    },
                    firstKey = initialFocus,
                    modifier = Modifier.widthIn(max = 360.dp).fillMaxWidth(),
                    keyHeight = keyHeight,
                )
            }
            val message = if (busy) "Checking…" else when (error.takeUnless {
                it == ParentResult.RateLimited && !showingLockout
            } ?: state) {
                ParentResult.Invalid -> "Use exactly six digits."
                ParentResult.Mismatch -> "PINs do not match."
                ParentResult.Incorrect -> "Incorrect PIN."
                ParentResult.RateLimited -> "Too many attempts. Wait 60 seconds before trying again."
                ParentResult.Corrupt -> "The parent credential is damaged. Management access is locked."
                ParentResult.KeyUnavailable -> "Android Keystore is unavailable. Management access is locked."
                ParentResult.StorageFailure -> "The credential could not be read or saved. Try again."
                null -> "Loading parent protection…"
                else -> null
            }
            Box(Modifier.heightIn(min = 20.dp), contentAlignment = Alignment.Center) {
                message?.let { Text(it) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!keypadAvailable && !busy && state != null && !showingLockout) {
                    ApplicationAction("Retry", onRetry, Modifier.focusRequester(recoveryFocus))
                }
                ApplicationAction(
                    if (mode == GateMode.Unlock || mode == GateMode.Setup) "Return Home" else "Cancel",
                    onCancel,
                    if (!keypadAvailable && (busy || state == null || showingLockout)) Modifier.focusRequester(recoveryFocus) else Modifier,
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun SecurityScreen(
    changePin: () -> Unit, lock: () -> Unit, firstFocus: FocusRequester,
    sidebarFocus: FocusRequester, modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Security", style = MaterialTheme.typography.headlineSmall)
        val left = Modifier.focusProperties { left = sidebarFocus }
        DashboardInfoCard(
            "Parent Authentication",
            listOf("PIN Protection" to "Enabled", "Session Timeout" to "5 minutes",
                "Stop Monitoring Protection" to "PIN required"),
            Modifier.fillMaxWidth().focusRequester(firstFocus).then(left),
        )
        ApplicationAction("Change PIN", changePin, Modifier.fillMaxWidth().heightIn(min = 48.dp).then(left))
        ApplicationAction("Lock Agent", lock, Modifier.fillMaxWidth().heightIn(min = 48.dp).then(left))
    }
}

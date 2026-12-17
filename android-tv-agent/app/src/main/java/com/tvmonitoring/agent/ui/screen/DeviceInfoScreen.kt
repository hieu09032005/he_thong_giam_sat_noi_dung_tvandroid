package com.tvmonitoring.agent.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.tvmonitoring.agent.data.model.DeviceInfo
import com.tvmonitoring.agent.ui.component.formatBytes

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun DeviceInfoScreen(
    info: DeviceInfo,
    agentId: String,
    modifier: Modifier = Modifier,
    firstRowFocus: FocusRequester = FocusRequester.Default,
    sidebarFocus: FocusRequester = FocusRequester.Default,
    registrationStatus: String = "Not registered",
) {
    val rows = listOf(
        ("Manufacturer" to info.manufacturer) to ("CPU architecture" to info.supportedAbis.joinToString()),
        ("Brand" to info.brand) to ("Available processors" to info.availableProcessors.toString()),
        ("Model" to info.model) to ("Total RAM" to formatBytes(info.totalRamBytes)),
        ("Device code name" to info.deviceCodeName) to ("Available RAM" to formatBytes(info.availableRamBytes)),
        ("Android version" to info.androidVersion) to ("Total data partition storage" to formatBytes(info.totalDataStorageBytes)),
        ("SDK version" to info.sdkVersion.toString()) to ("Available data partition storage" to formatBytes(info.availableDataStorageBytes)),
        ("Android TV mode" to if (info.isTelevisionMode) "Enabled" else "Disabled") to
            ("Application display dimensions" to "${info.displayWidthPx} × ${info.displayHeightPx} px"),
        ("Agent ID" to agentId) to ("Registration Status" to registrationStatus),
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        Text(
            text = "Device Information",
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(bottom = 12.dp),
        )
        rows.forEachIndexed { index, (leftField, rightField) ->
            var focused by remember { mutableStateOf(false) }
            val rowModifier = if (index == 0 && firstRowFocus != FocusRequester.Default) {
                Modifier.focusRequester(firstRowFocus)
            } else {
                Modifier
            }
            Row(
                modifier = rowModifier
                    .fillMaxWidth()
                    .focusProperties { left = sidebarFocus }
                    .onFocusChanged { focused = it.isFocused }
                    .focusable()
                    .background(
                        color = if (focused) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                        else Color.Transparent,
                        shape = RoundedCornerShape(8.dp),
                    )
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                InfoField(leftField.first, leftField.second, Modifier.weight(1f))
                InfoField(rightField.first, rightField.second, Modifier.weight(1f))
            }
        }
    }
}
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun InfoField(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            text = label,
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.labelMedium,
        )
        Text(
            text = value.ifBlank { "Unavailable" },
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

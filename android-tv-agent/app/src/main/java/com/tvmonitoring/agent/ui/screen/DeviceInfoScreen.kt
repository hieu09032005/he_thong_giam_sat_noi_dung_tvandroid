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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.tvmonitoring.agent.data.model.DeviceInfo
import java.text.NumberFormat

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun DeviceInfoScreen(info: DeviceInfo, modifier: Modifier = Modifier) {
    val rows = listOf(
        ("Manufacturer" to info.manufacturer) to ("CPU architecture" to info.supportedAbis.joinToString()),
        ("Brand" to info.brand) to ("Available processors" to info.availableProcessors.toString()),
        ("Model" to info.model) to ("Total RAM" to formatBytes(info.totalRamBytes)),
        ("Device code name" to info.deviceCodeName) to ("Available RAM" to formatBytes(info.availableRamBytes)),
        ("Android version" to info.androidVersion) to ("Total data partition storage" to formatBytes(info.totalDataStorageBytes)),
        ("SDK version" to info.sdkVersion.toString()) to ("Available data partition storage" to formatBytes(info.availableDataStorageBytes)),
        ("Android TV mode" to if (info.isTelevisionMode) "Enabled" else "Disabled") to
            ("Application display dimensions" to "${info.displayWidthPx} × ${info.displayHeightPx} px"),
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 48.dp, vertical = 24.dp),
    ) {
        Text(
            text = "Device Information",
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(start = 12.dp, bottom = 12.dp),
        )
        rows.forEach { (left, right) ->
            var focused by remember { mutableStateOf(false) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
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
                InfoField(left.first, left.second, Modifier.weight(1f))
                InfoField(right.first, right.second, Modifier.weight(1f))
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

private fun formatBytes(bytes: Long?): String {
    if (bytes == null) return "Unavailable"

    val formatter = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 2 }
    return "${formatter.format(bytes / (1024.0 * 1024 * 1024))} GiB"
}

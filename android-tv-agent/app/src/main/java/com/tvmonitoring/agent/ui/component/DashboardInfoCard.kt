package com.tvmonitoring.agent.ui.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun DashboardInfoCard(
    title: String,
    values: List<Pair<String?, String?>>,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    Surface(
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .focusable(),
        shape = shape,
        colors = SurfaceDefaults.colors(
            containerColor = colors.surfaceVariant,
            contentColor = colors.onSurfaceVariant,
        ),
        border = if (focused) Border(BorderStroke(2.dp, colors.primary), shape = shape)
        else Border.None,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            values.forEach { (label, value) ->
                val displayValue = value.orEmpty().ifBlank { "Unavailable" }
                Text(
                    text = if (label == null) displayValue else "$label: $displayValue",
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
    }
}

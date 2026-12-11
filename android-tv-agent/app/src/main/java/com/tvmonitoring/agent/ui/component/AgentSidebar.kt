package com.tvmonitoring.agent.ui.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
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
import com.tvmonitoring.agent.ui.navigation.AgentDestination

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun AgentSidebar(
    destination: AgentDestination,
    onSelect: (AgentDestination) -> Unit,
    dashboardFocus: FocusRequester,
    deviceInfoFocus: FocusRequester,
    contentFocus: FocusRequester,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val focusBorder = Border(
        border = BorderStroke(2.dp, colors.primary),
        shape = MaterialTheme.shapes.medium,
    )
    Column(
        modifier = modifier.selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AgentDestination.entries.forEach { item ->
            val itemFocus = when (item) {
                AgentDestination.Dashboard -> dashboardFocus
                AgentDestination.DeviceInfo -> deviceInfoFocus
            }
            Surface(
                selected = item == destination,
                onClick = { onSelect(item) },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(itemFocus)
                    .focusProperties { right = contentFocus },
                scale = SelectableSurfaceDefaults.scale(focusedScale = 1f),
                colors = SelectableSurfaceDefaults.colors(
                    containerColor = colors.surface,
                    contentColor = colors.onSurface,
                    focusedContainerColor = colors.surface,
                    focusedContentColor = colors.onSurface,
                    selectedContainerColor = colors.secondaryContainer,
                    selectedContentColor = colors.onSecondaryContainer,
                    focusedSelectedContainerColor = colors.secondaryContainer,
                    focusedSelectedContentColor = colors.onSecondaryContainer,
                ),
                border = SelectableSurfaceDefaults.border(
                    focusedBorder = focusBorder,
                    focusedSelectedBorder = focusBorder,
                ),
            ) {
                Text(
                    text = item.label,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                )
            }
        }
    }
}

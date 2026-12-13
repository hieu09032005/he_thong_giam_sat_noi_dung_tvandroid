package com.tvmonitoring.agent.ui.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text

private val keypadLabels = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "Erase", "0")

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun NumericKeypad(
    submitLabel: String,
    submitEnabled: Boolean,
    onDigit: (String) -> Unit,
    onErase: () -> Unit,
    onSubmit: () -> Unit,
    firstKey: FocusRequester,
    modifier: Modifier = Modifier,
    keyHeight: Dp = 44.dp,
    leftEdge: FocusRequester = FocusRequester.Default,
) {
    val keys = remember(firstKey) { listOf(firstKey) + List(11) { FocusRequester() } }
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(4) { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(3) { column ->
                    val index = row * 3 + column
                    Surface(
                        onClick = {
                            when (index) {
                                9 -> onErase()
                                11 -> onSubmit()
                                else -> onDigit(keypadLabels[index])
                            }
                        },
                        enabled = index != 11 || submitEnabled,
                        modifier = Modifier.weight(1f).height(keyHeight).focusRequester(keys[index])
                            .focusProperties {
                                left = if (column > 0) keys[index - 1] else leftEdge
                                if (column < 2 && (index != 10 || submitEnabled)) right = keys[index + 1]
                                if (row > 0) up = keys[index - 3]
                                if (row < 3 && (index != 8 || submitEnabled)) down = keys[index + 3]
                            },
                        shape = ClickableSurfaceDefaults.shape(shape),
                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = colors.surfaceVariant,
                            contentColor = colors.onSurfaceVariant,
                            focusedContainerColor = colors.primaryContainer,
                            focusedContentColor = colors.onPrimaryContainer,
                            disabledContainerColor = colors.surfaceVariant,
                            disabledContentColor = colors.onSurfaceVariant.copy(alpha = 0.45f),
                        ),
                        border = ClickableSurfaceDefaults.border(
                            focusedBorder = Border(BorderStroke(2.dp, colors.primary), shape = shape),
                        ),
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(keypadLabels.getOrElse(index) { submitLabel }, style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
        }
    }
}

package com.tvmonitoring.agent.ui.screen

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.SelectableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.tvmonitoring.agent.data.model.AppFilter
import com.tvmonitoring.agent.data.model.ApplicationsUiState
import com.tvmonitoring.agent.data.model.InstalledAppInfo
import com.tvmonitoring.agent.data.provider.AppIconProvider
import com.tvmonitoring.agent.ui.component.ApplicationIcon

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun ApplicationsScreen(
    state: ApplicationsUiState,
    icons: AppIconProvider,
    onRefresh: () -> Unit,
    contentFocus: FocusRequester,
    sidebarFocus: FocusRequester,
    modifier: Modifier = Modifier,
) {
    var filter by rememberSaveable { mutableStateOf(AppFilter.All) }
    var detailPackage by rememberSaveable { mutableStateOf<String?>(null) }
    var restorePackage by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val filterFocus = remember(contentFocus) {
        AppFilter.entries.associateWith { if (it == AppFilter.All) contentFocus else FocusRequester() }
    }
    val snapshot = state.snapshot
    val apps = remember(snapshot, filter) { filter.apply(snapshot?.apps.orEmpty()) }
    val detail = snapshot?.apps?.find { it.packageName == detailPackage }
    val backToList = {
        restorePackage = detailPackage
        detailPackage = null
    }
    BackHandler(enabled = detailPackage != null, onBack = backToList)

    if (detail != null) {
        ApplicationDetailScreen(detail, icons, contentFocus, sidebarFocus, backToList, modifier)
        return
    }

    LaunchedEffect(detailPackage, state) {
        if (detailPackage != null && state !is ApplicationsUiState.Loading) backToList()
    }
    LaunchedEffect(restorePackage, apps) {
        val packageName = restorePackage ?: return@LaunchedEffect
        val index = apps.indexOfFirst { it.packageName == packageName }
        if (index < 0) {
            contentFocus.requestFocus()
            restorePackage = null
        } else if (listState.layoutInfo.visibleItemsInfo.none { it.key == packageName }) {
            listState.scrollToItem(index)
        }
    }

    val colors = MaterialTheme.colorScheme
    val focusBorder = Border(BorderStroke(2.dp, colors.primary), shape = MaterialTheme.shapes.medium)
    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Applications", style = MaterialTheme.typography.headlineSmall)
        if (snapshot != null) {
            Text(
                "Launchable applications: ${snapshot.total}   User: ${snapshot.user}   System: ${snapshot.system}",
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AppFilter.entries.forEach { option ->
                val focusModifier = if (option == AppFilter.All) {
                    Modifier.focusProperties { left = sidebarFocus }
                } else {
                    Modifier
                }
                Surface(
                    selected = filter == option,
                    onClick = { filter = option },
                    modifier = focusModifier.focusRequester(filterFocus.getValue(option)),
                    scale = SelectableSurfaceDefaults.scale(focusedScale = 1f),
                    colors = SelectableSurfaceDefaults.colors(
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
                    Text(option.label, modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp))
                }
            }
            ApplicationAction(
                label = if (state is ApplicationsUiState.Error) "Retry" else "Refresh",
                onClick = onRefresh,
            )
        }
        val message = when (state) {
            ApplicationsUiState.Loading -> "Loading applications…"
            is ApplicationsUiState.Refreshing -> "Refreshing applications…"
            is ApplicationsUiState.Error -> if (snapshot == null) {
                "Could not load applications."
            } else {
                "Refresh failed. Showing the previous results."
            }
            is ApplicationsUiState.Ready -> when {
                state.snapshot.total == 0 -> "No launchable applications found."
                apps.isEmpty() -> "No applications match this filter."
                else -> null
            }
        }
        if (message != null) Text(message, style = MaterialTheme.typography.bodyLarge)

        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(apps, key = { _, app -> app.packageName }) { index, app ->
                val requester = remember { FocusRequester() }
                LaunchedEffect(restorePackage) {
                    if (restorePackage == app.packageName) {
                        requester.requestFocus()
                        restorePackage = null
                    }
                }
                Surface(
                    onClick = { detailPackage = app.packageName },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(requester)
                        .focusProperties {
                            left = sidebarFocus
                            if (index == 0) up = filterFocus.getValue(filter)
                        },
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                    border = ClickableSurfaceDefaults.border(focusedBorder = focusBorder),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ApplicationIcon(app, icons)
                        Column {
                            Text(app.displayName, style = MaterialTheme.typography.titleMedium)
                            Text(app.typeLabel, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun ApplicationAction(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        colors = if (selected) ClickableSurfaceDefaults.colors(
            containerColor = colors.secondaryContainer,
            contentColor = colors.onSecondaryContainer,
            focusedContainerColor = colors.secondaryContainer,
            focusedContentColor = colors.onSecondaryContainer,
        ) else ClickableSurfaceDefaults.colors(),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(
                BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                shape = MaterialTheme.shapes.medium,
            ),
        ),
    ) {
        Text(label, modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp))
    }
}

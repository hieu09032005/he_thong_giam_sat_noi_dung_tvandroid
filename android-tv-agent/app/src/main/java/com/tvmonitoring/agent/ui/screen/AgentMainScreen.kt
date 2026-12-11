package com.tvmonitoring.agent.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.tvmonitoring.agent.data.model.AgentIdentity
import com.tvmonitoring.agent.data.model.DeviceInfo
import com.tvmonitoring.agent.ui.component.AgentSidebar
import com.tvmonitoring.agent.ui.navigation.AgentDestination

internal const val REGISTRATION_STATUS = "Not registered"

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun AgentMainScreen(info: DeviceInfo, identityResult: Result<AgentIdentity>?) {
    val agentId = identityResult?.getOrNull()?.agentId
        ?: if (identityResult == null) "Loading…" else "Unavailable"
    var destination by rememberSaveable { mutableStateOf(AgentDestination.Dashboard) }
    val dashboardFocus = remember { FocusRequester() }
    val deviceInfoFocus = remember { FocusRequester() }
    val contentFocus = remember(destination) { FocusRequester() }
    val selectedSidebarFocus = when (destination) {
        AgentDestination.Dashboard -> dashboardFocus
        AgentDestination.DeviceInfo -> deviceInfoFocus
    }

    LaunchedEffect(Unit) {
        selectedSidebarFocus.requestFocus()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 40.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = "TVMonitoring Agent",
            style = MaterialTheme.typography.headlineMedium,
        )
        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            AgentSidebar(
                destination = destination,
                onSelect = { destination = it },
                dashboardFocus = dashboardFocus,
                deviceInfoFocus = deviceInfoFocus,
                contentFocus = contentFocus,
                modifier = Modifier.width(168.dp),
            )

            val contentModifier = Modifier.weight(1f)
            when (destination) {
                AgentDestination.Dashboard -> DashboardScreen(
                    info = info,
                    agentId = agentId,
                    firstCardFocus = contentFocus,
                    sidebarFocus = selectedSidebarFocus,
                    modifier = contentModifier,
                )
                AgentDestination.DeviceInfo -> DeviceInfoScreen(
                    info = info,
                    agentId = agentId,
                    modifier = contentModifier,
                    firstRowFocus = contentFocus,
                    sidebarFocus = selectedSidebarFocus,
                )
            }
        }
    }
}

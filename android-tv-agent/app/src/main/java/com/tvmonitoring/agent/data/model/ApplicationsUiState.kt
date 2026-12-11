package com.tvmonitoring.agent.data.model

internal data class ApplicationsSnapshot(val apps: List<InstalledAppInfo>) {
    val total: Int = apps.size
    val system: Int = apps.count { it.isSystem }
    val user: Int = total - system
}

internal sealed interface ApplicationsUiState {
    val snapshot: ApplicationsSnapshot? get() = null

    data object Loading : ApplicationsUiState
    data class Ready(override val snapshot: ApplicationsSnapshot) : ApplicationsUiState
    data class Refreshing(override val snapshot: ApplicationsSnapshot) : ApplicationsUiState
    data class Error(override val snapshot: ApplicationsSnapshot?) : ApplicationsUiState
}

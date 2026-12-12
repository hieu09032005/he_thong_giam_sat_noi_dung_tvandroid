package com.tvmonitoring.agent.data.model

internal enum class AppUsageEventType { Foreground, Background, ScreenInteractive, ScreenNonInteractive }

internal data class AppUsageEvent(
    val type: AppUsageEventType,
    val timestamp: Long,
    val packageName: String?,
    val className: String?,
)

internal data class ForegroundAppInfo(
    val packageName: String,
    val className: String?,
    val eventTimestamp: Long,
    val observedTimestamp: Long,
    val appName: String? = null,
)

internal data class AppTransition(
    val id: Long,
    val previousPackage: String?,
    val newPackage: String,
    val eventTimestamp: Long,
)

internal enum class MonitoringStatus(val label: String) {
    STOPPED("Stopped"), STARTING("Starting"), RUNNING("Running"),
    PERMISSION_REQUIRED("Permission required"), ERROR("Error"),
}

internal enum class MonitoringDataStatus { Unavailable, Fresh, Stale }

internal data class MonitoringUiState(
    val status: MonitoringStatus = MonitoringStatus.STOPPED,
    val foreground: ForegroundAppInfo? = null,
    val transitions: List<AppTransition> = emptyList(),
    val startedAt: Long? = null,
    val lastChecked: Long? = null,
    val screenInteractive: Boolean? = null,
    val dataStatus: MonitoringDataStatus = MonitoringDataStatus.Unavailable,
    val error: String? = null,
) {
    val active: Boolean get() = status == MonitoringStatus.STARTING || status == MonitoringStatus.RUNNING
}

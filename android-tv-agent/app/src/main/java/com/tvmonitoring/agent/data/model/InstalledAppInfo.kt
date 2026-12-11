package com.tvmonitoring.agent.data.model

internal data class InstalledAppInfo(
    val appName: String?,
    val packageName: String,
    val versionName: String?,
    val versionCode: Long?,
    val isSystemApp: Boolean,
    val isUpdatedSystemApp: Boolean,
    val isEnabled: Boolean?,
    val firstInstallTime: Long?,
    val lastUpdateTime: Long?,
    val hasTvLauncher: Boolean,
    val hasStandardLauncher: Boolean,
) {
    val displayName: String get() = appName ?: packageName
    val isSystem: Boolean get() = isSystemApp || isUpdatedSystemApp
    val typeLabel: String get() = if (isSystem) "System" else "User"
}

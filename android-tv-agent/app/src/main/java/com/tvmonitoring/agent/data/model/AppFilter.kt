package com.tvmonitoring.agent.data.model

internal enum class AppFilter(val label: String) {
    All("All"), User("User"), System("System");

    fun apply(apps: List<InstalledAppInfo>): List<InstalledAppInfo> = when (this) {
        All -> apps
        User -> apps.filterNot { it.isSystem }
        System -> apps.filter { it.isSystem }
    }
}

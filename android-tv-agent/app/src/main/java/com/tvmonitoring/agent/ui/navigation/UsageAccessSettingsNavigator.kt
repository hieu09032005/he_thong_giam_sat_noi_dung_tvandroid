package com.tvmonitoring.agent.ui.navigation

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings

internal class UsageAccessSettingsNavigator(private val launch: (Intent) -> Unit) {
    fun openUsageAccess(): Boolean = open(Settings.ACTION_USAGE_ACCESS_SETTINGS)
    fun openAccessibility(): Boolean = open(Settings.ACTION_ACCESSIBILITY_SETTINGS)
    fun openAndroidSettings(): Boolean = open(Settings.ACTION_SETTINGS)

    private fun open(action: String): Boolean = try {
        // Launch directly because visibility filtering can hide a valid Settings handler.
        launch(Intent(action))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    } catch (_: IllegalStateException) {
        false
    }
}

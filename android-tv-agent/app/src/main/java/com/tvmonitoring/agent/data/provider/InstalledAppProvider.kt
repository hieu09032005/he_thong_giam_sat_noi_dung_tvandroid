package com.tvmonitoring.agent.data.provider

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import com.tvmonitoring.agent.data.model.InstalledAppInfo

internal fun interface InstalledAppProvider {
    fun load(): List<InstalledAppInfo>
}

internal class PackageManagerInstalledAppProvider(
    private val packageManager: PackageManager,
) : InstalledAppProvider {
    override fun load(): List<InstalledAppInfo> = collectLauncherApps(
        tvPackages = launcherPackages(Intent.CATEGORY_LEANBACK_LAUNCHER),
        standardPackages = launcherPackages(Intent.CATEGORY_LAUNCHER),
        readPackage = ::readPackage,
    )

    @Suppress("DEPRECATION")
    private fun launcherPackages(category: String): List<String> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(category)
        val flags = PackageManager.MATCH_DISABLED_COMPONENTS
        val matches = if (Build.VERSION.SDK_INT >= 33) {
            packageManager.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(flags.toLong()))
        } else {
            packageManager.queryIntentActivities(intent, flags)
        }
        return matches.mapNotNull { it.activityInfo?.packageName }
    }

    @Suppress("DEPRECATION")
    private fun readPackage(packageName: String, tv: Boolean, standard: Boolean): InstalledAppInfo? {
        val info = if (Build.VERSION.SDK_INT >= 33) {
            packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            packageManager.getPackageInfo(packageName, 0)
        }
        val app = info.applicationInfo ?: return null
        return InstalledAppInfo(
            appName = packageManager.getApplicationLabel(app).toString().takeIf { it.isNotBlank() },
            packageName = packageName,
            versionName = info.versionName?.takeIf { it.isNotBlank() },
            versionCode = info.longVersionCode,
            isSystemApp = app.flags and ApplicationInfo.FLAG_SYSTEM != 0,
            isUpdatedSystemApp = app.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0,
            isEnabled = app.enabled,
            firstInstallTime = info.firstInstallTime.takeIf { it > 0 },
            lastUpdateTime = info.lastUpdateTime.takeIf { it > 0 },
            hasTvLauncher = tv,
            hasStandardLauncher = standard,
        )
    }
}

internal fun collectLauncherApps(
    tvPackages: List<String>,
    standardPackages: List<String>,
    readPackage: (packageName: String, tv: Boolean, standard: Boolean) -> InstalledAppInfo?,
): List<InstalledAppInfo> {
    val tv = tvPackages.toSet()
    val standard = standardPackages.toSet()
    return (tv + standard).mapNotNull { packageName ->
        try {
            readPackage(packageName, packageName in tv, packageName in standard)
        } catch (_: PackageManager.NameNotFoundException) {
            // The package may have been removed after resolving its launcher activity.
            null
        }
    }
}

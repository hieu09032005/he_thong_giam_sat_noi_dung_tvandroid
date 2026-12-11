package com.tvmonitoring.agent.data.provider

import android.Manifest
import android.app.AppOpsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.tvmonitoring.agent.data.model.UsageAccessStatus

internal class UsageAccessProvider(
    private val readMode: () -> Int?,
    private val hasDefaultPermission: () -> Boolean,
) {
    constructor(context: Context) : this(
        readMode = { readUsageAccessMode(context) },
        hasDefaultPermission = {
            context.checkSelfPermission(Manifest.permission.PACKAGE_USAGE_STATS) ==
                PackageManager.PERMISSION_GRANTED
        },
    )

    fun check(): UsageAccessStatus = when (readMode()) {
        AppOpsManager.MODE_ALLOWED -> UsageAccessStatus.GRANTED
        AppOpsManager.MODE_IGNORED, AppOpsManager.MODE_ERRORED -> UsageAccessStatus.NOT_GRANTED
        AppOpsManager.MODE_DEFAULT -> if (hasDefaultPermission()) {
            UsageAccessStatus.GRANTED
        } else {
            UsageAccessStatus.NOT_GRANTED
        }
        else -> UsageAccessStatus.UNKNOWN
    }
}

@Suppress("DEPRECATION")
private fun readUsageAccessMode(context: Context): Int? {
    val manager = context.getSystemService(AppOpsManager::class.java) ?: return null
    val op = AppOpsManager.OPSTR_GET_USAGE_STATS
    val uid = context.applicationInfo.uid
    val packageName = context.packageName
    return when {
        Build.VERSION.SDK_INT >= 36 -> manager.checkOpRawNoThrow(op, uid, packageName, null)
        Build.VERSION.SDK_INT >= 29 -> manager.unsafeCheckOpRawNoThrow(op, uid, packageName)
        else -> manager.checkOpNoThrow(op, uid, packageName)
    }
}

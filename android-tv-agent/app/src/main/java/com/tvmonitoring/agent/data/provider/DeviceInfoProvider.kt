package com.tvmonitoring.agent.data.provider

import android.app.ActivityManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.Environment
import android.os.StatFs
import com.tvmonitoring.agent.data.model.DeviceInfo

class DeviceInfoProvider(private val context: Context) {
    fun read(displayWidthPx: Int, displayHeightPx: Int): DeviceInfo {
        val memory = context.getSystemService(ActivityManager::class.java)?.let { manager ->
            ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        }
        val storage = try {
            StatFs(Environment.getDataDirectory().path)
        } catch (_: IllegalArgumentException) {
            null
        }
        val mode = context.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK

        return DeviceInfo(
            manufacturer = Build.MANUFACTURER,
            brand = Build.BRAND,
            model = Build.MODEL,
            deviceCodeName = Build.DEVICE,
            androidVersion = Build.VERSION.RELEASE,
            sdkVersion = Build.VERSION.SDK_INT,
            supportedAbis = Build.SUPPORTED_ABIS.toList(),
            availableProcessors = Runtime.getRuntime().availableProcessors(),
            totalRamBytes = memory?.totalMem,
            availableRamBytes = memory?.availMem,
            totalDataStorageBytes = storage?.totalBytes,
            availableDataStorageBytes = storage?.availableBytes,
            displayWidthPx = displayWidthPx,
            displayHeightPx = displayHeightPx,
            isTelevisionMode = mode == Configuration.UI_MODE_TYPE_TELEVISION,
        )
    }
}

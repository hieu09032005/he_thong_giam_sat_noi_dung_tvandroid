package com.tvmonitoring.agent.data.provider

import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.util.LruCache
import androidx.core.graphics.drawable.toBitmap
import com.tvmonitoring.agent.data.model.InstalledAppInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class AppIconProvider(private val packageManager: PackageManager) {
    private data class IconKey(val packageName: String, val lastUpdateTime: Long?)
    private data class CachedIcon(val bitmap: Bitmap?)
    private val cache = LruCache<IconKey, CachedIcon>(48)

    suspend fun load(app: InstalledAppInfo): Bitmap? = withContext(Dispatchers.IO) {
        val key = IconKey(app.packageName, app.lastUpdateTime)
        val cached = cache.get(key)
        if (cached != null) return@withContext cached.bitmap

        val bitmap = try {
            packageManager.getApplicationIcon(app.packageName).toBitmap(width = 96, height = 96)
        } catch (_: PackageManager.NameNotFoundException) {
            null
        } catch (_: RuntimeException) {
            null
        }
        cache.put(key, CachedIcon(bitmap))
        bitmap
    }
}

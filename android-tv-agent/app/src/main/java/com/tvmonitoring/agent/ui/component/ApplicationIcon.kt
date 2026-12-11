package com.tvmonitoring.agent.ui.component

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.tvmonitoring.agent.data.model.InstalledAppInfo
import com.tvmonitoring.agent.data.provider.AppIconProvider

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun ApplicationIcon(app: InstalledAppInfo, icons: AppIconProvider) {
    val icon by produceState<ImageBitmap?>(null, app.packageName, app.lastUpdateTime, icons) {
        value = icons.load(app)?.asImageBitmap()
    }
    Box(
        modifier = Modifier.size(44.dp).background(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.shapes.small,
        ),
        contentAlignment = Alignment.Center,
    ) {
        val loaded = icon
        if (loaded == null) {
            Text(app.displayName.take(1), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Image(loaded, contentDescription = null, modifier = Modifier.fillMaxSize())
        }
    }
}

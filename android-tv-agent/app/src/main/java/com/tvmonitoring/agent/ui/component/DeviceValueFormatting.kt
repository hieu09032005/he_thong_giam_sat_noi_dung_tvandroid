package com.tvmonitoring.agent.ui.component

import java.text.NumberFormat

internal fun formatBytes(bytes: Long?): String {
    if (bytes == null) return "Unavailable"

    val formatter = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 2 }
    return "${formatter.format(bytes / (1024.0 * 1024 * 1024))} GiB"
}

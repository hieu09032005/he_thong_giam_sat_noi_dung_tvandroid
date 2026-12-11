package com.tvmonitoring.agent.data.model

internal enum class UsageAccessStatus(val label: String) {
    GRANTED("Granted"),
    NOT_GRANTED("Not granted"),
    UNKNOWN("Unknown"),
}

internal data class UsageAccessInfo(val status: UsageAccessStatus, val checkedAtMillis: Long)

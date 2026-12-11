package com.tvmonitoring.agent.data.model

data class DeviceInfo(
    val manufacturer: String,
    val brand: String,
    val model: String,
    val deviceCodeName: String,
    val androidVersion: String,
    val sdkVersion: Int,
    val supportedAbis: List<String>,
    val availableProcessors: Int,
    val totalRamBytes: Long?,
    val availableRamBytes: Long?,
    val totalDataStorageBytes: Long?,
    val availableDataStorageBytes: Long?,
    val displayWidthPx: Int,
    val displayHeightPx: Int,
    val isTelevisionMode: Boolean,
)

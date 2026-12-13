package com.tvmonitoring.agent.data.backend

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

internal enum class NetworkStatus(val label: String) {
    Unknown("Unknown"), NoNetwork("No active network"),
    LocalOrUnvalidated("Network available · Internet not validated"),
    Validated("Internet validated")
}

internal class BackendNetwork(private val manager: ConnectivityManager) {
    fun current(): NetworkStatus = try {
        val network = manager.activeNetwork
        if (network == null) NetworkStatus.NoNetwork else status(manager.getNetworkCapabilities(network))
    } catch (_: SecurityException) {
        NetworkStatus.Unknown
    }

    val changes = callbackFlow {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { trySend(NetworkStatus.Unknown) }
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                trySend(status(capabilities))
            }
            override fun onLost(network: Network) { trySend(current()) }
        }
        try {
            manager.registerDefaultNetworkCallback(callback)
        } catch (_: RuntimeException) {
            trySend(current())
            close()
            return@callbackFlow
        }
        trySend(current())
        awaitClose { manager.unregisterNetworkCallback(callback) }
    }.distinctUntilChanged()

    private fun status(capabilities: NetworkCapabilities?): NetworkStatus = when {
        capabilities == null -> NetworkStatus.Unknown
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) -> NetworkStatus.Validated
        else -> NetworkStatus.LocalOrUnvalidated
    }
}

package com.ta7weel.core.jobs

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.PowerManager
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.scan

enum class NetworkState {
    None,

    /** Mobile data, or Wi-Fi that costs money, such as another phone's hotspot. */
    Metered,
    Unmetered
}

/** What the phone allows at the moment. */
data class Conditions(
    val network: NetworkState,
    val tooHot: Boolean,
    /** Another number after every change to another network, and when a network gets its internet back. */
    val connection: Long = 0
)

private data class Connection(val state: NetworkState, val number: Long)

internal fun watchConditions(context: Context): Flow<Conditions> =
    combine(watchNetwork(context), watchHeat(context)) { connection, tooHot ->
        Conditions(connection.state, tooHot, connection.number)
    }.distinctUntilChanged().conflate()

private fun watchNetwork(context: Context): Flow<Connection> = callbackFlow {
    val manager = context.getSystemService(ConnectivityManager::class.java)
    val callback = object : ConnectivityManager.NetworkCallback() {
        private var latest = Connection(NetworkState.None, 0)

        /** Battery savers can take the network away from an app in the background, while the phone itself has one. */
        private var isBlocked = false

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            latest = connection(network, capabilities)
            tell()
        }

        override fun onBlockedStatusChanged(network: Network, blocked: Boolean) {
            isBlocked = blocked
            tell()
        }

        override fun onLost(network: Network) {
            latest = Connection(NetworkState.None, 0)
            tell()
        }

        private fun tell() {
            trySend(if (isBlocked) latest.copy(state = NetworkState.None) else latest)
        }
    }
    val active = manager.activeNetwork
    trySend(connection(active, manager.getNetworkCapabilities(active)))
    manager.registerDefaultNetworkCallback(callback)
    awaitClose { manager.unregisterNetworkCallback(callback) }
}

private fun connection(network: Network?, capabilities: NetworkCapabilities?): Connection {
    val hasInternet = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    return Connection(networkState(capabilities), (network?.networkHandle ?: 0) * 2 + if (hasInternet) 1 else 0)
}

private fun networkState(capabilities: NetworkCapabilities?): NetworkState = when {
    capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) != true -> NetworkState.None
    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) -> NetworkState.Unmetered
    else -> NetworkState.Metered
}

private fun watchHeat(context: Context): Flow<Boolean> = callbackFlow {
    val manager = context.getSystemService(PowerManager::class.java)
    val listener = PowerManager.OnThermalStatusChangedListener { trySend(it) }
    trySend(manager.currentThermalStatus)
    manager.addThermalStatusListener(listener)
    awaitClose { manager.removeThermalStatusListener(listener) }
    // The first value is only the start of the sum.
}.scan(false, ::isTooHot).drop(1).distinctUntilChanged()

/**
 * Severe heat stops conversions until the phone has cooled down well. Going on as soon as the heat is no longer
 * severe would stop again within minutes, and a conversion starts from the beginning each time.
 */
internal fun isTooHot(before: Boolean, status: Int): Boolean =
    status >= PowerManager.THERMAL_STATUS_SEVERE || (before && status > PowerManager.THERMAL_STATUS_LIGHT)

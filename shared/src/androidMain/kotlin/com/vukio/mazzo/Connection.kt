package com.vukio.mazzo

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** How the phone reaches the internet, starting with how it is now. */
internal fun connection(context: Context): Flow<Connection> = callbackFlow {
    val manager = context.getSystemService(ConnectivityManager::class.java)
    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            trySend(capabilities.connection)
        }

        override fun onLost(network: Network) {
            trySend(Connection.None)
        }
    }
    trySend(manager.getNetworkCapabilities(manager.activeNetwork)?.connection ?: Connection.None)
    manager.registerDefaultNetworkCallback(callback)
    awaitClose { manager.unregisterNetworkCallback(callback) }
}

private val NetworkCapabilities.connection
    get() = when {
        !hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) -> Connection.None
        // Some mobile plans say that they do not charge for data.
        hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) || !hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ->
            Connection.Mobile
        else -> Connection.WiFi
    }

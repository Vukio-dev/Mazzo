package com.vukio.mazzo

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** Whether the phone reaches the internet, starting with how it is now. */
internal fun connection(context: Context): Flow<Boolean> = callbackFlow {
    val manager = context.getSystemService(ConnectivityManager::class.java)
    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            trySend(capabilities.reachesInternet)
        }

        override fun onLost(network: Network) {
            trySend(false)
        }
    }
    trySend(manager.getNetworkCapabilities(manager.activeNetwork)?.reachesInternet == true)
    manager.registerDefaultNetworkCallback(callback)
    awaitClose { manager.unregisterNetworkCallback(callback) }
}

private val NetworkCapabilities.reachesInternet get() = hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

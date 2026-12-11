package com.sapnaskitchen.aiagent.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import javax.inject.Inject
import javax.inject.Singleton

enum class Connectivity(val label: String) {
    ONLINE("Online"),
    NO_INTERNET("No internet"),
    OFFLINE("Offline"),
}

/** Live device connectivity. "ONLINE" requires Android to have validated real internet access. */
@Singleton
class ConnectivityObserver @Inject constructor(@ApplicationContext private val context: Context) {

    val status: Flow<Connectivity> = callbackFlow {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        if (cm == null) {
            trySend(Connectivity.OFFLINE); awaitClose { }; return@callbackFlow
        }
        fun current(): Connectivity {
            val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return Connectivity.OFFLINE
            return when {
                !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> Connectivity.OFFLINE
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) -> Connectivity.ONLINE
                else -> Connectivity.NO_INTERNET
            }
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { trySend(current()) }
            override fun onLost(network: Network) { trySend(current()) }
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { trySend(current()) }
        }
        trySend(current())
        cm.registerDefaultNetworkCallback(callback)
        awaitClose { cm.unregisterNetworkCallback(callback) }
    }.conflate().distinctUntilChanged()
}

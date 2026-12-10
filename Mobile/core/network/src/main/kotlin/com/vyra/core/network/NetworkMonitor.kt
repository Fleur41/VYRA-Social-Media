package com.vyra.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Whether the phone has a network that can reach the internet. The server can still be down. */
interface NetworkMonitor {
    val online: StateFlow<Boolean>
}

@Singleton
internal class AndroidNetworkMonitor @Inject constructor(@ApplicationContext context: Context) : NetworkMonitor {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val _online = MutableStateFlow(
        connectivity.getNetworkCapabilities(connectivity.activeNetwork)?.hasInternet() == true,
    )
    override val online: StateFlow<Boolean> = _online.asStateFlow()

    init {
        // Kept for the whole life of the app, like this object.
        connectivity.registerDefaultNetworkCallback(
            object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                    _online.value = capabilities.hasInternet()
                }

                override fun onLost(network: Network) {
                    _online.value = false
                }
            },
        )
    }

    // Not "validated": that check fails behind some networks that work, and would hide them.
    private fun NetworkCapabilities.hasInternet() = hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}

@Module
@InstallIn(SingletonComponent::class)
internal abstract class NetworkMonitorModule {
    @Binds
    abstract fun monitor(monitor: AndroidNetworkMonitor): NetworkMonitor
}

package com.kairo.android.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.Looper

/**
 * Reports when the phone has a validated Internet connection. The UI uses
 * this to show the offline state and to retry safe pending chat requests.
 */
class NetworkMonitor(
    context: Context,
    private val onAvailabilityChanged: (Boolean) -> Unit
) {
    private val appContext = context.applicationContext
    private val connectivity = appContext.getSystemService(ConnectivityManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var started = false
    private var lastReported: Boolean? = null

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            report(isOnline())
        }

        override fun onLost(network: Network) {
            main.postDelayed({ report(isOnline()) }, 300L)
        }

        override fun onCapabilitiesChanged(
            network: Network,
            networkCapabilities: NetworkCapabilities
        ) {
            report(isOnline())
        }

        override fun onUnavailable() {
            report(false)
        }
    }

    fun start() {
        if (started) return
        started = true
        try {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            connectivity?.registerNetworkCallback(request, callback)
        } catch (e: Exception) {
            // The initial check still works if registration is unavailable.
        }
        report(isOnline(), force = true)
    }

    fun stop() {
        if (!started) return
        started = false
        try {
            connectivity?.unregisterNetworkCallback(callback)
        } catch (e: Exception) {
            // Already unregistered.
        }
    }

    fun isOnline(): Boolean {
        val cm = connectivity ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun report(online: Boolean, force: Boolean = false) {
        main.post {
            if (!force && lastReported == online) return@post
            lastReported = online
            onAvailabilityChanged(online)
        }
    }
}

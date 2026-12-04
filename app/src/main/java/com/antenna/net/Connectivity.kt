package com.antenna.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * When the device comes (back) online, as Android sees it: a network becomes the one apps use
 * (Wi-Fi reconnecting, say, or mobile data taking over), or Android finds that the one there
 * reaches the internet ("validated"). [comebacks] counts those times, so what failed for want
 * of a connection can try again at the next one (PlayerViewModel). One callback for the whole
 * app, from the first time it's asked for.
 */
class Connectivity private constructor(context: Context) {

    private val _comebacks = MutableStateFlow(0)

    /** How many times the device has come (back) online since the app started ([Comebacks]). */
    val comebacks: StateFlow<Int> = _comebacks.asStateFlow()

    init {
        val comebacks = Comebacks()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = count(comebacks.available(network))

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) =
                count(comebacks.checked(network, capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)))

            override fun onLost(network: Network) = comebacks.lost(network)
        }
        try {
            context.getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(callback)
        } catch (e: RuntimeException) {
            // Some devices refuse it now and then; Try again still works without it.
            Log.w(TAG, "Can't follow the network", e)
        }
    }

    private fun count(cameOnline: Boolean) {
        if (cameOnline) _comebacks.update { it + 1 }
    }

    companion object {
        private const val TAG = "Connectivity"

        @Volatile
        private var instance: Connectivity? = null

        fun get(context: Context): Connectivity =
            instance ?: synchronized(this) {
                instance ?: Connectivity(context.applicationContext).also { instance = it }
            }
    }
}

/**
 * Follows the device's default network (the one apps use) through Android's callbacks, which
 * come one at a time: each says whether the device just came (back) online. Networks are only
 * compared, so anything will do for one (Android's [Network], or a test's).
 */
internal class Comebacks {
    private var current: Any? = null
    private var validated = false

    /** [network] is the default network now: online again, unless it already was. */
    fun available(network: Any): Boolean {
        if (network == current) return false
        current = network
        validated = false
        return true
    }

    /**
     * Android says whether [network] reaches the internet: online again when the default one
     * newly does (signal strength and the like change it too, and don't count).
     */
    fun checked(network: Any, validated: Boolean): Boolean {
        if (network != current) return false
        val newly = validated && !this.validated
        this.validated = validated
        return newly
    }

    /** [network] went: none is the default until another's available. */
    fun lost(network: Any) {
        if (network != current) return
        current = null
        validated = false
    }
}

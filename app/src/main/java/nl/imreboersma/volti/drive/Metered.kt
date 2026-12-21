package nl.imreboersma.volti.drive

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities

/**
 * Whether a download now uses data that I pay for: mobile data, or the hotspot of a phone. Android knows this as a
 * metered network. Volti asks only while it runs, and asks Android for no work in the background.
 */
internal class Metered(context: Context) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private var waiting: ConnectivityManager.NetworkCallback? = null

    /** Not without a network: then a download says that Google Drive is out of reach, not that it waits for Wi-Fi. */
    fun now(): Boolean = connectivity.activeNetwork != null && connectivity.isActiveNetworkMetered

    /**
     * Calls [onFree] once, when the network that Volti uses does not cost data and reaches the internet. Not for a
     * Wi-Fi without internet (a hall with a login page), where Android still uses mobile data. A second call before
     * that replaces the first. Android does not start Volti for this.
     */
    @Synchronized
    fun whenFree(onFree: () -> Unit) {
        stop()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                val free = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) &&
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                if (free && stop(this)) onFree()
            }
        }
        waiting = callback
        connectivity.registerDefaultNetworkCallback(callback)
    }

    /** Stops [callback], or the one that waits. False when that one is not the one that waits: it fired already. */
    @Synchronized
    private fun stop(callback: ConnectivityManager.NetworkCallback? = waiting): Boolean {
        if (callback == null || callback !== waiting) return false
        runCatching { connectivity.unregisterNetworkCallback(callback) }
        waiting = null
        return true
    }
}

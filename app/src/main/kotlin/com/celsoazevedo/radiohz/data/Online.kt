package com.celsoazevedo.radiohz.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether a default network with [capabilities] makes the phone online: it must have internet
 * capability. The one meaning of online, for the data layer and the player (docs/data.md, being
 * offline).
 */
internal fun isOnline(capabilities: NetworkCapabilities?): Boolean =
    capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true

/**
 * Whether the phone is online now, by [isOnline] of its default network's capabilities. Each
 * request asks Android this rather than take [DefaultNetwork.online], as the two can differ:
 * - Android tells the watch of a change some time after it. A request that failed because the
 *   network had just gone would count as the server's failure, or a logo's, and be held back.
 * - While Android blocks the app's use of the network, as Data Saver does in the background, it
 *   gives no default network here, but does not tell the watch that one is lost.
 */
internal fun isOnline(context: Context): Boolean {
    val connectivity = context.getSystemService(ConnectivityManager::class.java)
    return isOnline(connectivity.getNetworkCapabilities(connectivity.activeNetwork))
}

/**
 * Whether a default network with [capabilities] is one that is not metered, as Wi-Fi usually is:
 * the one meaning of Only on Wi-Fi, for the Icecast directory's list (docs/data.md, the Icecast
 * directory) and for songs' artwork (docs/playback.md, song artwork). A Wi-Fi network that Android
 * counts as metered, such as a phone's hotspot, is not one.
 */
private fun isUnmetered(capabilities: NetworkCapabilities): Boolean =
    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)

/**
 * The process's one watch of Android's default network, for as long as the process lives: whether
 * the phone is online ([online], by [isOnline] of the default network's capabilities), which
 * network makes it so ([network], its handle; null while offline), whether it is online on a
 * network that is not metered ([onlineUnmetered], by [isUnmetered] too; false while offline), and
 * whether the default network is not metered ([unmetered]; without one, what the last one was, or
 * false before the first). A short list on screen is checked again when the phone comes back online
 * (docs/data.md, refreshing), and the player opens its connection again over a new default network
 * (docs/playback.md, live behaviour).
 *
 * Each value is set by itself, so two of them read together may be of two networks: what asks for
 * both facts of [onlineUnmetered] must read that one, never [online] with [unmetered].
 */
internal class DefaultNetwork(context: Context) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val mutableNetwork =
        MutableStateFlow(
            connectivity.activeNetwork.handleIfOnline(
                connectivity.getNetworkCapabilities(connectivity.activeNetwork),
            ),
        )

    // The same fact as [mutableNetwork] having a value: the two are set together, below.
    private val mutableOnline = MutableStateFlow(mutableNetwork.value != null)

    private val mutableUnmetered =
        MutableStateFlow(
            connectivity.getNetworkCapabilities(connectivity.activeNetwork)?.let(::isUnmetered) ==
                true,
        )
    private val mutableOnlineUnmetered =
        MutableStateFlow(mutableOnline.value && mutableUnmetered.value)

    val network: StateFlow<Long?> = mutableNetwork.asStateFlow()
    val online: StateFlow<Boolean> = mutableOnline.asStateFlow()
    val unmetered: StateFlow<Boolean> = mutableUnmetered.asStateFlow()
    val onlineUnmetered: StateFlow<Boolean> = mutableOnlineUnmetered.asStateFlow()

    init {
        connectivity.registerDefaultNetworkCallback(
            DefaultNetworkCallback { network, capabilities ->
                capabilities?.let { mutableUnmetered.value = isUnmetered(it) }
                mutableOnlineUnmetered.value =
                    capabilities != null && isOnline(capabilities) && isUnmetered(capabilities)
                mutableNetwork.value = network.handleIfOnline(capabilities)
                mutableOnline.value = isOnline(capabilities)
            },
        )
    }

    private fun Network?.handleIfOnline(capabilities: NetworkCapabilities?): Long? =
        this?.takeIf { isOnline(capabilities) }?.networkHandle
}

/**
 * Gives [onChange] the phone's default network and its capabilities each time they change, and null
 * for both when it is lost.
 */
private class DefaultNetworkCallback(
    private val onChange: (Network?, NetworkCapabilities?) -> Unit,
) : ConnectivityManager.NetworkCallback() {
    // When the default network changes, the new one becomes available, and the old one may be
    // reported lost afterwards; only the loss of the one in use means no network.
    private var current: Network? = null

    // Android calls this at once after onAvailable for each new default network (from Android 8),
    // and again whenever that network's capabilities change.
    override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
        current = network
        onChange(network, networkCapabilities)
    }

    override fun onLost(network: Network) {
        if (current == null || network == current) {
            current = null
            onChange(null, null)
        }
    }
}

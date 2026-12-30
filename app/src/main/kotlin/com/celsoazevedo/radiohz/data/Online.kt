package com.celsoazevedo.radiohz.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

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
 * The process's one watch of Android's default network, for as long as the process lives: whether
 * the phone is online ([online], by [isOnline] of the default network's capabilities), and which
 * network makes it so ([network], its handle; null while offline). A short list on screen is
 * checked again when the phone comes back online (docs/data.md, refreshing), and the player opens
 * its connection again over a new default network (docs/playback.md, live behaviour).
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

    val network: StateFlow<Long?> = mutableNetwork.asStateFlow()
    val online: StateFlow<Boolean> = mutableOnline.asStateFlow()

    init {
        connectivity.registerDefaultNetworkCallback(
            DefaultNetworkCallback { network, capabilities ->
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

/**
 * Whether a default network with [capabilities] is one that is not metered, as Wi-Fi usually is:
 * the Icecast directory's list is downloaded only on such a network while Only on Wi-Fi is on
 * (docs/data.md, the Icecast directory). A Wi-Fi network that Android counts as metered, such as a
 * phone's hotspot, is not one.
 */
internal fun isUnmetered(capabilities: NetworkCapabilities?): Boolean =
    capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true

/** Whether the phone's default network is not metered now, by [isUnmetered] of its capabilities. */
internal fun isUnmetered(context: Context): Boolean {
    val connectivity = context.getSystemService(ConnectivityManager::class.java)
    return isUnmetered(connectivity.getNetworkCapabilities(connectivity.activeNetwork))
}

/**
 * Whether the phone's default network is not metered ([isUnmetered]), at once and each time that
 * changes, while collected: it watches Android's default network only then.
 */
internal fun unmeteredNetwork(context: Context): Flow<Boolean> = callbackFlow {
    val connectivity = context.getSystemService(ConnectivityManager::class.java)
    trySend(isUnmetered(context))
    val callback = DefaultNetworkCallback { _, capabilities -> trySend(isUnmetered(capabilities)) }
    connectivity.registerDefaultNetworkCallback(callback)
    awaitClose { connectivity.unregisterNetworkCallback(callback) }
}
    .distinctUntilChanged()

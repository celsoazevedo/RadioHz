package com.celsoazevedo.radiohz.playback.cast

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import com.celsoazevedo.radiohz.data.DebugLog

/** One of the phone's networks, as it was when looked at: once it drops, it never works again. */
internal class PhoneNetwork(
    val network: Network,
    private val capabilities: NetworkCapabilities,
    val link: LinkProperties,
) {
    val isVpn: Boolean
        get() = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)

    /** On mobile data or a VPN, where no device to cast to is. */
    val isAway: Boolean
        get() = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) || isVpn

    /** Wi-Fi or wired, and not a VPN over it, which counts as both. */
    val isLocal: Boolean
        get() =
            !isVpn &&
                (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
}

/**
 * The networks the phone has now, or null when Android does not say. Its service may throw while
 * they change, and on some Android 11 devices it throws a SecurityException for no reason
 * (https://issuetracker.google.com/issues/175055271).
 */
@Suppress("DEPRECATION") // allNetworks: one look at what is there, not a watch.
internal fun phoneNetworks(context: Context): List<PhoneNetwork>? {
    val manager = context.getSystemService(ConnectivityManager::class.java)
    return try {
        manager.allNetworks.mapNotNull { network ->
            PhoneNetwork(
                network,
                manager.getNetworkCapabilities(network) ?: return@mapNotNull null,
                manager.getLinkProperties(network) ?: return@mapNotNull null,
            )
        }
    } catch (e: RuntimeException) {
        DebugLog.add("no networks: $e")
        null
    }
}

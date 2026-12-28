package com.celsoazevedo.radiohz.playback.cast.dlna

import android.content.Context
import android.net.LinkProperties
import android.net.Network
import com.celsoazevedo.radiohz.data.validation.isGloballyRoutable
import com.celsoazevedo.radiohz.playback.cast.inSubnet
import com.celsoazevedo.radiohz.playback.cast.phoneNetworks
import java.io.IOException
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.Socket
import javax.net.SocketFactory

/**
 * A network the phone shares with devices, a Wi-Fi or a wired one, as the phone is on it. IPv4
 * only, which every renderer speaks.
 */
internal class LocalNetwork(
    /** The phone's own address on it. */
    val address: InetAddress,
    val networkInterface: NetworkInterface,
    /** Whether an address is one of a device on it ([isLocalDevice]). */
    val reaches: (InetAddress) -> Boolean,
    /** Makes sockets that stay on it, where Android lets the app choose. */
    val sockets: SocketFactory = SocketFactory.getDefault(),
    /** Keeps a datagram socket on it, likewise. */
    val bind: (DatagramSocket) -> Unit = {},
)

/** An address of the phone and how many of its first bits name the network. */
internal class Subnet(val address: Inet4Address, private val length: Int) {
    /**
     * Whether [other] is in it. A network of no bits, which would be all of the internet, has none.
     */
    fun holds(other: Inet4Address): Boolean = length > 0 && inSubnet(other, address, length)

    /** Whether [other] is this network's broadcast address. */
    fun isBroadcast(other: Inet4Address): Boolean =
        length in 1..30 && holds(other) && (other.bits() or (-1L shl (32 - length))) == -1L

    /**
     * Whether a public address on it can be a device beside the phone: a few networks give their
     * devices such addresses, but none is so large that it could claim much of the internet.
     */
    val mayBePublic = length >= SMALLEST_PUBLIC_PREFIX

    private fun Inet4Address.bits() =
        address.fold(0L) { bits, byte -> (bits shl 8) or (byte.toLong() and 0xff) }

    private companion object {
        const val SMALLEST_PUBLIC_PREFIX = 16
    }
}

/**
 * Whether the app may speak to a renderer at [address] over the network where the phone is [own]:
 * the opposite of the rule for everything else the app connects to
 * ([com.celsoazevedo.radiohz.data.validation.isGloballyRoutable]). It must be in the phone's own
 * subnet, or be a private or link-local address that is not in the subnet of [others], the phone's
 * other networks, a VPN's among them. Never the phone itself, loopback, broadcast or multicast, nor
 * a public address outside the subnet.
 */
internal fun isLocalDevice(address: InetAddress, own: Subnet, others: List<Subnet>): Boolean {
    if (address !is Inet4Address || address == own.address) return false
    val first = address.address[0].toInt() and 0xff
    return when {
        first == 0 || first == 127 || first >= 224 || own.isBroadcast(address) -> false
        own.holds(address) -> own.mayBePublic || !isGloballyRoutable(address)
        else ->
            (address.isSiteLocalAddress || address.isLinkLocalAddress) &&
                others.none { it.holds(address) }
    }
}

/** The phone's Wi-Fi and wired networks now, without VPN tunnels and mobile data. */
internal fun localNetworks(context: Context): List<LocalNetwork> {
    val all = phoneNetworks(context).orEmpty()
    return all.mapNotNull { one ->
        val network = one.network
        val own = one.link.subnets().firstOrNull()
        if (own == null || !one.isLocal) return@mapNotNull null
        val others = all.filter { it !== one }.flatMap { it.link.subnets() }
        LocalNetwork(
            address = own.address,
            networkInterface = interfaceOf(own.address) ?: return@mapNotNull null,
            reaches = { isLocalDevice(it, own, others) },
            sockets = NetworkSockets(network),
            bind = { socket ->
                try {
                    network.bindSocket(socket)
                } catch (_: IOException) {
                    // As in NetworkSockets.
                }
            },
        )
    }
}

private fun LinkProperties.subnets() = linkAddresses.mapNotNull { link ->
    (link.address as? Inet4Address)?.let { Subnet(it, link.prefixLength) }
}

private fun interfaceOf(address: InetAddress): NetworkInterface? =
    try {
        NetworkInterface.getByInetAddress(address)
    } catch (_: IOException) {
        null
    }

/**
 * Sockets on [network], so that a VPN does not take them elsewhere. Android refuses that choice
 * under a VPN that allows no way round it; such a VPN may still leave the local network alone, so
 * the socket is then an ordinary one, and [LocalClient] checks which way it went.
 */
private class NetworkSockets(private val network: Network) : SocketFactory() {
    override fun createSocket(): Socket =
        try {
            network.socketFactory.createSocket()
        } catch (_: IOException) {
            Socket()
        }

    override fun createSocket(host: String, port: Int) = unconnectedOnly()

    override fun createSocket(host: String, port: Int, from: InetAddress, fromPort: Int) =
        unconnectedOnly()

    override fun createSocket(host: InetAddress, port: Int) = unconnectedOnly()

    override fun createSocket(host: InetAddress, port: Int, from: InetAddress, fromPort: Int) =
        unconnectedOnly()

    private fun unconnectedOnly(): Socket =
        throw UnsupportedOperationException("OkHttp connects its sockets itself")
}

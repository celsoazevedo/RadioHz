package com.celsoazevedo.radiohz.playback.cast

import android.content.Context
import java.io.IOException
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.NetworkInterface

/** An address of the phone's, on the interface [network], in a network of [prefixLength] bits. */
internal class PhoneAddress(
    val network: String,
    val address: InetAddress,
    val prefixLength: Int,
    /** Whether it is on mobile data or a VPN, where the relay must never listen. */
    val away: Boolean = false,
) {
    /** Whether [other] is in this address's network. */
    fun reaches(other: InetAddress): Boolean {
        val own = address.address
        val bytes = other.address
        if (own.size != bytes.size) return false
        // Every interface has the same link-local IPv6 network; the scope says which it is.
        if (address is Inet6Address && other is Inet6Address && other.isLinkLocalAddress) {
            if (other.scopeId != 0 && other.scopeId != address.scopeId) return false
        }
        return (0 until prefixLength.coerceIn(0, own.size * 8)).all { bit ->
            val mask = 0x80 shr bit % 8
            own[bit / 8].toInt() and mask == bytes[bit / 8].toInt() and mask
        }
    }
}

/**
 * The phone's address that a device at [device] can reach, for the relay to listen on, or null. It
 * is the one of [phone] on the device's network, never on mobile data or a VPN, and an IPv4 address
 * where that network has one: a device found by an IPv6 address has an IPv4 one too, and a
 * link-local IPv6 address means nothing in a URL. A device on another network, as behind a second
 * router, is given the address the phone would reach it from ([route]), unless that is on mobile
 * data or a VPN.
 */
internal fun relayAddress(
    device: InetAddress,
    phone: List<PhoneAddress>,
    route: () -> InetAddress?,
): PhoneAddress? {
    val usable = phone.filter { !it.away }
    val near = usable.filter { it.reaches(device) }.maxByOrNull { it.prefixLength }
    val candidates =
        if (near != null) {
            listOf(near) + usable.filter { it.network == near.network }
        } else {
            val from = route()
            usable.filter { it.address == from }
        }
    val named = candidates.filter { it.address is Inet4Address || !it.address.isLinkLocalAddress }
    return named.firstOrNull { it.address is Inet4Address } ?: named.firstOrNull()
}

/** The same, among the addresses the phone has now. It asks the system: not on the main thread. */
internal fun relayAddress(context: Context, device: InetAddress): PhoneAddress? =
    relayAddress(device, phoneAddresses(context)) { routeTo(device) }

/**
 * Every address of the phone's, by interface: Android lists its own networks, but not that of a
 * hotspot the phone makes, which a device may be on.
 */
internal fun phoneAddresses(context: Context): List<PhoneAddress> =
    try {
        // Not knowing which are away, none is used.
        val networks = phoneNetworks(context) ?: return emptyList()
        val away = networks.filter { it.isAway }.map { it.link.interfaceName }
        NetworkInterface.getNetworkInterfaces().asSequence().toList().flatMap { network ->
            // An IPv6-only mobile network has a second interface for IPv4, named after its own.
            val isAway = network.isPointToPoint || network.name.removePrefix("v4-") in away
            network.interfaceAddresses.map {
                PhoneAddress(network.name, it.address, it.networkPrefixLength.toInt(), isAway)
            }
        }
    } catch (_: IOException) {
        // An interface went as it was read. The next try reads them again.
        emptyList()
    }

/** The address the phone would send to [device] from. Connecting a UDP socket sends nothing. */
private fun routeTo(device: InetAddress): InetAddress? =
    try {
        DatagramSocket().use {
            it.connect(device, ANY_PORT)
            it.localAddress
        }
    } catch (_: IOException) {
        null
    }

private const val ANY_PORT = 9

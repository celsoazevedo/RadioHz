package com.celsoazevedo.radiohz.playback.cast

import android.content.Context
import java.io.IOException
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.concurrent.TimeUnit

/** An address of the phone's, on the interface [network], in a network of [prefixLength] bits. */
internal class PhoneAddress(
    val network: String,
    val address: InetAddress,
    val prefixLength: Int,
    /** Whether it is on mobile data or a VPN, where the relay must never listen. */
    val away: Boolean = false,
    /**
     * The address the device is given, where it is not [address]: on a Chromebook, ChromeOS's own
     * on the home network, which passes connections on to Android's [address].
     */
    val given: InetAddress = address,
) {
    /** Whether [other] is in this address's network. */
    fun reaches(other: InetAddress): Boolean {
        // Every interface has the same link-local IPv6 network; the scope says which it is.
        if (address is Inet6Address && other is Inet6Address && other.isLinkLocalAddress) {
            if (other.scopeId != 0 && other.scopeId != address.scopeId) return false
        }
        return inSubnet(other, address, prefixLength)
    }
}

/** Whether [address] is in the subnet of [own], whose first [prefixLength] bits name it. */
internal fun inSubnet(address: InetAddress, own: InetAddress, prefixLength: Int): Boolean {
    val bytes = address.address
    val ownBytes = own.address
    if (bytes.size != ownBytes.size) return false
    return (0 until prefixLength.coerceIn(0, bytes.size * 8)).all { bit ->
        val mask = 0x80 shr bit % 8
        bytes[bit / 8].toInt() and mask == ownBytes[bit / 8].toInt() and mask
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
        ?.let { found -> givenOnChromeOs(found, device) { chromeOsHostAddress(context) } }

/**
 * [found] as the device at [device] is to reach it. Android on a Chromebook has a network of its
 * own behind ChromeOS, which the home network cannot reach; ChromeOS passes connections to its own
 * IPv4 address there on to Android (chromeos.dev, Multiplayer networking). So where [found] is not
 * on the device's network, the device is given that address, [host], if there is one.
 */
internal fun givenOnChromeOs(
    found: PhoneAddress,
    device: InetAddress,
    host: () -> InetAddress?,
): PhoneAddress {
    if (found.reaches(device) || found.address !is Inet4Address) return found
    val given = host() as? Inet4Address ?: return found
    return PhoneAddress(found.network, found.address, found.prefixLength, found.away, given)
}

/**
 * ChromeOS's own IPv4 address on the home network, read as Google gives it, from Android's system
 * property, by `getprop` (chromeos.dev, Multiplayer networking); null on any other device, or when
 * it cannot be read.
 */
private fun chromeOsHostAddress(context: Context): InetAddress? {
    val packages = context.packageManager
    if (CHROME_OS_FEATURES.none(packages::hasSystemFeature)) return null
    return HOST_ADDRESS_PROPERTIES.firstNotNullOfOrNull { property ->
        systemProperty(property)?.let(::numericIpv4)
    }
}

/**
 * [text] as an IPv4 address, only if it is one in four decimal parts ("192.168.1.23"): never a name
 * to look up. Nowhere and the phone itself are none.
 */
internal fun numericIpv4(text: String): Inet4Address? {
    val parts = text.trim().split('.')
    if (parts.size != 4) return null
    val bytes = parts.map { part ->
        if (part.isEmpty() || part.length > 3 || !part.all { it in '0'..'9' }) return null
        part.toInt().takeIf { it <= 255 }?.toByte() ?: return null
    }
    val address = InetAddress.getByAddress(bytes.toByteArray()) as Inet4Address
    return address.takeUnless { it.isAnyLocalAddress || it.isLoopbackAddress }
}

/** An Android system property, as `getprop` gives it; null when it cannot be read in time. */
private fun systemProperty(name: String): String? =
    try {
        val process = ProcessBuilder(GETPROP, name).redirectErrorStream(true).start()
        try {
            if (!process.waitFor(GETPROP_WAIT_MS, TimeUnit.MILLISECONDS)) return null
            process.inputStream.bufferedReader().use { it.readText() }.ifBlank { null }
        } finally {
            process.destroy()
        }
    } catch (_: IOException) {
        null
    }

/** What ChromeOS's Android says it is (Android Developers, Build for ChromeOS). */
private val CHROME_OS_FEATURES = listOf("org.chromium.arc", "org.chromium.arc.device_management")

/** The property's name now, then before it moved to the vendor's properties. */
private val HOST_ADDRESS_PROPERTIES =
    listOf("vendor.arc.net.ipv4.host_address", "arc.net.ipv4.host_address")

private const val GETPROP = "/system/bin/getprop"
private const val GETPROP_WAIT_MS = 1_000L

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

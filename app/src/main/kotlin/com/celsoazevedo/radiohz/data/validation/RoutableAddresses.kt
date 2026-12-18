package com.celsoazevedo.radiohz.data.validation

import java.net.InetAddress

/**
 * Whether the app may connect to [address]: false for every address that is not globally routable
 * (docs/quality.md, network).
 *
 * IPv4: refuses 0.0.0.0/8, 10.0.0.0/8, 100.64.0.0/10 (carrier-grade NAT), 127.0.0.0/8,
 * 169.254.0.0/16, 172.16.0.0/12, 192.168.0.0/16, 224.0.0.0/4 (multicast) and 240.0.0.0/4 (which
 * holds the broadcast address).
 *
 * IPv6: an IPv4 address carried inside an IPv6 one is judged as that IPv4 address: IPv4-mapped
 * (::ffff:0:0/96), NAT64 (64:ff9b::/96) and 6to4 (2002::/16). Local-use NAT64 (64:ff9b:1::/48) is
 * refused whole: where its IPv4 address sits depends on the network's prefix length, so it cannot
 * be read reliably. Anything else is allowed only inside 2000::/3, the only block IANA hands out
 * for global unicast; this refuses ::, ::1, link-local fe80::/10, unique-local fc00::/7, multicast
 * ff00::/8 and the reserved rest.
 */
internal fun isGloballyRoutable(address: InetAddress): Boolean {
    val bytes = address.address
    return when (bytes.size) {
        4 -> isRoutableIpv4(bytes)
        16 -> isRoutableIpv6(bytes)
        else -> false
    }
}

private fun isRoutableIpv4(bytes: ByteArray): Boolean {
    val a = bytes[0].toInt() and 0xff
    val b = bytes[1].toInt() and 0xff
    return when {
        a == 0 || a == 10 || a == 127 -> false
        a == 100 && b in 64..127 -> false
        a == 169 && b == 254 -> false
        a == 172 && b in 16..31 -> false
        a == 192 && b == 168 -> false
        a >= 224 -> false
        else -> true
    }
}

private fun isRoutableIpv6(bytes: ByteArray): Boolean {
    fun u16(index: Int) =
        ((bytes[index].toInt() and 0xff) shl 8) or (bytes[index + 1].toInt() and 0xff)
    fun allZero(range: IntRange) = range.all { bytes[it].toInt() == 0 }
    return when {
        allZero(0..9) && u16(10) == 0xffff -> isRoutableIpv4(bytes.copyOfRange(12, 16))
        u16(0) == 0x0064 && u16(2) == 0xff9b && allZero(4..11) ->
            isRoutableIpv4(bytes.copyOfRange(12, 16))
        u16(0) == 0x0064 && u16(2) == 0xff9b && u16(4) == 0x0001 -> false
        u16(0) == 0x2002 -> isRoutableIpv4(bytes.copyOfRange(2, 6))
        else -> (bytes[0].toInt() and 0xe0) == 0x20
    }
}

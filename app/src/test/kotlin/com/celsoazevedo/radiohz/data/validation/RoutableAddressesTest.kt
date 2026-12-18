package com.celsoazevedo.radiohz.data.validation

import java.net.Inet6Address
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** The address rule (docs/quality.md, network), range by range, at each edge. */
class RoutableAddressesTest {
    @Test
    fun blockedIpv4Ranges() {
        assertBlocked(
            mapOf(
                "0.0.0.0/8, unspecified" to listOf("0.0.0.0", "0.255.255.255"),
                "10.0.0.0/8, private" to listOf("10.0.0.0", "10.255.255.255"),
                "100.64.0.0/10, carrier-grade NAT" to listOf("100.64.0.0", "100.127.255.255"),
                "127.0.0.0/8, loopback" to listOf("127.0.0.1", "127.255.255.254"),
                "169.254.0.0/16, link-local" to listOf("169.254.0.1", "169.254.255.255"),
                "172.16.0.0/12, private" to listOf("172.16.0.0", "172.31.255.255"),
                "192.168.0.0/16, private" to listOf("192.168.0.0", "192.168.255.255"),
                "224.0.0.0/4, multicast" to listOf("224.0.0.1", "239.255.255.255"),
                "240.0.0.0/4, reserved" to listOf("240.0.0.1", "255.255.255.254"),
                "broadcast" to listOf("255.255.255.255"),
            ),
        )
    }

    @Test
    fun publicIpv4AddressesNextToBlockedRanges() {
        assertAllowed(
            "1.0.0.1",
            "9.255.255.255",
            "11.0.0.0",
            "100.63.255.255",
            "100.128.0.0",
            "126.255.255.255",
            "128.0.0.0",
            "169.253.255.255",
            "169.255.0.0",
            "172.15.255.255",
            "172.32.0.0",
            "192.167.255.255",
            "192.169.0.0",
            "223.255.255.255",
            "91.98.4.78",
        )
    }

    @Test
    fun blockedIpv6Ranges() {
        assertBlocked(
            mapOf(
                "unspecified" to listOf("::"),
                "loopback" to listOf("::1"),
                "fe80::/10, link-local" to listOf("fe80::1", "febf:ffff::1"),
                "fc00::/7, unique-local" to listOf("fc00::1", "fdff:ffff::1"),
                "ff00::/8, multicast" to listOf("ff02::1", "ff0e::1"),
                "fec0::/10, site-local, deprecated" to listOf("fec0::1"),
                "::/96, IPv4-compatible, deprecated" to listOf("::7f00:1", "::808:808"),
                "100::/64, discard-only" to listOf("100::1"),
                "64:ff9b:1::/48, local-use NAT64" to
                    listOf("64:ff9b:1::1", "64:ff9b:1:ffff::808:808"),
            ),
        )
    }

    @Test
    fun publicIpv6Addresses() {
        assertAllowed("2001:4860:4860::8888", "2a01:4f8:1c1d:699::1", "3fff:ffff::1")
    }

    /** IPv4 inside IPv6 (mapped, NAT64, 6to4) is judged as the IPv4 address it carries. */
    @Test
    fun embeddedIpv4() {
        val blocked =
            listOf(
                "0.0.0.0",
                "10.0.0.1",
                "100.64.0.1",
                "127.0.0.1",
                "169.254.169.254",
                "172.16.0.1",
                "192.168.1.1",
                "224.0.0.1",
                "240.0.0.1",
                "255.255.255.255",
            )
        val forms =
            mapOf(
                "IPv4-mapped" to { ipv4: String -> "::ffff:$ipv4" },
                "NAT64" to { ipv4: String -> "64:ff9b::$ipv4" },
                "6to4" to { ipv4: String -> sixToFour(ipv4) },
            )
        assertBlocked(forms.mapValues { (_, form) -> blocked.map(form) })
        assertAllowed(
            *forms.values
                .flatMap { form -> listOf("8.8.8.8", "91.98.4.78").map(form) }
                .toTypedArray(),
        )
    }

    /** Java turns IPv4-mapped addresses into IPv4 ones; the raw 16-byte form is judged the same. */
    @Test
    fun rawIpv4MappedBytes() {
        val bytes = ByteArray(16)
        bytes[10] = -1
        bytes[11] = -1
        bytes[12] = 10
        bytes[15] = 1
        assertFalse(isGloballyRoutable(Inet6Address.getByAddress(null, bytes, null)))
    }

    private fun assertBlocked(ranges: Map<String, List<String>>) {
        val wrong = ranges.flatMap { (range, addresses) ->
            addresses
                .filter { isGloballyRoutable(InetAddress.getByName(it)) }
                .map { "$it ($range)" }
        }
        assertEquals("Allowed but should be blocked", emptyList<String>(), wrong)
    }

    private fun assertAllowed(vararg addresses: String) {
        val wrong = addresses.filterNot { isGloballyRoutable(InetAddress.getByName(it)) }
        assertEquals("Blocked but should be allowed", emptyList<String>(), wrong)
    }

    private fun sixToFour(ipv4: String): String {
        val b = InetAddress.getByName(ipv4).address.map { it.toInt() and 0xff }
        return "2002:%02x%02x:%02x%02x::1".format(b[0], b[1], b[2], b[3])
    }
}

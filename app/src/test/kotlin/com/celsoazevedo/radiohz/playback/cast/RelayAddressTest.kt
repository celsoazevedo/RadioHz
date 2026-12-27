package com.celsoazevedo.radiohz.playback.cast

import java.net.Inet6Address
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which of the phone's addresses the relay listens on, for a device at a given address. */
class RelayAddressTest {
    private val loopback = phone("lo", "127.0.0.1", 8)
    private val wifi = phone("wlan0", "192.168.1.20", 24)
    private val wifi6 = phone("wlan0", "2001:db8:1::20", 64)
    private val wifiLocal6 = phone("wlan0", "fe80::20", 64, scope = 3)
    private val mobile = phone("rmnet0", "10.40.1.2", 8, away = true)
    private val mobileLocal6 = phone("rmnet0", "fe80::40", 64, scope = 2, away = true)
    private val hotspot = phone("ap0", "192.168.43.1", 24)
    private val vpn = phone("tun0", "10.8.0.2", 24, away = true)
    private val all = listOf(loopback, mobileLocal6, mobile, vpn, wifiLocal6, wifi6, wifi, hotspot)

    @Test
    fun theAddressOnTheDevicesNetwork() {
        assertEquals("192.168.1.20", chosen("192.168.1.50"))
        assertEquals("192.168.43.1", chosen("192.168.43.7"))
    }

    /** A device found by its IPv6 address, global or link-local, is served over IPv4. */
    @Test
    fun ipv4WhereTheNetworkHasIt() {
        assertEquals("192.168.1.20", chosen("2001:db8:1::50"))
        assertEquals("192.168.1.20", chosen(address("fe80::50", scope = 3)))
    }

    @Test
    fun ipv6WhereTheNetworkHasNothingElse() {
        val phone = listOf(mobile, wifiLocal6, wifi6)
        assertEquals("2001:db8:1:0:0:0:0:20", chosen("2001:db8:1::50", phone))
        assertEquals("2001:db8:1:0:0:0:0:20", chosen(address("fe80::50", scope = 3), phone))
        // A link-local address means nothing to a device in a URL.
        assertNull(chosen(address("fe80::50", scope = 3), listOf(wifiLocal6)))
    }

    /** The smaller network wins, as in routing. */
    @Test
    fun theNarrowestNetworkThatHasTheDevice() {
        val wide = phone("eth0", "192.168.0.9", 16)
        assertEquals("192.168.1.20", chosen("192.168.1.50", listOf(wide, wifi)))
        assertEquals("192.168.0.9", chosen("192.168.7.50", listOf(wide, wifi)))
    }

    /** A VPN whose range holds the device's address, or that all is sent through, is never used. */
    @Test
    fun neverAVpnsAddress() {
        assertNull(chosen("10.8.0.50"))
        assertNull(chosen("192.168.7.50", route = "10.8.0.2"))
        val wideVpn = phone("tun0", "192.168.1.77", 28, away = true)
        assertEquals("192.168.1.20", chosen("192.168.1.70", listOf(wideVpn, wifi)))
    }

    /** Off Wi-Fi, a device last seen there must not have the relay listen on mobile data. */
    @Test
    fun neverAnAddressOnMobileData() {
        assertNull(chosen("10.40.1.3", listOf(loopback, mobile, mobileLocal6)))
        assertNull(chosen("192.168.1.50", listOf(loopback, mobile), route = "10.40.1.2"))
    }

    /** A device on another network, as behind a second router: where the phone would send from. */
    @Test
    fun aDeviceElsewhereGetsTheAddressThePhoneWouldReachItFrom() {
        assertEquals("192.168.1.20", chosen("192.168.7.50", route = "192.168.1.20"))
        assertNull(chosen("192.168.7.50", route = null))
        assertNull(chosen("192.168.7.50", route = "0.0.0.0"))
    }

    /**
     * On a Chromebook, Android's own network is behind ChromeOS: a device elsewhere is given
     * ChromeOS's address, which passes connections on, while the relay listens on Android's.
     */
    @Test
    fun onAChromebookTheDeviceIsGivenChromeOsAddress() {
        val android = phone("eth0", "100.115.92.2", 30)
        val device = address("192.168.1.19")
        val host = address("192.168.1.23")
        val given = givenOnChromeOs(android, device) { host }
        assertEquals(android.address, given.address)
        assertEquals(host, given.given)
        // Where Android reaches the device itself, or ChromeOS gives nothing, nothing changes.
        assertEquals(wifi.address, givenOnChromeOs(wifi, address("192.168.1.50")) { host }.given)
        assertEquals(android.address, givenOnChromeOs(android, device) { null }.given)
        assertEquals(
            android.address,
            givenOnChromeOs(android, device) { address("2001:db8:1::23") }.given,
        )
    }

    /** ChromeOS's address is taken only as four decimal parts, never as a name to look up. */
    @Test
    fun onlyAWrittenOutIpv4AddressIsTaken() {
        assertEquals(address("192.168.1.23"), numericIpv4("192.168.1.23\n"))
        for (text in listOf("", "192.168.1", "192.168.1.256", "radio.example", "1.2.3.4.5")) {
            assertNull(text, numericIpv4(text))
        }
        assertNull(numericIpv4("0.0.0.0"))
        assertNull(numericIpv4("127.0.0.1"))
    }

    @Test
    fun aNetworkReachesItsOwnAddressesOnly() {
        assertTrue(wifi.reaches(address("192.168.1.255")))
        assertFalse(wifi.reaches(address("192.168.2.1")))
        assertFalse(wifi.reaches(address("2001:db8:1::20")))
        val part = phone("wlan0", "10.0.0.130", 25)
        assertTrue(part.reaches(address("10.0.0.129")))
        assertFalse(part.reaches(address("10.0.0.127")))
        // The same link-local network is on every interface: the scope tells them apart.
        assertTrue(wifiLocal6.reaches(address("fe80::1", scope = 3)))
        assertFalse(wifiLocal6.reaches(address("fe80::1", scope = 2)))
        assertTrue(wifiLocal6.reaches(address("fe80::1")))
    }

    private fun chosen(
        device: String,
        phone: List<PhoneAddress> = all,
        route: String? = null,
    ): String? = chosen(address(device), phone, route)

    private fun chosen(
        device: InetAddress,
        phone: List<PhoneAddress> = all,
        route: String? = null,
    ): String? =
        relayAddress(device, phone) { route?.let { address(it) } }
            ?.address
            ?.hostAddress
            ?.substringBefore('%')

    private fun phone(
        network: String,
        address: String,
        prefix: Int,
        scope: Int = 0,
        away: Boolean = false,
    ) = PhoneAddress(network, address(address, scope), prefix, away)

    private fun address(text: String, scope: Int = 0): InetAddress {
        val address = InetAddress.getByName(text)
        return if (scope == 0) address else Inet6Address.getByAddress(null, address.address, scope)
    }
}

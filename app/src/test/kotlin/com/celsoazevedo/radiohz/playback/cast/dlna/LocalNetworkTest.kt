package com.celsoazevedo.radiohz.playback.cast.dlna

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkAddress
import android.net.LinkProperties
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.net.Inet4Address
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/** Which addresses the app may speak to as devices on the local network. */
@RunWith(AndroidJUnit4::class)
class LocalNetworkTest {
    private fun address(text: String) = InetAddress.getByName(text)

    private fun subnet(text: String): Subnet {
        val (address, length) = text.split('/')
        return Subnet(address(address) as Inet4Address, length.toInt())
    }

    private fun assertLocal(expected: Boolean, own: String, vararg devices: String) =
        devices.forEach {
            val others = listOf(subnet("10.8.0.2/24"), subnet("192.168.77.3/32"))
            assertEquals(it, expected, isLocalDevice(address(it), subnet(own), others))
        }

    @Test
    fun devicesOnThePhonesNetworkAreLocal() {
        assertLocal(true, "192.168.1.20/24", "192.168.1.1", "192.168.1.254")
        // A larger home network, or two joined by a router.
        assertLocal(true, "192.168.1.20/24", "192.168.2.9", "10.0.0.7", "172.20.1.1", "169.254.3.4")
        // A few networks give their devices public addresses.
        assertLocal(true, "130.10.4.20/22", "130.10.5.9")
    }

    @Test
    fun everythingElseIsRefused() {
        assertLocal(
            false,
            "192.168.1.20/24",
            "192.168.1.20", // The phone itself.
            "192.168.1.255",
            "127.0.0.1",
            "0.0.0.0",
            "239.255.255.250",
            "255.255.255.255",
            "8.8.8.8",
            "130.10.5.9",
            "100.64.1.1",
            // On the phone's VPN and on another of its networks.
            "10.8.0.1",
            "192.168.77.3",
            "::1",
            "fe80::1",
            "fd00::1",
            "2001:db8::1",
        )
    }

    @Test
    fun aNetworkThatClaimsTheInternetDoesNotGetIt() {
        assertLocal(false, "8.8.4.4/0", "8.8.8.8", "1.1.1.1")
        assertLocal(false, "8.8.4.4/4", "8.8.8.8")
    }

    @Test
    fun aDeviceOnBothTheWifiAndTheCableIsLocal() {
        val own = subnet("192.168.1.20/24")
        assertEquals(
            true,
            isLocalDevice(address("192.168.1.5"), own, listOf(subnet("192.168.1.21/24"))),
        )
    }

    /**
     * The phone has Wi-Fi, where this computer's own address stands for its, mobile data and a VPN.
     */
    @Test
    fun onlyTheWifiAndTheCableAreSharedWithDevices() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = context.getSystemService(ConnectivityManager::class.java)
        shadowOf(manager).clearAllNetworks()
        fun add(id: Int, transport: Int, address: String) {
            val network = ShadowNetwork.newInstance(id)
            shadowOf(manager).addNetwork(network, null)
            val has = ShadowNetworkCapabilities.newInstance()
            shadowOf(has).addTransportType(transport)
            // A VPN counts as what it runs over, too.
            if (transport == NetworkCapabilities.TRANSPORT_VPN) {
                shadowOf(has).addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            }
            shadowOf(manager).setNetworkCapabilities(network, has)
            val link =
                ReflectionHelpers.callConstructor(
                    LinkAddress::class.java,
                    ClassParameter.from(String::class.java, address),
                )
            val links = LinkProperties().apply { setLinkAddresses(listOf(link)) }
            shadowOf(manager).setLinkProperties(network, links)
        }
        add(1, NetworkCapabilities.TRANSPORT_VPN, "10.8.0.2/24")
        add(2, NetworkCapabilities.TRANSPORT_CELLULAR, "10.55.1.2/30")
        add(3, NetworkCapabilities.TRANSPORT_WIFI, "127.0.0.1/24")
        val network = localNetworks(context).single()
        assertEquals("127.0.0.1", network.address.hostAddress)
        assertEquals(true, network.reaches(address("192.168.1.5")))
        assertEquals(false, network.reaches(address("10.8.0.1")))
        assertEquals(false, network.reaches(address("10.55.1.1")))
        assertEquals(false, network.reaches(address("8.8.8.8")))
    }
}

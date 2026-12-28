package com.celsoazevedo.radiohz.playback.cast

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.AddressRefusedException
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketTimeoutException
import java.security.KeyStore
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Which addresses are connected to, and a machine that accepts a connection and says nothing. */
@RunWith(AndroidJUnit4::class)
class CastSocketsTest {
    private fun withSilentMachine(test: suspend (Socket) -> Unit) {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            Socket(server.inetAddress, server.localPort).use { socket ->
                runBlocking { withTimeout(5.seconds) { test(socket) } }
                assertTrue(socket.isClosed)
            }
        }
    }

    @Test
    fun aHandshakeThatDoesNotEndIsGivenUp() = withSilentMachine { socket ->
        assertThrows(IOException::class.java) {
            runBlocking { encrypted(socket, limit = 200.milliseconds) }
        }
    }

    @Test
    fun aHandshakeCanBeCancelled() = withSilentMachine { socket ->
        runBlocking {
            val work = launch(Dispatchers.IO) { encrypted(socket) }
            delay(200.milliseconds)
            work.cancelAndJoin()
        }
    }

    /**
     * The time-out by which a dead device is noticed is set on the encrypted socket itself, not
     * only on the one under it, whose own it may not heed.
     */
    @Test
    fun aReadFromTheEncryptedConnectionTimesOut() {
        val key = TestCastCertificates.deviceKeys.private
        val keys =
            KeyStore.getInstance(KeyStore.getDefaultType()).apply {
                load(null)
                setKeyEntry("tls", key, CharArray(0), arrayOf(TestCastCertificates.connection))
            }
        val managers =
            KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
                init(keys, CharArray(0))
            }
        val tls = SSLContext.getInstance("TLS").apply { init(managers.keyManagers, null, null) }
        tls.serverSocketFactory.createServerSocket(0, 1, InetAddress.getLoopbackAddress()).use {
            server ->
            val device =
                thread(isDaemon = true) {
                    (server.accept() as SSLSocket).use {
                        it.startHandshake()
                        it.inputStream.read()
                    }
                }
            val plain = Socket(server.inetAddress, server.localPort)
            val connection = runBlocking { withTimeout(5.seconds) { encrypted(plain) } }
            assertEquals(SILENT_MS, connection.socket.soTimeout)
            connection.close()
            device.join(5_000)
        }
    }

    /** As anyone on the network may announce it. */
    @Test
    fun aDeviceAnnouncedAtThePhonesOwnAddressIsNeverConnectedTo() {
        val sockets = CastSockets(ApplicationProvider.getApplicationContext<Context>())
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            server.soTimeout = 200
            val device = CastDevice("tv", "Television", "Chromecast")
            assertThrows(AddressRefusedException::class.java) {
                runBlocking {
                    withTimeout(5.seconds) {
                        sockets.open(CastEndpoint(device, server.inetAddress, server.localPort))
                    }
                }
            }
            assertThrows(SocketTimeoutException::class.java) { server.accept() }
        }
    }

    private fun address(text: String) = InetAddress.getByName(text)

    private fun phone(network: String, address: String, prefix: Int, away: Boolean = false) =
        PhoneAddress(network, address(address), prefix, away)

    @Test
    fun onlyADeviceOnANetworkItSharesWithThePhoneIsConnectedTo() {
        val phone =
            listOf(
                phone("lo", "127.0.0.1", 8),
                phone("wlan0", "192.168.1.20", 24),
                phone("wlan0", "2001:db8:1::20", 64),
                phone("wlan0", "fe80::20", 64),
                phone("ap0", "192.168.43.1", 24),
                phone("rmnet0", "10.40.1.2", 16, away = true),
                phone("tun0", "10.8.0.2", 24, away = true),
            )
        fun near(vararg devices: String) = devices.filter { isNear(address(it), phone) }
        // Older Android may name a device by its IPv6 address only.
        val shared =
            arrayOf("192.168.1.50", "2001:db8:1::50", "fe80::50", "192.168.43.7", "192.168.7.50")
        assertEquals(shared.toList(), near(*shared))
        assertEquals("The phone itself", emptyList<String>(), near("127.0.0.2", "192.168.1.20"))
        assertEquals("A VPN, mobile data", emptyList<String>(), near("10.8.0.9", "10.40.7.7"))
        assertEquals("The internet", emptyList<String>(), near("8.8.8.8", "2606:4700::1111"))
    }

    @Test
    fun aNetworkThatRefusesTheSocketGivesWayToTheNext() {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            val to = InetSocketAddress(server.inetAddress, server.localPort)
            val refuses: () -> Socket = { throw IOException("EPERM (Operation not permitted)") }
            val works = Socket()
            connectFirst(listOf(refuses, { works }), to).use { assertSame(works, it) }
            assertThrows(IOException::class.java) { connectFirst(listOf(refuses), to) }
        }
    }

    @Test
    fun aDeviceThatDoesNotAnswerIsNotTriedOnEveryNetwork() {
        val silent =
            object : Socket() {
                override fun connect(endpoint: SocketAddress?, timeout: Int) =
                    throw SocketTimeoutException()
            }
        var next: Socket? = null
        assertThrows(SocketTimeoutException::class.java) {
            connectFirst(
                listOf({ silent }, { Socket().also { next = it } }),
                InetSocketAddress(InetAddress.getLoopbackAddress(), 9),
            )
        }
        assertNull(next)
        assertTrue(silent.isClosed)
    }
}

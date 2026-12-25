package com.celsoazevedo.radiohz.playback.cast.dlna

import com.celsoazevedo.radiohz.data.AddressRefusedException
import com.celsoazevedo.radiohz.data.validation.TooLargeException
import java.io.IOException
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.concurrent.TimeUnit
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

/** The client for devices on the local network, and what it refuses. */
class LocalClientTest {
    private val server = MockWebServer()

    @Before fun open() = server.start(LOOPBACK, 0)

    @After fun close() = server.close()

    private fun send(
        host: String = "127.0.0.1",
        network: LocalNetwork = loopbackNetwork(),
        patience: Duration = 10.seconds,
    ) = runBlocking {
        val request = Request.Builder().url("http://$host:${server.port}/").build()
        LocalClient(network).send(request, maxBytes = 100, patience)
    }

    @Test
    fun aRequestSaysNothingOfTheAppOrThePhone() {
        server.enqueue(MockResponse(body = "yes"))
        assertEquals("yes", String(send().body))
        val headers = server.takeRequest().headers
        assertEquals("UPnP/1.1", headers["User-Agent"])
        assertEquals(setOf("Host", "User-Agent", "Connection", "Accept-Encoding"), headers.names())
    }

    @Test
    fun aRedirectIsNotFollowedAndACookieNotKept() {
        val moved =
            MockResponse.Builder()
                .code(302)
                .addHeader("Location", "http://127.0.0.1:${server.port}/elsewhere")
                .addHeader("Set-Cookie", "a=b")
                .build()
        server.enqueue(moved)
        server.enqueue(MockResponse(body = "yes"))
        assertEquals(302, send().code)
        assertEquals(1, server.requestCount)
        send()
        server.takeRequest()
        assertNull(server.takeRequest().headers["Cookie"])
    }

    @Test
    fun anAddressThatIsNotADevicesIsNeverAsked() {
        val none = loopbackNetwork(reaches = { false })
        assertThrows(AddressRefusedException::class.java) { send(network = none) }
        // Names are never looked up, whatever they stand for.
        assertThrows(AddressRefusedException::class.java) { send(host = "localhost") }
        assertThrows(AddressRefusedException::class.java) { send(host = "8.8.8.8") }
        assertEquals(0, server.requestCount)
    }

    /** As when a VPN takes the connection: it leaves from another address of the phone's. */
    @Test
    fun aConnectionThatLeftAnotherWayIsSentNothing() {
        val wifi =
            LocalNetwork(
                InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 1, 20)),
                NetworkInterface.getByInetAddress(LOOPBACK),
                reaches = { true },
            )
        assertThrows(AddressRefusedException::class.java) { send(network = wifi) }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun aLongAnswerAndALateOneFail() {
        server.enqueue(MockResponse(body = "a".repeat(101)))
        assertThrows(TooLargeException::class.java) { send() }
        val late = MockResponse.Builder().headersDelay(1, TimeUnit.HOURS).build()
        server.enqueue(late)
        assertThrows(NoAnswerException::class.java) { send(patience = 100.milliseconds) }
    }

    @Test
    fun aRequestThatBreaksOffIsNotSentAgain() {
        server.enqueue(
            MockResponse.Builder()
                .onResponseStart(mockwebserver3.SocketEffect.CloseSocket())
                .build(),
        )
        server.enqueue(MockResponse(body = "yes"))
        assertThrows(IOException::class.java) { send() }
        assertEquals(1, server.requestCount)
    }
}

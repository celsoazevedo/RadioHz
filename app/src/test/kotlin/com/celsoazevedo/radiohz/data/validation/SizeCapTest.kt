package com.celsoazevedo.radiohz.data.validation

import com.celsoazevedo.radiohz.testing.testHttpClientFactory
import java.util.concurrent.TimeUnit
import mockwebserver3.MockResponse
import mockwebserver3.MockResponseBody
import mockwebserver3.MockWebServer
import okhttp3.Request
import okio.Buffer
import okio.BufferedSink
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

/** The size cap on untrusted input, enforced while reading (docs/quality.md, untrusted data). */
class SizeCapTest {
    private val server = MockWebServer()
    private val client = testHttpClientFactory().streamClient()

    @Before fun start() = server.start()

    @After fun stop() = server.close()

    @Test
    fun exactlyAtTheCapIsRead() {
        server.enqueue(MockResponse.Builder().body(Buffer().write(bytes(CAP))).build())

        assertArrayEquals(bytes(CAP), read(CAP.toLong()))
    }

    @Test
    fun oneByteOverFails() {
        server.enqueue(MockResponse.Builder().body(Buffer().write(bytes(CAP + 1))).build())

        assertThrows(TooLargeException::class.java) { read(CAP.toLong()) }
    }

    @Test
    fun withoutContentLengthTheCapStillHolds() {
        server.enqueue(
            MockResponse.Builder().chunkedBody(Buffer().write(bytes(CAP + 1)), 7).build(),
        )
        server.enqueue(MockResponse.Builder().chunkedBody(Buffer().write(bytes(CAP)), 7).build())

        assertThrows(TooLargeException::class.java) { read(CAP.toLong(), expectLength = false) }
        assertArrayEquals(bytes(CAP), read(CAP.toLong(), expectLength = false))
    }

    @Test
    fun aLyingContentLengthMakesNoDifference() {
        server.enqueue(
            MockResponse.Builder()
                .body(Buffer().write(bytes(CAP * 10)))
                .setHeader("Content-Length", CAP / 2)
                .build(),
        )

        // OkHttp stops at the stated length; the cap is what bounds what is read.
        assertEquals(CAP / 2, read(CAP.toLong()).size)
    }

    @Test
    fun aSlowDripUnderTheCapIsReadWhole() {
        server.enqueue(
            MockResponse.Builder()
                .body(Buffer().write(bytes(CAP)))
                .throttleBody(16, 5, TimeUnit.MILLISECONDS)
                .build(),
        )

        assertArrayEquals(bytes(CAP), read(CAP.toLong()))
    }

    /**
     * A drip far over the cap fails at the cap, while the server is still sending: the cap does not
     * wait for the end of the body.
     */
    @Test
    fun aSlowDripOverTheCapFailsAsSoonAsItPassesTheCap() {
        val drip = Drip(1_000_000)
        server.enqueue(MockResponse.Builder().body(drip).build())

        assertThrows(TooLargeException::class.java) { read(CAP.toLong()) }
        assertFalse("The whole body was sent first", drip.sentWhole)
    }

    @Test
    fun worksOnAnyStream() {
        val input = Buffer().write(bytes(CAP))
        assertArrayEquals(bytes(CAP), input.capped(CAP.toLong()).readByteArray())
        val over = Buffer().write(bytes(CAP + 1)).capped(CAP.toLong()).inputStream()
        assertThrows(TooLargeException::class.java) { while (over.read() != -1) continue }
        assertArrayEquals(ByteArray(0), Buffer().capped(0).readByteArray())
    }

    private fun read(maxBytes: Long, expectLength: Boolean = true): ByteArray =
        client.newCall(Request(server.url("/"))).execute().use { response ->
            if (!expectLength) assertNull(response.header("Content-Length"))
            response.body.source().capped(maxBytes).readByteArray()
        }

    private fun bytes(count: Int) = ByteArray(count) { (it % 251).toByte() }

    /**
     * A body of [size] bytes, sent 64 bytes a millisecond: the whole takes many seconds, so a
     * client that hangs up at the cap leaves it unfinished.
     */
    private class Drip(private val size: Int) : MockResponseBody {
        @Volatile var sentWhole = false

        override val contentLength = -1L

        override fun writeTo(sink: BufferedSink) {
            repeat(size / 64) {
                sink.write(ByteArray(64))
                sink.flush()
                Thread.sleep(1)
            }
            sentWhole = true
        }
    }

    private companion object {
        const val CAP = 4096
    }
}

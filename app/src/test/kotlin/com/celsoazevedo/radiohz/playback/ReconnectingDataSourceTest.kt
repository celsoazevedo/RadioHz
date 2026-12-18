package com.celsoazevedo.radiohz.playback

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.testHttpClientFactory
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import mockwebserver3.MockResponse
import mockwebserver3.SocketEffect
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, live behaviour: a live station's progressive stream outlives its connection
 * ([ReconnectingDataSource]). A connection that drops or ends is opened again underneath, at once
 * and then after waits that double, and its audio is joined after what was read; ICY metadata is
 * framed again by the first connection's interval; a new content type ends the load; a change of
 * the default network opens the connection again at once. The source's waits and the time they
 * count on are the test's ([WaitsCounted]), so no test waits in real time for them.
 */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class ReconnectingDataSourceTest {
    private val server = StreamServer()
    private val connections = WaitsCounted(testHttpClientFactory().streamClient())

    @After fun close() = server.close()

    private fun source() =
        ReconnectingDataSource(connections) { calls ->
            OkHttpDataSource.Factory(calls).createDataSource()
        }

    private fun open(path: String = PATH) =
        source().also { it.open(DataSpec(Uri.parse(server.url(path)))) }

    /**
     * A drop in the middle of a connection: the stream goes on with the next connection's audio.
     */
    @Test
    fun aConnectionThatDropsMidStreamGoesOnWithTheNextOnesAudio() {
        val first = audioBytes(4_000, seed = 1)
        val second = audioBytes(3_000, seed = 2)
        server.answer(PATH) { n ->
            when (n) {
                1 -> live(first).newBuilder().onResponseBody(SocketEffect.CloseSocket()).build()
                2 -> live(second)
                else -> NEW_FORMAT
            }
        }

        val (read, end) = open().readAll()

        assertTrue("$end", end is StreamChangedException)
        val joined = read.size - second.size
        assertTrue("Some of the first connection was read: $joined", joined in 1 until first.size)
        assertArrayEquals(first.copyOf(joined), read.copyOf(joined))
        assertArrayEquals(second, read.copyOfRange(joined, read.size))
        assertEquals(3, server.requestsTo(PATH))
        // The first drop opens again at once; the second connection, which ended soon after it
        // opened, only after the first wait.
        assertEquals(listOf(FIRST_WAIT_MS), connections.waits)
    }

    /**
     * A connection that ends soon after it opened is opened again after waits that double from 1
     * second up to 30 seconds, so that a server that answers and closes is asked at most every 30
     * seconds; a failed try waits too.
     */
    @Test
    fun connectionsThatEndSoonAreOpenedAgainAfterWaitsThatDouble() {
        val audio = audioBytes(500, seed = 3)
        server.answer(PATH) { n ->
            when (n) {
                in 1..4 -> live(audio)
                5 -> MockResponse.Builder().code(503).build()
                in 6..8 -> live(audio)
                else -> NEW_FORMAT
            }
        }

        val (read, end) = open().readAll()

        assertTrue("$end", end is StreamChangedException)
        assertEquals(7 * audio.size, read.size)
        assertEquals(
            listOf(1_000L, 2_000, 4_000, 8_000, 16_000, 30_000, 30_000),
            connections.waits,
        )
    }

    /** A connection that lasted 30 seconds is opened again at once, and the waits start again. */
    @Test
    fun aConnectionThatLastedIsOpenedAgainAtOnce() {
        val audio = audioBytes(500, seed = 4)
        server.answer(PATH) { n ->
            when (n) {
                1 -> live(audio)
                2 -> MockResponse.Builder().code(503).build()
                3 -> live(audio)
                else -> NEW_FORMAT
            }
        }
        val source = open()
        val start = ByteArray(100)
        assertEquals(100, source.read(start, 0, 100))
        connections.nowNanos += TimeUnit.MILLISECONDS.toNanos(LONGEST_WAIT_MS)

        val (rest, end) = source.readAll()

        assertTrue("$end", end is StreamChangedException)
        assertEquals(2 * audio.size, start.size + rest.size)
        // At once after the first; the failed try, then the third that ended soon, waited.
        assertEquals(listOf(FIRST_WAIT_MS, 2_000L), connections.waits)
    }

    /**
     * ICY metadata after a join: Media3 reads blocks at the first connection's interval, counted
     * from the start, while each connection sends its own at its own interval from its own start.
     * The source passes the audio of both whole, in order, with a block at each place Media3 reads
     * one, each song sent once, in order.
     */
    @Test
    fun icyMetadataIsFramedByTheFirstConnectionsInterval() {
        val first = audioBytes(6 * 7 + 3, seed = 5)
        val second = audioBytes(6 * 11 + 5, seed = 6)
        server.answer(PATH) { n ->
            when (n) {
                1 -> live(withIcyBlocks(first, titles("A1", "A2"), interval = 7), metaint = 7)
                2 -> live(withIcyBlocks(second, titles("B1", null, "B2"), interval = 11), 11)
                else -> NEW_FORMAT
            }
        }

        val (read, end) = open().readAll()

        assertTrue("$end", end is StreamChangedException)
        val (audio, songs) = unframe(read, interval = 7)
        assertArrayEquals(first + second, audio)
        assertEquals(listOf("A1", "A2", "B1", "B2"), songs.filterNotNull())
        assertEquals("A block at every place", (first.size + second.size) / 7, songs.size)
    }

    /** A new connection with another content type ends the load: the player connects again. */
    @Test
    fun aNewContentTypeEndsTheLoad() {
        server.answer(PATH) { n -> if (n == 1) live(audioBytes(300, seed = 7)) else NEW_FORMAT }

        val (read, end) = open().readAll()

        assertEquals(300, read.size)
        assertTrue("$end", end is StreamChangedException)
        assertEquals(2, server.requestsTo(PATH))
    }

    /** A stream whose length is known is not live: its end is the end, as Media3 reads it. */
    @Test
    fun aStreamOfKnownLengthEndsAtItsEnd() {
        server.answer(PATH, audio(audioBytes(300, seed = 8)))

        val (read, end) = open().readAll()

        assertEquals(300, read.size)
        assertEquals(null, end)
        assertEquals(1, server.requestsTo(PATH))
    }

    /** With opening again underneath off, as after Keep trying for, the drop reaches Media3. */
    @Test
    fun withoutOpeningAgainUnderneathADropReachesMedia3() {
        val first = audioBytes(4_000, seed = 9)
        server.answer(PATH) {
            live(first).newBuilder().onResponseBody(SocketEffect.CloseSocket()).build()
        }
        val source = open()
        connections.underneath = false

        val (_, end) = source.readAll()

        assertTrue("$end", end is IOException && end !is StreamChangedException)
        assertEquals(1, server.requestsTo(PATH))
    }

    /** An interrupt, Media3's end of the load, ends it at once: no other try. */
    @Test
    fun anInterruptEndsTheLoad() {
        server.answer(PATH) { live(audioBytes(300, seed = 10)) }
        val source = open()
        val start = ByteArray(100)
        assertEquals(100, source.read(start, 0, 100))

        Thread.currentThread().interrupt()
        val (_, end) =
            try {
                source.readAll()
            } finally {
                Thread.interrupted()
            }

        assertTrue("$end", generateSequence(end) { it.cause }.any { it is InterruptedIOException })
        assertEquals(1, server.requestsTo(PATH))
    }

    /** A change of the default network between reads: the connection is opened again at once. */
    @Test
    fun aNewNetworkOpensTheConnectionAgainAtOnce() {
        val first = audioBytes(3_000, seed = 11)
        val second = audioBytes(500, seed = 12)
        server.answer(PATH) { n ->
            when (n) {
                1 -> live(first)
                2 -> live(second)
                else -> NEW_FORMAT
            }
        }
        val source = open()
        val start = ByteArray(100)
        assertEquals(100, source.read(start, 0, 100))

        connections.openAgainNow()
        val (rest, end) = source.readAll()

        assertTrue("$end", end is StreamChangedException)
        assertArrayEquals(second, rest.copyOfRange(rest.size - second.size, rest.size))
        assertEquals(3, server.requestsTo(PATH))
        assertEquals("Only the second connection, which ended soon", 1, connections.waits.size)
    }

    /**
     * A change of the default network while a read waits for the stream, over a connection opened
     * again a moment before: the read fails as its call is ended, and the connection is opened
     * again at once, not after the wait a connection that ends soon gets.
     */
    @Test
    fun aNewNetworkDuringAReadOpensTheConnectionAgainAtOnce() {
        val waiting = live(audioBytes(500, seed = 13)).newBuilder()
        server.answer(PATH) { n ->
            when (n) {
                1 -> live(audioBytes(300, seed = 14))
                2 -> waiting.bodyDelay(1, TimeUnit.HOURS).build()
                else -> NEW_FORMAT
            }
        }
        val source = open()
        val reader = Thread.currentThread()
        val switch = thread {
            while (!readsFromTheSocket(reader)) Thread.sleep(10)
            connections.openAgainNow()
        }

        val (read, end) = source.readAll()
        switch.join()

        assertTrue("$end", end is StreamChangedException)
        assertEquals(300, read.size)
        assertEquals(3, server.requestsTo(PATH))
        assertEquals(emptyList<Long>(), connections.waits)
    }

    /**
     * A wait between tries ends when the default network changes, and an interrupt ends it with
     * [InterruptedIOException]. These are the real waits, cut short.
     */
    @Test
    fun aWaitEndsOnANewNetworkOrAnInterrupt() {
        val real = StreamConnections(OkHttpClient())
        val started = System.nanoTime()
        val waiter = thread { real.await(60_000, real.generation) }
        while (waiter.state != Thread.State.TIMED_WAITING) Thread.sleep(1)
        real.openAgainNow()
        waiter.join(10_000)
        assertTrue("Still waiting", !waiter.isAlive)

        var ended: Throwable? = null
        val interrupted = thread {
            try {
                real.await(60_000, real.generation)
            } catch (e: InterruptedIOException) {
                ended = e
            }
        }
        while (interrupted.state != Thread.State.TIMED_WAITING) Thread.sleep(1)
        interrupted.interrupt()
        interrupted.join(10_000)

        assertTrue("$ended", ended is InterruptedIOException)
        assertTrue(System.nanoTime() - started < TimeUnit.SECONDS.toNanos(30))
    }

    /** Reads the rest of the stream: what was read, and what ended it, null for its end. */
    private fun ReconnectingDataSource.readAll(): Pair<ByteArray, Throwable?> {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(1_024)
        return try {
            while (true) {
                val read = read(buffer, 0, buffer.size)
                if (read == C.RESULT_END_OF_INPUT) break
                out.write(buffer, 0, read)
            }
            out.toByteArray() to null
        } catch (e: IOException) {
            out.toByteArray() to e
        } finally {
            close()
        }
    }

    /** Whether [thread] waits for bytes from a socket, as a read of a stream that sends none. */
    private fun readsFromTheSocket(thread: Thread): Boolean =
        thread.stackTrace.any { it.className.startsWith("okhttp3.internal.http1") } &&
            thread.stackTrace.any { it.methodName == "readConnection" }

    /** [StreamConnections] whose waits pass at once, each counted, on a clock the test moves. */
    private class WaitsCounted(client: OkHttpClient) : StreamConnections(client) {
        @Volatile var nowNanos = 0L
        val waits = CopyOnWriteArrayList<Long>()

        override fun nanoTime(): Long = nowNanos

        override fun await(millis: Long, since: Long) {
            waits += millis
            nowNanos += TimeUnit.MILLISECONDS.toNanos(millis)
        }
    }

    private companion object {
        const val PATH = "/live.mp3"

        /** A new connection that brings another format. */
        val NEW_FORMAT: MockResponse = audio(ByteArray(10), "audio/ogg")

        /** A live stream: [bytes] as MP3 of no stated length, with the ICY interval [metaint]. */
        fun live(bytes: ByteArray, metaint: Int = 0): MockResponse =
            MockResponse.Builder()
                .addHeader("Content-Type", "audio/mpeg")
                .apply { if (metaint > 0) addHeader("icy-metaint", metaint.toString()) }
                .chunkedBody(Buffer().write(bytes), 256)
                .build()

        /** [size] bytes that tell their place apart, none an ICY block's length by chance. */
        fun audioBytes(size: Int, seed: Int): ByteArray =
            ByteArray(size) { ((it * 31 + seed * 7) % 251).toByte() }

        /** The blocks of song information [titles], in order; null for an empty block. */
        fun titles(vararg titles: String?): List<ByteArray?> = titles.map { title ->
            title?.let { "StreamTitle='$it';".toByteArray() }
        }

        /**
         * [bytes] read as Media3 reads ICY: [interval] bytes of audio, then a block. Returns the
         * audio, and the song of each block in order, null for an empty one.
         */
        fun unframe(bytes: ByteArray, interval: Int): Pair<ByteArray, List<String?>> {
            val audio = ByteArrayOutputStream()
            val songs = mutableListOf<String?>()
            var at = 0
            while (at < bytes.size) {
                val end = minOf(at + interval, bytes.size)
                audio.write(bytes, at, end - at)
                at = end
                if (at >= bytes.size) break
                val size = (bytes[at].toInt() and 0xff) * 16
                val block = bytes.decodeToString(at + 1, at + 1 + size)
                songs += Regex("StreamTitle='([^']*)';").find(block)?.groupValues?.get(1)
                at += 1 + size
            }
            return audio.toByteArray() to songs
        }
    }
}

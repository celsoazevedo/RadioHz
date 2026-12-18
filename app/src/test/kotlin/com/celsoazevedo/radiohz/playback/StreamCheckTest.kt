package com.celsoazevedo.radiohz.playback

import com.celsoazevedo.radiohz.data.image.TestImages
import com.celsoazevedo.radiohz.testing.testHttpClientFactory
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * docs/playback.md, trying an address: whether a stream address plays, checked before a station the
 * user adds is saved. The tests reach a local server through the test HTTP client factory, with
 * real waiting, so they block.
 */
@RunWith(RobolectricTestRunner::class)
class StreamCheckTest {
    private val server = StreamServer()
    private val check = HttpStreamCheck(testHttpClientFactory().streamClient())

    @After fun tearDown() = server.close()

    @Test
    fun streamsOfEachUsualFormatPlay() = runBlocking {
        val formats =
            mapOf(
                "mp3-44k.mp3" to "audio/mpeg",
                "lc.aac" to "audio/aac",
                "he.aac" to "audio/aacp",
                "opus.ogg" to "audio/ogg",
                "vorbis.ogg" to "audio/ogg",
                "flac.flac" to "audio/flac",
            )
        for ((name, type) in formats) {
            server.answer("/$name", audio(fixture(name), type))

            assertTrue(name, check.plays(server.url("/$name")))
        }
    }

    /** The server's type does not decide: the bytes do. */
    @Test
    fun aStreamWithAWrongTypePlays() = runBlocking {
        server.answer("/live", audio(fixture("mp3-44k.mp3"), "application/octet-stream"))

        assertTrue(check.plays(server.url("/live")))
    }

    @Test
    fun aPlaylistIsFollowedAsThePlayerFollowsIt() = runBlocking {
        server.answer("/live", audio(fixture("mp3-44k.mp3"), "audio/mpeg"))
        server.answer("/listen.php", text("[playlist]\nFile1=${server.url("/live")}\n"))

        assertTrue(check.plays(server.url("/listen.php")))
    }

    @Test
    fun anHlsPlaylistPlays() = runBlocking {
        server.answer(
            "/hls/index.m3u8",
            text("#EXTM3U\n#EXT-X-TARGETDURATION:6\nseg0.ts\n", "application/vnd.apple.mpegurl"),
        )

        assertTrue(check.plays(server.url("/hls/index.m3u8")))
    }

    @Test
    fun aWebPageDoesNotPlay() = runBlocking {
        server.answer("/", text("<!doctype html><html><body>Radio</body></html>", "text/html"))

        assertFalse(check.plays(server.url("/")))
    }

    /** Media3 has readers for pictures too, which are left out. */
    @Test
    fun anImageDoesNotPlay() = runBlocking {
        server.answer("/logo.jpg", audio(TestImages.jpeg(64, 64), "image/jpeg"))
        server.answer("/logo.png", audio(TestImages.png(64, 64), "image/png"))

        assertFalse(check.plays(server.url("/logo.jpg")))
        assertFalse(check.plays(server.url("/logo.png")))
    }

    @Test
    fun anErrorStatusDoesNotPlay() = runBlocking {
        server.answer(
            "/gone",
            MockResponse.Builder().code(503).body(Buffer().write(fixture("mp3-44k.mp3"))).build(),
        )

        assertFalse(check.plays(server.url("/gone")))
        assertFalse(check.plays(server.url("/missing")))
    }

    @Test
    fun anAddressThatIsNotOneDoesNotPlay() = runBlocking {
        assertFalse(check.plays("ftp://a.example/live"))
        assertFalse(check.plays("not an address"))
        assertFalse(check.plays(""))
    }

    /** A stream is read only as far as needed: a recognized one is not read to its end. */
    @Test
    fun aLongStreamIsReadOnlyUntilRecognized() = runBlocking {
        server.answer("/live", audio(repeated(fixture("mp3-44k.mp3"), 20), "audio/mpeg"))

        assertTrue(check.plays(server.url("/live")))
    }

    @Test
    fun bytesNoReaderKnowsDoNotPlay() = runBlocking {
        server.answer("/noise", audio(ByteArray(300 * 1024) { 0x55 }, "audio/mpeg"))

        assertFalse(check.plays(server.url("/noise")))
    }

    @Test
    fun noBytesAreNoAudio() {
        assertFalse(isAudio(ByteArray(0)))
    }

    @Test
    fun anEmptyStreamDoesNotPlay() = runBlocking {
        server.answer("/empty", audio(ByteArray(0), "audio/mpeg"))

        assertFalse(check.plays(server.url("/empty")))
    }

    /**
     * A failure other than an I/O error while the stream is read, as a reader's mistake, does not
     * play, and fails neither the caller nor OkHttp's thread, where it would end the app. The
     * stream's answer is made by the client itself, so nothing is sent.
     */
    @Test
    fun aMistakeWhileReadingTheStreamDoesNotPlay() = runBlocking {
        val failing =
            testHttpClientFactory()
                .streamClient()
                .newBuilder()
                .addInterceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(MistakenBody())
                        .build()
                }
                .build()
        val uncaught = CopyOnWriteArrayList<Throwable>()
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, failure -> uncaught += failure }
        try {
            assertFalse(HttpStreamCheck(failing).plays("http://localhost/live"))
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before)
        }

        assertEquals(emptyList<Throwable>(), uncaught.toList())
    }

    /** An audio body whose reading fails with a mistake rather than an I/O error. */
    private class MistakenBody : ResponseBody() {
        override fun contentType() = "audio/mpeg".toMediaType()

        override fun contentLength() = -1L

        override fun source(): BufferedSource =
            object : Source {
                    override fun read(sink: Buffer, byteCount: Long): Long =
                        throw IllegalStateException("A mistake while reading")

                    override fun timeout() = Timeout.NONE

                    override fun close() {}
                }
                .buffer()
    }
}

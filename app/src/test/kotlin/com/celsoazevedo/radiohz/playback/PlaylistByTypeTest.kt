package com.celsoazevedo.radiohz.playback

import com.celsoazevedo.radiohz.testing.testHttpClientFactory
import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * docs/playback.md, stream addresses: a saved station's playlist served under a name that is not a
 * playlist's is known by its content type. The tests reach a local server through the test HTTP
 * client factory, with real waiting, so they block.
 */
class PlaylistByTypeTest {
    private val server = StreamServer()
    private val resolver = StreamResolver(testHttpClientFactory().streamClient())

    @After fun tearDown() = server.close()

    @Test
    fun aPlsServedAsOneUnderAnotherNameIsFollowedForASavedStation() = runBlocking {
        server.answer("/live", audio(fixture("mp3-44k.mp3"), "audio/mpeg"))
        server.answer("/listen.php", text("[playlist]\nFile1=${server.url("/live")}\n"))

        assertEquals(
            StreamAddress(server.url("/live").toHttpUrl(), hls = false),
            resolve("/listen.php", byType = true),
        )
    }

    @Test
    fun anM3uServedAsOneUnderAnotherNameIsFollowedForASavedStation() = runBlocking {
        server.answer("/live", audio(fixture("mp3-44k.mp3"), "audio/mpeg"))
        server.answer(
            "/tune",
            text("#EXTM3U\n${server.url("/live")}\n", "audio/x-mpegurl; charset=utf-8"),
        )

        assertEquals(
            StreamAddress(server.url("/live").toHttpUrl(), hls = false),
            resolve("/tune", byType = true),
        )
    }

    @Test
    fun anHlsPlaylistKnownByItsTypeIsHls() = runBlocking {
        server.answer(
            "/hls",
            text("#EXTM3U\n#EXT-X-TARGETDURATION:6\nseg0.ts\n", "application/vnd.apple.mpegurl"),
        )

        assertEquals(
            StreamAddress(server.url("/hls").toHttpUrl(), hls = true),
            resolve("/hls", byType = true),
        )
    }

    /** A stream is played as it is: its body is not read here. */
    @Test
    fun aStreamIsPlayedAsItIs() = runBlocking {
        server.answer("/live", audio(fixture("mp3-44k.mp3"), "audio/mpeg"))

        assertEquals(
            StreamAddress(server.url("/live").toHttpUrl(), hls = false),
            resolve("/live", byType = true),
        )
        assertEquals(1, server.requestsTo("/live"))
    }

    /** radio-browser's stations are not asked for: radio-browser followed their playlists. */
    @Test
    fun withoutTheTypeAnAddressWithoutAPlaylistsNameIsNotAskedFor() = runBlocking {
        server.answer("/listen.php", text("[playlist]\nFile1=${server.url("/live")}\n"))

        assertEquals(
            StreamAddress(server.url("/listen.php").toHttpUrl(), hls = false),
            resolve("/listen.php", byType = false),
        )
        assertEquals(0, server.requestsTo("/listen.php"))
    }

    @Test
    fun aPlaylistKnownByItsTypeMayPointAtOneMoreButNotTwo() {
        server.answer("/a", text("[playlist]\nFile1=${server.url("/b")}\n"))
        server.answer("/b", text("[playlist]\nFile1=${server.url("/c")}\n"))
        server.answer("/c", text("[playlist]\nFile1=${server.url("/live")}\n"))

        // The entry of the second playlist is a stream, whatever its type.
        assertEquals(
            StreamAddress(server.url("/c").toHttpUrl(), hls = false),
            runBlocking { resolve("/a", byType = true) },
        )
        assertEquals(0, server.requestsTo("/c"))
    }

    @Test
    fun anErrorStatusFails() {
        assertThrows(IOException::class.java) {
            runBlocking { resolve("/missing", byType = true) }
        }
    }

    @Test
    fun theTypesOfPlaylistsAreToldWithoutCaseOrParameters() {
        for (type in
            listOf(
                "audio/x-scpls",
                "AUDIO/X-SCPLS",
                "application/pls+xml",
                "audio/x-mpegurl; charset=UTF-8",
                "application/vnd.apple.mpegurl",
            )) {
            assertTrue(type, isPlaylistType(type.toMediaType()))
        }
        for (type in listOf("audio/mpeg", "audio/aac", "text/html", "application/ogg")) {
            assertFalse(type, isPlaylistType(type.toMediaType()))
        }
        assertFalse(isPlaylistType(null))
    }

    private suspend fun resolve(path: String, byType: Boolean) =
        resolver.resolve(server.url(path).toHttpUrl(), hls = false, byType = byType)
}

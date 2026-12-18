package com.celsoazevedo.radiohz.playback

import com.celsoazevedo.radiohz.testing.NoEscapes
import com.celsoazevedo.radiohz.testing.testHttpClientFactory
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.SocketEffect
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * docs/playback.md, trying an address, with what a hostile or broken server sends: the check never
 * fails or hangs, and answers that the address plays only when Media3's readers recognize audio, or
 * an HLS playlist, within its caps. StreamCheckTest has the usual cases.
 */
@RunWith(RobolectricTestRunner::class)
class HostileStreamCheckTest {
    @get:Rule val escapes = NoEscapes()

    private val server = StreamServer()
    private val check = HttpStreamCheck(testHttpClientFactory().streamClient())
    private val mp3 = fixture("mp3-44k.mp3")

    @After fun tearDown() = server.close()

    @Test
    fun whatIsNotAudioDoesNotPlay() = runBlocking {
        val answers =
            mapOf(
                "noise as MP3" to audio(noise(300 * 1024), "audio/mpeg"),
                "noise without a type" to
                    MockResponse.Builder().body(Buffer().write(noise(64 * 1024))).build(),
                "a web page as MP3" to audio(webPage, "audio/mpeg"),
                "no content" to MockResponse.Builder().code(204).build(),
                "not found, with a body" to
                    MockResponse.Builder().code(404).body(Buffer().write(mp3)).build(),
                "a server error, with a body" to
                    MockResponse.Builder().code(500).body(Buffer().write(mp3)).build(),
            )
        for ((case, answer) in answers) {
            server.answer("/live", answer)

            assertFalse(case, check.plays(server.url("/live")))
        }
    }

    /** An error's body is not read: an endless one ends the check at once. */
    @Test
    fun anEndlessBodyOnAnErrorIsNotRead() = runBlocking {
        val body = EndlessBody(ByteArray(64 * 1024))
        server.answer("/live", endless(500, body))

        assertFalse(check.plays(server.url("/live")))
        assertTrue("The check hung up", body.hungUp.await(10, TimeUnit.SECONDS))
    }

    /** Noise without end: read up to its cap, 256 KB, and no further. */
    @Test
    fun endlessNoiseIsReadUpToTheCap() = runBlocking {
        val body = EndlessBody(noise(64 * 1024))
        server.answer("/live", endless(200, body))

        assertFalse(check.plays(server.url("/live")))
        assertTrue("The check hung up", body.hungUp.await(10, TimeUnit.SECONDS))
    }

    /**
     * Audio after noise: recognized only within the cap, as the player's readers would find it only
     * within their own search.
     */
    @Test
    fun audioAfterNoiseWithinTheCapPlays() = runBlocking {
        server.answer("/near", audio(noise(16 * 1024) + repeated(mp3, 4), "audio/mpeg"))
        server.answer("/far", audio(noise(300 * 1024) + repeated(mp3, 4), "audio/mpeg"))

        assertTrue(check.plays(server.url("/near")))
        assertFalse(check.plays(server.url("/far")))
    }

    @Test
    fun brokenAudioIsRecognizedByItsFirstFrames() = runBlocking {
        val answers =
            mapOf(
                "a few truncated MP3 frames" to
                    audio(truncatedMp3Frames(repeated(mp3, 2), every = 10), "audio/mpeg"),
                "damaged ADTS headers" to audio(damagedAdtsHeaders(fixture("lc.aac")), "audio/aac"),
                "Ogg with bad CRCs" to audio(badOggCrcs(fixture("opus.ogg")), "audio/ogg"),
                "chained Ogg of mixed codecs" to
                    audio(fixture("opus.ogg") + fixture("vorbis.ogg"), "audio/ogg"),
                "damaged FLAC" to audio(damagedFlac(fixture("flac.flac")), "audio/flac"),
            )
        for ((case, answer) in answers) {
            server.answer("/live", answer)

            assertTrue(case, check.plays(server.url("/live")))
        }
    }

    /** Opus without its identification header is no stream Media3 reads. */
    @Test
    fun opusWithoutItsOpusHeadDoesNotPlay() = runBlocking {
        server.answer("/live", audio(withoutFirstPage(fixture("opus.ogg")), "audio/ogg"))

        assertFalse(check.plays(server.url("/live")))
    }

    @Test
    fun brokenTransportDoesNotPlay() = runBlocking {
        val answers =
            mapOf(
                "reset before the audio" to
                    audio(mp3.copyOf(64), "audio/mpeg")
                        .newBuilder()
                        .onResponseStart(SocketEffect.CloseSocket())
                        .build(),
                "broken chunked encoding" to
                    MockResponse.Builder()
                        .addHeader("Content-Type", "audio/mpeg")
                        .body(Buffer().writeUtf8("zz\r\n").write(mp3))
                        .removeHeader("Content-Length")
                        .addHeader("Transfer-Encoding", "chunked")
                        .onResponseEnd(SocketEffect.CloseSocket())
                        .build(),
                "a Content-Length longer than the body, of noise" to
                    audio(noise(1024), "audio/mpeg")
                        .newBuilder()
                        .setHeader("Content-Length", "${1024 * 1024}")
                        .onResponseEnd(SocketEffect.CloseSocket())
                        .build(),
                "enormous headers" to
                    audio(mp3, "audio/mpeg")
                        .newBuilder()
                        .apply { repeat(300) { addHeader("X-Padding-$it", "x".repeat(1000)) } }
                        .build(),
            )
        for ((case, answer) in answers) {
            server.answer("/live", answer)

            assertFalse(case, check.plays(server.url("/live")))
        }
    }

    /** What arrives before a connection drops is judged: audio plays, the rest does not. */
    @Test
    fun aConnectionResetMidStreamIsJudgedByWhatArrived() = runBlocking {
        server.answer(
            "/audio",
            audio(repeated(mp3, 4), "audio/mpeg")
                .newBuilder()
                .onResponseBody(SocketEffect.CloseSocket())
                .build(),
        )
        server.answer(
            "/noise",
            audio(noise(64 * 1024), "audio/mpeg")
                .newBuilder()
                .onResponseBody(SocketEffect.CloseSocket())
                .build(),
        )

        assertTrue(check.plays(server.url("/audio")))
        assertFalse(check.plays(server.url("/noise")))
    }

    /**
     * A gzip bomb: OkHttp unpacks what the check reads, which it reads only to its cap, so 64 MB of
     * zeros cost 256 KB.
     */
    @Test
    fun aGzipBombIsReadOnlyToTheCap() = runBlocking {
        server.answer(
            "/live",
            audio(gzipBomb(64 * 1024 * 1024), "audio/mpeg", "Content-Encoding" to "gzip"),
        )

        assertFalse(check.plays(server.url("/live")))
    }

    /**
     * A server that never answers, or answers a byte a second, does not hold the check past its
     * time, 8 seconds, here on the test's virtual clock.
     */
    @Test
    fun aServerThatStallsIsGivenUpOnInTime() = runTest {
        server.answer("/silent", audio(mp3).newBuilder().headersDelay(1, TimeUnit.HOURS).build())
        server.answer(
            "/slow",
            audio(noise(1024), "audio/mpeg")
                .newBuilder()
                .throttleBody(1, 1, TimeUnit.SECONDS)
                .build(),
        )

        assertFalse(check.plays(server.url("/silent")))
        assertFalse(check.plays(server.url("/slow")))
    }

    // Playlists and addresses.

    /** Two playlists that point at each other: deeper than playlists may go. */
    @Test
    fun playlistsThatPointAtEachOtherDoNotPlay() = runBlocking {
        server.answer("/a.pls", text("[playlist]\nFile1=${server.url("/b.m3u")}\n"))
        server.answer("/b.m3u", text("${server.url("/a.pls")}\n", "audio/x-mpegurl"))

        assertFalse(check.plays(server.url("/a.pls")))
        assertEquals(1, server.requestsTo("/a.pls"))
        assertEquals(1, server.requestsTo("/b.m3u"))
    }

    /**
     * Thousands of entries: only the first 10 are read, so one past them is never tried, and a
     * stream among them plays.
     */
    @Test
    fun aPlaylistOfThousandsOfEntriesIsReadToTheTenth() = runBlocking {
        server.answer("/live", audio(mp3, "audio/mpeg"))
        val refused = (1..10).joinToString("\n") { "javascript:alert($it)" }
        // Relative entries, resolved against the playlist, so that 3,000 fit in its 64 KB.
        val rest = (11..3000).joinToString("\n") { "live?$it" }
        server.answer("/late.m3u", text("$refused\n$rest\n", "audio/x-mpegurl"))

        assertFalse(check.plays(server.url("/late.m3u")))
        assertEquals(0, server.requestsTo("/live"))

        server.answer("/early.m3u", text("live\n$refused\n$rest\n", "audio/x-mpegurl"))

        assertTrue(check.plays(server.url("/early.m3u")))
        assertEquals(setOf("/late.m3u", "/early.m3u", "/live"), paths())
    }

    /** Entries that are not web addresses are never followed; the first that is, plays. */
    @Test
    fun entriesOfOtherSchemesAreNotFollowed() = runBlocking {
        server.answer("/live", audio(mp3, "audio/mpeg"))
        val entries =
            listOf(
                "file:///data/data/com.celsoazevedo.radiohz/databases/radiohz.db",
                "content://com.android.externalstorage.documents/tree/primary%3AMusic",
                "javascript:alert(1)",
                "data:audio/mpeg;base64,AAAA",
                "intent://live#Intent;scheme=http;end",
                "ftp://127.0.0.1/live",
                server.url("/live"),
            )
        server.answer(
            "/listen.pls",
            text(
                "[playlist]\n" +
                    entries.mapIndexed { i, entry -> "File${i + 1}=$entry" }.joinToString("\n"),
            ),
        )

        assertTrue(check.plays(server.url("/listen.pls")))
        assertEquals(setOf("/listen.pls", "/live"), paths())
    }

    /** A gzip bomb as a playlist fails at its cap, 64 KB unpacked. */
    @Test
    fun aGzippedPlaylistIsCappedUnpacked() = runBlocking {
        server.answer(
            "/listen.pls",
            audio(gzipBomb(64 * 1024 * 1024), "audio/x-scpls", "Content-Encoding" to "gzip"),
        )

        assertFalse(check.plays(server.url("/listen.pls")))
    }

    /**
     * Redirects to another scheme are not followed, and a loop of them ends: neither plays, and
     * nothing outside the web is opened.
     */
    @Test
    fun redirectsElsewhereDoNotPlay() = runBlocking {
        for (target in listOf("file:///etc/hosts", "javascript:alert(1)", "ftp://127.0.0.1/a")) {
            server.answer("/moved", redirect(target))

            assertFalse(target, check.plays(server.url("/moved")))
        }
        server.answer("/a", redirect("/b"))
        server.answer("/b", redirect("/a"))

        assertFalse(check.plays(server.url("/a")))
    }

    /**
     * An HLS playlist plays by its first line alone, however broken what follows: the player finds
     * the rest (`HostilePlaylistsTest`).
     */
    @Test
    fun anHlsPlaylistOfGarbagePlaysByItsHeader() = runBlocking {
        server.answer(
            "/hls/index.m3u8",
            text("#EXTM3U\n" + String(noise(4096), Charsets.ISO_8859_1), "application/x-mpegurl"),
        )

        assertTrue(check.plays(server.url("/hls/index.m3u8")))
    }

    private fun endless(code: Int, body: EndlessBody): MockResponse =
        MockResponse.Builder()
            .code(code)
            .addHeader("Content-Type", "audio/mpeg")
            .body(body)
            .removeHeader("Content-Length")
            .onResponseEnd(SocketEffect.CloseSocket())
            .build()

    /** The paths the server was asked for. */
    private fun paths(): Set<String> = server.requests.map { it.url.encodedPath }.toSet()

    private fun redirect(location: String): MockResponse =
        MockResponse.Builder().code(302).addHeader("Location", location).build()
}

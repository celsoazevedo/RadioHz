package com.celsoazevedo.radiohz.playback

import com.celsoazevedo.radiohz.data.AddressRefusedException
import com.celsoazevedo.radiohz.data.validation.TooLargeException
import com.celsoazevedo.radiohz.playback.cast.HlsSegments
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.testHttpClientFactory
import java.io.IOException
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * docs/playback.md, stream addresses, and docs/data.md, caps and time-outs: which addresses a
 * station is tried at, and how playlists are resolved, against hostile playlists. The tests reach a
 * local server through the test HTTP client factory, with real waiting, so they block.
 */
class StreamAddressesTest {
    private val server = StreamServer()
    private val resolver = StreamResolver(testHttpClientFactory().streamClient())
    private val base = "https://playlists.example/radio/listen.pls".toHttpUrl()

    @After fun tearDown() = server.close()

    @Test
    fun theResolvedAddressComesBeforeThePlainOne() {
        val station =
            station(resolved = "http://a.example/live", plain = "http://b.example/listen.pls")

        assertEquals(
            urls("http://a.example/live", "http://b.example/listen.pls"),
            streamCandidates(station),
        )
    }

    /** docs/data.md, untidy data: an empty resolved URL means the plain one is used. */
    @Test
    fun anEmptyResolvedAddressLeavesThePlainOne() {
        assertEquals(
            urls("http://b.example/live"),
            streamCandidates(station("", "http://b.example/live")),
        )
    }

    @Test
    fun theSameAddressIsTriedOnce() {
        assertEquals(
            urls("http://a.example/live"),
            streamCandidates(station("http://a.example/live", "http://a.example/live")),
        )
    }

    /** Stream addresses: never from an https address to an http one automatically. */
    @Test
    fun anHttpAddressIsNeverTriedAfterAnHttpsOne() {
        val station = station(resolved = "https://a.example/live", plain = "http://a.example/live")

        assertEquals(urls("https://a.example/live"), streamCandidates(station))
    }

    @Test
    fun anHttpsAddressMayBeTriedAfterAnHttpOne() {
        val station = station(resolved = "http://a.example/live", plain = "https://a.example/live")

        assertEquals(
            urls("http://a.example/live", "https://a.example/live"),
            streamCandidates(station),
        )
    }

    /** docs/quality.md, network: addresses are http or https only, and capped. */
    @Test
    fun addressesThatFailTheChecksAreNotTried() {
        val tooLong = "http://a.example/" + "a".repeat(2_000)

        assertEquals(
            emptyList<HttpUrl>(),
            streamCandidates(station("file:///sdcard/a.mp3", "rtsp://a.example/live")),
        )
        assertEquals(emptyList<HttpUrl>(), streamCandidates(station(tooLong, "content://media/1")))
        assertEquals(emptyList<HttpUrl>(), streamCandidates(station("", "")))
    }

    @Test
    fun plsEntriesAreTheFileLinesInOrder() {
        val pls =
            "[playlist]\nNumberOfEntries=2\nFile2=http://b.example/2\nTitle1=One\nFile1=http://a.example/1\nVersion=2\n"

        assertEquals(urls("http://b.example/2", "http://a.example/1"), playlistEntries(pls, base))
    }

    @Test
    fun m3uEntriesAreTheLinesThatAreNotComments() {
        val m3u =
            "#EXTM3U\n#EXTINF:-1,Station\nhttp://a.example/1\n\n# comment\nhttp://b.example/2\n"

        assertEquals(urls("http://a.example/1", "http://b.example/2"), playlistEntries(m3u, base))
    }

    @Test
    fun relativeEntriesAreResolvedAgainstThePlaylist() {
        assertEquals(
            urls("https://playlists.example/radio/live.mp3"),
            playlistEntries("live.mp3\r\n", base),
        )
        assertEquals(urls("https://playlists.example/live.mp3"), playlistEntries("/live.mp3", base))
    }

    @Test
    fun aByteOrderMarkIsIgnored() {
        assertEquals(
            urls("http://a.example/1"),
            playlistEntries("\uFEFF[playlist]\nFile1=http://a.example/1", base),
        )
    }

    /** Every playlist entry is checked: other schemes are refused. */
    @Test
    fun entriesWithOtherSchemesAreRefused() {
        val m3u =
            "file:///etc/hosts\ncontent://media/external/audio/1\nrtsp://a.example/live\njavascript:alert(1)\nhttp://a.example/ok\n"

        assertEquals(urls("http://a.example/ok"), playlistEntries(m3u, base))
    }

    /** Caps: at most 10 entries are read, usable or not. */
    @Test
    fun onlyTheFirstTenEntriesAreRead() {
        val m3u = (1..10).joinToString("\n") { "ftp://a.example/$it" } + "\nhttp://a.example/11\n"

        assertEquals(emptyList<HttpUrl>(), playlistEntries(m3u, base))
        assertEquals(
            10,
            playlistEntries((1..20).joinToString("\n") { "http://a.example/$it" }, base).size,
        )
    }

    @Test
    fun anAddressThatIsNotAPlaylistIsPlayedAsItIs() = runBlocking {
        val url = "http://a.example/live.mp3?listener=1".toHttpUrl()

        assertEquals(StreamAddress(url, hls = false), resolver.resolve(url, hls = false))
        assertTrue(server.requests.isEmpty())
    }

    /** Stream addresses: a station marked HLS, or an .m3u8 address, plays as HLS, unfetched. */
    @Test
    fun hlsIsGivenToMedia3() = runBlocking {
        val marked = "http://a.example/live".toHttpUrl()
        val named = "http://a.example/live/index.M3U8".toHttpUrl()
        val markedPlaylist = "http://a.example/live.pls".toHttpUrl()

        assertEquals(StreamAddress(marked, hls = true), resolver.resolve(marked, hls = true))
        assertEquals(StreamAddress(named, hls = true), resolver.resolve(named, hls = false))
        assertEquals(
            StreamAddress(markedPlaylist, hls = true),
            resolver.resolve(markedPlaylist, hls = true),
        )
    }

    @Test
    fun aPlsPlaylistGivesItsFirstUsableEntry() = runBlocking {
        server.answer(
            "/listen.pls",
            text("[playlist]\nFile1=ftp://a.example/1\nFile2=${server.url("/live")}\n"),
        )

        assertEquals(StreamAddress(server.url("/live").toHttpUrl(), false), resolve("/listen.pls"))
    }

    @Test
    fun anM3uPlaylistGivesItsFirstUsableEntry() = runBlocking {
        server.answer("/listen.m3u", text("#EXTM3U\n${server.url("/live")}\n", "audio/x-mpegurl"))

        assertEquals(StreamAddress(server.url("/live").toHttpUrl(), false), resolve("/listen.m3u"))
    }

    /** An HLS playlist named .m3u is HLS, whatever its name says. */
    @Test
    fun anHlsPlaylistNamedM3uIsHls() = runBlocking {
        server.answer(
            "/listen.m3u",
            text("#EXTM3U\n#EXT-X-TARGETDURATION:6\nseg0.ts\n", "audio/x-mpegurl"),
        )

        assertEquals(
            StreamAddress(server.url("/listen.m3u").toHttpUrl(), true),
            resolve("/listen.m3u"),
        )
    }

    /** A Cast device assumes MPEG-TS unless it is told what the segments are. */
    @Test
    fun theSegmentsOfAnHlsStreamAreToldByTheirNames() {
        fun segments(playlist: String) =
            hlsSegmentsOf("#EXTM3U\n#EXT-X-TARGETDURATION:6\n$playlist")
        assertEquals(HlsSegments.Aac, segments("#EXTINF:6,\nseg0.AAC?token=a.ts\n"))
        assertEquals(HlsSegments.MpegTs, segments("#EXTINF:6,\r\nhttps://a.example/seg0.ts\r\n"))
        assertEquals(HlsSegments.Mp3, segments("#EXTINF:6,\nseg0.mp3\n"))
        assertEquals(HlsSegments.Fmp4, segments("#EXTINF:6,\nseg0.m4s\n"))
        assertEquals(
            HlsSegments.Fmp4,
            segments("#EXT-X-MAP:URI=\"init.bin\"\n#EXTINF:6,\nseg0.bin\n"),
        )
        assertEquals(null, segments("#EXTINF:6,\nsegment/0\n"))
        assertEquals(null, segments(""))
    }

    @Test
    fun theSegmentsAreReadThroughAMasterPlaylist() = runBlocking {
        server.answer(
            "/hls/master.m3u8",
            text("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=64000\nlow/live.m3u8\n"),
        )
        server.answer("/hls/low/live.m3u8", text("#EXTM3U\n#EXTINF:6,\nseg0.aac\n"))
        val address = server.url("/hls/master.m3u8").toHttpUrl()

        assertEquals(HlsSegments.Aac, resolver.hlsSegments(address))
    }

    @Test
    fun aPlaylistThatCannotBeReadSaysNothingOfItsSegments() = runBlocking {
        server.answer("/live.m3u8", MockResponse.Builder().code(404).build())

        assertEquals(null, resolver.hlsSegments(server.url("/live.m3u8").toHttpUrl()))
    }

    /** An entry ending in .m3u8 is played as HLS. */
    @Test
    fun aPlaylistPointingAtHlsGivesHls() = runBlocking {
        server.answer("/listen.pls", text("[playlist]\nFile1=${server.url("/hls/index.m3u8")}\n"))

        assertEquals(
            StreamAddress(server.url("/hls/index.m3u8").toHttpUrl(), true),
            resolve("/listen.pls"),
        )
    }

    /** Caps: a playlist may point at one more playlist, which must point at a stream. */
    @Test
    fun aPlaylistMayPointAtOneMorePlaylist() = runBlocking {
        server.answer("/a.pls", text("[playlist]\nFile1=${server.url("/b.m3u")}\n"))
        server.answer("/b.m3u", text("${server.url("/live")}\n"))

        assertEquals(StreamAddress(server.url("/live").toHttpUrl(), false), resolve("/a.pls"))
    }

    @Test
    fun playlistsNestedDeeperFail() {
        server.answer("/a.pls", text("[playlist]\nFile1=${server.url("/b.pls")}\n"))
        server.answer("/b.pls", text("[playlist]\nFile1=${server.url("/c.pls")}\n"))
        server.answer("/c.pls", text("[playlist]\nFile1=${server.url("/live")}\n"))

        assertThrows(IOException::class.java) { runBlocking { resolve("/a.pls") } }
        assertEquals(0, server.requestsTo("/c.pls"))
    }

    @Test
    fun aPlaylistThatPointsAtItselfFails() {
        server.answer("/a.pls", text("[playlist]\nFile1=${server.url("/a.pls")}\n"))

        assertThrows(IOException::class.java) { runBlocking { resolve("/a.pls") } }
        assertEquals(2, server.requestsTo("/a.pls"))
    }

    /** Caps: a playlist larger than 64 KB fails while it is read. */
    @Test
    fun aHugePlaylistFails() {
        val huge =
            "[playlist]\nFile1=${server.url("/live")}\n" + "#".repeat(MAX_PLAYLIST_BYTES.toInt())
        server.answer("/huge.pls", text(huge))

        assertThrows(TooLargeException::class.java) { runBlocking { resolve("/huge.pls") } }
    }

    @Test
    fun aPlaylistOfExactly64KbIsRead() = runBlocking {
        val entry = "[playlist]\nFile1=${server.url("/live")}\n"
        server.answer(
            "/full.pls",
            text(entry + "#".repeat(MAX_PLAYLIST_BYTES.toInt() - entry.length)),
        )

        assertEquals(StreamAddress(server.url("/live").toHttpUrl(), false), resolve("/full.pls"))
    }

    @Test
    fun aPlaylistWithNoUsableEntryFails() {
        server.answer("/empty.pls", text("[playlist]\nNumberOfEntries=0\n"))

        assertThrows(IOException::class.java) { runBlocking { resolve("/empty.pls") } }
    }

    @Test
    fun aPlaylistThatCannotBeFetchedFails() {
        server.answer("/gone.pls", MockResponse.Builder().code(404).build())

        assertThrows(IOException::class.java) { runBlocking { resolve("/gone.pls") } }
    }

    /** docs/quality.md, addresses: a playlist at an address the app may not contact is refused. */
    @Test
    fun aPlaylistAtARefusedAddressIsNotFetched() {
        val refused = "http://192.168.1.1/listen.pls".toHttpUrl()

        assertThrows(AddressRefusedException::class.java) {
            runBlocking { resolver.resolve(refused, false) }
        }
    }

    /**
     * A nested playlist at a refused address is refused too; a stream entry at one is handed on,
     * and refused when Media3 connects through the same client.
     */
    @Test
    fun aNestedPlaylistAtARefusedAddressIsNotFetched() {
        server.answer("/a.pls", text("[playlist]\nFile1=http://10.0.0.1/b.pls\n"))

        assertThrows(AddressRefusedException::class.java) { runBlocking { resolve("/a.pls") } }
    }

    private suspend fun resolve(path: String) =
        resolver.resolve(server.url(path).toHttpUrl(), false)

    private fun station(resolved: String, plain: String) =
        SampleData.harbourJazz.copy(urlResolved = resolved, url = plain)

    private fun urls(vararg urls: String) = urls.map { it.toHttpUrl() }
}

package com.celsoazevedo.radiohz.playback

import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.testing.NoEscapes
import mockwebserver3.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, stream addresses, and docs/quality.md, network: playlists and HLS as a hostile
 * server writes them, through the real player. A playlist that leads nowhere, or HLS that holds no
 * audio, is a failed connection, tried again until Keep trying for gives the error; nothing outside
 * the web is opened, and nothing loops for ever. StreamAddressesTest and StreamCheckTest have the
 * playlists' own rules; HostileStreamCheckTest has these cases for the check.
 */
@RunWith(AndroidJUnit4::class)
class HostilePlaylistsTest {
    @get:Rule(order = 0) val escapes = NoEscapes()

    @get:Rule(order = 1)
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val rig = PlayerRig()
    private val player = rig.player
    private val mp3 = fixture("mp3-44k.mp3")

    @After fun tearDown() = rig.close()

    /** Two playlists that point at each other: deeper than playlists may go. */
    @Test
    fun playlistsThatPointAtEachOther() {
        rig.server.answer("/a.pls", text("[playlist]\nFile1=${rig.server.url("/b.m3u")}\n"))
        rig.server.answer("/b.m3u", text("${rig.server.url("/a.pls")}\n", "audio/x-mpegurl"))

        assertNeverPlays(rig.station("/a.pls"))
    }

    /** A playlist of thousands of entries whose first ten lead nowhere: none is tried. */
    @Test
    fun aPlaylistOfThousandsOfEntries() {
        rig.server.answer("/live", audio(mp3, "audio/mpeg"))
        val refused = (1..10).joinToString("\n") { "file:///proc/$it/environ" }
        val rest = (11..3000).joinToString("\n") { "live?$it" }
        rig.server.answer("/listen.m3u", text("$refused\n$rest\n", "audio/x-mpegurl"))

        assertNeverPlays(rig.station("/listen.m3u"))
        assertEquals(0, rig.server.requestsTo("/live"))
    }

    /** A gzip bomb as a playlist: its cap counts what it unpacks to. */
    @Test
    fun aGzippedPlaylist() {
        rig.server.answer(
            "/listen.pls",
            audio(gzipBomb(64 * 1024 * 1024), "audio/x-scpls", "Content-Encoding" to "gzip"),
        )

        assertNeverPlays(rig.station("/listen.pls"))
    }

    /** Redirects to another scheme are not followed. */
    @Test
    fun aRedirectToAnotherScheme() {
        rig.server.answer(
            "/live",
            MockResponse.Builder().code(302).addHeader("Location", "file:///etc/hosts").build(),
        )

        assertNeverPlays(rig.station("/live"))
    }

    /** A multivariant playlist whose one variant is itself. */
    @Test
    fun anHlsPlaylistThatIsItsOwnVariant() {
        serveHls("index.m3u8", "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=96000\nindex.m3u8\n")

        assertNeverPlays(hlsStation())
    }

    /** Two multivariant playlists, each the other's variant. */
    @Test
    fun hlsPlaylistsThatAreEachOthersVariant() {
        serveHls("index.m3u8", "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=96000\nother.m3u8\n")
        serveHls("other.m3u8", "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=96000\nindex.m3u8\n")

        assertNeverPlays(hlsStation())
    }

    @Test
    fun anHlsPlaylistOfGarbage() {
        serveHls("index.m3u8", "#EXTM3U\n" + String(noise(8 * 1024), Charsets.ISO_8859_1))

        assertNeverPlays(hlsStation())
    }

    /** A number past what Media3 reads: the playlist fails as one that does not parse. */
    @Test
    fun anHlsBandwidthPastAnyNumber() {
        serveHls("index.m3u8", "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=99999999999\nmedia.m3u8\n")
        serveHls("media.m3u8", fixtureText("hls-ts/index.m3u8"))
        serveSegments()

        assertNeverPlays(hlsStation())
    }

    /** Codecs no one has heard of: the segments say what they are, and play. */
    @Test
    fun hlsWithUnknownCodecs() {
        serveHls(
            "index.m3u8",
            "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=96000,CODECS=\"mp4a.40.999,zz.1\"\nmedia.m3u8\n",
        )
        serveHls("media.m3u8", fixtureText("hls-ts/index.m3u8"))
        serveSegments()

        player.playStation(hlsStation().id)

        rig.runUntilStatus(PlayerStatus.Playing)
    }

    /** Segments of noise: no audio, so the error after Keep trying for. */
    @Test
    fun hlsWithGarbageSegments() {
        serveHls("index.m3u8", fixtureText("hls-ts/index.m3u8"))
        for (n in 0..3) {
            rig.server.answer("/hls/seg$n.ts", audio(noise(16 * 1024, seed = n), "video/mp2t"))
        }

        assertNeverPlays(hlsStation())
    }

    /** Segments at addresses outside the web are never opened. */
    @Test
    fun hlsSegmentsOfOtherSchemes() {
        serveHls(
            "index.m3u8",
            "#EXTM3U\n#EXT-X-TARGETDURATION:1\n#EXTINF:1,\nfile:///etc/hosts\n" +
                "#EXTINF:1,\ncontent://media/external/audio/media/1\n#EXT-X-ENDLIST\n",
        )

        assertNeverPlays(hlsStation())
        assertEquals(
            listOf("/hls/index.m3u8"),
            rig.server.requests.map { it.url.encodedPath }.distinct(),
        )
    }

    /**
     * A live playlist of thousands of segments, within its cap: Media3 starts near its live edge
     * and loads from there, without an error.
     */
    @Test
    fun hlsWithThousandsOfSegments() {
        val segments = (0 until 5000).joinToString("") { "#EXTINF:1,\nseg${it % 4}.ts\n" }
        serveHls("index.m3u8", "#EXTM3U\n#EXT-X-TARGETDURATION:1\n$segments")
        serveSegments()

        player.playStation(hlsStation().id)

        rig.runUntil { (0..3).sumOf { rig.server.requestsTo("/hls/seg$it.ts") } >= 3 }
        assertEquals(null, rig.exo.playerError)
        assertEquals(PlayerStatus.Connecting, player.state.value.status)
    }

    private fun assertNeverPlays(station: Station) {
        player.playStation(station.id)
        rig.runUntilStopped(1)
        assertEquals(PlayerStatus.Connecting, player.state.value.status)

        rig.passTime(GIVE_UP_AFTER_MS)

        assertEquals(PlayerStatus.Error, player.state.value.status)
    }

    private fun hlsStation() = rig.station("/hls/index.m3u8", hls = true)

    private fun serveHls(name: String, playlist: String) =
        rig.server.answer("/hls/$name", text(playlist, "application/vnd.apple.mpegurl"))

    private fun serveSegments() {
        for (n in 0..3) {
            rig.server.answer("/hls/seg$n.ts", audio(fixture("hls-ts/seg$n.ts"), "video/mp2t"))
        }
    }

    private fun fixtureText(name: String) = fixture(name).decodeToString()
}

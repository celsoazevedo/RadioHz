package com.celsoazevedo.radiohz.playback

import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.SampleData
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.launch
import mockwebserver3.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, the player interface: the stream's format, as the player reads it from what
 * Media3 reports for each kind of stream, with the real player and Media3's own extractors. The
 * label and bitrate the screens make of it are in `StreamDetailsTest`.
 */
@RunWith(AndroidJUnit4::class)
class StreamFormatTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val rig = PlayerRig()
    private val player = rig.player

    @After fun tearDown() = rig.close()

    /** Plays [path], answered with [answer], and returns the stream's format once it is known. */
    private fun formatOf(path: String, answer: MockResponse): StreamFormat {
        rig.server.answer(path, answer)
        return formatOf(path)
    }

    /** Plays [path] as served, and returns the stream's format once it is known. */
    private fun formatOf(path: String, hls: Boolean = false): StreamFormat {
        player.playStation(rig.station(path, hls = hls).id)
        rig.runUntil { player.state.value.streamFormat != null }
        return checkNotNull(player.state.value.streamFormat)
    }

    /** An ICY stream's `icy-br` is its bitrate: Media3 gives it to the track (`IcyHeaders`). */
    @Test
    fun anMp3StreamsIcyBitrate() {
        val stream = repeated(fixture("mp3-44k.mp3"), 4)
        assertEquals(
            StreamFormat(StreamCodec.Mp3, 192_000),
            formatOf("/live.mp3", audio(stream, "audio/mpeg", "icy-br" to "192")),
        )
    }

    /**
     * An ICY stream without `icy-br` declares no bitrate: with ICY headers Media3 reads MP3 frames
     * without a seeker, which would carry the frames' own bitrate (`Mp3Extractor`).
     */
    @Test
    fun anIcyMp3StreamWithoutABitrateDeclaresNone() {
        val stream = withIcy(repeated(fixture("mp3-44k.mp3"), 4), emptyList())
        assertEquals(
            StreamFormat(StreamCodec.Mp3, 0),
            formatOf("/live.mp3", audio(stream, "audio/mpeg", "icy-metaint" to "$ICY_INTERVAL")),
        )
    }

    /** An MP3 stream without ICY headers: the bitrate of its frames, 128 kbit/s in the fixture. */
    @Test
    fun anMp3StreamWithoutIcyHeadersDeclaresItsFramesBitrate() {
        assertEquals(
            StreamFormat(StreamCodec.Mp3, 128_000),
            formatOf("/live.mp3", audio(repeated(fixture("mp3-44k.mp3"), 4), "audio/mpeg")),
        )
    }

    @Test
    fun anAacLcStream() {
        assertEquals(
            StreamFormat(StreamCodec.Aac, 0),
            formatOf("/live.aac", audio(repeated(fixture("lc.aac"), 4))),
        )
    }

    /**
     * HE-AAC in ADTS, which can signal only its AAC-LC core, at half the rate (22,050 Hz): Media3
     * reports AAC-LC (`AdtsReader`), so the stream does not say it is AAC+.
     */
    @Test
    fun anHeAacStreamSignalledImplicitlyIsReportedAsAac() {
        assertEquals(
            StreamFormat(StreamCodec.Aac, 0),
            formatOf("/live.aac", audio(repeated(fixture("he.aac"), 4))),
        )
    }

    /** HLS: the bandwidth the master playlist declares for the variant played, the highest. */
    @Test
    fun anHlsStreamsDeclaredBandwidth() {
        serve("/hls-variants/master.m3u8", PLAYLIST)
        listOf("/hls-variants/lc64", "/hls-ts").forEach { variant ->
            serve("$variant/index.m3u8", PLAYLIST)
            (0..3).forEach { serve("$variant/seg$it.ts", "video/mp2t") }
        }

        assertEquals(
            StreamFormat(StreamCodec.Aac, 140_000),
            formatOf("/hls-variants/master.m3u8", hls = true),
        )
    }

    @Test
    fun anOpusStream() {
        assertEquals(
            StreamFormat(StreamCodec.Opus, 0),
            formatOf("/live.ogg", audio(fixture("opus.ogg"), "audio/ogg")),
        )
    }

    /** A format the app has no label for, MPEG Layer II: known, without a codec. */
    @Test
    fun aStreamInAFormatWithoutALabel() {
        val stream = withIcy(repeated(fixture("mp2-44k.mp2"), 4), emptyList())
        assertNull(
            formatOf("/live.mp2", audio(stream, "audio/mpeg", "icy-metaint" to "$ICY_INTERVAL"))
                .codec,
        )
    }

    /**
     * The format is not known until Media3 reports it, then changes once; it is kept through a
     * reconnect, when Media3's tracks are emptied, and goes when another station is loaded, which
     * never shows with the format of the station before it.
     */
    @Test
    fun theFormatChangesOnceAndGoesWithAnotherStation() {
        val states = CopyOnWriteArrayList<PlayerState>()
        rig.scope.launch { player.state.collect { states += it } }
        val first = rig.station("/live.aac")
        rig.server.answer("/live.aac") { n ->
            if (n == 1) audio(repeated(fixture("lc.aac"), 2))
            else MockResponse.Builder().code(503).build()
        }
        val aac = StreamFormat(StreamCodec.Aac, 0)

        player.playStation(first.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.runUntilStatus(PlayerStatus.Reconnecting)
        assertEquals("Kept while reconnecting", aac, player.state.value.streamFormat)

        val second =
            rig.station(
                "/other.mp3",
                id = SampleData.meadowTalk.id,
                name = SampleData.meadowTalk.name,
            )
        rig.server.answer("/other.mp3", audio(repeated(fixture("mp3-44k.mp3"), 4), "audio/mpeg"))
        player.playStation(second.id)
        rig.runUntil { player.state.value.streamFormat?.codec == StreamCodec.Mp3 }

        val firstFormats =
            states.filter { it.item?.station?.id == first.id }.map { it.streamFormat }.distinct()
        assertEquals("Not one change for the first station", listOf(null, aac), firstFormats)
        val secondFormats =
            states.filter { it.item?.station?.id == second.id }.map { it.streamFormat }.distinct()
        assertEquals(
            "Not one change for the second station",
            listOf(null, StreamFormat(StreamCodec.Mp3, 128_000)),
            secondFormats,
        )
    }

    /** Serves the fixture at [path] as [type]. */
    private fun serve(path: String, type: String) =
        rig.server.answer(path, audio(fixture(path.removePrefix("/")), type))

    private companion object {
        const val PLAYLIST = "application/vnd.apple.mpegurl"
    }
}

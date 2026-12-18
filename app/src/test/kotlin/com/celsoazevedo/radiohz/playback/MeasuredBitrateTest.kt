package com.celsoazevedo.radiohz.playback

import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.playback.recording.RealRecorder
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.ui.format.stationDetails
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.launch
import mockwebserver3.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, the player interface, and docs/features/player.md, item 3: where neither the
 * stream nor radio-browser gives a bitrate, the player shows the one the recorder measures from the
 * stream's frames, with the real player, Media3's own extractors and the real recorder. How it is
 * measured and rounded is in `BitrateMeterTest`.
 */
@RunWith(AndroidJUnit4::class)
class MeasuredBitrateTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val real = RealRecorder()
    private val rig = PlayerRig(real::make)
    private val player = rig.player

    @After
    fun tearDown() {
        rig.close()
        real.close()
    }

    /** A station at [path] whose listing gives the bitrate [listed], 0 for none. */
    private fun station(path: String, listed: Int = 0, hls: Boolean = false): Station =
        rig.station(path, hls = hls).copy(bitrate = listed).also { rig.stations.put(it) }

    /**
     * [seconds] of MP3 at 128 kbit/s, an even number, with ICY headers, as SHOUTcast and Icecast
     * send it.
     */
    private fun icyMp3(vararg headers: Pair<String, String>, seconds: Int = 12): MockResponse =
        audio(
            withIcy(repeated(fixture("mp3-44k.mp3"), seconds / 2), emptyList()),
            "audio/mpeg",
            "icy-metaint" to "$ICY_INTERVAL",
            *headers,
        )

    /** Plays [station] until its whole answer has been read, then until [condition] holds. */
    private fun play(station: Station, condition: () -> Boolean = { true }): Boolean {
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        return rig.holdsSoon(condition)
    }

    private val bitrate
        get() = player.state.value.streamFormat?.bitrate

    /**
     * An ICY MP3 stream without `icy-br`, listed without a bitrate, as many are: Media3 reads no
     * bitrate from it, and after 10 seconds the line shows the bitrate measured, not the format
     * alone.
     */
    @Test
    fun anIcyMp3StreamWithoutABitrateShowsTheMeasuredOne() {
        val station = station("/live.mp3")
        rig.server.answer("/live.mp3", icyMp3())

        play(station) { bitrate != 0 }

        assertEquals(
            "Bristol · MP3 128 kbps",
            stationDetails(rig.context.resources, station, player.state.value.streamFormat),
        )
    }

    /**
     * An HLS media playlist without `BANDWIDTH`, of ADTS AAC in MPEG-TS, which declares no bitrate,
     * as some broadcasters send it: the AAC of lc.aac, set to 96 kbit/s, played four times over.
     */
    @Test
    fun anHlsMediaPlaylistWithoutBandwidth() {
        val playlist = StringBuilder("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:1\n")
        repeat(4) { round ->
            if (round > 0) playlist.append("#EXT-X-DISCONTINUITY\n")
            SEGMENT_SECONDS.forEachIndexed { segment, seconds ->
                playlist.append("#EXTINF:$seconds,\nr${round}s$segment.ts\n")
                rig.server.answer(
                    "/hls/r${round}s$segment.ts",
                    audio(fixture("hls-ts/seg$segment.ts"), "video/mp2t"),
                )
            }
        }
        playlist.append("#EXT-X-ENDLIST\n")
        rig.server.answer("/hls/index.m3u8", text(playlist.toString(), HLS_TYPE))

        play(station("/hls/index.m3u8", hls = true)) { bitrate != 0 }

        assertEquals(StreamFormat(StreamCodec.Aac, 96_000), player.state.value.streamFormat)
    }

    /** A bitrate the stream declares wins over the one measured. */
    @Test
    fun theStreamsDeclaredBitrateWins() {
        rig.server.answer("/live.mp3", icyMp3("icy-br" to "192"))

        play(station("/live.mp3")) { rig.recorder.measuredBitrate.value != 0 }

        assertEquals("Measured", 128_000, rig.recorder.measuredBitrate.value)
        assertEquals(192_000, bitrate)
    }

    /** radio-browser's bitrate wins over the one measured: the line shows the listed one. */
    @Test
    fun theListedBitrateWins() {
        val station = station("/live.mp3", listed = 64)
        rig.server.answer("/live.mp3", icyMp3())

        play(station) { rig.recorder.measuredBitrate.value != 0 }

        assertEquals("Measured", 128_000, rig.recorder.measuredBitrate.value)
        assertEquals(0, bitrate)
        assertEquals(
            "Bristol · MP3 64 kbps",
            stationDetails(rig.context.resources, station, player.state.value.streamFormat),
        )
    }

    /** 8 seconds of frames, all read, then a reconnect: nothing is measured. */
    @Test
    fun nothingIsMeasuredBeforeTenSeconds() {
        rig.server.answer("/live.mp3") { n ->
            if (n == 1) icyMp3(seconds = 8) else MockResponse.Builder().code(503).build()
        }

        play(station("/live.mp3"))
        rig.runUntilStatus(PlayerStatus.Reconnecting)

        assertEquals(StreamFormat(StreamCodec.Mp3, 0), player.state.value.streamFormat)
        assertEquals(0, rig.recorder.measuredBitrate.value)
    }

    /**
     * The bitrate measured is kept through a reconnect and a pause, as the rest of the format, and
     * goes with another station, which never shows it.
     */
    @Test
    fun keptThroughAReconnectAndGoneWithAnotherStation() {
        val states = CopyOnWriteArrayList<PlayerState>()
        rig.scope.launch { player.state.collect { states += it } }
        rig.server.answer("/live.mp3") { n ->
            if (n == 1) icyMp3() else MockResponse.Builder().code(503).build()
        }

        assertTrue(play(station("/live.mp3")) { bitrate != 0 })
        rig.runUntilStatus(PlayerStatus.Reconnecting)
        assertEquals("Kept while reconnecting", 128_000, bitrate)
        player.pause()
        assertEquals("Kept while paused", 128_000, bitrate)

        val other =
            rig.station(
                    "/other.aac",
                    id = SampleData.meadowTalk.id,
                    name = SampleData.meadowTalk.name,
                )
                .copy(bitrate = 0)
                .also { rig.stations.put(it) }
        rig.server.answer("/other.aac", audio(repeated(fixture("lc.aac"), 2)))
        player.playStation(other.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        val otherBitrates =
            states.filter { it.item?.station?.id == other.id }.map { it.streamFormat?.bitrate }
        assertEquals("Another station's bitrate", listOf(null, 0), otherBitrates.distinct())
    }

    private companion object {
        const val HLS_TYPE = "application/vnd.apple.mpegurl"

        /** The lengths of the segments of hls-ts, as its playlist gives them. */
        val SEGMENT_SECONDS = listOf("1.021678", "0.998456", "0.998456", "0.023222")
    }
}

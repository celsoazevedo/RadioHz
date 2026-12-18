package com.celsoazevedo.radiohz.playback.recording

import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioOffloadSupport
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.test.utils.CapturingAudioSink
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.playback.ICY_INTERVAL
import com.celsoazevedo.radiohz.playback.PlayerRig
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.SongState
import com.celsoazevedo.radiohz.playback.audio
import com.celsoazevedo.radiohz.playback.fixture
import com.celsoazevedo.radiohz.playback.repeated
import com.celsoazevedo.radiohz.playback.text
import com.celsoazevedo.radiohz.playback.withIcy
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration.Companion.minutes
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowAudioTrack

/**
 * docs/playback.md, player settings, audio offload and capture: where the phone can offload the
 * stream's format, the real player sends the encoded audio to an offloaded audio track and decodes
 * nothing, song information included, and goes on so while recording: Record changes nothing the
 * player does. Robolectric's audio system is told which formats the phone offloads, and its audio
 * tracks report what they are given.
 */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class OffloadTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val output = Output()
    private val real = RealRecorder(audioSink = { output })
    private val rig = PlayerRig(real::make)
    private val source = fixture("mp3-44k.mp3")
    private val live = repeated(source, 20)

    /**
     * What reached the audio output, in order: `offloaded <bytes>` for each write to an offloaded
     * track, and `decoder` each time Media3 set up a decoder for the audio. Robolectric's decoders
     * give no sound, so decoded audio never reaches a track.
     */
    private val events = CopyOnWriteArrayList<String>()
    private val written =
        ShadowAudioTrack.OnAudioDataWrittenListener { track: AudioTrack, data, _ ->
            if (track.isOffloadedPlayback) events += "offloaded ${data.size}"
        }

    init {
        ShadowAudioTrack.addAudioDataListener(written)
        rig.exo.addAnalyticsListener(
            object : AnalyticsListener {
                override fun onAudioDecoderInitialized(
                    eventTime: AnalyticsListener.EventTime,
                    decoderName: String,
                    initializedTimestampMs: Long,
                    initializationDurationMs: Long,
                ) {
                    events += "decoder"
                }
            },
        )
    }

    @After
    fun tearDown() {
        ShadowAudioTrack.removeAudioDataListener(written)
        rig.close()
        real.close()
    }

    @Test
    fun aStationIsOffloadedWithItsSongInformation() {
        phoneOffloadsMp3()
        val station = serve(icy = true)

        rig.play(station)

        assertTrue(
            "Plays, with its song information",
            rig.holdsSoon {
                rig.player.state.value.status == PlayerStatus.Playing &&
                    rig.player.state.value.song is SongState.Known
            },
        )
        assertEquals(
            SongState.Known(Song(artist = "Tone", title = "One", text = "Tone - One")),
            rig.player.state.value.song,
        )
        assertTrue("The encoded audio went to an offloaded track", offloadedBytes() > 0)
        assertTrue("No decoder was set up", "decoder" !in events)
    }

    /**
     * Record leaves the audio offloaded: no decoder is set up, the track is not selected again and
     * nothing connects again, from Record to the end of the recording. The file holds whole frames
     * of the stream up to its end, which was heard as the stream played out.
     */
    @Test
    fun recordingLeavesTheAudioOffloaded() {
        phoneOffloadsMp3()
        val station = serve(icy = false)
        rig.play(station)
        assertTrue("All offloaded", rig.holdsSoon { offloadedBytes() == live.size })
        val beforeRecord = events.size

        val inProgress = rig.startRecording()
        rig.runUntilStopped(PATH, requests = 1)
        val recording = checkNotNull(rig.stopRecording(inProgress.id))

        assertEquals("No second connection", 1, rig.server.requestsTo(PATH))
        assertEquals(
            "Nothing set up or selected again",
            emptyList<String>(),
            events.drop(beforeRecord).filterNot { it.startsWith("offloaded ") },
        )
        assertEquals(
            "Offload stays allowed",
            AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED,
            rig.exo.trackSelectionParameters.audioOffloadPreferences.audioOffloadMode,
        )
        val file = real.files.bytes(recording.uri)
        assertTrue("Recorded", file.isNotEmpty())
        assertArrayEquals(
            "A run of whole frames ending with the stream, byte for byte",
            live.copyOfRange(live.size - file.size, live.size),
            file,
        )
        assertTrue("No decoder at all", "decoder" !in events)
    }

    /** The same in HLS, from a media playlist. */
    @Test
    fun recordingInHlsLeavesTheAudioOffloaded() {
        recordInHls(MEDIA_PLAYLIST)
    }

    /** The same from a multivariant playlist, which gives neither sample rate nor channels. */
    @Test
    fun recordingInHlsFromAMultivariantPlaylistLeavesTheAudioOffloaded() {
        recordInHls(MULTIVARIANT_PLAYLIST)
    }

    /**
     * Media3 selects the audio of an HLS stream with a multivariant playlist by the playlist's
     * format, which names the codec but gives neither sample rate nor channel count, so the audio
     * renderer cannot say then whether the phone offloads it, and the stream starts decoded. Once
     * the real format arrives, the renderer says it can offload it, and Media3 selects the track
     * again, offloaded.
     */
    @Test
    fun anHlsStationIsOffloadedThoughItsPlaylistGivesNoSampleRate() {
        phoneOffloads(AudioFormat.ENCODING_AAC_LC)
        val station = serveHls(MULTIVARIANT_PLAYLIST)

        rig.play(station)

        assertTrue(
            "Plays",
            rig.holdsSoon { rig.player.state.value.status == PlayerStatus.Playing },
        )
        assertTrue(
            "The audio went to an offloaded track, though the playlist gives no sample rate",
            rig.holdsSoon { offloadedBytes() > 0 },
        )
        assertEquals("Decoded only until the real format was known", "decoder", events.first())
        assertEquals("One decoder", 1, events.count { it == "decoder" })
        rig.runUntilStopped(MULTIVARIANT_PLAYLIST, requests = 1)
        HLS_SEGMENTS.forEach {
            assertEquals("$it fetched once", 1, rig.server.requestsTo("/hls/$it"))
        }
    }

    /**
     * Where the phone does not offload the real format, the stream stays decoded, without an error
     * and without the track being selected again.
     */
    @Test
    fun anHlsStationWhoseFormatThePhoneDoesNotOffloadIsDecoded() {
        phoneOffloadsMp3()
        val station = serveHls(MULTIVARIANT_PLAYLIST)

        rig.play(station)

        assertTrue(
            "Plays",
            rig.holdsSoon { rig.player.state.value.status == PlayerStatus.Playing },
        )
        assertTrue(
            "The renderer asked the output whether it offloads the real format",
            output.askedToOffload.any { it.sampleRate == 44_100 && it.channelCount == 2 },
        )
        assertEquals("One decoder, set up once", listOf("decoder"), events)
        assertNull(rig.exo.playerError)
    }

    /**
     * A phone that says it offloads the format but whose offloaded output then fails plays the
     * station all the same, decoding it: Media3 takes the failure as one it can recover from and
     * selects the track again, and the output no longer offers offload.
     */
    @Test
    fun offloadThatFailsFallsBackToDecoding() {
        output.failsOffload = true
        val station = serve(icy = false)

        rig.play(station)

        assertTrue(
            "Plays",
            rig.holdsSoon { rig.player.state.value.status == PlayerStatus.Playing },
        )
        assertTrue("Offload was tried", output.failed)
        assertNull(rig.exo.playerError)
        assertTrue("A decoder was set up", "decoder" in events)
    }

    /**
     * Sleep timer: while Media3 sleeps for offload it holds no wake lock, and the phone may sleep,
     * and the player's timers with it. An end that passed meanwhile comes as Media3 wakes.
     */
    @Test
    fun theSleepTimerEndsAsMedia3WakesFromItsOffloadSleep() {
        phoneOffloadsMp3()
        rig.play(serve(icy = false))
        assertTrue(
            "Plays",
            rig.holdsSoon { rig.player.state.value.status == PlayerStatus.Playing },
        )
        rig.player.setSleepTimer(15.minutes)

        onPlaybackThread { checkNotNull(output.listener).onOffloadBufferFull() }
        assertTrue("Media3 sleeps", rig.holdsSoon { rig.exo.isSleepingForOffload })
        rig.timers.sleep(20.minutes.inWholeMilliseconds)
        onPlaybackThread { checkNotNull(output.listener).onOffloadBufferEmptying() }
        assertTrue("Media3 wakes", rig.holdsSoon { !rig.exo.isSleepingForOffload })
        rig.passTime(0)

        assertEquals(
            "The sleep timer ended as Media3 woke",
            PlayerStatus.Paused,
            rig.player.state.value.status,
        )
        assertFalse(rig.player.state.value.sleepTimerSet)
    }

    /**
     * Records the HLS stream of [playlist], played offloaded, to its end: it stays offloaded, no
     * segment is fetched again, and the file holds the source's last frames.
     */
    private fun recordInHls(playlist: String) {
        phoneOffloads(AudioFormat.ENCODING_AAC_LC)
        val station = serveHls(playlist)
        rig.play(station)
        assertTrue(
            "Plays offloaded",
            rig.holdsSoon {
                rig.player.state.value.status == PlayerStatus.Playing && offloadedBytes() > 0
            },
        )

        val beforeRecord = events.size
        val inProgress = rig.startRecording()
        rig.runUntilStopped(playlist, requests = 1)
        val recording = checkNotNull(rig.stopRecording(inProgress.id))

        HLS_SEGMENTS.forEach {
            assertEquals("$it fetched once", 1, rig.server.requestsTo("/hls/$it"))
        }
        assertTrue(
            "No decoder set up after Record",
            events.drop(beforeRecord).none { it == "decoder" },
        )
        val file = real.files.bytes(recording.uri)
        val aac = fixture("lc.aac")
        assertTrue("Recorded", file.isNotEmpty())
        assertArrayEquals(
            "A run of whole frames ending with the stream, byte for byte",
            aac.copyOfRange(aac.size - file.size, aac.size),
            file,
        )
    }

    /**
     * Serves an HLS stream of AAC in MPEG-TS segments, with a media playlist and a multivariant
     * playlist of one variant that names the codec only, and returns the station of [playlist].
     */
    private fun serveHls(playlist: String): Station {
        (HLS_SEGMENTS + "index.m3u8").forEach { name ->
            val type = if (name.endsWith(".ts")) "video/mp2t" else HLS_TYPE
            rig.server.answer("/hls/$name", audio(fixture("hls-ts/$name"), type))
        }
        rig.server.answer(
            MULTIVARIANT_PLAYLIST,
            text(
                "#EXTM3U\n" +
                    "#EXT-X-STREAM-INF:BANDWIDTH=140000,CODECS=\"mp4a.40.2\"\n" +
                    "index.m3u8\n",
                HLS_TYPE,
            ),
        )
        return rig.station(playlist, hls = true)
    }

    private fun onPlaybackThread(action: () -> Unit) {
        Handler(rig.exo.playbackLooper).post(action)
    }

    /** Bytes written to offloaded tracks. */
    private fun offloadedBytes() =
        events.filter { it.startsWith("offloaded ") }.sumOf { it.substringAfter(' ').toInt() }

    private fun serve(icy: Boolean): Station {
        val response =
            if (icy) {
                audio(
                    withIcy(live, listOf("Tone - One")),
                    "audio/mpeg",
                    "icy-metaint" to ICY_INTERVAL.toString(),
                )
            } else {
                audio(live, "audio/mpeg")
            }
        rig.server.answer(PATH, response)
        return rig.station(PATH)
    }

    private fun phoneOffloadsMp3() = phoneOffloads(AudioFormat.ENCODING_MP3)

    private companion object {
        const val PATH = "/live.mp3"
        const val MEDIA_PLAYLIST = "/hls/index.m3u8"
        const val MULTIVARIANT_PLAYLIST = "/hls/master.m3u8"
        const val HLS_TYPE = "application/vnd.apple.mpegurl"
        val HLS_SEGMENTS = listOf("seg0.ts", "seg1.ts", "seg2.ts", "seg3.ts")
    }
}

/**
 * Media3's own output, on Robolectric's audio tracks, which plays nothing, and which a test can
 * have say that its offloaded track's buffer is full or emptying. With [failsOffload] it offers to
 * offload every format until its first offloaded write, which fails as an offloaded track does that
 * the phone cannot open; from then on it offers no offload, as Media3's own output does after such
 * a failure (DefaultAudioSink, until it is next configured).
 */
@OptIn(UnstableApi::class)
private class Output : ForwardingAudioSink(CapturingAudioSink.create()) {
    var failsOffload = false

    /** The audio renderer's listener, through which an output says its offload buffer is full. */
    @Volatile
    var listener: AudioSink.Listener? = null
        private set

    override fun setListener(listener: AudioSink.Listener) {
        this.listener = listener
        super.setListener(listener)
    }

    @Volatile
    var failed = false
        private set

    private var offloading = false

    /** Every format the output has been asked whether it offloads, in order. */
    val askedToOffload = CopyOnWriteArrayList<Format>()

    override fun getFormatOffloadSupport(format: Format): AudioOffloadSupport {
        askedToOffload += format
        return when {
            !failsOffload -> super.getFormatOffloadSupport(format)
            failed -> AudioOffloadSupport.DEFAULT_UNSUPPORTED
            else -> AudioOffloadSupport.Builder().setIsFormatSupported(true).build()
        }
    }

    override fun setOffloadMode(offloadMode: Int) {
        offloading = failsOffload && offloadMode != AudioSink.OFFLOAD_MODE_DISABLED
        super.setOffloadMode(if (offloading) AudioSink.OFFLOAD_MODE_DISABLED else offloadMode)
    }

    override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) {
        if (!offloading) super.configure(audioSinkConfig)
    }

    override fun handleBuffer(
        buffer: ByteBuffer,
        presentationTimeUs: Long,
        encodedAccessUnitCount: Int,
    ): Boolean {
        if (!offloading)
            return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        failed = true
        throw AudioSink.InitializationException(
            "No offloaded track",
            AudioTrack.STATE_UNINITIALIZED,
            Format.Builder().build(),
            /* isRecoverable= */ true,
            null,
        )
    }
}

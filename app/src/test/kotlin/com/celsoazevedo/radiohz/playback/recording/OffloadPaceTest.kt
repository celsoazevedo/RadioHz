package com.celsoazevedo.radiohz.playback.recording

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererConfiguration
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.audio.AudioOffloadSupport
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.drm.DrmSessionEventListener
import androidx.media3.exoplayer.drm.DrmSessionManager
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.test.utils.CapturingAudioSink
import androidx.media3.test.utils.FakeClock
import androidx.media3.test.utils.FakeMediaSource
import androidx.media3.test.utils.FakeSampleStream
import androidx.media3.test.utils.FakeSampleStream.FakeSampleStreamItem
import androidx.media3.test.utils.FakeTimeline
import androidx.media3.test.utils.FakeTimeline.TimelineWindowDefinition
import androidx.media3.test.utils.robolectric.IdlingMediaCodecAdapterFactory
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.FakeRecordingIndex
import com.celsoazevedo.radiohz.playback.StationLoadControl
import com.celsoazevedo.radiohz.playback.StreamConnections
import com.celsoazevedo.radiohz.playback.buildExoPlayer
import com.celsoazevedo.radiohz.playback.cast.FakeRelay
import com.celsoazevedo.radiohz.playback.runMainLooperUntil
import com.celsoazevedo.radiohz.testing.backgroundWorkScope
import com.celsoazevedo.radiohz.testing.stopAndJoin
import com.celsoazevedo.radiohz.testing.testHttpClientFactory
import java.nio.ByteBuffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, player settings and audio offload: while the audio is offloaded, the audio
 * hardware holds everything written to it, and a station, which arrives no faster than it plays,
 * never fills it. The audio renderer then asks for Media3's playback loop again after half of the
 * audio written ahead of the playing position, never later than a second and never sooner than
 * Media3's default of 10 ms, so that a station with song information wakes the loop about once a
 * second, not every 10 ms. Media3 passes the renderer the playing position; the audio written is
 * what the renderer has handed to the output whole.
 */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class OffloadPaceTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val output = HeldAhead(FakeClock(/* isAutoAdvancing= */ false))
    private val renderer =
        CapturingAudioRenderer(
            context,
            IdlingMediaCodecAdapterFactory(context, Clock.DEFAULT),
            Handler(Looper.getMainLooper()),
            object : AudioRendererEventListener {},
            output,
            onHeard = { _, _, _ -> },
            onOffloadSupportChanged = {},
        )
    private val stream =
        FakeSampleStream(
            DefaultAllocator(/* trimOnReset= */ true, /* individualAllocationSize= */ 1024),
            /* mediaSourceEventDispatcher= */ null,
            DrmSessionManager.DRM_UNSUPPORTED,
            DrmSessionEventListener.EventDispatcher(),
            MP3,
            emptyList(),
        )

    @After
    fun tearDown() {
        if (renderer.state == Renderer.STATE_STARTED) renderer.stop()
        if (renderer.state == Renderer.STATE_ENABLED) renderer.disable()
        renderer.release()
    }

    @Test
    fun withLittleWrittenAheadTheLoopComesBackSooner() {
        startOffloaded()
        assertEquals(
            "Nothing written yet: Media3's default, all the renderer can know",
            Renderer.DEFAULT_DURATION_TO_PROGRESS_US,
            durationToProgressAt(0),
        )

        arrive(untilUs = 300_000)
        assertEquals(
            "0.3 s written ahead: the loop is asked for after half of it",
            150_000,
            durationToProgressAt(0),
        )

        arrive(untilUs = 310_000)
        assertEquals(
            "Ten ms written ahead: never sooner than Media3's default",
            Renderer.DEFAULT_DURATION_TO_PROGRESS_US,
            durationToProgressAt(300_000),
        )
    }

    /** A live station: each second, a second more arrives, and the lead stays at 5 seconds. */
    @Test
    fun withASteadyLeadTheLoopRunsOnceASecond() {
        startOffloaded()
        arrive(untilUs = 5_000_000)

        for (second in 0L..10L) {
            val positionUs = second * 1_000_000
            arrive(untilUs = positionUs + 5_000_000)
            assertEquals(
                "With 5 s written ahead at ${second}s, the loop is asked for after a second",
                1_000_000,
                durationToProgressAt(positionUs),
            )
        }
    }

    /** The station stops sending: the lead runs down, and the loop comes back sooner and sooner. */
    @Test
    fun withAShrinkingLeadTheLoopComesBackBeforeTheAudioRunsOut() {
        startOffloaded()
        arrive(untilUs = 3_000_000)

        assertEquals("3 s ahead", 1_000_000, durationToProgressAt(0))
        assertEquals("2 s ahead", 1_000_000, durationToProgressAt(1_000_000))
        assertEquals("1.5 s ahead", 750_000, durationToProgressAt(1_500_000))
        assertEquals("0.5 s ahead", 250_000, durationToProgressAt(2_500_000))
        assertEquals(
            "Nothing ahead: Media3's default",
            Renderer.DEFAULT_DURATION_TO_PROGRESS_US,
            durationToProgressAt(3_000_000),
        )
    }

    /**
     * After a seek back, as in a saved recording, what was written before is no longer ahead of the
     * position: it is not counted, or the loop would wait for audio the output no longer has.
     */
    @Test
    fun aSeekForgetsWhatWasWrittenBefore() {
        startOffloaded()
        arrive(untilUs = 30_000_000)
        assertEquals("30 s written ahead", 1_000_000, durationToProgressAt(0))

        stream.seekToUs(/* positionUs= */ 0, /* allowTimeBeyondBuffer= */ false)
        renderer.resetPosition(/* positionUs= */ 0, /* sampleStreamIsResetToKeyFrame= */ true)

        assertEquals(
            "Nothing written since the seek: Media3's default",
            Renderer.DEFAULT_DURATION_TO_PROGRESS_US,
            durationToProgressAt(0),
        )
    }

    /**
     * The whole player, with Media3's own playback loop, on a station with song information whose
     * audio is offloaded: the loop runs about once a second while sound plays. Media3's clock moves
     * on by itself as the loop waits, and the output's position with it, from the first frame.
     */
    @Test
    fun anOffloadedStationWithSongInformationWakesTheLoopAboutOnceASecond() {
        val clock = FakeClock(/* isAutoAdvancing= */ true)
        val held = HeldAhead(clock)
        val real = RealRecorder(audioSink = { held })
        val background = backgroundWorkScope()
        val recorder = real.make(context, clock, FakeRecordingIndex(), {}, background)
        val exo =
            buildExoPlayer(
                context,
                recorder,
                StreamConnections(testHttpClientFactory().streamClient()),
                StationLoadControl(),
                FakeRelay(),
            ) {
                setClock(clock)
                setStuckBufferingDetectionTimeoutMs(Int.MAX_VALUE)
                setStuckPlayingDetectionTimeoutMs(Int.MAX_VALUE)
                setStuckPlayingNotEndingTimeoutMs(Int.MAX_VALUE)
                setStuckSuppressedDetectionTimeoutMs(Int.MAX_VALUE)
            }
        var decoders = 0
        exo.addAnalyticsListener(
            object : AnalyticsListener {
                override fun onAudioDecoderInitialized(
                    eventTime: AnalyticsListener.EventTime,
                    decoderName: String,
                    initializedTimestampMs: Long,
                    initializationDurationMs: Long,
                ) {
                    decoders++
                }
            },
        )
        try {
            exo.trackSelectionParameters =
                exo.trackSelectionParameters
                    .buildUpon()
                    .setAudioOffloadPreferences(
                        AudioOffloadPreferences.Builder()
                            .setAudioOffloadMode(AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED)
                            .build(),
                    )
                    .build()
            // A minute of audio that has not ended, and song information at its start and end.
            exo.setMediaSource(
                FakeMediaSource.Builder()
                    .setTimeline(
                        FakeTimeline(
                            TimelineWindowDefinition.Builder()
                                .setSeekable(false)
                                .setDurationUs(C.TIME_UNSET)
                                .setWindowPositionInFirstPeriodUs(0)
                                .build(),
                        ),
                    )
                    .setFormats(MP3, ICY)
                    .setTrackDataFactory { format, _ ->
                        if (format.sampleMimeType == MimeTypes.APPLICATION_ICY) {
                            listOf(0L, 60_000_000L).map {
                                FakeSampleStreamItem.sample(
                                    it,
                                    C.BUFFER_FLAG_KEY_FRAME,
                                    "StreamTitle='Tone - One';".toByteArray(),
                                )
                            }
                        } else {
                            frames(fromUs = 0, untilUs = 60_000_000)
                        }
                    }
                    .build(),
            )
            exo.prepare()
            exo.play()

            runMainLooperUntil { held.playedUs >= 5_000_000 }
            val runsBefore = held.loopRuns
            runMainLooperUntil { held.playedUs >= 25_000_000 }
            val loops = held.loopRuns - runsBefore

            assertTrue("The audio is offloaded", held.framesWritten > 0 && decoders == 0)
            assertTrue(
                "The playback loop ran $loops times in 20 s of sound, not about once a second",
                loops <= 30,
            )
        } finally {
            exo.release()
            background.stopAndJoin()
            real.close()
        }
    }

    private fun startOffloaded() {
        renderer.init(/* index= */ 0, PlayerId.UNSET, Clock.DEFAULT)
        renderer.enable(
            RendererConfiguration(
                AudioSink.OFFLOAD_MODE_ENABLED_GAPLESS_NOT_REQUIRED,
                /* tunneling= */ false,
            ),
            arrayOf(MP3),
            stream,
            /* positionUs= */ 0,
            /* joining= */ false,
            /* mayRenderStartOfStream= */ true,
            /* startPositionUs= */ 0,
            /* offsetUs= */ 0,
            MediaPeriodId(Any()),
        )
        renderer.start()
    }

    private var arrivedUntilUs = 0L

    /** Frames arrive up to [untilUs], and the renderer writes them to the output. */
    private fun arrive(untilUs: Long) {
        stream.append(frames(fromUs = arrivedUntilUs, untilUs = untilUs))
        stream.writeData(/* startPositionUs= */ 0)
        arrivedUntilUs = untilUs + FRAME_US
        renderer.render(/* positionUs= */ 0, /* elapsedRealtimeUs= */ 0)
    }

    private fun durationToProgressAt(positionUs: Long) =
        renderer.getDurationToProgressUs(positionUs, /* elapsedRealtimeUs= */ 0)

    private companion object {
        val MP3: Format =
            Format.Builder()
                .setSampleMimeType(MimeTypes.AUDIO_MPEG)
                .setSampleRate(44_100)
                .setChannelCount(2)
                .build()

        val ICY: Format = Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_ICY).build()

        /** One frame every 10 ms, so that every time in these tests falls on a frame. */
        const val FRAME_US = 10_000L

        /** Frames starting from [fromUs] to [untilUs], both included. */
        fun frames(fromUs: Long, untilUs: Long): List<FakeSampleStreamItem> =
            (fromUs..untilUs step FRAME_US).map {
                FakeSampleStreamItem.oneByteSample(it, C.BUFFER_FLAG_KEY_FRAME)
            }
    }
}

/**
 * An offloaded audio track that takes every frame it is given, as audio hardware takes a station,
 * which never fills it, and plays nothing. Once started, its position is the time [clock] has moved
 * on since, from the first frame, and never past the last frame it was given, as Media3's own
 * output caps it. Media3 reads it each time its playback loop runs, and the loop runs at most once
 * at each moment of Media3's [clock], so the moments it is read at count the loop's runs.
 */
@OptIn(UnstableApi::class)
private class HeldAhead(private val clock: Clock) :
    ForwardingAudioSink(CapturingAudioSink.create()) {
    @Volatile
    var loopRuns = 0
        private set

    private var lastReadAtMs = C.TIME_UNSET

    @Volatile
    var framesWritten = 0
        private set

    /** The time played since the first frame. */
    @Volatile
    var playedUs = 0L
        private set

    private var firstFrameUs = C.TIME_UNSET
    private var lastFrameUs = C.TIME_UNSET
    private var startedAtMs = C.TIME_UNSET

    override fun getFormatOffloadSupport(format: Format): AudioOffloadSupport =
        AudioOffloadSupport.Builder().setIsFormatSupported(true).build()

    override fun supportsFormat(format: Format) = true

    override fun getFormatSupport(format: Format) = AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY

    override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) = Unit

    override fun handleBuffer(
        buffer: ByteBuffer,
        presentationTimeUs: Long,
        encodedAccessUnitCount: Int,
    ): Boolean {
        if (firstFrameUs == C.TIME_UNSET) firstFrameUs = presentationTimeUs
        lastFrameUs = presentationTimeUs
        framesWritten += encodedAccessUnitCount
        buffer.position(buffer.limit())
        return true
    }

    override fun hasPendingData() = true

    override fun play() {
        startedAtMs = clock.elapsedRealtime()
        super.play()
    }

    override fun flush() {
        firstFrameUs = C.TIME_UNSET
        lastFrameUs = C.TIME_UNSET
        super.flush()
    }

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val nowMs = clock.elapsedRealtime()
        if (nowMs != lastReadAtMs) loopRuns++
        lastReadAtMs = nowMs
        if (startedAtMs == C.TIME_UNSET || firstFrameUs == C.TIME_UNSET) {
            return AudioSink.CURRENT_POSITION_NOT_SET
        }
        playedUs = (nowMs - startedAtMs) * 1000
        return minOf(firstFrameUs + playedUs, lastFrameUs)
    }
}

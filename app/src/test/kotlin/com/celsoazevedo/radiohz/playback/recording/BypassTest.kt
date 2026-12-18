package com.celsoazevedo.radiohz.playback.recording

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.test.utils.CapturingAudioSink
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.playback.PlayerRig
import com.celsoazevedo.radiohz.playback.audio
import com.celsoazevedo.radiohz.playback.fixture
import com.celsoazevedo.radiohz.playback.repeated
import java.nio.ByteBuffer
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, audio offload and capture: the audio renderer uses bypass only to offload. When
 * the audio output claims it can take encoded audio as it is (passthrough, as over HDMI), Media3's
 * own audio renderer would send the frames there without a codec; the recorder's renderer puts a
 * codec in their way, one that copies them unchanged, and they are recorded as from any output.
 */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class BypassTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val real = RealRecorder(audioSink = ::PassthroughOutput)
    private val rig = PlayerRig(real::make)

    @After
    fun tearDown() {
        rig.close()
        real.close()
    }

    /**
     * Record comes once a frame has reached the codec: the frames heard after it are recorded,
     * which needs the output to take them and Media3 to play on.
     */
    @Test
    fun framesAreCapturedWhenTheOutputCouldTakeThemEncoded() {
        val source = fixture("lc.aac")
        rig.server.answer("/live.aac", audio(repeated(source, 20)))
        rig.play(rig.station("/live.aac"))
        assertTrue(
            "No frame reached the codec: bypass used for passthrough",
            rig.holdsSoon { framesQueued() > 0 },
        )

        val inProgress = rig.startRecording()
        assertTrue(
            "Frames reach the recorder after Record",
            rig.holdsSoon { rig.recorder.progress.value.bytes > 0 },
        )
        assertNull("The output takes the encoded frames", rig.exo.playerError)
        val recording = checkNotNull(rig.stopRecording(inProgress.id))

        val frames = adtsFrames(real.files.bytes(recording.uri))
        val sourceFrames = adtsFrames(source).map { it.bytes.toList() }
        assertTrue(frames.isNotEmpty())
        frames.forEach { assertTrue(it.bytes.toList() in sourceFrames) }
    }

    /** The frames Media3 has queued to the codec. */
    private fun framesQueued(): Int {
        val counters = rig.exo.audioDecoderCounters ?: return 0
        counters.ensureUpdated()
        return counters.queuedInputBufferCount
    }
}

/**
 * An output that takes any format as it is, as a passthrough output takes encoded audio, and plays
 * nothing. Media3's own output finds no passthrough route under Robolectric and fails as the codec
 * gives it the first frame, which ends playback there, so this one stands in for it whole.
 */
@OptIn(UnstableApi::class)
private class PassthroughOutput : ForwardingAudioSink(CapturingAudioSink.create()) {
    override fun supportsFormat(format: Format) = true

    override fun getFormatSupport(format: Format) = AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY

    override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) = Unit

    override fun handleBuffer(
        buffer: ByteBuffer,
        presentationTimeUs: Long,
        encodedAccessUnitCount: Int,
    ): Boolean {
        buffer.position(buffer.limit())
        return true
    }
}

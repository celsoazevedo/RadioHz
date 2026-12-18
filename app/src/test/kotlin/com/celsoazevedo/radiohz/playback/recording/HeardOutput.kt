package com.celsoazevedo.radiohz.playback.recording

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.test.utils.CapturingAudioSink
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger
import org.robolectric.shadows.ShadowAudioSystem

/**
 * Media3's own output, on Robolectric's audio tracks, whose playing position the test sets:
 * [heardUs], in the period's time, the time of the frames the recorder sees. Robolectric's decoders
 * give no sound and its offloaded tracks play nothing, so without it the position would not move
 * until the stream ended. It holds its audio until [playedToEnd], so that the stream does not end
 * as soon as it has all been read.
 *
 * Once given Media3's clock ([follow]), the position moves on with it while the output plays, as a
 * real output's does: setting [heardUs] puts it there, and it goes on from there. It starts again
 * from 0 when Media3 flushes the output, for a new stream or a seek.
 *
 * The renderer gives the output its stream's offset, the renderer's time at the period's start, at
 * each stream; the position it reports is that offset plus [heardUs]. Media3 never takes a position
 * that goes back, so [heardUs] only moves on, but at a new stream.
 *
 * Its position is the test's to set, and may run ahead of the audio written to it, which a real
 * output's cannot: so a test waits until the audio it will hear has been written ([writtenUntilUs])
 * before it moves the position there, or the frames are not yet read when they are heard.
 *
 * It takes no audio after [writeLimitUs], in the period's time, as a full output would not, and
 * with [failNextWrite] it fails the next write once, as Android does when it tears an audio track
 * down: an error Media3 recovers from by itself.
 */
@OptIn(UnstableApi::class)
internal class HeardOutput : ForwardingAudioSink(CapturingAudioSink.create()) {
    private var clock: Clock? = null
    private var playing = false

    /** The position when it was last set, played or paused, and the clock's time then. */
    private var baseUs = 0L
    private var baseAtUs = 0L

    var heardUs: Long
        @Synchronized get() = baseUs + if (playing) nowUs() - baseAtUs else 0
        @Synchronized
        set(value) {
            baseUs = value
            baseAtUs = nowUs()
        }

    /** From now on, the position moves on with [clock] while the output plays. */
    @Synchronized
    fun follow(clock: Clock) {
        if (this.clock != null) return
        baseUs = heardUs
        this.clock = clock
        baseAtUs = nowUs()
    }

    @Volatile var playedToEnd = false

    @Volatile var writeLimitUs = Long.MAX_VALUE

    @Volatile var failNextWrite = false

    /** The frames written to it, decoded or not. */
    val accessUnitsWritten = AtomicInteger()

    /** The time of the last buffer written, in the period's time, or [C.TIME_UNSET]. */
    @Volatile private var lastBufferUs = C.TIME_UNSET

    /** How many frames the last buffer written holds. */
    @Volatile private var lastBufferFrames = 0

    /**
     * Where the audio written to it ends, in the period's time, for frames of [frameUs] each, or
     * [C.TIME_UNSET] before any: from the last buffer's time and the frames it holds.
     */
    fun writtenUntilUs(frameUs: Double): Long {
        val atUs = lastBufferUs
        return if (atUs == C.TIME_UNSET) C.TIME_UNSET
        else atUs + (lastBufferFrames * frameUs).toLong()
    }

    @Volatile private var streamOffsetUs = C.TIME_UNSET

    override fun handleBuffer(
        buffer: ByteBuffer,
        presentationTimeUs: Long,
        encodedAccessUnitCount: Int,
    ): Boolean {
        if (presentationTimeUs - streamOffsetUs > writeLimitUs) return false
        if (failNextWrite) {
            failNextWrite = false
            throw AudioSink.WriteException(0, Format.Builder().build(), /* isRecoverable= */ true)
        }
        val written = super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        if (written) {
            accessUnitsWritten.addAndGet(encodedAccessUnitCount)
            lastBufferFrames = encodedAccessUnitCount
            lastBufferUs = presentationTimeUs - streamOffsetUs
        }
        return written
    }

    override fun setOutputStreamOffsetUs(outputStreamOffsetUs: Long) {
        streamOffsetUs = outputStreamOffsetUs
        super.setOutputStreamOffsetUs(outputStreamOffsetUs)
    }

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val offsetUs = streamOffsetUs
        return if (offsetUs == C.TIME_UNSET) AudioSink.CURRENT_POSITION_NOT_SET
        else offsetUs + heardUs
    }

    override fun play() {
        synchronized(this) {
            baseUs = heardUs
            baseAtUs = nowUs()
            playing = true
        }
        super.play()
    }

    override fun pause() {
        synchronized(this) {
            baseUs = heardUs
            playing = false
        }
        super.pause()
    }

    override fun flush() {
        heardUs = 0
        lastBufferUs = C.TIME_UNSET
        super.flush()
    }

    private fun nowUs(): Long = (clock?.elapsedRealtime() ?: 0) * 1000

    override fun hasPendingData(): Boolean = !playedToEnd

    override fun isEnded(): Boolean = playedToEnd && super.isEnded()
}

/**
 * The phone offloads [encoding] at 44.1 kHz in stereo: Media3 asks Android for direct playback
 * support, from Android 13, and so does AudioTrack.Builder as it opens an offloaded track.
 */
internal fun phoneOffloads(encoding: Int) {
    val format =
        AudioFormat.Builder()
            .setSampleRate(44_100)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
            .setEncoding(encoding)
            .build()
    val attributes =
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
    ShadowAudioSystem.setDirectPlaybackSupport(
        format,
        attributes,
        AudioManager.DIRECT_PLAYBACK_OFFLOAD_SUPPORTED,
    )
}

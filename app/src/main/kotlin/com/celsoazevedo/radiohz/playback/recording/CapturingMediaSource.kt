package com.celsoazevedo.radiohz.playback.recording

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.ExperimentalApi
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SampleStream
import androidx.media3.exoplayer.source.WrappingMediaSource
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.Allocator
import java.nio.ByteBuffer

/**
 * What [CapturingMediaSource] tells of the audio its player reads, on the player's playback thread.
 * Each call names the [period] it comes from: one is created at each connection, and released when
 * the connection ends.
 */
internal interface Capture {
    /** A connection began: what was read before belongs to the one before. */
    fun periodCreated(period: Any)

    /** The connection of [period] ended: what it read and nobody heard is not heard now. */
    fun periodReleased(period: Any)

    /** The format of the audio frames that follow. */
    fun format(period: Any, format: Format)

    /**
     * One encoded frame, from [from] to [to] in [buffer], valid only during the call, at [timeUs]
     * in the period's time.
     */
    fun frame(period: Any, timeUs: Long, buffer: ByteBuffer, from: Int, to: Int)

    /**
     * The audio was reset to [positionUs]: what follows is read again from the frame playing there.
     */
    fun reset(period: Any, positionUs: Long)

    /**
     * The audio was reset to a position before the one asked for, as a station that cannot seek
     * loads its stream again from the start: the frames that follow are new, and their times start
     * again, as on a new connection, in the same period.
     */
    fun restart(period: Any)
}

/**
 * A station's media source whose audio the recorder sees as the player reads it (docs/playback.md,
 * capture): each encoded frame, after the extractor has unpacked the stream (ICY, MPEG-TS, MP4,
 * ADTS, packed audio) and before the audio renderer takes it, with its format and its presentation
 * time. Its period wraps the audio track's sample stream, as Media3's `ClippingMediaPeriod` does
 * (Media3 1.11), and copies each frame in `readData` before returning it.
 *
 * Both of the renderer's paths read the stream through here (`BaseRenderer.readSource`): the codec,
 * which decodes, and bypass, which offloads, batches frames and may repack them. So one capture
 * point sees every frame the player plays, decoded or offloaded, progressive or HLS.
 */
@OptIn(UnstableApi::class)
internal class CapturingMediaSource(source: MediaSource, private val capture: Capture) :
    WrappingMediaSource(source) {
    override fun createPeriod(
        id: MediaSource.MediaPeriodId,
        allocator: Allocator,
        startPositionUs: Long,
    ): MediaPeriod =
        CapturingPeriod(mediaSource.createPeriod(id, allocator, startPositionUs), capture).also {
            capture.periodCreated(it)
        }

    override fun releasePeriod(mediaPeriod: MediaPeriod) {
        val period = mediaPeriod as CapturingPeriod
        capture.periodReleased(period)
        mediaSource.releasePeriod(period.child)
    }
}

/**
 * A period that wraps its audio track's sample stream with a [CapturingStream] and passes
 * everything else to [child]. It tells [capture] when the audio is reset: when a seek or a new
 * track selection makes the child read again from a position, as when Media3 starts or stops
 * offloading the track; or restarted, when the child could not go where it was asked.
 */
@OptIn(UnstableApi::class)
private class CapturingPeriod(val child: MediaPeriod, private val capture: Capture) :
    MediaPeriod by child, MediaPeriod.Callback {
    private var callback: MediaPeriod.Callback? = null

    override fun prepare(callback: MediaPeriod.Callback, positionUs: Long) {
        this.callback = callback
        child.prepare(this, positionUs)
    }

    // A default method of the Java interface, which delegation leaves out.
    override fun getStreamKeys(trackSelections: List<ExoTrackSelection>) =
        child.getStreamKeys(trackSelections)

    override fun selectTracks(
        selections: Array<out ExoTrackSelection?>,
        mayRetainStreamFlags: BooleanArray,
        streams: Array<SampleStream?>,
        streamResetFlags: BooleanArray,
        positionUs: Long,
    ): Long {
        val childStreams =
            Array(streams.size) { (streams[it] as? CapturingStream)?.child ?: streams[it] }
        val enabledUs =
            child.selectTracks(
                selections,
                mayRetainStreamFlags,
                childStreams,
                streamResetFlags,
                positionUs,
            )
        for (i in streams.indices) {
            val childStream = childStreams[i]
            val audio = selections[i]?.trackGroup?.type == C.TRACK_TYPE_AUDIO
            streams[i] =
                when {
                    childStream == null || !audio -> childStream
                    (streams[i] as? CapturingStream)?.child === childStream -> streams[i]
                    else -> CapturingStream(childStream, this, capture)
                }
            if (childStream != null && audio && streamResetFlags[i]) moved(positionUs, enabledUs)
        }
        return enabledUs
    }

    /**
     * The child moved the audio to [landedUs] when asked for [askedUs]. A station's progressive
     * stream cannot seek: Media3 takes any position in it as 0 and loads it again from the start
     * (`ProgressiveMediaPeriod.seekToUs`, Media3 1.11), as when it recovers from an output that
     * failed by seeking to where the sound is. The times then start again.
     */
    private fun moved(askedUs: Long, landedUs: Long) {
        if (landedUs < askedUs) capture.restart(this) else capture.reset(this, landedUs)
    }

    override fun seekToUs(positionUs: Long): Long =
        child.seekToUs(positionUs).also { moved(positionUs, it) }

    // Media3's period holder calls it, and the child must hear of it, as Media3's own wrapping
    // periods pass it on. A default method of the Java interface, which delegation leaves out.
    @OptIn(ExperimentalApi::class)
    override fun setUsesStreamPrerollFlags() = child.setUsesStreamPrerollFlags()

    override fun onPrepared(mediaPeriod: MediaPeriod) {
        checkNotNull(callback).onPrepared(this)
    }

    override fun onContinueLoadingRequested(source: MediaPeriod) {
        checkNotNull(callback).onContinueLoadingRequested(this)
    }
}

/**
 * The audio track's sample stream, telling [capture] of each format and frame [child] gives as the
 * renderer reads it. Peeks are left out, since the same frame is read again, and reads without the
 * sample's data, since such a frame is skipped and never played.
 */
@OptIn(UnstableApi::class)
private class CapturingStream(
    val child: SampleStream,
    private val period: Any,
    private val capture: Capture,
) : SampleStream by child {
    // A default method of the Java interface, which delegation leaves out.
    override fun getFlags(): Int = child.flags

    override fun readData(
        formatHolder: FormatHolder,
        buffer: DecoderInputBuffer,
        readFlags: Int,
    ): Int {
        // The renderer may have written codec configuration in front of the frame.
        val from = buffer.data?.position() ?: 0
        val result = child.readData(formatHolder, buffer, readFlags)
        when {
            result == C.RESULT_FORMAT_READ ->
                formatHolder.format?.let { capture.format(period, withoutSongFields(it)) }
            result != C.RESULT_BUFFER_READ ||
                buffer.isEndOfStream ||
                readFlags and (SampleStream.FLAG_PEEK or SampleStream.FLAG_OMIT_SAMPLE_DATA) != 0 ->
                Unit
            else -> {
                val data = buffer.data ?: return result
                capture.frame(period, buffer.timeUs, data, from, data.position())
            }
        }
        return result
    }
}

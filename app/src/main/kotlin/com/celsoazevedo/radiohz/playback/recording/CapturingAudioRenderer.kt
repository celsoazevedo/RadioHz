package com.celsoazevedo.radiohz.playback.recording

import android.content.Context
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.RendererCapabilities.AUDIO_OFFLOAD_SUPPORT_MASK
import androidx.media3.exoplayer.RendererCapabilities.getAudioOffloadSupport
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector

/**
 * Media3's audio renderer, which tells the recorder how far the sound has played (docs/playback.md,
 * capture): [onHeard] gets the playing position in the period's time, the time of the frames the
 * recorder sees as the player reads them ([CapturingMediaSource]), each time Media3's playback loop
 * runs and as the renderer starts and stops, and [C.TIME_END_OF_SOURCE] once the stream has played
 * to its end. With it come the renderer's clock's elapsed realtime at which the position was read,
 * and the speed the sound plays at, 0 while it does not play, so that the position can be estimated
 * between runs of the loop ([elapsedRealtimeUs]). It runs on the player's playback thread, so
 * [onHeard] must return quickly.
 *
 * Bypass is used only to offload, never for passthrough, Media3's other use of it.
 *
 * While offloaded, the renderer also paces Media3's playback loop by the audio written ahead of the
 * playing position ([getDurationToProgressUs]).
 *
 * Where the track selected does not give its sample rate or channel count, as an HLS multivariant
 * playlist's does not, the renderer says whether it can offload it from the real format of its
 * frames, once they arrive ([supportsFormat]).
 *
 * @param onOffloadSupportChanged called when the real format of the frames changes whether the
 *   renderer can offload the track selected, so that the tracks are selected again.
 */
@OptIn(UnstableApi::class)
internal class CapturingAudioRenderer(
    context: Context,
    codecAdapterFactory: MediaCodecAdapter.Factory,
    eventHandler: Handler,
    eventListener: AudioRendererEventListener,
    private val audioSink: AudioSink,
    private val onHeard: (positionUs: Long, elapsedRealtimeUs: Long, speed: Float) -> Unit,
    private val onOffloadSupportChanged: () -> Unit,
) :
    MediaCodecAudioRenderer(
        context,
        codecAdapterFactory,
        MediaCodecSelector.DEFAULT,
        /* enableDecoderFallback= */ false,
        eventHandler,
        eventListener,
        audioSink,
    ) {
    /**
     * The presentation time of the last frame the renderer has finished with since it was enabled
     * or its position reset, or [C.TIME_UNSET]. In bypass, that frame was handed to [audioSink]
     * whole, or skipped as before the position.
     */
    private var lastFrameWrittenUs = C.TIME_UNSET

    /**
     * The format of the track selected, as the track selection knows it, when that gives no sample
     * rate or channel count, and the real format of its frames.
     */
    @Volatile private var realFormat: Pair<Format, Format>? = null

    override fun shouldUseBypass(format: Format): Boolean =
        configuration.offloadModePreferred != AudioSink.OFFLOAD_MODE_DISABLED &&
            audioSink.getFormatOffloadSupport(format).isFormatSupported

    /**
     * Media3's capabilities, except that the offload support for the track selected, when its
     * format gives no sample rate or channel count, is that of the real format of its frames once
     * they have arrived. Media3 offloads no format without both
     * (`DefaultAudioOffloadSupportProvider.getAudioOffloadSupport`, Media3 1.11), so the track
     * selection would otherwise never ask for offload. The track selector asks for offload only
     * when the renderer, here, says it can.
     *
     * The track selected is told by its format object: a new connection selects a new one.
     */
    override fun supportsFormat(mediaCodecSelector: MediaCodecSelector, format: Format): Int {
        val capabilities = super.supportsFormat(mediaCodecSelector, format)
        val (selected, real) = realFormat ?: return capabilities
        if (format !== selected) return capabilities
        val offload = getAudioOffloadSupport(super.supportsFormat(mediaCodecSelector, real))
        return (capabilities and AUDIO_OFFLOAD_SUPPORT_MASK.inv()) or offload
    }

    /**
     * Keeps [real] as the real format of the track selected, when the track's format gives no
     * sample rate or channel count, and has the tracks selected again when that changes whether the
     * renderer can offload the track ([supportsFormat]).
     */
    private fun learnRealFormat(real: Format) {
        val selected = streamFormats.singleOrNull() ?: return
        if (selected.sampleRate != Format.NO_VALUE && selected.channelCount != Format.NO_VALUE) {
            return
        }
        val known = realFormat
        if (known != null && known.first === selected && known.second == real) return
        val before = getAudioOffloadSupport(supportsFormat(selected))
        realFormat = selected to real
        if (getAudioOffloadSupport(supportsFormat(selected)) != before) onOffloadSupportChanged()
    }

    /**
     * While offloaded, how long Media3's playback loop may wait: half of the audio written ahead of
     * [positionUs], from 10 ms ([DEFAULT_DURATION_TO_PROGRESS_US]) to a second, Media3's longest
     * wait while playing (`ExoPlayerImplInternal.READY_MAXIMUM_INTERVAL_MS`, Media3 1.11).
     *
     * Media3's own rule paces the loop by the audio ahead only once the output is full, and every
     * 10 ms until then; an offloaded track holds at least 50 seconds, which a station, arriving no
     * faster than it plays, never fills. With song information beside the audio, Media3 never lets
     * the loop sleep for offload (`ExoPlayerImplInternal.maybeUpdateOffloadScheduling`), so the
     * loop would run every 10 ms for as long as the station plays.
     *
     * The audio ahead runs from [positionUs], the playing position Media3 has just read from the
     * output, to the start of the last frame written whole, the frame's own length left out. Only
     * half of it is waited, so the output runs dry only if the position is reported later than the
     * audio truly ahead, and that audio is under a second: a station starts playing with at least a
     * second loaded (`DefaultLoadControl`), all of it written at once. Before anything is written,
     * and while paused or decoding, Media3's own rule holds.
     */
    override fun getDurationToProgressUs(
        positionUs: Long,
        elapsedRealtimeUs: Long,
        isOnBufferAvailableListenerRegistered: Boolean,
    ): Long {
        if (!isBypassEnabled || state != STATE_STARTED || lastFrameWrittenUs == C.TIME_UNSET) {
            return super.getDurationToProgressUs(
                positionUs,
                elapsedRealtimeUs,
                isOnBufferAvailableListenerRegistered,
            )
        }
        val aheadUs = (lastFrameWrittenUs - positionUs) / playbackParameters.speed
        return (aheadUs / 2)
            .toLong()
            .coerceIn(DEFAULT_DURATION_TO_PROGRESS_US, LONGEST_LOOP_WAIT_US)
    }

    override fun onProcessedOutputBuffer(presentationTimeUs: Long) {
        super.onProcessedOutputBuffer(presentationTimeUs)
        // In bypass, the last frame of the batch just finished with.
        lastFrameWrittenUs = presentationTimeUs
    }

    /** The renderer's clock now, which Media3's playback loop runs on, in microseconds. */
    fun elapsedRealtimeUs(): Long = clock.elapsedRealtime() * 1000

    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        super.render(positionUs, elapsedRealtimeUs)
        val speed = if (state == STATE_STARTED) playbackParameters.speed else 0f
        onHeard(positionUs - streamOffsetUs, elapsedRealtimeUs, speed)
    }

    override fun isEnded(): Boolean =
        super.isEnded().also { if (it) onHeard(C.TIME_END_OF_SOURCE, elapsedRealtimeUs(), 0f) }

    override fun onPositionReset(
        positionUs: Long,
        joining: Boolean,
        sampleStreamIsResetToKeyFrame: Boolean,
    ) {
        super.onPositionReset(positionUs, joining, sampleStreamIsResetToKeyFrame)
        // The output is flushed: what was written is gone.
        lastFrameWrittenUs = C.TIME_UNSET
    }

    override fun onStarted() {
        super.onStarted()
        // Media3 starts its renderers at the end of a run of its playback loop, after they have
        // rendered, and the next run may come a second later while offloaded: until then the
        // position last given would be the one given while stopped, at no speed.
        onHeard(positionUs - streamOffsetUs, elapsedRealtimeUs(), playbackParameters.speed)
    }

    override fun onStopped() {
        super.onStopped()
        // Where the sound stopped, which the playback loop may not have seen: it runs about once a
        // second while offloaded.
        onHeard(positionUs - streamOffsetUs, elapsedRealtimeUs(), 0f)
    }

    override fun onDisabled() {
        lastFrameWrittenUs = C.TIME_UNSET
        super.onDisabled()
    }

    override fun onInputFormatChanged(formatHolder: FormatHolder): DecoderReuseEvaluation? {
        formatHolder.format?.let(::learnRealFormat)
        return super.onInputFormatChanged(formatHolder)
    }
}

/**
 * Media3's longest wait between runs of its playback loop while playing, a second
 * (`ExoPlayerImplInternal.READY_MAXIMUM_INTERVAL_MS`, Media3 1.11).
 */
internal const val LONGEST_LOOP_WAIT_US = 1_000_000L

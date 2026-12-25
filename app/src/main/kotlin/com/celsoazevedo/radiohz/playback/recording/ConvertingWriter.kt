package com.celsoazevedo.radiohz.playback.recording

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.util.MediaFormatUtil
import androidx.media3.common.util.UnstableApi
import com.celsoazevedo.radiohz.data.model.ConvertedFormat
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/**
 * What the phone's codecs offer the recorder (docs/playback.md, conversion), read once from
 * Android's codec list, off the main thread: the MIME types it has a decoder for, and the encoder
 * of each converted format it has, by name.
 */
internal class Codecs(decoders: Collection<String>, val encoders: Map<ConvertedFormat, String>) {
    /** MIME types are compared without case: Android lists some in another case than Media3. */
    private val decoders = decoders.map { it.lowercase() }.toSet()

    /**
     * Whether a recording of [format] can be converted: the phone lists a decoder for it, and an
     * encoder for at least one converted format. A format the player plays only through offload or
     * passthrough, with no decoder listed, cannot.
     */
    fun canConvert(format: Format): Boolean =
        encoders.isNotEmpty() && format.sampleMimeType?.lowercase() in decoders

    companion object {
        /**
         * Reads the phone's codec list. Slow the first time in a process: not on the main thread.
         */
        fun ofPhone(): Codecs {
            val infos = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            val decoders = infos.filter { !it.isEncoder }.flatMap { it.supportedTypes.toList() }
            val encoders =
                ConvertedFormat.entries
                    .mapNotNull { format ->
                        infos
                            .firstOrNull { info ->
                                info.isEncoder &&
                                    info.supportedTypes.any { it.equals(format.mime, true) }
                            }
                            ?.let { format to it.name }
                    }
                    .toMap()
            return Codecs(decoders, encoders)
        }
    }
}

/** The MIME type of a converted format's encoder. */
internal val ConvertedFormat.mime: String
    get() =
        when (this) {
            ConvertedFormat.Opus -> MediaFormat.MIMETYPE_AUDIO_OPUS
            ConvertedFormat.Aac -> MediaFormat.MIMETYPE_AUDIO_AAC
            ConvertedFormat.Flac -> MediaFormat.MIMETYPE_AUDIO_FLAC
        }

/**
 * Converts the station's frames as they are written (docs/playback.md, conversion): an app-owned
 * decoder for [source], beside the player's own, which may be offloaded; the PCM mixed down to
 * stereo when it has more than two channels, and resampled where the encoder does not take its rate
 * ([Resampler]); Android's encoder [encoderName] for [target], at [bitrateKbps] for Opus and AAC;
 * and the encoded frames written by the writer of that format, made from the encoder's own
 * configuration: Opus into Ogg ([OpusWriter]), AAC-LC into ADTS ([AdtsWriter]), FLAC into native
 * FLAC ([FlacWriter]).
 *
 * The codecs are made at the first frame, on the writer's thread, never on the main or the playback
 * thread, and released at [end]. Where the station's format changes ([source]), the decoder gives
 * all it holds and another is made for the new format, while the encoder goes on. The duration
 * counts the samples given to the encoder, at the encoder's rate.
 */
@OptIn(UnstableApi::class)
internal class ConvertingWriter(
    private var source: Format,
    val target: ConvertedFormat,
    private val encoderName: String,
    val bitrateKbps: Int,
) : FrameWriter() {
    override val format: RecordingFormat =
        when (target) {
            ConvertedFormat.Opus -> RecordingFormat.Opus
            ConvertedFormat.Aac -> RecordingFormat.Aac
            ConvertedFormat.Flac -> RecordingFormat.Flac
        }

    private var decoder: MediaCodec? = null
    private var encoder: MediaCodec? = null

    /** The writer of the encoded frames, once the encoder has given its configuration. */
    private var inner: FrameWriter? = null
    private var header: Overwrite? = null

    private val info = MediaCodec.BufferInfo()
    private var decodedFormat: MediaFormat? = null
    private var mixing: ChannelMixingMatrix? = null
    private var resampler: Resampler? = null
    /** The channels given to the encoder; 0 until it is set up. */
    private var channels = 0
    private var decodedRate = 0
    private var decodedChannels = 0
    private var decoderInputUs = 0L
    private var decoderEnded = false
    private var encoderEnded = false

    /**
     * The station's format from the next frame on, where it changes, until a decoder is made for
     * it.
     */
    private var nextSource: Format? = null

    /** Whether the decoder is ending for another format, not for the end of the recording. */
    private var replacing = false

    /** Whether something moved since the last check, for finding a codec that has stalled. */
    private var lastProgressNs = System.nanoTime()

    override fun source(format: Format) {
        if (format !== source && !sameStream(source, format)) nextSource = format
    }

    override fun writeFrame(frame: ByteArray, output: OutputStream): Int {
        var written = nextSource?.let { replaceDecoder(it, output) } ?: 0
        val decoder = decoder ?: startDecoder()
        lastProgressNs = System.nanoTime()
        while (true) {
            val index = decoder.dequeueInputBuffer(0)
            if (index >= 0) {
                val buffer = checkNotNull(decoder.getInputBuffer(index))
                if (frame.size > buffer.capacity()) throw IOException("Frame too large")
                buffer.clear()
                buffer.put(frame)
                decoder.queueInputBuffer(index, 0, frame.size, decoderInputUs, 0)
                // Times only need to go forward: a reconnect starts the station's again.
                decoderInputUs += FRAME_TIME_STEP_US
                break
            }
            written += drain(output, WAIT_US)
            checkNotStalled()
        }
        return written + drain(output, 0)
    }

    override fun flushFrames(output: OutputStream): Int {
        val inner = inner ?: return drain(output, 0)
        val written = drain(output, 0)
        val before = inner.bytesWritten
        inner.flush(output)
        return written + (inner.bytesWritten - before).toInt()
    }

    override fun endFrames(output: OutputStream): Int =
        try {
            var written = 0
            val decoder = decoder
            if (decoder != null) {
                written += endDecoder(decoder, output)
                while (!decoderEnded || (encoder != null && !encoderEnded)) {
                    written +=
                        if (decoderEnded) drainEncoder(output, WAIT_US) else drain(output, WAIT_US)
                    checkNotStalled()
                }
            }
            val inner = inner
            if (inner != null) {
                val before = inner.bytesWritten
                header = inner.end(output)
                written += (inner.bytesWritten - before).toInt()
            }
            written
        } finally {
            release()
        }

    override fun headerAtEnd(): Overwrite? = header

    /** Releases the codecs; the writer cannot be used after. */
    override fun release() {
        decoder?.release()
        encoder?.release()
        decoder = null
        encoder = null
    }

    /** Tells [decoder] its input has ended. Returns the bytes written to [output] meanwhile. */
    private fun endDecoder(decoder: MediaCodec, output: OutputStream): Int {
        var written = 0
        lastProgressNs = System.nanoTime()
        while (true) {
            val index = decoder.dequeueInputBuffer(WAIT_US)
            if (index >= 0) {
                decoder.queueInputBuffer(
                    index,
                    0,
                    0,
                    decoderInputUs,
                    MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                )
                break
            }
            written += drain(output, WAIT_US)
            checkNotStalled()
        }
        lastProgressNs = System.nanoTime()
        return written
    }

    /**
     * Passes all the decoder of the format before holds on to the encoder, and releases it, so that
     * the next frame starts a decoder for [format]. The decoder's new output is followed as any
     * change of it is ([follow]). Returns the bytes written to [output].
     */
    private fun replaceDecoder(format: Format, output: OutputStream): Int {
        nextSource = null
        source = format
        val decoder = decoder ?: return 0
        replacing = true
        // Released even when it stalls, so that it is not ended again as the file closes.
        try {
            var written = endDecoder(decoder, output)
            while (!decoderEnded) {
                written += drain(output, WAIT_US)
                checkNotStalled()
            }
            return written
        } finally {
            replacing = false
            decoder.release()
            this.decoder = null
            decoderEnded = false
            decodedFormat = null
        }
    }

    private fun startDecoder(): MediaCodec {
        val mediaFormat = MediaFormatUtil.createMediaFormatFromFormat(source)
        // Two channels at most from decoders that can mix down themselves (Android 11 and later,
        // and AAC); more are mixed here.
        mediaFormat.setInteger(KEY_MAX_OUTPUT_CHANNEL_COUNT, 2)
        mediaFormat.setInteger(KEY_AAC_MAX_OUTPUT_CHANNEL_COUNT, 2)
        val name =
            MediaCodecList(MediaCodecList.REGULAR_CODECS).findDecoderForFormat(mediaFormat)
                ?: throw IOException("No decoder for ${source.sampleMimeType}")
        return MediaCodec.createByCodecName(name).also {
            decoder = it
            it.configure(mediaFormat, null, null, 0)
            it.start()
        }
    }

    /**
     * Moves what the codecs have ready on: decoded audio into the encoder, encoded frames into the
     * file. Waits up to [waitUs] for the decoder's output. Returns the bytes written to [output].
     */
    private fun drain(output: OutputStream, waitUs: Long): Int {
        var written = drainEncoder(output)
        val decoder = decoder ?: return written
        while (!decoderEnded) {
            val index = decoder.dequeueOutputBuffer(info, if (written > 0) 0 else waitUs)
            when {
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED ->
                    decodedFormat = decoder.outputFormat
                index >= 0 -> {
                    lastProgressNs = System.nanoTime()
                    val buffer = checkNotNull(decoder.getOutputBuffer(index))
                    val ended = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    val size = info.size
                    if (size > 0) {
                        val format = decodedFormat ?: decoder.outputFormat
                        decodedFormat = format
                        written += follow(format, output)
                        val pcm = floatsOf(buffer, info.offset, size, format)
                        decoder.releaseOutputBuffer(index, false)
                        written += encode(mixed(pcm), output)
                    } else {
                        decoder.releaseOutputBuffer(index, false)
                    }
                    if (ended) {
                        decoderEnded = true
                        if (!replacing) {
                            resampler?.let {
                                written += encode(it.finish(), output, resampled = true)
                            }
                            written += endEncoder(output)
                        }
                    }
                }
                else -> break
            }
        }
        return written + drainEncoder(output)
    }

    /**
     * Follows the decoder's output [format]: at the first, sets the encoder up for it; at a change,
     * as when Android's AAC decoder finds HE-AAC's extra layers after its first frames and doubles
     * its rate or channels, keeps the encoder as it is and converts to it, the old rate's last
     * samples first. Returns the bytes written to [output] meanwhile.
     */
    private fun follow(format: MediaFormat, output: OutputStream): Int {
        val rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val count = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        if (rate == decodedRate && count == decodedChannels) return 0
        var written = 0
        if (channels == 0) {
            setUp(rate, count)
        } else {
            resampler?.let { written += encode(it.finish(), output, resampled = true) }
        }
        decodedRate = rate
        decodedChannels = count
        resampler = if (rate != sampleRate) Resampler(rate, sampleRate, channels) else null
        mixing =
            when {
                count == channels || count > MAX_MIXED_CHANNELS -> null
                count <= 2 -> ChannelMixingMatrix.createForConstantGain(count, channels)
                else -> ChannelMixingMatrix.createForConstantPower(count, channels)
            }
        return written
    }

    /** The decoded samples in [buffer], as floats from -1 to 1, interleaved. */
    private fun floatsOf(
        buffer: ByteBuffer,
        offset: Int,
        size: Int,
        format: MediaFormat,
    ): FloatArray {
        buffer.position(offset).limit(offset + size)
        val ordered = buffer.order(ByteOrder.nativeOrder())
        val encoding =
            if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                format.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else {
                AudioFormat.ENCODING_PCM_16BIT
            }
        return when (encoding) {
            AudioFormat.ENCODING_PCM_16BIT -> {
                val shorts = ordered.asShortBuffer()
                FloatArray(shorts.remaining()) { shorts.get(it) / PCM_16_SCALE }
            }
            AudioFormat.ENCODING_PCM_FLOAT -> {
                val floats = ordered.asFloatBuffer()
                FloatArray(floats.remaining()).also { floats.get(it) }
            }
            else -> throw IOException("Decoded PCM encoding $encoding")
        }
    }

    /**
     * Sets the encoder up for the decoder's first output, at [decodedRate] with [count] channels:
     * mono stays mono, and stereo or more is stereo. Opus is encoded at 48 kHz, where the pre-skip
     * Android's encoder gives is right; AAC and FLAC at the station's rate where the encoder takes
     * it, otherwise 48 kHz.
     */
    private fun setUp(decodedRate: Int, count: Int) {
        channels = minOf(count, 2)
        val encoder = MediaCodec.createByCodecName(encoderName)
        this.encoder = encoder
        val capabilities = encoder.codecInfo.getCapabilitiesForType(target.mime).audioCapabilities
        sampleRate =
            if (
                target != ConvertedFormat.Opus &&
                    capabilities?.isSampleRateSupported(decodedRate) == true
            ) {
                decodedRate
            } else {
                OPUS_RATE
            }
        val mediaFormat = MediaFormat.createAudioFormat(target.mime, sampleRate, channels)
        when (target) {
            ConvertedFormat.Opus ->
                mediaFormat.setInteger(MediaFormat.KEY_BIT_RATE, bitrateKbps * 1000)
            ConvertedFormat.Aac -> {
                mediaFormat.setInteger(MediaFormat.KEY_BIT_RATE, bitrateKbps * 1000)
                val lc = MediaCodecInfo.CodecProfileLevel.AACObjectLC
                mediaFormat.setInteger(MediaFormat.KEY_AAC_PROFILE, lc)
                // Android 10 reads only this key for the profile.
                mediaFormat.setInteger(MediaFormat.KEY_PROFILE, lc)
            }
            // The encoder's default compression level.
            ConvertedFormat.Flac -> Unit
        }
        encoder.configure(mediaFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoder.start()
    }

    /**
     * [pcm], with the decoder's channels, as [channels] channels: through Media3's matrix, constant
     * gain from mono or stereo and constant power from three to six channels; of more than six, the
     * first are kept.
     */
    private fun mixed(pcm: FloatArray): FloatArray {
        val count = decodedChannels
        if (count == channels) return pcm
        val frames = pcm.size / count
        val matrix = mixing
        return FloatArray(frames * channels) { i ->
            val frame = i / channels
            val out = i % channels
            if (matrix == null) {
                pcm[frame * count + out]
            } else {
                var sum = 0f
                for (c in 0 until count) {
                    sum += pcm[frame * count + c] * matrix.getMixingCoefficient(c, out)
                }
                sum
            }
        }
    }

    /**
     * Gives [pcm] to the encoder, resampled first unless it already is ([resampled]), as 16-bit
     * samples. Returns the bytes written to [output] while making room.
     */
    private fun encode(pcm: FloatArray, output: OutputStream, resampled: Boolean = false): Int {
        val samplesIn = if (resampled) pcm else resampler?.process(pcm, pcm.size / channels) ?: pcm
        val encoder = checkNotNull(encoder)
        var written = 0
        var at = 0
        while (at < samplesIn.size) {
            val index = encoder.dequeueInputBuffer(0)
            if (index < 0) {
                written += drainEncoder(output, WAIT_US)
                checkNotStalled()
                continue
            }
            lastProgressNs = System.nanoTime()
            val buffer = checkNotNull(encoder.getInputBuffer(index)).order(ByteOrder.nativeOrder())
            buffer.clear()
            val frames = minOf((samplesIn.size - at) / channels, buffer.capacity() / 2 / channels)
            val count = frames * channels
            for (i in at until at + count) {
                val value = (samplesIn[i] * PCM_16_SCALE).roundToInt()
                buffer.putShort(
                    value.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort(),
                )
            }
            encoder.queueInputBuffer(index, 0, count * 2, durationUs, 0)
            samples += frames
            at += count
        }
        return written
    }

    /** Tells the encoder the audio has ended. */
    private fun endEncoder(output: OutputStream): Int {
        val encoder = encoder ?: return 0
        var written = 0
        while (true) {
            val index = encoder.dequeueInputBuffer(WAIT_US)
            if (index >= 0) {
                encoder.queueInputBuffer(
                    index,
                    0,
                    0,
                    durationUs,
                    MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                )
                return written
            }
            written += drainEncoder(output, WAIT_US)
            checkNotStalled()
        }
    }

    /**
     * Writes the encoded frames the encoder has ready, waiting up to [waitUs] for the first. Its
     * configuration makes the writer of the format.
     */
    private fun drainEncoder(output: OutputStream, waitUs: Long = 0): Int {
        val encoder = encoder ?: return 0
        var written = 0
        var wait = waitUs
        while (!encoderEnded) {
            val index = encoder.dequeueOutputBuffer(info, wait)
            wait = 0
            when {
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val csd = encoder.outputFormat.getByteBuffer(CSD_0)
                    if (inner == null && csd != null) inner = writerFor(bytesOf(csd))
                }
                index >= 0 -> {
                    lastProgressNs = System.nanoTime()
                    val buffer = checkNotNull(encoder.getOutputBuffer(index))
                    buffer.position(info.offset).limit(info.offset + info.size)
                    val bytes = ByteArray(info.size).also { buffer.get(it) }
                    val flags = info.flags
                    encoder.releaseOutputBuffer(index, false)
                    if (flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                        if (inner == null) inner = writerFor(bytes)
                    } else if (bytes.isNotEmpty()) {
                        written += writeEncoded(bytes, output)
                    }
                    if (flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) encoderEnded = true
                }
                else -> break
            }
        }
        return written
    }

    /**
     * Writes one encoded buffer. Android 10's FLAC encoder may put several frames in one, which the
     * FLAC writer takes one at a time.
     */
    private fun writeEncoded(bytes: ByteArray, output: OutputStream): Int {
        val inner = inner ?: throw IOException("No configuration from the encoder")
        val before = inner.bytesWritten
        if (target == ConvertedFormat.Flac) {
            for (frame in flacFrames(bytes)) inner.write(frame, output)
        } else {
            inner.write(bytes, output)
        }
        return (inner.bytesWritten - before).toInt()
    }

    /** The writer for the encoder's configuration [config]. */
    private fun writerFor(config: ByteArray): FrameWriter =
        when (target) {
            ConvertedFormat.Opus -> OpusWriter.forHeader(opusHeadOf(config))
            ConvertedFormat.Aac -> AdtsConfig.fromAudioSpecificConfig(config)?.let(::AdtsWriter)
            ConvertedFormat.Flac -> FlacWriter.forConfig(config)
        } ?: throw IOException("Encoder configuration not understood")

    private fun checkNotStalled() {
        if (System.nanoTime() - lastProgressNs > STALLED_AFTER_NS)
            throw IOException("Codec stalled")
    }
}

/**
 * The Opus identification header in an encoder's configuration [config]: either the header itself,
 * or Android's records of a marker, an 8-byte length in the phone's byte order and the data, the
 * header behind `AOPUSHDR`, followed by the codec delay and the seek pre-roll.
 */
internal fun opusHeadOf(config: ByteArray): ByteArray? {
    if (config.size >= OPUS_HEAD.size && config.copyOf(OPUS_HEAD.size).contentEquals(OPUS_HEAD)) {
        return config
    }
    val buffer = ByteBuffer.wrap(config).order(ByteOrder.nativeOrder())
    while (buffer.remaining() >= OPUS_MARKER_SIZE + 8) {
        val marker = ByteArray(OPUS_MARKER_SIZE).also { buffer.get(it) }
        val length = buffer.long
        if (length < 0 || length > buffer.remaining()) return null
        val data = ByteArray(length.toInt()).also { buffer.get(it) }
        if (marker.contentEquals(OPUS_HEADER_MARKER)) return data
    }
    return null
}

private fun bytesOf(buffer: ByteBuffer): ByteArray =
    ByteArray(buffer.remaining()).also { buffer.duplicate().get(it) }

/** How far each frame's time moves the decoder's input on; only its order matters to decoders. */
private const val FRAME_TIME_STEP_US = 1_000L

/** How long one wait for a codec lasts, in microseconds. */
private const val WAIT_US = 5_000L

/** A codec that takes or gives nothing for this long has failed. */
private const val STALLED_AFTER_NS = 5_000_000_000L

private const val OPUS_RATE = 48_000
private const val PCM_16_SCALE = 32_768f
private const val MAX_MIXED_CHANNELS = 6
private const val CSD_0 = "csd-0"

/** `MediaFormat.KEY_MAX_OUTPUT_CHANNEL_COUNT`, from Android 11; earlier ones ignore it. */
private const val KEY_MAX_OUTPUT_CHANNEL_COUNT = "max-output-channel_count"

/** The same for Android's AAC decoders, on every version. */
private const val KEY_AAC_MAX_OUTPUT_CHANNEL_COUNT = "aac-max-output-channel_count"

private const val OPUS_MARKER_SIZE = 8
private val OPUS_HEADER_MARKER = "AOPUSHDR".toByteArray()

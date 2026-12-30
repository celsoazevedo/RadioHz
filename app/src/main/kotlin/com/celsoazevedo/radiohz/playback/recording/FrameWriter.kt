package com.celsoazevedo.radiohz.playback.recording

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.MpegAudioUtil
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * Writes the station's frames as one endless stream, as the relay sends them (playback.cast): a
 * recording's writer ([FrameWriter]), or uncompressed audio ([Converter], with [Conversion.Pcm]),
 * which no recording holds.
 */
internal interface StreamWriter {
    /** As [FrameWriter.headerBytes]. */
    val headerBytes: Int

    /** How long the sound written so far lasts. */
    val durationUs: Long

    /** As [FrameWriter.source]. */
    fun source(format: Format)

    /** Writes one frame as captured to [output], or holds it for [flush]. */
    fun write(frame: ByteArray, output: OutputStream)

    /** Writes to [output] what the format holds back from the frames written. */
    fun flush(output: OutputStream)

    /** Writes to [output] the rest of the stream, as it ends; nothing is written after. */
    fun finish(output: OutputStream)

    /** Lets go of what the writer holds besides memory. */
    fun release()
}

/**
 * Appends captured audio frames to a recording, in a format with no index or trailer: every frame,
 * or every Ogg page, carries its own header, so a file cut anywhere plays up to its last whole one.
 * It counts what it wrote, so the recording's exact duration is known without reading the file back
 * (docs/playback.md, index).
 *
 * The writer thread calls [write] for each frame, [flush] each time it wakes, and [end] once, when
 * the recording stops.
 */
internal sealed class FrameWriter : StreamWriter {
    /** The file format, which gives the media store MIME type and the file name's extension. */
    abstract val format: RecordingFormat

    var frameCount = 0L
        private set

    var bytesWritten = 0L
        private set

    /** Total samples written, counted at [sampleRate]. */
    protected var samples = 0L

    /** The rate [samples] are counted at, known once a frame has been written. */
    protected var sampleRate = 0

    /**
     * How many of the first bytes written are the format's header, for a stream of Ogg or FLAC that
     * is joined later than its start: whoever joins needs it first. 0 until it is written, all in
     * one [write], and for formats without one.
     */
    override val headerBytes: Int
        get() = 0

    /** Exact duration of the frames written so far, from the samples counted. */
    override val durationUs: Long
        get() = durationUs(samples, sampleRate)

    /** Writes one frame as captured to [output], or holds it for [flush]. */
    final override fun write(frame: ByteArray, output: OutputStream) {
        bytesWritten += writeFrame(frame, output)
        frameCount++
    }

    /**
     * The station's frames from the next one on are in [format]. A copy has one format for its
     * whole file; a conversion decodes them as such.
     */
    override fun source(format: Format) = Unit

    /** Writes to [output] what the format holds back from the frames written: the writer woke. */
    final override fun flush(output: OutputStream) {
        bytesWritten += flushFrames(output)
    }

    /**
     * Writes to [output] the rest of the file, as the recording stops, and returns the header bytes
     * known only now, to be written over the file once [output] is flushed, or null.
     */
    fun end(output: OutputStream): Overwrite? {
        bytesWritten += endFrames(output)
        return headerAtEnd()
    }

    /**
     * As [end], for a stream, which cannot be written over: header bytes known now are left out.
     */
    final override fun finish(output: OutputStream) {
        end(output)
    }

    /** Lets go of what the writer holds besides memory, as when it is dropped without [end]. */
    override fun release() = Unit

    /** Writes one frame and returns the number of bytes it put in the file. */
    protected abstract fun writeFrame(frame: ByteArray, output: OutputStream): Int

    /** Writes what the format holds back and returns the number of bytes written. */
    protected open fun flushFrames(output: OutputStream): Int = 0

    /** Writes the end of the file and returns the number of bytes written. */
    protected open fun endFrames(output: OutputStream): Int = 0

    /** Header bytes known only at the end, or null. */
    protected open fun headerAtEnd(): Overwrite? = null

    companion object {
        /**
         * A writer for audio in [format], or null if the format cannot be recorded: anything other
         * than MPEG audio Layer III, AAC that ADTS can carry, Opus, Vorbis and FLAC
         * (docs/playback.md, formats).
         */
        @OptIn(UnstableApi::class)
        fun forFormat(format: Format): FrameWriter? {
            val config = format.initializationData
            return when (format.sampleMimeType) {
                MimeTypes.AUDIO_MPEG -> Mp3Writer()
                MimeTypes.AUDIO_AAC ->
                    config
                        .firstOrNull()
                        ?.let(AdtsConfig::fromAudioSpecificConfig)
                        ?.let(::AdtsWriter)
                MimeTypes.AUDIO_OPUS -> OpusWriter.forHeader(config.firstOrNull())
                MimeTypes.AUDIO_VORBIS -> VorbisWriter.forHeaders(config)
                MimeTypes.AUDIO_FLAC -> FlacWriter.forConfig(config.firstOrNull())
                else -> null
            }
        }
    }
}

/**
 * Writes MPEG audio frames as they are. Media3 hands over whole frames, each starting with its own
 * 4-byte header, so the file is a plain MP3 stream with nothing added.
 */
@OptIn(UnstableApi::class)
internal class Mp3Writer : FrameWriter() {
    override val format = RecordingFormat.Mp3

    private val header = MpegAudioUtil.Header()

    override fun writeFrame(frame: ByteArray, output: OutputStream): Int {
        require(frame.size >= MP3_HEADER_SIZE) { "An MPEG audio frame has a 4-byte header" }
        require(header.setForHeaderData(mp3HeaderData(frame))) { "Not an MPEG audio frame header" }
        // A stream that changes its sample rate gives a new format there (ChangingMp3Extractor).
        require(sampleRate == 0 || sampleRate == header.sampleRate) { "Sample rate changed" }
        sampleRate = header.sampleRate
        samples += header.samplesPerFrame
        output.write(frame)
        return frame.size
    }
}

/**
 * Writes raw AAC frames, each behind a 7-byte ADTS header built from [config] (ISO/IEC 13818-7
 * 6.2): MPEG-4, no CRC, buffer fullness 0x7FF (variable rate), one raw data block per frame. These
 * are the choices FFmpeg's ADTS muxer makes.
 *
 * Media3 hands over one access unit per frame without any header: it strips ADTS headers and their
 * CRC, and MP4 and HLS fMP4 never had them.
 */
internal class AdtsWriter(private val config: AdtsConfig) : FrameWriter() {
    override val format = RecordingFormat.Aac

    private val header = ByteArray(AdtsHeader.SIZE)

    init {
        // Each AAC frame is 1024 samples at the core rate, also for HE-AAC, whose decoder outputs
        // 2048 samples at twice that rate: the same duration.
        sampleRate = config.sampleRate
    }

    override fun writeFrame(frame: ByteArray, output: OutputStream): Int {
        val frameLength = AdtsHeader.SIZE + frame.size
        require(frameLength <= MAX_ADTS_FRAME_LENGTH) { "AAC frame of ${frame.size} bytes" }
        header[0] = 0xFF.toByte()
        // Sync word (low 4 bits), ID 0 (MPEG-4), layer 00, protection absent 1.
        header[1] = 0xF1.toByte()
        header[2] =
            (((config.objectType - 1) shl 6) or
                    (config.samplingIndex shl 2) or
                    (config.channelConfig shr 2))
                .toByte()
        header[3] = (((config.channelConfig and 3) shl 6) or (frameLength shr 11)).toByte()
        header[4] = (frameLength shr 3).toByte()
        // Low 3 bits of the frame length, then buffer fullness 0x7FF and 0 extra raw data blocks.
        header[5] = (((frameLength and 7) shl 5) or 0x1F).toByte()
        header[6] = 0xFC.toByte()
        output.write(header)
        output.write(frame)
        samples += AAC_SAMPLES_PER_FRAME
        return frameLength
    }
}

/**
 * Bytes to write over a file at [position] once everything before them has been written: header
 * fields known only when the recording ends.
 */
internal class Overwrite(val position: Long, val bytes: ByteArray) {
    fun writeTo(channel: FileChannel) {
        val buffer = ByteBuffer.wrap(bytes)
        while (buffer.hasRemaining()) {
            channel.write(buffer, position + buffer.position())
        }
    }
}

/**
 * The whole frames at the start of a recording's file: their bytes and exact duration, and what to
 * write over the file once it is cut to them, if anything.
 */
internal class WholeFrames(
    val bytes: Long,
    val durationUs: Long,
    val overwrite: Overwrite? = null,
)

/**
 * Reads the frames of a file that a writer wrote, in [format], up to the first frame (or Ogg page)
 * that is cut short or damaged, as a crash can leave the end of the file (docs/playback.md,
 * recovery and missing files). The duration is counted as the writers count it.
 */
internal fun wholeFrames(input: InputStream, format: RecordingFormat): WholeFrames =
    when (format) {
        RecordingFormat.Mp3,
        RecordingFormat.Aac -> wholeMp3OrAdtsFrames(input, format)
        RecordingFormat.Opus,
        RecordingFormat.Vorbis -> wholeOggPages(input, format)
        RecordingFormat.Flac -> wholeFlacFrames(input)
    }

/** The whole frames of a file that [Mp3Writer] or [AdtsWriter] wrote; only headers are parsed. */
@OptIn(UnstableApi::class)
private fun wholeMp3OrAdtsFrames(input: InputStream, format: RecordingFormat): WholeFrames {
    val data = DataInputStream(input)
    val frame = ByteArray(MAX_ADTS_FRAME_LENGTH)
    val mp3 = MpegAudioUtil.Header()
    var bytes = 0L
    var samples = 0L
    var sampleRate = 0
    try {
        while (true) {
            val headerSize = if (format == RecordingFormat.Mp3) MP3_HEADER_SIZE else AdtsHeader.SIZE
            data.readFully(frame, 0, headerSize)
            val length: Int
            val rate: Int
            val frameSamples: Int
            if (format == RecordingFormat.Mp3) {
                if (!mp3.setForHeaderData(mp3HeaderData(frame))) break
                length = mp3.frameSize
                rate = mp3.sampleRate
                frameSamples = mp3.samplesPerFrame
            } else {
                val adts = AdtsHeader { frame[it].toInt() and 0xFF }
                if (!adts.sync) break
                length = adts.frameLength
                rate = adts.sampleRate ?: break
                frameSamples = AAC_SAMPLES_PER_FRAME
            }
            if (length < headerSize || (sampleRate != 0 && rate != sampleRate)) break
            data.readFully(frame, headerSize, length - headerSize)
            bytes += length
            samples += frameSamples
            sampleRate = rate
        }
    } catch (_: EOFException) {
        // The last frame was cut short.
    }
    return WholeFrames(bytes, durationUs(samples, sampleRate))
}

internal fun durationUs(samples: Long, sampleRate: Int): Long =
    if (sampleRate == 0) 0 else samples * 1_000_000 / sampleRate

/** The first four bytes of [frame] as one big-endian number, as MpegAudioUtil reads a header. */
internal fun mp3HeaderData(frame: ByteArray): Int =
    (frame[0].toInt() and 0xFF shl 24) or
        (frame[1].toInt() and 0xFF shl 16) or
        (frame[2].toInt() and 0xFF shl 8) or
        (frame[3].toInt() and 0xFF)

internal const val MP3_HEADER_SIZE = 4

/** The ADTS frame length field has 13 bits. */
private const val MAX_ADTS_FRAME_LENGTH = (1 shl 13) - 1
private const val AAC_SAMPLES_PER_FRAME = 1024

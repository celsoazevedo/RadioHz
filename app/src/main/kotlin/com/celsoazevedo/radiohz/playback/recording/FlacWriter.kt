package com.celsoazevedo.radiohz.playback.recording

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.extractor.FlacStreamMetadata
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Writes native FLAC (the FLAC format, RFC 9639) from the frames captured, native, from Ogg or from
 * MP4: the stream marker and the station's STREAMINFO, then each frame as it came but for its
 * header's number and its two CRCs, made again. A station counts its frames, or for variable blocks
 * its samples, from when its encoder started, and Media3 reads a file whose first frame is not
 * number 0 with its time jumping after that frame (`FlacExtractor`, Media3 1.11).
 *
 * Every frame is numbered by its first sample, counted from 0, as variable blocks are, whatever the
 * station used: a stream chained from parts, as some servers make one at each song, has a short
 * frame at the end of each part, which numbering by frame (fixed blocks) cannot place, and after
 * which Android's own decoder stops.
 *
 * STREAMINFO says the total samples are not known, and gives no frame sizes and no MD5 signature,
 * so a file a crash cut short still plays. When the recording stops, and in recovery, the total and
 * the smallest and largest block sizes of the frames written are written over it, which lets Media3
 * seek.
 */
@OptIn(UnstableApi::class)
internal class FlacWriter private constructor(streamInfo: ByteArray) : FrameWriter() {
    override val format = RecordingFormat.Flac

    /** The stream marker and STREAMINFO, the last and only metadata block. */
    private val fileHeader =
        STREAM_MARKER +
            byteArrayOf(LAST_BLOCK, 0, 0, STREAM_INFO_SIZE.toByte()) +
            // None is known yet.
            streamInfo.copyOf().also { clearSongFields(it, at = 0) }

    override val headerBytes
        get() = if (frameCount > 0) fileHeader.size else 0

    /** The smallest block size of the frames written before the newest, and the largest of all. */
    private var smallestBlock = Int.MAX_VALUE
    private var largestBlock = 0
    private var newestBlock = 0

    init {
        sampleRate = streamInfoRate(fileHeader, STREAM_INFO_AT)
    }

    override fun writeFrame(frame: ByteArray, output: OutputStream): Int {
        val header = requireNotNull(flacFrameHeader(frame, frame.size)) { "Not a FLAC frame" }
        require(frame.size >= header.crcAt + 3) { "A FLAC frame cut short" }
        val number = encodedNumber(samples)
        val renumbered = ByteArray(frame.size - header.numberEnd + NUMBER_AT + number.size)
        frame.copyInto(renumbered, 0, 0, NUMBER_AT)
        renumbered[1] = VARIABLE_BLOCKS
        number.copyInto(renumbered, NUMBER_AT)
        frame.copyInto(renumbered, NUMBER_AT + number.size, header.numberEnd, frame.size - 2)
        val crcAt = header.crcAt - header.numberEnd + NUMBER_AT + number.size
        renumbered[crcAt] = Util.crc8(renumbered, 0, crcAt, 0).toByte()
        val crc16 = flacCrc16(0, renumbered, 0, renumbered.size - 2)
        renumbered[renumbered.size - 2] = (crc16 shr 8).toByte()
        renumbered[renumbered.size - 1] = crc16.toByte()
        var written = 0
        if (frameCount == 0L) {
            output.write(fileHeader)
            written += fileHeader.size
        }
        output.write(renumbered)
        samples += header.blockSize
        if (frameCount > 0) smallestBlock = minOf(smallestBlock, newestBlock)
        largestBlock = maxOf(largestBlock, header.blockSize)
        newestBlock = header.blockSize
        return written + renumbered.size
    }

    override fun headerAtEnd(): Overwrite =
        streamInfoAtEnd(
            fileHeader,
            smallestBlock(smallestBlock, newestBlock),
            largestBlock,
            samples,
        )

    companion object {
        /**
         * A writer for the FLAC stream marker and STREAMINFO in [config], as Media3 gives them for
         * native FLAC, FLAC in Ogg and FLAC in MP4, or null if they are not there.
         */
        fun forConfig(config: ByteArray?): FlacWriter? =
            config
                ?.takeIf { holdsStreamInfo(it) && streamInfoRate(it, STREAM_INFO_AT) > 0 }
                ?.let {
                    FlacWriter(it.copyOfRange(STREAM_INFO_AT, STREAM_INFO_AT + STREAM_INFO_SIZE))
                }
    }
}

/** Sets the frame sizes, total samples and MD5 signature of the STREAMINFO [at] in [bytes] to 0. */
private fun clearSongFields(bytes: ByteArray, at: Int) {
    bytes.fill(0, at + 4, at + 10)
    bytes[at + 13] = (bytes[at + 13].toInt() and 0xF0).toByte()
    bytes.fill(0, at + 14, at + STREAM_INFO_SIZE)
}

/**
 * [format] without what STREAMINFO says of one song alone, where it is FLAC: its frame sizes,
 * length and MD5 signature. Songs that differ in those alone are one stream to a decoder, and
 * Android 10's gives nothing after the length it is told. The largest frame named is the largest
 * the setup allows, since Android's decoder gives a buffer of 32,768 bytes where none is, and a
 * frame that does not fit is lost. Another codec's format, and a configuration too short to hold
 * STREAMINFO, are left as they are.
 */
@OptIn(UnstableApi::class)
internal fun withoutSongFields(format: Format): Format {
    if (format.sampleMimeType != MimeTypes.AUDIO_FLAC) return format
    val config =
        format.initializationData.singleOrNull()?.takeIf(::holdsStreamInfo)?.copyOf()
            ?: return format
    clearSongFields(config, STREAM_INFO_AT)
    return format
        .buildUpon()
        .setInitializationData(listOf(config))
        .setMaxInputSize(largestFrame(FlacStreamMetadata(config, STREAM_INFO_AT)))
        .build()
}

/**
 * The most bytes a frame of the stream [info] describes takes (RFC 9639, section 9): a header of at
 * most 16 and a footer of 2, then for each channel a header of 1 and its samples as they are, each
 * with the one bit more that the side channel of a stereo pair has.
 */
@OptIn(UnstableApi::class)
private fun largestFrame(info: FlacStreamMetadata): Int =
    18 + info.channels * (1 + (info.maxBlockSizeSamples * (info.bitsPerSample + 1) + 7) / 8)

/** Whether [config] starts with FLAC's stream marker and a whole STREAMINFO. */
private fun holdsStreamInfo(config: ByteArray): Boolean =
    config.size >= STREAM_INFO_AT + STREAM_INFO_SIZE &&
        config.copyOf(4).contentEquals(STREAM_MARKER) &&
        config[4].toInt() and 0x7F == 0

/**
 * Reads the frames of a file that [FlacWriter] wrote, up to the first that is cut short or damaged.
 * A FLAC frame does not give its length, so each ends where the bytes since its start check against
 * its CRC-16 and the next frame's header, numbered next, starts, or the file ends. The duration
 * counts the block sizes of the frames kept, and their total samples and smallest and largest block
 * sizes are written over STREAMINFO.
 */
internal fun wholeFlacFrames(input: InputStream): WholeFrames {
    val data = DataInputStream(if (input.markSupported()) input else BufferedInputStream(input))
    val start = ByteArray(STREAM_INFO_AT + STREAM_INFO_SIZE)
    var bytes = 0L
    var samples = 0L
    var blocks = 0 to 0
    try {
        data.readFully(start)
        if (!start.copyOf(4).contentEquals(STREAM_MARKER) || start[4].toInt() and 0x7F != 0) {
            return WholeFrames(0, 0)
        }
        var offset = start.size.toLong()
        var last = start[4].toInt() and 0x80 != 0
        while (!last) {
            val block = ByteArray(4).also(data::readFully)
            last = block[0].toInt() and 0x80 != 0
            val length = bigEndian(block, 1, 3)
            data.skipNBytesFully(length)
            offset += 4 + length
        }
        var header = peekHeader(data) ?: return WholeFrames(0, 0)
        var smallest = Int.MAX_VALUE
        var largest = 0
        var newest = 0
        while (header.variable && header.number == samples) {
            val length = frameLength(data, header, samples + header.blockSize) ?: break
            offset += length
            bytes = offset
            samples += header.blockSize
            if (newest > 0) smallest = minOf(smallest, newest)
            largest = maxOf(largest, header.blockSize)
            newest = header.blockSize
            header = peekHeader(data) ?: break
        }
        if (bytes > 0) blocks = smallestBlock(smallest, newest) to largest
    } catch (_: EOFException) {
        // The file ends inside its metadata.
    }
    if (bytes == 0L) return WholeFrames(0, 0)
    val rate = streamInfoRate(start, STREAM_INFO_AT)
    return WholeFrames(
        bytes,
        durationUs(samples, rate),
        streamInfoAtEnd(start, blocks.first, blocks.second, samples),
    )
}

/**
 * Reads the frame that starts with [header] and returns its length, or null if it is cut short or
 * damaged: it ends where its CRC-16 checks and the file ends or a frame numbered [next] starts.
 */
private fun frameLength(data: DataInputStream, header: FlacFrameHeader, next: Long): Long? {
    var crc = 0
    var length = 0L
    while (true) {
        val b = data.read()
        if (b < 0) return null
        crc = flacCrc16(crc, b)
        length++
        if (crc != 0 || length < header.crcAt + 3) continue
        data.mark(1)
        val atEnd = data.read() < 0
        data.reset()
        if (atEnd) return length
        val following = peekHeader(data)
        if (following != null && following.variable && following.number == next) {
            return length
        }
    }
}

/** The header of the frame [data] is at, read without moving past it, or null if there is none. */
private fun peekHeader(data: DataInputStream): FlacFrameHeader? {
    val peek = ByteArray(MAX_HEADER_SIZE)
    data.mark(MAX_HEADER_SIZE)
    var count = 0
    while (count < peek.size) {
        val read = data.read(peek, count, peek.size - count)
        if (read < 0) break
        count += read
    }
    data.reset()
    return flacFrameHeader(peek, count)
}

/**
 * The frames in [data], which holds whole FLAC frames one after another, as an encoder gives them.
 * A frame does not give its length: each ends where the bytes since its start check against its
 * CRC-16 and the next frame's header starts, or [data] ends. Throws IOException if [data] is not
 * whole frames.
 */
internal fun flacFrames(data: ByteArray): List<ByteArray> {
    val frames = ArrayList<ByteArray>(1)
    var start = 0
    while (start < data.size) {
        val first = data.copyOfRange(start, minOf(data.size, start + MAX_HEADER_SIZE))
        val header = flacFrameHeader(first, first.size) ?: throw IOException("Not a FLAC frame")
        var end = start + header.crcAt + 3
        if (end > data.size) throw IOException("A FLAC frame cut short")
        var crc = flacCrc16(0, data, start, end)
        while (end < data.size) {
            if (crc == 0) {
                val next = data.copyOfRange(end, minOf(data.size, end + MAX_HEADER_SIZE))
                if (flacFrameHeader(next, next.size) != null) break
            }
            crc = flacCrc16(crc, data[end].toInt() and 0xFF)
            end++
        }
        if (crc != 0) throw IOException("A FLAC frame that does not check")
        frames += data.copyOfRange(start, end)
        start = end
    }
    return frames
}

/** What the recorder reads of a FLAC frame header, at the start of its first [available] bytes. */
internal class FlacFrameHeader(
    /** Variable blocks: [number] counts samples, not frames. */
    val variable: Boolean,
    val number: Long,
    /** Where the number's coded bytes end, and the rest of the header follows. */
    val numberEnd: Int,
    /** Where the header's CRC-8 is. */
    val crcAt: Int,
    val blockSize: Int,
)

/**
 * Reads a FLAC frame header (RFC 9639, 9.1) from the start of [data], or returns null if there is
 * none there: a wrong sync code, a reserved value, a badly coded number, or a CRC-8 that does not
 * match.
 */
@OptIn(UnstableApi::class)
internal fun flacFrameHeader(data: ByteArray, available: Int): FlacFrameHeader? {
    if (available < 6) return null
    fun at(i: Int) = data[i].toInt() and 0xFF
    if (at(0) != 0xFF || at(1) and 0xFE != 0xF8) return null
    val blockCode = at(2) shr 4
    val rateCode = at(2) and 0xF
    if (blockCode == 0 || rateCode == 0xF || at(3) shr 4 > 10 || at(3) and 1 != 0) return null
    val first = at(NUMBER_AT)
    val numberLength =
        when {
            first < 0x80 -> 1
            first and 0xE0 == 0xC0 -> 2
            first and 0xF0 == 0xE0 -> 3
            first and 0xF8 == 0xF0 -> 4
            first and 0xFC == 0xF8 -> 5
            first and 0xFE == 0xFC -> 6
            first == 0xFE -> 7
            else -> return null
        }
    val numberEnd = NUMBER_AT + numberLength
    val blockBytes = if (blockCode == 6) 1 else if (blockCode == 7) 2 else 0
    val rateBytes = if (rateCode == 12) 1 else if (rateCode == 13 || rateCode == 14) 2 else 0
    val crcAt = numberEnd + blockBytes + rateBytes
    if (available <= crcAt) return null
    var number =
        if (numberLength == 1) first.toLong()
        else (first and (0xFF ushr (numberLength + 1))).toLong()
    for (i in NUMBER_AT + 1 until numberEnd) {
        if (at(i) and 0xC0 != 0x80) return null
        number = (number shl 6) or (at(i) and 0x3F).toLong()
    }
    if (Util.crc8(data, 0, crcAt, 0) != at(crcAt)) return null
    val blockSize =
        when (blockCode) {
            1 -> 192
            in 2..5 -> 576 shl (blockCode - 2)
            6 -> at(numberEnd) + 1
            7 -> (at(numberEnd) shl 8 or at(numberEnd + 1)) + 1
            else -> 256 shl (blockCode - 8)
        }
    return FlacFrameHeader(at(1) and 1 == 1, number, numberEnd, crcAt, blockSize)
}

/**
 * STREAMINFO's smallest block size: [beforeLast], the smallest of the frames before the last, which
 * RFC 9639 leaves out, or the [last] frame's own when it is the only one.
 */
private fun smallestBlock(beforeLast: Int, last: Int): Int =
    if (beforeLast == Int.MAX_VALUE) last else beforeLast

/** [value] coded as a FLAC frame header's number: as UTF-8 codes a character, up to 7 bytes. */
private fun encodedNumber(value: Long): ByteArray {
    if (value < 0x80) return byteArrayOf(value.toByte())
    val length =
        when {
            value < 0x800 -> 2
            value < 0x10000 -> 3
            value < 0x200000 -> 4
            value < 0x4000000 -> 5
            value < 0x80000000 -> 6
            else -> 7
        }
    return ByteArray(length) { i ->
        val bits = (value shr (6 * (length - 1 - i))).toInt()
        if (i == 0) ((0xFF00 shr length) or bits).toByte() else (0x80 or (bits and 0x3F)).toByte()
    }
}

/**
 * STREAMINFO's first 18 bytes, as [header], the stream marker and STREAMINFO at its start, has
 * them, but for the [smallest] and [largest] block sizes and the 36-bit total of [samples]; 0 (not
 * known) if the total does not fit.
 */
private fun streamInfoAtEnd(
    header: ByteArray,
    smallest: Int,
    largest: Int,
    samples: Long,
): Overwrite {
    val total = if (samples < 1L shl 36) samples else 0
    val bytes = header.copyOfRange(STREAM_INFO_AT, TOTAL_SAMPLES_AT + 5)
    bytes[0] = (smallest shr 8).toByte()
    bytes[1] = smallest.toByte()
    bytes[2] = (largest shr 8).toByte()
    bytes[3] = largest.toByte()
    val at = TOTAL_SAMPLES_AT - STREAM_INFO_AT
    bytes[at] = ((bytes[at].toInt() and 0xF0) or (total shr 32).toInt()).toByte()
    for (i in 1..4) bytes[at + i] = (total shr (8 * (4 - i))).toByte()
    return Overwrite(STREAM_INFO_AT.toLong(), bytes)
}

/** The sample rate in STREAMINFO, which starts at [at] in [bytes]: 20 bits after 10 bytes. */
private fun streamInfoRate(bytes: ByteArray, at: Int): Int = bigEndian(bytes, at + 10, 3) shr 4

private fun bigEndian(bytes: ByteArray, at: Int, count: Int): Int {
    var value = 0
    for (i in 0 until count) value = (value shl 8) or (bytes[at + i].toInt() and 0xFF)
    return value
}

private fun DataInputStream.skipNBytesFully(count: Int) {
    var left = count.toLong()
    while (left > 0) {
        val skipped = skip(left)
        if (skipped <= 0) {
            if (read() < 0) throw EOFException()
            left--
        } else {
            left -= skipped
        }
    }
}

/** The FLAC frame CRC-16: polynomial 0x8005, from 0. */
internal fun flacCrc16(crc: Int, data: ByteArray, from: Int, to: Int): Int {
    var c = crc
    for (i in from until to) c = flacCrc16(c, data[i].toInt() and 0xFF)
    return c
}

private fun flacCrc16(crc: Int, byte: Int): Int =
    ((crc shl 8) xor CRC16_TABLE[(crc shr 8) xor byte]) and 0xFFFF

private val CRC16_TABLE =
    IntArray(256) { n ->
        var r = n shl 8
        repeat(8) { r = if (r and 0x8000 != 0) (r shl 1) xor 0x8005 else r shl 1 }
        r and 0xFFFF
    }

private val STREAM_MARKER = "fLaC".toByteArray()
private const val LAST_BLOCK = 0x80.toByte()

/** A frame header's second byte for variable blocks: the end of the sync code, then 1. */
private const val VARIABLE_BLOCKS = 0xF9.toByte()
private const val STREAM_INFO_SIZE = 34

/** Where STREAMINFO starts: after the stream marker and its block header. */
private const val STREAM_INFO_AT = 8

/** The byte where STREAMINFO's total samples start, in its low 4 bits. */
private const val TOTAL_SAMPLES_AT = STREAM_INFO_AT + 13

/** Where a frame header's number starts. */
private const val NUMBER_AT = 4

/** The longest frame header: 4 bytes, a 7-byte number, 2 of block size, 2 of rate, the CRC-8. */
private const val MAX_HEADER_SIZE = 16

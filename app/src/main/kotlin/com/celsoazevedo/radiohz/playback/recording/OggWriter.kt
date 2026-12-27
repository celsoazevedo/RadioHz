package com.celsoazevedo.radiohz.playback.recording

import androidx.annotation.OptIn
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.container.OpusUtil
import androidx.media3.container.VorbisUtil
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import kotlin.random.Random

/**
 * Writes one logical Ogg stream (RFC 3533) of the packets captured, as they are: the header
 * packets, each header page written with the first packet, then the audio (docs/playback.md,
 * writing).
 *
 * Audio packets wait for the writer to wake, which writes them in as few pages as Ogg allows (255
 * lacing values each), all but the newest: it waits for the next wake, or for [end], so that the
 * last page, written as the recording stops, holds a packet and carries the end-of-stream flag.
 *
 * Granule positions count the samples of the packets written, from the start of the file, never the
 * station's own: Media3 takes the last page's as the file's length.
 */
@OptIn(UnstableApi::class)
internal sealed class OggWriter : FrameWriter() {
    /** The header packets, page by page. The first page holds the identification header alone. */
    protected abstract val headerPages: List<List<ByteArray>>

    /** How many samples [packet] adds to the granule position, counted in order. */
    protected abstract fun samplesIn(packet: ByteArray): Int

    /** The packet for a frame as captured, or null when there is nothing to write. */
    protected open fun packetOf(frame: ByteArray): ByteArray? = frame

    /** A random serial number, as RFC 3533 asks, so that files can be chained. */
    private val serial = Random.nextInt()

    final override var headerBytes = 0
        private set

    private var sequence = 0
    private val held = ArrayList<ByteArray>()
    private val heldGranules = ArrayList<Long>()
    private val lacing = ByteArray(MAX_SEGMENTS)
    private var segments = 0
    private val body = ByteArrayOutputStream()

    override fun writeFrame(frame: ByteArray, output: OutputStream): Int {
        var written = 0
        if (sequence == 0) {
            for (page in headerPages) written +=
                writePages(page, List(page.size) { 0L }, false, output)
            headerBytes = written
        }
        val packet = packetOf(frame) ?: return written
        samples += samplesIn(packet)
        held += packet
        heldGranules += samples
        return written
    }

    override fun flushFrames(output: OutputStream): Int = writeHeld(held.size - 1, false, output)

    override fun endFrames(output: OutputStream): Int = writeHeld(held.size, true, output)

    /**
     * Writes the first [count] packets held, the last page with the end-of-stream flag if [eos].
     */
    private fun writeHeld(count: Int, eos: Boolean, output: OutputStream): Int {
        if (count <= 0) return 0
        val written =
            writePages(held.subList(0, count), heldGranules.subList(0, count), eos, output)
        held.subList(0, count).clear()
        heldGranules.subList(0, count).clear()
        return written
    }

    /**
     * Writes [packets] in pages of at most 255 lacing values, a packet going on into the next page
     * when it does not fit. Each page's granule position is the one after the last packet that ends
     * on it, or -1 when none does.
     */
    private fun writePages(
        packets: List<ByteArray>,
        granules: List<Long>,
        eos: Boolean,
        output: OutputStream,
    ): Int {
        var written = 0
        var continued = false
        var granule = -1L
        packets.forEachIndexed { i, packet ->
            var at = 0
            while (true) {
                if (segments == MAX_SEGMENTS) {
                    written += writePage(granule, continued, false, output)
                    continued = at > 0
                    granule = -1
                }
                val size = minOf(MAX_SEGMENT, packet.size - at)
                lacing[segments++] = size.toByte()
                body.write(packet, at, size)
                at += size
                if (size < MAX_SEGMENT) break
            }
            granule = granules[i]
        }
        return written + writePage(granule, continued, eos, output)
    }

    private fun writePage(
        granule: Long,
        continued: Boolean,
        eos: Boolean,
        output: OutputStream,
    ): Int {
        val flags =
            (if (continued) FLAG_CONTINUED else 0) or
                (if (sequence == 0) FLAG_FIRST else 0) or
                (if (eos) FLAG_LAST else 0)
        val header = ByteArray(PAGE_HEADER_SIZE + segments)
        CAPTURE_PATTERN.copyInto(header)
        header[5] = flags.toByte()
        putLittleEndian(header, 6, granule, 8)
        putLittleEndian(header, 14, serial.toLong(), 4)
        putLittleEndian(header, 18, sequence.toLong(), 4)
        header[26] = segments.toByte()
        lacing.copyInto(header, PAGE_HEADER_SIZE, 0, segments)
        val bytes = body.toByteArray()
        val crc = Util.crc32(bytes, 0, bytes.size, Util.crc32(header, 0, header.size, 0))
        putLittleEndian(header, CRC_AT, crc.toLong(), 4)
        output.write(header)
        output.write(bytes)
        sequence++
        segments = 0
        body.reset()
        return header.size + bytes.size
    }
}

/**
 * Writes Opus in Ogg (RFC 7845): the station's identification header, as Media3 gives it, then a
 * comment header of the app's own, since Media3 does not keep the station's. The granule position
 * counts the samples of each packet from its TOC byte, at 48 kHz; the first pre-skip samples of
 * them are not played, so the duration leaves them out.
 */
@OptIn(UnstableApi::class)
internal class OpusWriter private constructor(head: ByteArray) : OggWriter() {
    override val format = RecordingFormat.Opus
    override val headerPages = listOf(listOf(head), listOf(OPUS_TAGS))

    private val preSkip = OpusUtil.getPreSkipSamples(head)

    init {
        sampleRate = OpusUtil.SAMPLE_RATE
    }

    override val durationUs: Long
        get() = durationUs((samples - preSkip).coerceAtLeast(0), sampleRate)

    override fun samplesIn(packet: ByteArray): Int =
        (OpusUtil.getPacketDurationUs(packet) * OpusUtil.SAMPLE_RATE / 1_000_000).toInt()

    companion object {
        /**
         * A writer for the Opus identification header [head], as Media3 gives it, or null if it is
         * not one. From MP4, as in HLS, Media3 puts the magic signature in front of the `dOps` box
         * as it is (`BoxParser`, Media3 1.11): version 0, its numbers big-endian. Such a header is
         * written as RFC 7845 has it, version 1 and little-endian, or a player would take its
         * pre-skip of 312 samples for 14,337.
         */
        fun forHeader(head: ByteArray?): OpusWriter? {
            if (head == null || head.size < OPUS_HEAD_SIZE || !head.startsWith(OPUS_HEAD)) {
                return null
            }
            if (head[8].toInt() != 0) return OpusWriter(head)
            val ogg = head.copyOf()
            ogg[8] = 1
            // Pre-skip (2 bytes), input sample rate (4) and output gain (2).
            for ((at, count) in listOf(10 to 2, 12 to 4, 16 to 2)) {
                for (i in 0 until count) ogg[at + i] = head[at + count - 1 - i]
            }
            return OpusWriter(ogg)
        }
    }
}

/**
 * Writes Vorbis in Ogg (Vorbis I specification): the station's identification and setup headers, as
 * Media3 gives them, with a comment header of the app's own between them, since Media3 does not
 * keep the station's. Media3 adds 4 bytes to each packet for Android's decoder, which are taken
 * off. The granule position counts each packet's samples from the block sizes of its mode, from the
 * setup header, as the decoder will (Media3's own count fits the station's stream, not the file: it
 * counts nothing for the first packet after each reconnect, which follows another here).
 */
@OptIn(UnstableApi::class)
internal class VorbisWriter private constructor(identification: ByteArray, setup: ByteArray) :
    OggWriter() {
    override val format = RecordingFormat.Vorbis
    override val headerPages = listOf(listOf(identification), listOf(VORBIS_COMMENT, setup))

    private val id = VorbisUtil.readVorbisIdentificationHeader(ParsableByteArray(identification))
    private val modes = VorbisUtil.readVorbisModes(ParsableByteArray(setup), id.channels)
    private var previousBlockSize = 0
    private var first = true

    init {
        sampleRate = id.sampleRate
    }

    override fun packetOf(frame: ByteArray): ByteArray? =
        if (frame.size > MEDIA3_VORBIS_TAIL) frame.copyOf(frame.size - MEDIA3_VORBIS_TAIL) else null

    override fun samplesIn(packet: ByteArray): Int {
        val blockSize = VorbisUtil.getPacketBlockSize(packet[0], id, modes)
        val count = VorbisUtil.getSampleCountInPacket(blockSize, previousBlockSize, !first)
        previousBlockSize = blockSize
        first = false
        return count
    }

    companion object {
        /**
         * A writer for the identification and setup headers in [config], as Media3 gives them for
         * Vorbis from Ogg and Matroska, or null if they cannot be read.
         */
        fun forHeaders(config: List<ByteArray>): VorbisWriter? =
            if (config.size < 2) {
                null
            } else {
                try {
                    VorbisWriter(config[0], config[1])
                } catch (_: Exception) {
                    // Media3 throws ParserException, and others on headers cut short.
                    null
                }
            }
    }
}

/**
 * Reads the pages of a file that [OpusWriter] or [VorbisWriter] wrote, in [format], up to the first
 * page that is cut short or damaged (a wrong capture pattern, serial number, sequence number or
 * CRC), and keeps those up to the last whole page that ends with an audio packet. Its granule
 * position gives the duration, and it is rewritten with the end-of-stream flag. A file with no
 * whole audio page has no whole frame.
 */
@OptIn(UnstableApi::class)
internal fun wholeOggPages(input: InputStream, format: RecordingFormat): WholeFrames {
    val data = DataInputStream(input)
    val page = ByteArray(PAGE_HEADER_SIZE + MAX_SEGMENTS + MAX_SEGMENTS * MAX_SEGMENT)
    val headerPackets = if (format == RecordingFormat.Opus) 2 else 3
    var offset = 0L
    var packets = 0
    var serial = 0
    var sequence = 0
    var rate = 0
    var preSkip = 0
    var wholeEnd = 0L
    var granule = 0L
    var last: ByteArray? = null
    try {
        while (true) {
            data.readFully(page, 0, PAGE_HEADER_SIZE)
            val pageSerial = littleEndian(page, 14, 4).toInt()
            if (!page.startsWith(CAPTURE_PATTERN) || page[4].toInt() != 0) break
            if (sequence > 0 && pageSerial != serial) break
            if (littleEndian(page, 18, 4).toInt() != sequence) break
            val count = page[26].toInt() and 0xFF
            data.readFully(page, PAGE_HEADER_SIZE, count)
            var size = PAGE_HEADER_SIZE + count
            for (i in 0 until count) size += page[PAGE_HEADER_SIZE + i].toInt() and 0xFF
            data.readFully(page, PAGE_HEADER_SIZE + count, size - PAGE_HEADER_SIZE - count)
            val crc = littleEndian(page, CRC_AT, 4).toInt()
            putLittleEndian(page, CRC_AT, 0, 4)
            if (Util.crc32(page, 0, size, 0) != crc) break
            putLittleEndian(page, CRC_AT, crc.toLong(), 4)
            val bodyAt = PAGE_HEADER_SIZE + count
            if (sequence == 0) {
                serial = pageSerial
                if (format == RecordingFormat.Opus) {
                    preSkip = OpusUtil.getPreSkipSamples(page.copyOfRange(bodyAt, size))
                    rate = OpusUtil.SAMPLE_RATE
                } else {
                    rate = littleEndian(page, bodyAt + 12, 4).toInt()
                }
            }
            for (i in 0 until count) if (page[PAGE_HEADER_SIZE + i].toInt() and 0xFF < 255)
                packets++
            offset += size
            sequence++
            val endsAPacket = count > 0 && page[bodyAt - 1].toInt() and 0xFF < MAX_SEGMENT
            if (endsAPacket && packets > headerPackets) {
                wholeEnd = offset
                granule = littleEndian(page, 6, 8)
                last = page.copyOf(size)
            }
        }
    } catch (_: EOFException) {
        // The last page was cut short.
    }
    val lastPage = last ?: return WholeFrames(0, 0)
    lastPage[5] = (lastPage[5].toInt() or FLAG_LAST).toByte()
    putLittleEndian(lastPage, CRC_AT, 0, 4)
    putLittleEndian(lastPage, CRC_AT, Util.crc32(lastPage, 0, lastPage.size, 0).toLong(), 4)
    val count = lastPage[26].toInt() and 0xFF
    val header = lastPage.copyOf(PAGE_HEADER_SIZE + count)
    val samples = (granule - preSkip).coerceAtLeast(0)
    return WholeFrames(
        wholeEnd,
        durationUs(samples, rate),
        Overwrite(wholeEnd - lastPage.size, header),
    )
}

private fun ByteArray.startsWith(prefix: ByteArray): Boolean =
    size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }

private fun putLittleEndian(bytes: ByteArray, at: Int, value: Long, count: Int) {
    for (i in 0 until count) bytes[at + i] = (value shr (8 * i)).toByte()
}

private fun littleEndian(bytes: ByteArray, at: Int, count: Int): Long {
    var value = 0L
    for (i in count - 1 downTo 0) value = (value shl 8) or (bytes[at + i].toLong() and 0xFF)
    return value
}

/** A comment header's vendor string, with no comments after it. */
private fun commentHeader(magic: ByteArray, framingBit: Boolean): ByteArray {
    val vendor = VENDOR.toByteArray()
    val header = ByteArray(magic.size + 4 + vendor.size + 4 + if (framingBit) 1 else 0)
    magic.copyInto(header)
    putLittleEndian(header, magic.size, vendor.size.toLong(), 4)
    vendor.copyInto(header, magic.size + 4)
    if (framingBit) header[header.size - 1] = 1
    return header
}

private val CAPTURE_PATTERN = "OggS".toByteArray()
/** The magic signatures of Opus's identification and comment headers (RFC 7845). */
internal val OPUS_HEAD = "OpusHead".toByteArray()
internal val OPUS_TAGS_MAGIC = "OpusTags".toByteArray()
private const val VENDOR = "RadioHz"
private val OPUS_TAGS = commentHeader(OPUS_TAGS_MAGIC, framingBit = false)
private val VORBIS_COMMENT = commentHeader(byteArrayOf(3) + "vorbis".toByteArray(), true)

/** An Opus identification header with channel mapping family 0 is 19 bytes (RFC 7845, 5.1). */
internal const val OPUS_HEAD_SIZE = 19

/** Media3 adds each Vorbis packet's sample count, 4 bytes, for Android's decoder. */
private const val MEDIA3_VORBIS_TAIL = 4

private const val PAGE_HEADER_SIZE = 27
private const val CRC_AT = 22
private const val MAX_SEGMENTS = 255
private const val MAX_SEGMENT = 255
private const val FLAG_CONTINUED = 1
private const val FLAG_FIRST = 2
private const val FLAG_LAST = 4

package com.celsoazevedo.radiohz.playback.recording

// Frame parsers written from the standards (ISO/IEC 13818-7 for ADTS, ISO/IEC 11172-3 and 13818-3
// for MPEG audio) without Media3, so that tests check recorded files independently of the library
// that captured them and of the writers that wrote them.

/** One ADTS frame: its header fields, as parsed bit by bit, and its payload. */
internal data class AdtsFrame(
    val id: Int,
    val layer: Int,
    val protectionAbsent: Int,
    val profile: Int,
    val samplingIndex: Int,
    val privateBit: Int,
    val channelConfig: Int,
    val originalCopy: Int,
    val home: Int,
    val copyrightBits: Int,
    val frameLength: Int,
    val bufferFullness: Int,
    val rawDataBlocks: Int,
    val bytes: ByteArray,
) {
    val headerSize: Int
        get() = if (protectionAbsent == 1) 7 else 9

    val payload: ByteArray
        get() = bytes.copyOfRange(headerSize, bytes.size)
}

/** Splits an ADTS stream into frames. Fails on lost sync or a truncated frame. */
internal fun adtsFrames(data: ByteArray): List<AdtsFrame> {
    val frames = mutableListOf<AdtsFrame>()
    var i = 0
    while (i < data.size) {
        fun bits(from: Int, count: Int): Int {
            var value = 0
            for (b in from until from + count) {
                val byte = data[i + b / 8].toInt() and 0xFF
                value = (value shl 1) or ((byte shr (7 - b % 8)) and 1)
            }
            return value
        }
        check(bits(0, 12) == 0xFFF) { "No ADTS sync word at byte $i" }
        val length = bits(30, 13)
        check(length >= 7 && i + length <= data.size) { "Bad ADTS frame length at byte $i" }
        frames +=
            AdtsFrame(
                id = bits(12, 1),
                layer = bits(13, 2),
                protectionAbsent = bits(15, 1),
                profile = bits(16, 2),
                samplingIndex = bits(18, 4),
                privateBit = bits(22, 1),
                channelConfig = bits(23, 3),
                originalCopy = bits(26, 1),
                home = bits(27, 1),
                copyrightBits = bits(28, 2),
                frameLength = length,
                bufferFullness = bits(43, 11),
                rawDataBlocks = bits(54, 2),
                bytes = data.copyOfRange(i, i + length),
            )
        i += length
    }
    return frames
}

/** One MPEG audio Layer III frame and the facts needed to count its duration. */
internal class Mp3Frame(val bytes: ByteArray, val sampleRate: Int, val samples: Int)

/** Splits a stream of MPEG audio Layer III frames. Fails on anything else. */
internal fun mp3Frames(data: ByteArray): List<Mp3Frame> {
    val frames = mutableListOf<Mp3Frame>()
    var i = 0
    while (i < data.size) {
        val b1 = data[i + 1].toInt() and 0xFF
        val b2 = data[i + 2].toInt() and 0xFF
        check(data[i] == 0xFF.toByte() && b1 and 0xE0 == 0xE0) { "No MPEG sync at byte $i" }
        // Version: 3 MPEG-1, 2 MPEG-2, 0 MPEG-2.5. Layer bits 01 mean Layer III.
        val version = (b1 shr 3) and 3
        check((b1 shr 1) and 3 == 1) { "Not Layer III at byte $i" }
        val mpeg1 = version == 3
        val bitrateIndex = b2 shr 4
        val kbps = if (mpeg1) V1_KBPS[bitrateIndex] else V2_KBPS[bitrateIndex]
        val sampleRate =
            intArrayOf(44100, 48000, 32000)[(b2 shr 2) and 3] /
                when (version) {
                    3 -> 1
                    2 -> 2
                    else -> 4
                }
        val padding = (b2 shr 1) and 1
        val samples = if (mpeg1) 1152 else 576
        val length = samples / 8 * kbps * 1000 / sampleRate + padding
        frames += Mp3Frame(data.copyOfRange(i, i + length), sampleRate, samples)
        i += length
    }
    return frames
}

private val V1_KBPS = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320)
private val V2_KBPS = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160)

// Ogg (RFC 3533), Opus (RFC 6716) and FLAC (RFC 9639), also written from the standards without
// Media3 and without the app's writers.

/** One Ogg page, as parsed, with whether its CRC checks. */
internal class OggPage(
    val flags: Int,
    val granule: Long,
    val serial: Int,
    val sequence: Int,
    val lacing: List<Int>,
    val body: ByteArray,
    val crcChecks: Boolean,
    val bytes: ByteArray,
) {
    val continued: Boolean
        get() = flags and 1 != 0

    val first: Boolean
        get() = flags and 2 != 0

    val last: Boolean
        get() = flags and 4 != 0
}

/** Splits an Ogg stream into pages. Fails on a lost capture pattern or a page cut short. */
internal fun oggPages(data: ByteArray): List<OggPage> {
    val pages = mutableListOf<OggPage>()
    var i = 0
    while (i < data.size) {
        check(data.copyOfRange(i, i + 4).decodeToString() == "OggS") { "No OggS at byte $i" }
        val count = data[i + 26].toInt() and 0xFF
        val lacing = (0 until count).map { data[i + 27 + it].toInt() and 0xFF }
        val size = 27 + count + lacing.sum()
        check(i + size <= data.size) { "Page cut short at byte $i" }
        val bytes = data.copyOfRange(i, i + size)
        val zeroed = bytes.copyOf().also { it.fill(0, 22, 26) }
        pages +=
            OggPage(
                flags = bytes[5].toInt() and 0xFF,
                granule = littleEndian(bytes, 6, 8),
                serial = littleEndian(bytes, 14, 4).toInt(),
                sequence = littleEndian(bytes, 18, 4).toInt(),
                lacing = lacing,
                body = bytes.copyOfRange(27 + count, size),
                crcChecks = testOggCrc(zeroed) == littleEndian(bytes, 22, 4),
                bytes = bytes,
            )
        i += size
    }
    return pages
}

/** An Ogg packet and the index of the page it ends on. */
internal class OggPacket(val bytes: ByteArray, val page: Int)

/** The packets of [pages], in order, joined across pages. */
internal fun oggPackets(pages: List<OggPage>): List<OggPacket> {
    val packets = mutableListOf<OggPacket>()
    var packet = ByteArray(0)
    pages.forEachIndexed { index, page ->
        var at = 0
        for (size in page.lacing) {
            packet += page.body.copyOfRange(at, at + size)
            at += size
            if (size < 255) {
                packets += OggPacket(packet, index)
                packet = ByteArray(0)
            }
        }
    }
    return packets
}

/** The samples in an Opus packet at 48 kHz, from its TOC byte (RFC 6716, 3.1 and 3.2). */
internal fun opusSamples(packet: ByteArray): Int {
    val toc = packet[0].toInt() and 0xFF
    val config = toc shr 3
    // Tenths of a millisecond: SILK 10, 20, 40, 60; hybrid 10, 20; CELT 2.5, 5, 10, 20.
    val tenths =
        when {
            config < 12 -> intArrayOf(100, 200, 400, 600)[config % 4]
            config < 16 -> intArrayOf(100, 200)[config % 2]
            else -> intArrayOf(25, 50, 100, 200)[config % 4]
        }
    val frames =
        when (toc and 3) {
            0 -> 1
            1,
            2 -> 2
            else -> packet[1].toInt() and 0x3F
        }
    return frames * tenths * 48 / 10
}

/** One FLAC frame, as parsed: the header fields the tests read, and its bytes. */
internal class FlacFrame(
    val bytes: ByteArray,
    val variable: Boolean,
    val number: Long,
    val numberLength: Int,
    /** The header's length, its CRC-8 included. */
    val headerLength: Int,
    val blockSize: Int,
    val crc16Checks: Boolean,
) {
    /**
     * The frame without its number, its two CRCs and its blocking strategy, which renumbering
     * changes.
     */
    val withoutNumber: ByteArray
        get() =
            bytes.copyOfRange(0, 4).also { it[1] = (it[1].toInt() and 0xFE).toByte() } +
                bytes.copyOfRange(4 + numberLength, headerLength - 1) +
                bytes.copyOfRange(headerLength, bytes.size - 2)
}

/** Where the frames of a native FLAC stream start, after its stream marker and metadata. */
internal fun flacFramesStart(data: ByteArray): Int {
    check(data.copyOf(4).decodeToString() == "fLaC") { "No FLAC stream marker" }
    var i = 4
    while (true) {
        val last = data[i].toInt() and 0x80 != 0
        i += 4 + bigEndian(data, i + 1, 3).toInt()
        if (last) return i
    }
}

/**
 * Splits FLAC frames from [from], each numbered one after the last (by frame, or by sample for
 * variable blocks). A frame ends where the next frame's header, with its CRC-8 and the next number,
 * starts, or at the end. Fails on lost sync.
 */
internal fun flacFrames(data: ByteArray, from: Int = 0): List<FlacFrame> {
    val frames = mutableListOf<FlacFrame>()
    var i = from
    while (i < data.size) {
        val header = checkNotNull(flacHeaderAt(data, i)) { "No FLAC frame header at byte $i" }
        val next = if (header.variable) header.number + header.blockSize else header.number + 1
        var end = i + header.headerLength + 1
        while (end < data.size && flacHeaderAt(data, end)?.number != next) end++
        val bytes = data.copyOfRange(i, end)
        val stored = bigEndian(bytes, bytes.size - 2, 2).toInt()
        frames +=
            FlacFrame(
                bytes,
                header.variable,
                header.number,
                header.numberLength,
                header.headerLength,
                header.blockSize,
                testFlacCrc16(bytes, bytes.size - 2) == stored,
            )
        i = end
    }
    return frames
}

/**
 * This frame with [number] in place of its own, with [variable] blocks, and its CRCs made again.
 */
internal fun FlacFrame.renumbered(number: Long, variable: Boolean): ByteArray {
    val coded =
        if (number < 0x80) {
            byteArrayOf(number.toByte())
        } else {
            // n bytes carry 5n + 1 bits.
            val length = (2..7).first { number < 1L shl (5 * it + 1) }
            ByteArray(length) { k ->
                val bits = (number shr (6 * (length - 1 - k))).toInt()
                if (k == 0) ((0xFF00 shr length) or bits).toByte()
                else (0x80 or (bits and 0x3F)).toByte()
            }
        }
    val start = bytes.copyOfRange(0, 4).also { it[1] = (0xF8 or if (variable) 1 else 0).toByte() }
    val header = start + coded + bytes.copyOfRange(4 + numberLength, headerLength - 1)
    val frame =
        header + testFlacCrc8(header).toByte() + bytes.copyOfRange(headerLength, bytes.size - 2)
    val crc = testFlacCrc16(frame, frame.size)
    return frame + byteArrayOf((crc shr 8).toByte(), crc.toByte())
}

private class FlacHeader(
    val variable: Boolean,
    val number: Long,
    val numberLength: Int,
    val headerLength: Int,
    val blockSize: Int,
)

private fun flacHeaderAt(data: ByteArray, i: Int): FlacHeader? {
    if (i + 6 > data.size) return null
    fun at(k: Int) = data[i + k].toInt() and 0xFF
    if (at(0) != 0xFF || at(1) shr 1 != 0x7C) return null
    val blockCode = at(2) shr 4
    val rateCode = at(2) and 0xF
    val ones = Integer.numberOfLeadingZeros(at(4).inv() and 0xFF) - 24
    if (ones == 1 || ones > 7 || blockCode == 0) return null
    val numberLength = if (ones == 0) 1 else ones
    var number = (if (ones == 0) at(4) else at(4) and (0x7F shr ones)).toLong()
    var length = 4 + numberLength
    val blockBytes = if (blockCode == 6) 1 else if (blockCode == 7) 2 else 0
    val rateBytes = if (rateCode == 12) 1 else if (rateCode == 13 || rateCode == 14) 2 else 0
    if (i + length + blockBytes + rateBytes >= data.size) return null
    for (k in 5 until length) {
        if (at(k) shr 6 != 2) return null
        number = number shl 6 or (at(k) and 0x3F).toLong()
    }
    val blockSize =
        when (blockCode) {
            1 -> 192
            in 2..5 -> 576 * (1 shl (blockCode - 2))
            6 -> at(length) + 1
            7 -> (at(length) shl 8 or at(length + 1)) + 1
            else -> 256 * (1 shl (blockCode - 8))
        }
    length += blockBytes + rateBytes
    if (testFlacCrc8(data.copyOfRange(i, i + length)) != at(length)) return null
    return FlacHeader(at(1) and 1 == 1, number, numberLength, length + 1, blockSize)
}

/** The Ogg CRC, bit by bit: polynomial 0x04C11DB7, from 0, no reflection. */
private fun testOggCrc(bytes: ByteArray): Long {
    var crc = 0L
    for (b in bytes) {
        crc = crc xor ((b.toLong() and 0xFF) shl 24)
        repeat(8) {
            crc = if (crc and 0x80000000L != 0L) (crc shl 1) xor 0x04C11DB7L else crc shl 1
        }
        crc = crc and 0xFFFFFFFFL
    }
    return crc
}

/** The FLAC header CRC-8, bit by bit: polynomial 0x07, from 0. */
internal fun testFlacCrc8(bytes: ByteArray): Int {
    var crc = 0
    for (b in bytes) {
        crc = crc xor (b.toInt() and 0xFF)
        repeat(8) { crc = if (crc and 0x80 != 0) (crc shl 1) xor 0x07 else crc shl 1 }
        crc = crc and 0xFF
    }
    return crc
}

/** The FLAC frame CRC-16 of the first [length] bytes, bit by bit: polynomial 0x8005, from 0. */
internal fun testFlacCrc16(bytes: ByteArray, length: Int): Int {
    var crc = 0
    for (k in 0 until length) {
        crc = crc xor ((bytes[k].toInt() and 0xFF) shl 8)
        repeat(8) { crc = if (crc and 0x8000 != 0) (crc shl 1) xor 0x8005 else crc shl 1 }
        crc = crc and 0xFFFF
    }
    return crc
}

internal fun littleEndian(bytes: ByteArray, at: Int, count: Int): Long =
    (count - 1 downTo 0).fold(0L) { value, k -> value shl 8 or (bytes[at + k].toLong() and 0xFF) }

internal fun bigEndian(bytes: ByteArray, at: Int, count: Int): Long =
    (0 until count).fold(0L) { value, k -> value shl 8 or (bytes[at + k].toLong() and 0xFF) }

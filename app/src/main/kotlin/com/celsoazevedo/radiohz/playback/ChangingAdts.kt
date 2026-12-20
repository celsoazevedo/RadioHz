package com.celsoazevedo.radiohz.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.AacUtil
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ForwardingExtractor
import androidx.media3.extractor.ForwardingExtractorInput
import androidx.media3.extractor.ForwardingExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.TrackOutput

/**
 * Media3's ADTS extractor, whose audio track gives a new format where the stream changes its
 * sampling frequency or channels within one connection, as when an advert is spliced in
 * (docs/playback.md, formats) ([ChangingAdtsTrack]). Media3 builds the track's one format from the
 * first frame's header, and times every frame by that frame's rate (`AdtsReader.parseAdtsHeader`,
 * Media3 1.11).
 *
 * Media3's reader takes each frame's header off and writes its audio to the track from the bytes it
 * last read, into one array (`AdtsExtractor.read`, `AdtsReader.readSample`): the header is in that
 * array just before the audio, or, cut across two reads, partly at the end of the read before. So
 * the extractor's input keeps where in the stream each read began and the last bytes of the read
 * before ([Reads]).
 */
@OptIn(UnstableApi::class)
internal class ChangingAdtsExtractor(adts: Extractor) : ForwardingExtractor(adts) {
    private val reads = Reads()
    private var track: ChangingAdtsTrack? = null

    override fun init(output: ExtractorOutput) =
        super.init(
            object : ForwardingExtractorOutput(output) {
                override fun track(id: Int, type: Int): TrackOutput {
                    val track = super.track(id, type)
                    if (type != C.TRACK_TYPE_AUDIO) return track
                    return ChangingAdtsTrack(track, reads).also {
                        this@ChangingAdtsExtractor.track = it
                    }
                }
            },
        )

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int =
        super.read(reads.of(input), seekPosition)

    override fun seek(position: Long, timeUs: Long) {
        reads.seek()
        track?.seek()
        super.seek(position, timeUs)
    }
}

/**
 * What the extractor read last: the [array] it read into, from [offset], [size] bytes, which began
 * at [position] in the stream; and the [MAX_HEADER] bytes of the stream before them, or fewer at
 * its start ([before]).
 */
@OptIn(UnstableApi::class)
private class Reads {
    var array: ByteArray? = null
        private set

    var offset = 0
        private set

    private var size = 0

    var position = 0L
        private set

    private val before = ByteArray(MAX_HEADER)
    private var beforeSize = 0

    /** [input], noting each read. */
    fun of(input: ExtractorInput): ExtractorInput =
        object : ForwardingExtractorInput(input) {
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                // The last read's bytes are still where it put them.
                keepTail()
                val at = position
                val read = super.read(buffer, offset, length)
                if (read > 0) {
                    array = buffer
                    this@Reads.offset = offset
                    size = read
                    this@Reads.position = at
                }
                return read
            }
        }

    /** The stream is read again from another position. */
    fun seek() {
        array = null
        size = 0
        beforeSize = 0
    }

    /**
     * The byte [index] in [array], which may be before [offset], in the bytes before it, or null if
     * the stream held none there.
     */
    fun byteAt(index: Int): Int? {
        val array = array ?: return null
        if (index >= offset) return array[index].toInt() and 0xFF
        val back = offset - index
        return if (back <= beforeSize) before[beforeSize - back].toInt() and 0xFF else null
    }

    /** Moves the last bytes of the last read into [before]. */
    private fun keepTail() {
        val last = array ?: return
        val kept = minOf(size, MAX_HEADER)
        val old = minOf(beforeSize, MAX_HEADER - kept)
        System.arraycopy(before, beforeSize - old, before, 0, old)
        System.arraycopy(last, offset + size - kept, before, old, kept)
        beforeSize = old + kept
    }
}

/**
 * The ADTS extractor's audio [track], which gives a new format at the first frame whose header
 * names another sampling frequency or channel configuration than the format in use, as Media3 would
 * have built it from that header (`AdtsReader.parseAdtsHeader`, which takes every profile for
 * AAC-LC), so the audio renderer sets its decoder up again (`MediaCodecInfo.canReuseCodec`), and
 * the recorder sees the change. The frames of a format whose rate is not the first's are timed at
 * their own rate, on from the frame before.
 *
 * A damaged header is no change. Media3 takes a header for a frame wherever it finds a sync word
 * after the frame before, checking neither its fields nor its CRC once it has found the first frame
 * (`AdtsReader.findNextSample`), so after a frame whose length is wrong it may take bytes of audio
 * for one. So only a header that starts where the frame before it ends, by that frame's length, and
 * names a sampling frequency in ADTS's table and a channel configuration of 1 to 7, changes the
 * format.
 */
@OptIn(UnstableApi::class)
private class ChangingAdtsTrack(private val track: TrackOutput, private val reads: Reads) :
    TrackOutput by track {
    /** The format given last, Media3's or a new one. */
    private var format: Format? = null

    /** How long Media3 takes each frame to be, from the first format's rate. */
    private var media3FrameUs = 0L

    /** How far the frames are moved from Media3's times. */
    private var shiftUs = 0L

    /** Whether the next data written starts a frame. */
    private var frameStarts = true

    /**
     * Where in the stream the next frame's header starts if the last frame's length is right, or
     * null when the last frame's header was not found.
     */
    private var nextHeader: Long? = null

    fun seek() {
        frameStarts = true
        nextHeader = null
        shiftUs = 0
    }

    // A default method of the Java interface, which delegation leaves out.
    override fun durationUs(durationUs: Long) = track.durationUs(durationUs)

    override fun format(format: Format) {
        // Media3 gives one, from the first frame's header.
        this.format = format
        media3FrameUs = frameUs(format)
        track.format(format)
    }

    override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
        if (frameStarts) {
            frameStarts = false
            frameStarts(data)
        }
        track.sampleData(data, length, sampleDataPart)
    }

    override fun sampleMetadata(
        timeUs: Long,
        flags: Int,
        size: Int,
        offset: Int,
        cryptoData: TrackOutput.CryptoData?,
    ) {
        track.sampleMetadata(timeUs + shiftUs, flags, size, offset, cryptoData)
        format?.let { shiftUs += frameUs(it) - media3FrameUs }
        frameStarts = true
    }

    /** A frame's audio starts at [data]'s position: reads its header, before it. */
    private fun frameStarts(data: ParsableByteArray) {
        val header = if (data.data === reads.array) header(data.position) else null
        if (header == null) {
            nextHeader = null
            return
        }
        val start = reads.position + (data.position - reads.offset) - header.size
        val follows = start == nextHeader
        nextHeader = start + header.frameLength
        val current = format ?: return
        if (!follows || !header.valid) return
        val config = AacUtil.buildAudioSpecificConfig(AAC_LC, header.samplingIndex, header.channels)
        if (config.contentEquals(current.initializationData.firstOrNull())) return
        val aac = AacUtil.parseAudioSpecificConfig(config)
        val next =
            current
                .buildUpon()
                .setCodecs(aac.codecs)
                .setSampleRate(aac.sampleRateHz)
                .setChannelCount(aac.channelCount)
                .setInitializationData(listOf(config))
                .build()
        format = next
        track.format(next)
    }

    /**
     * The header that ends at [end] in the reads' array, without a CRC (7 bytes) or with one (9),
     * or null if neither is there.
     */
    private fun header(end: Int): Header? {
        for (size in intArrayOf(HEADER, MAX_HEADER)) {
            val bytes = IntArray(HEADER)
            for (i in bytes.indices) bytes[i] = reads.byteAt(end - size + i) ?: return null
            val sync = bytes[0] == 0xFF && bytes[1] and 0xF6 == 0xF0
            // Protection absent: no CRC.
            val crc = bytes[1] and 1 == 0
            if (sync && crc == (size == MAX_HEADER)) return Header(bytes, size)
        }
        return null
    }

    /** An ADTS header's fields, from its first 7 [bytes]; [size] with its CRC. */
    private class Header(bytes: IntArray, val size: Int) {
        val samplingIndex = (bytes[2] shr 2) and 0xF
        val channels = ((bytes[2] and 1) shl 2) or (bytes[3] shr 6)
        val frameLength = ((bytes[3] and 3) shl 11) or (bytes[4] shl 3) or (bytes[5] shr 5)
        val valid = samplingIndex < SAMPLING_RATES && channels in 1..7
    }

    /** How long Media3 takes a frame of [format] to be (`AdtsReader.parseAdtsHeader`). */
    private fun frameUs(format: Format): Long = C.MICROS_PER_SECOND * 1024 / format.sampleRate
}

/** An ADTS header without a CRC, and with one. */
private const val HEADER = 7
private const val MAX_HEADER = 9

/** The sampling frequencies ADTS's table holds. */
private const val SAMPLING_RATES = 13

/** AAC-LC's audio object type, which Media3 gives every ADTS stream. */
private const val AAC_LC = 2

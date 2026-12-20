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
import androidx.media3.extractor.ForwardingExtractorInput
import androidx.media3.extractor.ForwardingExtractorOutput
import androidx.media3.extractor.ForwardingTrackOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.ts.AdtsExtractor
import com.celsoazevedo.radiohz.playback.recording.AdtsHeader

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
 *
 * Each seek, as a station's stream is loaded again from the start, reads on with a new Media3
 * extractor, which reads the stream as a new one, its first frame's format from that frame's own
 * header. Media3's own would go on with the format it gave last, and would take only frames at the
 * first rate it ever read (`AdtsReader.seek` keeps `firstFrameSampleRateIndex`), so a stream loaded
 * again in another format would give no audio until that rate came back. Media3's factory, as
 * [StationExtractors] makes it, gives its ADTS extractor no flags, as here.
 */
@OptIn(UnstableApi::class)
internal class ChangingAdtsExtractor : Extractor {
    private var adts: Extractor = AdtsExtractor()
    private val reads = Reads()
    private var output: ExtractorOutput? = null

    override fun sniff(input: ExtractorInput): Boolean = adts.sniff(input)

    override fun init(output: ExtractorOutput) {
        this.output = output
        adts.init(changing(output))
    }

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int =
        adts.read(reads.of(input), seekPosition)

    override fun seek(position: Long, timeUs: Long) {
        reads.seek()
        adts.release()
        // Its tracks have the same IDs, so they write to the same sample queues.
        adts = AdtsExtractor().apply { init(changing(checkNotNull(output))) }
        adts.seek(position, timeUs)
    }

    override fun release() = adts.release()

    override fun getUnderlyingImplementation(): Extractor = adts.underlyingImplementation

    /**
     * [output], with the extractor's audio track in it a [ChangingAdtsTrack], told of each ID3 tag
     * its reader puts on its metadata track, which it makes after the audio track
     * (`AdtsReader.createTracks`).
     */
    private fun changing(output: ExtractorOutput) =
        object : ForwardingExtractorOutput(output) {
            private var audio: ChangingAdtsTrack? = null

            override fun track(id: Int, type: Int): TrackOutput {
                val track = super.track(id, type)
                return when (type) {
                    C.TRACK_TYPE_AUDIO -> ChangingAdtsTrack(track, reads).also { audio = it }
                    C.TRACK_TYPE_METADATA -> audio?.tags(track) ?: track
                    else -> track
                }
            }
        }
}

/**
 * What the extractor read last: the [array] it read into, from [offset], [size] bytes, which began
 * at [position] in the stream; and the [AdtsHeader.SIZE_WITH_CRC] bytes of the stream before them,
 * or fewer at its start ([before]).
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

    private val before = ByteArray(AdtsHeader.SIZE_WITH_CRC)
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
        val kept = minOf(size, AdtsHeader.SIZE_WITH_CRC)
        val old = minOf(beforeSize, AdtsHeader.SIZE_WITH_CRC - kept)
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
 * for one. So only a header that starts where the frame before it ends, by that frame's length, or
 * where ID3 tags that start there end, and names a sampling frequency in ADTS's table and a channel
 * configuration of 1 to 7, changes the format. Media3's reader skips such a tag by the size in its
 * header and 10 bytes for the header, without a footer (`AdtsReader.parseId3Header`), and puts it
 * on its metadata track as one sample of that size ([tags]).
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
     * Where in the stream the next frame's header starts if the last frame's length is right and
     * nothing but whole ID3 tags follows it, or null when the last frame's header was not found.
     */
    private var nextHeader: Long? = null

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

    /**
     * The reader's metadata [track], where it puts each ID3 tag it skips, whole, as one sample: a
     * frame's header right after tags that start where the frame before ends follows it.
     */
    fun tags(track: TrackOutput): TrackOutput =
        object : ForwardingTrackOutput(track) {
            override fun sampleMetadata(
                timeUs: Long,
                flags: Int,
                size: Int,
                offset: Int,
                cryptoData: TrackOutput.CryptoData?,
            ) {
                super.sampleMetadata(timeUs, flags, size, offset, cryptoData)
                nextHeader = nextHeader?.plus(size)
            }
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
        val config =
            AacUtil.buildAudioSpecificConfig(AAC_LC, header.samplingIndex, header.channelConfig)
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
    private fun header(end: Int): AdtsHeader? {
        for (size in intArrayOf(AdtsHeader.SIZE, AdtsHeader.SIZE_WITH_CRC)) {
            val bytes = IntArray(AdtsHeader.SIZE)
            for (i in bytes.indices) bytes[i] = reads.byteAt(end - size + i) ?: return null
            val header = AdtsHeader(bytes::get)
            if (header.sync && header.size == size) return header
        }
        return null
    }

    /** How long Media3 takes a frame of [format] to be (`AdtsReader.parseAdtsHeader`). */
    private fun frameUs(format: Format): Long = C.MICROS_PER_SECOND * 1024 / format.sampleRate
}

/** AAC-LC's audio object type, which Media3 gives every ADTS stream. */
private const val AAC_LC = 2

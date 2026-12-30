package com.celsoazevedo.radiohz.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.ParserException
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.container.OpusUtil
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.FlacFrameReader
import androidx.media3.extractor.ForwardingExtractorInput
import androidx.media3.extractor.ForwardingExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.ogg.OggExtractor
import com.celsoazevedo.radiohz.playback.recording.OPUS_HEAD
import com.celsoazevedo.radiohz.playback.recording.OPUS_HEAD_SIZE
import com.celsoazevedo.radiohz.playback.recording.OPUS_TAGS_MAGIC
import com.celsoazevedo.radiohz.playback.recording.STREAM_INFO_AT
import com.celsoazevedo.radiohz.playback.recording.clearSongFields
import com.celsoazevedo.radiohz.playback.recording.durationUs
import com.celsoazevedo.radiohz.playback.recording.sameStream

/**
 * Media3's Ogg extractor, for a chained stream: one logical stream after another, each with its own
 * headers, as Icecast stations send at each song (docs/playback.md, formats). Media3 reads headers
 * only at the start, and all that follows as audio behind them (`StreamReader`, Media3 1.11), so
 * each logical stream is read by an extractor of its own: the input of the one before ends at the
 * page that begins the next ([Pages]). They all write to one track, which goes on from one to the
 * next ([ChainedTrack]).
 *
 * Each seek, as a station's stream is loaded again from the start, reads on with a new extractor,
 * since the stream may begin with other headers than before.
 */
@OptIn(UnstableApi::class)
internal class ChainedOggExtractor : Extractor {
    private var ogg = OggExtractor()
    private var pages: Pages? = null

    /** Where the page that begins the stream being read is. */
    private var start = 0L

    private lateinit var output: ExtractorOutput
    private lateinit var track: ChainedTrack

    override fun sniff(input: ExtractorInput): Boolean = ogg.sniff(input)

    override fun init(output: ExtractorOutput) {
        this.output = output
        ogg.init(
            object : ForwardingExtractorOutput(output) {
                override fun track(id: Int, type: Int): TrackOutput =
                    ChainedTrack(super.track(id, type)).also { track = it }

                // Given here, as the first stream may end within its headers; and a seek table in a
                // FLAC stream is that stream's alone.
                override fun endTracks() {
                    super.endTracks()
                    super.seekMap(SeekMap.Unseekable(C.TIME_UNSET))
                }

                override fun seekMap(seekMap: SeekMap) = Unit
            },
        )
    }

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
        val pages = pages?.takeIf { it.input === input } ?: Pages(input).also { pages = it }
        pages.start = start
        val result = ogg.read(pages, seekPosition)
        val next = pages.takeNext() ?: return result
        start = input.position
        track.nextStream()
        // The player has the track, and that it is the only one, from the first extractor.
        next.init(
            object : ExtractorOutput {
                override fun track(id: Int, type: Int): TrackOutput = track

                override fun endTracks() = Unit

                override fun seekMap(seekMap: SeekMap) = Unit
            },
        )
        ogg = next
        return Extractor.RESULT_CONTINUE
    }

    override fun seek(position: Long, timeUs: Long) {
        pages = null
        start = position
        // Its track has the same ID, so it writes to the same sample queue.
        ogg = OggExtractor()
        init(output)
    }

    override fun release() = Unit

    override fun getUnderlyingImplementation(): Extractor = ogg
}

/**
 * What an Ogg extractor reads of [input]: one logical stream. At each page Media3 peeks its fixed
 * header, whole, where the page starts (`OggPageHeader.populate`); where that says that the page
 * begins a logical stream, other than the one being read, of a codec Media3 plays, the input ends
 * for the extractor reading it, and the next one ([takeNext]) reads on from the page.
 *
 * A server that cuts a page short, or the join of a connection opened again underneath, may hide
 * such a page in what Media3 takes for the rest of the one before. The headers after it are then
 * packets like any other to Media3: its Vorbis and FLAC readers leave them out, and [ChainedTrack]
 * those of Opus.
 */
@OptIn(UnstableApi::class)
private class Pages(val input: ExtractorInput) : ForwardingExtractorInput(input) {
    /** Where the page that begins the stream being read is. */
    var start = 0L

    private var next: OggExtractor? = null

    /** The extractor for the stream that begins at the input's position, once that is reached. */
    fun takeNext(): OggExtractor? = next.also { next = null }

    // With a length, Media3 looks for the last page, for the duration and to seek by, as if the
    // file were one stream. No station's stream can be sought (docs/playback.md, capture).
    override fun getLength(): Long = C.LENGTH_UNSET.toLong()

    override fun peekFully(
        target: ByteArray,
        offset: Int,
        length: Int,
        allowEndOfInput: Boolean,
    ): Boolean {
        val peeked = super.peekFully(target, offset, length, allowEndOfInput)
        if (
            !peeked ||
                length != PAGE_HEADER_SIZE ||
                target[offset + PAGE_FLAGS_AT].toInt() and BEGINS_STREAM == 0 ||
                position == start
        ) {
            return peeked
        }
        resetPeekPosition()
        val ogg = OggExtractor()
        if (ogg.sniff(input)) next = ogg
        resetPeekPosition()
        if (next == null) advancePeekPosition(length)
        return next == null
    }
}

/**
 * The audio [track] the extractors of a chain write to in turn. The packets of each stream are
 * timed on from the end of the one before, whose last packet's duration is read as Media3 counts
 * it. Its format is given only where it is not the one in use ([sameStream]), so the player's
 * decoder and a recording go on from song to song where a station's encoder keeps its setup, and
 * get a new format, with the new stream's headers as codec configuration, where it changes.
 *
 * An Opus header that comes as a packet of audio ([Pages]) is left out, since Android's decoder
 * fails on it. No audio packet starts as a header does: it would last over 120 ms (RFC 7845).
 */
@OptIn(UnstableApi::class)
private class ChainedTrack(private val track: TrackOutput) : TrackOutput by track {
    private var format: Format? = null

    /** Where the stream being read starts, and where the last packet ends, in the track's time. */
    private var startUs = 0L
    private var endUs = 0L

    /** How long the packet being written lasts, and whether it is an Opus header, left out. */
    private var packetUs = 0L
    private var header = false

    /** The packets that follow are of the next stream of the chain. */
    fun nextStream() {
        startUs = endUs
    }

    // A default method of the Java interface, which delegation leaves out.
    override fun durationUs(durationUs: Long) = track.durationUs(durationUs)

    override fun format(format: Format) {
        val next =
            if (format.sampleMimeType == MimeTypes.AUDIO_FLAC) withoutSongFields(format) else format
        this.format?.let {
            if (
                next.sampleMimeType == MimeTypes.AUDIO_OPUS &&
                    next.initializationData[0].size < OPUS_HEAD_SIZE
            ) {
                throw ParserException.createForMalformedContainer("Short OpusHead", null)
            }
            if (sameStream(it, next)) return
        }
        this.format = next
        track.format(next)
    }

    // Media3 writes each packet whole, with one call (`StreamReader.readPayload`).
    override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
        packetUs = format?.let { packetUs(data, length, it) } ?: 0
        header =
            format?.sampleMimeType == MimeTypes.AUDIO_OPUS &&
                (data.startsWith(OPUS_HEAD, length) || data.startsWith(OPUS_TAGS_MAGIC, length))
        if (header) data.skipBytes(length) else track.sampleData(data, length, sampleDataPart)
    }

    override fun sampleMetadata(
        timeUs: Long,
        flags: Int,
        size: Int,
        offset: Int,
        cryptoData: TrackOutput.CryptoData?,
    ) {
        if (header) {
            // Media3 counts a header's time as if it were audio.
            startUs -= packetUs
            return
        }
        val atUs = startUs + timeUs
        track.sampleMetadata(atUs, flags, size, offset, cryptoData)
        endUs = atUs + packetUs
    }

    /**
     * How long the packet of [length] bytes that [data] holds, in [format], lasts. This runs for
     * each packet, and allocates nothing.
     */
    private fun packetUs(data: ParsableByteArray, length: Int, format: Format): Long {
        val at = data.position
        val samples =
            when (format.sampleMimeType) {
                MimeTypes.AUDIO_OPUS -> return OpusUtil.getPacketDurationUs(data.data)
                // Media3 puts each packet's sample count after it, for Android's decoder.
                MimeTypes.AUDIO_VORBIS -> {
                    data.position = at + length - Int.SIZE_BYTES
                    data.readLittleEndianInt()
                }
                // As `FlacReader.getFlacFrameBlockSize`: a size written out follows the number.
                else -> {
                    val key = (data.data[at + 2].toInt() and 0xFF) shr 4
                    if (key == 6 || key == 7) {
                        data.skipBytes(FLAC_NUMBER_AT)
                        val _ = data.readUtf8EncodedLong()
                    }
                    FlacFrameReader.readFrameBlockSizeSamplesFromKey(data, key)
                }
            }
        data.position = at
        return durationUs(samples.coerceAtLeast(0).toLong(), format.sampleRate)
    }
}

/**
 * [format], of FLAC, without what its STREAMINFO says of one song alone: its frame sizes, length
 * and MD5 signature. Songs that differ in those alone are one stream to a decoder, and Android 10's
 * gives nothing after the length it is told.
 */
@OptIn(UnstableApi::class)
private fun withoutSongFields(format: Format): Format {
    val config = format.initializationData.single().copyOf()
    clearSongFields(config, STREAM_INFO_AT)
    return format
        .buildUpon()
        .setInitializationData(listOf(config))
        .setMaxInputSize(Format.NO_VALUE)
        .build()
}

/** Whether the [length] bytes of the packet at [data]'s position start with [magic]. */
@OptIn(UnstableApi::class)
private fun ParsableByteArray.startsWith(magic: ByteArray, length: Int): Boolean {
    if (length < magic.size) return false
    for (i in magic.indices) if (data[position + i] != magic[i]) return false
    return true
}

/** Where a FLAC frame's header holds the frame's number (RFC 9639, 9.1). */
private const val FLAC_NUMBER_AT = 4

/**
 * An Ogg page's fixed header (RFC 3533, 6), and in it the flags and the one that says it begins.
 */
private const val PAGE_HEADER_SIZE = 27
private const val PAGE_FLAGS_AT = 5
private const val BEGINS_STREAM = 2

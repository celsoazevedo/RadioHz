package com.celsoazevedo.radiohz.playback

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.ParserException
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.container.OpusUtil
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.ForwardingExtractor
import androidx.media3.extractor.ForwardingExtractorOutput
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.ogg.OggExtractor
import androidx.media3.extractor.ts.AdtsExtractor
import com.celsoazevedo.radiohz.playback.recording.OPUS_HEAD
import com.celsoazevedo.radiohz.playback.recording.OPUS_HEAD_SIZE
import com.celsoazevedo.radiohz.playback.recording.OPUS_TAGS_MAGIC

/**
 * Media3's own extractors for a station's progressive stream, with its Ogg extractor wrapped so
 * that a chained Ogg Opus stream plays, and its ADTS extractor so that an AAC stream that changes
 * its format within one connection does ([ChangingAdtsExtractor]) (docs/playback.md, formats).
 */
@OptIn(UnstableApi::class)
internal class StationExtractors : ExtractorsFactory {
    private val media3 = DefaultExtractorsFactory()

    override fun createExtractors(): Array<Extractor> = media3.createExtractors().chained()

    // Media3 orders its extractors by the response's type and the address.
    override fun createExtractors(
        uri: Uri,
        responseHeaders: Map<String, List<String>>,
    ): Array<Extractor> = media3.createExtractors(uri, responseHeaders).chained()

    // Media3 makes a new array each time.
    private fun Array<Extractor>.chained(): Array<Extractor> = apply {
        forEachIndexed { i, extractor ->
            if (extractor is OggExtractor) this[i] = ChainedOggExtractor(extractor)
            if (extractor is AdtsExtractor) this[i] = ChangingAdtsExtractor(extractor)
        }
    }
}

/**
 * Media3's Ogg extractor, whose audio track leaves out the headers of each chained Opus stream
 * after the first ([ChainedOpusTrack]). Media3 reads headers only at the start; after them it hands
 * every packet on as audio, and its Opus reader times each one from its first two bytes as if it
 * were audio, never telling a header from it (`StreamReader.readPayload`,
 * `OpusReader.preparePayload`, Media3 1.11). Its Vorbis and FLAC readers do tell their headers from
 * audio, and leave them out.
 */
@OptIn(UnstableApi::class)
private class ChainedOggExtractor(ogg: OggExtractor) : ForwardingExtractor(ogg) {
    private var track: ChainedOpusTrack? = null

    override fun init(output: ExtractorOutput) =
        super.init(
            object : ForwardingExtractorOutput(output) {
                override fun track(id: Int, type: Int): TrackOutput =
                    ChainedOpusTrack(super.track(id, type)).also { track = it }
            },
        )

    override fun seek(position: Long, timeUs: Long) {
        track?.seek()
        super.seek(position, timeUs)
    }
}

/**
 * The Ogg extractor's audio [track], from which, in Opus, every identification header (`OpusHead`)
 * and comment header (`OpusTags`) that reaches it is left out: those of each chained stream after
 * the first, since Media3 reads the first stream's itself. An audio packet cannot start as a header
 * does: it would last over 120 ms (RFC 7845).
 *
 * An identification header gives the track the format Media3 would have built from it
 * (`OpusReader.readHeaders`): the same format, when the header is the same, which changes nothing;
 * otherwise a format with the new header as codec configuration, so the audio renderer sets its
 * decoder up again before the next stream's audio (`MediaCodecInfo.canReuseCodec`).
 *
 * Media3 counts the time of each header as if it were audio, 960 ms for each, so the audio after
 * them is moved back to follow on from the stream before, as it is played. Media3's Ogg reader
 * writes each packet whole, with one call to [sampleData] and then one to [sampleMetadata]
 * (`StreamReader.readPayload`).
 */
@OptIn(UnstableApi::class)
private class ChainedOpusTrack(private val track: TrackOutput) : TrackOutput by track {
    private var format: Format? = null

    /** Whether the packet being written is a header, which is left out. */
    private var header = false

    /** Where the audio after the headers left out goes on, or [C.TIME_UNSET] if none were. */
    private var resumeUs = C.TIME_UNSET

    /** How far back the audio is moved: the time Media3 counted for the headers left out. */
    private var shiftUs = 0L

    /** Media3 reads the stream again from a position, its times from the pages found there. */
    fun seek() {
        header = false
        resumeUs = C.TIME_UNSET
        shiftUs = 0
    }

    // A default method of the Java interface, which delegation leaves out.
    override fun durationUs(durationUs: Long) = track.durationUs(durationUs)

    override fun format(format: Format) {
        this.format = format
        track.format(format)
    }

    override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
        val head = data.startsWith(OPUS_HEAD, length)
        header =
            format?.sampleMimeType == MimeTypes.AUDIO_OPUS &&
                (head || data.startsWith(OPUS_TAGS_MAGIC, length))
        when {
            !header -> track.sampleData(data, length, sampleDataPart)
            head -> newHead(ByteArray(length).also { data.readBytes(it, 0, length) })
            else -> data.skipBytes(length)
        }
    }

    override fun sampleMetadata(
        timeUs: Long,
        flags: Int,
        size: Int,
        offset: Int,
        cryptoData: TrackOutput.CryptoData?,
    ) {
        if (header) {
            header = false
            if (resumeUs == C.TIME_UNSET) resumeUs = timeUs - shiftUs
            return
        }
        if (resumeUs != C.TIME_UNSET) {
            shiftUs = timeUs - resumeUs
            resumeUs = C.TIME_UNSET
        }
        track.sampleMetadata(timeUs - shiftUs, flags, size, offset, cryptoData)
    }

    private fun newHead(head: ByteArray) {
        if (head.size < OPUS_HEAD_SIZE) {
            throw ParserException.createForMalformedContainer("Short OpusHead", null)
        }
        format(
            checkNotNull(format)
                .buildUpon()
                .setChannelCount(OpusUtil.getChannelCount(head))
                .setInitializationData(OpusUtil.buildInitializationData(head))
                .build(),
        )
    }
}

/** Whether the [length] bytes of the packet at [data]'s position start with [magic]. */
@OptIn(UnstableApi::class)
private fun ParsableByteArray.startsWith(magic: ByteArray, length: Int): Boolean =
    length >= magic.size && magic.indices.all { data[position + it] == magic[it] }

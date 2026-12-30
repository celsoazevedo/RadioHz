package com.celsoazevedo.radiohz.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ForwardingExtractor
import androidx.media3.extractor.ForwardingExtractorOutput
import androidx.media3.extractor.MpegAudioUtil
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mp3.Mp3Extractor
import com.celsoazevedo.radiohz.playback.recording.MP3_HEADER_SIZE
import com.celsoazevedo.radiohz.playback.recording.durationUs
import com.celsoazevedo.radiohz.playback.recording.mp3HeaderData

/**
 * Media3's MP3 extractor, [mp3], whose audio track gives a new format where the stream changes its
 * sample rate within one connection, as when an advert is spliced in (docs/playback.md, formats)
 * ([ChangingMp3Track]).
 */
@OptIn(UnstableApi::class)
internal class ChangingMp3Extractor(mp3: Mp3Extractor) : ForwardingExtractor(mp3) {
    private var track: ChangingMp3Track? = null

    override fun init(output: ExtractorOutput) =
        super.init(
            object : ForwardingExtractorOutput(output) {
                override fun track(id: Int, type: Int): TrackOutput =
                    ChangingMp3Track(super.track(id, type)).also { track = it }
            },
        )

    override fun seek(position: Long, timeUs: Long) {
        track?.seek()
        super.seek(position, timeUs)
    }
}

/**
 * The MP3 extractor's audio [track], which gives a new format at the first frame whose header names
 * another sample rate or layer than the format in use, so the audio renderer sets its decoder up
 * again, and the recorder sees the change. Media3 gives one format, from the first frame. It takes
 * a frame of another rate only once four headers in a row name it (`Mp3Extractor.synchronize`,
 * Media3 1.11), so a damaged header is no change; and from then on it times every sample since the
 * start at the new rate (`Mp3Extractor.computeTimeUs`), so its clock jumps, and the frames of the
 * new format are moved to follow the one before.
 *
 * Mono to stereo and back is no change: a decoder follows it from the frames, and a file that holds
 * both plays.
 *
 * This runs for each frame of most stations: until a rate changes it reads the frame's header and
 * passes on what Media3 gives, and allocates nothing.
 */
@OptIn(UnstableApi::class)
private class ChangingMp3Track(private val track: TrackOutput) : TrackOutput by track {
    /** The format given last, Media3's or a new one. */
    private var format: Format? = null

    private val bytes = ByteArray(MP3_HEADER_SIZE)
    private val header = MpegAudioUtil.Header()

    /** The header of the last frame, or 0, and where that frame starts, or [C.TIME_UNSET]. */
    private var last = 0
    private var lastUs = C.TIME_UNSET

    /** Whether the next data written starts a frame. */
    private var frameStarts = true

    /** Where the frame being written starts, or [C.TIME_UNSET] where Media3's time holds. */
    private var resumeUs = C.TIME_UNSET

    /** How far the frames are moved from Media3's times. */
    private var shiftUs = 0L

    /** Media3 reads the stream again from a position, and times it from there. */
    fun seek() {
        lastUs = C.TIME_UNSET
        frameStarts = true
        resumeUs = C.TIME_UNSET
        shiftUs = 0
    }

    // A default method of the Java interface, which delegation leaves out.
    override fun durationUs(durationUs: Long) = track.durationUs(durationUs)

    override fun format(format: Format) {
        this.format = format
        track.format(format)
    }

    override fun sampleData(
        input: DataReader,
        length: Int,
        allowEndOfInput: Boolean,
        sampleDataPart: Int,
    ): Int {
        if (frameStarts) {
            frameStarts = false
            // The extractor writes each frame from its own input (`Mp3Extractor.readSample`).
            frameStarts(input as ExtractorInput)
        }
        return track.sampleData(input, length, allowEndOfInput, sampleDataPart)
    }

    override fun sampleMetadata(
        timeUs: Long,
        flags: Int,
        size: Int,
        offset: Int,
        cryptoData: TrackOutput.CryptoData?,
    ) {
        if (resumeUs != C.TIME_UNSET) {
            shiftUs = resumeUs - timeUs
            resumeUs = C.TIME_UNSET
        }
        lastUs = timeUs + shiftUs
        track.sampleMetadata(lastUs, flags, size, offset, cryptoData)
        frameStarts = true
    }

    /** A frame starts at [input]'s position: compares its header, which Media3 has just peeked. */
    private fun frameStarts(input: ExtractorInput) {
        input.resetPeekPosition()
        input.peekFully(bytes, 0, bytes.size)
        input.resetPeekPosition()
        val data = mp3HeaderData(bytes)
        val before = last
        last = data
        if ((data xor before) and STREAM_FIELDS == 0) return
        val current = format ?: return
        header.setForHeaderData(data)
        if (header.sampleRate == current.sampleRate && header.mimeType == current.sampleMimeType) {
            return
        }
        val next =
            current
                .buildUpon()
                .setSampleMimeType(header.mimeType)
                .setSampleRate(header.sampleRate)
                .setChannelCount(header.channels)
                // The bitrate where Media3 gave one, from the first frame.
                .setAverageBitrate(
                    if (current.averageBitrate > 0) header.bitrate else current.averageBitrate,
                )
                // The first frames' encoder delay and padding are not this one's.
                .setEncoderDelay(0)
                .setEncoderPadding(0)
                .build()
        if (lastUs != C.TIME_UNSET) {
            header.setForHeaderData(before)
            resumeUs = lastUs + durationUs(header.samplesPerFrame.toLong(), header.sampleRate)
        }
        format = next
        track.format(next)
    }
}

/**
 * The fields of an MPEG audio header that name the version, the layer and the sample rate: those
 * Media3 has match from one frame to the next (`Mp3Extractor.MPEG_AUDIO_HEADER_MASK`).
 */
private const val STREAM_FIELDS = 0x001E0C00

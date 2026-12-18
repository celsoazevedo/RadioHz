package com.celsoazevedo.radiohz.playback.recording

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.storedFormat
import com.celsoazevedo.radiohz.playback.fixture
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * docs/playback.md, formats and index: the MP3 and ADTS writers, checked bit by bit against the
 * standards and byte for byte against source files that were MP3 or ADTS to begin with; the exact
 * duration from the frame count; and reading back the whole frames of a file a crash cut short.
 */
class FrameWriterTest {
    /** Formats: the ADTS header names MPEG-4, has no CRC, and gives each field. */
    @Test
    fun adtsHeaderFieldsAreWrittenBitByBit() {
        val out = ByteArrayOutputStream()
        AdtsWriter(AdtsConfig(objectType = 2, samplingIndex = 4, channelConfig = 2))
            .write(ByteArray(100), out)
        // 0xFFF sync, ID 0, layer 00, no CRC; profile 01 (LC), index 0100, private 0, channels
        // 010; four zero bits; length 107; fullness 0x7FF; one raw data block (00).
        assertEquals("fff150800d7ffc", out.toByteArray().copyOf(7).toHexString())

        val frame = adtsFrames(out.toByteArray()).single()
        assertEquals(0, frame.id)
        assertEquals(0, frame.layer)
        assertEquals(1, frame.protectionAbsent)
        assertEquals("Object type minus 1", 1, frame.profile)
        assertEquals(4, frame.samplingIndex)
        assertEquals(2, frame.channelConfig)
        assertEquals(107, frame.frameLength)
        assertEquals(0x7FF, frame.bufferFullness)
        assertEquals(0, frame.rawDataBlocks)
    }

    @Test
    fun adtsChannelConfigurationSpansTheByteBoundary() {
        val out = ByteArrayOutputStream()
        AdtsWriter(AdtsConfig(objectType = 2, samplingIndex = 3, channelConfig = 7))
            .write(ByteArray(0), out)
        assertEquals("fff14dc000fffc", out.toByteArray().toHexString())
        assertEquals(7, adtsFrames(out.toByteArray()).single().channelConfig)
    }

    @Test
    fun adtsFrameLengthUsesAllThirteenBits() {
        val out = ByteArrayOutputStream()
        val writer = AdtsWriter(AdtsConfig(2, 4, 2))
        writer.write(ByteArray(8191 - 7), out)
        assertEquals(8191, adtsFrames(out.toByteArray()).single().frameLength)
        assertThrows(IllegalArgumentException::class.java) {
            writer.write(ByteArray(8191 - 6), out)
        }
    }

    @Test
    fun adtsRoundTripsAacLcByteForByte() {
        assertAdtsRoundTrip("lc.aac")
        assertAdtsRoundTrip("lc64.aac")
    }

    /** Formats: AAC+ (HE-AAC v1 and v2) is written as its AAC-LC core. */
    @Test
    fun adtsRoundTripsImplicitHeAacByteForByte() {
        assertAdtsRoundTrip("he.aac")
        assertAdtsRoundTrip("hev2.aac")
    }

    /** Index: AAC is frames times 1,024 over the core rate, which for HE-AAC is half the output. */
    @Test
    fun adtsDurationCountsCoreSamples() {
        val source = adtsFrames(fixture("he.aac"))
        val writer = AdtsWriter(AdtsConfig(2, 7, 2))
        source.forEach { writer.write(it.payload, ByteArrayOutputStream()) }
        // 47 frames of 1024 samples at the 22.05 kHz core rate: the same as 2048 samples at the
        // 44.1 kHz output rate. Counting 1024 at 44.1 kHz would halve it.
        assertEquals(47L, writer.frameCount)
        assertEquals(47L * 1024 * 1_000_000 / 22050, writer.durationUs)
    }

    /** Formats: MP3 is saved as the frames are received. */
    @Test
    fun mp3RoundTripsByteForByte() {
        for (name in listOf("mp3-44k.mp3", "mp3-22k.mp3")) {
            val source = fixture(name)
            val out = ByteArrayOutputStream()
            val writer = Mp3Writer()
            mp3Frames(source).forEach { writer.write(it.bytes, out) }
            assertArrayEquals(name, source, out.toByteArray())
            assertEquals(source.size.toLong(), writer.bytesWritten)
        }
    }

    /** Index: MP3 is frames times 1,152 (MPEG-1) or 576 (MPEG-2 and 2.5) over the header's rate. */
    @Test
    fun mp3DurationCountsSamplesPerFrame() {
        val mpeg1 = writeMp3("mp3-44k.mp3")
        assertEquals(78L, mpeg1.frameCount)
        assertEquals(78L * 1152 * 1_000_000 / 44100, mpeg1.durationUs)
        val mpeg2 = writeMp3("mp3-22k.mp3")
        assertEquals(79L, mpeg2.frameCount)
        assertEquals(79L * 576 * 1_000_000 / 22050, mpeg2.durationUs)
    }

    @Test
    fun mp3WriterRefusesWhatIsNotAFrame() {
        val writer = Mp3Writer()
        val out = ByteArrayOutputStream()
        assertThrows(IllegalArgumentException::class.java) { writer.write(ByteArray(100), out) }
        assertThrows(IllegalArgumentException::class.java) {
            writer.write(byteArrayOf(-1, -5), out)
        }
    }

    @Test
    fun mp3WriterRefusesASampleRateChange() {
        val writer = Mp3Writer()
        val out = ByteArrayOutputStream()
        writer.write(mp3Frames(fixture("mp3-44k.mp3")).first().bytes, out)
        assertThrows(IllegalArgumentException::class.java) {
            writer.write(mp3Frames(fixture("mp3-22k.mp3")).first().bytes, out)
        }
    }

    /** Formats: the MIME type and the extension always match: audio/mpeg .mp3, audio/aac .aac. */
    @Test
    fun theWriterIsChosenByTheFormatThePlayerReports() {
        val mp3 = FrameWriter.forFormat(format(MimeTypes.AUDIO_MPEG))
        assertTrue(mp3 is Mp3Writer)
        assertEquals("audio/mpeg" to "mp3", mp3!!.format.mimeType to storedFormat(mp3.format))

        val aac = FrameWriter.forFormat(format(MimeTypes.AUDIO_AAC, "2b920800"))
        assertTrue(aac is AdtsWriter)
        assertEquals("Not Media3's audio/mp4a-latm", "audio/aac", aac!!.format.mimeType)
        assertEquals("aac", storedFormat(aac.format))
        val out = ByteArrayOutputStream()
        aac.write(ByteArray(1), out)
        assertEquals(7, adtsFrames(out.toByteArray()).single().samplingIndex)
    }

    /**
     * Formats: everything else cannot be recorded for now: AAC that ADTS cannot describe, xHE-AAC,
     * and MPEG Layer II; nor Opus, Vorbis and FLAC without their headers.
     */
    @Test
    fun formatsThatCannotBeRecordedGetNoWriter() {
        assertNull(FrameWriter.forFormat(format(MimeTypes.AUDIO_AAC)))
        assertNull(FrameWriter.forFormat(format(MimeTypes.AUDIO_AAC, "f94840")))
        for (mime in
            listOf(
                MimeTypes.AUDIO_VORBIS,
                MimeTypes.AUDIO_OPUS,
                MimeTypes.AUDIO_FLAC,
                MimeTypes.AUDIO_MPEG_L2,
            )) {
            assertNull(mime, FrameWriter.forFormat(format(mime)))
        }
    }

    /** Recovery: a file cut in the middle of a frame keeps every whole frame before it. */
    @Test
    fun wholeFramesStopBeforeAFrameCutShort() {
        val aac = fixture("lc.aac")
        val aacEnds = adtsEnds(aac)
        val cutAac = wholeFrames(aac.copyOf(aac.size - 5).inputStream(), RecordingFormat.Aac)
        assertEquals(aacEnds[aacEnds.size - 2], cutAac.bytes)
        assertEquals((aacEnds.size - 1) * 1024 * 1_000_000L / 44_100, cutAac.durationUs)

        val mp3 = fixture("mp3-44k.mp3")
        val mp3Ends = mp3Ends(mp3)
        val cutMp3 =
            wholeFrames(mp3.copyOf(mp3Ends[9].toInt() + 3).inputStream(), RecordingFormat.Mp3)
        assertEquals("A header cut short too", mp3Ends[9], cutMp3.bytes)
        assertEquals(10 * 1152 * 1_000_000L / 44_100, cutMp3.durationUs)
    }

    /** Recovery: the duration read back is the one the writers count. */
    @Test
    fun wholeFramesOfAWholeFileAreAllOfIt() {
        val aac = wholeFrames(fixture("he.aac").inputStream(), RecordingFormat.Aac)
        assertEquals(fixture("he.aac").size.toLong(), aac.bytes)
        assertEquals(47L * 1024 * 1_000_000 / 22050, aac.durationUs)
        val mp3 = wholeFrames(fixture("mp3-22k.mp3").inputStream(), RecordingFormat.Mp3)
        assertEquals(fixture("mp3-22k.mp3").size.toLong(), mp3.bytes)
        assertEquals(79L * 576 * 1_000_000 / 22050, mp3.durationUs)
    }

    /**
     * Recovery: a frame at another sample rate than the first is taken as damage, since a recording
     * keeps one rate, so the frames before it are all that is kept.
     */
    @Test
    fun wholeFramesStopAtAnotherSampleRate() {
        val only44k = "44.1 kHz frames, not the 22.05 kHz after them"
        val lc = fixture("lc.aac")
        val aac = wholeFrames((lc + fixture("he.aac")).inputStream(), RecordingFormat.Aac)
        assertEquals(only44k, lc.size.toLong(), aac.bytes)
        assertEquals(adtsFrames(lc).size * 1024 * 1_000_000L / 44_100, aac.durationUs)

        val mp3 = fixture("mp3-44k.mp3")
        val mixed = wholeFrames((mp3 + fixture("mp3-22k.mp3")).inputStream(), RecordingFormat.Mp3)
        assertEquals(only44k, mp3.size.toLong(), mixed.bytes)
        assertEquals(78L * 1152 * 1_000_000 / 44_100, mixed.durationUs)
    }

    @Test
    fun wholeFramesStopAtDamage() {
        val source = fixture("lc.aac")
        val ends = adtsEnds(source)
        val damaged = source.copyOf().also { it[ends[2].toInt()] = 0 }
        assertEquals(ends[2], wholeFrames(damaged.inputStream(), RecordingFormat.Aac).bytes)
        assertEquals(0L, wholeFrames(ByteArray(3).inputStream(), RecordingFormat.Mp3).bytes)
        assertEquals(0L, wholeFrames(ByteArray(0).inputStream(), RecordingFormat.Aac).durationUs)
    }

    private fun adtsEnds(data: ByteArray): List<Long> =
        adtsFrames(data).runningFold(0L) { end, frame -> end + frame.frameLength }.drop(1)

    private fun mp3Ends(data: ByteArray): List<Long> =
        mp3Frames(data).runningFold(0L) { end, frame -> end + frame.bytes.size }.drop(1)

    private fun assertAdtsRoundTrip(name: String) {
        val source = fixture(name)
        val frames = adtsFrames(source)
        val first = frames.first()
        val out = ByteArrayOutputStream()
        val writer =
            AdtsWriter(AdtsConfig(first.profile + 1, first.samplingIndex, first.channelConfig))
        frames.forEach { writer.write(it.payload, out) }
        assertArrayEquals(name, source, out.toByteArray())
        assertEquals(frames.size.toLong(), writer.frameCount)
        assertEquals(source.size.toLong(), writer.bytesWritten)
    }

    private fun writeMp3(name: String): FrameWriter =
        Mp3Writer().also { writer ->
            val out = ByteArrayOutputStream()
            mp3Frames(fixture(name)).forEach { writer.write(it.bytes, out) }
        }

    private fun format(mime: String, config: String? = null): Format =
        Format.Builder()
            .setSampleMimeType(mime)
            .setInitializationData(listOfNotNull(config?.hexToByteArray()))
            .build()
}

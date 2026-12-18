package com.celsoazevedo.radiohz.playback.recording

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.storedFormat
import com.celsoazevedo.radiohz.playback.fixture
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, formats, writing, index and recovery: the Ogg writer for Opus and Vorbis,
 * checked page by page against RFC 3533 and packet by packet against source files encoded by
 * FFmpeg, with parsers that use neither Media3 nor the writer; and reading back the whole pages of
 * a file a crash cut short. Media3's header readers need Android, so it runs on Robolectric.
 */
@RunWith(AndroidJUnit4::class)
class OggWriterTest {
    private val opus = oggPackets(oggPages(fixture("opus.ogg")))
    private val vorbisPages = oggPages(fixture("vorbis.ogg"))
    private val vorbis = oggPackets(vorbisPages)

    /** Formats: Opus is saved packet for packet, behind the station's identification header. */
    @Test
    fun opusPacketsAreWrittenAsTheyAre() {
        val out = ByteArrayOutputStream()
        val writer = opusWriter()
        val audio = opus.drop(2).map { it.bytes }
        audio.forEachIndexed { i, packet ->
            writer.write(packet, out)
            if (i % 50 == 49) writer.flush(out)
        }
        assertNull("Ogg has no header to write over", writer.end(out))

        val pages = oggPages(out.toByteArray())
        assertWellFormed(pages)
        val packets = oggPackets(pages)
        assertArrayEquals("The station's OpusHead", opus[0].bytes, packets[0].bytes)
        assertEquals("Alone on the first page", 0, packets[0].page)
        assertEquals("OpusTags", packets[1].bytes.copyOf(8).decodeToString())
        assertEquals("Alone on the second page", 1, packets[1].page)
        assertEquals(2, packets[2].page)
        assertEquals(audio.size, packets.size - 2)
        audio.indices.forEach { assertArrayEquals(audio[it], packets[it + 2].bytes) }
        assertEquals(out.size().toLong(), writer.bytesWritten)
        assertEquals(audio.size.toLong(), writer.frameCount)
    }

    /**
     * Writing and index: each page's granule position counts the samples from the TOC bytes of
     * every packet that ends on it, from the start of the file; the duration leaves out the
     * pre-skip.
     */
    @Test
    fun opusGranulesCountSamplesFromTheStartOfTheFile() {
        val out = ByteArrayOutputStream()
        val writer = opusWriter()
        // A recording started part-way through: its granules start again from 0.
        val audio = opus.drop(2 + 30).map { it.bytes }
        audio.forEachIndexed { i, packet ->
            writer.write(packet, out)
            if (i % 7 == 6) writer.flush(out)
        }
        writer.end(out)

        val pages = oggPages(out.toByteArray())
        val packets = oggPackets(pages)
        var samples = 0L
        val expected = LongArray(pages.size) { -1 }
        packets.drop(2).forEach {
            samples += opusSamples(it.bytes)
            expected[it.page] = samples
        }
        assertEquals(listOf(0L, 0L), pages.take(2).map { it.granule })
        assertEquals(expected.drop(2), pages.drop(2).map { it.granule })
        val preSkip = littleEndian(opus[0].bytes, 10, 2)
        assertEquals((samples - preSkip) * 1_000_000 / 48_000, writer.durationUs)
    }

    /** The granules agree with FFmpeg's, page for page, for pages that end where its pages end. */
    @Test
    fun opusGranulesAgreeWithTheEncoders() {
        val source = oggPages(fixture("opus.ogg"))
        val pages = writeAlignedWith(opusWriter(), source, opus)
        // FFmpeg's last page is trimmed to the samples it was given; the file's is every sample.
        assertEquals(source.dropLast(1).map { it.granule }, pages.dropLast(1).map { it.granule })
    }

    /**
     * Writing: what the writer wakes to find is written, all but the newest packet, which waits so
     * that the last page, written at Stop, has a packet and the end-of-stream flag.
     */
    @Test
    fun theNewestPacketWaitsForTheLastPage() {
        val out = ByteArrayOutputStream()
        val writer = opusWriter()
        opus.drop(2).take(3).forEach { writer.write(it.bytes, out) }
        writer.flush(out)

        val flushed = oggPages(out.toByteArray())
        assertEquals("Two header pages and one of audio", 3, flushed.size)
        assertEquals(2, oggPackets(flushed).count { it.page == 2 })
        assertFalse(flushed.last().last)

        writer.flush(out)
        assertEquals("Nothing more to write until Stop", 3, oggPages(out.toByteArray()).size)

        writer.end(out)
        val ended = oggPages(out.toByteArray())
        assertEquals(4, ended.size)
        assertTrue(ended.last().last)
        assertArrayEquals(opus[4].bytes, oggPackets(ended).last().bytes)
    }

    /** A packet over the 255 lacing values of a page goes on into the next, marked continued. */
    @Test
    fun aLongPacketGoesOnIntoTheNextPage() {
        val out = ByteArrayOutputStream()
        val writer = opusWriter()
        // A TOC byte for one 20 ms CELT frame, then padding to over a page.
        val long = ByteArray(255 * 300) { if (it == 0) 0xFC.toByte() else 7 }
        val short = opus[2].bytes
        listOf(short, long, short).forEach { writer.write(it, out) }
        writer.end(out)

        val pages = oggPages(out.toByteArray())
        assertWellFormed(pages)
        val audio = pages.drop(2)
        assertEquals(2, audio.size)
        assertEquals(255, audio[0].lacing.size)
        assertTrue(audio[1].continued)
        assertEquals(
            "The first page ends only the short packet",
            opusSamples(short).toLong(),
            audio[0].granule,
        )
        assertEquals(
            listOf(short, long, short).map { it.toList() },
            oggPackets(pages).drop(2).map { it.bytes.toList() },
        )
    }

    /**
     * Formats: Vorbis is saved packet for packet without the 4 bytes Media3 adds, between the
     * station's identification and setup headers, with a comment header of the app's own.
     */
    @Test
    fun vorbisPacketsAreWrittenWithoutWhatMedia3Adds() {
        val out = ByteArrayOutputStream()
        val writer = vorbisWriter()
        val audio = vorbis.drop(3).map { it.bytes }
        audio.forEach { writer.write(it + byteArrayOf(1, 2, 3, 4), out) }
        writer.end(out)

        val pages = oggPages(out.toByteArray())
        assertWellFormed(pages)
        val packets = oggPackets(pages)
        assertArrayEquals(vorbis[0].bytes, packets[0].bytes)
        assertEquals(0, packets[0].page)
        val comment = packets[1].bytes
        assertEquals("\u0003vorbis", comment.copyOf(7).decodeToString())
        assertEquals(7, littleEndian(comment, 7, 4).toInt())
        assertEquals("RadioHz", comment.copyOfRange(11, 18).decodeToString())
        assertEquals("No comments", 0L, littleEndian(comment, 18, 4))
        assertEquals("The framing bit", 1, comment.last().toInt())
        assertArrayEquals(vorbis[2].bytes, packets[2].bytes)
        assertTrue("Audio starts a page", packets[3].page > packets[2].page)
        audio.indices.forEach { assertArrayEquals(audio[it], packets[it + 3].bytes) }
    }

    /**
     * Index: Vorbis counts each packet's samples from its block sizes, as the decoder will, which
     * gives FFmpeg's granules page for page; the first packet of a file decodes to nothing.
     */
    @Test
    fun vorbisGranulesAgreeWithTheEncoders() {
        val writer = vorbisWriter()
        val pages = writeAlignedWith(writer, vorbisPages, vorbis, tail = 4)
        assertEquals(
            vorbisPages.dropLast(1).map { it.granule },
            pages.dropLast(1).map { it.granule },
        )
        assertEquals(pages.last().granule * 1_000_000 / 44_100, writer.durationUs)
    }

    /**
     * Formats: from MP4, Media3 gives the `dOps` box behind the magic signature, version 0 and
     * big-endian; the file gets the identification header RFC 7845 describes.
     */
    @Test
    fun anOpusHeaderFromMp4IsWrittenAsOggHasIt() {
        val head = opus[0].bytes
        val fromMp4 =
            head.copyOf().also {
                it[8] = 0
                for ((at, count) in listOf(10 to 2, 12 to 4, 16 to 2)) {
                    for (i in 0 until count) it[at + i] = head[at + count - 1 - i]
                }
            }
        val out = ByteArrayOutputStream()
        val writer = checkNotNull(FrameWriter.forFormat(opusFormat(fromMp4)))
        writer.write(opus[2].bytes, out)
        writer.end(out)

        assertArrayEquals(head, oggPackets(oggPages(out.toByteArray()))[0].bytes)
        val preSkip = littleEndian(head, 10, 2)
        assertEquals(312L, preSkip)
        assertEquals((opusSamples(opus[2].bytes) - preSkip) * 1_000_000 / 48_000, writer.durationUs)
    }

    /**
     * Recovery: a file cut in the middle of a page keeps every whole page before it, and its last
     * page gets the end-of-stream flag, with its CRC made again.
     */
    @Test
    fun wholePagesStopBeforeAPageCutShort() {
        val file = writeOpus(flushEvery = 10)
        val pages = oggPages(file)
        val cut = file.copyOf(file.size - 5)

        val whole = wholeOggPages(cut.inputStream(), RecordingFormat.Opus)
        val kept = pages.dropLast(1)
        assertEquals(kept.sumOf { it.bytes.size }.toLong(), whole.bytes)
        val preSkip = littleEndian(opus[0].bytes, 10, 2)
        assertEquals((kept.last().granule - preSkip) * 1_000_000 / 48_000, whole.durationUs)

        val repaired = oggPages(repair(cut, whole))
        assertWellFormed(repaired)
        assertEquals(kept.size, repaired.size)
        assertArrayEquals(kept.last().body, repaired.last().body)
    }

    /** Recovery: a whole file, as Stop leaves it, is left as it is. */
    @Test
    fun aWholeFileIsLeftAsItIs() {
        val file = writeOpus(flushEvery = 10)
        val whole = wholeOggPages(file.inputStream(), RecordingFormat.Opus)
        assertEquals(file.size.toLong(), whole.bytes)
        assertArrayEquals(file, repair(file, whole))
    }

    @Test
    fun wholePagesStopAtDamage() {
        val file = writeOpus(flushEvery = 10)
        val pages = oggPages(file)
        val fourth = pages.take(4).sumOf { it.bytes.size }
        val damaged = file.copyOf().also { it[fourth - 1] = (it[fourth - 1] + 1).toByte() }

        val whole = wholeOggPages(damaged.inputStream(), RecordingFormat.Opus)

        assertEquals(
            "Up to the third page",
            pages.take(3).sumOf { it.bytes.size }.toLong(),
            whole.bytes,
        )
    }

    /** Recovery: headers alone are no whole frame. */
    @Test
    fun headersAloneAreNothing() {
        val file = writeOpus(flushEvery = 10)
        val headers = oggPages(file).take(2).sumOf { it.bytes.size }
        assertEquals(
            0L,
            wholeOggPages(file.copyOf(headers).inputStream(), RecordingFormat.Opus).bytes,
        )
        assertEquals(0L, wholeOggPages(ByteArray(0).inputStream(), RecordingFormat.Opus).bytes)
    }

    /**
     * Recovery: Vorbis's duration is its last granule over the rate in the identification header.
     */
    @Test
    fun vorbisDurationIsTheLastGranuleOverTheRate() {
        val out = ByteArrayOutputStream()
        val writer = vorbisWriter()
        vorbis.drop(3).forEach { writer.write(it.bytes + ByteArray(4), out) }
        writer.end(out)
        val file = out.toByteArray()

        val whole = wholeOggPages(file.inputStream(), RecordingFormat.Vorbis)

        assertEquals(file.size.toLong(), whole.bytes)
        assertEquals(writer.durationUs, whole.durationUs)
        assertEquals(oggPages(file).last().granule * 1_000_000 / 44_100, whole.durationUs)
    }

    /**
     * Formats: Opus is saved as `.opus` and Vorbis as `.ogg`, both `audio/ogg`, and FLAC as
     * `.flac`, `audio/flac`.
     */
    @Test
    fun oggAndFlacGetTheirOwnMimeTypesAndExtensions() {
        val flac = fixture("flac.flac").copyOf(42)
        val writers =
            listOf(
                    opusFormat(opus[0].bytes),
                    Format.Builder()
                        .setSampleMimeType(MimeTypes.AUDIO_VORBIS)
                        .setInitializationData(listOf(vorbis[0].bytes, vorbis[2].bytes))
                        .build(),
                    Format.Builder()
                        .setSampleMimeType(MimeTypes.AUDIO_FLAC)
                        .setInitializationData(listOf(flac))
                        .build(),
                )
                .map { checkNotNull(FrameWriter.forFormat(it)) }

        assertEquals(
            listOf("audio/ogg" to "opus", "audio/ogg" to "ogg", "audio/flac" to "flac"),
            writers.map { it.format.mimeType to storedFormat(it.format) },
        )
    }

    /** Formats: a Vorbis or Opus format whose headers cannot be read gets no writer. */
    @Test
    fun headersThatCannotBeReadGetNoWriter() {
        assertNull(FrameWriter.forFormat(opusFormat(ByteArray(19))))
        assertNull(FrameWriter.forFormat(opusFormat(opus[0].bytes.copyOf(12))))
        val vorbisFormat = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_VORBIS)
        assertNull(
            FrameWriter.forFormat(
                vorbisFormat.setInitializationData(listOf(vorbis[0].bytes)).build(),
            ),
        )
        assertNull(
            FrameWriter.forFormat(
                vorbisFormat.setInitializationData(listOf(vorbis[0].bytes, ByteArray(40))).build(),
            ),
        )
    }

    private fun opusFormat(head: ByteArray): Format =
        Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_OPUS)
            .setInitializationData(listOf(head, ByteArray(8), ByteArray(8)))
            .build()

    private fun opusWriter(): FrameWriter =
        checkNotNull(FrameWriter.forFormat(opusFormat(opus[0].bytes))).also {
            assertTrue(it is OpusWriter)
        }

    private fun vorbisWriter(): FrameWriter =
        checkNotNull(
                FrameWriter.forFormat(
                    Format.Builder()
                        .setSampleMimeType(MimeTypes.AUDIO_VORBIS)
                        .setInitializationData(listOf(vorbis[0].bytes, vorbis[2].bytes))
                        .build(),
                ),
            )
            .also { assertTrue(it is VorbisWriter) }

    private fun writeOpus(flushEvery: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val writer = opusWriter()
        opus.drop(2).forEachIndexed { i, packet ->
            writer.write(packet.bytes, out)
            if (i % flushEvery == flushEvery - 1) writer.flush(out)
        }
        writer.end(out)
        return out.toByteArray()
    }

    /**
     * Writes the audio [packets] of [source] with [writer], waking it so that its audio pages end
     * where the source's do, with [tail] bytes added to each packet, as Media3 adds to Vorbis.
     */
    private fun writeAlignedWith(
        writer: FrameWriter,
        source: List<OggPage>,
        packets: List<OggPacket>,
        tail: Int = 0,
    ): List<OggPage> {
        val out = ByteArrayOutputStream()
        val audio = packets.filter { it.page >= 2 }
        audio.forEachIndexed { i, packet ->
            writer.write(packet.bytes + ByteArray(tail), out)
            // The newest packet waits, so the writer wakes one packet after a page ends.
            if (i > 0 && audio[i - 1].page != packet.page) writer.flush(out)
        }
        writer.end(out)
        val pages = oggPages(out.toByteArray())
        assertEquals(source.size, pages.size)
        return pages
    }

    /** One logical stream: CRCs, sequence numbers, one serial, first and last flags, lacing. */
    private fun assertWellFormed(pages: List<OggPage>) {
        assertTrue(pages.all { it.crcChecks })
        assertEquals(pages.indices.toList(), pages.map { it.sequence })
        assertEquals(1, pages.map { it.serial }.distinct().size)
        assertEquals(listOf(true) + List(pages.size - 1) { false }, pages.map { it.first })
        assertEquals(List(pages.size - 1) { false } + true, pages.map { it.last })
        assertTrue(pages.all { it.lacing.size <= 255 })
        assertEquals(
            "Continued where the page before ends inside a packet",
            pages.dropLast(1).map { it.lacing.last() == 255 },
            pages.drop(1).map { it.continued },
        )
    }

    /** The file cut to [whole] and written over as recovery does. */
    private fun repair(file: ByteArray, whole: WholeFrames): ByteArray {
        val repaired = file.copyOf(whole.bytes.toInt())
        val overwrite = checkNotNull(whole.overwrite)
        overwrite.bytes.copyInto(repaired, overwrite.position.toInt())
        return repaired
    }
}

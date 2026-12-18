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
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * docs/playback.md, formats, index and recovery: the FLAC writer, checked against RFC 9639 and
 * frame by frame against a file encoded by FFmpeg, with a parser that uses neither Media3 nor the
 * writer: frames numbered by sample from 0 with their CRCs made again, STREAMINFO's total samples
 * and block sizes written at the end, and reading back the whole frames of a file a crash cut
 * short.
 */
class FlacWriterTest {
    private val source = fixture("flac.flac")
    private val sourceFrames = flacFrames(source, flacFramesStart(source))

    /** Media3's configuration: the stream marker, then STREAMINFO with the last-block flag. */
    private val config = source.copyOf(42).also { it[4] = 0x80.toByte() }

    /** The fixture: fixed blocks of 1,024 samples, numbered from 0, 88,200 samples in all. */
    @Test
    fun theFixtureIsWhatTheTestsTakeItFor() {
        assertEquals(87, sourceFrames.size)
        assertTrue(sourceFrames.all { !it.variable && it.crc16Checks })
        assertEquals(sourceFrames.indices.map { it.toLong() }, sourceFrames.map { it.number })
        assertEquals(88_200, sourceFrames.sumOf { it.blockSize })
    }

    /**
     * Formats: the station's frames, numbered by sample and otherwise byte for byte, behind
     * STREAMINFO, whose total samples and block sizes are written over it at the end.
     */
    @Test
    fun framesFromTheStartAreWrittenAsTheyAre() {
        val (writer, file) = write(sourceFrames.map { it.bytes })

        assertEquals("fLaC", file.copyOf(4).decodeToString())
        assertEquals(
            "STREAMINFO, the last block, 34 bytes",
            "80000022",
            file.copyOfRange(4, 8).toHexString(),
        )
        val streamInfo = file.copyOfRange(8, 42)
        val expected =
            source.copyOfRange(8, 42).also {
                // No frame sizes and no MD5 signature.
                it.fill(0, 4, 10)
                it.fill(0, 18, 34)
            }
        assertArrayEquals(expected, streamInfo)
        assertEquals(88_200L, totalSamples(file))
        assertEquals(
            "Smallest and largest block, the last left out of the smallest",
            1024 to 1024,
            blocks(file),
        )
        val frames = flacFrames(file, 42)
        assertEquals(
            sourceFrames.map { it.withoutNumber.toList() },
            frames.map { it.withoutNumber.toList() },
        )
        assertEquals(
            sourceFrames.runningFold(0L) { at, frame -> at + frame.blockSize }.dropLast(1),
            frames.map { it.number },
        )
        assertTrue(frames.all { it.variable && it.crc16Checks })
        assertEquals(2_000_000L, writer.durationUs)
        assertEquals(file.size.toLong(), writer.bytesWritten)
    }

    /**
     * Formats: a recording started part-way through has its frames renumbered from 0, by sample,
     * with their CRC-8 and CRC-16 made again, and is otherwise the station's frames byte for byte.
     */
    @Test
    fun framesAreRenumberedFromZero() {
        val from = 40
        val (writer, file) = write(sourceFrames.drop(from).map { it.bytes })

        val frames = flacFrames(file, flacFramesStart(file))
        assertEquals(sourceFrames.size - from, frames.size)
        assertEquals(frames.indices.map { it * 1024L }, frames.map { it.number })
        assertTrue("Every CRC-16 checks", frames.all { it.crc16Checks })
        frames.forEachIndexed { i, frame ->
            assertArrayEquals(sourceFrames[from + i].withoutNumber, frame.withoutNumber)
        }
        val samples = sourceFrames.drop(from).sumOf { it.blockSize }.toLong()
        assertEquals(samples, totalSamples(file))
        assertEquals(samples * 1_000_000 / 44_100, writer.durationUs)
    }

    /** Variable blocks number their first sample, which is counted from 0 too. */
    @Test
    fun variableBlocksAreNumberedBySample() {
        val from = 40
        // As a station sends them: each numbered by its first sample since its encoder started.
        val variable =
            sourceFrames.drop(from).mapIndexed { i, frame ->
                frame.renumbered((from + i) * 1024L, variable = true)
            }
        val (_, file) = write(variable)

        val frames = flacFrames(file, flacFramesStart(file))
        assertTrue(frames.all { it.variable && it.crc16Checks })
        assertEquals(frames.indices.map { it * 1024L }, frames.map { it.number })
    }

    /**
     * Formats: a stream chained from parts, as some servers make one at each song, has a short
     * frame at the end of each part. Numbered by sample, frames after it keep their place, which
     * numbering by frame cannot give, and STREAMINFO's smallest block is the short one.
     */
    @Test
    fun aShortFrameBetweenPartsKeepsTheSamplesInPlace() {
        val (_, file) = write((sourceFrames + sourceFrames).map { it.bytes })

        val frames = flacFrames(file, flacFramesStart(file))
        assertEquals(2 * sourceFrames.size, frames.size)
        assertEquals(
            frames.runningFold(0L) { at, frame -> at + frame.blockSize }.dropLast(1),
            frames.map { it.number },
        )
        assertTrue(frames.all { it.variable && it.crc16Checks })
        assertEquals(136 to 1024, blocks(file))
        assertEquals(176_400L, totalSamples(file))
    }

    /** Formats: FLAC from Ogg is saved as native FLAC, the same frames. */
    @Test
    fun flacFromOggIsSavedAsNativeFlac() {
        val packets = oggPackets(oggPages(fixture("flac.oga"))).map { it.bytes }
        val mapping = packets[0]
        assertEquals("\u007fFLAC", mapping.copyOf(5).decodeToString())
        val audio = packets.filter { it[0] == 0xFF.toByte() }

        val (_, file) = write(audio, config = mapping.copyOfRange(9, mapping.size))

        val (_, native) = write(sourceFrames.map { it.bytes })
        assertArrayEquals(native.copyOfRange(42, native.size), file.copyOfRange(42, file.size))
    }

    /** Formats: the configuration must hold the stream marker and a STREAMINFO block. */
    @Test
    fun aConfigurationWithoutStreamInfoGetsNoWriter() {
        assertNull(FrameWriter.forFormat(flacFormat(null)))
        assertNull(FrameWriter.forFormat(flacFormat(config.copyOf(41))))
        assertNull(FrameWriter.forFormat(flacFormat(config.copyOf().also { it[0] = 0 })))
        assertNull(
            "Not STREAMINFO first",
            FrameWriter.forFormat(flacFormat(config.copyOf().also { it[4] = 0x84.toByte() })),
        )
        assertTrue(
            "Followed by other blocks, as from MP4",
            FrameWriter.forFormat(flacFormat(config + ByteArray(20))) is FlacWriter,
        )
    }

    /**
     * Recovery: a file cut in the middle of a frame keeps every whole frame before it, found by its
     * CRC-16, and gets their total samples.
     */
    @Test
    fun wholeFramesStopBeforeAFrameCutShort() {
        val (_, file) = write(sourceFrames.drop(5).map { it.bytes }, end = false)
        val cut = file.copyOf(file.size - 100)

        val whole = wholeFlacFrames(cut.inputStream())

        val kept = flacFrames(file, 42).dropLast(1)
        assertEquals(42L + kept.sumOf { it.bytes.size }, whole.bytes)
        val samples = kept.sumOf { it.blockSize }.toLong()
        assertEquals(samples * 1_000_000 / 44_100, whole.durationUs)
        assertEquals(samples, totalSamples(repair(cut, whole)))
    }

    /** Recovery: the last frame, whole, is kept when the file ends with it. */
    @Test
    fun aWholeFileIsKeptWhole() {
        val (_, file) = write(sourceFrames.map { it.bytes })
        val whole = wholeFlacFrames(file.inputStream())
        assertEquals(file.size.toLong(), whole.bytes)
        assertEquals(2_000_000L, whole.durationUs)
        assertArrayEquals(file, repair(file, whole))
    }

    @Test
    fun wholeFramesStopAtDamage() {
        val (_, file) = write(sourceFrames.map { it.bytes })
        val frames = flacFrames(file, 42)
        val third = 42 + frames.take(3).sumOf { it.bytes.size }
        val damaged = file.copyOf().also { it[third - 10] = (it[third - 10] + 1).toByte() }

        val whole = wholeFlacFrames(damaged.inputStream())

        assertEquals(42L + frames.take(2).sumOf { it.bytes.size }, whole.bytes)
        assertEquals(2048L * 1_000_000 / 44_100, whole.durationUs)
    }

    @Test
    fun noFrameIsNothing() {
        val (_, file) = write(sourceFrames.take(1).map { it.bytes })
        assertEquals(0L, wholeFlacFrames(file.copyOf(42).inputStream()).bytes)
        assertEquals(0L, wholeFlacFrames(file.copyOf(60).inputStream()).bytes)
        assertEquals(0L, wholeFlacFrames(ByteArray(0).inputStream()).bytes)
        assertEquals(0L, wholeFlacFrames(source.copyOf(30).inputStream()).bytes)
    }

    @Test
    fun theFormatIsNativeFlac() {
        val writer = checkNotNull(FrameWriter.forFormat(flacFormat(config)))
        assertEquals(RecordingFormat.Flac, writer.format)
        assertEquals("audio/flac" to "flac", writer.format.mimeType to storedFormat(writer.format))
    }

    private fun flacFormat(config: ByteArray?): Format =
        Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_FLAC)
            .setInitializationData(listOfNotNull(config))
            .build()

    /**
     * Writes [frames] with a writer for [config] and, when [end], ends the file and writes the
     * header over it, as Stop does.
     */
    private fun write(
        frames: List<ByteArray>,
        config: ByteArray = this.config,
        end: Boolean = true,
    ): Pair<FrameWriter, ByteArray> {
        val writer = checkNotNull(FrameWriter.forFormat(flacFormat(config)))
        val out = ByteArrayOutputStream()
        frames.forEach { writer.write(it, out) }
        val file = out.toByteArray()
        if (end) {
            val overwrite = checkNotNull(writer.end(out))
            overwrite.bytes.copyInto(file, overwrite.position.toInt())
        }
        return writer to file
    }

    /** STREAMINFO's smallest and largest block sizes. */
    private fun blocks(file: ByteArray): Pair<Int, Int> =
        bigEndian(file, 8, 2).toInt() to bigEndian(file, 10, 2).toInt()

    /** STREAMINFO's 36-bit total samples. */
    private fun totalSamples(file: ByteArray): Long =
        (file[21].toLong() and 0x0F shl 32) or bigEndian(file, 22, 4)

    /** The file cut to [whole] and written over as recovery does. */
    private fun repair(file: ByteArray, whole: WholeFrames): ByteArray {
        val repaired = file.copyOf(whole.bytes.toInt())
        val overwrite = checkNotNull(whole.overwrite)
        overwrite.bytes.copyInto(repaired, overwrite.position.toInt())
        return repaired
    }
}

package com.celsoazevedo.radiohz.playback.recording

import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.playback.FIRST_WAIT_MS
import com.celsoazevedo.radiohz.playback.ICY_INTERVAL
import com.celsoazevedo.radiohz.playback.PlayerRig
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.audio
import com.celsoazevedo.radiohz.playback.fixture
import com.celsoazevedo.radiohz.playback.withIcy
import java.io.File
import kotlin.time.Duration.Companion.microseconds
import mockwebserver3.MockResponse
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, capture, formats and HLS: the real player records each kind of stream the app
 * can record through the one capture path, and the file holds exactly the frames of the source,
 * checked with parsers that do not use Media3.
 *
 * Each test plays a fixture, starts recording once the format is known, lets the connection end,
 * and lets the player reconnect, which brings the fixture again in the same format, so the same
 * file goes on. The file is then the end of the first connection's frames followed by every frame
 * of the second, byte for byte, for sources that were MP3 or ADTS to begin with; for HLS, the
 * frames of the ADTS file the fixture was made from. Opus and Vorbis are compared packet for
 * packet, and FLAC frame for frame but for each frame's number and its CRCs, which the file
 * renumbers.
 */
@RunWith(AndroidJUnit4::class)
class RecordingCaptureTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val real = RealRecorder()
    private val rig = PlayerRig(real::make)

    @After
    fun tearDown() {
        rig.close()
        real.close()
    }

    @Test fun mpeg1Mp3() = assertMp3("mp3-44k.mp3", sampleRate = 44_100, samplesPerFrame = 1152)

    /** The index: MPEG-2 Layer III frames hold 576 samples, not 1,152. */
    @Test fun mpeg2Mp3() = assertMp3("mp3-22k.mp3", sampleRate = 22_050, samplesPerFrame = 576)

    /** ICY metadata between the frames never reaches the file. */
    @Test
    fun mp3WithIcyMetadata() =
        assertMp3("mp3-44k.mp3", sampleRate = 44_100, samplesPerFrame = 1152, icy = true)

    @Test fun aacLc() = assertAdts("/lc.aac", source = "lc.aac", coreRate = 44_100)

    @Test fun aacWithIcyMetadata() = assertAdts("/lc.aac", "lc.aac", coreRate = 44_100, icy = true)

    /** Formats: AAC+ is saved with the header of its AAC-LC core, at the core rate. */
    @Test fun heAacV1() = assertAdts("/he.aac", source = "he.aac", coreRate = 22_050)

    @Test fun heAacV2() = assertAdts("/hev2.aac", source = "hev2.aac", coreRate = 22_050)

    @Test fun hlsInMpegTs() = assertAdts("/hls-ts/index.m3u8", "lc.aac", 44_100, hls = true)

    @Test
    fun hlsInFragmentedMp4() = assertAdts("/hls-fmp4/index.m3u8", "lc.aac", 44_100, hls = true)

    @Test fun hlsPackedAudio() = assertAdts("/hls-packed/index.m3u8", "lc.aac", 44_100, hls = true)

    /** The playlist's codecs do not reach the format: the ADTS header in the segments decides. */
    @Test
    fun hlsHeAacInMpegTs() = assertAdts("/hls-he-ts/master.m3u8", "he.aac", 22_050, hls = true)

    /** Explicit SBR in the MP4 configuration: the header gives the core rate, not the output. */
    @Test
    fun hlsHeAacWithExplicitSbr() =
        assertAdts("/hls-he-fmp4/master.m3u8", "he.aac", 22_050, hls = true)

    @Test
    fun hlsHeAacV2WithExplicitPs() =
        assertAdts("/hls-hev2-fmp4/master.m3u8", "hev2.aac", 22_050, hls = true)

    /** HLS: Media3 stays on one audio variant by itself, the highest bitrate; nothing is pinned. */
    @Test
    fun hlsStaysOnTheHighestBitrateVariant() =
        assertAdts("/hls-variants/master.m3u8", "lc.aac", 44_100, hls = true)

    /** Formats: Opus is saved in Ogg, packet for packet. */
    @Test fun oggOpus() = assertOgg("/opus.ogg", "opus.ogg", RecordingFormat.Opus)

    /** Formats: Opus from MP4 too, its identification header as Ogg has it. */
    @Test
    fun hlsOpusInFragmentedMp4() =
        assertOgg("/hls-opus-fmp4/index.m3u8", "opus.ogg", RecordingFormat.Opus, hls = true)

    /** Formats: Vorbis is saved in Ogg, packet for packet, without what Media3 adds. */
    @Test fun oggVorbis() = assertOgg("/vorbis.ogg", "vorbis.ogg", RecordingFormat.Vorbis)

    /** Formats: FLAC is saved as native FLAC, its frames renumbered from 0. */
    @Test fun nativeFlac() = assertFlac("/flac.flac")

    @Test fun flacInOgg() = assertFlac("/flac.oga")

    @Test fun hlsFlacInFragmentedMp4() = assertFlac("/hls-flac-fmp4/index.m3u8", hls = true)

    private fun assertMp3(
        name: String,
        sampleRate: Int,
        samplesPerFrame: Int,
        icy: Boolean = false,
    ) {
        val source = fixture(name)
        val (recording, file) = record("/$name", hls = false, icy = icy, "audio/mpeg")
        assertFollowsSource(source, file)
        val frames = mp3Frames(file)
        assertTrue(frames.all { it.sampleRate == sampleRate && it.samples == samplesPerFrame })
        assertEquals(RecordingFormat.Mp3, recording.format)
        assertEquals(
            "Frames times samples per frame, over the rate in the header",
            (frames.size * samplesPerFrame * 1_000_000L / sampleRate).microseconds,
            recording.duration,
        )
        assertEquals(file.size.toLong(), recording.sizeBytes)
        assertEquals("audio/mpeg", real.files.mimeType(recording.uri))
        assertEquals("20261206-183000_Harbour_Jazz.mp3", rig.recordings.fileName(recording.id))
    }

    private fun assertAdts(
        path: String,
        source: String,
        coreRate: Int,
        hls: Boolean = false,
        icy: Boolean = false,
    ) {
        val sourceBytes = fixture(source)
        val sourceHeader = adtsFrames(sourceBytes).first()
        val (recording, file) = record(path, hls, icy, "audio/aac")
        assertFollowsSource(sourceBytes, file)
        val frames = adtsFrames(file)
        frames.forEach {
            assertEquals("MPEG-4", 0, it.id)
            assertEquals(0, it.layer)
            assertEquals("No CRC", 1, it.protectionAbsent)
            assertEquals("Object type minus 1", sourceHeader.profile, it.profile)
            assertEquals(coreRate, AdtsConfig.SAMPLING_RATES[it.samplingIndex])
            assertEquals(sourceHeader.channelConfig, it.channelConfig)
            assertEquals(0x7FF, it.bufferFullness)
            assertEquals("One raw data block", 0, it.rawDataBlocks)
        }
        assertEquals(RecordingFormat.Aac, recording.format)
        assertEquals(
            "Frames times 1,024, over the core rate",
            (frames.size * 1024 * 1_000_000L / coreRate).microseconds,
            recording.duration,
        )
        assertEquals(file.size.toLong(), recording.sizeBytes)
        assertEquals("audio/aac", real.files.mimeType(recording.uri))
        assertEquals("20261206-183000_Harbour_Jazz.aac", rig.recordings.fileName(recording.id))
    }

    private fun assertOgg(
        path: String,
        source: String,
        format: RecordingFormat,
        hls: Boolean = false,
    ) {
        val headers = if (format == RecordingFormat.Opus) 2 else 3
        val sourcePackets = oggPackets(oggPages(fixture(source))).map { it.bytes }
        val (recording, file) = record(path, hls, icy = false, "audio/ogg")
        val pages = oggPages(file)
        assertTrue("Every CRC checks", pages.all { it.crcChecks })
        assertEquals(pages.indices.toList(), pages.map { it.sequence })
        assertTrue(pages.first().first && pages.last().last)
        val packets = oggPackets(pages).map { it.bytes }
        assertArrayEquals("The identification header", sourcePackets[0], packets[0])
        if (format == RecordingFormat.Vorbis) {
            assertArrayEquals("The setup header", sourcePackets[2], packets[2])
        }
        assertFollowsSource(sourcePackets.drop(headers), packets.drop(headers))
        val samples = pages.last().granule
        val preSkip = if (format == RecordingFormat.Opus) littleEndian(packets[0], 10, 2) else 0
        val rate = if (format == RecordingFormat.Opus) 48_000 else 44_100
        if (format == RecordingFormat.Opus) {
            assertEquals(packets.drop(2).sumOf { opusSamples(it).toLong() }, samples)
        }
        assertEquals(
            "The last granule, less the pre-skip, over the rate",
            ((samples - preSkip) * 1_000_000 / rate).microseconds,
            recording.duration,
        )
        assertEquals(format, recording.format)
        assertEquals(file.size.toLong(), recording.sizeBytes)
        assertEquals("audio/ogg", real.files.mimeType(recording.uri))
        val extension = if (format == RecordingFormat.Opus) "opus" else "ogg"
        assertEquals(
            "20261206-183000_Harbour_Jazz.$extension",
            rig.recordings.fileName(recording.id),
        )
    }

    private fun assertFlac(path: String, hls: Boolean = false) {
        val source = fixture("flac.flac")
        val sourceFrames = flacFrames(source, flacFramesStart(source))
        val contentType = if (path.endsWith(".oga")) "audio/ogg" else "audio/flac"
        val (recording, file) = record(path, hls, icy = false, contentType)
        val frames = flacFrames(file, flacFramesStart(file))
        assertEquals(
            "Numbered by sample from 0",
            frames.runningFold(0L) { at, frame -> at + frame.blockSize }.dropLast(1),
            frames.map { it.number },
        )
        assertTrue("Every CRC-16 checks", frames.all { it.crc16Checks })
        assertFollowsSource(sourceFrames.map { it.withoutNumber }, frames.map { it.withoutNumber })
        val samples = frames.sumOf { it.blockSize }.toLong()
        assertEquals(
            "STREAMINFO's total samples",
            samples,
            (file[21].toLong() and 0x0F shl 32) or bigEndian(file, 22, 4),
        )
        assertEquals(
            "Block sizes over the rate",
            (samples * 1_000_000 / 44_100).microseconds,
            recording.duration,
        )
        assertEquals(RecordingFormat.Flac, recording.format)
        assertEquals(file.size.toLong(), recording.sizeBytes)
        assertEquals("audio/flac", real.files.mimeType(recording.uri))
        assertEquals("20261206-183000_Harbour_Jazz.flac", rig.recordings.fileName(recording.id))
    }

    /**
     * Records [path] across two connections and returns the finished row and the file's bytes. For
     * HLS, the folder of [path] is served; otherwise its fixture, with ICY metadata when [icy].
     */
    private fun record(
        path: String,
        hls: Boolean,
        icy: Boolean,
        contentType: String,
    ): Pair<Recording, ByteArray> {
        if (hls) serveFolder(path.substringBeforeLast('/')) else serveFile(path, icy, contentType)
        val station = rig.station(path, hls = hls)

        rig.play(station)
        val inProgress = rig.startRecording()
        assertTrue(real.files.isPending(inProgress.uri))
        rig.runUntilStopped(path, requests = 1)
        rig.passTime(FIRST_WAIT_MS)
        rig.runUntilStopped(path, requests = 2)
        assertEquals(RecordingState.InProgress, rig.player.state.value.recording)
        val recording = checkNotNull(rig.stopRecording(inProgress.id))

        assertFalse(recording.inProgress)
        assertFalse("Published", real.files.isPending(recording.uri))
        assertEquals(inProgress.uri, recording.uri)
        assertEquals(1, real.files.created.size)
        return recording to real.files.bytes(recording.uri)
    }

    private fun serveFile(path: String, icy: Boolean, contentType: String) {
        val source = fixture(path.removePrefix("/"))
        val response =
            if (icy) {
                audio(
                    withIcy(source, listOf("Tone - One", null, "Tone - Two")),
                    contentType,
                    "icy-metaint" to ICY_INTERVAL.toString(),
                )
            } else {
                audio(source, contentType)
            }
        rig.server.answer(path, response)
    }

    /** Serves every file under the fixture folder [folder], and its subfolders, by path. */
    private fun serveFolder(folder: String) {
        val root = File(checkNotNull(javaClass.classLoader?.getResource("recording")).toURI())
        File(root, folder.removePrefix("/"))
            .walk()
            .filter { it.isFile }
            .forEach { file ->
                val type =
                    when (file.extension) {
                        "m3u8" -> "application/vnd.apple.mpegurl"
                        "ts" -> "video/mp2t"
                        "aac" -> "audio/aac"
                        else -> "audio/mp4"
                    }
                rig.server.answer(
                    "/" + file.relativeTo(root).invariantSeparatorsPath,
                    MockResponse.Builder()
                        .addHeader("Content-Type", type)
                        .body(Buffer().write(file.readBytes()))
                        .build(),
                )
            }
        // The variants fixture's master playlist points at the plain TS fixture.
        if (folder == "/hls-variants") serveFolder("/hls-ts")
    }

    /**
     * The file is a run of whole frames from the end of [source] followed by all of [source]: what
     * the first connection still brought after Record, then the whole second connection.
     */
    /** As [assertFollowsSource], for the [source] frames and the [file]'s, one by one. */
    private fun assertFollowsSource(source: List<ByteArray>, file: List<ByteArray>) {
        assertTrue("Both connections recorded: ${file.size} frames", file.size > source.size)
        val second = file.takeLast(source.size)
        assertTrue(
            "The second connection, frame for frame",
            source.indices.all { source[it].contentEquals(second[it]) },
        )
        val head = file.dropLast(source.size)
        val end = source.takeLast(head.size)
        assertTrue(
            "The end of the first connection, frame for frame",
            head.indices.all { head[it].contentEquals(end[it]) },
        )
    }

    private fun assertFollowsSource(source: ByteArray, file: ByteArray) {
        assertTrue("Both connections recorded: ${file.size} bytes", file.size > source.size)
        assertArrayEquals(
            "The second connection, byte for byte",
            source,
            file.copyOfRange(file.size - source.size, file.size),
        )
        val head = file.copyOfRange(0, file.size - source.size)
        assertArrayEquals(
            "The end of the first connection, byte for byte",
            head,
            source.copyOfRange(source.size - head.size, source.size),
        )
    }
}

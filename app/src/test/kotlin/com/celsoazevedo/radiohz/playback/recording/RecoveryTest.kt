package com.celsoazevedo.radiohz.playback.recording

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.cutoff
import com.celsoazevedo.radiohz.data.model.KeepFor
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.data.validation.recordingFileName
import com.celsoazevedo.radiohz.playback.PHONE_VOLUME
import com.celsoazevedo.radiohz.playback.PlayerRig
import com.celsoazevedo.radiohz.playback.audio
import com.celsoazevedo.radiohz.playback.fixture
import com.celsoazevedo.radiohz.playback.repeated
import com.celsoazevedo.radiohz.testing.DebugLogLines
import com.celsoazevedo.radiohz.testing.SampleData
import java.io.ByteArrayOutputStream
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.time.Duration.Companion.microseconds
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, recovery and missing files: recordings a killed app left in progress are
 * trimmed to their last whole frame (or Ogg page), ended and published at the next start, or
 * dropped when their file is gone; and the player interface's deleting and dropping of saved
 * recordings, which the recorder carries out.
 */
@RunWith(AndroidJUnit4::class)
class RecoveryTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    @get:Rule val log = DebugLogLines()

    /** The recorder's clock, which a test may move on. */
    private val clock =
        object : Clock() {
            var now: Instant = SampleData.NOW

            override fun getZone(): ZoneId = ZoneOffset.UTC

            override fun withZone(zone: ZoneId): Clock = this

            override fun instant(): Instant = now
        }

    private val real = RealRecorder(clock)
    private val rig = PlayerRig(real::make)
    private val station = SampleData.harbourJazz.also { rig.stations.put(it) }
    private val lc = fixture("lc.aac")

    @After
    fun tearDown() {
        rig.close()
        real.close()
    }

    @Test
    fun anAacFileEndingInPartOfAFrameIsTrimmedAndPublished() {
        val frames = adtsFrames(lc)
        val left = leftInProgress("a.aac", lc.copyOf(lc.size - 5), RecordingFormat.Aac)

        recover()

        val recovered = rig.recordings.current.single()
        val whole = lc.copyOf(lc.size - frames.last().frameLength)
        assertArrayEquals(whole, real.files.bytes(left.uri))
        assertFalse(recovered.inProgress)
        assertFalse(real.files.isPending(left.uri))
        assertEquals(whole.size.toLong(), recovered.sizeBytes)
        assertEquals(
            "Exact, from the frames",
            ((frames.size - 1) * 1024 * 1_000_000L / 44_100).microseconds,
            recovered.duration,
        )
        assertEquals("a.aac", rig.recordings.fileName(left.id))
    }

    /** docs/features/settings-and-menu.md, the debug log: a recording recovered after a kill. */
    @Test
    fun aRecoveryGoesInTheDebugLog() {
        log.on()
        val left = leftInProgress("a.aac", lc.copyOf(lc.size - 5), RecordingFormat.Aac)

        recover()

        assertEquals(
            listOf("recording: recording ${left.id} recovered, was left in progress"),
            log.lines("recording: "),
        )
    }

    @Test
    fun whileTheDebugLogIsOffARecoveryLogsNothing() {
        leftInProgress("a.aac", lc.copyOf(lc.size - 5), RecordingFormat.Aac)

        recover()

        assertEquals(emptyList<String>(), log.lines())
    }

    @Test
    fun anMp3FileEndingInPartOfAFrameIsTrimmedAndPublished() {
        val mp3 = fixture("mp3-22k.mp3")
        val frames = mp3Frames(mp3)
        val left = leftInProgress("b.mp3", mp3.copyOf(mp3.size - 1), RecordingFormat.Mp3)

        recover()

        val recovered = rig.recordings.current.single()
        assertEquals(mp3.size.toLong() - frames.last().bytes.size, recovered.sizeBytes)
        assertEquals(
            ((frames.size - 1) * 576 * 1_000_000L / 22_050).microseconds,
            recovered.duration,
        )
        assertEquals(recovered.sizeBytes, real.files.bytes(left.uri).size.toLong())
        assertFalse(recovered.inProgress)
    }

    /**
     * Opus and Vorbis: a file cut in the middle of a page is trimmed to its last whole page, which
     * gets the end-of-stream flag, and the duration is its granule, less Opus's pre-skip, over the
     * rate.
     */
    @Test
    fun anOggFileEndingInPartOfAPageIsTrimmedAndEnded() {
        val left =
            listOf("opus.ogg" to RecordingFormat.Opus, "vorbis.ogg" to RecordingFormat.Vorbis)
                .map { (source, format) ->
                    val packets = oggPackets(oggPages(fixture(source))).map { it.bytes }
                    val opus = format == RecordingFormat.Opus
                    val mime = if (opus) MimeTypes.AUDIO_OPUS else MimeTypes.AUDIO_VORBIS
                    val config = if (opus) listOf(packets[0]) else listOf(packets[0], packets[2])
                    val audio = packets.drop(if (opus) 2 else 3)
                    // As a killed app leaves it: pages written as the writer woke, never ended.
                    val file = written(mime, config, audio, tail = if (opus) 0 else 4)
                    val row = leftInProgress("o.$source", file.copyOf(file.size - 5), format)
                    Triple(
                        row,
                        oggPages(file).size,
                        if (opus) littleEndian(packets[0], 10, 2) else 0,
                    )
                }

        recover()

        for ((row, pages, preSkip) in left) {
            val recovered = rig.recordings.current.single { it.id == row.id }
            val kept = oggPages(real.files.bytes(row.uri))
            assertEquals(pages - 1, kept.size)
            assertTrue("Every CRC checks", kept.all { it.crcChecks })
            assertTrue("Ended", kept.last().last)
            assertFalse(recovered.inProgress)
            val rate = if (row.format == RecordingFormat.Opus) 48_000 else 44_100
            assertEquals(
                ((kept.last().granule - preSkip) * 1_000_000 / rate).microseconds,
                recovered.duration,
            )
            assertEquals(kept.sumOf { it.bytes.size }.toLong(), recovered.sizeBytes)
        }
    }

    /**
     * FLAC: a file cut in the middle of a frame is trimmed to its last whole frame, found by its
     * CRC-16, and STREAMINFO gets the total samples, so that the file can be sought.
     */
    @Test
    fun aFlacFileEndingInPartOfAFrameIsTrimmedWithItsTotalSamples() {
        val source = fixture("flac.flac")
        val frames = flacFrames(source, flacFramesStart(source)).map { it.bytes }
        val file = written(MimeTypes.AUDIO_FLAC, listOf(source.copyOf(42)), frames)
        val left = leftInProgress("f.flac", file.copyOf(file.size - 50), RecordingFormat.Flac)

        recover()

        val recovered = rig.recordings.current.single()
        val kept = real.files.bytes(left.uri)
        val keptFrames = flacFrames(kept, flacFramesStart(kept))
        assertEquals(frames.size - 1, keptFrames.size)
        val samples = keptFrames.sumOf { it.blockSize }.toLong()
        assertEquals(samples, (kept[21].toLong() and 0x0F shl 32) or bigEndian(kept, 22, 4))
        assertEquals((samples * 1_000_000 / 44_100).microseconds, recovered.duration)
        assertEquals(kept.size.toLong(), recovered.sizeBytes)
        assertFalse(recovered.inProgress)
    }

    /** The name is read back after publishing: Android may add a number to one that clashes. */
    @Test
    fun theNameIsReadBackAfterPublishing() {
        val taken = real.files.putPending("c.aac", lc, "audio/aac")
        real.files.publish(taken)
        val left = leftInProgress("c.aac", lc, RecordingFormat.Aac)

        recover()

        assertEquals("c (1).aac", rig.recordings.fileName(left.id))
    }

    /**
     * After the index was replaced with the database: the recordings the app made that it no longer
     * lists are listed again when their station is stored, made whole and published; one in
     * progress whose station is not stored is published and stays unlisted; any other file is left
     * alone. They are looked for once.
     */
    @Test
    fun afterTheIndexWasReplacedTheRecordingsItLostAreFoundAgain() {
        val at = LocalDateTime.of(2026, 12, 6, 21, 14)
        val saved =
            real.files.putPending(recordingFileName(at, station.name, "aac"), lc, "audio/aac")
        real.files.publish(saved)
        val name = recordingFileName(at.plusHours(1), station.name, "aac")
        val inProgress = real.files.putPending(name, lc.copyOf(lc.size - 5), "audio/aac")
        val unknown = recordingFileName(at, "A station not stored", "aac")
        val stray = real.files.putPending(unknown, lc.copyOf(lc.size - 5), "audio/aac")
        val song = real.files.putPending("Song.aac", lc, "audio/aac")
        rig.recordings.replaced = true

        recover()

        val found = rig.recordings.current.sortedBy { it.startedAt }
        assertEquals(listOf(saved, inProgress), found.map { it.uri })
        assertEquals(
            listOf(at, at.plusHours(1)).map { it.toInstant(ZoneOffset.UTC) },
            found.map { it.startedAt },
        )
        assertTrue(
            found.all { !it.inProgress && it.duration.isPositive() && it.station == station },
        )
        assertFalse(real.files.isPending(inProgress))
        assertFalse("Published, not listed", real.files.isPending(stray))
        assertTrue("Left alone", real.files.isPending(song))
        assertFalse("Looked for once", rig.recordings.replaced)
    }

    /**
     * After the index was replaced: a recording whose name has its time to the minute, as versions
     * up to 0.5.1 named them, is found again as any other is.
     */
    @Test
    fun afterTheIndexWasReplacedARecordingNamedToTheMinuteIsFoundAgain() {
        val saved = real.files.putPending("20261206-2114_Harbour_Jazz.aac", lc, "audio/aac")
        real.files.publish(saved)
        rig.recordings.replaced = true

        recover()

        val found = rig.recordings.current.single()
        assertEquals(saved, found.uri)
        assertEquals(
            LocalDateTime.of(2026, 12, 6, 21, 14).toInstant(ZoneOffset.UTC),
            found.startedAt,
        )
        assertEquals(station, found.station)
        assertFalse(found.inProgress)
    }

    /**
     * After the index was replaced: a file still in progress whose station is not stored and which
     * holds no whole frame is deleted, as recovery deletes such a file it lists, in the media store
     * and in a chosen folder alike.
     */
    @Test
    fun afterTheIndexWasReplacedAStrayFileWithNoWholeFrameIsDeleted() {
        val folder = real.places.add(RecordingPlace.Folder, PHONE_VOLUME)
        val name = recordingFileName(LocalDateTime.of(2026, 12, 6, 21, 14), "Not stored", "aac")
        val strays =
            listOf(real.files, folder).map { it to it.putPending(name, lc.copyOf(6), "audio/aac") }
        rig.recordings.replaced = true

        recover()

        for ((files, stray) in strays) assertFalse(files.exists(stray))
        assertTrue(rig.recordings.current.isEmpty())
    }

    /** Without the index replaced, files it does not list are not looked for. */
    @Test
    fun withoutTheIndexReplacedNothingIsLookedFor() {
        val at = LocalDateTime.of(2026, 12, 6, 21, 14)
        real.files.putPending(recordingFileName(at, station.name, "aac"), lc, "audio/aac")

        recover()

        assertTrue(rig.recordings.current.isEmpty())
    }

    @Test
    fun aRowWhoseFileIsGoneIsRemoved() {
        val left = leftInProgress("d.aac", lc, RecordingFormat.Aac)
        real.files.deleteFromOutside(left.uri)

        recover()

        assertTrue(rig.recordings.current.isEmpty())
    }

    @Test
    fun aFileWithNoWholeFrameIsDeleted() {
        val left = leftInProgress("e.aac", lc.copyOf(6), RecordingFormat.Aac)

        recover()

        assertTrue(rig.recordings.current.isEmpty())
        assertFalse(real.files.exists(left.uri))
    }

    /** Recovery: a file that is there but cannot be published stays in progress, for next time. */
    @Test
    fun aFileThatCannotBePublishedStaysInProgress() {
        val left = leftInProgress("l.aac", lc, RecordingFormat.Aac)
        real.files.refusePublish = true

        recover()

        assertTrue(rig.recordings.current.single().inProgress)
        assertTrue(real.files.isPending(left.uri))
    }

    @Test
    fun savedRecordingsAreLeftAlone() {
        val saved = savedRecording("f.aac")

        recover()

        assertEquals(listOf(saved), rig.recordings.current)
        assertArrayEquals(lc, real.files.bytes(saved.uri))
    }

    /** A recording started at once waits for recovery, and is not taken for one left over. */
    @Test
    fun aRecordingStartedBeforeRecoveryEndsIsNotRecovered() {
        val left = leftInProgress("g.aac", lc, RecordingFormat.Aac)
        rig.server.answer("/live.aac", audio(repeated(lc, 20)))
        rig.play(rig.station("/live.aac", id = OTHER))

        rig.player.startRecording()
        rig.runUntil { rig.recordings.current.size == 2 }

        assertFalse(rig.recordings.current.single { it.id == left.id }.inProgress)
        assertTrue(rig.recordings.current.single { it.id != left.id }.inProgress)
    }

    /** The player interface: deleting a saved recording deletes its file, then its row. */
    @Test
    fun deletingARecordingDeletesItsFileAndRow() {
        val saved = savedRecording("h.aac")
        val other = savedRecording("i.aac")

        runBlocking { rig.player.deleteRecording(saved.id) }

        assertFalse(real.files.exists(saved.uri))
        assertEquals(listOf(other), rig.recordings.current)
    }

    @Test
    fun theRecordingInProgressIsNotDeleted() {
        rig.server.answer("/live.aac", audio(repeated(lc, 20)))
        rig.play(rig.station("/live.aac"))
        val inProgress = rig.startRecording()

        runBlocking { rig.player.deleteRecording(inProgress.id) }

        assertTrue(real.files.exists(inProgress.uri))
        assertTrue(rig.recordings.current.single().inProgress)
    }

    /**
     * Recovery and missing files: rows whose media store address no longer resolves are dropped.
     */
    @Test
    fun rowsWhoseFileIsGoneAreDropped() {
        val gone = savedRecording("j.aac")
        val kept = savedRecording("k.aac")
        real.files.deleteFromOutside(gone.uri)

        runBlocking { rig.player.removeMissingRecordings() }

        assertEquals(listOf(kept), rig.recordings.current)
    }

    /**
     * docs/data.md, retention: for each period, the saved recordings started before it are deleted
     * with their files, and those after it kept; Forever deletes none.
     */
    @Test
    fun keepRecordingsDeletesTheOlderOnesWithTheirFilesForEachPeriod() {
        for (keep in KeepFor.entries) {
            val cutoff = keep.cutoff(clock) ?: SampleData.NOW.minus(Duration.ofDays(7300))
            val old = savedRecording("old-$keep.aac", cutoff.minus(Duration.ofDays(1)))
            val recent = savedRecording("recent-$keep.aac", cutoff.plus(Duration.ofDays(1)))

            runBlocking { rig.recorder.deleteNotKept(keep) }

            val kept = if (keep == KeepFor.Forever) listOf(recent, old) else listOf(recent)
            assertEquals("$keep", kept, rig.recordings.current)
            assertEquals("$keep", keep == KeepFor.Forever, real.files.exists(old.uri))
            assertTrue("$keep", real.files.exists(recent.uri))
            rig.recordings.current.forEach { runBlocking { rig.player.deleteRecording(it.id) } }
        }
    }

    /** docs/data.md, retention: the recording in progress is kept, however old. */
    @Test
    fun keepRecordingsNeverDeletesTheRecordingInProgress() {
        rig.server.answer("/live.aac", audio(repeated(lc, 20)))
        rig.play(rig.station("/live.aac"))
        val inProgress = rig.startRecording()
        clock.now = SampleData.NOW.plus(Duration.ofDays(400))

        runBlocking { rig.recorder.deleteNotKept(KeepFor.OneMonth) }

        assertTrue(real.files.exists(inProgress.uri))
        assertEquals(listOf(inProgress.id), rig.recordings.current.map { it.id })
    }

    private fun recover() = runBlocking { rig.recorder.recover().join() }

    /**
     * What the writer for [mime] with [config] writes of [frames], each with [tail] bytes added as
     * Media3 adds them to Vorbis, the writer waking every 10 frames, as a killed app leaves it: not
     * ended, so the newest packet and the header fields known only at the end are missing.
     */
    private fun written(
        mime: String,
        config: List<ByteArray>,
        frames: List<ByteArray>,
        tail: Int = 0,
    ): ByteArray {
        val format = Format.Builder().setSampleMimeType(mime).setInitializationData(config).build()
        val writer = checkNotNull(FrameWriter.forFormat(format))
        val out = ByteArrayOutputStream()
        frames.forEachIndexed { i, frame ->
            writer.write(frame + ByteArray(tail), out)
            if (i % 10 == 9) writer.flush(out)
        }
        return out.toByteArray()
    }

    /** A pending file holding [bytes] and its row in progress, as a killed app leaves them. */
    private fun leftInProgress(name: String, bytes: ByteArray, format: RecordingFormat): Recording {
        val uri = real.files.putPending(name, bytes, format.mimeType)
        val id = runBlocking {
            rig.recordings.add(
                station.id,
                SampleData.NOW,
                format,
                RecordingPlace.Phone,
                PHONE_VOLUME,
                uri,
                name,
            )
        }
        return rig.recordings.current.single { it.id == id }
    }

    /** A published file of [lc] and its finished row, started at [startedAt]. */
    private fun savedRecording(name: String, startedAt: Instant = SampleData.NOW): Recording {
        val uri = real.files.putPending(name, lc, "audio/aac")
        real.files.publish(uri)
        val id = runBlocking {
            rig.recordings
                .add(
                    station.id,
                    startedAt,
                    RecordingFormat.Aac,
                    RecordingPlace.Phone,
                    PHONE_VOLUME,
                    uri,
                    name,
                )
                .also {
                    rig.recordings.update(it, 3.microseconds, lc.size.toLong(), uri, name, false)
                }
        }
        return rig.recordings.current.single { it.id == id }
    }

    private companion object {
        const val OTHER = "0a1b2c3d-0000-4000-8000-000000000002"
    }
}

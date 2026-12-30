package com.celsoazevedo.radiohz.playback.recording

import android.media.AudioManager
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.playback.FIRST_WAIT_MS
import com.celsoazevedo.radiohz.playback.PlayerMessage
import com.celsoazevedo.radiohz.playback.PlayerRig
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.audio
import com.celsoazevedo.radiohz.playback.fixture
import com.celsoazevedo.radiohz.playback.repeated
import com.celsoazevedo.radiohz.testing.DebugLogLines
import com.celsoazevedo.radiohz.testing.SampleData
import kotlin.time.Duration.Companion.microseconds
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, recording, through the real player: the record button, the file and its row,
 * pause, reconnects and format changes, writing, free space, and the recorder's rows of ending a
 * recording; and the player interface's recorded time and size.
 */
@RunWith(AndroidJUnit4::class)
class RecorderTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    @get:Rule val log = DebugLogLines()

    private val real = RealRecorder()
    private val rig = PlayerRig(real::make)
    private val player = rig.player
    private val lc = fixture("lc.aac")

    /** A long stream of AAC-LC whose frames do not repeat within one copy of [lc]. */
    private val live = repeated(lc + fixture("lc64.aac"), 10)

    @After
    fun tearDown() {
        rig.close()
        real.close()
    }

    /** The player interface: the record button waits until the player reports the format. */
    @Test
    fun theRecordButtonIsNotKnownUntilTheFormatIs() {
        assertEquals(RecordingState.NotKnownYet, rig.recorder.state.value)
        rig.server.answer("/silent.aac", MockResponse.Builder().code(503).build())
        rig.server.answer("/live.aac", audio(live))

        rig.play(rig.station("/live.aac"))
        assertEquals(RecordingState.Available, rig.recorder.state.value)

        // Another stream: the format seen belongs to the stream before.
        player.playStation(rig.station("/silent.aac", id = OTHER).id)
        rig.runUntilRecording(RecordingState.NotKnownYet)
        rig.runUntil { rig.server.requestsTo("/silent.aac") > 0 }
        assertEquals(RecordingState.NotKnownYet, rig.recorder.state.value)
    }

    /**
     * Capture and formats: Opus in Ogg is recorded as Opus, decided from the format the player
     * reports, although the directory says MP3.
     */
    @Test
    fun oggOpusIsRecordedAsOpusWhateverTheDirectorySays() {
        rig.server.answer("/live.ogg", audio(fixture("opus.ogg"), "audio/ogg"))
        val station = rig.station("/live.ogg").copy(codec = "MP3").also { rig.stations.put(it) }

        rig.play(station)
        val recording = rig.startRecording()

        assertEquals(RecordingFormat.Opus, recording.format)
        assertEquals("audio/ogg", real.files.mimeType(recording.uri))
        assertEquals("20261206-183000_Harbour_Jazz.opus", rig.recordings.fileName(recording.id))
    }

    /**
     * Formats, and format changes: a chained Ogg Opus stream's headers are not audio, and are left
     * out of the file; the file goes on across a stream whose identification header is the
     * recording's, and ends at one unlike it, a mono stream, which goes on in the next.
     */
    @Test
    fun aChainedOggOpusStreamGoesOnInTheFileWhileItsHeaderIsTheSame() {
        val chained = fixture("opus-chained.ogg")
        val pages = oggPages(chained)
        val links = pages.map { it.serial }.distinct()
        val audio =
            oggPackets(pages)
                .filter { !it.bytes.copyOf(4).contentEquals("Opus".toByteArray()) }
                .groupBy({ pages[it.page].serial }, { it.bytes })
        rig.server.answer("/live.ogg", audio(chained, "audio/ogg"))
        rig.play(rig.station("/live.ogg"))
        val row = rig.startRecording()

        rig.runUntil { rig.recordings.current.size == 2 }
        val saved = checkNotNull(rig.finished(row.id))

        val packets = oggPackets(oggPages(real.files.bytes(saved.uri))).map { it.bytes }.drop(2)
        val first = checkNotNull(audio[links[0]])
        val second = checkNotNull(audio[links[1]])
        assertTrue("Into the second stream: ${packets.size}", packets.size > second.size)
        val expected = (first + second).takeLast(packets.size)
        assertTrue(
            "The first two streams' audio, no header and nothing of the third",
            packets.indices.all { packets[it].contentEquals(expected[it]) },
        )
    }

    /** Formats: MPEG Layer II cannot be recorded, though it comes the way MP3 does. */
    @Test
    fun mpegLayerIiCannotBeRecorded() {
        rig.server.answer("/live.mp2", audio(fixture("mp2-44k.mp2"), "audio/mpeg"))

        rig.play(rig.station("/live.mp2"), RecordingState.UnsupportedFormat)
    }

    /**
     * Index, where files go and file name: the row exists from the start, the file is pending in
     * the media store while recording, named from the local start time and the station, with the
     * MIME type of its extension.
     */
    @Test
    fun aRecordingHasARowAndAPendingFileFromTheStart() {
        rig.server.answer("/live.aac", audio(live))
        val station = rig.station("/live.aac", name = "KEXP 90.3 FM")
        rig.play(station)

        val row = rig.startRecording()

        assertEquals(RecordingState.InProgress, player.state.value.recording)
        assertEquals(station, row.station)
        assertEquals(SampleData.NOW, row.startedAt)
        assertEquals(RecordingFormat.Aac, row.format)
        assertEquals(real.files.created.single(), row.uri)
        assertEquals("20261206-183000_KEXP_90.3_FM.aac", rig.recordings.fileName(row.id))
        assertEquals("20261206-183000_KEXP_90.3_FM.aac", real.files.name(row.uri))
        assertEquals("audio/aac", real.files.mimeType(row.uri))
        assertTrue(real.files.isPending(row.uri))
    }

    /** File name: Android settles a clash when it publishes, so the name is read back after. */
    @Test
    fun theNameAndroidGivesIsReadBackAfterPublishing() {
        val taken = real.files.putPending("20261206-183000_Harbour_Jazz.aac", lc, "audio/aac")
        real.files.publish(taken)
        rig.server.answer("/live.aac", audio(live))
        rig.play(rig.station("/live.aac"))
        val row = rig.startRecording()
        rig.runUntil { rig.recorder.progress.value.bytes > 0 }

        rig.stopRecording(row.id)

        assertEquals("20261206-183000_Harbour_Jazz (1).aac", rig.recordings.fileName(row.id))
    }

    /**
     * Ending a recording, Stop: the file is published with its exact duration and size, and stop is
     * safe to call again, or when nothing records.
     */
    @Test
    fun stopKeepsTheFileAndIsSafeToCallTwice() {
        rig.recorder.stop()
        rig.server.answer("/live.aac", audio(live))
        rig.play(rig.station("/live.aac"))
        val row = rig.startRecording()
        rig.runUntil { rig.recorder.progress.value.bytes > 0 }

        player.stopRecording()
        player.stopRecording()
        val saved = checkNotNull(rig.finished(row.id))

        val frames = adtsFrames(real.files.bytes(saved.uri))
        assertFalse(real.files.isPending(saved.uri))
        assertEquals((frames.size * 1024 * 1_000_000L / 44_100).microseconds, saved.duration)
        assertEquals(frames.sumOf { it.frameLength }.toLong(), saved.sizeBytes)
        assertEquals(RecordingState.Available, player.state.value.recording)
        assertEquals(RecordingProgress(), rig.recorder.progress.value)
        assertEquals(1, real.files.created.size)
        assertTrue(player.messages.value.isEmpty())
    }

    /**
     * Recording: the recorded time counts recorded audio, exactly as the frames give it, and holds
     * while paused.
     */
    @Test
    fun theRecordedTimeCountsRecordedAudio() {
        // Held by the pause, which would otherwise have ended it.
        rig.continueAfterPause(true)
        rig.server.answer("/live.aac", audio(live))
        rig.play(rig.station("/live.aac"))
        val row = rig.startRecording()
        rig.runUntil { rig.recorder.progress.value.bytes > 0 }

        player.pause()
        rig.runUntil { rig.exo.playbackState == Player.STATE_IDLE }
        rig.runUntilTheWriterWakes(real)
        val paused = rig.recorder.progress.value
        rig.runUntilTheWriterWakes(real)
        assertEquals(paused, rig.recorder.progress.value)

        val saved = checkNotNull(rig.stopRecording(row.id))
        assertEquals(saved.duration, paused.recorded)
        assertEquals(saved.sizeBytes, paused.bytes)
    }

    /**
     * Writing: while recording, the buffer reaches the file every second, so a crash loses at most
     * the last second.
     */
    @Test
    fun theBufferReachesTheFileEverySecond() {
        // Held by the pause, which would otherwise have ended it, with no frame read meanwhile.
        rig.continueAfterPause(true)
        rig.server.answer("/live.aac", audio(live))
        rig.play(rig.station("/live.aac"))
        val row = rig.startRecording()
        rig.runUntil { rig.recorder.progress.value.bytes > 0 }
        player.pause()
        rig.runUntil { rig.exo.playbackState == Player.STATE_IDLE }

        rig.runUntil {
            real.files.bytes(row.uri).size.toLong() == rig.recorder.progress.value.bytes
        }
        assertTrue(real.files.isPending(row.uri))
    }

    /** Index: the row is brought up to date each time the file is synced, every 30 seconds. */
    @Test
    fun theRowIsUpdatedWithEachSync() {
        // Held by the pause, which would otherwise have ended it, with no frame read meanwhile.
        rig.continueAfterPause(true)
        rig.server.answer("/live.aac", audio(live))
        rig.play(rig.station("/live.aac"))
        val row = rig.startRecording()
        rig.runUntil { rig.recorder.progress.value.bytes > 0 }
        player.pause()
        rig.runUntil { rig.exo.playbackState == Player.STATE_IDLE }
        rig.runUntilTheWriterWakes(real)

        real.elapsedMs.addAndGet(SYNC_EVERY_MS)

        rig.runUntil {
            val now = rig.recordings.current.single()
            now.sizeBytes == rig.recorder.progress.value.bytes &&
                now.duration == rig.recorder.progress.value.recorded
        }
        assertTrue(rig.recordings.current.single { it.id == row.id }.inProgress)
    }

    /**
     * Ending a recording, Pause, with Continue after a pause off, the default: the recording stops
     * as Stop does, its file published whole and its row in Recordings, without a message; Play
     * starts no other.
     */
    @Test
    fun pauseEndsTheRecordingAndKeepsTheFile() {
        rig.server.answer("/live.aac", audio(live))
        rig.play(rig.station("/live.aac"))
        val row = rig.startRecording()
        rig.runUntil { rig.recorder.progress.value.bytes > 0 }

        player.pause()
        val saved = checkNotNull(rig.finished(row.id))

        assertEquals(RecordingState.Available, player.state.value.recording)
        assertFalse(real.files.isPending(saved.uri))
        assertTrue(saved.sizeBytes > 0)
        assertEquals(saved.sizeBytes, real.files.bytes(saved.uri).size.toLong())
        player.play()
        rig.runUntil { rig.server.requestsTo("/live.aac") == 2 }
        rig.runUntilStatus(PlayerStatus.Playing)
        assertEquals(RecordingState.Available, player.state.value.recording)
        assertEquals(1, real.files.created.size)
        assertEquals(listOf(saved), rig.recordings.current)
        assertTrue(player.messages.value.isEmpty())
    }

    /**
     * Ending a recording, Pause, with Continue after a pause on: Play reconnects, and the same file
     * goes on, since the format is the same.
     */
    @Test
    fun pauseAndPlayGoOnWithTheSameFile() {
        rig.continueAfterPause(true)
        rig.server.answer("/live.aac", audio(live))
        rig.play(rig.station("/live.aac"))
        val row = rig.startRecording()
        rig.runUntil { rig.recorder.progress.value.bytes > 0 }

        player.pause()
        rig.runUntilStatus(PlayerStatus.Paused)
        rig.runUntilTheWriterWakes(real)
        val beforePlay = rig.recorder.progress.value.bytes
        player.play()
        rig.runUntil { rig.server.requestsTo("/live.aac") == 2 }
        rig.runUntil { rig.recorder.progress.value.bytes > beforePlay }
        assertEquals(RecordingState.InProgress, player.state.value.recording)

        val saved = checkNotNull(rig.stopRecording(row.id))
        assertEquals(1, real.files.created.size)
        assertTrue(saved.sizeBytes > beforePlay)
        assertTrue(player.messages.value.isEmpty())
    }

    /**
     * Pause, reconnects and format changes: a phone call pauses the player without disconnecting;
     * capture stops and goes on in the same file, with nothing lost or repeated.
     */
    @Test
    fun aCallPausesTheRecordingWithNothingLostOrRepeated() {
        rig.server.answer("/live.aac", audio(live))
        rig.play(rig.station("/live.aac"))
        // Not waiting for the writer, which wakes once a second: the stream may have ended by then.
        val row = rig.startRecording()

        rig.changeAudioFocus(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        rig.runUntilStatus(PlayerStatus.Paused)
        assertEquals(RecordingState.InProgress, player.state.value.recording)
        rig.changeAudioFocus(AudioManager.AUDIOFOCUS_GAIN)
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.runUntilStopped("/live.aac", requests = 1)
        val saved = checkNotNull(rig.stopRecording(row.id))

        assertEquals(1, rig.server.requestsTo("/live.aac"))
        val file = real.files.bytes(saved.uri)
        assertArrayEquals(
            "A run of the stream's frames, ending with the stream",
            live.copyOfRange(live.size - file.size, live.size),
            file,
        )
    }

    /**
     * Pause, reconnects and format changes: MP3 comes back at another sample rate, all else the
     * same, and the recording goes on in a new file.
     */
    @Test
    fun anotherSampleRateAfterAReconnectGoesOnInANewFile() {
        val first = fixture("mp3-44k.mp3")
        val next = withChannelMode(fixture("mp3-22k.mp3"), JOINT_STEREO)

        val reconnect = recordAcrossAReconnect(audio(first, MP3), audio(next, MP3))

        assertEquals(mp3, reconnect.before.stream())
        assertEquals(mp3.copy(sampleRate = 22_050), reconnect.after.stream())
        assertArrayEquals(next, assertTheRecordingGoesOn(reconnect, first))
    }

    /**
     * Pause, reconnects and format changes: MP3 comes back in mono, all else the same, and the
     * recording goes on in a new file. AAC cannot show this alone: its codec configuration holds
     * the channels.
     */
    @Test
    fun otherChannelsAfterAReconnectGoOnInANewFile() {
        val first = fixture("mp3-44k.mp3")
        val next = withChannelMode(first, MONO)

        val reconnect = recordAcrossAReconnect(audio(first, MP3), audio(next, MP3))

        assertEquals(mp3.copy(channels = 1), reconnect.after.stream())
        assertArrayEquals(next, assertTheRecordingGoesOn(reconnect, first))
    }

    /**
     * Pause, reconnects and format changes: AAC-LC comes back as HE-AAC with explicit SBR in MP4,
     * at the same output rate and channels: only the codec configuration bytes differ, and the
     * recording goes on in a new file.
     */
    @Test
    fun anotherCodecConfigurationAfterAReconnectGoesOnInANewFile() {
        val he = "hls-he-fmp4/he"
        val next =
            fixture("$he/init.mp4") +
                fixture("$he/seg0.m4s") +
                fixture("$he/seg1.m4s") +
                fixture("$he/seg2.m4s")

        val reconnect = recordAcrossAReconnect(audio(lc), audio(next, "audio/mp4"))

        assertEquals(aacLc, reconnect.before.stream())
        assertEquals(aacLc.copy(config = listOf("2b920800")), reconnect.after.stream())
        val frames = adtsFrames(assertTheRecordingGoesOn(reconnect, lc))
        assertEquals("44.1 kHz stereo at the core's 22.05 kHz", setOf(7), frames.rates())
    }

    /**
     * Pause, reconnects and format changes: MPEG Layer II comes in place of MP3, with the same rate
     * and channels and no codec configuration; no file can hold it and this phone cannot decode it,
     * so the recording stops.
     */
    @Test
    fun aCodecThatCannotBeRecordedAfterAReconnectStopsTheRecording() {
        val first = fixture("mp3-44k.mp3")

        val reconnect =
            recordAcrossAReconnect(audio(first, MP3), audio(fixture("mp2-44k.mp2"), MP3))

        assertEquals(mp3.copy(mimeType = MimeTypes.AUDIO_MPEG_L2), reconnect.after.stream())
        assertTheRecordingStopped(reconnect, first)
    }

    /**
     * Pause, reconnects and format changes: a format that differs only in what the comparison
     * leaves out, here metadata from an ID3 tag, goes on in the same file, without the tag.
     */
    @Test
    fun otherMetadataAfterAReconnectGoesOnWithTheSameFile() {
        val first = fixture("mp3-44k.mp3")

        val reconnect =
            recordAcrossAReconnect(audio(first, MP3), audio(withId3Title(first, "Tone"), MP3))

        assertNull(reconnect.before.metadata)
        assertEquals(1, reconnect.after.metadata?.length())
        assertEquals(reconnect.before.stream(), reconnect.after.stream())
        assertEquals(RecordingState.InProgress, rig.recorder.state.value)
        rig.runUntilStopped("/live", requests = 2)
        val saved = checkNotNull(rig.stopRecording(reconnect.row.id))
        val file = real.files.bytes(saved.uri)
        assertArrayEquals(first, file.copyOfRange(file.size - first.size, file.size))
        val head = file.copyOfRange(0, file.size - first.size)
        assertTrue("Both connections recorded", head.isNotEmpty())
        assertArrayEquals(first.copyOfRange(first.size - head.size, first.size), head)
        assertTrue(player.messages.value.isEmpty())
    }

    /**
     * docs/features/settings-and-menu.md, the debug log: a recording started, with its format kept
     * or converted and the kind of place it is saved to, and stopped as asked.
     */
    @Test
    fun aRecordingsStartAndStopGoInTheDebugLog() {
        log.on()
        rig.server.answer("/live.aac", audio(live))
        val station = rig.station("/live.aac")
        rig.play(station)
        val row = rig.startRecording()
        rig.runUntil { rig.recorder.progress.value.bytes > 0 }

        checkNotNull(rig.stopRecording(row.id))

        assertEquals(
            listOf(
                "recording: started, ${station.name} (${station.id}), " +
                    "${MimeTypes.AUDIO_AAC} kept as Aac",
                "recording: saving to Phone",
                "recording: stopped: as asked",
            ),
            log.lines("recording: "),
        )
    }

    /** The debug log: a recording that stops for a reason of the recorder's own says which. */
    @Test
    fun aRecordingStoppedForWantOfSpaceSaysSoInTheDebugLog() {
        log.on()
        rig.server.answer("/live.aac", audio(live))
        rig.play(rig.station("/live.aac"))
        val row = rig.startRecording()
        rig.runUntil { rig.recorder.progress.value.bytes > 0 }

        real.files.freeSpace = MIN_FREE_BYTES - 1
        real.elapsedMs.addAndGet(SYNC_EVERY_MS)
        rig.runUntilMessage(PlayerMessage.LowSpace)
        checkNotNull(rig.finished(row.id))

        assertEquals("recording: stopped: low_space", log.lines("recording: ").last())
    }

    @Test
    fun whileTheDebugLogIsOffARecordingLogsNothing() {
        rig.server.answer("/live.aac", audio(live))
        rig.play(rig.station("/live.aac"))
        rig.startRecording()
        player.stopRecording()

        assertEquals(emptyList<String>(), log.lines())
    }

    /** Writing: a file that cannot be written ends the recording, keeping its whole frames. */
    @Test
    fun aFileThatCannotBeWrittenStopsTheRecording() {
        real.files.readOnly = true
        rig.server.answer("/live.aac", audio(live))
        rig.play(rig.station("/live.aac"))
        player.startRecording()

        rig.runUntilMessage(PlayerMessage.RecordingInterrupted)
        rig.runUntil { rig.recordings.current.none { it.inProgress } }
        assertTrue("Nothing reached the file", rig.recordings.current.isEmpty())
        assertTrue(real.files.created.isEmpty())
    }

    /** Writing and free space: under 100 MB free, recording does not start. */
    @Test
    fun underOneHundredMegabytesFreeARecordingDoesNotStart() {
        assertEquals(104_857_600L, MIN_FREE_BYTES)
        real.files.freeSpace = MIN_FREE_BYTES - 1
        rig.server.answer("/live.aac", audio(live))
        rig.play(rig.station("/live.aac"))

        player.startRecording()

        rig.runUntilMessage(PlayerMessage.RecordingNotStarted)
        rig.runUntilRecording(RecordingState.Available)
        assertTrue(real.files.created.isEmpty())
        assertTrue(rig.recordings.current.isEmpty())
    }

    @Test
    fun oneHundredMegabytesFreeIsEnoughToStart() {
        real.files.freeSpace = MIN_FREE_BYTES
        rig.server.answer("/live.aac", audio(live))
        rig.play(rig.station("/live.aac"))

        rig.startRecording()
    }

    /** Writing: when the media store entry cannot be made, recording does not start. */
    @Test
    fun withoutAMediaStoreEntryARecordingDoesNotStart() {
        real.files.refuseCreate = true
        rig.server.answer("/live.aac", audio(live))
        rig.play(rig.station("/live.aac"))

        player.startRecording()

        rig.runUntilMessage(PlayerMessage.RecordingNotStarted)
        rig.runUntilRecording(RecordingState.Available)
        assertTrue(rig.recordings.current.isEmpty())
    }

    /**
     * Ending a recording, free space under 100 MB: noticed at the next sync, the recording stops
     * and keeps the file, with a message, and the record button no longer shows it.
     */
    @Test
    fun underOneHundredMegabytesFreeARecordingStops() {
        rig.server.answer("/live.aac", audio(live))
        rig.play(rig.station("/live.aac"))
        val row = rig.startRecording()
        rig.runUntil { rig.recorder.progress.value.bytes > 0 }

        real.files.freeSpace = MIN_FREE_BYTES - 1
        real.elapsedMs.addAndGet(SYNC_EVERY_MS)

        rig.runUntilMessage(PlayerMessage.LowSpace)
        assertEquals(RecordingState.Available, player.state.value.recording)
        val saved = checkNotNull(rig.finished(row.id))
        assertTrue(saved.sizeBytes > 0)
        assertFalse(real.files.isPending(saved.uri))
    }

    /**
     * Recovery and missing files: a file another app deleted before it was finished is lost; its
     * row is removed, with a message.
     */
    @Test
    fun aFileDeletedFromOutsideIsLost() {
        rig.server.answer("/live.aac", audio(live))
        rig.play(rig.station("/live.aac"))
        val row = rig.startRecording()
        rig.runUntil { rig.recorder.progress.value.bytes > 0 }
        real.files.deleteFromOutside(row.uri)

        assertNull(rig.stopRecording(row.id))

        rig.runUntilMessage(PlayerMessage.RecordingLost)
        assertTrue(real.files.created.isEmpty())
    }

    /** A recording that ends before any audio reaches it leaves no file and no row. */
    @Test
    fun aRecordingWithNoAudioLeavesNothing() {
        rig.server.answer("/live.aac", audio(lc))
        rig.play(rig.station("/live.aac"))
        rig.runUntilStopped("/live.aac", requests = 1)
        val row = rig.startRecording()

        assertNull(rig.stopRecording(row.id))

        assertTrue(real.files.created.isEmpty())
        assertTrue(player.messages.value.isEmpty())
    }

    /** Free space: the figure of the shared storage recordings go to. */
    @Test
    fun freeSpaceIsTheSharedStorages() {
        real.files.freeSpace = 41_000_000_123

        assertEquals(41_000_000_123, runBlocking { player.recordingStorage().freeBytes })
    }

    /** A recording across a reconnect: its row, and the format each connection reported. */
    private class Reconnect(val row: Recording, val before: Format, val after: Format)

    /**
     * Plays the stream [first] answers, records it, lets the connection end and runs until the
     * player has reconnected to the stream [next] answers and reported its format.
     */
    private fun recordAcrossAReconnect(first: MockResponse, next: MockResponse): Reconnect {
        rig.server.answer("/live") { n -> if (n == 1) first else next }
        rig.play(rig.station("/live"))
        val row = rig.startRecording()
        rig.runUntil { rig.exo.audioFormat != null }
        val before = checkNotNull(rig.exo.audioFormat)
        rig.runUntilStopped("/live", requests = 1)

        rig.passTime(FIRST_WAIT_MS)

        rig.runUntil { rig.exo.audioFormat.let { it != null && it != before } }
        return Reconnect(row, before, checkNotNull(rig.exo.audioFormat))
    }

    /**
     * The recording stopped as the first frame in the format the reconnect reported was heard, with
     * a message, and kept a run of whole frames from the end of [first], with not a frame of the
     * new stream.
     */
    private fun assertTheRecordingStopped(reconnect: Reconnect, first: ByteArray) {
        rig.runUntilMessage(PlayerMessage.RecordingInterrupted)
        val saved = checkNotNull(rig.finished(reconnect.row.id))
        val file = real.files.bytes(saved.uri)
        assertTrue("The first connection recorded", file.isNotEmpty())
        assertArrayEquals(first.copyOfRange(first.size - file.size, first.size), file)
        assertFalse(real.files.isPending(saved.uri))
    }

    /**
     * The file kept a run of whole frames from the end of [first], and the recording went on, still
     * the one in progress, in a new file, with the new stream as it is copied: that file's bytes.
     */
    private fun assertTheRecordingGoesOn(reconnect: Reconnect, first: ByteArray): ByteArray {
        rig.runUntil { rig.recordings.current.size == 2 }
        val file = real.files.bytes(checkNotNull(rig.finished(reconnect.row.id)).uri)
        assertTrue("The first connection recorded", file.isNotEmpty())
        assertArrayEquals(first.copyOfRange(first.size - file.size, first.size), file)
        rig.runUntilStopped("/live", requests = 2)
        assertEquals(RecordingState.InProgress, rig.recorder.state.value)
        val next = rig.recordings.current.single { it.id != reconnect.row.id }
        val saved = checkNotNull(rig.stopRecording(next.id))
        assertTrue(player.messages.value.isEmpty())
        return real.files.bytes(saved.uri)
    }

    private fun List<AdtsFrame>.rates() = map { it.samplingIndex }.toSet()

    /** What the recorder compares in two formats, the codec configuration in hexadecimal. */
    private data class Stream(
        val mimeType: String?,
        val config: List<String>,
        val sampleRate: Int,
        val channels: Int,
    )

    private fun Format.stream() =
        Stream(
            sampleMimeType,
            initializationData.map { it.toHexString() },
            sampleRate,
            channelCount,
        )

    private val mp3 = Stream(MimeTypes.AUDIO_MPEG, emptyList(), 44_100, 2)
    private val aacLc = Stream(MimeTypes.AUDIO_AAC, listOf("1210"), 44_100, 2)

    /**
     * The MP3 [frames] with the channel mode of every header set to [mode] (ISO/IEC 11172-3
     * 2.4.2.3): the frames keep their length, since the mode does not count in it.
     */
    private fun withChannelMode(frames: ByteArray, mode: Int): ByteArray {
        val out = frames.copyOf()
        var start = 0
        for (frame in mp3Frames(frames)) {
            out[start + 3] = ((mode shl 6) or (out[start + 3].toInt() and 0x3F)).toByte()
            start += frame.bytes.size
        }
        return out
    }

    /** The MP3 [frames] behind an ID3v2.4 tag holding [title] in UTF-8: metadata, not audio. */
    private fun withId3Title(frames: ByteArray, title: String): ByteArray {
        val text = byteArrayOf(ID3_UTF_8) + title.toByteArray()
        val frame = "TIT2".toByteArray() + synchsafe(text.size) + byteArrayOf(0, 0) + text
        return "ID3".toByteArray() + byteArrayOf(4, 0, 0) + synchsafe(frame.size) + frame + frames
    }

    /** [size] as ID3v2.4 writes sizes: four bytes of seven bits each, highest first. */
    private fun synchsafe(size: Int) = ByteArray(4) { (size shr (7 * (3 - it)) and 0x7F).toByte() }

    private companion object {
        const val OTHER = "0a1b2c3d-0000-4000-8000-000000000002"
        const val MP3 = "audio/mpeg"
        const val JOINT_STEREO = 1
        const val MONO = 3
        const val ID3_UTF_8: Byte = 3
    }
}

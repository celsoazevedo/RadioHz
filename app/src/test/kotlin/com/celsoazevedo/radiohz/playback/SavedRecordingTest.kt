package com.celsoazevedo.radiohz.playback

import androidx.media3.common.Player
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.testing.SampleData
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric

/**
 * docs/playback.md, playing a recording, network sources and the player interface; and
 * docs/features/player.md, a saved recording: the player plays a saved recording from its media
 * store address only, seeks in it, and shows its position.
 */
@RunWith(AndroidJUnit4::class)
class SavedRecordingTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val folder = createTempDirectory("recordings").toFile()

    private val rig = PlayerRig()
    private val player = rig.player
    private val mp3 = saved(8, "mp3-44k.mp3", RecordingFormat.Mp3, times = 5, seconds = 10)
    private val aac = saved(9, "lc.aac", RecordingFormat.Aac, times = 4, seconds = 12)

    init {
        Robolectric.setupContentProvider(TestMediaStore::class.java, "media")
    }

    @After
    fun tearDown() {
        TestMediaStore.files.clear()
        folder.deleteRecursively()
        rig.close()
    }

    @Test
    fun aSavedRecordingPlays() {
        player.playRecording(mp3.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        val state = player.state.value
        assertEquals(PlayerItem.SavedRecording(mp3), state.item)
        assertEquals("No song line", SongState.NotKnownYet, state.song)
        assertEquals("No record button", RecordingState.NotKnownYet, state.recording)
        assertEquals(listOf("stop", "newStream"), rig.recorder.calls)
        assertEquals("inUse null", rig.dataEvents.last())
        assertTrue(rig.serviceStarts > 0)
    }

    /** Network sources: saved recordings open media store addresses only. */
    @Test
    fun aRecordingIsPlayedOnlyFromTheMediaStore() {
        val elsewhere =
            listOf(
                rig.server.url("/recording.mp3"),
                "file://${folder}/recording.mp3",
                "content://com.example.files/recording.mp3",
                "content://media.evil/external/audio/media/1",
            )
        elsewhere.forEachIndexed { index, uri ->
            rig.recordings.put(mp3.copy(id = 100L + index, uri = uri))
            player.playRecording(100L + index)
            rig.passTime(0)
            assertNull(uri, player.state.value.item)
        }

        assertTrue(rig.server.requests.isEmpty())
    }

    @Test
    fun aRecordingNotInTheIndexLoadsNothing() {
        player.playRecording(404)
        rig.passTime(0)

        assertEquals(PlayerState(), player.state.value)
    }

    /** A recording that is not stored, chosen while a station plays, leaves the station playing. */
    @Test
    fun aRecordingNotInTheIndexLeavesTheStationPlaying() {
        val station = rig.station("/live.aac")
        rig.server.answer("/live.aac", audio(repeated(fixture("lc.aac"), 20)))
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        val playing = player.state.value

        player.playRecording(404)
        rig.passTime(0)

        assertEquals(playing, player.state.value)
        assertEquals(1, rig.server.requests.size)
        assertFalse("The station stopped being in use", "inUse null" in rig.dataEvents)
    }

    /** One thing plays at a time: a saved recording replaces the station. */
    @Test
    fun aSavedRecordingReplacesTheStation() {
        val station = rig.station("/live.aac")
        rig.server.answer("/live.aac", audio(repeated(fixture("lc.aac"), 20)))
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        player.playRecording(mp3.id)
        rig.runUntil { player.state.value.item == PlayerItem.SavedRecording(mp3) }

        assertEquals(1, rig.server.requests.size)
        rig.runUntilStatus(PlayerStatus.Playing)
    }

    /**
     * docs/features/player.md, a saved recording: it has no sleep timer, so a timer set on the
     * station before it is turned off, and never pauses it.
     */
    @Test
    fun aSavedRecordingTurnsTheStationsSleepTimerOff() {
        val station = rig.station("/live.aac")
        rig.server.answer("/live.aac", audio(repeated(fixture("lc.aac"), 20)))
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        player.setSleepTimer(15.minutes)

        player.playRecording(mp3.id)
        rig.runUntil { player.state.value.item == PlayerItem.SavedRecording(mp3) }

        assertFalse(player.state.value.sleepTimerSet)
        assertEquals(Duration.ZERO, player.progress.value.sleepTimerLeft)
        rig.passTime(15.minutes.inWholeMilliseconds)
        assertTrue("Not paused by the timer", rig.exo.playWhenReady)
    }

    /** The player interface: the position, updated while the recording plays and is shown. */
    @Test
    fun thePositionIsUpdatedWhileItPlays() {
        rig.watchProgress()
        player.playRecording(mp3.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.runUntil { rig.exo.currentPosition > 1_000 }

        rig.passTime(POSITION_EVERY_MS)

        val position = player.progress.value.position
        assertTrue(
            "At $position",
            position > 1.seconds && position <= rig.exo.currentPosition.milliseconds,
        )
    }

    /**
     * The player interface: the position ticks only while something shows it, and is current the
     * moment something does.
     */
    @Test
    fun thePositionTicksOnlyWhileShown() {
        player.playRecording(mp3.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.runUntil { rig.exo.currentPosition > 1_000 }
        val hidden = player.progress.value.position

        rig.passTime(4 * POSITION_EVERY_MS)
        rig.runUntil { rig.exo.currentPosition.milliseconds > hidden + 1.seconds }
        assertEquals("Nothing shows it", hidden, player.progress.value.position)

        val shown = mutableListOf<Duration>()
        rig.scope.launch { player.progress.collect { shown += it.position } }
        assertTrue("At ${shown.last()}", shown.last() > hidden + 1.seconds)
    }

    /** The player interface: nothing ticks while paused. */
    @Test
    fun theProgressHoldsWhilePaused() {
        player.playRecording(mp3.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.runUntil { rig.exo.currentPosition > 1_000 }

        player.pause()
        rig.runUntilStatus(PlayerStatus.Paused)
        val paused = player.progress.value
        rig.passTime(60_000)

        assertEquals(paused, player.progress.value)
        assertEquals(paused.position, rig.exo.currentPosition.milliseconds)
    }

    /** Playing a recording: MP3 seeks exactly, with constant-bitrate seeking. */
    @Test
    fun seekingInAnMp3IsExact() {
        player.playRecording(mp3.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        player.pause()

        player.seekTo(6.seconds)

        assertEquals(6.seconds, player.progress.value.position)
        player.play()
        rig.runUntilStatus(PlayerStatus.Playing)
        assertTrue(rig.exo.currentPosition >= 6_000)
    }

    /** Playing a recording: AAC seeks too, to an estimate. */
    @Test
    fun seekingInAnAacFileWorks() {
        player.playRecording(aac.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        player.seekTo(8.seconds)
        rig.runUntilStatus(PlayerStatus.Playing)

        assertTrue("At ${rig.exo.currentPosition}", rig.exo.currentPosition in 7_500..9_500)
    }

    @Test
    fun seekingDoesNothingForAStation() {
        val station = rig.station("/live.aac")
        rig.server.answer("/live.aac", audio(repeated(fixture("lc.aac"), 20)))
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        player.seekTo(30.seconds)

        assertEquals(0.seconds, player.progress.value.position)
    }

    /** At its end the recording is paused; Play starts it again from the beginning. */
    @Test
    fun aRecordingThatEndsIsPausedAndPlaysAgainFromTheStart() {
        val short = saved(10, "mp3-44k.mp3", RecordingFormat.Mp3, times = 1, seconds = 2)
        player.playRecording(short.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        rig.runUntil {
            rig.exo.playbackState == Player.STATE_ENDED &&
                player.state.value.status == PlayerStatus.Paused
        }

        player.play()
        rig.runUntilStatus(PlayerStatus.Playing)
        assertTrue(rig.exo.currentPosition < 1_500)
    }

    /**
     * docs/features/player.md, a saved recording: a seek while paused stays paused, the end of the
     * recording included, from the app and from the session alike.
     */
    @Test
    fun aSeekAfterTheEndStaysPaused() {
        val short = saved(10, "mp3-44k.mp3", RecordingFormat.Mp3, times = 1, seconds = 2)
        player.playRecording(short.id)
        rig.runUntil {
            rig.exo.playbackState == Player.STATE_ENDED &&
                player.state.value.status == PlayerStatus.Paused
        }

        player.seekTo(1.seconds)
        rig.runUntilMedia3HasHandledItsCommands()
        rig.passTime(0)

        assertFalse("A seek after the end started the recording playing", rig.exo.playWhenReady)
        assertEquals(PlayerStatus.Paused, player.state.value.status)
        assertFalse(player.wantsToPlay.value)
        player.play()
        rig.runUntilStatus(PlayerStatus.Playing)
    }

    @Test
    fun aRecordingWhoseFileIsGoneIsAnError() {
        TestMediaStore.files.remove(mp3.uri)

        player.playRecording(mp3.id)

        rig.runUntilStatus(PlayerStatus.Error)
    }

    /** The player interface: deleting a recording that is playing stops it first. */
    @Test
    fun deletingTheRecordingThatPlaysStopsItFirst() {
        player.playRecording(mp3.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        runBlocking { player.deleteRecording(mp3.id) }

        assertEquals(PlayerState(), player.state.value)
        assertEquals("delete ${mp3.id}", rig.recorder.calls.last())
        assertTrue(rig.recordings.current.none { it.id == mp3.id })
    }

    /** Stores [times] copies of the fixture [name] as a saved recording of [seconds] seconds. */
    private fun saved(
        id: Long,
        name: String,
        format: RecordingFormat,
        times: Int,
        seconds: Int,
    ): Recording {
        val file = File(folder, "$id-$name").apply { writeBytes(repeated(fixture(name), times)) }
        val uri = "content://media/external/audio/media/$id"
        TestMediaStore.files[uri] = file
        val recording =
            SampleData.recordingAac.copy(
                id = id,
                duration = seconds.seconds,
                sizeBytes = file.length(),
                format = format,
                uri = uri,
            )
        rig.recordings.put(recording)
        return recording
    }
}

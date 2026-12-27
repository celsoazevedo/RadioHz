package com.celsoazevedo.radiohz.playback.cast

import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.playback.CastSent
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerRig
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.RELAY_PLAYS_AFTER_MS
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.TestMediaStore
import com.celsoazevedo.radiohz.playback.audio
import com.celsoazevedo.radiohz.playback.fixture
import com.celsoazevedo.radiohz.playback.repeated
import com.celsoazevedo.radiohz.testing.SampleData
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.update
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric

/**
 * docs/playback.md, casting a saved recording: while casting, a saved recording plays on the device
 * through the phone, whatever Play through this device says; the phone seeks, and each seek, and
 * each Play, gives the device a new stream from there.
 */
@RunWith(AndroidJUnit4::class)
class CastSavedRecordingTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val folder = createTempDirectory("recordings").toFile()
    private val cast = FakeCastOutput()
    private val relay = FakeRelay()
    private val rig = PlayerRig(cast, relay)
    private val player = rig.player

    /**
     * Ten minutes, which the phone plays through in seconds here: Media3's clock moves by itself,
     * as fast as its playback thread loops.
     */
    private val long = saved(8, times = 200)

    init {
        Robolectric.setupContentProvider(TestMediaStore::class.java, "media")
    }

    @After
    fun tearDown() {
        TestMediaStore.files.clear()
        folder.deleteRecursively()
        rig.close()
    }

    private fun status() = player.state.value.status

    private fun loads() = cast.calls.count { it.startsWith("load") }

    private fun offloadMode() =
        rig.exo.trackSelectionParameters.audioOffloadPreferences.audioOffloadMode

    private fun choose() {
        cast.choose(FakeCastOutput.TELEVISION)
        rig.passTime(0)
    }

    /** [recording] playing on the television through the phone. */
    private fun castRecording(recording: Recording = long) {
        choose()
        player.playRecording(recording.id)
        rig.runUntil { cast.media != null }
        cast.playback(CastPlayback.Playing)
        rig.passTime(0)
    }

    @Test
    fun aSavedRecordingPlaysOnTheDeviceThroughThePhone() {
        assertFalse(rig.settings.settings.value.castThroughPhone)
        assertEquals(AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED, offloadMode())
        castRecording()
        assertEquals("http://relay.example/1", cast.media?.url)
        assertEquals(long.station.name, cast.media?.title)
        assertEquals("About ${long.station.name}", cast.media?.subtitle)
        assertEquals(0f, rig.exo.volume)
        assertTrue(rig.exo.playWhenReady)
        assertEquals(PlayerStatus.Playing, status())
        assertTrue("The relay saw the recording's frames", relay.frames.get() > 0)
        // Read as it plays, not offloaded far ahead.
        assertEquals(AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED, offloadMode())
        assertEquals(CastSent.Converted(RecordingFormat.Aac, 256), player.state.value.castSent)
        // Nothing records a saved recording.
        assertEquals(RecordingState.NotKnownYet, player.state.value.recording)
    }

    /** Its picture is the station's, by the phone, as for a station. */
    @Test
    fun theDeviceIsGivenTheStationsPictureByThePhone() {
        rig.castPicture = { it.name.toByteArray() }
        castRecording()
        assertEquals("http://relay.example/picture/${long.station.name}", cast.media?.imageUrl)
    }

    @Test
    fun choosingADeviceMovesTheRecordingThatPlays() {
        player.playRecording(long.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        assertEquals(1f, rig.exo.volume)
        choose()
        rig.runUntil { cast.media?.url == "http://relay.example/1" }
        assertTrue(rig.exo.playWhenReady)
        assertEquals(0f, rig.exo.volume)
    }

    @Test
    fun aPausedRecordingIsSentOnlyOnceItPlays() {
        player.playRecording(long.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        player.pause()
        choose()
        rig.passTime(1_000)
        assertEquals(0, loads())
        assertFalse(relay.running)
        assertFalse(rig.exo.playWhenReady)
        player.play()
        rig.runUntil { loads() == 1 }
    }

    /** A recording chosen while a station is cast goes to the device too. */
    @Test
    fun aRecordingChosenWhileAStationIsCastGoesThereToo() {
        rig.server.answer("/live", audio(repeated(fixture("lc.aac"), 20)))
        val station = rig.station("/live", id = SampleData.meadowTalk.id)
        rig.settings.settings.update { it.copy(castThroughPhone = true) }
        choose()
        player.playStation(station.id)
        rig.runUntil { cast.media != null }
        player.playRecording(long.id)
        rig.runUntil { player.state.value.item is PlayerItem.SavedRecording && loads() == 2 }
        assertTrue("stop" in cast.calls)
        assertEquals("http://relay.example/2", cast.media?.url)
        assertEquals(0f, rig.exo.volume)
    }

    /** Each seek, forward or back, gives the device a new stream from there. */
    @Test
    fun aSeekGivesTheDeviceANewStream() {
        castRecording()
        player.seekTo(300.seconds)
        assertEquals(300_000L, rig.exo.currentPosition)
        assertFalse(relay.running)
        rig.runUntil { loads() == 2 }
        assertEquals("http://relay.example/2", cast.media?.url)

        cast.playback(CastPlayback.Playing)
        player.seekTo(10.seconds)
        assertEquals(10_000L, rig.exo.currentPosition)
        assertFalse(relay.running)
        rig.runUntil { loads() == 3 }
        assertTrue(rig.exo.playWhenReady)
    }

    @Test
    fun pausePausesTheDeviceAndPlayGivesItANewStream() {
        castRecording()
        player.pause()
        rig.passTime(0)
        assertEquals("pause", cast.calls.last())
        assertFalse(relay.running)
        assertFalse(rig.exo.playWhenReady)
        assertEquals(PlayerStatus.Paused, status())
        val paused = rig.exo.currentPosition
        cast.playback(CastPlayback.Paused)
        rig.passTime(0)
        player.play()
        rig.runUntil { loads() == 2 }
        assertEquals("http://relay.example/2", cast.media?.url)
        assertTrue(rig.exo.currentPosition >= paused)
    }

    @Test
    fun theTelevisionsRemotePausesThePhoneAndPlaysItAgain() {
        castRecording()
        cast.playback(CastPlayback.Paused)
        rig.runUntilStatus(PlayerStatus.Paused)
        assertFalse(relay.running)
        assertFalse(rig.exo.playWhenReady)
        cast.playback(CastPlayback.Playing)
        rig.runUntil { loads() == 2 }
        assertTrue(rig.exo.playWhenReady)
    }

    /**
     * At its end the recording is paused here, and the device plays on to the end of what it was
     * sent: the stream ends once all of it is sent, and the device's end is not a drop.
     */
    @Test
    fun atItsEndTheDevicePlaysOnAndTheRecordingIsPaused() {
        val short = saved(9, times = 20)
        castRecording(short)
        rig.runUntil {
            rig.exo.playbackState == Player.STATE_ENDED && status() == PlayerStatus.Paused
        }
        assertTrue(relay.running)
        assertTrue(relay.finished)
        cast.playback(CastPlayback.Ended)
        rig.passTime(60_000)
        assertEquals(1, loads())
        assertEquals(1, relay.starts)
        assertEquals(PlayerStatus.Paused, status())

        // Play starts it again from its beginning, on the device too.
        player.play()
        assertEquals(0L, rig.exo.currentPosition)
        rig.runUntil { loads() == 2 }
    }

    /** A device that does not play what it is sent is sent AAC, and the recording goes on. */
    @Test
    fun aDeviceThatDoesNotPlayTheRecordingsAudioIsSentAac() {
        relay.sends = RelayOutput.Encoded(RecordingFormat.Aac, converted = false)
        castRecording()
        cast.playback(CastPlayback.Failed)
        rig.runUntil { loads() == 2 }
        assertEquals(CastSent.Converted(RecordingFormat.Aac, 256), player.state.value.castSent)
        assertTrue(rig.exo.playWhenReady)
    }

    /** One that stops after playing for a while is not sent it again: the recording pauses. */
    @Test
    fun aDeviceThatStopsAfterPlayingPausesTheRecording() {
        castRecording()
        rig.passTime(RELAY_PLAYS_AFTER_MS)
        cast.playback(CastPlayback.Ended)
        rig.passTime(0)
        assertEquals(PlayerStatus.Paused, status())
        assertFalse("Paused, not at its end", rig.exo.playbackState == Player.STATE_ENDED)
        assertFalse(relay.running)
        rig.passTime(60_000)
        assertEquals(1, relay.starts)
    }

    @Test
    fun castingThatEndsLeavesTheRecordingPausedHere() {
        castRecording()
        cast.leave()
        rig.runUntilStatus(PlayerStatus.Paused)
        assertFalse(relay.running)
        assertFalse(rig.exo.playWhenReady)
        assertEquals(1f, rig.exo.volume)
        assertEquals(AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED, offloadMode())
    }

    /** Moved to the phone in Android's output menu, it plays on, heard. */
    @Test
    fun movedToThePhoneTheRecordingPlaysOnHeard() {
        castRecording()
        cast.state.value = CastState(movedHere = true)
        rig.runUntil { rig.exo.volume == 1f }
        assertTrue(rig.exo.playWhenReady)
        assertEquals(PlayerStatus.Playing, status())
        assertFalse(relay.running)
    }

    /** Stores [times] copies of the fixture `lc.aac`, 3 seconds each, as saved recording [id]. */
    private fun saved(id: Long, times: Int): Recording {
        val file = File(folder, "$id.aac").apply { writeBytes(repeated(fixture("lc.aac"), times)) }
        val uri = "content://media/external/audio/media/$id"
        TestMediaStore.files[uri] = file
        val recording =
            SampleData.recordingAac.copy(
                id = id,
                duration = (3 * times).seconds,
                sizeBytes = file.length(),
                format = RecordingFormat.Aac,
                uri = uri,
            )
        rig.recordings.put(recording)
        return recording
    }
}

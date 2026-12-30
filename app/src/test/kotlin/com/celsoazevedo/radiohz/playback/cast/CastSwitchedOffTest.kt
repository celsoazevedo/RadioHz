package com.celsoazevedo.radiohz.playback.cast

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerRig
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.SessionPlayer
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
 * The player with Settings' Cast switched off (docs/playback.md, casting): casting ends as Stop
 * casting ends it, and a device chosen from elsewhere, as Android's output menu, is left at once.
 */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class CastSwitchedOffTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val folder = createTempDirectory("recordings").toFile()
    private val cast = FakeCastOutput()
    private val relay = FakeRelay()
    private val rig = PlayerRig(cast, relay)
    private val player = rig.player
    private val station = rig.station("/live")

    init {
        Robolectric.setupContentProvider(TestMediaStore::class.java, "media")
        rig.server.answer("/live", audio(repeated(fixture("lc.aac"), 20)))
    }

    @After
    fun tearDown() {
        TestMediaStore.files.clear()
        folder.deleteRecursively()
        rig.close()
    }

    private fun switchCast(on: Boolean) {
        rig.settings.settings.update { it.copy(cast = on) }
        rig.passTime(0)
    }

    private fun choose() {
        cast.choose(FakeCastOutput.TELEVISION)
        rig.passTime(0)
    }

    /** The station playing on the television, through the phone if [throughPhone]. */
    private fun castStation(throughPhone: Boolean = false) {
        rig.settings.settings.update { it.copy(castThroughPhone = throughPhone) }
        choose()
        cast.media = null
        player.playStation(station.id)
        rig.runUntil { cast.media != null }
        cast.playback(CastPlayback.Playing)
        rig.runUntilStatus(PlayerStatus.Playing)
    }

    private fun savedRecording(): Recording {
        val file = File(folder, "8.aac").apply { writeBytes(repeated(fixture("lc.aac"), 200)) }
        val uri = "content://media/external/audio/media/8"
        TestMediaStore.files[uri] = file
        val recording =
            SampleData.recordingAac.copy(
                id = 8,
                duration = 600.seconds,
                sizeBytes = file.length(),
                format = RecordingFormat.Aac,
                uri = uri,
            )
        rig.recordings.put(recording)
        return recording
    }

    /** The device is left, what played is paused on the phone, and nothing is said of it. */
    private fun assertLeftPausedHere() {
        rig.runUntilStatus(PlayerStatus.Paused)
        assertEquals("leave", cast.calls.last())
        assertEquals(null, cast.state.value.device)
        assertFalse(player.wantsToPlay.value)
        assertFalse(rig.exo.playWhenReady)
        assertFalse(relay.running)
        assertEquals(1f, rig.exo.volume)
        assertTrue(rig.messages.pending.value.isEmpty())
    }

    @Test
    fun aStationTheDeviceFetchesIsLeftPausedHere() {
        castStation()

        switchCast(on = false)

        assertLeftPausedHere()
        // Play plays it here.
        player.play()
        rig.runUntilStatus(PlayerStatus.Playing)
        assertTrue(rig.exo.isPlaying)
        assertEquals(1, cast.calls.count { it.startsWith("load") })
    }

    @Test
    fun aStationCastThroughThePhoneIsLeftPausedHere() {
        castStation(throughPhone = true)
        assertTrue(relay.running)

        switchCast(on = false)

        assertLeftPausedHere()
    }

    /** Continue after a pause is off, as by default, so the recording ends as at a pause. */
    @Test
    fun aRecordingEndsAsAtAPause() {
        castStation(throughPhone = true)
        rig.recorder.state.value = RecordingState.Available
        player.startRecording()
        assertEquals(RecordingState.InProgress, player.state.value.recording)

        switchCast(on = false)

        assertLeftPausedHere()
        assertEquals("stop", rig.recorder.calls.last { it != "newStream" })
        assertEquals(RecordingState.Available, rig.recorder.state.value)
    }

    @Test
    fun withContinueAfterAPauseTheRecordingWaits() {
        rig.settings.settings.update { it.copy(continueAfterPause = true) }
        castStation(throughPhone = true)
        rig.recorder.state.value = RecordingState.Available
        player.startRecording()
        val before = rig.recorder.calls

        switchCast(on = false)

        assertLeftPausedHere()
        assertEquals(RecordingState.InProgress, player.state.value.recording)
        assertEquals(before, rig.recorder.calls)
    }

    @Test
    fun aSavedRecordingIsLeftPausedHere() {
        val recording = savedRecording()
        choose()
        player.playRecording(recording.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        cast.playback(CastPlayback.Playing)
        rig.passTime(0)

        switchCast(on = false)

        assertLeftPausedHere()
        assertTrue(player.state.value.item is PlayerItem.SavedRecording)
        player.play()
        rig.runUntilStatus(PlayerStatus.Playing)
        assertEquals(1f, rig.exo.volume)
    }

    /**
     * The device, as a television in standby, has not asked for the recording yet: the wait ends
     * with casting, and nothing left of it acts later.
     */
    @Test
    fun aSavedRecordingThatWaitsForTheDeviceIsLeftPausedHere() {
        val recording = savedRecording()
        relay.asksAtOnce = false
        choose()
        player.playRecording(recording.id)
        rig.runUntil { cast.media != null && rig.exo.playbackState == Player.STATE_READY }

        switchCast(on = false)

        assertLeftPausedHere()
        val starts = relay.starts
        val calls = cast.calls.toList()
        rig.passTime(120_000)
        assertLeftPausedHere()
        assertEquals(starts, relay.starts)
        assertEquals(calls, cast.calls)
        val session =
            SessionPlayer(rig.context, player, rig.artwork, rig.scope, { it }) { _, _ -> "" }
        assertEquals(DeviceInfo.PLAYBACK_TYPE_LOCAL, session.deviceInfo.playbackType)
        player.play()
        rig.runUntilStatus(PlayerStatus.Playing)
        assertEquals(1f, rig.exo.volume)
        assertEquals(calls, cast.calls)
    }

    @Test
    fun aPausedSavedRecordingStaysPausedWhereItIs() {
        val recording = savedRecording()
        choose()
        player.playRecording(recording.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        player.seekTo(300.seconds)
        player.pause()
        rig.runUntilStatus(PlayerStatus.Paused)
        val position = rig.exo.currentPosition

        switchCast(on = false)

        assertLeftPausedHere()
        assertEquals(position, rig.exo.currentPosition)
        player.play()
        rig.runUntilStatus(PlayerStatus.Playing)
        assertTrue(rig.exo.currentPosition >= position)
        assertEquals(1f, rig.exo.volume)
    }

    @Test
    fun aStationThatWaitsForTheDeviceToConnectIsLeftPausedHere() {
        cast.state.value = CastState(FakeCastOutput.TELEVISION, CastLink.Connecting)
        rig.passTime(0)
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Connecting)

        switchCast(on = false)

        assertLeftPausedHere()
        rig.passTime(120_000)
        assertLeftPausedHere()
    }

    /** The alarm left the device as it began to ring, and nothing goes back to it. */
    @Test
    fun whileAnAlarmRingsOffAndOnAgainChangeNothing() {
        castStation(throughPhone = true)
        player.ringOnAlarmStream(true)
        rig.runUntilStatus(PlayerStatus.Playing)
        val calls = cast.calls.toList()
        assertEquals("leave", calls.last())

        for (on in listOf(false, true)) {
            switchCast(on)

            assertEquals(PlayerStatus.Playing, player.state.value.status)
            assertTrue(rig.exo.playWhenReady)
            assertEquals(1f, rig.exo.volume)
            assertEquals(C.USAGE_ALARM, rig.exo.audioAttributes.usage)
            assertEquals(calls, cast.calls)
            assertTrue(rig.messages.pending.value.isEmpty())
        }
    }

    /** Android's output menu can still offer the devices Google's library found before. */
    @Test
    fun aDeviceChosenWhileCastIsOffIsLeftAtOnceAndTheStationPlaysOnHere() {
        switchCast(on = false)
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        choose()

        assertEquals(listOf("leave"), cast.calls)
        assertEquals(null, cast.state.value.device)
        assertEquals(PlayerStatus.Playing, player.state.value.status)
        assertTrue(rig.exo.playWhenReady)
        assertEquals(1f, rig.exo.volume)
        assertEquals("The connection goes on", 1, rig.server.requests.size)
        assertTrue(rig.messages.pending.value.isEmpty())
    }

    @Test
    fun aSearchEnds() {
        cast.search(true)

        switchCast(on = false)

        assertFalse(cast.searching)
    }

    /** Off and on again before anything else runs: casting has ended, and can be started again. */
    @Test
    fun offAndOnAgainAtOnceEndsCastingAndLeavesItWorking() {
        castStation()

        rig.settings.settings.update { it.copy(cast = false) }
        rig.settings.settings.update { it.copy(cast = true) }
        rig.passTime(0)

        assertLeftPausedHere()
        castStation()
        assertEquals(FakeCastOutput.TELEVISION, cast.state.value.device)
    }

    @Test
    fun switchedOnAgainCastingWorks() {
        switchCast(on = false)
        choose()
        assertEquals(null, cast.state.value.device)

        switchCast(on = true)
        castStation()

        assertEquals(FakeCastOutput.TELEVISION, cast.state.value.device)
        assertFalse(rig.exo.playWhenReady)
    }
}

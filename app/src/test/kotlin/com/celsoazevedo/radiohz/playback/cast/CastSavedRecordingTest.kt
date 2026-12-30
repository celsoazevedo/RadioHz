package com.celsoazevedo.radiohz.playback.cast

import androidx.media3.common.DeviceInfo
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.playback.CastSent
import com.celsoazevedo.radiohz.playback.FIRST_WAIT_MS
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerMessage
import com.celsoazevedo.radiohz.playback.PlayerRig
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.RELAY_KNOWN_WITHIN_MS
import com.celsoazevedo.radiohz.playback.RELAY_PLAYS_AFTER_MS
import com.celsoazevedo.radiohz.playback.RELAY_REFUSED_AFTER_MS
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.SessionPlayer
import com.celsoazevedo.radiohz.playback.TestMediaStore
import com.celsoazevedo.radiohz.playback.audio
import com.celsoazevedo.radiohz.playback.cast.RelayEnd.Why.ConversionFailed
import com.celsoazevedo.radiohz.playback.cast.RelayEnd.Why.FormatChanged
import com.celsoazevedo.radiohz.playback.fixture
import com.celsoazevedo.radiohz.playback.repeated
import com.celsoazevedo.radiohz.testing.SampleData
import java.io.File
import java.net.InetAddress
import kotlin.io.path.createTempDirectory
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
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
        rig.runUntilStatus(PlayerStatus.Playing)
        cast.playback(CastPlayback.Playing)
        rig.passTime(0)
    }

    /** [long] given to a television that has not asked for it yet, as one in standby. */
    private fun castToASlowDevice() {
        relay.asksAtOnce = false
        choose()
        player.playRecording(long.id)
        rig.runUntil { loads() == 1 && rig.exo.playbackState == Player.STATE_READY }
        rig.passTime(0)
    }

    /** The recording waits at [positionMs], shown as loading, with nothing playing here. */
    private fun assertWaitsAt(positionMs: Long) {
        assertEquals(PlayerStatus.Connecting, status())
        assertTrue("It is still to play", player.wantsToPlay.value)
        assertFalse(rig.exo.playWhenReady)
        assertEquals(positionMs, rig.exo.currentPosition)
    }

    /** Lets [ms] pass, on the player's timers and on Media3's clock. */
    private fun passOnBoth(ms: Long) {
        rig.mediaClock.advanceTime(ms)
        rig.runUntilMedia3HasHandledItsCommands()
        rig.passTime(ms)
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

    /** So the phone's volume buttons change the device's volume, as for a station. */
    @Test
    fun theSessionIsRemoteAndItsVolumeTheDevices() {
        castRecording()
        val session =
            SessionPlayer(rig.context, player, rig.artwork, rig.scope, { "On $it" }) { _, _ -> "" }
        assertEquals(DeviceInfo.PLAYBACK_TYPE_REMOTE, session.deviceInfo.playbackType)
        assertEquals(10, session.deviceVolume)
        assertTrue(session.isCommandAvailable(Player.COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS))
        session.increaseDeviceVolume(0)
        rig.passTime(0)
        assertEquals(0.55f, cast.state.value.volume)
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
        rig.runUntil { loads() == 2 }
        assertEquals("http://relay.example/2", cast.media?.url)

        cast.playback(CastPlayback.Playing)
        player.seekTo(10.seconds)
        assertEquals(10_000L, rig.exo.currentPosition)
        rig.runUntil { loads() == 3 }
        assertEquals("http://relay.example/3", cast.media?.url)
        assertTrue(rig.exo.playWhenReady)
    }

    /** The device is given nothing until Play. */
    @Test
    fun aSeekInARecordingPausedWhileCastStaysPaused() {
        castRecording()
        player.pause()
        rig.passTime(0)
        cast.playback(CastPlayback.Paused)
        rig.passTime(0)
        val loadsBefore = loads()
        val startsBefore = relay.starts
        player.seekTo(60.seconds)
        rig.runUntilMedia3HasHandledItsCommands()
        rig.passTime(0)
        assertEquals(PlayerStatus.Paused, status())
        assertFalse(player.wantsToPlay.value)
        assertEquals(60_000L, rig.exo.currentPosition)
        assertEquals(loadsBefore, loads())
        assertEquals(startsBefore, relay.starts)
    }

    /** Google's library tells where the device is only once connected to it. */
    @Test
    fun aRecordingPlayedBeforeTheDevicesAddressIsKnownGoesThereOnceItIs() {
        cast.state.value = CastState(FakeCastOutput.TELEVISION, CastLink.Connecting)
        rig.passTime(0)
        player.playRecording(long.id)
        rig.runUntil { status() == PlayerStatus.Connecting }
        assertEquals(0, relay.starts)
        cast.state.update {
            it.copy(link = CastLink.Connected, address = InetAddress.getLoopbackAddress())
        }
        assertTrue("The device is given it", rig.holdsSoon { loads() == 1 })
        rig.runUntilStatus(PlayerStatus.Playing)
        assertEquals(1, relay.starts)
    }

    /**
     * A television in standby takes a while to ask for its stream: the recording waits for it where
     * it begins, shown as loading, and plays once it has asked.
     */
    @Test
    fun theRecordingWaitsForADeviceSlowToStart() {
        castToASlowDevice()
        assertWaitsAt(0)
        passOnBoth(RELAY_REFUSED_AFTER_MS - 1_000)
        assertWaitsAt(0)

        relay.ask()
        rig.runUntilStatus(PlayerStatus.Playing)
        assertTrue(rig.exo.playWhenReady)
        assertEquals(1, relay.starts)
        // It had nothing to play until now: its time to begin starts here.
        rig.passTime(RELAY_REFUSED_AFTER_MS - 1_000)
        assertEquals(1, relay.starts)
    }

    /**
     * One that looks at the stream before it asks for it, as DLNA devices do, is still waited for,
     * and its 20 seconds to begin to play count from then, and from when it asks.
     */
    @Test
    fun theRecordingWaitsForADeviceThatOnlyLooksAtItsStream() {
        relay.sends = RelayOutput.Encoded(RecordingFormat.Aac, converted = false)
        castToASlowDevice()
        passOnBoth(RELAY_REFUSED_AFTER_MS - 1_000)
        relay.reached.value = true
        rig.passTime(0)
        assertWaitsAt(0)
        passOnBoth(RELAY_REFUSED_AFTER_MS - 1_000)
        assertWaitsAt(0)

        relay.ask()
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.passTime(RELAY_REFUSED_AFTER_MS - 1_000)
        assertEquals("No other format was sent", 1, relay.starts)
        rig.passTime(1_000)
        assertEquals("It did not begin to play", 2, relay.starts)
    }

    /**
     * The device says that it plays, then asks for its stream, from [positionMs]: the recording
     * plays on.
     */
    private fun assertPlaysOnWhenItAsksAfterSayingItPlays(positionMs: Long) {
        val starts = relay.starts
        cast.playback(CastPlayback.Playing)
        rig.passTime(0)
        assertWaitsAt(positionMs)
        relay.ask()
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.passTime(RELAY_REFUSED_AFTER_MS)
        assertEquals(PlayerStatus.Playing, status())
        assertTrue(player.wantsToPlay.value)
        assertTrue(relay.running)
        assertEquals("No other stream was sent", starts, relay.starts)
    }

    /**
     * A DLNA device may say that it plays as it takes the order to, before it asks for the stream,
     * and has nothing more to say once it does. So with each new stream.
     */
    @Test
    fun aDeviceThatSaysItPlaysBeforeItAsksGoesOnPlaying() {
        relay.sends = RelayOutput.Encoded(RecordingFormat.Aac, converted = false)
        castToASlowDevice()
        assertPlaysOnWhenItAsksAfterSayingItPlays(0)
    }

    @Test
    fun soItDoesAfterASeek() {
        relay.sends = RelayOutput.Encoded(RecordingFormat.Aac, converted = false)
        castRecording()
        relay.asksAtOnce = false
        player.seekTo(300.seconds)
        rig.runUntil { loads() == 2 && rig.exo.playbackState == Player.STATE_READY }
        assertPlaysOnWhenItAsksAfterSayingItPlays(300_000)
    }

    @Test
    fun soItDoesAfterPauseAndPlay() {
        relay.sends = RelayOutput.Encoded(RecordingFormat.Aac, converted = false)
        castRecording()
        relay.asksAtOnce = false
        player.pause()
        rig.runUntilStatus(PlayerStatus.Paused)
        val paused = rig.exo.currentPosition
        player.play()
        rig.runUntil { loads() == 2 && rig.exo.playbackState == Player.STATE_READY }
        assertPlaysOnWhenItAsksAfterSayingItPlays(paused)
    }

    /**
     * One that looks at each stream and never asks for it does not play what it is sent: after the
     * last in line the recording is paused, not left loading. Play tries them again.
     */
    @Test
    fun aDeviceThatOnlyEverLooksIsSentAllInLineAndThenTheRecordingIsPaused() =
        assertAllInLineIsSentToOneThatOnlyLooks {}

    /** It has played nothing it has not asked for, whatever it says. */
    @Test
    fun soItIsWhereTheDeviceSaysThatItPlays() = assertAllInLineIsSentToOneThatOnlyLooks {
        cast.playback(CastPlayback.Playing)
    }

    private fun assertAllInLineIsSentToOneThatOnlyLooks(says: () -> Unit) {
        relay.sends = RelayOutput.Encoded(RecordingFormat.Opus, converted = true)
        castToASlowDevice()
        val sent = mutableListOf<String?>()
        // At most three formats: what comes after them is not a fourth.
        while (status() == PlayerStatus.Connecting && sent.size < 4) {
            // It can look only at what it has been given.
            rig.holdsSoon {
                loads() > sent.size && rig.exo.playbackState == Player.STATE_READY
            }
            sent += cast.media?.contentType
            relay.reached.value = true
            says()
            rig.passTime(0)
            assertWaitsAt(0)
            rig.passTime(RELAY_REFUSED_AFTER_MS)
        }
        assertEquals(PlayerStatus.Paused, status())
        assertEquals(listOf("audio/ogg", "audio/aac", "audio/wav"), sent)
        assertFalse(player.wantsToPlay.value)
        assertFalse(relay.running)
        assertEquals("It stays with the device", FakeCastOutput.TELEVISION, cast.state.value.device)
        rig.passTime(60_000)
        assertEquals(3, loads())

        player.play()
        rig.runUntil { loads() == 4 }
        assertEquals("audio/ogg", cast.media?.contentType)
        relay.ask()
        rig.runUntilStatus(PlayerStatus.Playing)
    }

    /** The same after a seek, and after Pause and Play: each gives the device a new stream. */
    @Test
    fun theRecordingWaitsAgainAfterASeekAndAfterAPause() {
        castRecording()
        relay.asksAtOnce = false
        player.seekTo(300.seconds)
        rig.runUntil { loads() == 2 && rig.exo.playbackState == Player.STATE_READY }
        passOnBoth(10_000)
        assertWaitsAt(300_000)
        relay.ask()
        rig.runUntilStatus(PlayerStatus.Playing)
        cast.playback(CastPlayback.Playing)
        rig.passTime(0)

        player.pause()
        rig.runUntilStatus(PlayerStatus.Paused)
        val paused = rig.exo.currentPosition
        player.play()
        rig.runUntil { loads() == 3 && rig.exo.playbackState == Player.STATE_READY }
        passOnBoth(10_000)
        assertWaitsAt(paused)
        relay.ask()
        rig.runUntilStatus(PlayerStatus.Playing)
    }

    @Test
    fun pauseWhileTheRecordingWaitsStaysPaused() {
        castToASlowDevice()
        player.pause()
        assertEquals(PlayerStatus.Paused, status())
        assertFalse(player.wantsToPlay.value)
        assertFalse(relay.running)
        // The device asks all the same, too late.
        relay.ask()
        rig.passTime(60_000)
        assertEquals(PlayerStatus.Paused, status())
        assertFalse(rig.exo.playWhenReady)
        assertEquals(1, loads())
    }

    @Test
    fun aSeekWhileTheRecordingWaitsGoesToTheNewPosition() {
        castToASlowDevice()
        player.seekTo(300.seconds)
        rig.runUntil { loads() == 2 && rig.exo.playbackState == Player.STATE_READY }
        assertWaitsAt(300_000)
        relay.ask()
        rig.runUntilStatus(PlayerStatus.Playing)
        assertTrue(rig.exo.currentPosition >= 300_000)
    }

    @Test
    fun stopCastingWhileTheRecordingWaitsLeavesItPausedHere() {
        castToASlowDevice()
        cast.leave()
        rig.runUntilStatus(PlayerStatus.Paused)
        assertFalse(relay.running)
        assertFalse(rig.exo.playWhenReady)
        assertEquals(0L, rig.exo.currentPosition)
        // Play plays it here.
        player.play()
        rig.runUntilStatus(PlayerStatus.Playing)
        assertEquals(1f, rig.exo.volume)
    }

    /** A device that never asks for the stream is left, and the recording plays here, heard. */
    @Test
    fun aDeviceThatNeverReachesThePhoneIsLeftAndTheRecordingPlaysHere() {
        castToASlowDevice()
        rig.passTime(RELAY_REFUSED_AFTER_MS)
        rig.runUntilStatus(PlayerStatus.Playing)
        assertTrue("leave" in cast.calls)
        assertTrue(rig.exo.playWhenReady)
        assertEquals(1f, rig.exo.volume)
        assertFalse(relay.running)
        rig.runUntil { rig.messages.pending.value == setOf(PlayerMessage.CastingPlaysHere) }
    }

    @Test
    fun soIsOneThatSaysItPlaysAndNeverReachesThePhone() {
        castToASlowDevice()
        cast.playback(CastPlayback.Playing)
        rig.passTime(RELAY_REFUSED_AFTER_MS)
        assertTrue("leave" in cast.calls)
        rig.runUntilStatus(PlayerStatus.Playing)
        assertEquals(1f, rig.exo.volume)
    }

    /** So is one the phone has no stream for, after half a minute of tries. */
    @Test
    fun aRelayThatCannotStartEndsCastingAndTheRecordingPlaysHere() {
        relay.canStart = false
        choose()
        player.playRecording(long.id)
        rig.runUntilStatus(PlayerStatus.Connecting)
        for (waitMs in listOf(1_000L, 2_000L, 4_000L, 8_000L)) {
            rig.passTime(waitMs)
            assertWaitsAt(0)
        }
        rig.passTime(16_000)
        rig.runUntilStatus(PlayerStatus.Playing)
        assertTrue("leave" in cast.calls)
        assertEquals(0, loads())
        rig.runUntil { rig.messages.pending.value == setOf(PlayerMessage.CastingPlaysHere) }
    }

    /** As where the recording cannot be converted: the relay tries again, and it still waits. */
    @Test
    fun aRelayThatEndsWhileTheRecordingWaitsIsStartedAgainFromThere() {
        relay.asksAtOnce = false
        relay.endsAtOnce = true
        choose()
        player.playRecording(long.id)
        rig.runUntil { relay.starts == 1 && rig.exo.playbackState == Player.STATE_READY }
        rig.passTime(0)
        relay.endsAtOnce = false
        // Its time to know what it sends, and the wait before the next try.
        rig.passTime(RELAY_KNOWN_WITHIN_MS)
        rig.passTime(FIRST_WAIT_MS)
        rig.runUntil { loads() == 1 && rig.exo.playbackState == Player.STATE_READY }
        assertEquals(2, relay.starts)
        assertWaitsAt(0)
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
        rig.runUntilStatus(PlayerStatus.Playing)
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

    /** The phone ended the stream itself, which is no pause there, whatever the device says. */
    @Test
    fun aStreamThatEndedByItselfIsFollowedByAnother() {
        castRecording()
        relay.end(FormatChanged)
        rig.passTime(0)
        cast.playback(CastPlayback.Idle)
        rig.passTime(1_000)
        rig.runUntil { loads() == 2 }
        assertTrue(rig.exo.playWhenReady)
    }

    /**
     * As where the phone cannot convert the recording: the next in line is sent, and after the last
     * the first again, while the recording waits. Nobody paused it.
     */
    @Test
    fun aStreamThatEndsBeforeItPlaysIsFollowedByTheNextInLine() {
        relay.sends = RelayOutput.Encoded(RecordingFormat.Opus, converted = true)
        castToASlowDevice()
        val sent = mutableListOf(cast.media?.contentType)
        repeat(3) {
            relay.end(ConversionFailed)
            // Longer than the wait of any of the three.
            rig.passTime(4 * FIRST_WAIT_MS)
            rig.runUntil {
                loads() == sent.size + 1 && rig.exo.playbackState == Player.STATE_READY
            }
            sent += cast.media?.contentType
            assertWaitsAt(0)
        }
        assertEquals(listOf("audio/ogg", "audio/aac", "audio/wav", "audio/ogg"), sent)
    }

    /** While its picture is fetched, and then while the device plays it. */
    @Test
    fun aConversionThatFailsIsFollowedByTheNextInLineWheneverItFails() {
        val picture = CompletableDeferred<ByteArray?>()
        rig.castPicture = { picture.await() }
        relay.sends = RelayOutput.Encoded(RecordingFormat.Opus, converted = true)
        choose()
        player.playRecording(long.id)
        rig.runUntil { relay.running }
        rig.passTime(0)
        assertEquals("Its picture is waited for", 0, loads())
        relay.end(ConversionFailed)
        picture.complete(null)
        rig.passTime(FIRST_WAIT_MS)
        rig.runUntil { loads() == 1 }
        assertEquals("audio/aac", cast.media?.contentType)

        rig.runUntilStatus(PlayerStatus.Playing)
        cast.playback(CastPlayback.Playing)
        rig.passTime(RELAY_PLAYS_AFTER_MS)
        relay.end(ConversionFailed)
        rig.passTime(FIRST_WAIT_MS)
        rig.runUntil { loads() == 2 }
        assertEquals("audio/wav", cast.media?.contentType)
        rig.runUntilStatus(PlayerStatus.Playing)
    }

    /** The recording has ended here, and does not start again for its last sound that failed. */
    @Test
    fun aStreamThatEndsByItselfAfterTheRecordingsEndIsNotFollowedByAnother() {
        castRecording(saved(9, times = 20))
        rig.runUntil {
            rig.exo.playbackState == Player.STATE_ENDED && status() == PlayerStatus.Paused
        }
        relay.end(ConversionFailed)
        rig.passTime(60_000)
        assertEquals(1, relay.starts)
        assertEquals(1, loads())
        assertEquals(PlayerStatus.Paused, status())
        assertFalse(player.wantsToPlay.value)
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

    /** Moved to the phone in Android's output menu while it waits, it plays there, heard. */
    @Test
    fun movedToThePhoneTheRecordingThatWaitsPlaysHeard() {
        castToASlowDevice()
        cast.state.value = CastState(movedHere = true)
        rig.runUntilStatus(PlayerStatus.Playing)
        assertEquals(1f, rig.exo.volume)
        assertFalse(relay.running)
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

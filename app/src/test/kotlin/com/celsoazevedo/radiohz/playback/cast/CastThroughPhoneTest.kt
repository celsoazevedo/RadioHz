package com.celsoazevedo.radiohz.playback.cast

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.playback.GIVE_UP_AFTER_MS
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerRig
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.audio
import com.celsoazevedo.radiohz.playback.fixture
import com.celsoazevedo.radiohz.playback.repeated
import com.celsoazevedo.radiohz.testing.SampleData
import java.net.InetAddress
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.update
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Casting through the phone: it plays the station unheard, and the device plays the relay. */
@RunWith(AndroidJUnit4::class)
class CastThroughPhoneTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val cast = FakeCastOutput()
    private val relay = FakeRelay()
    private val rig = PlayerRig(cast, relay)
    private val player = rig.player
    private val station = rig.station("/live")

    init {
        rig.server.answer("/live", audio(repeated(fixture("lc.aac"), 20)))
        rig.settings.settings.update { it.copy(castThroughPhone = true) }
        rig.passTime(0)
    }

    @After fun tearDown() = rig.close()

    private fun status() = player.state.value.status

    private fun choose() {
        cast.choose(FakeCastOutput.TELEVISION)
        rig.passTime(0)
    }

    private fun loads() = cast.calls.count { it.startsWith("load") }

    /** The station playing on the television through the phone. */
    private fun castStation() {
        choose()
        player.playStation(station.id)
        rig.runUntil { cast.media != null }
        cast.playback(CastPlayback.Playing)
        rig.runUntilStatus(PlayerStatus.Playing)
    }

    @Test
    fun theDevicePlaysTheRelayAndThePhoneIsSilent() {
        choose()
        player.playStation(station.id)
        rig.runUntil { cast.media != null }
        assertEquals("http://relay.example/1", cast.media?.url)
        assertEquals("audio/aac", cast.media?.contentType)
        assertTrue(rig.exo.playWhenReady)
        assertEquals(0f, rig.exo.volume)
        assertEquals("Not until the device sounds", PlayerStatus.Connecting, status())
        cast.playback(CastPlayback.Playing)
        rig.runUntilStatus(PlayerStatus.Playing)
    }

    /**
     * The picture is the relay's: the device would fetch the logo's own address by itself, past the
     * phone's VPN, and so tell which station plays.
     */
    @Test
    fun theDeviceIsGivenTheStationsPictureByThePhone() {
        rig.stations.put(station.copy(favicon = "https://radio.example/logo.png"))
        rig.castPicture = { it.name.toByteArray() }
        castStation()
        assertEquals("http://relay.example/picture/${station.name}", cast.media?.imageUrl)
        assertEquals("About ${station.name}", cast.media?.subtitle)
    }

    /** With none, the logo's own address is not given in its place. */
    @Test
    fun withoutAPictureTheDeviceIsGivenNone() {
        rig.stations.put(station.copy(favicon = "https://radio.example/logo.png"))
        castStation()
        assertEquals(null, cast.media?.imageUrl)
    }

    /** A logo that is slow to come does not hold the station back for long. */
    @Test
    fun aPictureThatDoesNotComeIsNotWaitedForLong() {
        rig.castPicture = { awaitCancellation() }
        castStation()
        assertEquals(null, cast.media?.imageUrl)
        assertEquals(1, loads())
    }

    /** Paused while the picture was on its way, the station does not start on the device. */
    @Test
    fun aPictureThatComesAfterAPauseStartsNothing() {
        val picture = CompletableDeferred<ByteArray?>()
        rig.castPicture = { picture.await() }
        choose()
        player.playStation(station.id)
        rig.runUntil { rig.exo.isPlaying }
        player.pause()
        picture.complete(byteArrayOf(1))
        rig.passTime(0)
        assertEquals(0, loads())
    }

    /** The phone's connection goes on, and so does its recording. */
    @Test
    fun choosingADeviceKeepsTheConnectionAndTheRecording() {
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.recorder.state.value = RecordingState.Available
        player.startRecording()
        assertEquals(1f, rig.exo.volume)
        choose()
        rig.runUntil { cast.media != null }
        cast.playback(CastPlayback.Playing)
        rig.runUntilStatus(PlayerStatus.Playing)
        assertEquals(0f, rig.exo.volume)
        assertEquals(1, rig.server.requests.size)
        assertEquals(RecordingState.InProgress, player.state.value.recording)
    }

    @Test
    fun pauseStopsTheRelayAndPlayStartsAnother() {
        castStation()
        player.pause()
        rig.passTime(0)
        assertEquals("pause", cast.calls.last())
        assertFalse(relay.running)
        assertFalse(rig.exo.playWhenReady)
        assertEquals(PlayerStatus.Paused, status())
        cast.playback(CastPlayback.Paused)
        rig.passTime(0)
        player.play()
        rig.runUntil { loads() == 2 }
        assertEquals("http://relay.example/2", cast.media?.url)
    }

    @Test
    fun theTelevisionsRemotePausesThePhoneAndPlaysItAgain() {
        castStation()
        cast.playback(CastPlayback.Paused)
        rig.runUntilStatus(PlayerStatus.Paused)
        assertFalse(relay.running)
        assertFalse(rig.exo.playWhenReady)
        cast.playback(CastPlayback.Playing)
        rig.runUntil { loads() == 2 }
        cast.playback(CastPlayback.Playing)
        rig.runUntilStatus(PlayerStatus.Playing)
    }

    /** From a new start each time, as the phone's address may have changed. */
    @Test
    fun aDeviceThatDropsTheRelayIsGivenItAgainAfterWaitsThatDouble() {
        castStation()
        for ((n, wait) in listOf(1_000L, 2_000L).withIndex()) {
            cast.playback(CastPlayback.Ended)
            rig.runUntilStatus(PlayerStatus.Reconnecting)
            assertFalse(relay.running)
            rig.passTime(wait - 1)
            assertEquals(n + 1, loads())
            rig.passTime(1)
            rig.runUntil { loads() == n + 2 }
        }
        assertEquals("The phone's connection went on", 1, rig.server.requests.size)
        cast.playback(CastPlayback.Playing)
        rig.runUntilStatus(PlayerStatus.Playing)
    }

    /** What the device says after a pause, as that the stream it no longer gets has ended. */
    @Test
    fun aPausedStationIsNotSentAgainWhateverTheDeviceSays() {
        castStation()
        player.pause()
        rig.passTime(0)
        for (playback in listOf(CastPlayback.Ended, CastPlayback.Failed)) {
            cast.playback(playback)
            rig.passTime(60_000)
            assertFalse(relay.running)
        }
        assertEquals(1, loads())
        assertEquals(PlayerStatus.Paused, status())
    }

    @Test
    fun aRelayThatWaitsToBeTriedAgainIsNotHurriedByTheDevice() {
        castStation()
        cast.playback(CastPlayback.Failed)
        rig.runUntilStatus(PlayerStatus.Reconnecting)
        cast.setVolume(0.2f)
        rig.passTime(0)
        cast.playback(CastPlayback.Idle)
        rig.passTime(999)
        assertFalse(relay.running)
        assertEquals(1, loads())
        assertEquals(PlayerStatus.Reconnecting, status())
        rig.passTime(1)
        rig.runUntil { loads() == 2 }
    }

    @Test
    fun aDeviceThatNeverPlaysTheRelayIsAnErrorAfterTwoMinutes() {
        choose()
        player.playStation(station.id)
        rig.runUntil { cast.media != null }
        rig.passTime(GIVE_UP_AFTER_MS)
        rig.runUntilStatus(PlayerStatus.Error)
        assertFalse(relay.running)
        assertFalse(rig.exo.playWhenReady)
    }

    /** No address on the device's network: the relay is tried again, as Wi-Fi may come back. */
    @Test
    fun aRelayThatCannotStartIsTriedAgain() {
        relay.canStart = false
        choose()
        player.playStation(station.id)
        rig.runUntil { rig.exo.isPlaying }
        assertEquals(0, loads())
        relay.canStart = true
        rig.passTime(1_000)
        rig.runUntil { loads() == 1 }
    }

    @Test
    fun castingThatEndsLeavesThePhonePausedAndNoLongerSilent() {
        castStation()
        cast.leave()
        rig.runUntilStatus(PlayerStatus.Paused)
        assertFalse(relay.running)
        assertFalse(rig.exo.playWhenReady)
        assertEquals(1f, rig.exo.volume)
    }

    @Test
    fun aSavedRecordingIsHeardOnThePhone() {
        castStation()
        rig.recordings.put(SampleData.recordingAac)
        player.playRecording(SampleData.recordingAac.id)
        rig.runUntil { player.state.value.item is PlayerItem.SavedRecording }
        rig.runUntil { !relay.running }
        assertEquals(1f, rig.exo.volume)
        assertEquals("stop", cast.calls.last())
    }

    @Test
    fun theSettingChangesHowTheStationIsCastAtOnce() {
        castStation()
        rig.settings.settings.update { it.copy(castThroughPhone = false) }
        rig.runUntil { cast.media?.url == station.urlResolved }
        assertFalse(relay.running)
        assertFalse(rig.exo.playWhenReady)
        cast.playback(CastPlayback.Playing)
        rig.runUntilStatus(PlayerStatus.Playing)
        assertEquals(RecordingState.NotKnownYet, player.state.value.recording)

        rig.settings.settings.update { it.copy(castThroughPhone = true) }
        rig.runUntil { cast.media?.url == "http://relay.example/2" }
        assertEquals(0f, rig.exo.volume)
    }

    /** Turning it on for a station the device could not play tries it that way. */
    @Test
    fun turnedOnAfterAnErrorItPlaysTheStation() {
        rig.settings.settings.update { it.copy(castThroughPhone = false) }
        choose()
        player.playStation(station.id)
        rig.runUntil { cast.media != null }
        cast.playback(CastPlayback.Failed)
        rig.passTime(GIVE_UP_AFTER_MS)
        rig.runUntilStatus(PlayerStatus.Error)
        rig.settings.settings.update { it.copy(castThroughPhone = true) }
        rig.runUntil { cast.media?.url == "http://relay.example/1" }
    }

    /** Hands out a new address at each start, and leaves the sources as they are. */
    @OptIn(UnstableApi::class)
    private class FakeRelay : CastRelay {
        var running = false
        var canStart = true
        private var starts = 0

        override fun capture(source: MediaSource) = source

        override suspend fun start(device: InetAddress): String? {
            if (!canStart) return null
            running = true
            return "http://relay.example/${++starts}"
        }

        override fun picture(jpeg: ByteArray) =
            "http://relay.example/picture/${jpeg.decodeToString()}"

        override fun stop() {
            running = false
        }
    }
}

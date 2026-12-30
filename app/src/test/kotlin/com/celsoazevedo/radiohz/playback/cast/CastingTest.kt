package com.celsoazevedo.radiohz.playback.cast

import androidx.media3.common.DeviceInfo
import androidx.media3.common.Player
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.KeepTrying
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.playback.FRESH_DATA_WITHIN_MS
import com.celsoazevedo.radiohz.playback.GIVE_UP_AFTER_MS
import com.celsoazevedo.radiohz.playback.LONGEST_WAIT_MS
import com.celsoazevedo.radiohz.playback.PlayerMessage
import com.celsoazevedo.radiohz.playback.PlayerRig
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.SessionPlayer
import com.celsoazevedo.radiohz.playback.StreamAddress
import com.celsoazevedo.radiohz.playback.audio
import com.celsoazevedo.radiohz.playback.fixture
import com.celsoazevedo.radiohz.playback.repeated
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.update
import mockwebserver3.MockResponse
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The player with a Cast device chosen: the station plays there, and the app shows and drives it.
 */
@RunWith(AndroidJUnit4::class)
class CastingTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val cast = FakeCastOutput()
    private val rig = PlayerRig(cast)
    private val player = rig.player

    @After fun tearDown() = rig.close()

    private fun status() = player.state.value.status

    /** The station playing on the television. */
    private fun castStation(): String {
        val station = rig.station("/live")
        cast.choose(FakeCastOutput.TELEVISION)
        player.playStation(station.id)
        rig.runUntil { cast.media != null }
        assertEquals(PlayerStatus.Connecting, status())
        cast.playback(CastPlayback.Playing)
        rig.runUntilStatus(PlayerStatus.Playing)
        return station.name
    }

    @Test
    fun aStationPlaysOnTheDeviceAndNotOnThePhone() {
        val name = castStation()
        assertEquals(listOf("load $name"), cast.calls)
        assertEquals("audio/mpeg", cast.media?.contentType)
        assertFalse(rig.exo.playWhenReady)
        assertTrue(rig.server.requests.isEmpty())
        assertEquals(1, rig.serviceStarts)
        // Record is offered: it gives the device the station through the phone, which records it.
        assertEquals(RecordingState.Available, player.state.value.recording)
    }

    /**
     * Anyone can edit a station of radio-browser, and the device asks for what it is given from
     * inside the home network: the app's own rule for addresses holds for it too.
     */
    @Test
    fun theDeviceIsNeverSentToAStreamInsideTheHomeNetwork() {
        val station = rig.station("/live").copy(urlResolved = "http://192.168.1.1/goform/reboot")
        rig.stations.put(station)
        cast.choose(FakeCastOutput.TELEVISION)
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Connecting)
        rig.passTime(GIVE_UP_AFTER_MS)
        rig.runUntilStatus(PlayerStatus.Error)
        assertEquals(null, cast.media)
    }

    @Test
    fun theDeviceIsNeverSentToALogoInsideTheHomeNetwork() {
        val station = rig.station("/live").copy(favicon = "http://192.168.1.1/goform/reboot")
        rig.stations.put(station)
        cast.choose(FakeCastOutput.TELEVISION)
        player.playStation(station.id)
        rig.runUntil { cast.media != null }
        assertEquals(station.urlResolved, cast.media?.url)
        assertEquals(null, cast.media?.imageUrl)
    }

    @Test
    fun theDeviceIsGivenTheStationsLogoAndDetails() {
        val station = rig.station("/live").copy(favicon = "https://radio.example/logo.png")
        rig.stations.put(station)
        cast.choose(FakeCastOutput.TELEVISION)
        player.playStation(station.id)
        rig.runUntil { cast.media != null }
        assertEquals("https://radio.example/logo.png", cast.media?.imageUrl)
        assertEquals("About ${station.name}", cast.media?.subtitle)
    }

    /** The station before stops at once, and nothing the device says of it is the next one's. */
    @Test
    fun theNextStationIsNotShownAsPlayingWhileItIsLookedFor() {
        castStation()
        rig.passTime(0)
        val written = rig.historyWrites.size
        rig.server.answer("/missing.m3u") { MockResponse.Builder().code(404).build() }
        player.playStation(rig.station("/missing.m3u", id = "next", name = "Next").id)
        rig.runUntilStatus(PlayerStatus.Connecting)
        assertEquals("stop", cast.calls.last())
        cast.playback(CastPlayback.Playing)
        cast.setVolume(0.7f)
        rig.passTime(0)
        assertEquals(PlayerStatus.Connecting, status())
        rig.runUntil { rig.server.requests.isNotEmpty() }
        rig.passTime(0)
        assertEquals(PlayerStatus.Connecting, status())
        assertEquals(listOf("end"), rig.historyWrites.drop(written))
    }

    @Test
    fun pauseAndPlayGoToTheDevice() {
        val name = castStation()
        player.pause()
        assertEquals(PlayerStatus.Paused, status())
        assertFalse(player.wantsToPlay.value)
        cast.playback(CastPlayback.Paused)
        rig.passTime(0)
        player.play()
        rig.runUntil { cast.calls.size == 3 }
        assertEquals(listOf("load $name", "pause", "load $name"), cast.calls)
    }

    @Test
    fun theTelevisionsRemotePausesAndPlays() {
        castStation()
        cast.playback(CastPlayback.Paused)
        rig.runUntilStatus(PlayerStatus.Paused)
        assertFalse(player.wantsToPlay.value)
        // A live stream buffers again before it plays.
        cast.playback(CastPlayback.Loading)
        rig.passTime(0)
        cast.playback(CastPlayback.Playing)
        rig.runUntilStatus(PlayerStatus.Playing)
        assertTrue(player.wantsToPlay.value)
    }

    /** As a DLNA device does, which keeps the station after a stop. */
    @Test
    fun aStationStoppedThereIsPausedAndPlaysOnFromThere() {
        castStation()
        cast.playback(CastPlayback.Idle)
        rig.runUntilStatus(PlayerStatus.Paused)
        rig.passTime(GIVE_UP_AFTER_MS)
        assertEquals("It does not come back by itself", 1, cast.calls.size)
        cast.playback(CastPlayback.Playing)
        rig.runUntilStatus(PlayerStatus.Playing)
    }

    @Test
    fun playRightAfterPauseIsNotUndoneByTheDevicesLateAnswer() {
        castStation()
        player.pause()
        val held = CompletableDeferred<Unit>()
        rig.readsHeld = held
        player.play()
        rig.passTime(0)
        cast.playback(CastPlayback.Paused)
        held.complete(Unit)
        rig.runUntil { cast.calls.last().startsWith("load") }
        cast.playback(CastPlayback.Playing)
        rig.runUntilStatus(PlayerStatus.Playing)
        assertTrue(player.wantsToPlay.value)
    }

    /** The device may play on until it hears of the pause: it is paused here from now on. */
    @Test
    fun aPauseWhileTheConnectionIsLostHoldsWhateverTheDeviceStillSays() {
        castStation()
        cast.state.update { it.copy(link = CastLink.Reconnecting) }
        rig.passTime(0)
        player.pause()
        rig.passTime(0)
        assertEquals("pause", cast.calls.last())
        cast.playback(CastPlayback.Loading)
        rig.passTime(0)
        cast.playback(CastPlayback.Playing)
        rig.passTime(0)
        assertEquals(PlayerStatus.Paused, status())
        assertFalse(player.wantsToPlay.value)
        assertEquals("end", rig.historyWrites.last())
    }

    /** A station that cannot be found gives up as on the phone, though the last one played. */
    @Test
    fun aStationThatCannotBeFoundGivesUpAfterTwoMinutes() {
        castStation()
        rig.server.answer("/missing.m3u") { MockResponse.Builder().code(404).build() }
        player.playStation(rig.station("/missing.m3u", id = "next", name = "Next").id)
        rig.runUntilStatus(PlayerStatus.Connecting)
        rig.passTime(GIVE_UP_AFTER_MS)
        rig.runUntilStatus(PlayerStatus.Error)
        assertEquals("stop", cast.calls.last())
    }

    /** The device may play what this one could not, as it may be the other way round. */
    @Test
    fun aStationThatFailedIsTriedOnTheDeviceChosen() {
        rig.server.answer("/live") { MockResponse.Builder().code(404).build() }
        player.playStation(rig.station("/live").id)
        rig.runUntilStatus(PlayerStatus.Connecting)
        rig.passTime(GIVE_UP_AFTER_MS)
        rig.runUntilStatus(PlayerStatus.Error)
        cast.choose(FakeCastOutput.TELEVISION)
        rig.runUntil { cast.media != null }
        cast.playback(CastPlayback.Playing)
        rig.runUntilStatus(PlayerStatus.Playing)
    }

    /** The station given up here, with radio-browser asked for its data and not answering yet. */
    private fun giveUpAndAsk(station: Station) {
        rig.holdTheAnswer()
        rig.server.answer("/live") { MockResponse.Builder().code(404).build() }
        player.playStation(station.id)
        if (station.urlResolved.isNotEmpty()) {
            rig.runUntil { rig.server.requests.isNotEmpty() }
            rig.passTime(GIVE_UP_AFTER_MS)
        }
        rig.runUntil { rig.stations.refreshedStations.isNotEmpty() }
        assertEquals(PlayerStatus.Connecting, status())
    }

    /** Radio-browser answers, and the time the player would have waited for it passes. */
    private fun answer() {
        rig.answer()
        rig.passTime(FRESH_DATA_WITHIN_MS)
    }

    /** Until you stop it: the device is given the station at its new address, by itself. */
    @Test
    fun untilYouStopItTheDeviceIsGivenTheFreshAddress() {
        rig.settings.settings.update { it.copy(keepTrying = KeepTrying.UntilStopped) }
        cast.choose(FakeCastOutput.TELEVISION)
        val station = rig.station("/list.m3u")
        val moved = rig.move(station, "/new")
        rig.server.answer("/list.m3u") { MockResponse.Builder().code(404).build() }
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Connecting)

        rig.passTime(GIVE_UP_AFTER_MS)
        rig.runUntil { cast.media?.url == moved.urlResolved }
        cast.playback(CastPlayback.Playing)

        rig.runUntilStatus(PlayerStatus.Playing)
        assertFalse("The device is not stopped for it", "stop" in cast.calls)
    }

    /** As one that failed, it is tried on the device at once, which the answer leaves alone. */
    @Test
    fun aStationGivenUpAndAskedForIsTriedOnTheDeviceChosen() {
        val station = rig.station("/live")
        rig.move(station, "/new")
        giveUpAndAsk(station)

        cast.choose(FakeCastOutput.TELEVISION)
        rig.runUntil { cast.media != null }
        cast.playback(CastPlayback.Playing)
        rig.runUntilStatus(PlayerStatus.Playing)
        answer()

        assertEquals(PlayerStatus.Playing, status())
        assertEquals(1, cast.calls.count { it.startsWith("load") })
        assertEquals(station.urlResolved, cast.media?.url)
    }

    /** One with no address has nothing to give the device: it is asked for again. */
    @Test
    fun aDeviceChosenForAStationWithNoAddressPlaysItOnceItHasOne() {
        val station = rig.station("/live").copy(urlResolved = "")
        rig.stations.put(station)
        rig.move(station, "/new")
        giveUpAndAsk(station)

        cast.choose(FakeCastOutput.TELEVISION)
        rig.passTime(0)
        assertEquals(null, cast.media)
        answer()

        rig.runUntil { cast.media?.url == rig.server.url("/new") }
    }

    @Test
    fun castingThatEndsWhileAskingLeavesTheStationPaused() {
        cast.choose(FakeCastOutput.TELEVISION)
        val station = rig.station("/list.m3u")
        rig.holdTheAnswer()
        rig.server.answer("/list.m3u") { MockResponse.Builder().code(404).build() }
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Connecting)
        rig.passTime(GIVE_UP_AFTER_MS)
        rig.runUntil { rig.stations.refreshedStations.isNotEmpty() }
        assertEquals(PlayerStatus.Connecting, status())

        cast.fail(CastFailure.ConnectionLost)
        rig.runUntilStatus(PlayerStatus.Paused)
        answer()

        assertEquals(PlayerStatus.Paused, status())
    }

    /** Media3, which keeps the phone awake for the first try here, does nothing for a device's. */
    @Test
    fun thePhoneIsKeptAwakeForADevicesTriesButNotForEver() {
        rig.settings.settings.update { it.copy(keepTrying = KeepTrying.UntilStopped) }
        cast.choose(FakeCastOutput.TELEVISION)
        rig.server.answer("/live", audio(repeated(fixture("lc.aac"), 2)))
        player.playStation(rig.station("/live").id)
        rig.runUntil { cast.media != null }
        val until = rig.timers.elapsedRealtime() + GIVE_UP_AFTER_MS
        assertEquals("From the first try", until, player.awakeUntilMs.value)
        // Out of reach meanwhile, or the station would go through the phone.
        cast.link(CastLink.Reconnecting)
        rig.passTime(GIVE_UP_AFTER_MS)
        cast.link(CastLink.Connected)
        repeat(3) {
            cast.media = null
            cast.playback(CastPlayback.Ended)
            rig.passTime(LONGEST_WAIT_MS)
            rig.runUntil { cast.media != null }
            assertNull("The tries go on without it", player.awakeUntilMs.value)
        }
        cast.playback(CastPlayback.Playing)
        rig.runUntilStatus(PlayerStatus.Playing)
        assertNull(player.awakeUntilMs.value)
    }

    @Test
    fun aStreamThatDropsOnTheDeviceIsTriedAgain() {
        castStation()
        cast.playback(CastPlayback.Ended)
        rig.runUntilStatus(PlayerStatus.Reconnecting)
        rig.passTime(1_000)
        rig.runUntil { cast.calls.size == 2 }
        cast.playback(CastPlayback.Playing)
        rig.runUntilStatus(PlayerStatus.Playing)
    }

    /** Moved to the phone in Android's output menu, the station plays on here, as Google asks. */
    @Test
    fun movedToThePhoneTheStationPlaysOnHere() {
        rig.server.answer("/live", audio(repeated(fixture("lc.aac"), 20)))
        castStation()
        cast.state.value = CastState(movedHere = true)
        rig.runUntilStatus(PlayerStatus.Playing)
        assertTrue(rig.exo.playWhenReady)
        assertEquals(1f, rig.exo.volume)
        assertTrue(rig.messages.pending.value.isEmpty())
    }

    @Test
    fun castingThatEndsLeavesTheStationPausedOnThePhone() {
        castStation()
        cast.state.value = CastState(failure = CastFailure.ConnectionLost)
        rig.runUntilStatus(PlayerStatus.Paused)
        assertFalse(rig.exo.playWhenReady)
        assertFalse(player.wantsToPlay.value)
        rig.runUntil { rig.messages.pending.value == setOf(PlayerMessage.CastingLost) }
    }

    @Test
    fun stoppingThePlayerLeavesTheDevice() {
        castStation()
        player.stop()
        assertEquals("leave", cast.calls.last())
        assertEquals(null, player.state.value.item)
    }

    @Test
    fun theSessionIsRemoteAndItsVolumeTheDevices() {
        castStation()
        val session =
            SessionPlayer(rig.context, player, rig.artwork, rig.scope, { "On $it" }) { _, _ -> "" }
        assertEquals(DeviceInfo.PLAYBACK_TYPE_REMOTE, session.deviceInfo.playbackType)
        assertEquals(10, session.deviceVolume)
        assertEquals("On Television", session.mediaMetadata.artist)
        assertTrue(session.isCommandAvailable(Player.COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS))
        session.increaseDeviceVolume(0)
        rig.passTime(0)
        assertEquals(0.55f, cast.state.value.volume)
    }

    /** As a headset's mute key does, through Media3. */
    @Test
    fun mutingFromTheSessionDoesNothing() {
        castStation()
        val session =
            SessionPlayer(rig.context, player, rig.artwork, rig.scope, { "On $it" }) { _, _ -> "" }
        session.setDeviceMuted(true, 0)
        rig.passTime(0)
        assertEquals(PlayerStatus.Playing, status())
    }

    @Test
    fun theContentTypeComesFromTheAddressAndTheListedCodec() {
        fun type(url: String, codec: String, hls: Boolean = false) =
            castContentType(StreamAddress(url.toHttpUrl(), hls), codec)
        assertEquals("application/x-mpegURL", type("https://a.example/x.m3u8", "AAC", hls = true))
        assertEquals("audio/aac", type("https://a.example/x", "AAC+"))
        assertEquals("audio/ogg", type("https://a.example/x.opus", ""))
        assertEquals("audio/mpeg", type("https://a.example/x", "UNKNOWN"))
    }
}

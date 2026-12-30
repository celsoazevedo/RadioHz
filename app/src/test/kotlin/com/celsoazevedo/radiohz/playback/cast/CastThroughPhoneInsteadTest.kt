package com.celsoazevedo.radiohz.playback.cast

import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.KeepTrying
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.playback.CastSent
import com.celsoazevedo.radiohz.playback.DEVICE_PLAYS_WITHIN_MS
import com.celsoazevedo.radiohz.playback.FIRST_WAIT_MS
import com.celsoazevedo.radiohz.playback.FRESH_DATA_WITHIN_MS
import com.celsoazevedo.radiohz.playback.GIVE_UP_AFTER_MS
import com.celsoazevedo.radiohz.playback.HEARD_EVERY_MS
import com.celsoazevedo.radiohz.playback.PlayerMessage
import com.celsoazevedo.radiohz.playback.PlayerRig
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.RELAY_REFUSED_AFTER_MS
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.audio
import com.celsoazevedo.radiohz.playback.fixture
import com.celsoazevedo.radiohz.playback.repeated
import com.celsoazevedo.radiohz.testing.DebugLogLines
import com.celsoazevedo.radiohz.testing.SampleData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import mockwebserver3.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A device that cannot play a station by itself is given it through the phone (docs/playback.md, a
 * device that cannot play a station), with Play through this device off.
 */
@RunWith(AndroidJUnit4::class)
class CastThroughPhoneInsteadTest {
    @get:Rule val log = DebugLogLines(fromTheStart = true)

    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val cast = FakeCastOutput()
    private val relay = FakeRelay()
    private val rig = PlayerRig(cast, relay)
    private val player = rig.player
    private val station = rig.station("/live")

    init {
        rig.server.answer("/live", audio(repeated(fixture("lc.aac"), 20)))
    }

    @After fun tearDown() = rig.close()

    private fun status() = player.state.value.status

    private fun loads() = cast.calls.count { it.startsWith("load") }

    private fun throughPhone() = cast.media?.url?.startsWith("http://relay.example/") == true

    /** The station given to the device, which fetches it itself and has not played it yet. */
    private fun give() {
        cast.choose(FakeCastOutput.TELEVISION)
        player.playStation(station.id)
        rig.runUntil { cast.media != null }
        assertEquals(station.urlResolved, cast.media?.url)
    }

    private fun plays() {
        cast.playback(CastPlayback.Playing)
        rig.runUntilStatus(PlayerStatus.Playing)
    }

    /** The station goes through the phone, as the device said that it could not play it. */
    private fun failAndGoThroughPhone() {
        give()
        cast.playback(CastPlayback.Failed)
        rig.runUntil { throughPhone() }
    }

    /** Every message sent, shown or not, in order. */
    private fun sent() = log.lines("message: ")

    /** Asserts that the device is still left to fetch the station itself. */
    private fun assertLeftToTheDevice() {
        rig.passTime(0)
        assertFalse(relay.running)
        assertEquals(station.urlResolved, cast.media?.url)
        assertEquals(emptyList<String>(), sent())
    }

    /** The phone's relay can no longer be reached by the device, which had to start it again. */
    private fun loseTheWayToThePhone() {
        relay.asksAtOnce = false
        val loads = loads()
        cast.playback(CastPlayback.Ended)
        rig.passTime(1_000)
        rig.runUntil { loads() == loads + 1 }
        rig.passTime(RELAY_REFUSED_AFTER_MS)
    }

    @Test
    fun aStationTheDeviceSaysItCannotPlayGoesThroughThePhone() {
        failAndGoThroughPhone()

        assertEquals("stop", cast.calls[1])
        assertEquals(PlayerStatus.Connecting, status())
        assertTrue(rig.exo.playWhenReady)
        assertEquals("Unheard here", 0f, rig.exo.volume)
        rig.runUntil { rig.messages.pending.value == setOf(PlayerMessage.CastingThroughPhone) }
        assertEquals(
            listOf("cast: station goes through the phone instead: the device could not play it"),
            log.lines("cast: "),
        )
        plays()
        assertEquals(CastSent.Converted(RecordingFormat.Aac, 256), player.state.value.castSent)
        assertFalse("The setting stays", rig.settings.settings.value.castThroughPhone)
        rig.passTime(HEARD_EVERY_MS)
        assertEquals("One play", listOf(station.id), rig.stations.reportedPlays)
    }

    @Test
    fun onAMeteredNetworkTheMessageSaysSo() {
        rig.unmetered.value = false
        failAndGoThroughPhone()
        rig.runUntil {
            rig.messages.pending.value == setOf(PlayerMessage.CastingThroughPhoneMetered)
        }
    }

    @Test
    fun aDeviceThatLoadsForHalfAMinuteGetsTheStationThroughThePhone() {
        give()
        rig.passTime(DEVICE_PLAYS_WITHIN_MS - 1)
        assertLeftToTheDevice()
        rig.passTime(1)
        rig.runUntil { throughPhone() }
        rig.runUntil { rig.messages.pending.value == setOf(PlayerMessage.CastingThroughPhone) }
        assertEquals(
            listOf(
                "cast: station goes through the phone instead: the device did not play it in 30s",
            ),
            log.lines("cast: "),
        )
    }

    /** As a Chromecast that lost its way to the internet does: each time without sound counts. */
    @Test
    fun aDeviceThatBuffersForHalfAMinuteAfterItPlayedGetsTheStationThroughThePhone() {
        give()
        rig.passTime(DEVICE_PLAYS_WITHIN_MS - 1)
        plays()
        rig.passTime(DEVICE_PLAYS_WITHIN_MS)
        assertLeftToTheDevice()
        cast.playback(CastPlayback.Loading)
        rig.passTime(DEVICE_PLAYS_WITHIN_MS - 1)
        assertLeftToTheDevice()
        assertEquals(PlayerStatus.Reconnecting, status())
        rig.passTime(1)
        rig.runUntil { throughPhone() }
        assertEquals(PlayerStatus.Reconnecting, status())
        plays()
        rig.passTime(HEARD_EVERY_MS)
        assertEquals("One play", listOf(station.id), rig.stations.reportedPlays)
    }

    @Test
    fun theTimeWhileTheConnectionToTheDeviceIsLostDoesNotCount() {
        give()
        cast.link(CastLink.Reconnecting)
        rig.passTime(2 * DEVICE_PLAYS_WITHIN_MS)
        assertLeftToTheDevice()
        cast.link(CastLink.Connected)
        rig.passTime(DEVICE_PLAYS_WITHIN_MS - 1)
        assertLeftToTheDevice()
        rig.passTime(1)
        rig.runUntil { throughPhone() }
    }

    /** What a paused device says of the station is not that it cannot play it. */
    @Test
    fun aPausedStationStaysWithTheDevice() {
        give()
        plays()
        player.pause()
        for (playback in listOf(CastPlayback.Loading, CastPlayback.Failed)) {
            cast.playback(playback)
            rig.passTime(DEVICE_PLAYS_WITHIN_MS)
            assertLeftToTheDevice()
        }
        assertEquals(PlayerStatus.Paused, status())
    }

    /** A stream that ends has dropped: the device tries it again first. */
    @Test
    fun aStreamThatDropsIsTriedOnTheDeviceFirst() {
        give()
        plays()
        cast.playback(CastPlayback.Ended)
        rig.runUntilStatus(PlayerStatus.Reconnecting)
        assertLeftToTheDevice()
        rig.passTime(1_000)
        rig.runUntil { loads() == 2 }
        assertLeftToTheDevice()
        cast.playback(CastPlayback.Failed)
        rig.runUntil { throughPhone() }
        assertEquals(listOf(MESSAGE), sent())
    }

    /** One that ends without having played was not played, on the first try or a later one. */
    @Test
    fun aStreamThatEndsBeforeItPlayedGoesThroughThePhone() {
        give()
        cast.playback(CastPlayback.Ended)
        rig.runUntil { throughPhone() }
        assertEquals("Not tried on the device again", 2, loads())
        assertEquals(listOf(MESSAGE), sent())
    }

    @Test
    fun aStreamThatDropsAndThenEndsBeforeItPlaysGoesThroughThePhone() {
        dropAndGiveAgain()
        cast.playback(CastPlayback.Ended)
        rig.runUntil { throughPhone() }
        assertEquals(3, loads())
    }

    @Test
    fun aStreamThatDropsAndThenLoadsForHalfAMinuteGoesThroughThePhone() {
        dropAndGiveAgain()
        rig.passTime(DEVICE_PLAYS_WITHIN_MS - 1)
        assertLeftToTheDevice()
        rig.passTime(1)
        rig.runUntil { throughPhone() }
        assertEquals(3, loads())
    }

    /** The station played on the device, dropped, and was given to it directly again. */
    private fun dropAndGiveAgain() {
        give()
        plays()
        cast.playback(CastPlayback.Ended)
        rig.runUntilStatus(PlayerStatus.Reconnecting)
        rig.passTime(1_000)
        rig.runUntil { loads() == 2 }
        assertLeftToTheDevice()
    }

    @Test
    fun aPauseKeepsTheWayAndSaysNothingAgain() {
        failAndGoThroughPhone()
        plays()
        player.pause()
        cast.playback(CastPlayback.Paused)
        rig.passTime(0)
        player.play()
        rig.runUntil { cast.media?.url == "http://relay.example/2" }
        plays()
        assertEquals("Not to the device itself", 3, loads())
        assertEquals(listOf(MESSAGE), sent())
    }

    @Test
    fun theNextStationIsTheDevicesOwnAgain() {
        failAndGoThroughPhone()
        plays()
        val next = rig.station("/next", id = SampleData.meadowTalk.id)
        player.playStation(next.id)
        rig.runUntil { cast.media?.url == next.urlResolved }
        assertFalse(relay.running)
        assertFalse(rig.exo.playWhenReady)
    }

    @Test
    fun anotherDeviceTriesTheStationItself() {
        failAndGoThroughPhone()
        plays()
        cast.choose(FakeCastOutput.RECEIVER)
        rig.runUntil { cast.media?.url == station.urlResolved }
        assertFalse(relay.running)
    }

    @Test
    fun theSameDeviceChosenAgainTriesTheStationItself() {
        failAndGoThroughPhone()
        plays()
        cast.leave()
        rig.runUntilStatus(PlayerStatus.Paused)
        cast.choose(FakeCastOutput.TELEVISION)
        rig.passTime(0)
        player.play()
        rig.runUntil { cast.media?.url == station.urlResolved }
        assertFalse(relay.running)
    }

    /** Switched on, the station goes on as it is; switched off, the device fetches it again. */
    @Test
    fun switchingPlayThroughThisDeviceEndsIt() {
        failAndGoThroughPhone()
        plays()
        rig.settings.settings.update { it.copy(castThroughPhone = true) }
        rig.passTime(0)
        assertEquals("The same stream", 1, relay.starts)
        assertEquals(PlayerStatus.Playing, status())
        rig.settings.settings.update { it.copy(castThroughPhone = false) }
        rig.runUntil { cast.media?.url == station.urlResolved }
        assertFalse(relay.running)
    }

    /** As with a VPN: neither the phone nor the device has a way left to play it there. */
    @Test
    fun aDeviceThatCannotReachThePhoneEndsInTheError() {
        relay.asksAtOnce = false
        failAndGoThroughPhone()
        rig.passTime(RELAY_REFUSED_AFTER_MS - 1)
        assertEquals(PlayerStatus.Connecting, status())
        rig.passTime(1)
        assertEquals(PlayerStatus.Error, status())
        assertFalse("Casting goes on", "leave" in cast.calls)
        assertEquals(FakeCastOutput.TELEVISION, cast.state.value.device)
        assertEquals("Not given beside the phone", 2, loads())
        assertFalse(relay.running)
        assertFalse(rig.exo.playWhenReady)
        assertEquals(listOf(MESSAGE), sent())
        assertEquals("The Cast sheet offers nothing more", null, player.state.value.castSent)

        // Retry has the device try it itself, which may work by now.
        player.play()
        rig.runUntil { loads() == 3 }
        assertEquals(station.urlResolved, cast.media?.url)
        assertFalse(rig.exo.playWhenReady)
        plays()
    }

    /** A recording has more to lose than casting: the station plays on here, recording and all. */
    @Test
    fun aRecordingStartedAfterwardsGoesOnHereWhereTheDeviceLosesThePhone() {
        failAndGoThroughPhone()
        plays()
        rig.recorder.state.value = RecordingState.Available
        player.startRecording()
        assertEquals(RecordingState.InProgress, player.state.value.recording)
        loseTheWayToThePhone()
        rig.runUntil { rig.exo.volume == 1f }
        assertEquals("leave", cast.calls.last())
        assertTrue(rig.exo.playWhenReady)
        assertEquals(PlayerStatus.Playing, status())
        assertEquals(RecordingState.InProgress, player.state.value.recording)
        assertEquals("Never stopped", "start ${station.id}", rig.recorder.calls.last())
        assertEquals(listOf(MESSAGE, "message: casting_plays_here"), sent())
    }

    /** Without one, the same ends in the error, though the device had played it that way. */
    @Test
    fun aDeviceThatLosesThePhoneLaterEndsInTheError() {
        failAndGoThroughPhone()
        plays()
        loseTheWayToThePhone()
        assertEquals(PlayerStatus.Error, status())
        assertFalse("leave" in cast.calls)
        assertEquals(listOf(MESSAGE), sent())
    }

    /** No address on the device's network, as with the setting on: tried until the error. */
    @Test
    fun aRelayThatCannotStartIsTriedUntilKeepTryingForRunsOut() {
        relay.canStart = false
        give()
        cast.playback(CastPlayback.Failed)
        rig.runUntil { rig.exo.isPlaying }
        rig.passTime(GIVE_UP_AFTER_MS - 1)
        assertEquals(PlayerStatus.Connecting, status())
        rig.passTime(1)
        assertEquals(PlayerStatus.Error, status())
    }

    /** The half minute the device had is part of Keep trying for. */
    @Test
    fun whereThePhoneCannotPlayItEitherTheErrorComesAtKeepTryingFor() {
        rig.server.answer("/live") { MockResponse.Builder().code(404).build() }
        give()
        rig.passTime(DEVICE_PLAYS_WITHIN_MS)
        rig.runUntil { rig.server.requests.isNotEmpty() }
        rig.passTime(GIVE_UP_AFTER_MS - DEVICE_PLAYS_WITHIN_MS - 1)
        assertEquals(PlayerStatus.Connecting, status())
        rig.passTime(1)
        assertEquals(PlayerStatus.Error, status())
        assertEquals("The Cast sheet offers nothing more", null, player.state.value.castSent)

        // Retry has the device try it itself first, and the rule holds anew.
        rig.server.answer("/live", audio(repeated(fixture("lc.aac"), 20)))
        val loads = loads()
        player.play()
        rig.runUntil { loads() == loads + 1 }
        assertEquals(station.urlResolved, cast.media?.url)
        assertEquals(listOf(MESSAGE), sent())
        cast.playback(CastPlayback.Failed)
        rig.runUntil { throughPhone() }
        assertEquals(listOf(MESSAGE, MESSAGE), sent())
    }

    /**
     * Media3 tells of a failed connection a moment after it, and by then the player may have
     * stopped that connection and begun the next one: the failure is not the next one's.
     */
    @Test
    fun aFailureOfTheConnectionStoppedIsNotTheNextOnes() {
        rig.server.answer("/live") { MockResponse.Builder().code(404).build() }
        rig.exo.addListener(
            object : Player.Listener {
                // Before the player hears of it, which is with the last of the same events.
                override fun onPlayerError(error: PlaybackException) =
                    cast.choose(FakeCastOutput.TELEVISION)
            },
        )
        player.playStation(station.id)
        assertTrue("Given with no wait", rig.holdsSoon { cast.media != null })
        rig.runUntilMedia3HasHandledItsCommands()
        plays()
        rig.passTime(FIRST_WAIT_MS)
        assertEquals("Not tried again", PlayerStatus.Playing, status())
        assertEquals(1, loads())
    }

    /** With the player's work posted, as in the app, the change is one trying all the same. */
    @Test
    fun asInTheAppTheTryingGoesOnThroughTheChange() {
        val cast = FakeCastOutput()
        val rig = PlayerRig(cast, FakeRelay(), Dispatchers.Main)
        try {
            rig.server.answer("/live", audio(repeated(fixture("lc.aac"), 20)))
            cast.choose(FakeCastOutput.TELEVISION)
            rig.passTime(0)
            rig.player.playStation(rig.station("/live").id)
            rig.runUntil { cast.media != null && rig.player.awakeUntilMs.value != null }
            val until = rig.player.awakeUntilMs.value
            rig.passTime(0)
            rig.passTime(DEVICE_PLAYS_WITHIN_MS)
            rig.runUntil { cast.media?.url == "http://relay.example/1" }
            assertEquals(until, rig.player.awakeUntilMs.value)
            cast.playback(CastPlayback.Playing)
            rig.runUntilStatus(PlayerStatus.Playing)
        } finally {
            rig.close()
        }
    }

    /** With Until you stop it too, a device that says so late gets the station. */
    @Test
    fun aTryThatFailsAfterLongGoesThroughThePhone() {
        rig.settings.settings.update { it.copy(keepTrying = KeepTrying.UntilStopped) }
        give()
        cast.link(CastLink.Reconnecting)
        rig.passTime(GIVE_UP_AFTER_MS)
        cast.link(CastLink.Connected)
        rig.passTime(1_000)
        rig.runUntil { loads() == 2 }
        cast.playback(CastPlayback.Failed)
        rig.runUntil { throughPhone() }
        plays()
    }

    /** Offline, the phone has nothing to give: it waits, and the device tries again after. */
    @Test
    fun withoutANetworkTheDeviceTriesAgainOnceThereIsOne() {
        for (playback in listOf(CastPlayback.Failed, CastPlayback.Ended)) {
            cast.media = null
            give()
            val loads = loads()
            rig.online.value = false
            cast.playback(playback)
            rig.runUntilStatus(PlayerStatus.WaitingForNetwork)
            assertLeftToTheDevice()
            rig.online.value = true
            rig.runUntil { loads() == loads + 1 }
            assertLeftToTheDevice()
            player.pause()
            rig.passTime(0)
        }
    }

    @Test
    fun theTimeWithoutANetworkDoesNotCount() {
        give()
        rig.online.value = false
        rig.passTime(DEVICE_PLAYS_WITHIN_MS)
        assertLeftToTheDevice()
        rig.online.value = true
        rig.passTime(DEVICE_PLAYS_WITHIN_MS - 1)
        assertLeftToTheDevice()
        rig.passTime(1)
        rig.runUntil { throughPhone() }
    }

    /** Has radio-browser hold /new as the station's address by now, its answer on its way. */
    private fun move(): String {
        rig.holdTheAnswer()
        return rig.move(station, "/new").urlResolved
    }

    /** With an address not tried yet, the device tries that itself, as Retry has it do. */
    @Test
    fun theStationsFreshAddressIsTriedOnTheDeviceItself() {
        val moved = move()
        relay.asksAtOnce = false
        failAndGoThroughPhone()
        rig.passTime(RELAY_REFUSED_AFTER_MS)
        assertEquals("No error while asking", PlayerStatus.Connecting, status())
        assertFalse(relay.running)
        assertEquals(CastPlayback.Idle, cast.state.value.playback)
        assertEquals(
            rig.timers.elapsedRealtime() + FRESH_DATA_WITHIN_MS,
            player.awakeUntilMs.value,
        )

        rig.answer()
        rig.runUntil { loads() == 3 }

        assertEquals(moved, cast.media?.url)
        assertFalse(rig.exo.playWhenReady)
        plays()
        assertEquals("Once, for the first change", listOf(MESSAGE), sent())
    }

    /** The try with fresh data fails as any does, and then the error comes. */
    @Test
    fun aFreshAddressThatFailsTooOnTheDeviceIsTheError() {
        move()
        rig.server.answer("/new", audio(repeated(fixture("lc.aac"), 20)))
        relay.asksAtOnce = false
        failAndGoThroughPhone()
        rig.passTime(RELAY_REFUSED_AFTER_MS)
        rig.answer()
        rig.runUntil { loads() == 3 }

        cast.playback(CastPlayback.Failed)
        rig.runUntil { throughPhone() }
        rig.passTime(RELAY_REFUSED_AFTER_MS)

        assertEquals(PlayerStatus.Error, status())
        assertEquals(listOf(station.id), rig.stations.refreshedStations)
    }

    /** Until you stop it: the station goes on through the phone, at its new address. */
    @Test
    fun untilYouStopItTheFreshAddressGoesOnThroughThePhone() {
        rig.settings.settings.update { it.copy(keepTrying = KeepTrying.UntilStopped) }
        rig.move(station, "/new")
        rig.server.answer("/new", audio(repeated(fixture("lc.aac"), 20)))
        rig.server.answer("/live") { MockResponse.Builder().code(404).build() }
        give()
        cast.playback(CastPlayback.Failed)
        rig.runUntil { rig.server.requestsTo("/live") == 1 }
        rig.passTime(GIVE_UP_AFTER_MS)

        rig.runUntil { rig.server.requestsTo("/new") == 1 && throughPhone() }
        plays()

        assertEquals("One relay throughout", 1, relay.starts)
        assertEquals(listOf(MESSAGE), sent())
    }

    /** What is sent changed meanwhile: nothing is sent until the station is tried again. */
    @Test
    fun anotherFormatChosenWhileAskingStartsNoRelay() {
        move()
        failAndGoThroughPhone()
        rig.passTime(GIVE_UP_AFTER_MS)
        assertEquals(PlayerStatus.Connecting, status())
        assertFalse(relay.running)

        rig.settings.settings.update { it.copy(castAacBitrate = 128) }
        rig.passTime(0)

        assertFalse(relay.running)
    }

    /** Play through this device switched on meanwhile starts the station again that way. */
    @Test
    fun playThroughThisDeviceSwitchedOnWhileAskingStartsItAgain() {
        move()
        failAndGoThroughPhone()
        rig.passTime(GIVE_UP_AFTER_MS)
        val loads = loads()

        rig.settings.settings.update { it.copy(castThroughPhone = true) }
        rig.runUntil { loads() == loads + 1 }

        assertTrue(throughPhone())
        plays()
        rig.answer()
        rig.passTime(FRESH_DATA_WITHIN_MS)
        assertEquals(PlayerStatus.Playing, status())
    }

    private companion object {
        const val MESSAGE = "message: casting_through_phone"
    }
}

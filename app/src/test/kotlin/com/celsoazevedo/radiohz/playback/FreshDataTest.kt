package com.celsoazevedo.radiohz.playback

import androidx.media3.common.Player
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.paging.testing.asSnapshot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.KeepTrying
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.testing.DebugLogLines
import com.celsoazevedo.radiohz.testing.SampleData
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, live behaviour, fresh data: the player gives a station up only once it has
 * asked radio-browser for the station's data, and it tries once more, by itself, where that gives
 * it something new to try. Until then it shows as it did, connecting or reconnecting.
 */
@RunWith(AndroidJUnit4::class)
class FreshDataTest {
    @get:Rule val log = DebugLogLines(fromTheStart = true)

    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val rig = PlayerRig()
    private val player = rig.player
    private val station = rig.station("/old")

    /** Every status the player has shown, in order. */
    private val shown = mutableListOf<PlayerStatus>()

    init {
        rig.server.answer("/old", MockResponse.Builder().code(503).build())
        rig.server.answer("/new", audio(repeated(fixture("lc.aac"), 20)))
        rig.scope.launch { player.state.collect { shown += it.status } }
    }

    @After fun tearDown() = rig.close()

    private fun status() = player.state.value.status

    private fun keepTrying(value: KeepTrying) {
        rig.settings.settings.update { it.copy(keepTrying = value) }
        rig.passTime(0)
    }

    /** Plays the station until Keep trying for runs out. */
    private fun giveUp() {
        player.playStation(station.id)
        rig.runUntilStopped(1)
        rig.passTime(GIVE_UP_AFTER_MS)
    }

    /** Gives the station up with the refresh on its way. */
    private fun giveUpAndAsk() {
        rig.holdTheAnswer()
        giveUp()
        assertEquals(listOf(station.id), rig.stations.refreshedStations)
        assertEquals(PlayerStatus.Connecting, status())
    }

    private fun triedAgain() = log.lines("player: trying again")

    private fun assertNotTriedAgain() {
        rig.passTime(LONGEST_WAIT_MS)
        assertEquals(0, rig.server.requestsTo("/new"))
        assertEquals(emptyList<String>(), triedAgain())
    }

    @Test
    fun aStationThatMovedPlaysByItselfWithNoErrorBetween() {
        val moved = rig.move(station, "/new")

        giveUp()
        rig.runUntilStatus(PlayerStatus.Playing)

        assertEquals(
            listOf(PlayerStatus.Paused, PlayerStatus.Connecting, PlayerStatus.Playing),
            shown.distinct(),
        )
        assertEquals(PlayerItem.LiveStation(moved), player.state.value.item)
        assertEquals("Asked once", listOf(station.id), rig.stations.refreshedStations)
        assertEquals(
            listOf("player: trying again with the station's fresh data"),
            triedAgain(),
        )
        assertEquals("Started by the listener alone", 1, rig.serviceStarts)

        // The listener's play had not been heard yet: it is theirs, and is reported once.
        rig.passTime(40_000)
        assertEquals(listOf(station.id), rig.stations.reportedPlays)
        assertEquals(1, rig.historyWrites.count { it == "start" })
    }

    /** One heard before stays reconnecting throughout, and is one listen in History. */
    @Test
    fun aStationHeardBeforeStaysReconnectingAndIsOneListen() {
        rig.server.answer("/old") { n ->
            if (n == 1) audio(repeated(fixture("lc.aac"), 2))
            else MockResponse.Builder().code(503).build()
        }
        rig.move(station, "/new")
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.passTime(40_000)
        rig.runUntilStopped(1)
        shown.clear()

        rig.passTime(GIVE_UP_AFTER_MS)
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.passTime(40_000)

        assertEquals(listOf(PlayerStatus.Reconnecting, PlayerStatus.Playing), shown.distinct())
        runTest { assertEquals("One session", 1, rig.history.sessions().asSnapshot().size) }
        assertEquals("One report", listOf(station.id), rig.stations.reportedPlays)
    }

    @Test
    fun aStationMarkedHlsByNowIsTriedAgainAtTheSameAddress() {
        rig.stations.fresh[station.id] = station.copy(hls = true)

        giveUp()

        assertEquals(1, triedAgain().size)
        assertEquals(PlayerStatus.Connecting, status())
    }

    /** With the same addresses, in any order, or fewer, nothing is new: the error. */
    @Test
    fun theSameAddressesAreTheErrorAtOnce() {
        val both = station.copy(url = rig.server.url("/old2"))
        rig.stations.put(both)
        rig.stations.fresh[station.id] =
            both.copy(url = both.urlResolved, urlResolved = both.url, name = "Another name")

        giveUp()

        assertEquals(PlayerStatus.Error, status())
        assertEquals("Another name", player.state.value.item?.station()?.name)
        assertNotTriedAgain()
    }

    private fun PlayerItem.station() = (this as PlayerItem.LiveStation).station

    /** No answer, as from radio-browser down: the row stays as it is. */
    @Test
    fun noAnswerIsTheError() {
        giveUp()

        assertEquals(PlayerStatus.Error, status())
        assertEquals(listOf(station.id), rig.stations.refreshedStations)
        assertNotTriedAgain()
    }

    /** An answer that takes long holds the error back for 10 seconds, awake, and no longer. */
    @Test
    fun aLateAnswerIsWaitedForTenSecondsWithThePhoneAwake() {
        rig.move(station, "/new")
        giveUpAndAsk()
        val until = rig.timers.elapsedRealtime() + FRESH_DATA_WITHIN_MS
        assertEquals(until, player.awakeUntilMs.value)
        assertEquals(Player.STATE_IDLE, rig.exo.playbackState)

        rig.passTime(FRESH_DATA_WITHIN_MS - 1)
        assertEquals(PlayerStatus.Connecting, status())
        rig.passTime(1)
        assertEquals(PlayerStatus.Error, status())
        assertNull(player.awakeUntilMs.value)

        // It still updates the station, for the listener's Retry.
        rig.answer()
        assertNotTriedAgain()
        assertEquals(PlayerStatus.Error, status())
        player.play()
        rig.runUntilStatus(PlayerStatus.Playing)
    }

    /** The try with fresh data keeps the phone awake as a try to reconnect does. */
    @Test
    fun theTryHasKeepTryingForOfItsOwnAndEndsInTheError() {
        rig.move(station, "/dead")
        rig.server.answer("/dead", MockResponse.Builder().code(503).build())
        giveUp()
        rig.runUntil { rig.server.requestsTo("/dead") == 1 }
        rig.runUntilStopped()
        assertEquals(
            rig.timers.elapsedRealtime() + GIVE_UP_AFTER_MS,
            player.awakeUntilMs.value,
        )
        // Servers of radio-browser that differ must not keep the player going from one to another.
        rig.stations.fresh[station.id] = station

        rig.passTime(GIVE_UP_AFTER_MS - 1)
        assertEquals(PlayerStatus.Connecting, status())
        rig.passTime(1)

        assertEquals(PlayerStatus.Error, status())
        assertNull(player.awakeUntilMs.value)
        assertEquals("Asked once", listOf(station.id), rig.stations.refreshedStations)
        assertEquals(1, triedAgain().size)

        // Retry is the listener's, and starts it all again.
        val tries = rig.server.requests.size
        player.play()
        rig.runUntilStopped(tries + 1)
        rig.passTime(GIVE_UP_AFTER_MS)
        assertEquals(2, rig.stations.refreshedStations.size)
        assertEquals(2, triedAgain().size)
    }

    /** A station that has sounded since may be asked for again when it fails. */
    @Test
    fun soundAllowsAnotherTryLater() {
        rig.move(station, "/new")
        rig.server.answer("/new") { n ->
            if (n == 1) audio(repeated(fixture("lc.aac"), 2))
            else MockResponse.Builder().code(503).build()
        }
        giveUp()
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.runUntilStopped()
        rig.move(station, "/newer")
        rig.server.answer("/newer", audio(repeated(fixture("lc.aac"), 20)))

        rig.passTime(GIVE_UP_AFTER_MS)
        rig.runUntilStatus(PlayerStatus.Playing)

        assertEquals(1, rig.server.requestsTo("/newer"))
        assertFalse(PlayerStatus.Error in shown)
    }

    /** Nothing about a saved station is asked: its error comes at once, with no wait. */
    @Test
    fun aSavedStationIsNotWaitedFor() {
        rig.stations.put(station.copy(source = StationSource.Own))
        rig.move(station, "/new")
        rig.holdTheAnswer()

        giveUp()

        assertEquals(PlayerStatus.Error, status())
        assertNotTriedAgain()
    }

    @Test
    fun aStationWithNoAddressPlaysOnceItHasOne() {
        rig.stations.put(station.copy(urlResolved = ""))
        rig.move(station, "/new")

        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)

        assertFalse(PlayerStatus.Error in shown)
    }

    @Test
    fun aStationWithNoAddressIsTheErrorAtOnceOffline() {
        rig.stations.put(station.copy(urlResolved = ""))
        rig.holdTheAnswer()
        rig.online.value = false

        player.playStation(station.id)

        rig.runUntilStatus(PlayerStatus.Error)
    }

    @Test
    fun aPauseWhileAskingEndsIt() {
        rig.move(station, "/new")
        giveUpAndAsk()

        player.pause()
        assertNull(player.awakeUntilMs.value)
        rig.answer()

        assertEquals(PlayerStatus.Paused, status())
        rig.passTime(FRESH_DATA_WITHIN_MS)
        assertEquals(PlayerStatus.Paused, status())
        assertNotTriedAgain()
        player.play()
        rig.runUntilStatus(PlayerStatus.Playing)
    }

    @Test
    fun anotherStationWhileAskingEndsIt() {
        rig.move(station, "/new")
        val other = rig.station("/other", id = SampleData.meadowTalk.id)
        rig.server.answer("/other", audio(repeated(fixture("lc.aac"), 20)))
        giveUpAndAsk()

        player.playStation(other.id)
        rig.passTime(0)
        rig.answer()
        rig.passTime(FRESH_DATA_WITHIN_MS)

        rig.runUntilStatus(PlayerStatus.Playing)
        assertEquals(PlayerItem.LiveStation(other), player.state.value.item)
        assertNotTriedAgain()
    }

    @Test
    fun exitWhileAskingEndsIt() {
        rig.move(station, "/new")
        giveUpAndAsk()

        player.exit()
        rig.answer()

        assertNull(player.state.value.item)
        assertNull(player.awakeUntilMs.value)
        assertNotTriedAgain()
    }

    /** The network lost meanwhile is waited for, and the station tried again with it. */
    @Test
    fun theNetworkLostWhileAskingIsWaitedFor() {
        giveUpAndAsk()

        rig.online.value = false
        rig.runUntilStatus(PlayerStatus.WaitingForNetwork)
        rig.answer()
        rig.passTime(FRESH_DATA_WITHIN_MS)
        assertEquals(PlayerStatus.WaitingForNetwork, status())
        val tries = rig.server.requestsTo("/old")

        rig.online.value = true
        rig.runUntil { rig.server.requestsTo("/old") == tries + 1 }
        assertEquals(PlayerStatus.Connecting, status())
    }

    /** One with no address asks again then, as nothing else can give it one. */
    @Test
    fun aStationWithNoAddressAsksAgainOnceTheNetworkIsBack() {
        rig.stations.put(station.copy(urlResolved = ""))
        rig.holdTheAnswer()
        player.playStation(station.id)
        rig.runUntil { rig.stations.refreshedStations.isNotEmpty() }
        rig.online.value = false
        rig.runUntilStatus(PlayerStatus.WaitingForNetwork)
        rig.answer()
        rig.move(station, "/new")

        rig.online.value = true

        rig.runUntilStatus(PlayerStatus.Playing)
    }

    /** The recording ends as the player gives the station up, before the try with fresh data. */
    @Test
    fun aRecordingEndsBeforeTheTry() {
        rig.server.answer("/old") { n ->
            if (n == 1) audio(repeated(fixture("lc.aac"), 2))
            else MockResponse.Builder().code(503).build()
        }
        rig.move(station, "/new")
        rig.holdTheAnswer()
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.recorder.state.value = RecordingState.Available
        player.startRecording()
        rig.runUntilStopped(1)
        assertEquals(RecordingState.InProgress, player.state.value.recording)

        rig.passTime(GIVE_UP_AFTER_MS)

        assertEquals(PlayerStatus.Reconnecting, status())
        assertEquals("stop", rig.recorder.calls.last())
        assertEquals(RecordingState.Available, player.state.value.recording)
        rig.answer()
        rig.runUntilStatus(PlayerStatus.Playing)
        assertEquals(1, rig.recorder.calls.count { it.startsWith("start") })
    }

    /** A sleep timer that ends meanwhile pauses, as it does while the player tries. */
    @Test
    fun theSleepTimerGoesOnWhileAsking() {
        rig.move(station, "/new")
        rig.holdTheAnswer()
        player.playStation(station.id)
        rig.runUntilStopped(1)
        rig.passTime(GIVE_UP_AFTER_MS)
        assertTrue(player.wantsToPlay.value)

        player.setSleepTimer(5.seconds)
        rig.passTime(5_000)
        rig.answer()

        assertEquals(PlayerStatus.Paused, status())
        assertNotTriedAgain()
    }

    /** Plays the station with Until you stop it for the 2 minutes the phone is kept awake for. */
    private fun tryForLong() {
        keepTrying(KeepTrying.UntilStopped)
        giveUp()
    }

    /** Asserts that the tries at the stored address go on, unseen, with no wake lock. */
    private fun assertGoesOnTrying() {
        assertEquals(PlayerStatus.Connecting, status())
        assertNull(player.awakeUntilMs.value)
        val tries = rig.server.requestsTo("/old")
        rig.passTime(LONGEST_WAIT_MS)
        rig.runUntil { rig.server.requestsTo("/old") > tries }
        assertNotTriedAgain()
        assertFalse(PlayerStatus.Error in shown)
    }

    /** Until you stop it never gives a station up, and asks once it has tried for 2 minutes. */
    @Test
    fun untilYouStopItAStationThatMovedPlaysByItself() {
        val moved = rig.move(station, "/new")

        tryForLong()
        rig.runUntilStatus(PlayerStatus.Playing)

        assertEquals(
            listOf(PlayerStatus.Paused, PlayerStatus.Connecting, PlayerStatus.Playing),
            shown.distinct(),
        )
        assertEquals(PlayerItem.LiveStation(moved), player.state.value.item)
        assertEquals("Asked once", listOf(station.id), rig.stations.refreshedStations)
        assertEquals(1, triedAgain().size)
        assertTrue(rig.connections.underneath)
    }

    @Test
    fun untilYouStopItWithNothingNewTheTriesGoOn() {
        tryForLong()

        assertEquals(listOf(station.id), rig.stations.refreshedStations)
        assertGoesOnTrying()

        // The network lost and found starts the 2 minutes again.
        rig.online.value = false
        rig.runUntilStatus(PlayerStatus.WaitingForNetwork)
        rig.online.value = true
        rig.runUntilStatus(PlayerStatus.Connecting)
        rig.passTime(GIVE_UP_AFTER_MS)
        assertGoesOnTrying()
        assertEquals("Asked once", 1, rig.stations.refreshedStations.size)
    }

    /** The tries go on while the answer is waited for; one that comes late is used all the same. */
    @Test
    fun untilYouStopItTheTriesGoOnWhileAskingWithThePhoneAwakeForTenSeconds() {
        rig.move(station, "/new")
        rig.holdTheAnswer()
        tryForLong()
        assertEquals(
            rig.timers.elapsedRealtime() + FRESH_DATA_WITHIN_MS,
            player.awakeUntilMs.value,
        )
        val tries = rig.server.requestsTo("/old")
        rig.passTime(LONGEST_WAIT_MS)
        rig.runUntil { rig.server.requestsTo("/old") > tries }
        assertEquals(PlayerStatus.Connecting, status())
        assertTrue(
            "No wake lock past the 10 seconds",
            player.awakeUntilMs.value!! < rig.timers.elapsedRealtime(),
        )

        rig.answer()

        rig.runUntilStatus(PlayerStatus.Playing)
        assertEquals(1, triedAgain().size)
        assertFalse(PlayerStatus.Error in shown)
    }

    /** The new address has the 2 minutes again, awake, and is then tried without an end. */
    @Test
    fun untilYouStopItAFreshAddressThatFailsIsTriedOn() {
        rig.move(station, "/dead")
        rig.server.answer("/dead", MockResponse.Builder().code(503).build())
        tryForLong()
        rig.runUntil { rig.server.requestsTo("/dead") == 1 }
        rig.runUntilStopped()
        assertEquals(
            rig.timers.elapsedRealtime() + GIVE_UP_AFTER_MS,
            player.awakeUntilMs.value,
        )
        rig.stations.fresh[station.id] = station

        rig.passTime(GIVE_UP_AFTER_MS)
        assertNull(player.awakeUntilMs.value)
        val tries = rig.server.requestsTo("/dead")
        rig.passTime(LONGEST_WAIT_MS)
        rig.runUntil { rig.server.requestsTo("/dead") > tries }

        assertEquals("Asked once", 1, rig.stations.refreshedStations.size)
        assertEquals(1, triedAgain().size)
        assertFalse(PlayerStatus.Error in shown)
    }

    /** Offline it waits for the network, and asks 2 minutes after that is back. */
    @Test
    fun untilYouStopItNothingIsAskedOffline() {
        keepTrying(KeepTrying.UntilStopped)
        rig.move(station, "/new")
        player.playStation(station.id)
        rig.runUntilStopped(1)
        rig.online.value = false
        rig.runUntilStatus(PlayerStatus.WaitingForNetwork)
        rig.passTime(GIVE_UP_AFTER_MS * 2)
        assertEquals(emptyList<String>(), rig.stations.refreshedStations)

        rig.online.value = true
        rig.runUntilStopped(2)
        rig.passTime(GIVE_UP_AFTER_MS)

        rig.runUntilStatus(PlayerStatus.Playing)
    }

    @Test
    fun untilYouStopItNothingIsAskedOfASavedStation() {
        rig.stations.put(station.copy(source = StationSource.Own))
        rig.move(station, "/new")

        tryForLong()

        assertEquals(emptyList<String>(), rig.stations.refreshedStations)
        assertGoesOnTrying()
    }

    @Test
    fun untilYouStopItAPauseWhileAskingEndsIt() {
        rig.move(station, "/new")
        rig.holdTheAnswer()
        tryForLong()

        player.pause()
        assertNull(player.awakeUntilMs.value)
        rig.answer()

        assertEquals(PlayerStatus.Paused, status())
        assertNotTriedAgain()
        assertEquals(PlayerStatus.Paused, status())
    }

    @Test
    fun untilYouStopItAnotherStationWhileAskingEndsIt() {
        rig.move(station, "/new")
        val other = rig.station("/other", id = SampleData.meadowTalk.id)
        rig.server.answer("/other", audio(repeated(fixture("lc.aac"), 20)))
        rig.holdTheAnswer()
        tryForLong()

        player.playStation(other.id)
        rig.passTime(0)
        rig.answer()

        rig.runUntilStatus(PlayerStatus.Playing)
        assertEquals(PlayerItem.LiveStation(other), player.state.value.item)
        assertNotTriedAgain()
    }

    /** The stored address plays again before the answer: the station stays there. */
    @Test
    fun untilYouStopItSoundWhileAskingKeepsTheStationWhereItIs() {
        rig.move(station, "/new")
        rig.holdTheAnswer()
        tryForLong()
        rig.server.answer("/old", audio(repeated(fixture("lc.aac"), 20)))
        rig.passTime(LONGEST_WAIT_MS)
        rig.runUntilStatus(PlayerStatus.Playing)

        rig.answer()

        assertEquals(PlayerStatus.Playing, status())
        assertNotTriedAgain()
    }

    /** With Until you stop it a recording waits however long, and goes on at the new address. */
    @Test
    fun untilYouStopItARecordingGoesOnAtTheFreshAddress() {
        keepTrying(KeepTrying.UntilStopped)
        rig.server.answer("/old") { n ->
            if (n == 1) audio(repeated(fixture("lc.aac"), 2))
            else MockResponse.Builder().code(503).build()
        }
        rig.move(station, "/new")
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.recorder.state.value = RecordingState.Available
        player.startRecording()
        rig.runUntilStopped(1)
        shown.clear()

        rig.passTime(GIVE_UP_AFTER_MS)
        rig.runUntilStatus(PlayerStatus.Playing)

        assertEquals(1, rig.server.requestsTo("/new"))
        assertEquals(RecordingState.InProgress, player.state.value.recording)
        assertEquals("Never stopped", "start ${station.id}", rig.recorder.calls.last())
        assertEquals(listOf(PlayerStatus.Reconnecting, PlayerStatus.Playing), shown.distinct())
    }
}

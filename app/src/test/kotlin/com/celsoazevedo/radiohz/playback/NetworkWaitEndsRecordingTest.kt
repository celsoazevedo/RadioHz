package com.celsoazevedo.radiohz.playback

import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Station
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, ending a recording, against the recorder seam's fake: with Continue after a
 * pause off, the default, a recording ends, keeping its file, once the player has waited 5 minutes
 * for the network, whether or not the phone slept through them; playback goes on waiting and
 * reconnects without it. With it on, the recording waits however long. A dropped connection with
 * the network present is `RecordingAndSleepTimerTest`'s.
 */
@RunWith(AndroidJUnit4::class)
class NetworkWaitEndsRecordingTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val rig = PlayerRig()
    private val player = rig.player
    private val recorder = rig.recorder
    private val live = repeated(fixture("lc.aac"), 20)
    private lateinit var station: Station

    @After fun tearDown() = rig.close()

    /** Awake, the recording ends as the 5 minutes run out, while the player goes on waiting. */
    @Test
    fun byDefaultFiveMinutesWaitingForTheNetworkEndTheRecording() {
        recordThenLoseTheNetwork()

        rig.passTime(5.minutes.inWholeMilliseconds - 1)
        assertEquals(RecordingState.InProgress, player.state.value.recording)
        rig.passTime(1)

        assertEquals(listOf("stop"), callsSinceStart())
        assertEquals(RecordingState.Available, player.state.value.recording)
        assertEquals(PlayerStatus.WaitingForNetwork, player.state.value.status)
        rig.online.value = true
        rig.runUntilStatus(PlayerStatus.Playing)
        assertEquals("A recording started", listOf("stop"), callsSinceStart())
    }

    /**
     * Asleep, no timer runs: the network returning finds the 5 minutes passed by the clock, and the
     * recording ends before the player connects again, so nothing new reaches it.
     */
    @Test
    fun byDefaultTheNetworkReturningAfterFiveMinutesAsleepEndsTheRecordingFirst() {
        recordThenLoseTheNetwork()
        rig.timers.sleep(5.minutes.inWholeMilliseconds)
        rig.passTime(0)
        assertEquals("Android's timers slept", emptyList<String>(), callsSinceStart())
        val states = CopyOnWriteArrayList<PlayerState>()
        rig.scope.launch { player.state.collect { states += it } }

        rig.online.value = true
        rig.runUntilStatus(PlayerStatus.Playing)

        assertEquals(listOf("stop"), callsSinceStart())
        assertEquals(RecordingState.Available, player.state.value.recording)
        val withRecording = states.drop(1).filter { it.recording == RecordingState.InProgress }
        assertEquals("Reconnected while recording", emptyList<PlayerState>(), withRecording)
    }

    @Test
    fun byDefaultTheNetworkReturningJustBeforeFiveMinutesKeepsTheRecording() {
        recordThenLoseTheNetwork()
        rig.timers.sleep(5.minutes.inWholeMilliseconds - 1.seconds.inWholeMilliseconds)

        rig.online.value = true
        rig.runUntilStatus(PlayerStatus.Playing)

        assertEquals(emptyList<String>(), callsSinceStart())
        assertEquals(RecordingState.InProgress, player.state.value.recording)
    }

    /** A screen that opens after the 5 minutes passed asleep finds the recording ended. */
    @Test
    fun byDefaultAScreenThatOpensAfterFiveMinutesAsleepFindsTheRecordingEnded() {
        recordThenLoseTheNetwork()
        rig.timers.sleep(5.minutes.inWholeMilliseconds)
        rig.passTime(0)

        rig.watchProgress()
        rig.passTime(0)

        assertEquals(listOf("stop"), callsSinceStart())
        assertEquals(RecordingState.Available, player.state.value.recording)
        assertEquals(PlayerStatus.WaitingForNetwork, player.state.value.status)
    }

    @Test
    fun withContinueAfterAPauseTheRecordingWaitsForTheNetworkHoweverLong() {
        rig.continueAfterPause(true)
        recordThenLoseTheNetwork()
        rig.passTime(10.minutes.inWholeMilliseconds)
        rig.timers.sleep(20.minutes.inWholeMilliseconds)
        rig.watchProgress()
        rig.passTime(0)

        rig.online.value = true
        rig.runUntilStatus(PlayerStatus.Playing)

        assertEquals(emptyList<String>(), callsSinceStart())
        assertEquals(RecordingState.InProgress, player.state.value.recording)
    }

    /** Switched off during a wait: the 5 minutes count from the start of the wait. */
    @Test
    fun switchingContinueAfterAPauseOffDuringAWaitCountsFromItsStart() {
        rig.continueAfterPause(true)
        recordThenLoseTheNetwork()
        rig.passTime(2.minutes.inWholeMilliseconds)

        rig.continueAfterPause(false)
        rig.passTime(3.minutes.inWholeMilliseconds - 1)
        assertEquals(RecordingState.InProgress, player.state.value.recording)
        rig.passTime(1)

        assertEquals(listOf("stop"), callsSinceStart())
        assertEquals(PlayerStatus.WaitingForNetwork, player.state.value.status)
    }

    /** Switched off once a wait has passed 5 minutes, asleep: the recording ends at once. */
    @Test
    fun switchingContinueAfterAPauseOffAfterFiveMinutesWaitingEndsTheRecordingAtOnce() {
        rig.continueAfterPause(true)
        recordThenLoseTheNetwork()
        rig.timers.sleep(6.minutes.inWholeMilliseconds)
        rig.passTime(0)

        rig.continueAfterPause(false)

        assertEquals(listOf("stop"), callsSinceStart())
        assertEquals(PlayerStatus.WaitingForNetwork, player.state.value.status)
    }

    @Test
    fun switchingContinueAfterAPauseOnDuringAWaitKeepsTheRecording() {
        recordThenLoseTheNetwork()
        rig.passTime(2.minutes.inWholeMilliseconds)

        rig.continueAfterPause(true)
        rig.passTime(10.minutes.inWholeMilliseconds)
        rig.online.value = true
        rig.runUntilStatus(PlayerStatus.Playing)

        assertEquals(emptyList<String>(), callsSinceStart())
        assertEquals(RecordingState.InProgress, player.state.value.recording)
    }

    /** Each wait for the network counts from its own start. */
    @Test
    fun aSecondWaitCountsFromItsOwnStart() {
        recordThenLoseTheNetwork(shortConnections = 2)
        rig.passTime(4.minutes.inWholeMilliseconds)
        rig.online.value = true
        rig.runUntilStatus(PlayerStatus.Playing)
        loseTheNetwork(connections = 2)

        rig.passTime(4.minutes.inWholeMilliseconds)

        assertEquals(emptyList<String>(), callsSinceStart())
        assertEquals(RecordingState.InProgress, player.state.value.recording)
    }

    /** What the player asked of the recorder since it started the recording. */
    private fun callsSinceStart(): List<String> =
        recorder.calls.dropWhile { !it.startsWith("start") }.drop(1)

    /**
     * Records a station whose first [shortConnections] connections end after a moment, then loses
     * the network as the first ends: the player waits for it, and the recording waits with it.
     */
    private fun recordThenLoseTheNetwork(shortConnections: Int = 1) {
        station = rig.station("/live.aac")
        rig.server.answer("/live.aac") { n ->
            if (n <= shortConnections) audio(repeated(fixture("lc.aac"), 2)) else audio(live)
        }
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        recorder.state.value = RecordingState.Available
        player.startRecording()
        rig.runUntil { player.state.value.recording == RecordingState.InProgress }
        loseTheNetwork(connections = 1)
    }

    /**
     * Loses the network once the [connections]th connection has ended. Returns once Media3 has
     * handled what the player asked of it, so that after this nothing but the test changes the
     * player's state.
     */
    private fun loseTheNetwork(connections: Int) {
        rig.runUntilStopped(connections)
        rig.online.value = false
        rig.runUntilStatus(PlayerStatus.WaitingForNetwork)
        rig.runUntilMedia3HasHandledItsCommands()
        assertEquals(RecordingState.InProgress, player.state.value.recording)
    }
}

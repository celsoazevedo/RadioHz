package com.celsoazevedo.radiohz.playback

import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.KeepTrying
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.flow.update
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
 * docs/playback.md, live behaviour: Keep trying for, Settings › Playback, is how long the player
 * tries without sound before the error: 2 minutes, the default, 10 minutes, or Until you stop it,
 * which never shows the error and, after 2 minutes, no longer keeps the phone awake for its tries
 * nor opens a dropped connection again underneath. A choice made while it counts applies at once,
 * counting from when the trying began.
 */
@RunWith(AndroidJUnit4::class)
class KeepTryingTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val rig = PlayerRig()
    private val player = rig.player
    private val station = rig.station("/live.aac")

    /** Whether the station's tries are answered with its stream; until then, each fails. */
    @Volatile private var back = false

    @After fun tearDown() = rig.close()

    private fun keepTrying(value: KeepTrying) {
        rig.settings.settings.update { it.copy(keepTrying = value) }
        rig.passTime(0)
    }

    /** Plays the station, whose stream ends and whose every try after that fails. */
    private fun dropThenFailEveryTry() {
        rig.server.answer("/live.aac") { n ->
            if (n == 1 || back) audio(repeated(fixture("lc.aac"), 2))
            else MockResponse.Builder().code(503).build()
        }
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.runUntilStopped(1)
    }

    @Test
    fun twoMinutesByDefault() {
        dropThenFailEveryTry()

        rig.passTime(GIVE_UP_AFTER_MS - 1)
        assertEquals(PlayerStatus.Reconnecting, player.state.value.status)
        rig.passTime(1)

        assertEquals(PlayerStatus.Error, player.state.value.status)
    }

    @Test
    fun tenMinutesGivesUpAtTenMinutes() {
        keepTrying(KeepTrying.TenMinutes)
        dropThenFailEveryTry()
        val giveUpAt = rig.timers.elapsedRealtime() + 10.minutes.inWholeMilliseconds
        assertEquals("The phone is kept awake to then", giveUpAt, player.awakeUntilMs.value)

        rig.passTime(GIVE_UP_AFTER_MS)
        assertEquals(PlayerStatus.Reconnecting, player.state.value.status)
        rig.passTime(10.minutes.inWholeMilliseconds - GIVE_UP_AFTER_MS - 1)
        assertEquals(PlayerStatus.Reconnecting, player.state.value.status)
        rig.passTime(1)

        assertEquals(PlayerStatus.Error, player.state.value.status)
        assertNull(player.awakeUntilMs.value)
        rig.runUntil { rig.stations.refreshedStations == listOf(station.id) }
    }

    /**
     * Until you stop it: never the error. For the first 2 minutes the tries keep the phone awake
     * and a dropped connection opens again underneath; after them neither, the tries going on on
     * the player's timers. Sound brings both back.
     */
    @Test
    fun untilYouStopItNeverGivesUp() {
        keepTrying(KeepTrying.UntilStopped)
        dropThenFailEveryTry()
        val giveUpAt = rig.timers.elapsedRealtime() + GIVE_UP_AFTER_MS
        assertEquals(giveUpAt, player.awakeUntilMs.value)
        assertTrue(rig.connections.underneath)

        rig.passTime(GIVE_UP_AFTER_MS)
        assertEquals(PlayerStatus.Reconnecting, player.state.value.status)
        assertNull("No wake lock after 2 minutes", player.awakeUntilMs.value)
        assertFalse(rig.connections.underneath)
        // The tries go on, 30 seconds apart, for as long as the test waits.
        rig.runUntilStopped()
        val tries = rig.server.requestsTo("/live.aac")
        for (more in 1..20) {
            rig.passTime(LONGEST_WAIT_MS)
            rig.runUntilStopped(tries + more)
        }

        assertEquals(PlayerStatus.Reconnecting, player.state.value.status)
        assertEquals("Asked once", listOf(station.id), rig.stations.refreshedStations)

        back = true
        rig.passTime(LONGEST_WAIT_MS)
        rig.runUntilStatus(PlayerStatus.Playing)
        assertTrue(rig.connections.underneath)
        assertNull(player.awakeUntilMs.value)
    }

    /** A longer choice made while the trying counts: the error comes at the new time. */
    @Test
    fun aLongerChoiceWhileTryingCountsFromTheStart() {
        dropThenFailEveryTry()
        rig.passTime(90_000)

        keepTrying(KeepTrying.TenMinutes)
        rig.passTime(GIVE_UP_AFTER_MS - 90_000)
        assertEquals(PlayerStatus.Reconnecting, player.state.value.status)
        rig.passTime(10.minutes.inWholeMilliseconds - GIVE_UP_AFTER_MS - 1)
        assertEquals(PlayerStatus.Reconnecting, player.state.value.status)
        rig.passTime(1)

        assertEquals(PlayerStatus.Error, player.state.value.status)
    }

    /** A shorter choice made after it has passed: the error at once. */
    @Test
    fun aShorterChoiceAlreadyPassedIsTheErrorAtOnce() {
        keepTrying(KeepTrying.TenMinutes)
        dropThenFailEveryTry()
        rig.passTime(5.minutes.inWholeMilliseconds)
        assertEquals(PlayerStatus.Reconnecting, player.state.value.status)

        keepTrying(KeepTrying.TwoMinutes)

        rig.runUntilStatus(PlayerStatus.Error)
    }

    /** Until you stop it chosen after 2 minutes of trying: the tries go on, without a wake lock. */
    @Test
    fun untilYouStopItChosenLateGoesOnTrying() {
        keepTrying(KeepTrying.TenMinutes)
        dropThenFailEveryTry()
        rig.passTime(5.minutes.inWholeMilliseconds)

        keepTrying(KeepTrying.UntilStopped)
        rig.runUntil { !rig.connections.underneath }
        rig.passTime(10.minutes.inWholeMilliseconds)

        assertEquals(PlayerStatus.Reconnecting, player.state.value.status)
        assertNull(player.awakeUntilMs.value)
    }
}

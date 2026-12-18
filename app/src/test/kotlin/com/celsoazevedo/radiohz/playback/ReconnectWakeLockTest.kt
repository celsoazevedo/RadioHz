package com.celsoazevedo.radiohz.playback

import android.os.SystemClock
import androidx.media3.common.util.Clock
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import mockwebserver3.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowPowerManager
import org.robolectric.shadows.ShadowSystemClock

/**
 * docs/playback.md, live behaviour: while the player waits to reconnect it keeps the processor
 * awake with a wake lock of its own, from the first failed connection until sound, the error, a
 * pause, the loss of the network or Exit, and never past the moment the 2 minutes without sound run
 * out. The player's part runs on the test's clock; the wake lock's part on Robolectric's.
 */
@RunWith(AndroidJUnit4::class)
class ReconnectWakeLockTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val rig = PlayerRig()
    private val player = rig.player
    private val station = rig.station("/live.aac")
    private val live = repeated(fixture("lc.aac"), 20)
    private val short = repeated(fixture("lc.aac"), 2)
    private val failed = MockResponse.Builder().code(503).build()
    private val stalled = audio(live).newBuilder().headersDelay(1, TimeUnit.HOURS).build()

    @After fun tearDown() = rig.close()

    @Test
    fun noneWhileConnectingOrPlaying() {
        rig.server.answer("/live.aac", audio(live))

        player.playStation(station.id)
        assertNull(player.awakeUntilMs.value)
        rig.runUntilStatus(PlayerStatus.Playing)

        assertNull(player.awakeUntilMs.value)
    }

    /** Held from a drop, through every wait and try, until the 2 minutes end: then the error. */
    @Test
    fun heldThroughTheTriesUntilTheErrorAndNeverLonger() {
        rig.server.answer("/live.aac") { n ->
            when (n) {
                1 -> audio(short)
                in 2..3 -> failed
                else -> stalled
            }
        }
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.runUntilStopped(1)
        val giveUpAt = rig.timers.elapsedRealtime() + GIVE_UP_AFTER_MS
        assertEquals(giveUpAt, player.awakeUntilMs.value)

        var wait = FIRST_WAIT_MS
        var passed = 0L
        for (tries in 2..3) {
            rig.passTime(wait)
            passed += wait
            wait = waitAfterMs(wait)
            rig.runUntilStopped(tries)
            assertEquals("After try $tries", giveUpAt, player.awakeUntilMs.value)
        }
        rig.passTime(wait)
        passed += wait
        rig.runUntil { rig.server.requests.size == 4 }
        assertEquals("While a try connects", giveUpAt, player.awakeUntilMs.value)

        rig.passTime(GIVE_UP_AFTER_MS - passed - 1)
        assertEquals(giveUpAt, player.awakeUntilMs.value)
        rig.passTime(1)

        assertEquals(PlayerStatus.Error, player.state.value.status)
        assertNull(player.awakeUntilMs.value)
    }

    @Test
    fun releasedOnSound() {
        rig.server.answer("/live.aac") { n -> if (n == 1) audio(short) else audio(live) }
        player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.runUntilStopped(1)
        assertTrue(player.awakeUntilMs.value != null)

        rig.passTime(FIRST_WAIT_MS)
        rig.runUntilStatus(PlayerStatus.Playing)

        assertNull(player.awakeUntilMs.value)
    }

    /** Also when the first connection fails: the station has never played. */
    @Test
    fun releasedOnPause() {
        rig.server.answer("/live.aac", failed)
        player.playStation(station.id)
        rig.runUntilStopped(1)
        assertTrue(player.awakeUntilMs.value != null)

        player.pause()

        assertNull(player.awakeUntilMs.value)
    }

    /**
     * Waiting for the network needs no wake lock: no timer runs, and Android wakes the app when the
     * network returns. The player connects at once then, and holds one again only if that fails.
     */
    @Test
    fun releasedWhenThePhoneGoesOffline() {
        rig.server.answer("/live.aac") { n -> if (n == 1) failed else stalled }
        player.playStation(station.id)
        rig.runUntilStopped(1)
        assertTrue(player.awakeUntilMs.value != null)

        rig.online.value = false
        rig.runUntilStatus(PlayerStatus.WaitingForNetwork)
        assertNull(player.awakeUntilMs.value)

        rig.online.value = true
        rig.runUntil { rig.server.requests.size == 2 }
        assertEquals(PlayerStatus.Connecting, player.state.value.status)
        assertNull(player.awakeUntilMs.value)
    }

    @Test
    fun releasedOnExit() {
        rig.server.answer("/live.aac", failed)
        player.playStation(station.id)
        rig.runUntilStopped(1)
        assertTrue(player.awakeUntilMs.value != null)

        player.exit()

        assertNull(player.awakeUntilMs.value)
    }

    /** The wake lock follows the player, and Android ends it at the give-up time in any case. */
    @Test
    fun theWakeLockEndsAtTheGiveUpTimeWhateverHappens() {
        val until = MutableStateFlow<Long?>(null)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        keepAwakeWhileReconnecting(rig.context, until, Clock.DEFAULT, scope)
        val lock = ShadowPowerManager.getLatestWakeLock()
        assertEquals(WAKE_LOCK_TAG, shadowOf(lock).tag)
        assertFalse(lock.isHeld)

        until.value = SystemClock.elapsedRealtime() + GIVE_UP_AFTER_MS
        assertTrue(lock.isHeld)
        ShadowSystemClock.advanceBy(Duration.ofMillis(GIVE_UP_AFTER_MS))
        assertTrue(lock.isHeld)
        ShadowSystemClock.advanceBy(Duration.ofMillis(1))

        assertFalse("Ended by its time-out", lock.isHeld)
        scope.cancel()
    }

    @Test
    fun theWakeLockIsReleasedWhenNotNeededAndWhenItsScopeEnds() {
        val until = MutableStateFlow<Long?>(null)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        keepAwakeWhileReconnecting(rig.context, until, Clock.DEFAULT, scope)
        val lock = ShadowPowerManager.getLatestWakeLock()
        val giveUpAt = SystemClock.elapsedRealtime() + GIVE_UP_AFTER_MS

        until.value = giveUpAt
        assertTrue(lock.isHeld)
        until.value = null
        assertFalse(lock.isHeld)

        until.value = giveUpAt
        assertTrue(lock.isHeld)
        scope.cancel()
        assertFalse(lock.isHeld)
    }

    @Test
    fun theWakeLockIsNotTakenOnceTheGiveUpTimeHasPassed() {
        val until = MutableStateFlow<Long?>(SystemClock.elapsedRealtime())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        keepAwakeWhileReconnecting(rig.context, until, Clock.DEFAULT, scope)

        assertFalse(ShadowPowerManager.getLatestWakeLock().isHeld)
        assertEquals(0, shadowOf(ShadowPowerManager.getLatestWakeLock()).timesHeld)
        scope.cancel()
    }
}

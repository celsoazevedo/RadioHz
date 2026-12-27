package com.celsoazevedo.radiohz.wholeapp

import android.os.Process
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.testing.WholeApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The process killed while playing or paused, and what the user finds when the app opens again
 * (docs/architecture.md, start-up work; docs/data.md, history). A test cannot outlive its own
 * process, so this takes two runs of `am instrument`, without the orchestrator, which would clear
 * the database in between (docs/testing.md, whole-app emulator tests, for the commands):
 * 1. `killedWhilePlaying` or `killedWhilePaused`, with the argument `processDeath` set to `kill`:
 *    plays, then kills its own process as the system does when it needs memory. The run reports the
 *    process crashed; that is expected.
 * 2. `afterTheProcessWasKilled`, with `processDeath` set to `after`: a new process starts over the
 *    database the killed one left.
 *
 * Without the argument, as in `connectedFossDebugAndroidTest`, all three are skipped.
 */
@RunWith(AndroidJUnit4::class)
class ProcessDeathTest {
    @get:Rule val app = WholeApp()

    private val phase = InstrumentationRegistry.getArguments().getString("processDeath")

    /** Killed with a session in progress, last heard more than 30 seconds after it started. */
    @Test
    fun killedWhilePlaying() {
        assumeTrue(phase == "kill")
        val station = app.givenStation(1)
        app.openApp()
        app.connectController()
        app.play(station)
        app.waitFor("playing") { app.status() == PlayerStatus.Playing }
        app.waitFor("the notification") { app.mediaNotification() != null }
        // The last-heard time is written about once a minute; a session that would end under 30
        // seconds is dropped instead, so wait until there is one long enough to keep.
        app.waitFor("a last-heard time 30 seconds in", seconds = 90) {
            app.rows("SELECT id FROM sessions WHERE last_heard_at - started_at >= 30000").size == 1
        }

        Process.killProcess(Process.myPid())
    }

    /** Killed while paused after more than 30 seconds of sound: the session has already ended. */
    @Test
    fun killedWhilePaused() {
        assumeTrue(phase == "kill")
        val station = app.givenStation(1)
        app.openApp()
        app.connectController()
        app.play(station)
        app.waitFor("playing") { app.status() == PlayerStatus.Playing }
        Thread.sleep(35_000)
        app.onMain { app.player.pause() }
        app.waitFor("the session to end") {
            app.rows("SELECT id FROM sessions WHERE ended_at IS NOT NULL").size == 1
        }

        Process.killProcess(Process.myPid())
    }

    @Test
    fun afterTheProcessWasKilled() {
        assumeTrue(phase == "after")
        app.waitFor("no session left in progress") {
            app.rows("SELECT id FROM sessions WHERE ended_at IS NULL").isEmpty()
        }
        val session = app.rows("SELECT ended_at, last_heard_at FROM sessions").single()
        assertEquals("Ended at its last-heard time", session[1], session[0])
        assertNull("No notification left behind", app.mediaNotification())
        assertFalse("No service", app.serviceRunning())
        assertNull(app.player.state.value.item)

        val screen = app.openApp()

        app.waitFor("the app on screen") { screen.state == Lifecycle.State.RESUMED }
        app.play(app.givenStation(2))
        app.waitFor("playing") { app.status() == PlayerStatus.Playing }
    }
}

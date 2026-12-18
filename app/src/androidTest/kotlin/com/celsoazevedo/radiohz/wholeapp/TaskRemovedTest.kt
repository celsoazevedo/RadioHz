package com.celsoazevedo.radiohz.wholeapp

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.testing.WholeApp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The app's task removed from recent apps (docs/playback.md, ending a recording): playback goes on
 * while the player still wants to play, and the service stops after the user's pause. The task is
 * removed with finishAndRemoveTask, which tells the service as swiping it away does, without
 * killing the test's process.
 */
@RunWith(AndroidJUnit4::class)
class TaskRemovedTest {
    @get:Rule val app = WholeApp()

    @Test
    fun removedWhileWaitingForTheNetworkKeepsGoingAndPlaysWhenItReturns() {
        val station = app.givenStation(1)
        val screen = app.openApp()
        app.setNetwork(on = false)
        app.play(station)
        app.waitFor("waiting") { app.status() == PlayerStatus.WaitingForNetwork }

        screen.onActivity { it.finishAndRemoveTask() }
        app.holdsFor("waiting for the network, with the service", seconds = 3) {
            app.status() == PlayerStatus.WaitingForNetwork && app.serviceRunning()
        }
        app.setNetwork(on = true)

        app.waitFor("playing", seconds = 60) { app.status() == PlayerStatus.Playing }
        check(app.serviceRunning()) { "The service stopped" }
    }

    @Test
    fun removedWhilePausedStops() {
        val station = app.givenStation(1)
        val screen = app.openApp()
        app.play(station)
        app.waitFor("playing") { app.status() == PlayerStatus.Playing }
        app.onMain { app.player.pause() }
        app.waitFor("paused") { app.status() == PlayerStatus.Paused }

        screen.onActivity { it.finishAndRemoveTask() }

        app.waitFor("the service to stop") { !app.serviceRunning() }
        app.waitFor("nothing loaded") { app.player.state.value.item == null }
    }
}

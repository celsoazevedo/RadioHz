package com.celsoazevedo.radiohz.wholeapp

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.testing.WholeApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Playing without the network, and without radio-browser (docs/playback.md, live behaviour;
 * docs/data.md, playing never needs radio-browser).
 */
@RunWith(AndroidJUnit4::class)
class NoNetworkTest {
    @get:Rule val app = WholeApp()

    /**
     * With Wi-Fi and mobile data off, the player waits without trying and without an error, and
     * connects as soon as the network returns. The stream is on loopback, which works throughout,
     * so only the app's view of the network decides.
     */
    @Test
    fun withoutANetworkThePlayerWaitsAndConnectsWhenItReturns() {
        val station = app.givenStation(1)
        app.openApp()
        app.setNetwork(on = false)

        app.play(station)

        app.waitFor("waiting") { app.status() == PlayerStatus.WaitingForNetwork }
        app.holdsFor("waiting without trying", seconds = 5) {
            app.status() == PlayerStatus.WaitingForNetwork
        }
        assertEquals(0, app.streams.requestsTo("/station-1.aac"))

        app.setNetwork(on = true)

        app.waitFor("playing", seconds = 60) { app.status() == PlayerStatus.Playing }
    }

    /** The owner's key requirement: a station the app knows plays while radio-browser is down. */
    @Test
    fun aKnownStationPlaysWhenRadioBrowserIsUnreachable() {
        val station = app.givenStation(1, title = { "Artist - Song" })
        app.network.radioBrowserReachable = false
        app.openApp()

        app.play(station)

        app.waitFor("playing") { app.status() == PlayerStatus.Playing }
        app.waitFor("a track", WholeApp.SONG_SAVED_SECONDS) {
            app.rows("SELECT text FROM tracks").isNotEmpty()
        }
        assertEquals(1, app.rows("SELECT id FROM sessions").size)
        assertTrue("Nothing reached radio-browser", app.radioBrowser.requests.isEmpty())
    }
}

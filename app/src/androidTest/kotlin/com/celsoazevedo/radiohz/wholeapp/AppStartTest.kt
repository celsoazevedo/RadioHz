package com.celsoazevedo.radiohz.wholeapp

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.WholeApp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The start-up work on a real Android (docs/architecture.md, start-up work): the process starts
 * with no network use, connecting to the playback service uses none either, and the favourites
 * re-check runs once the app's screen opens. The disk-only work at start, ending sessions a killed
 * app left in progress, is shown by ProcessDeathTest.
 */
@RunWith(AndroidJUnit4::class)
class AppStartTest {
    @get:Rule val app = WholeApp()

    @Test
    fun onlyOpeningTheScreenStartsTheFavouritesRecheck() {
        val station = app.givenStation(1)
        runBlocking { app.graph.favourites.add(station.id) }
        val recheck = "/json/stations/byuuid"
        app.radioBrowser.answer(recheck, WholeApp.json("[]"))

        app.connectController()
        app.holdsFor("no request after the service was bound", seconds = 5) {
            app.radioBrowser.requests.isEmpty()
        }

        app.openApp()

        // The screen opens on Favourites, as there is one; the station search, which Stations reads
        // its lists from, is allowed too. The re-check is the one POST to its path (a GET there
        // reads one station), made once.
        fun rechecks() =
            app.radioBrowser.requests.filter {
                it.method == "POST" && it.url.encodedPath == recheck
            }
        app.waitFor("the favourites re-check") { rechecks().size == 1 }
        app.holdsFor("one favourites re-check", seconds = 2) { rechecks().size == 1 }
        assertEquals("uuids=${station.id}", rechecks().single().body?.utf8())
        val others =
            app.radioBrowser.requests.filterNot {
                it.method == "POST" && it.url.encodedPath == recheck ||
                    it.method == "GET" && it.url.encodedPath == STATION_SEARCH
            }
        assertTrue("Requests other than the re-check and the lists: $others", others.isEmpty())
    }

    private companion object {
        /** The station search, which serves every station list (docs/data.md, requests). */
        const val STATION_SEARCH = "/json/stations/search"
    }
}

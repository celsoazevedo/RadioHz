package com.celsoazevedo.radiohz.wholeapp

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.testing.LocalNetwork
import com.celsoazevedo.radiohz.testing.WholeApp
import java.util.concurrent.TimeUnit.SECONDS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * History and play reports through the real player, database and API client (docs/data.md, history
 * and play reports).
 */
@RunWith(AndroidJUnit4::class)
class HistoryTest {
    @get:Rule val app = WholeApp()

    @Test
    fun playingWritesASessionAndItsTracksToTheDatabase() {
        val station = app.givenStation(1, title = { "Artist - Song" })
        app.openApp()

        app.play(station)

        app.waitFor("a track", WholeApp.SONG_SAVED_SECONDS) {
            app.rows("SELECT text FROM tracks").isNotEmpty()
        }
        val session = app.rows("SELECT station_id, ended_at, sent_song_info FROM sessions").single()
        assertEquals(station.id, session[0])
        assertNull("In progress", session[1])
        assertEquals("1", session[2])
        val track =
            app.rows("SELECT station_id, text, artist, title, session_id FROM tracks").single()
        assertEquals(listOf(station.id, "Artist - Song", "Artist", "Song"), track.take(4))
        assertEquals(app.rows("SELECT id FROM sessions").single()[0], track[4])
    }

    /**
     * One report when the user starts the station, sent to the server discovery found, and none
     * when it resumes within the continuation window after a session long enough to keep.
     */
    @Test
    fun aPlayReportReachesRadioBrowserOncePerNewSession() {
        val station = app.givenStation(1)
        val report = "/json/url/${station.id}"
        app.openApp()

        app.play(station)

        app.waitFor("the play report") { app.radioBrowser.requestsTo(report) == 1 }
        val request = app.radioBrowser.requests.single { it.url.encodedPath == report }
        assertEquals("GET", request.method)
        assertEquals(LocalNetwork.SERVER_NAME, request.url.host)
        assertEquals("RadioHz/test", request.headers["User-Agent"])
        assertEquals(listOf(LocalNetwork.SERVER_NAME), request.handshakeServerNames)

        app.waitFor("playing") { app.status() == PlayerStatus.Playing }
        app.holdsFor("one report while it plays past 30 seconds", seconds = 32) {
            app.radioBrowser.requestsTo(report) == 1
        }
        pauseAndResume()
        app.holdsFor("one report after resuming", seconds = 3) {
            app.radioBrowser.requestsTo(report) == 1
        }
        assertEquals(1, app.rows("SELECT id FROM sessions").size)
    }

    /**
     * No second report on resuming within the continuation window, although the session was under
     * 30 seconds and so was dropped when the sound stopped.
     */
    @Test
    fun resumingAShortSessionSendsNoSecondReport() {
        val station = app.givenStation(1)
        val report = "/json/url/${station.id}"
        app.openApp()
        app.play(station)
        app.waitFor("the play report") { app.radioBrowser.requestsTo(report) == 1 }
        app.waitFor("playing") { app.status() == PlayerStatus.Playing }

        pauseAndResume()

        app.holdsFor("one report after resuming", seconds = 3) {
            app.radioBrowser.requestsTo(report) == 1
        }
    }

    private fun pauseAndResume() {
        app.onMain { app.player.pause() }
        app.waitFor("paused") { app.status() == PlayerStatus.Paused }
        app.onMain { app.player.play() }
        app.waitFor("playing again") { app.status() == PlayerStatus.Playing }
    }

    @Test
    fun aSlowPlayReportNeverDelaysPlayback() {
        val station = app.givenStation(1)
        val report = "/json/url/${station.id}"
        app.radioBrowser.answer(
            report,
            WholeApp.json(app.network.savedResponse("click.json"))
                .newBuilder()
                .headersDelay(30, SECONDS)
                .build(),
        )
        app.openApp()

        app.play(station)

        app.waitFor("the play report to arrive") { app.radioBrowser.requestsTo(report) == 1 }
        app.waitFor("playing while the report waits", seconds = 10) {
            app.status() == PlayerStatus.Playing
        }
        app.waitFor("the session") { app.rows("SELECT id FROM sessions").size == 1 }
    }
}

package com.celsoazevedo.radiohz.wholeapp

import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.db.PlayReportEntity
import com.celsoazevedo.radiohz.data.db.RefreshTimeEntity
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.testing.LocalNetwork
import com.celsoazevedo.radiohz.testing.WholeApp
import com.celsoazevedo.radiohz.ui.MainActivity
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit.SECONDS
import kotlinx.coroutines.runBlocking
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
     * A station heard for 30 seconds waits on the list. The next time the app's screen comes to the
     * front it is made ready, and a day after that, as the screen comes to the front again, its
     * report reaches the server discovery found, once. Resumed within 5 minutes the listen goes on,
     * and is not listed again. The day passes by moving the time it was made ready back.
     */
    @Test
    fun aPlayReachesRadioBrowserOnceADayLater() {
        val station = app.givenStation(1)
        val report = "/json/url/${station.id}"
        val screen = app.openApp()

        app.play(station)

        app.waitFor("playing") { app.status() == PlayerStatus.Playing }
        assertEquals(emptyList<PlayReportEntity>(), listed())
        app.waitFor("the station on the list", LISTED_SECONDS) {
            listed() == listOf(PlayReportEntity(station.id))
        }
        comeBack(screen)
        app.waitFor("the station ready") {
            listed() == listOf(PlayReportEntity(station.id, ready = true))
        }
        comeBack(screen)
        app.holdsFor("no report the same day", seconds = 3) {
            app.radioBrowser.requestsTo(report) == 0
        }

        aDayPasses()
        comeBack(screen)

        app.waitFor("the play report") { app.radioBrowser.requestsTo(report) == 1 }
        val request = app.radioBrowser.requests.single { it.url.encodedPath == report }
        assertEquals("GET", request.method)
        assertEquals(LocalNetwork.SERVER_NAME, request.url.host)
        assertEquals("RadioHz/test", request.headers["User-Agent"])
        assertEquals(listOf(LocalNetwork.SERVER_NAME), request.handshakeServerNames)
        assertEquals(emptyList<PlayReportEntity>(), listed())

        pauseAndResume()
        app.holdsFor("one listen, resumed", seconds = 32) { listed().isEmpty() }
        comeBack(screen)
        app.holdsFor("one report", seconds = 3) { app.radioBrowser.requestsTo(report) == 1 }
        assertEquals(1, app.rows("SELECT id FROM sessions").size)
    }

    /**
     * A listen under 30 seconds, whose session is dropped when the sound stops, is not listed; the
     * next, though resumed at once, is counted by itself.
     */
    @Test
    fun aShortListenIsNotListedAndTheNextIs() {
        val station = app.givenStation(1)
        app.openApp()
        app.play(station)
        app.waitFor("playing") { app.status() == PlayerStatus.Playing }

        pauseAndResume()

        app.holdsFor("nothing on the list", seconds = 20) { listed().isEmpty() }
        app.waitFor("the station on the list", LISTED_SECONDS) {
            listed() == listOf(PlayReportEntity(station.id))
        }
    }

    /** A batch whose first report the server holds, on its way as the user plays a station. */
    @Test
    fun aSlowPlayReportNeverDelaysPlayback() {
        val reported = app.givenStation(1)
        val station = app.givenStation(2)
        val report = "/json/url/${reported.id}"
        app.radioBrowser.answer(
            report,
            WholeApp.json(app.network.savedResponse("click.json"))
                .newBuilder()
                .headersDelay(30, SECONDS)
                .build(),
        )
        runBlocking {
            app.database.playReportDao().add(PlayReportEntity(reported.id, ready = true))
            app.database
                .referenceDao()
                .setRefreshTime(RefreshTimeEntity("play_reports", Instant.now()))
        }
        aDayPasses()
        app.openApp()
        app.waitFor("the play report to arrive") { app.radioBrowser.requestsTo(report) == 1 }

        app.play(station)

        app.waitFor("playing while the report waits", seconds = 10) {
            app.status() == PlayerStatus.Playing
        }
        app.waitFor("the session") { app.rows("SELECT id FROM sessions").size == 1 }
    }

    /** The stations to report, waiting or ready. */
    private fun listed() = runBlocking { app.database.playReportDao().reports() }

    /** The ready stations were made so a day before they were. */
    private fun aDayPasses() = runBlocking {
        val times = app.database.referenceDao()
        val turn = checkNotNull(times.refreshTime("play_reports"))
        times.setRefreshTime(RefreshTimeEntity("play_reports", turn - Duration.ofDays(1)))
    }

    /** The app's screen goes to the background and comes back to the front. */
    private fun comeBack(screen: ActivityScenario<MainActivity>) {
        screen.moveToState(Lifecycle.State.CREATED)
        screen.moveToState(Lifecycle.State.RESUMED)
    }

    private fun pauseAndResume() {
        app.onMain { app.player.pause() }
        app.waitFor("paused") { app.status() == PlayerStatus.Paused }
        app.onMain { app.player.play() }
        app.waitFor("playing again") { app.status() == PlayerStatus.Playing }
    }

    private companion object {
        /** The 30 seconds of a listen that counts, and room for a busy emulator. */
        const val LISTED_SECONDS = 50
    }
}

package com.celsoazevedo.radiohz.wholeapp

import android.content.ClipboardManager
import android.os.Build
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.db.StationEntity
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.testing.WholeApp
import com.celsoazevedo.radiohz.testing.chooseHistoryTab
import com.celsoazevedo.radiohz.testing.execSql
import com.celsoazevedo.radiohz.testing.inPlayer
import com.celsoazevedo.radiohz.testing.openHistory
import com.celsoazevedo.radiohz.testing.openNowPlaying
import com.celsoazevedo.radiohz.testing.openSettings
import com.celsoazevedo.radiohz.testing.playerButton
import com.celsoazevedo.radiohz.testing.sessionLine
import com.celsoazevedo.radiohz.testing.stored
import com.celsoazevedo.radiohz.testing.string
import com.celsoazevedo.radiohz.testing.tapInDialog
import com.celsoazevedo.radiohz.testing.tapWhenShown
import com.celsoazevedo.radiohz.testing.waitForNoNode
import com.celsoazevedo.radiohz.testing.waitForNode
import com.celsoazevedo.radiohz.testing.waitForText
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * History through its screens (docs/features/history.md, and docs/data.md, history): the session in
 * progress and its songs, the 30-second and 5-minute rules, Tracks with its station filter and
 * copying, and clearing from Settings (docs/features/settings-and-menu.md). The rules compare the
 * times stored in the database, so the tests arrange those times there rather than wait for them;
 * only the 60 seconds a title must stay to be saved are timed in the player, so they are waited
 * for.
 */
@RunWith(AndroidJUnit4::class)
class HistoryFlowTest {
    @get:Rule(order = 0) val app = WholeApp()

    @get:Rule(order = 1) val compose = app.composeRule()

    /**
     * While a station plays, Listening shows its session as "start - now", with no play button, and
     * counts its songs as the stream's title changes; the session's songs show newest first, each
     * with its title and artist (docs/features/history.md, Listening). Each song is saved once its
     * title has stayed 60 seconds (docs/data.md, history).
     */
    @Test
    fun theSessionInProgressShowsInListeningAndGetsItsSongs() {
        val title = AtomicReference("Artist One - Song One")
        val station = app.givenStation(1, "Tone FM", title = { title.get() })
        app.openApp()
        app.play(station)
        app.waitFor("the first song", WholeApp.SONG_SAVED_SECONDS) { tracks() == 1 }
        compose.openHistory(app, R.string.history_tab_listening)

        val start = stored(sessions().single()[1])
        compose.waitForNode(hasText("Tone FM") and hasText(app.sessionLine(start, null, true, 1)))
        compose
            .onNode(hasContentDescription(app.string(R.string.history_play_station, "Tone FM")))
            .assertDoesNotExist()

        title.set("Artist Two - Song Two")
        app.waitFor("the second song", WholeApp.SONG_SAVED_SECONDS) { tracks() == 2 }
        compose.waitForNode(hasText("Tone FM") and hasText(app.sessionLine(start, null, true, 2)))

        compose.tapWhenShown(hasText("Tone FM") and hasClickAction())
        compose.waitForNode(hasText("Song Two") and hasText("Artist Two"))
        compose.waitForNode(hasText("Song One") and hasText("Artist One"))
        assertTrue("Newest first", top("Song Two") < top("Song One"))
    }

    /**
     * A session paused under 30 seconds after it started, as arranged in its stored start once its
     * song is saved, is dropped, and its song is kept in Tracks without it; one that started over
     * 30 seconds before, as arranged in its stored start, is kept with its end time, and reads
     * "start - now" while the station paused could go on with it (docs/data.md, history). Pause and
     * Play are the mini player's.
     */
    @Test
    fun aSessionUnder30SecondsIsDroppedAndItsSongKept() {
        val station = app.givenStation(1, "Tone FM", title = { "Artist One - Song One" })
        app.openApp()
        app.play(station)
        app.waitFor("the song", WholeApp.SONG_SAVED_SECONDS) { tracks() == 1 }
        compose.openHistory(app, R.string.history_tab_listening)
        compose.waitForNode(hasText("Tone FM") and hasClickAction())

        app.execSql("UPDATE sessions SET started_at = ${System.currentTimeMillis() - 10_000}")
        pause()
        app.waitFor("the session dropped") { sessions().isEmpty() }
        compose.waitForText(app.string(R.string.history_listening_empty))
        assertEquals(listOf(listOf<String?>(null)), app.rows("SELECT session_id FROM tracks"))
        compose.chooseHistoryTab(app, R.string.history_tab_tracks)
        compose.waitForNode(hasText("Song One"))

        play()
        app.waitFor("a new session") { sessions().size == 1 }
        app.execSql("UPDATE sessions SET started_at = started_at - 40000")
        pause()

        app.waitFor("the session kept") { sessions().singleOrNull()?.get(2) != null }
        val start = sessions().single()[1]
        compose.chooseHistoryTab(app, R.string.history_tab_listening)
        // Its title did not stay 60 seconds, so this session counts as one that sent none.
        compose.waitForNode(
            hasText("Tone FM") and hasText(app.sessionLine(stored(start), null, false, 0)),
        )
    }

    /**
     * Returning to a station 4 minutes after its last session ended continues that session; 6
     * minutes after, a new one starts (docs/data.md, history). The gaps are arranged in the stored
     * times, which the rule compares; the station sends no song information.
     */
    @Test
    fun returningWithinFiveMinutesContinuesTheSession() {
        val station = app.givenStation(1, "Tone FM")
        app.openApp()
        app.play(station)
        app.waitFor("the session") { sessions().size == 1 }
        compose.openHistory(app, R.string.history_tab_listening)
        app.execSql("UPDATE sessions SET started_at = started_at - ${20 * 60_000}")
        pause()
        app.waitFor("the session ended") { sessions().single()[2] != null }

        endedAgo(minutes = 4)
        play()
        app.waitFor("the session continued") { sessions().single()[2] == null }
        val first = sessions().single()
        compose.waitForNode(
            hasText("Tone FM") and hasText(app.sessionLine(stored(first[1]), null, false, 0)),
        )

        pause()
        app.waitFor("the session ended again") { sessions().single()[2] != null }
        endedAgo(minutes = 6)
        play()
        app.waitFor("a new session") { sessions().size == 2 }

        val (newest, older) = sessions()
        assertNull(newest[2])
        assertEquals(first[0], older[0])
        compose.waitForNode(
            hasText("Tone FM") and hasText(app.sessionLine(stored(newest[1]), null, false, 0)),
        )
        compose.waitForNode(
            hasText("Tone FM") and
                hasText(app.sessionLine(stored(older[1]), stored(older[2]), false, 0)),
        )
    }

    /**
     * The player's song opens Tracks filtered to its station, with a chip naming it; clearing the
     * chip shows every song; the copy button puts "Title - Artist" on the clipboard and shows a
     * tick, and before Android 13 the app says "Copied" (docs/features/history.md, Tracks and
     * copying).
     */
    @Test
    fun tracksFilteredFromThePlayerClearedAndCopied() {
        val one = app.givenStation(1, "Tone FM", title = { "Artist One - Song One" })
        val two = app.givenStation(2, "Second FM", title = { "Artist Two - Song Two" })
        app.openApp()
        playUntilItsSong(one)
        playUntilItsSong(two)

        compose.openNowPlaying(app, "Second FM")
        compose.tapWhenShown(
            onClickLabelled(app.string(R.string.player_show_songs_played, "Second FM")),
        )

        val chip = hasText("Second FM") and onClickLabelled(app.string(R.string.clear_filter))
        compose.waitForNode(chip)
        compose.waitForNode(hasText("Song Two"))
        compose.onNode(hasText("Song One")).assertDoesNotExist()
        compose.tapWhenShown(chip)
        compose.waitForNoNode(chip)
        compose.waitForNode(hasText("Song One"))
        compose.waitForNode(hasText("Song Two"))

        val copy = hasContentDescription(app.string(R.string.history_copy_song, "Song One"))
        compose.tapWhenShown(copy)
        compose.waitForNode(
            copy and
                SemanticsMatcher.expectValue(
                    SemanticsProperties.StateDescription,
                    app.string(R.string.copied),
                ),
        )
        if (Build.VERSION.SDK_INT < 33) compose.waitForText(app.string(R.string.copied))
        val clipboard = app.application.getSystemService(ClipboardManager::class.java)
        app.waitFor("the song on the clipboard") {
            app.onMain { clipboard.primaryClip?.getItemAt(0)?.text?.toString() } ==
                "Song One - Artist One"
        }
    }

    /**
     * Settings › Delete history with Listening history alone ticked, once confirmed, deletes every
     * session but the one with sound, which goes on, and keeps the tracks without their session
     * (docs/features/settings-and-menu.md; docs/data.md, history).
     */
    @Test
    fun deletingListeningHistoryKeepsTheSessionInProgressAndTheTracks() {
        val station = givenHistory()
        compose.openHistory(app, R.string.history_tab_listening)
        compose.waitForNode(hasText("Second FM") and hasClickAction())

        compose.openSettings(app)
        deleteHistory(R.string.delete_history_listening)

        val session = sessions().single()
        assertEquals(station.id, app.rows("SELECT station_id FROM sessions").single()[0])
        assertNull(session[2])
        assertEquals(
            listOf(listOf<String?>(null), listOf(session[0])),
            app.rows("SELECT session_id FROM tracks ORDER BY played_at"),
        )
        app.keepsPlaying("playing on", seconds = 1)
        app.systemBack()
        compose.waitForNode(
            hasText("Tone FM") and hasText(app.sessionLine(stored(session[1]), null, true, 1)),
        )
        compose.waitForNoNode(hasText("Second FM"))
        compose.chooseHistoryTab(app, R.string.history_tab_tracks)
        compose.waitForNode(hasText("Song One"))
        compose.waitForNode(hasText("Song Two"))
    }

    /**
     * Settings › Delete history with Tracks alone ticked, once confirmed, deletes every song and
     * keeps the sessions, which then show their times without a count
     * (docs/features/settings-and-menu.md; docs/features/history.md, Listening and Tracks).
     */
    @Test
    fun deletingTracksKeepsTheSessions() {
        givenHistory()
        compose.openHistory(app, R.string.history_tab_tracks)
        compose.waitForNode(hasText("Song Two"))

        compose.openSettings(app)
        deleteHistory(R.string.delete_history_tracks)

        assertEquals(0, tracks())
        val (current, past) = sessions()
        app.systemBack()
        compose.waitForText(app.string(R.string.history_tracks_empty))
        compose.chooseHistoryTab(app, R.string.history_tab_listening)
        compose.waitForNode(
            hasText("Tone FM") and hasText(app.sessionLine(stored(current[1]), null, true, 0)),
        )
        compose.waitForNode(
            hasText("Second FM") and
                hasText(app.sessionLine(stored(past[1]), stored(past[2]), true, 0)),
        )
    }

    /**
     * Stores a session of "Second FM" that ended an hour ago, with the song "Song Two", and plays
     * "Tone FM" with the app open until its song "Song One" is stored. Returns "Tone FM".
     */
    private fun givenHistory(): StationEntity {
        val station = app.givenStation(1, "Tone FM", title = { "Artist One - Song One" })
        val other = app.givenStation(2, "Second FM")
        val start = System.currentTimeMillis() - 90 * 60_000
        val end = start + 30 * 60_000
        app.execSql(
            "INSERT INTO sessions (station_id, started_at, ended_at, last_heard_at, " +
                "sent_song_info) VALUES ('${other.id}', $start, $end, $end, 1)",
        )
        app.execSql(
            "INSERT INTO tracks (station_id, session_id, played_at, text, artist, title) " +
                "VALUES ('${other.id}', last_insert_rowid(), ${start + 60_000}, " +
                "'Artist Two - Song Two', 'Artist Two', 'Song Two')",
        )
        app.openApp()
        playUntilItsSong(station)
        return station
    }

    /** Plays [station], arranged through the player, until its song is stored. */
    private fun playUntilItsSong(station: StationEntity) {
        app.play(station)
        app.waitFor("the song of ${station.name}", WholeApp.SONG_SAVED_SECONDS) {
            app.rows("SELECT id FROM tracks WHERE station_id = '${station.id}'").isNotEmpty()
        }
    }

    /** Moves the stored end of the one session to [minutes] ago, as if it ended then. */
    private fun endedAgo(minutes: Int) {
        val at = System.currentTimeMillis() - minutes * 60_000
        app.execSql("UPDATE sessions SET ended_at = $at, last_heard_at = $at")
    }

    /** The sessions, newest first: ID, start, end (null while in progress). */
    private fun sessions(): List<List<String?>> =
        app.rows("SELECT id, started_at, ended_at FROM sessions ORDER BY started_at DESC")

    private fun tracks(): Int = app.rows("SELECT id FROM tracks").size

    private fun pause() {
        compose.tapWhenShown(playerButton(app, R.string.pause))
        app.waitFor("paused") { app.status() == PlayerStatus.Paused }
    }

    private fun play() {
        compose.tapWhenShown(playerButton(app, R.string.play))
        app.waitFor("playing") { app.status() == PlayerStatus.Playing }
    }

    /** Where the row showing [text] starts, from the top; not the song in the pane. */
    private fun top(text: String): Float =
        compose.onNode(hasText(text) and !inPlayer()).fetchSemanticsNode().boundsInRoot.top

    /** A node whose click action is labelled [label]. */
    private fun onClickLabelled(label: String) =
        SemanticsMatcher("click labelled $label") {
            it.config.getOrElseNullable(SemanticsActions.OnClick) { null }?.label == label
        }

    /**
     * Settings › Delete history with only [kept] of its three choices ticked: opens the window,
     * unticks the other two, deletes and confirms, and waits for "History deleted".
     */
    private fun deleteHistory(kept: Int) {
        compose.tapWhenShown(hasText(app.string(R.string.delete_history)))
        compose.waitForText(app.string(R.string.delete_history_listening))
        listOf(
                R.string.delete_history_listening,
                R.string.delete_history_tracks,
                R.string.delete_history_recordings,
            )
            .filter { it != kept }
            .forEach { compose.tapInDialog(app.string(it)) }
        compose.tapInDialog(app.string(R.string.delete))
        compose.waitForText(app.string(R.string.delete_history_confirm_title))
        compose.tapInDialog(app.string(R.string.delete))
        compose.waitForText(app.string(R.string.history_deleted))
    }
}

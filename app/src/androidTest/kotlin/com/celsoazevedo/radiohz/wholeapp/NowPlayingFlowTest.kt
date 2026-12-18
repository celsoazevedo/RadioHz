package com.celsoazevedo.radiohz.wholeapp

import android.content.Intent
import android.content.IntentFilter
import android.icu.text.MeasureFormat.FormatWidth.WIDE
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.station
import com.celsoazevedo.radiohz.testing.WholeApp
import com.celsoazevedo.radiohz.testing.assertTabSelected
import com.celsoazevedo.radiohz.testing.assumeNowPlayingPage
import com.celsoazevedo.radiohz.testing.catchActivities
import com.celsoazevedo.radiohz.testing.onPage
import com.celsoazevedo.radiohz.testing.openNowPlaying
import com.celsoazevedo.radiohz.testing.showsPage
import com.celsoazevedo.radiohz.testing.string
import com.celsoazevedo.radiohz.testing.tapTab
import com.celsoazevedo.radiohz.testing.tapWhenShown
import com.celsoazevedo.radiohz.testing.waitForNoNode
import com.celsoazevedo.radiohz.testing.waitForNode
import com.celsoazevedo.radiohz.testing.waitForText
import com.celsoazevedo.radiohz.ui.FrameTags
import com.celsoazevedo.radiohz.ui.format.formatClock
import com.celsoazevedo.radiohz.ui.format.formatDuration
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.HistoryTab
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Now playing through the real screens (docs/features/player.md): opening and closing it, the song
 * as the stream sends it, Play and Pause, the sleep timer, sharing the station, the menu's items,
 * the error after 2 minutes without sound with its Retry, and the songs played on the station.
 */
@RunWith(AndroidJUnit4::class)
class NowPlayingFlowTest {
    @get:Rule(order = 0) val app = WholeApp()

    @get:Rule(order = 1) val compose = app.composeRule()

    private val name = "Tone FM"

    /**
     * The mini player opens Now playing, which hides it and keeps the tab it was opened from
     * selected; the close button and the system's Back each return to the page underneath
     * (player.md, actions; frame-and-navigation.md, actions and states).
     */
    @Test
    fun opensFromTheMiniPlayerAndClosesWithItsButtonAndWithBack() {
        val station = app.givenStation(1, name)
        app.openApp()
        app.assumeNowPlayingPage()
        compose.showsPage(Destination.Stations)
        compose.tapTab(app, R.string.tab_favourites)
        compose.showsPage(Destination.Favourites)
        app.play(station)

        compose.openNowPlaying(app, name)

        compose.waitForNoNode(hasTestTag(FrameTags.MINI_PLAYER))
        compose.assertTabSelected(app, R.string.tab_favourites)
        compose.onNodeWithContentDescription(app.string(R.string.player_close)).performClick()
        compose.showsPage(Destination.Favourites)
        compose.assertTabSelected(app, R.string.tab_favourites)
        compose.waitForNoNode(hasTestTag(Destination.NowPlaying.toString()))

        compose.openNowPlaying(app, name)
        app.systemBack()
        compose.showsPage(Destination.Favourites)
        compose.assertTabSelected(app, R.string.tab_favourites)
        compose.waitForNoNode(hasTestTag(Destination.NowPlaying.toString()))
    }

    /**
     * The song line shows the title with the artist below, and follows the stream's song
     * information as it changes (player.md, what it shows; playback.md, song information).
     */
    @Test
    fun theSongFollowsTheStreamsSongInformation() {
        val song = AtomicReference("Artist One - Song One")
        val station = app.givenStation(1, name, title = { song.get() })
        app.openApp()
        app.play(station)
        compose.openNowPlaying(app, name)

        compose.waitForNode(onNowPlaying and hasText("Song One"))
        compose.waitForNode(onNowPlaying and hasText("Artist One"))

        song.set("Artist Two - Song Two")

        compose.waitForNode(onNowPlaying and hasText("Song Two"))
        compose.waitForNode(onNowPlaying and hasText("Artist Two"))
        compose.onNode(onNowPlaying and hasText("Song One")).assertDoesNotExist()
        compose.onNode(onNowPlaying and hasText("Artist One")).assertDoesNotExist()
    }

    /**
     * The large button pauses and plays again, and is labelled with the action it performs
     * (player.md, actions and states).
     */
    @Test
    fun theLargeButtonPausesAndPlaysAgain() {
        val station = app.givenStation(1, name)
        app.openApp()
        app.play(station)
        compose.openNowPlaying(app, name)
        app.waitFor("playing") { app.status() == PlayerStatus.Playing }
        compose.waitForNode(button(R.string.pause))

        compose.onNode(button(R.string.pause)).performClick()

        app.waitFor("paused") { app.status() == PlayerStatus.Paused }
        compose.waitForNode(button(R.string.play))
        compose.onNode(button(R.string.pause)).assertDoesNotExist()

        compose.onNode(button(R.string.play)).performClick()

        app.waitFor("playing again") { app.status() == PlayerStatus.Playing }
        compose.waitForNode(button(R.string.pause))
        compose.onNode(button(R.string.play)).assertDoesNotExist()
    }

    /**
     * The sleep timer, set from its sheet after 15 minutes, shows the time left on its button and
     * counts down in the player; the time left holds while paused, as the sheet says, and +5 min
     * adds to it; Turn off turns it off (player.md, the sleep timer; playback.md, sleep timer). The
     * shortest length is 15 minutes and the player counts on the system's clock, so its end is in
     * [theSleepTimerEndingStopsPlaybackAsPauseDoes].
     */
    @Test
    fun theSleepTimerIsSetFromItsSheetHoldsWhilePausedAndTurnsOff() {
        val station = app.givenStation(1, name)
        app.openApp()
        app.play(station)
        compose.openNowPlaying(app, name)
        app.waitFor("playing") { app.status() == PlayerStatus.Playing }

        compose.onNode(button(R.string.player_sleep_timer)).performClick()
        // The tile's text takes the form that fits the window; its description is always in full.
        val fifteen = formatDuration(app.application.resources, 15.minutes, WIDE)
        compose.waitForNode(hasContentDescription(fifteen) and isSelected())
        compose.onNode(sheetButton(R.string.player_sleep_timer_start)).performClick()

        compose.waitForNode(sleepTimerShowing(14.minutes, 15.minutes))
        assertTrue(app.player.state.value.sleepTimerSet)
        app.waitFor("the timer counting down") { sleepTimerLeft() < 15.minutes }
        assertTrue(sleepTimerLeft() > 14.minutes)
        compose.onNode(button(R.string.player_sleep_timer)).assertDoesNotExist()

        compose.onNode(button(R.string.pause)).performClick()
        app.waitFor("paused") { app.status() == PlayerStatus.Paused }
        val held = sleepTimerLeft()
        compose.waitForNode(sleepTimerShowing(held, held))
        // Long enough for a timer that counted to show a second less.
        app.holdsFor("the time left held while paused", seconds = 3) { sleepTimerLeft() == held }
        compose.onNode(sleepTimerShowing(held, held)).assertExists()

        compose.onNode(sleepTimerShowing(held, held)).performClick()
        compose.waitForNode(hasText(app.string(R.string.player_sleep_timer_held)))
        val addFive =
            app.application.resources.getQuantityString(
                R.plurals.player_sleep_timer_add_minutes,
                5,
                "5",
            )
        compose.onNode(hasContentDescription(addFive) and hasClickAction()).performClick()
        app.waitFor("five minutes added") { sleepTimerLeft() == held + 5.minutes }
        compose.onNode(sheetButton(R.string.player_sleep_timer_turn_off)).performClick()

        compose.waitForNode(button(R.string.player_sleep_timer))
        compose.onNode(sleepTimerShowing(Duration.ZERO, 15.minutes)).assertDoesNotExist()
        assertFalse(app.player.state.value.sleepTimerSet)
    }

    /**
     * When the sleep timer ends, playback stops as Pause does, the station stays loaded and the
     * timer is off, as Now playing shows (playback.md, sleep timer). The screen's shortest choice
     * is 15 minutes and the player counts on the system's clock, which a test cannot move, so the
     * timer is set through the player for 3 seconds; setting it from the screen is in
     * [theSleepTimerIsSetFromItsSheetHoldsWhilePausedAndTurnsOff].
     */
    @Test
    fun theSleepTimerEndingStopsPlaybackAsPauseDoes() {
        val station = app.givenStation(1, name)
        app.openApp()
        app.play(station)
        compose.openNowPlaying(app, name)
        app.waitFor("playing") { app.status() == PlayerStatus.Playing }

        app.onMain { app.player.setSleepTimer(3.seconds) }

        compose.waitForNode(sleepTimerShowing(1.seconds, 3.seconds))
        app.waitFor("paused by the timer", seconds = 10) { app.status() == PlayerStatus.Paused }
        compose.waitForNode(button(R.string.play))
        compose.waitForNode(button(R.string.player_sleep_timer))
        compose.onNode(onNowPlaying and hasText(name)).assertExists()
        assertEquals(station.id, app.player.state.value.item?.station?.id)
        assertFalse(app.player.state.value.sleepTimerSet)
    }

    /**
     * Menu › Visit website opens the station's website in the browser (player.md, actions); the
     * menu has no Share station.
     */
    @Test
    fun visitWebsiteOpensTheStationsWebsite() {
        val homepage = "https://tone.example/"
        val station = app.givenStation(1, name, homepage = homepage)

        val opened = chooseFromNowPlayingsMenu(R.string.player_visit_website) { app.play(station) }

        assertEquals(Intent.ACTION_VIEW, opened.action)
        assertEquals(homepage, opened.dataString)
    }

    /**
     * Menu › Station details opens the station's page over Now playing, headed by its name, with
     * its stream's address; Back returns to Now playing (player.md, station details).
     */
    @Test
    fun stationDetailsOpensOverNowPlayingAndBackReturns() {
        val station = app.givenStation(1, name)
        app.openApp()
        app.play(station)
        compose.openNowPlaying(app, name)

        compose
            .onNode(
                onNowPlaying and hasContentDescription(app.string(R.string.player_more_options)),
            )
            .performClick()
        compose.tapWhenShown(
            hasText(app.string(R.string.player_station_details)) and hasClickAction(),
        )

        compose.showsPage(Destination.StationDetails(station.id))
        compose.waitForNode(
            hasText(app.string(R.string.station_details_stream_address)) and hasText(station.url),
        )
        compose.waitForText(name)
        app.systemBack()
        compose.showsPage(Destination.NowPlaying)
    }

    /**
     * A station that gives no sound shows "Could not play this station" and Retry after 2 minutes,
     * not before; the large button offers Play; once the stream works, Retry plays it (player.md,
     * states; playback.md, live behaviour). It waits out the documented 2 minutes on the system's
     * clock, which the player counts on and a test cannot move.
     */
    @Test
    fun aStationWithoutSoundShowsTheErrorAfterTwoMinutesAndRetryPlaysItOnceItWorks() {
        val works = AtomicBoolean(false)
        val station = app.givenStation(1, name, works = { works.get() })
        app.openApp()
        app.play(station)
        compose.openNowPlaying(app, name)
        val error = onNowPlaying and hasText(app.string(R.string.player_error))
        val retry = onNowPlaying and hasContentDescription(app.string(R.string.retry_named, name))

        app.holdsFor("no error before the 2 minutes", seconds = 110) {
            app.status() != PlayerStatus.Error
        }
        compose.onNode(error).assertDoesNotExist()
        app.waitFor("the error", seconds = 20) { app.status() == PlayerStatus.Error }

        compose.waitForNode(error)
        compose.waitForNode(retry)
        compose.waitForNode(button(R.string.play))
        works.set(true)
        compose.onNode(retry).performClick()

        app.waitFor("playing after Retry") { app.status() == PlayerStatus.Playing }
        compose.waitForNoNode(error)
        compose.waitForNode(button(R.string.pause))
    }

    /**
     * The song opens History › Tracks filtered to the station, which its chip names, with the song
     * in the list; Back returns to Now playing (player.md, actions).
     */
    @Test
    fun theSongOpensTracksForTheStationAndBackReturns() {
        val station = app.givenStation(1, name, title = { "Artist One - Song One" })
        app.openApp()
        app.play(station)
        compose.openNowPlaying(app, name)
        val song = onNowPlaying and hasText("Song One") and hasClickAction()
        compose.waitForNode(song)
        app.waitFor("the track stored", WholeApp.SONG_SAVED_SECONDS) {
            app.rows("SELECT id FROM tracks").isNotEmpty()
        }

        compose.onNode(song).performClick()

        val tracks = Destination.History(HistoryTab.Tracks, station.id)
        compose.showsPage(tracks)
        compose.waitForNode(onPage(tracks) and hasText(name) and hasClickAction())
        compose.waitForNode(
            onPage(tracks) and hasText(app.string(R.string.history_tab_tracks)) and isSelected(),
        )
        compose.waitForNode(onPage(tracks) and hasText("Song One"))
        compose.assertTabSelected(app, R.string.tab_history)

        app.systemBack()

        compose.showsPage(Destination.NowPlaying)
        compose.waitForNode(song)
    }

    private val onNowPlaying = onPage(Destination.NowPlaying)

    /** The button on Now playing labelled by [label]. */
    private fun button(label: Int) =
        onNowPlaying and hasContentDescription(app.string(label)) and hasClickAction()

    private fun sleepTimerLeft(): Duration = app.progress().sleepTimerLeft

    /** A button of the sleep timer's sheet, by its text, [id]. */
    private fun sheetButton(id: Int): SemanticsMatcher =
        hasText(app.string(id)) and hasClickAction()

    /**
     * The sleep timer button showing a time left from [least] to [most], in whole seconds, as its
     * label reads it ("Sleep timer: 14:59 left").
     */
    private fun sleepTimerShowing(least: Duration, most: Duration): SemanticsMatcher {
        val locale = app.application.resources.configuration.locales[0]
        val labels =
            (least.inWholeSeconds..most.inWholeSeconds)
                .map {
                    app.string(R.string.player_sleep_timer_left, formatClock(it.seconds, locale))
                }
                .toSet()
        return onNowPlaying and
            hasClickAction() and
            SemanticsMatcher("the sleep timer showing $least to $most") { node ->
                node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any {
                    it in labels
                }
            }
    }

    /**
     * Opens the app, plays as [play] arranges, opens Now playing and chooses [item] in its menu,
     * catching the screen of another app it starts; returns the intent that starts it.
     */
    private fun chooseFromNowPlayingsMenu(@StringRes item: Int, play: () -> Unit): Intent {
        app.openApp()
        play()
        compose.openNowPlaying(app, name)
        val browser =
            IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                addDataScheme("https")
            }
        val caught = app.catchActivities(browser)
        try {
            compose
                .onNode(
                    onNowPlaying and
                        hasContentDescription(app.string(R.string.player_more_options)),
                )
                .performClick()
            compose.waitForNode(hasText(app.string(R.string.menu_settings)))
            assertEquals(
                0,
                compose.onAllNodes(hasText("Share station")).fetchSemanticsNodes().size,
            )
            val choice = hasText(app.string(item)) and hasClickAction()
            compose.waitForNode(choice)
            compose.onNode(choice).performClick()
            app.waitFor("the browser") { caught.intents.isNotEmpty() }
        } finally {
            caught.stop()
        }
        return caught.intents.single()
    }
}

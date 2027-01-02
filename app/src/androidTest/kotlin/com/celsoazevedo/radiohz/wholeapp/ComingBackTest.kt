package com.celsoazevedo.radiohz.wholeapp

import android.content.res.Configuration
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.testing.WORLDWIDE_NAMES
import com.celsoazevedo.radiohz.testing.WholeApp
import com.celsoazevedo.radiohz.testing.assertHistoryTab
import com.celsoazevedo.radiohz.testing.assertTabSelected
import com.celsoazevedo.radiohz.testing.assumeNowPlayingPage
import com.celsoazevedo.radiohz.testing.assumeSessionPages
import com.celsoazevedo.radiohz.testing.backLeavesTheApp
import com.celsoazevedo.radiohz.testing.chooseFilter
import com.celsoazevedo.radiohz.testing.chooseFromMenu
import com.celsoazevedo.radiohz.testing.chooseHistoryTab
import com.celsoazevedo.radiohz.testing.endInTheBackgroundAndComeBack
import com.celsoazevedo.radiohz.testing.filterChip
import com.celsoazevedo.radiohz.testing.firstStationShown
import com.celsoazevedo.radiohz.testing.givenPastSession
import com.celsoazevedo.radiohz.testing.historyPage
import com.celsoazevedo.radiohz.testing.openFromTheLauncher
import com.celsoazevedo.radiohz.testing.openHistory
import com.celsoazevedo.radiohz.testing.openNowPlaying
import com.celsoazevedo.radiohz.testing.openPopularWorldwide
import com.celsoazevedo.radiohz.testing.openTracksFromNowPlaying
import com.celsoazevedo.radiohz.testing.popularWorldwide
import com.celsoazevedo.radiohz.testing.resizeWindow
import com.celsoazevedo.radiohz.testing.resumedActivity
import com.celsoazevedo.radiohz.testing.scrollPopularWorldwideTo
import com.celsoazevedo.radiohz.testing.searchBar
import com.celsoazevedo.radiohz.testing.searchStations
import com.celsoazevedo.radiohz.testing.showsPage
import com.celsoazevedo.radiohz.testing.showsSessionPage
import com.celsoazevedo.radiohz.testing.showsStations
import com.celsoazevedo.radiohz.testing.stationRow
import com.celsoazevedo.radiohz.testing.string
import com.celsoazevedo.radiohz.testing.tapTab
import com.celsoazevedo.radiohz.testing.tapWhenShown
import com.celsoazevedo.radiohz.testing.tracksFilter
import com.celsoazevedo.radiohz.testing.turn
import com.celsoazevedo.radiohz.testing.waitForFrameParts
import com.celsoazevedo.radiohz.testing.waitForNoNode
import com.celsoazevedo.radiohz.testing.waitForNode
import com.celsoazevedo.radiohz.ui.FrameTags
import com.celsoazevedo.radiohz.ui.format.countryName
import com.celsoazevedo.radiohz.ui.navigation.Destination
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Leaving the app and coming back, through the real screens: the phone turned on each main page,
 * the app ended in the background and opened again, and the window resized between the size classes
 * (docs/features/frame-and-navigation.md, window sizes; docs/design-system.md, adaptive layout; the
 * saved state of docs/features/stations.md, filters, and docs/features/history.md).
 *
 * The app ended in the background is stood in for by Android's "Don't keep activities"
 * ([WholeApp.keepActivities]): the screen the user leaves is destroyed with its saved state and its
 * view models cleared, and the launcher makes it again from that state. A real process death cannot
 * be made in one instrumented run, since Android force-stops an instrumented app when its process
 * dies, which removes its tasks; `ProcessDeathTest` covers the player's side in two runs.
 */
@RunWith(AndroidJUnit4::class)
class ComingBackTest {
    @get:Rule(order = 0) val app = WholeApp()

    @get:Rule(order = 1) val compose = app.composeRule()

    private val locale
        get() = app.application.resources.configuration.locales[0]

    /**
     * The stand-in for the app ended in the background works: with "Don't keep activities" on, the
     * screen the user leaves is destroyed, and the launcher makes a new one from its saved state,
     * here the Favourites tab over Stations, so Back steps to Stations and then leaves the app.
     */
    @Test
    fun endedInTheBackgroundTheScreenIsMadeAgainFromItsSavedState() {
        app.keepActivities(false)
        app.openFromTheLauncher()
        compose.showsPage(Destination.Stations)
        compose.tapTab(app, R.string.tab_favourites)
        compose.showsPage(Destination.Favourites)

        app.endInTheBackgroundAndComeBack()

        compose.showsPage(Destination.Favourites)
        compose.assertTabSelected(app, R.string.tab_favourites)
        app.systemBack()
        compose.showsStations(app)
        app.backLeavesTheApp()
    }

    /**
     * Turned sideways and back with a search on screen, Stations keeps the text in its bar and its
     * results (stations.md, filters: kept in the page's saved state).
     */
    @Test
    fun turningThePhoneKeepsTheStationsSearch() {
        val directory = app.directory
        val harbour = directory.station(mapOf("name" to "Harbour"), 1).name
        app.openApp()
        compose.showsPage(Destination.Stations)
        compose.searchStations("Harbour")
        compose.waitForNode(stationRow(harbour))

        turnedSidewaysAndBack {
            compose.showsPage(Destination.Stations)
            compose.waitForNode(searchBar() and hasText("Harbour"))
            compose.waitForNode(stationRow(harbour))
        }
    }

    /**
     * Turned sideways and back, a full list scrolled deep, past its first page, keeps the same
     * first row on screen, in one column upright and in two sideways (stations.md, window sizes).
     */
    @Test
    fun turningThePhoneKeepsAFullListScrolledDeep() {
        app.directory
        app.openApp()
        compose.openPopularWorldwide(app)
        compose.scrollPopularWorldwideTo(app, DEEP)

        turnedSidewaysAndBack {
            compose.showsPage(Destination.StationList(ListKey.PopularWorldwide))
            waitForFirstRow(popularWorldwide(app, DEEP))
        }
    }

    /** Turned sideways and back, Favourites stays open with its tab selected and its station. */
    @Test
    fun turningThePhoneKeepsFavourites() {
        val station = app.givenStation(1, "Harbour Jazz")
        runBlocking { app.graph.favourites.add(station.id) }
        app.openApp()
        // The Automatic start page opens on Favourites, as there is one.
        compose.showsPage(Destination.Favourites)
        compose.waitForNode(stationRow("Harbour Jazz"))

        turnedSidewaysAndBack {
            compose.showsPage(Destination.Favourites)
            compose.assertTabSelected(app, R.string.tab_favourites)
            compose.waitForNode(stationRow("Harbour Jazz"))
        }
        app.systemBack()
        compose.showsStations(app)
    }

    /**
     * Turned sideways and back, History keeps its chosen tab, Tracks with its station filter opened
     * from Now playing, and then Listening (history.md: the chosen tab is the page's saved state,
     * the filter is kept in the entry's saved state); Back then returns to Now playing.
     */
    @Test
    fun turningThePhoneKeepsHistorysTabAndTracksFilter() {
        val one = app.givenStation(1, "Tone FM")
        val two = app.givenStation(2, "Second FM", title = { "Artist Two - Song Two" })
        app.givenPastSession(one, "Artist One", "Song One")
        app.givenPastSession(two, endedMinutesAgo = 2)
        app.openApp()
        app.assumeNowPlayingPage(turned = true)
        app.play(two)
        compose.openNowPlaying(app, "Second FM")
        compose.openTracksFromNowPlaying(app, "Second FM")

        turnedSidewaysAndBack {
            compose.waitForNode(historyPage())
            compose.assertHistoryTab(app, R.string.history_tab_tracks)
            compose.waitForNode(tracksFilter(app, "Second FM"))
            compose.waitForNode(hasText("Song Two"))
            compose.onNode(hasText("Song One")).assertDoesNotExist()
        }
        compose.chooseHistoryTab(app, R.string.history_tab_listening)
        turnedSidewaysAndBack {
            compose.assertHistoryTab(app, R.string.history_tab_listening)
            compose.waitForNode(hasText("Second FM") and hasClickAction())
        }
        app.systemBack()
        compose.showsPage(Destination.NowPlaying)
    }

    /**
     * Turned sideways and back, a session's page stays open (history.md, window sizes: one open
     * when the window grows to expanded, as a phone turned sideways does, stays open), and Back
     * then steps to History and Stations.
     */
    @Test
    fun turningThePhoneKeepsASessionsPage() {
        app.givenPastSession(app.givenStation(2, "Second FM"))
        app.openApp()
        app.assumeSessionPages()
        compose.openHistory(app, R.string.history_tab_listening)
        compose.tapWhenShown(hasText("Second FM") and hasClickAction())
        compose.showsSessionPage(app, "Second FM")

        turnedSidewaysAndBack {
            compose.showsSessionPage(app, "Second FM")
            compose.waitForNode(hasText("Song Two"))
            compose.assertTabSelected(app, R.string.tab_history)
        }
        app.systemBack()
        compose.waitForNode(historyPage())
        app.systemBack()
        compose.showsStations(app)
    }

    /**
     * Turned sideways and back, Settings, opened from Favourites, and Appearance under it stay open
     * with Favourites selected; Back then steps to Settings and Favourites.
     */
    @Test
    fun turningThePhoneKeepsSettingsAndAPageUnderIt() {
        app.openApp()
        compose.showsPage(Destination.Stations)
        compose.tapTab(app, R.string.tab_favourites)
        compose.chooseFromMenu(app, R.string.menu_settings)
        compose.showsPage(Destination.Settings)

        turnedSidewaysAndBack {
            compose.showsPage(Destination.Settings)
            compose.assertTabSelected(app, R.string.tab_favourites)
        }
        compose.tapWhenShown(hasText(app.string(R.string.settings_appearance)) and hasClickAction())
        compose.showsPage(Destination.Appearance)
        turnedSidewaysAndBack {
            compose.showsPage(Destination.Appearance)
            compose.assertTabSelected(app, R.string.tab_favourites)
        }
        app.systemBack()
        compose.showsPage(Destination.Settings)
        app.systemBack()
        compose.showsPage(Destination.Favourites)
    }

    /**
     * Turned sideways and back, Now playing stays open as a page, without the mini player and with
     * no pane, since a phone sideways is short (player.md, window sizes); Back returns to Stations.
     */
    @Test
    fun turningThePhoneKeepsNowPlayingOpen() {
        val station = app.givenStation(1, "Tone FM")
        app.openApp()
        app.assumeNowPlayingPage(turned = true)
        app.play(station)
        compose.openNowPlaying(app, "Tone FM")

        turnedSidewaysAndBack {
            compose.showsPage(Destination.NowPlaying)
            compose.onNode(hasTestTag(FrameTags.MINI_PLAYER)).assertDoesNotExist()
            compose.onNode(hasTestTag(FrameTags.PANE)).assertDoesNotExist()
        }
        app.systemBack()
        compose.showsStations(app)
    }

    /**
     * Ended in the background and opened again, Stations comes back with the text in its bar, its
     * country filter and the results of both (stations.md, filters: the page comes back as it was
     * and searches the same text with the same filters). The search is not a page: Back clears it,
     * as on the screen it was made on (stations.md, actions), and the next Back leaves the app.
     */
    @Test
    fun endedInTheBackgroundStationsComesBackWithItsSearchAndFilter() {
        val directory = app.directory
        val portugal = countryName(Country("PT"), locale)
        val harbourInPortugal =
            directory.station(mapOf("name" to "Harbour", "countrycode" to "PT"), 1).name
        app.keepActivities(false)
        app.openFromTheLauncher()
        compose.showsPage(Destination.Stations)
        compose.searchStations("Harbour")
        compose.chooseFilter(app, R.string.stations_filter_country, portugal)
        compose.waitForNode(stationRow(harbourInPortugal))

        app.endInTheBackgroundAndComeBack()

        compose.showsPage(Destination.Stations)
        compose.waitForNode(searchBar() and hasText("Harbour"))
        compose.waitForNode(filterChip(portugal))
        compose.waitForNode(stationRow(harbourInPortugal))
        app.systemBack()
        compose.showsPage(Destination.Stations)
        compose.waitForNode(searchBar() and hasText(""))
        compose.waitForNoNode(filterChip(portugal))
        app.backLeavesTheApp()
    }

    /**
     * Ended in the background and opened again, a full list scrolled deep comes back with the same
     * first row on screen; Back steps to Stations and then leaves the app.
     */
    @Test
    fun endedInTheBackgroundAFullListComesBackWithTheSameRows() {
        app.directory
        app.keepActivities(false)
        app.openFromTheLauncher()
        compose.openPopularWorldwide(app)
        compose.scrollPopularWorldwideTo(app, DEEP)

        app.endInTheBackgroundAndComeBack()

        compose.showsPage(Destination.StationList(ListKey.PopularWorldwide))
        waitForFirstRow(popularWorldwide(app, DEEP))
        app.systemBack()
        compose.showsStations(app)
        app.backLeavesTheApp()
    }

    /**
     * Ended in the background and opened again, History comes back on Tracks with its station
     * filter (history.md: the filter is kept in the entry's saved state, the tab in the page's);
     * Back steps to Now playing, which opened it, then Stations, then leaves the app.
     */
    @Test
    fun endedInTheBackgroundHistoryComesBackOnTracksWithItsFilter() {
        val one = app.givenStation(1, "Tone FM")
        val two = app.givenStation(2, "Second FM", title = { "Artist Two - Song Two" })
        app.givenPastSession(one, "Artist One", "Song One")
        app.givenPastSession(two, endedMinutesAgo = 2)
        app.keepActivities(false)
        app.openFromTheLauncher()
        app.assumeNowPlayingPage()
        app.play(two)
        compose.openNowPlaying(app, "Second FM")
        compose.openTracksFromNowPlaying(app, "Second FM")

        app.endInTheBackgroundAndComeBack()

        compose.waitForNode(historyPage())
        compose.assertHistoryTab(app, R.string.history_tab_tracks)
        compose.assertTabSelected(app, R.string.tab_history)
        compose.waitForNode(tracksFilter(app, "Second FM"))
        compose.waitForNode(hasText("Song Two"))
        compose.onNode(hasText("Song One")).assertDoesNotExist()
        app.systemBack()
        compose.showsPage(Destination.NowPlaying)
        app.systemBack()
        compose.showsStations(app)
        app.backLeavesTheApp()
    }

    /**
     * Ended in the background and opened again, a session's page comes back with its songs; Back
     * steps to History, then Stations, then leaves the app.
     */
    @Test
    fun endedInTheBackgroundASessionsPageComesBack() {
        app.givenPastSession(app.givenStation(2, "Second FM"))
        app.keepActivities(false)
        app.openFromTheLauncher()
        app.assumeSessionPages()
        compose.openHistory(app, R.string.history_tab_listening)
        compose.tapWhenShown(hasText("Second FM") and hasClickAction())
        compose.showsSessionPage(app, "Second FM")

        app.endInTheBackgroundAndComeBack()

        compose.showsSessionPage(app, "Second FM")
        compose.waitForNode(hasText("Song Two"))
        compose.assertTabSelected(app, R.string.tab_history)
        app.systemBack()
        compose.waitForNode(historyPage())
        app.systemBack()
        compose.showsStations(app)
        app.backLeavesTheApp()
    }

    /**
     * Ended in the background and opened again, Settings › Appearance, opened from Favourites,
     * comes back with Favourites selected; Back steps to Settings, Favourites and Stations, then
     * leaves the app.
     */
    @Test
    fun endedInTheBackgroundSettingsComesBackWithAppearanceOpen() {
        app.keepActivities(false)
        app.openFromTheLauncher()
        compose.showsPage(Destination.Stations)
        compose.tapTab(app, R.string.tab_favourites)
        compose.chooseFromMenu(app, R.string.menu_settings)
        compose.tapWhenShown(hasText(app.string(R.string.settings_appearance)) and hasClickAction())
        compose.showsPage(Destination.Appearance)

        app.endInTheBackgroundAndComeBack()

        compose.showsPage(Destination.Appearance)
        compose.assertTabSelected(app, R.string.tab_favourites)
        app.systemBack()
        compose.showsPage(Destination.Settings)
        app.systemBack()
        compose.showsPage(Destination.Favourites)
        app.systemBack()
        compose.showsStations(app)
        app.backLeavesTheApp()
    }

    /**
     * The frame follows the window as it is resized while a station plays (frame-and-navigation.md,
     * window sizes): a phone has the bottom bar and the mini player above it; from 600 dp wide, the
     * rail and the mini player; from 1,200 dp wide and not short, the rail and the Now playing
     * pane, showing the station, with no mini player.
     */
    @Test
    fun theFrameFollowsTheWindowAcrossTheSizeClasses() {
        val station = app.givenStation(1, "Tone FM")
        app.openApp()
        app.resizeWindow(PHONE_WIDTH, PHONE_HEIGHT)
        app.play(station)
        compose.showsPage(Destination.Stations)
        compose.waitForFrameParts(FrameTags.BOTTOM_BAR, FrameTags.MINI_PLAYER)

        app.resizeWindow(700, 1000)
        compose.waitForFrameParts(FrameTags.RAIL, FrameTags.MINI_PLAYER)
        compose.showsPage(Destination.Stations)

        app.resizeWindow(1280, 800)
        compose.waitForFrameParts(FrameTags.RAIL, FrameTags.PANE)
        compose.showsPage(Destination.Stations)
        compose.waitForNode(hasText("Tone FM") and hasAnyAncestor(hasTestTag(FrameTags.PANE)))
    }

    /**
     * Now playing open as a page on a phone closes when the window grows to have the pane, which
     * then shows the player beside Stations; when the window narrows again, the mini player shows
     * and no page opens (frame-and-navigation.md, what it shows), so Back leaves the app.
     */
    @Test
    fun nowPlayingOpenAsAPageClosesIntoThePaneWhenTheWindowGrows() {
        val station = app.givenStation(1, "Tone FM")
        app.openApp()
        app.resizeWindow(PHONE_WIDTH, PHONE_HEIGHT)
        app.play(station)
        compose.openNowPlaying(app, "Tone FM")
        compose.waitForFrameParts(FrameTags.BOTTOM_BAR)

        app.resizeWindow(1280, 800)

        compose.waitForFrameParts(FrameTags.RAIL, FrameTags.PANE)
        compose.showsPage(Destination.Stations)
        val nowPlaying = hasTestTag(Destination.NowPlaying.toString())
        assertEquals(1, compose.onAllNodes(nowPlaying).fetchSemanticsNodes().size)
        compose.onNode(nowPlaying and hasAnyAncestor(hasTestTag(FrameTags.PANE))).assertExists()

        app.resizeWindow(1000, 800)
        compose.waitForFrameParts(FrameTags.RAIL, FrameTags.MINI_PLAYER)
        compose.showsPage(Destination.Stations)
        compose.waitForNoNode(nowPlaying)
        app.backLeavesTheApp()
    }

    /**
     * Turns the screen the other way, sideways or, where it starts sideways, as on a tablet,
     * upright; checks [check]; turns it back and checks [check] again.
     */
    private fun turnedSidewaysAndBack(check: () -> Unit) {
        val rotation = app.rotation()
        val orientation = checkNotNull(app.resumedActivity()).resources.configuration.orientation
        val other =
            if (orientation == Configuration.ORIENTATION_PORTRAIT) {
                Configuration.ORIENTATION_LANDSCAPE
            } else {
                Configuration.ORIENTATION_PORTRAIT
            }
        app.turn((rotation + 1) % 4, other)
        check()
        app.turn(rotation, orientation)
        check()
    }

    /** Waits for the full list's first row on screen to be the station [name]. */
    private fun waitForFirstRow(name: String) {
        compose.waitUntil(10_000) { compose.firstStationShown(WORLDWIDE_NAMES) == name }
    }

    private companion object {
        /** A row of the full list's second page, which starts a line in one column and in two. */
        const val DEEP = 61

        /**
         * A phone's window, in dp, which the tests of resizing start from on every device: a
         * tablet's or a foldable's own window has the rail.
         */
        const val PHONE_WIDTH = 411
        const val PHONE_HEIGHT = 891
    }
}

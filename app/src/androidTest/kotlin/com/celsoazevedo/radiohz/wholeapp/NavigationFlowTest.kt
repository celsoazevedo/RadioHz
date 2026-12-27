package com.celsoazevedo.radiohz.wholeapp

import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.playback.PlayerStatus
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
import com.celsoazevedo.radiohz.testing.filterChip
import com.celsoazevedo.radiohz.testing.firstStationShown
import com.celsoazevedo.radiohz.testing.givenPastSession
import com.celsoazevedo.radiohz.testing.historyPage
import com.celsoazevedo.radiohz.testing.inPlayer
import com.celsoazevedo.radiohz.testing.mainActivityRecords
import com.celsoazevedo.radiohz.testing.openHistory
import com.celsoazevedo.radiohz.testing.openNowPlaying
import com.celsoazevedo.radiohz.testing.openPopularWorldwide
import com.celsoazevedo.radiohz.testing.openTracksFromNowPlaying
import com.celsoazevedo.radiohz.testing.playUntilItsSong
import com.celsoazevedo.radiohz.testing.popularWorldwide
import com.celsoazevedo.radiohz.testing.resizeWindow
import com.celsoazevedo.radiohz.testing.resumedActivity
import com.celsoazevedo.radiohz.testing.scrollHomeTo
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
import com.celsoazevedo.radiohz.testing.waitForFrameParts
import com.celsoazevedo.radiohz.testing.waitForNoNode
import com.celsoazevedo.radiohz.testing.waitForNode
import com.celsoazevedo.radiohz.ui.FrameTags
import com.celsoazevedo.radiohz.ui.format.countryName
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Features
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The frame through its real screens (docs/features/frame-and-navigation.md, actions): what the
 * tabs keep and lose, opening the page already open, Back from each depth, the app menu's pages
 * from each tab, and Exit. Back is sent by the system, as its back gesture and button send it.
 */
@RunWith(AndroidJUnit4::class)
class NavigationFlowTest {
    @get:Rule(order = 0) val app = WholeApp()

    @get:Rule(order = 1) val compose = app.composeRule()

    /**
     * A tab opens its first page on top of Stations, and each page's entry, with its saved state,
     * goes when it leaves the back stack (frame-and-navigation.md, actions and how it is built):
     * Stations, always at the bottom, keeps its search while the user visits Favourites and
     * History; History, left for Favourites and opened again, opens on Listening, not on the Tracks
     * the user had chosen; and Back from History returns to Stations, not Favourites, with its
     * search, which the next Back clears before the app is left.
     */
    @Test
    fun aTabOpensItsFirstPageOverStationsWhichAloneKeepsItsState() {
        val harbour = app.directory.station(mapOf("name" to "Harbour"), 1).name
        app.openApp()
        compose.showsPage(Destination.Stations)
        compose.searchStations("Harbour")
        compose.waitForNode(stationRow(harbour))

        compose.tapTab(app, R.string.tab_favourites)
        compose.showsPage(Destination.Favourites)
        compose.assertTabSelected(app, R.string.tab_favourites)
        compose.tapTab(app, R.string.tab_history)
        compose.showsPage(Destination.History())
        compose.chooseHistoryTab(app, R.string.history_tab_tracks)
        compose.assertHistoryTab(app, R.string.history_tab_tracks)
        compose.tapTab(app, R.string.tab_favourites)
        compose.showsPage(Destination.Favourites)
        compose.tapTab(app, R.string.tab_history)
        compose.showsPage(Destination.History())
        compose.assertHistoryTab(app, R.string.history_tab_listening)
        compose.assertTabSelected(app, R.string.tab_history)

        app.systemBack()
        compose.showsStations(app)
        compose.waitForNode(searchBar() and hasText("Harbour"))
        compose.waitForNode(stationRow(harbour))
        app.systemBack()
        compose.showsHomePageAsItOpens()
        app.backLeavesTheApp()
    }

    /**
     * Back on Stations with a search showing, sent by the system as its back gesture and button
     * send it, clears the search and shows the page as it opens; the next Back leaves the app
     * (stations.md, actions). Text alone, then a filter alone, each holds one Back.
     */
    @Test
    fun backOnStationsClearsASearchShowingThenLeavesTheApp() {
        val harbour = app.directory.station(mapOf("name" to "Harbour"), 1).name
        app.openApp()
        compose.showsPage(Destination.Stations)
        compose.searchStations("Harbour")
        compose.waitForNode(stationRow(harbour))

        app.systemBack()

        app.holdsFor("the app to stay on screen", seconds = 2) { app.resumedActivity() != null }
        compose.showsHomePageAsItOpens()

        val portugal =
            countryName(Country("PT"), app.application.resources.configuration.locales[0])
        compose.chooseFilter(app, R.string.stations_filter_country, portugal)
        compose.waitForNode(filterChip(portugal))
        app.systemBack()

        app.holdsFor("the app to stay on screen", seconds = 2) { app.resumedActivity() != null }
        compose.showsHomePageAsItOpens()
        compose.waitForNoNode(filterChip(portugal))
        app.backLeavesTheApp()
    }

    /** Stations as it opens: the search bar empty, the home page's sections under it. */
    private fun ComposeTestRule.showsHomePageAsItOpens() {
        showsStations(app)
        waitForNode(searchBar() and hasText(""))
        scrollHomeTo(isHeading() and hasText(app.string(R.string.stations_popular_worldwide)))
    }

    /**
     * A Stations full list scrolled deep closes when the user visits another tab: tapping Stations
     * opens its first page (frame-and-navigation.md, actions), and the list opened again starts at
     * its top, its scroll position gone with its entry.
     */
    @Test
    fun aFullListClosesWhenTheUserVisitsAnotherTab() {
        app.directory
        app.openApp()
        compose.openPopularWorldwide(app)
        compose.scrollPopularWorldwideTo(app, 61)

        compose.tapTab(app, R.string.tab_favourites)
        compose.showsPage(Destination.Favourites)
        compose.tapTab(app, R.string.tab_stations)

        compose.showsStations(app)
        compose.waitForNoNode(hasTestTag(fullList()))
        compose.openPopularWorldwide(app)
        compose.waitUntil(10_000) {
            compose.firstStationShown(WORLDWIDE_NAMES) == popularWorldwide(app, 1)
        }
        app.systemBack()
        compose.showsStations(app)
        app.backLeavesTheApp()
    }

    /**
     * Tapping the tab that is open returns to its first page (frame-and-navigation.md, actions):
     * Stations from a full list, Favourites from Now playing opened over it, History from a
     * session's page. Back then returns to Stations and leaves the app.
     */
    @Test
    fun tappingTheOpenTabReturnsToItsFirstPage() {
        app.directory
        val station = app.givenStation(1, "Tone FM")
        app.givenPastSession(app.givenStation(2, "Second FM"))
        app.openApp()
        app.assumeNowPlayingPage()
        app.assumeSessionPages()
        app.play(station)

        compose.openPopularWorldwide(app)
        compose.tapTab(app, R.string.tab_stations)
        compose.showsStations(app)
        compose.waitForNoNode(hasTestTag(fullList()))

        compose.tapTab(app, R.string.tab_favourites)
        compose.openNowPlaying(app, "Tone FM")
        compose.assertTabSelected(app, R.string.tab_favourites)
        compose.tapTab(app, R.string.tab_favourites)
        compose.showsPage(Destination.Favourites)
        compose.waitForNoNode(hasTestTag(Destination.NowPlaying.toString()))

        compose.tapTab(app, R.string.tab_history)
        compose.tapWhenShown(hasText("Second FM") and hasClickAction() and !inPlayer())
        compose.showsSessionPage(app, "Second FM")
        compose.tapTab(app, R.string.tab_history)
        compose.showsPage(Destination.History())

        app.systemBack()
        compose.showsStations(app)
        app.backLeavesTheApp()
    }

    /**
     * A quick second tap on Settings' Appearance, made before the page changes, opens Appearance
     * once (frame-and-navigation.md: a page is on the back stack at most once), so one Back returns
     * to Settings.
     */
    @Test
    fun aQuickSecondTapOpensThePageOnce() {
        app.openApp()
        compose.showsPage(Destination.Stations)
        compose.chooseFromMenu(app, R.string.menu_settings)
        compose.showsPage(Destination.Settings)
        val appearance = hasText(app.string(R.string.settings_appearance)) and hasClickAction()
        compose.waitForNode(appearance)

        compose.onNode(appearance).performScrollTo().performTouchInput {
            click()
            advanceEventTime(100)
            click()
        }

        compose.showsPage(Destination.Appearance)
        app.systemBack()
        compose.showsPage(Destination.Settings)
        app.systemBack()
        compose.showsStations(app)
        app.backLeavesTheApp()
    }

    /**
     * On a window with the Now playing pane, its menu's Settings, chosen again while Settings is
     * open, does nothing (frame-and-navigation.md: as the pane's menu can), so one Back leaves
     * Settings for Stations.
     */
    @Test
    fun thePanesMenuOpeningSettingsWhileItIsOpenDoesNothing() {
        app.openApp()
        app.resizeWindow(1280, 800)
        compose.waitForFrameParts(FrameTags.RAIL, FrameTags.PANE)
        val paneMenu =
            hasContentDescription(app.string(R.string.player_more_options)) and
                hasAnyAncestor(hasTestTag(FrameTags.PANE))
        val settings =
            hasText(app.string(R.string.menu_settings)) and
                hasClickAction() and
                hasAnyAncestor(isPopup())

        repeat(2) {
            compose.tapWhenShown(paneMenu)
            compose.tapWhenShown(settings)
            compose.waitForNoNode(settings)
            compose.showsPage(Destination.Settings)
        }

        app.systemBack()
        compose.showsStations(app)
        app.backLeavesTheApp()
    }

    /** Back on a full list returns to Stations, and Back on Stations leaves the app. */
    @Test
    fun backFromAFullList() {
        app.directory
        app.openApp()
        compose.openPopularWorldwide(app)
        compose.assertTabSelected(app, R.string.tab_stations)

        app.systemBack()
        compose.showsStations(app)
        app.backLeavesTheApp()
    }

    /** Back on Favourites, another tab's first page, returns to Stations, then leaves the app. */
    @Test
    fun backFromFavourites() {
        app.openApp()
        compose.showsPage(Destination.Stations)
        compose.tapTab(app, R.string.tab_favourites)
        compose.showsPage(Destination.Favourites)

        app.systemBack()
        compose.showsStations(app)
        app.backLeavesTheApp()
    }

    /** Back on a session's page returns to History, then Stations, then leaves the app. */
    @Test
    fun backFromASessionsPage() {
        app.givenPastSession(app.givenStation(2, "Second FM"))
        app.openApp()
        app.assumeSessionPages()
        compose.openHistory(app, R.string.history_tab_listening)
        compose.tapWhenShown(hasText("Second FM") and hasClickAction())
        compose.showsSessionPage(app, "Second FM")
        compose.assertTabSelected(app, R.string.tab_history)

        app.systemBack()
        compose.showsPage(Destination.History())
        compose.assertTabSelected(app, R.string.tab_history)
        app.systemBack()
        compose.showsStations(app)
        app.backLeavesTheApp()
    }

    /**
     * Tracks opened from Now playing, over Stations, selects History; Back returns to Now playing,
     * with Stations selected again, then to Stations, then leaves the app.
     */
    @Test
    fun backFromTracksOpenedFromNowPlaying() {
        val station = app.givenStation(1, "Tone FM", title = { "Artist One - Song One" })
        app.openApp()
        app.assumeNowPlayingPage()
        app.playUntilItsSong(station)
        compose.openNowPlaying(app, "Tone FM")
        compose.openTracksFromNowPlaying(app, "Tone FM")
        compose.waitForNode(historyPage())
        compose.assertTabSelected(app, R.string.tab_history)

        app.systemBack()
        compose.showsPage(Destination.NowPlaying)
        compose.assertTabSelected(app, R.string.tab_stations)
        compose.onNode(tracksFilter(app, "Tone FM")).assertDoesNotExist()
        app.systemBack()
        compose.showsStations(app)
        app.backLeavesTheApp()
    }

    /**
     * Settings › Appearance and Settings › Country each step back to Settings, which steps back to
     * Stations, then the app leaves.
     */
    @Test
    fun backFromAppearanceAndCountry() {
        app.openApp()
        compose.showsPage(Destination.Stations)
        compose.chooseFromMenu(app, R.string.menu_settings)
        compose.showsPage(Destination.Settings)

        compose.tapWhenShown(hasText(app.string(R.string.settings_appearance)) and hasClickAction())
        compose.showsPage(Destination.Appearance)
        app.systemBack()
        compose.showsPage(Destination.Settings)
        compose.tapWhenShown(hasText(app.string(R.string.settings_country)) and hasClickAction())
        compose.showsPage(Destination.Country)
        app.systemBack()
        compose.showsPage(Destination.Settings)
        app.systemBack()
        compose.showsStations(app)
        app.backLeavesTheApp()
    }

    /**
     * A station's details, opened from Now playing's menu, show the mini player; the mini player
     * brings Now playing up without them (frame-and-navigation.md, a page brought up comes alone),
     * so Back steps to Stations, then leaves the app.
     */
    @Test
    fun nowPlayingBroughtUpComesWithoutTheStationsDetails() {
        val station = app.givenStation(1, "Tone FM")
        app.openApp()
        app.assumeNowPlayingPage()
        app.play(station)
        compose.showsPage(Destination.Stations)
        compose.openNowPlaying(app, "Tone FM")
        compose.tapWhenShown(hasContentDescription(app.string(R.string.player_more_options)))
        compose.tapWhenShown(
            hasText(app.string(R.string.player_station_details)) and hasClickAction(),
        )
        compose.showsPage(Destination.StationDetails(station.id))

        compose.openNowPlaying(app, "Tone FM")

        compose.waitForNoNode(hasTestTag(Destination.StationDetails(station.id).toString()))
        app.systemBack()
        compose.showsStations(app)
        app.backLeavesTheApp()
    }

    /**
     * Settings brought up by the player's menu from under Now playing, opened over Appearance,
     * comes without Appearance (frame-and-navigation.md, a page brought up comes alone): Back steps
     * to Now playing and Stations, then leaves the app.
     */
    @Test
    fun settingsBroughtUpFromUnderThePlayerComesWithoutAppearance() {
        val station = app.givenStation(1, "Tone FM")
        app.openApp()
        app.assumeNowPlayingPage()
        app.play(station)
        compose.showsPage(Destination.Stations)
        compose.chooseFromMenu(app, R.string.menu_settings)
        compose.showsPage(Destination.Settings)
        compose.tapWhenShown(hasText(app.string(R.string.settings_appearance)) and hasClickAction())
        compose.showsPage(Destination.Appearance)
        compose.openNowPlaying(app, "Tone FM")

        compose.tapWhenShown(hasContentDescription(app.string(R.string.player_more_options)))
        compose.tapWhenShown(
            hasText(app.string(R.string.menu_settings)) and
                hasClickAction() and
                hasAnyAncestor(isPopup()),
        )
        compose.showsPage(Destination.Settings)

        app.systemBack()
        compose.showsPage(Destination.NowPlaying)
        app.systemBack()
        compose.waitForNoNode(hasTestTag(Destination.NowPlaying.toString()))
        compose.onNode(hasTestTag(Destination.Appearance.toString())).assertDoesNotExist()
        compose.showsStations(app)
        app.backLeavesTheApp()
    }

    /**
     * Settings › About › Open-source licences › a licence's text: Back steps to the licences,
     * About, Settings and Stations, then leaves the app. The licence is the first the app bundles a
     * text of.
     */
    @Test
    fun backFromALicencesText() {
        app.openApp()
        compose.showsPage(Destination.Stations)
        compose.chooseFromMenu(app, R.string.menu_settings)
        compose.showsPage(Destination.Settings)
        val about = hasText(app.string(R.string.menu_about)) and hasClickAction()
        compose.waitForNode(about)
        compose.onNode(about).performScrollTo().performClick()
        compose.showsPage(Destination.About)
        compose.tapWhenShown(hasText(app.string(R.string.licences_title)) and hasClickAction())
        compose.showsPage(Destination.Licences)
        val licence = checkNotNull(app.application.assets.list("licences")).sorted().first()
        val identifier = licence.removeSuffix(".txt")
        compose.tapWhenShown(hasText(identifier) and hasClickAction())
        compose.showsPage(Destination.LicenceText(identifier))

        app.systemBack()
        compose.showsPage(Destination.Licences)
        app.systemBack()
        compose.showsPage(Destination.About)
        app.systemBack()
        compose.showsPage(Destination.Settings)
        app.systemBack()
        compose.showsStations(app)
        app.backLeavesTheApp()
    }

    /**
     * The app menu's Settings and Help, from each tab's first page, keep that tab selected, and
     * Back returns to its page (frame-and-navigation.md, what it shows).
     */
    @Test
    fun theMenusPagesKeepTheirTabAndBackReturnsToIt() {
        app.openApp()
        compose.showsPage(Destination.Stations)
        val pages =
            listOf(
                R.string.menu_settings to Destination.Settings,
                R.string.menu_help to Destination.Help,
            )
        Features().tabs.forEach { tab ->
            compose.tapTab(app, tab.label)
            compose.showsPage(tab.root)
            pages.forEach { (item, page) ->
                compose.chooseFromMenu(app, item)
                compose.showsPage(page)
                compose.assertTabSelected(app, tab.label)
                app.systemBack()
                compose.showsPage(tab.root)
                compose.assertTabSelected(app, tab.label)
            }
        }
    }

    /**
     * The menu's Exit, with nothing recording, stops playback, clears the notification and closes
     * the app at once, without asking (frame-and-navigation.md, actions).
     */
    @Test
    fun exitFromTheMenuClosesTheApp() {
        val station = app.givenStation(1, "Tone FM")
        app.openApp()
        app.play(station)
        app.waitFor("the notification") { app.mediaNotification() != null }
        compose.showsPage(Destination.Stations)

        compose.chooseFromMenu(app, R.string.menu_exit)

        app.waitFor("the app closed") { app.resumedActivity() == null }
        app.waitFor("no screen left") { app.mainActivityRecords().isEmpty() }
        app.waitFor("the service and its notification gone") {
            app.mediaNotification() == null && !app.serviceRunning()
        }
        assertNotEquals(PlayerStatus.Playing, app.status())
    }

    private fun fullList() = Destination.StationList(ListKey.PopularWorldwide).toString()
}

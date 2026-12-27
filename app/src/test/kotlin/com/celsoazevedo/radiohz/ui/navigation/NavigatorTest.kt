package com.celsoazevedo.radiohz.ui.navigation

import androidx.navigation3.runtime.NavKey
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.ListKey
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the frame's navigator does to the back stack. */
@OptIn(ExperimentalCoroutinesApi::class)
class NavigatorTest {
    private val backStack = mutableListOf<NavKey>(Destination.Stations)
    private val navigator = BackStackNavigator(backStack)
    private val tracks = Destination.History(HistoryTab.Tracks, "id")

    @Test
    fun navigateOpensThePageOnTop() {
        navigator.navigate(Destination.Settings)
        navigator.navigate(Destination.About)

        assertEquals(
            listOf(Destination.Stations, Destination.Settings, Destination.About),
            backStack,
        )
    }

    /** A second tap, or the pane's menu opening the page already open, adds no second copy. */
    @Test
    fun openingThePageAlreadyOnTopDoesNothing() {
        navigator.navigate(Destination.Settings)

        navigator.navigate(Destination.Settings)

        assertEquals(listOf(Destination.Stations, Destination.Settings), backStack)
    }

    /**
     * A page is on the back stack once: opening one further down brings it to the top, as the mini
     * player opens Now playing over the Tracks page Now playing opened.
     */
    @Test
    fun openingAPageFurtherDownBringsItToTheTop() {
        navigator.navigate(Destination.NowPlaying)
        navigator.navigate(tracks)

        navigator.navigate(Destination.NowPlaying)
        assertEquals(listOf(Destination.Stations, tracks, Destination.NowPlaying), backStack)
        navigator.navigate(tracks)
        assertEquals(listOf(Destination.Stations, Destination.NowPlaying, tracks), backStack)
    }

    /** A page brought up with no page opened from it above it leaves the others in their order. */
    @Test
    fun aPageBroughtUpWithNothingOpenedFromItLeavesTheOthersAsTheyAre() {
        navigator.navigate(Destination.Settings)
        navigator.navigate(Destination.AddStation)
        navigator.navigate(Destination.Help)

        navigator.navigate(Destination.Settings)

        assertEquals(
            listOf(
                Destination.Stations,
                Destination.AddStation,
                Destination.Help,
                Destination.Settings,
            ),
            backStack,
        )
    }

    /**
     * A page brought up comes alone: the pages opened from it leave the back stack, as if the user
     * had gone back from them, and Now playing, opened from one of them but not from the page
     * brought up, stays.
     */
    @Test
    fun settingsBroughtUpComesWithoutAppearance() {
        navigator.navigate(Destination.Settings)
        navigator.navigate(Destination.Appearance)
        navigator.navigate(Destination.NowPlaying)

        navigator.navigate(Destination.Settings)

        assertEquals(
            listOf(Destination.Stations, Destination.NowPlaying, Destination.Settings),
            backStack,
        )
    }

    /**
     * Settings › Sources › a station's form, to edit it, leave with Settings or Sources brought up.
     */
    @Test
    fun settingsBroughtUpComesWithoutSourcesOrAStationsForm() {
        val edit = Destination.StationForm("960e57c5-0601-11e8-ae97-52543be04c81")
        navigator.navigate(Destination.Settings)
        navigator.navigate(Destination.Sources)
        navigator.navigate(edit)
        navigator.navigate(Destination.NowPlaying)

        navigator.navigate(Destination.Sources)
        assertEquals(
            listOf(
                Destination.Stations,
                Destination.Settings,
                Destination.NowPlaying,
                Destination.Sources,
            ),
            backStack,
        )

        navigator.navigate(Destination.Settings)
        assertEquals(
            listOf(Destination.Stations, Destination.NowPlaying, Destination.Settings),
            backStack,
        )
    }

    /**
     * Add a station opens from any page, so none brought up takes it away; the form of a station to
     * add is opened from it, and leaves with it when Add a station is brought up, from Sources too.
     */
    @Test
    fun addAStationBroughtUpComesWithoutTheFormOfAStationToAdd() {
        navigator.navigate(Destination.Settings)
        navigator.navigate(Destination.Sources)
        navigator.navigate(Destination.AddStation)
        navigator.navigate(Destination.StationForm())
        navigator.navigate(Destination.NowPlaying)

        navigator.navigate(Destination.Settings)
        assertEquals(
            listOf(
                Destination.Stations,
                Destination.AddStation,
                Destination.StationForm(),
                Destination.NowPlaying,
                Destination.Settings,
            ),
            backStack,
        )

        navigator.navigate(Destination.Sources)
        navigator.navigate(Destination.AddStation)
        assertEquals(
            listOf(
                Destination.Stations,
                Destination.NowPlaying,
                Destination.Settings,
                Destination.Sources,
                Destination.AddStation,
            ),
            backStack,
        )
    }

    @Test
    fun settingsBroughtUpComesWithoutPlayback() {
        navigator.navigate(Destination.Settings)
        navigator.navigate(Destination.Playback)
        navigator.navigate(Destination.NowPlaying)

        navigator.navigate(Destination.Settings)

        assertEquals(
            listOf(Destination.Stations, Destination.NowPlaying, Destination.Settings),
            backStack,
        )
    }

    @Test
    fun settingsBroughtUpComesWithoutCountry() {
        navigator.navigate(Destination.Settings)
        navigator.navigate(Destination.Country)
        navigator.navigate(Destination.NowPlaying)

        navigator.navigate(Destination.Settings)

        assertEquals(
            listOf(Destination.Stations, Destination.NowPlaying, Destination.Settings),
            backStack,
        )
    }

    @Test
    fun settingsBroughtUpComesWithoutRecordingOptions() {
        navigator.navigate(Destination.Settings)
        navigator.navigate(Destination.RecordingOptions)
        navigator.navigate(Destination.NowPlaying)

        navigator.navigate(Destination.Settings)

        assertEquals(
            listOf(Destination.Stations, Destination.NowPlaying, Destination.Settings),
            backStack,
        )
    }

    /**
     * The pages not opened from the page brought up stay, in their order, between those that go.
     */
    @Test
    fun thePagesNotOpenedFromThePageBroughtUpStayInTheirOrder() {
        navigator.navigate(Destination.Settings)
        navigator.navigate(Destination.Appearance)
        navigator.navigate(Destination.NowPlaying)
        navigator.navigate(Destination.AddStation)

        navigator.navigate(Destination.Settings)

        assertEquals(
            listOf(
                Destination.Stations,
                Destination.NowPlaying,
                Destination.AddStation,
                Destination.Settings,
            ),
            backStack,
        )
    }

    /** About comes without Open-source licences and the licence's text opened from that. */
    @Test
    fun aboutBroughtUpComesWithoutTheLicencesAndALicencesText() {
        navigator.navigate(Destination.About)
        navigator.navigate(Destination.Licences)
        navigator.navigate(Destination.LicenceText("Apache-2.0"))
        navigator.navigate(Destination.NowPlaying)

        navigator.navigate(Destination.About)

        assertEquals(
            listOf(Destination.Stations, Destination.NowPlaying, Destination.About),
            backStack,
        )
    }

    /** About's Licence row opens the app's own licence's text from About itself. */
    @Test
    fun aboutBroughtUpComesWithoutTheAppsLicenceText() {
        navigator.navigate(Destination.About)
        navigator.navigate(Destination.LicenceText("MIT"))
        navigator.navigate(Destination.NowPlaying)

        navigator.navigate(Destination.About)

        assertEquals(
            listOf(Destination.Stations, Destination.NowPlaying, Destination.About),
            backStack,
        )
    }

    @Test
    fun theLicencesBroughtUpComeWithoutALicencesText() {
        navigator.navigate(Destination.About)
        navigator.navigate(Destination.Licences)
        navigator.navigate(Destination.LicenceText("Apache-2.0"))
        navigator.navigate(Destination.NowPlaying)

        navigator.navigate(Destination.Licences)

        assertEquals(
            listOf(
                Destination.Stations,
                Destination.About,
                Destination.NowPlaying,
                Destination.Licences,
            ),
            backStack,
        )
    }

    /**
     * History comes without a session's songs opened from it, whichever tab it showed then, as the
     * player's song brings up Tracks over the player opened from that session.
     */
    @Test
    fun historyBroughtUpComesWithoutASessionsSongs() {
        navigator.navigate(Destination.NowPlaying)
        navigator.navigate(tracks)
        navigator.navigate(Destination.Session(1))
        navigator.navigate(Destination.NowPlaying)

        navigator.navigate(tracks)

        assertEquals(listOf(Destination.Stations, Destination.NowPlaying, tracks), backStack)
    }

    /**
     * History comes without a recording's details opened from it, as Now playing's menu opens them
     * over History; Now playing brought up comes without a station's details opened from it, as the
     * mini player brings it up over them (docs/features/player.md, station details).
     */
    @Test
    fun historyAndNowPlayingBroughtUpComeWithoutTheDetailsOpenedFromThem() {
        val recordings = Destination.History(HistoryTab.Recordings)
        val station = Destination.StationDetails("960e57c5-0601-11e8-ae97-52543be04c81")
        navigator.navigate(recordings)
        navigator.navigate(Destination.RecordingDetails(7))
        navigator.navigate(Destination.NowPlaying)
        navigator.navigate(station)
        navigator.navigate(Destination.Settings)

        navigator.navigate(Destination.NowPlaying)
        assertEquals(
            listOf(
                Destination.Stations,
                recordings,
                Destination.RecordingDetails(7),
                Destination.Settings,
                Destination.NowPlaying,
            ),
            backStack,
        )
        navigator.navigate(recordings)
        assertEquals(
            listOf(Destination.Stations, Destination.Settings, Destination.NowPlaying, recordings),
            backStack,
        )
    }

    /** A recording's details are opened from History alone; a station's from Now playing. */
    @Test
    fun theDetailsAreOpenedFromHistoryAndNowPlaying() {
        val recording = Destination.RecordingDetails(7)
        val station = Destination.StationDetails("960e57c5-0601-11e8-ae97-52543be04c81")

        assertTrue(recording.isOpenedFrom(Destination.History()))
        assertTrue(recording.isOpenedFrom(Destination.History(HistoryTab.Tracks, "id")))
        assertFalse(recording.isOpenedFrom(Destination.NowPlaying))
        assertTrue(station.isOpenedFrom(Destination.NowPlaying))
        assertFalse(station.isOpenedFrom(Destination.History()))
        assertFalse(station.isOpenedFrom(Destination.Settings))
    }

    /** Your stations is opened from Stations alone, as a full list is. */
    @Test
    fun yourStationsIsOpenedFromStations() {
        assertTrue(Destination.YourStations.isOpenedFrom(Destination.Stations))
        assertFalse(Destination.YourStations.isOpenedFrom(Destination.Genres))
        assertFalse(Destination.YourStations.isOpenedFrom(Destination.Sources))
    }

    /**
     * Only the pages above the page brought up can have been opened from it: a session opened from
     * History's first page, under the History the player opened, stays.
     */
    @Test
    fun aSessionOpenedFromAnotherHistoryBelowStays() {
        backStack += Destination.History()
        navigator.navigate(Destination.Session(1))
        navigator.navigate(Destination.NowPlaying)
        navigator.navigate(tracks)
        navigator.navigate(Destination.NowPlaying)

        navigator.navigate(tracks)

        assertEquals(
            listOf(
                Destination.Stations,
                Destination.History(),
                Destination.Session(1),
                Destination.NowPlaying,
                tracks,
            ),
            backStack,
        )
    }

    /**
     * Stations comes without the Genres and Countries pages and the full lists opened from it or
     * from them; Genres brought up comes without a genre's list opened from it, but keeps a
     * country's, which it did not open.
     */
    @Test
    fun genresAndCountriesComeWithoutTheListsOpenedFromThem() {
        val jazz = Destination.StationList(ListKey.Genre("jazz"))
        val portugal = Destination.StationList(ListKey.PopularInCountry(Country("PT")))
        navigator.navigate(Destination.Genres)
        navigator.navigate(jazz)
        navigator.navigate(Destination.NowPlaying)

        navigator.navigate(Destination.Genres)

        assertEquals(listOf(Destination.NowPlaying, Destination.Genres), backStack.drop(1))

        navigator.navigate(Destination.Countries)
        navigator.navigate(portugal)
        navigator.navigate(Destination.NowPlaying)
        navigator.navigate(Destination.Stations)

        assertEquals(listOf(Destination.NowPlaying, Destination.Stations), backStack)
    }

    /** Stations comes without a full list opened from it. */
    @Test
    fun stationsBroughtUpComesWithoutAFullList() {
        navigator.navigate(Destination.StationList(ListKey.PopularWorldwide))
        navigator.navigate(Destination.NowPlaying)

        navigator.navigate(Destination.Stations)

        assertEquals(listOf(Destination.NowPlaying, Destination.Stations), backStack)
    }

    /** A page that left with the page it was opened from is a new page when it comes again. */
    @Test
    fun aPageThatLeftWithThePageItWasOpenedFromIsNotToldOfAnEarlierAsk() = runTest {
        navigator.navigate(Destination.Settings)
        navigator.navigate(Destination.Appearance)
        navigator.navigate(Destination.Appearance)
        navigator.navigate(Destination.NowPlaying)
        navigator.navigate(Destination.Settings)

        navigator.navigate(Destination.Appearance)
        var asked = 0
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            navigator.reopened(Destination.Appearance).collect { asked++ }
        }

        assertEquals(0, asked)
    }

    /** History learns that it is asked for again, on top or further down, to show its key again. */
    @Test
    fun aPageAskedForAgainIsToldSoEachTime() = runTest {
        // The page listens once it is on the back stack, as it is composed.
        navigator.navigate(tracks)
        var asked = 0
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            navigator.reopened(tracks).collect { asked++ }
        }

        assertEquals(0, asked)
        navigator.navigate(tracks)
        assertEquals(1, asked)
        navigator.navigate(Destination.NowPlaying)
        navigator.navigate(tracks)
        assertEquals(2, asked)
    }

    /** A page brought up from further down, not composed when asked, is told once it listens. */
    @Test
    fun aPageAskedForAgainBeforeItListensIsToldWhenItDoes() = runTest {
        navigator.navigate(tracks)
        navigator.navigate(Destination.NowPlaying)
        navigator.navigate(tracks)

        var asked = 0
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            navigator.reopened(tracks).collect { asked++ }
        }

        assertEquals(1, asked)
    }

    /** A page that left the back stack is a new page when it comes again, told of nothing. */
    @Test
    fun aPageThatLeftTheBackStackIsNotToldOfAnEarlierAsk() = runTest {
        navigator.navigate(tracks)
        navigator.navigate(Destination.NowPlaying)
        navigator.navigate(tracks)
        navigator.back()
        navigator.back()

        navigator.navigate(tracks)
        var asked = 0
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            navigator.reopened(tracks).collect { asked++ }
        }

        assertEquals(0, asked)
    }

    @Test
    fun aPageWithOtherArgumentsIsAnotherPage() {
        navigator.navigate(Destination.Session(1))

        navigator.navigate(Destination.Session(2))

        assertEquals(
            listOf(Destination.Stations, Destination.Session(1), Destination.Session(2)),
            backStack,
        )
    }

    @Test
    fun backReturnsToThePreviousPageAndNeverEmptiesTheStack() {
        navigator.navigate(Destination.Settings)

        navigator.back()
        navigator.back()

        assertEquals(listOf(Destination.Stations), backStack)
    }
}

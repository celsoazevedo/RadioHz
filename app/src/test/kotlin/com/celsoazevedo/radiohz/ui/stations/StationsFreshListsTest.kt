package com.celsoazevedo.radiohz.ui.stations

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.AppGraph
import com.celsoazevedo.radiohz.data.DataTestRig
import com.celsoazevedo.radiohz.data.FIRST_BACK_OFF
import com.celsoazevedo.radiohz.data.LIST_FRESHNESS
import com.celsoazevedo.radiohz.data.RoomOwnStationRepository
import com.celsoazevedo.radiohz.data.image.OwnLogos
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.letTheScreenRun
import com.celsoazevedo.radiohz.testing.waitWhileTheScreenRuns
import com.celsoazevedo.radiohz.ui.FrameTags
import com.celsoazevedo.radiohz.ui.RadioHzApp
import com.celsoazevedo.radiohz.ui.navigation.Destination
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * docs/data.md, refreshing: a home section that is missing or no longer fresh is checked again when
 * Stations shows again, after another tab, a page over it or the app's return, and when the phone
 * comes back online while Stations shows, and fetched then, once, under the back-off; so are the
 * countries and the languages, which the home page reads too, and the languages while their page
 * shows. A list that is fresh is not asked for again, however often the page shows, the phone turns
 * or the network comes back. The whole app over the real data layer, its requests counted at the
 * local server that stands in for radio-browser.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class StationsFreshListsTest {
    private val rig = DataTestRig()
    private val compose = createAndroidComposeRule<ComponentActivity>()

    /** The whole app holds paged lists ([UiDispatcherReset]). */
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(rig).around(UiDispatcherReset()).around(compose)

    private val graph: AppGraph =
        object : AppGraph by TestAppGraph() {
            override val stations = rig.stations
            override val references = rig.references
            override val settings = rig.settings
            // Read from the database alone; no logo of the user's is kept here.
            override val ownStations =
                RoomOwnStationRepository(
                    rig.database,
                    OwnLogos({ error("No logo is kept") }),
                    { rig.time.now },
                ) {
                    null
                }
        }

    private val restoration = StateRestorationTester(compose)

    /** radio-browser's language of the app, shown in British English. */
    private val english = Language("en", "english")

    /** The home page's lists, in the United Kingdom, in English. */
    private val home = homeSections(Country("GB"), english)

    /**
     * The whole app on Stations, the languages arranged to show [languages] first: English, saved
     * and fresh, unless a test says otherwise, so that the home page's sections are the same
     * throughout.
     */
    private fun show(languages: ListState<List<Language>> = ListState.Showing(listOf(english))) {
        runBlocking { rig.givenLanguages(languages) }
        rig.phoneCountry = Country("GB")
        restoration.setContent { RadioHzApp(graph) }
        // The frame shows its pages once the settings are read from their store.
        compose.waitUntil(WAIT_MILLIS) {
            compose
                .onAllNodes(hasTestTag(Destination.Stations.toString()))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
    }

    /**
     * Each home list arranged to show [state] ([DataTestRig.givenList]), each with a station, and
     * the countries with stations in the same state, with radio-browser's countries.
     */
    private fun given(
        state: (Int) -> ListState<List<com.celsoazevedo.radiohz.data.model.Station>>,
    ) = runBlocking {
        home.forEachIndexed { i, list -> rig.givenList(list, state(i)) }
        val countries =
            when (val first = state(0)) {
                is ListState.Showing ->
                    ListState.Showing(SampleData.countriesByStations, first.refreshFailed)
                ListState.Loading -> ListState.Loading
                ListState.Empty -> ListState.Empty
                ListState.Error -> ListState.Error
            }
        rig.givenCountries(countries)
    }

    private fun stationsOf(i: Int) =
        listOf(
            SampleData.harbourJazz.copy(
                id = "0a1b2c3d-0000-4000-8000-1000000000%02d".format(Locale.ROOT, i),
                name = "Station $i",
            ),
        )

    /**
     * Asserts that the server has had [count] requests since the last call, for [lists] different
     * lists, as [why] says; a request that has not come within 10 seconds is counted as none, and
     * one more is looked for in the next 100 ms. The screen's own work starts the requests, so the
     * screen runs while the test waits for them ([waitWhileTheScreenRuns]).
     */
    private fun assertRequests(count: Int, lists: Int, why: String) {
        val taken = mutableListOf<String>()
        val take = {
            while (true) taken +=
                rig.server.server.takeRequest(0, TimeUnit.SECONDS)?.target ?: break
        }
        compose.waitWhileTheScreenRuns(WAIT_MILLIS) {
            take()
            taken.size >= count
        }
        compose.letTheScreenRun(100)
        take()
        assertEquals("$why: $taken", count, taken.size)
        assertEquals(
            "$why: $taken",
            lists,
            taken.map { it.substringBefore("&offset") }.toSet().size,
        )
    }

    private fun assertNoRequests(why: String) = assertRequests(0, 0, why)

    private fun openFavourites() {
        compose
            .onNode(hasText("Favourites") and hasAnyAncestor(hasTestTag(FrameTags.BOTTOM_BAR)))
            .performClick()
        compose.onNodeWithTag(Destination.Favourites.toString()).assertExists()
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithTag(Destination.Stations.toString()).assertExists()
    }

    /** Waits for [text] to show at least once, as each failed section's error does. */
    private fun awaitShown(text: String) =
        compose.waitUntil(WAIT_MILLIS) {
            compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
        }

    @Test
    fun aSectionThatFailedOfflineIsFetchedOnceWhenStationsShowsAgain() {
        rig.online.value = false
        given { ListState.Error }
        show()
        awaitShown(ERROR)
        assertNoRequests("Offline, a list was asked for")
        given { ListState.Showing(stationsOf(it)) }
        openFavourites()
        rig.online.value = true
        assertNoRequests("A list was asked for while another tab showed")

        back()

        // The five sections' lists and the countries; the languages are fresh.
        assertRequests(6, 6, "Stations shown again did not ask once for each list it lacks")
        awaitShown("Station 0")
        // Fresh now: not asked for again, from another tab or by turning the phone.
        openFavourites()
        back()
        restoration.emulateSavedInstanceStateRestore()
        assertNoRequests("A fresh list was asked for again")
    }

    @Test
    fun aListThatTurnedStaleIsFetchedOnceWhenStationsShowsAgain() {
        given { ListState.Showing(stationsOf(it)) }
        show()
        awaitShown("Station 0")
        assertNoRequests("A fresh list was asked for")
        openFavourites()
        rig.time.advance(LIST_FRESHNESS)

        back()

        // The countries and the languages, fresh for as long as the station lists, are asked for
        // with them.
        assertRequests(7, 7, "Stations shown again did not ask once for each list gone stale")
        openFavourites()
        back()
        assertNoRequests("A fresh list was asked for again")
    }

    @Test
    fun aListThatTurnedStaleIsFetchedOnceWhenTheAppComesBack() {
        given { ListState.Showing(stationsOf(it)) }
        show()
        awaitShown("Station 0")
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rig.time.advance(LIST_FRESHNESS)

        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

        assertRequests(7, 7, "The app's return did not ask once for each list gone stale")
    }

    /**
     * A list whose fetch failed is not asked for again while its back-off runs, however often the
     * page shows; once it has run, the page showing asks again. Each request that fails is tried on
     * the second server name too.
     */
    @Test
    fun aListThatFailedIsAskedForAgainOnlyOnceItsBackOffHasRun() {
        given { ListState.Error }
        show()
        awaitShown(ERROR)
        assertRequests(12, 6, "Each list was not asked for on both names once")
        openFavourites()
        back()
        assertNoRequests("A list was asked for again within its back-off")
        openFavourites()
        rig.time.advance(FIRST_BACK_OFF)

        back()

        assertRequests(12, 6, "Stations shown again after the back-off did not ask again")
    }

    @Test
    fun aSectionThatFailedOfflineIsFetchedOnceWhenThePhoneComesBackOnlineOnStations() {
        rig.online.value = false
        given { ListState.Error }
        show()
        awaitShown(ERROR)
        given { ListState.Showing(stationsOf(it)) }

        rig.online.value = true

        assertRequests(6, 6, "Back online on Stations, it did not ask once for each list it lacks")
        awaitShown("Station 0")
        rig.online.value = false
        rig.online.value = true
        assertNoRequests("A fresh list was asked for again when the phone came back online")
    }

    /**
     * The home page reads the languages too, so they are offline from its first showing, and the
     * section of the app's language is not there.
     */
    @Test
    fun theLanguagesThatFailedOfflineAreFetchedOnceWhenThePhoneComesBackOnline() {
        given { ListState.Showing(stationsOf(it)) }
        rig.online.value = false
        show(languages = ListState.Error)
        awaitShown("Station 0")
        compose.openFilters("Language")
        awaitShown("Could not load languages")
        assertNoRequests("Offline, the languages were asked for")

        rig.online.value = true

        // The server fails them still, so the request is tried on the second name too.
        assertRequests(2, 1, "Back online on their page, the languages were not asked for once")
    }

    /**
     * docs/data.md, local first: the stations the user added are read from the phone alone, so
     * offline, with nothing else saved, the home page's last section shows them, asks for nothing
     * and never says "Could not update".
     */
    @Test
    fun offlineTheUsersStationsShowFromThePhone() {
        rig.online.value = false
        given { ListState.Error }
        runBlocking {
            rig.givenStored(
                SampleData.meadowTalk.copy(
                    id = "0a1b2c3d-0000-4000-8000-300000000001",
                    name = "My Station",
                    tags = "",
                    countryCode = "",
                    state = "",
                    codec = "",
                    bitrate = 0,
                    source = StationSource.Own,
                ),
            )
        }
        show()
        awaitShown(ERROR)

        compose
            .onNode(
                hasScrollToIndexAction() and
                    hasAnyAncestor(hasTestTag(Destination.Stations.toString())),
            )
            .performScrollToNode(hasText("My Station"))

        compose.onNode(isHeading() and hasText("Your stations")).assertExists()
        compose.onNodeWithText("Could not update").assertDoesNotExist()
        assertNoRequests("Offline, a list was asked for")
    }

    private companion object {
        const val ERROR = "Could not load stations"

        /** Far longer than the local server and the in-memory database take. */
        const val WAIT_MILLIS = 10_000L
    }
}

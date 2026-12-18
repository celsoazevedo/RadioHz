package com.celsoazevedo.radiohz.wholeapp

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.station
import com.celsoazevedo.radiohz.testing.Directory
import com.celsoazevedo.radiohz.testing.DirectoryStation
import com.celsoazevedo.radiohz.testing.WholeApp
import com.celsoazevedo.radiohz.testing.playerShowing
import com.celsoazevedo.radiohz.testing.scrollHomeTo
import com.celsoazevedo.radiohz.testing.showsPage
import com.celsoazevedo.radiohz.testing.stationRow
import com.celsoazevedo.radiohz.testing.string
import com.celsoazevedo.radiohz.testing.tapTab
import com.celsoazevedo.radiohz.testing.waitForNoNode
import com.celsoazevedo.radiohz.testing.waitForNode
import com.celsoazevedo.radiohz.ui.format.countryName
import com.celsoazevedo.radiohz.ui.format.languageInSentence
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.stations.Genre
import com.celsoazevedo.radiohz.ui.stations.homeSections
import com.celsoazevedo.radiohz.ui.stations.languageOf
import java.time.Duration
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import mockwebserver3.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Stations tab through its real screens, against the made-up station directory
 * (docs/features/stations.md; docs/data.md, requests, paging, search and refreshing): the home
 * sections, the genres and the countries, the Genres and Countries pages, the full lists a page at
 * a time, search with text and filters, playing from each, the playing station left unmarked, and
 * the saved lists when radio-browser fails or the phone is offline.
 */
@RunWith(AndroidJUnit4::class)
class StationsFlowTest {
    @get:Rule(order = 0) val app = WholeApp()

    @get:Rule(order = 1) val compose = app.composeRule()

    private val locale
        get() = app.application.resources.configuration.locales[0]

    /**
     * The home page (stations.md, what it shows): the genres, the countries, then "Popular in
     * <country>" for the country Automatic gives on this device (from its SIM, network or region),
     * "Popular worldwide", "Popular in <language>" for the device's language, "Most voted" and "New
     * stations", each with up to 8 stations from its list, fetched once from the start of the list
     * (data.md, requests). The countries are the device's first, then the 12 with the most stations
     * in radio-browser's list, asked for once.
     */
    @Test
    fun theHomeSectionsLoadFromTheDirectory() {
        val directory = app.directory
        val country = stationsCountry()
        app.openApp()
        compose.showsPage(Destination.Stations)

        val language = checkNotNull(homeLanguage()) { "radio-browser has no $locale" }
        val lists = homeSections(country, language)
        assertEquals(
            "The sections the document lists",
            listOfNotNull(
                country?.let { ListKey.PopularInCountry(it) },
                ListKey.PopularWorldwide,
                ListKey.PopularInLanguage(language),
                ListKey.MostVoted,
                ListKey.NewStations,
            ),
            lists,
        )
        lists.forEach { list ->
            scrollToSection(list)
            val query = query(list)
            home().performScrollToNode(stationRow(directory.station(query, 8).name))
            compose
                .onAllNodes(stationRow(directory.station(query, 9).name))
                .fetchSemanticsNodes()
                .let {
                    assertTrue("A section shows at most 8 stations", it.isEmpty())
                }
            assertEquals("Fetched once, from the start", listOf(0), offsets(query))
        }
        // Every genre, then the countries: the device's, then the most stations first.
        home().performScrollToIndex(0)
        Genre.entries.forEach {
            compose.onNode(shortcut(app.string(it.label))).performScrollTo()
        }
        val countries =
            listOfNotNull(country) +
                listOf("US", "DE", "FR", "BR", "RU", "CN", "GR", "GB", "MX", "IT", "ES", "AU", "CA")
                    .map(::Country)
                    .filter { it != country }
                    .take(12)
        countries.forEach {
            compose.waitForNode(shortcut(countryName(it, locale)))
            compose.onNode(shortcut(countryName(it, locale))).performScrollTo()
        }
        assertEquals(
            "The countries asked for once",
            1,
            app.radioBrowser.requests.count { it.url.encodedPath == Directory.COUNTRIES },
        )
    }

    /**
     * A section's header opens its full list, which loads a page at a time as the user scrolls
     * (data.md, paging): rows from the second, third and later pages come in, each page requested
     * once, in order, and only so far as the user went. A row of a later page plays: the mini
     * player shows it and the player plays it.
     */
    @Test
    fun aSectionHeaderOpensItsFullListWhichLoadsPagesAsTheUserScrollsAndPlays() {
        val directory = app.directory
        val worldwide = directory.popularWorldwide()
        // Far longer than the user scrolls, as the real list is.
        directory.size = { 1000 }
        app.openApp()
        compose.showsPage(Destination.Stations)
        showSection(ListKey.PopularWorldwide)

        home().performScrollToNode(header(title(ListKey.PopularWorldwide)))
        compose.onNode(header(title(ListKey.PopularWorldwide))).performClick()

        compose.showsPage(Destination.StationList(ListKey.PopularWorldwide))
        compose.onNode(isHeading() and hasText(title(ListKey.PopularWorldwide))).assertExists()
        compose.waitForNode(stationRow(directory.station(worldwide, 1).name))
        val opened = pages(worldwide)
        scrollUntilShown(directory.station(worldwide, 60).name)
        scrollUntilShown(directory.station(worldwide, 105).name)
        val station = directory.station(worldwide, 205)
        scrollUntilShown(station.name)
        val scrolled = pages(worldwide)
        assertTrue("Pages came as the user scrolled: $opened, then $scrolled", scrolled > opened)
        assertTrue("Not the whole list: $scrolled pages", scrolled < 10)

        compose.onNode(list()).performScrollToNode(stationRow(station.name))
        compose.onNode(stationRow(station.name)).performClick()
        playsInThePlayer(station)
    }

    /**
     * Opening a full list asks for its first page, and at most the next one ahead of the user, not
     * pages the user has not scrolled towards (stations.md, actions: loaded a page at a time as the
     * user scrolls; data.md, paging). The list opens from its genre, so nothing of it is saved.
     */
    @Test
    fun openingAFullListFetchesNoPageTheUserHasNotScrolledTowards() {
        val directory = app.directory
        val pop = directory.genre("pop")
        directory.size = { 1000 }
        app.openApp()
        compose.showsPage(Destination.Stations)
        compose.waitForNode(shortcut(title(Genre.Pop.list)))

        compose.onNode(shortcut(title(Genre.Pop.list))).performScrollTo().performClick()

        compose.showsPage(Destination.StationList(Genre.Pop.list))
        compose.waitForNode(stationRow(directory.station(pop, 1).name))
        // Time for any page the app would fetch on its own, the user still at the top.
        app.holdsFor("the user to read the top of the list", seconds = 3) { true }
        val offsets = offsets(pop)
        assertTrue(
            "Fetched before scrolling: $offsets",
            offsets in listOf(listOf(0), listOf(0, 50)),
        )
    }

    /**
     * A genre opens its list in full, which loads more as the user scrolls; Back returns to the
     * Stations page. A country opens its "Popular in" list.
     */
    @Test
    fun aGenreAndACountryOpenTheirFullLists() {
        val directory = app.directory
        val pop = directory.genre("pop")
        app.openApp()
        compose.showsPage(Destination.Stations)
        compose.waitForNode(shortcut(title(Genre.Pop.list)))

        compose.onNode(shortcut(title(Genre.Pop.list))).performScrollTo().performClick()

        compose.showsPage(Destination.StationList(Genre.Pop.list))
        compose.onNode(isHeading() and hasText(title(Genre.Pop.list))).assertExists()
        compose.waitForNode(stationRow(directory.station(pop, 1).name))
        scrollUntilShown(directory.station(pop, 60).name)
        assertTrue(pages(pop) >= 2)

        app.systemBack()
        compose.showsPage(Destination.Stations)

        val germany = countryName(Country("DE"), locale)
        compose.waitForNode(shortcut(germany))
        compose.onNode(shortcut(germany)).performScrollTo().performClick()
        compose.showsPage(Destination.StationList(ListKey.PopularInCountry(Country("DE"))))
        compose.waitForNode(stationRow(directory.station(directory.popularIn("DE"), 1).name))
        app.systemBack()
        compose.showsPage(Destination.Stations)
    }

    /**
     * The Genres header opens the page of every genre, each opening its list; the Countries header
     * the page of every country the device knows, with its search, each opening its "Popular in"
     * list (stations.md, genres and countries). Back goes back a page at a time.
     */
    @Test
    fun theGenresAndCountriesPagesOpenTheirLists() {
        val directory = app.directory
        app.openApp()
        compose.showsPage(Destination.Stations)

        compose.waitForNode(header(app.string(R.string.stations_genres)))
        compose.onNode(header(app.string(R.string.stations_genres))).performClick()
        compose.showsPage(Destination.Genres)
        val jazz = app.string(R.string.stations_genre_jazz)
        compose.waitForNode(hasText(jazz) and hasClickAction())
        compose.onNode(hasText(jazz) and hasClickAction()).performScrollTo().performClick()
        compose.showsPage(Destination.StationList(ListKey.Genre("jazz")))
        compose.waitForNode(stationRow(directory.station(directory.genre("jazz"), 1).name))
        app.systemBack()
        compose.showsPage(Destination.Genres)
        app.systemBack()
        compose.showsPage(Destination.Stations)

        compose.onNode(header(app.string(R.string.stations_countries))).performClick()
        compose.showsPage(Destination.Countries)
        val portugal = countryName(Country("PT"), locale)
        compose.waitForNode(hasSetTextAction())
        compose.onNode(hasSetTextAction()).performTextInput(portugal)
        // The country's row, not the search bar that holds its name.
        val countryRow = hasText(portugal) and hasClickAction() and !hasSetTextAction()
        compose.waitForNode(countryRow)
        compose.onNode(countryRow).performClick()
        compose.showsPage(Destination.StationList(ListKey.PopularInCountry(Country("PT"))))
        compose.waitForNode(stationRow(directory.station(directory.popularIn("PT"), 1).name))
        app.systemBack()
        compose.showsPage(Destination.Countries)
    }

    /**
     * Text searched from the keyboard (stations.md, actions): its results take the place of the
     * home page, and one of them plays.
     */
    @Test
    fun aSearchByTextShowsItsResultsAndOnePlays() {
        val directory = app.directory
        val harbour = mapOf("name" to "Harbour")
        app.openApp()
        compose.showsPage(Destination.Stations)
        compose.waitForNode(homeShows())

        search("Harbour")

        val station = directory.station(harbour, 1)
        compose.waitForNode(stationRow(station.name))
        compose.waitForNoNode(homeShows())
        assertTrue(pages(harbour) >= 1)

        compose.onNode(stationRow(station.name)).performClick()
        playsInThePlayer(station)
    }

    /**
     * A filter from the filters sheet (stations.md, filters and search results): with text it
     * narrows the search, and its chip over the results names it and clears it; without text, two
     * filters, and then one alone, are a search of their own. Clearing every filter with no text
     * brings the home page back.
     */
    @Test
    fun filtersSearchWithAndWithoutTextAndTheirChipsClearThem() {
        val directory = app.directory
        val portugal = countryName(Country("PT"), locale)
        val jazz = app.string(R.string.stations_genre_jazz)
        app.openApp()
        compose.showsPage(Destination.Stations)
        compose.waitForNode(homeShows())
        search("Harbour")
        compose.waitForNode(stationRow(directory.station(mapOf("name" to "Harbour"), 1).name))

        chooseFilter(R.string.stations_filter_country, portugal)

        val harbourInPortugal = mapOf("name" to "Harbour", "countrycode" to "PT")
        compose.waitForNode(stationRow(directory.station(harbourInPortugal, 1).name))
        assertTrue(pages(harbourInPortugal) >= 1)
        compose.onNode(filterChip(portugal)).performClick()
        compose.waitForNode(stationRow(directory.station(mapOf("name" to "Harbour"), 1).name))
        compose.waitForNoNode(filterChip(portugal))

        compose.onNode(hasSetTextAction()).performTextClearance()
        compose.waitForNode(homeShows())
        chooseFilter(R.string.stations_filter_country, portugal)
        chooseFilter(R.string.stations_filter_genre, jazz)

        val jazzInPortugal = mapOf("countrycode" to "PT", "tag" to "jazz")
        compose.waitForNode(stationRow(directory.station(jazzInPortugal, 1).name))
        compose.onNode(filterChip(portugal)).assertExists()
        compose.onNode(filterChip(jazz)).performClick()
        compose.waitForNode(stationRow(directory.station(mapOf("countrycode" to "PT"), 1).name))
        compose.onNode(filterChip(portugal)).performClick()
        compose.waitForNode(homeShows())
        assertTrue(pages(jazzInPortugal) >= 1)
    }

    /**
     * The playing station is marked in Favourites ("Playing now", favourites.md, what it shows) and
     * in History (the session in progress reads "now" and has no play button, history.md), but not
     * on the Stations page, whose rows look the same whatever plays (stations.md, station row). The
     * station plays from a home section.
     */
    @Test
    fun theStationsPageDoesNotMarkThePlayingStationButFavouritesAndHistoryDo() {
        val directory = app.directory
        val station = directory.station(directory.popularWorldwide(), 1)
        app.openApp()
        compose.showsPage(Destination.Stations)
        showSection(ListKey.PopularWorldwide)

        home().performScrollToNode(stationRow(station.name))
        compose.onNode(stationRow(station.name)).performClick()

        playsInThePlayer(station)
        compose.onNode(stationRow(station.name)).assertExists()
        assertNothingMarked()
        val heart =
            hasContentDescription(app.string(R.string.add_station_to_favourites, station.name))
        // The mini player took room under the list: the row may be under its lower edge now.
        home().performScrollToNode(heart)
        compose.onNode(heart).performClick()
        app.waitFor("the favourite") {
            app.rows("SELECT station_id FROM favourites") == listOf(listOf(station.id))
        }
        app.waitFor("the session") {
            app.rows("SELECT station_id FROM sessions WHERE ended_at IS NULL") ==
                listOf(listOf(station.id))
        }

        compose.tapTab(app, R.string.tab_favourites)
        compose.showsPage(Destination.Favourites)
        compose.waitForNode(stationRow(station.name) and hasText(app.string(R.string.playing_now)))

        compose.tapTab(app, R.string.tab_history)
        compose.showsPage(Destination.History())
        // "18:32 - now": the span of the session in progress.
        val now = app.string(R.string.time_range_now, "")
        compose.waitForNode(stationRow(station.name) and hasText(now, substring = true))
        val play = app.string(R.string.history_play_station, station.name)
        compose.onNode(hasContentDescription(play)).assertDoesNotExist()

        compose.tapTab(app, R.string.tab_stations)
        compose.showsPage(Destination.Stations)
        showSection(ListKey.PopularWorldwide)
        assertNothingMarked()
    }

    /**
     * Saved lists more than a day old, with radio-browser failing: each section shows its saved
     * stations with "Could not update" (stations.md, states; data.md, refreshing). Once
     * radio-browser works again, the section's Retry, its first, which the 30-second limit allows,
     * updates it and the line goes.
     */
    @Test
    fun whenRadioBrowserFailsTheSavedListsShowAndRetryUpdatesThemOnceItWorks() {
        val directory = app.directory
        val lists = givenSavedHomeListsOlderThanADay()
        directory.failing = true
        val before = searches().size
        app.openApp()
        compose.showsPage(Destination.Stations)

        val worldwide = title(ListKey.PopularWorldwide)
        val retry = hasContentDescription(app.string(R.string.retry_named, worldwide))
        lists.take(2).forEach { list ->
            scrollToSection(list)
            compose.waitForNode(
                hasContentDescription(app.string(R.string.retry_named, title(list))),
            )
        }
        compose
            .onAllNodes(hasText(app.string(R.string.could_not_update)))
            .fetchSemanticsNodes()
            .let {
                assertTrue("Could not update", it.isNotEmpty())
            }
        assertTrue("The old lists were asked for", searches().size > before)

        directory.failing = false
        home().performScrollToNode(retry)
        compose.onNode(retry).performClick()

        app.waitFor("the list updated") {
            val fetched =
                app.rows("SELECT fetched_at FROM lists WHERE `key` = '$WORLDWIDE_KEY'").single()[0]
            System.currentTimeMillis() - fetched!!.toLong() < Duration.ofMinutes(1).toMillis()
        }
        compose.waitForNoNode(retry)
        compose
            .onNode(stationRow(directory.station(directory.popularWorldwide(), 1).name))
            .assertExists()
    }

    /**
     * With no network at all, saved lists more than a day old show as they are, and nothing is
     * asked of radio-browser (data.md, refreshing: offline, nothing is requested).
     */
    @Test
    fun withNoNetworkTheSavedListsShowAndNothingIsRequested() {
        val directory = app.directory
        val lists = givenSavedHomeListsOlderThanADay()
        app.setNetwork(on = false)
        val before = app.radioBrowser.requests.size

        app.openApp()
        compose.showsPage(Destination.Stations)

        lists.forEach { list -> scrollToSection(list) }
        app.holdsFor("no request to radio-browser", seconds = 3) {
            app.radioBrowser.requests.size == before
        }
    }

    /**
     * A home section that could not be fetched while the phone was offline is fetched once the
     * phone comes back online while Stations shows, with no Retry (data.md, refreshing).
     */
    @Test
    fun aSectionThatFailedOfflineIsFetchedWhenThePhoneComesBackOnlineOnStations() {
        app.directory
        app.setNetwork(on = false)
        app.openApp()
        compose.showsPage(Destination.Stations)
        compose.waitForNode(hasText(app.string(R.string.stations_error)))

        app.setNetwork(on = true)

        homeLists().forEach { showSection(it) }
    }

    /**
     * Back online while another tab shows, a home section that failed offline is asked for once
     * Stations shows again, and not before (data.md, refreshing).
     */
    @Test
    fun aSectionThatFailedOfflineIsFetchedWhenStationsShowsAgain() {
        app.directory
        app.setNetwork(on = false)
        app.openApp()
        compose.showsPage(Destination.Stations)
        compose.waitForNode(hasText(app.string(R.string.stations_error)))
        compose.tapTab(app, R.string.tab_favourites)
        compose.showsPage(Destination.Favourites)

        app.setNetwork(on = true)

        app.holdsFor("no list asked for while Favourites shows", seconds = 3) {
            searches().isEmpty()
        }
        compose.tapTab(app, R.string.tab_stations)
        compose.showsPage(Destination.Stations)
        homeLists().forEach { showSection(it) }
    }

    /**
     * The home page's lists, fetched through the app's own station repository as the home page
     * fetches them, then made older than a day, the lists' freshness (data.md, numbers), through
     * the database. Returns them.
     */
    private fun givenSavedHomeListsOlderThanADay(): List<ListKey> {
        val lists = homeLists()
        runBlocking {
            lists.forEach { list ->
                app.graph.stations.section(list).first { it is ListState.Showing }
            }
        }
        val day = Duration.ofHours(25).toMillis()
        app.database.openHelper.writableDatabase.execSQL(
            "UPDATE lists SET fetched_at = fetched_at - $day, opened_at = opened_at - $day",
        )
        return lists
    }

    /** The home page's sections on this device, its language's among them. */
    private fun homeLists(): List<ListKey> = homeSections(stationsCountry(), homeLanguage())

    /**
     * radio-browser's language of the device's, as the home page finds it once the languages are
     * read, or null when radio-browser has none with stations in it.
     */
    private fun homeLanguage(): Language? = runBlocking {
        val languages = app.graph.references.languages.first { it is ListState.Showing }
        languageOf(locale, (languages as ListState.Showing).items)
    }

    /**
     * The country the Stations page uses: Automatic's, from this phone's SIM, network or region.
     */
    private fun stationsCountry(): Country? = runBlocking {
        app.graph.settings.stationsCountry.first()
    }

    /**
     * Scrolls the home page to [list]'s section, and waits for its first station. Every home list
     * is saved first, so no section above it grows as it loads and pushes it off the screen.
     */
    private fun showSection(list: ListKey) {
        val lists = homeLists().size
        app.waitFor("the home lists") {
            app.rows("SELECT COUNT(*) FROM list_entries GROUP BY list_id").size >= lists
        }
        scrollToSection(list)
    }

    /**
     * Scrolls the home page to [list]'s header, then on to its first station once it has come: on a
     * tall window the header can end the screen, with the stations under it not composed yet.
     */
    private fun scrollToSection(list: ListKey) {
        home().performScrollToNode(header(title(list)))
        compose.scrollHomeTo(stationRow(app.directory.station(query(list), 1).name))
    }

    /** Types [text] in the search bar and searches for it from the keyboard. */
    private fun search(text: String) {
        compose.onNode(hasSetTextAction()).performTextInput(text)
        compose.onNode(hasSetTextAction()).performImeAction()
    }

    /** Opens the filters, sets the filter called [filter] to [choice], and closes the filters. */
    private fun chooseFilter(filter: Int, choice: String) {
        compose.onNode(hasContentDescription(app.string(R.string.stations_filters))).performClick()
        compose.waitForNode(hasText(app.string(filter)) and hasClickAction())
        compose.onNode(hasText(app.string(filter)) and hasClickAction()).performClick()
        val choices = hasScrollToIndexAction() and isChoices()
        compose.waitForNode(choices)
        compose.onNode(choices).performScrollToNode(choiceRow(choice))
        compose.onNode(choiceRow(choice)).performClick()
        compose.waitForNoNode(choices)
        compose.onNode(hasContentDescription(app.string(R.string.stations_close))).performClick()
        compose.waitForNoNode(hasContentDescription(app.string(R.string.stations_close)))
    }

    /**
     * Drags up the open full list or search results, as the user scrolls, until the row of [name]
     * shows. Pages are fetched on the way, so it waits for them, up to 30 seconds. Each drag moves
     * the list by less than its height and stops before the finger lifts, so that it does not fling
     * past rows unseen, as a swipe does on a tall tablet.
     */
    private fun scrollUntilShown(name: String) {
        val end = System.nanoTime() + 30_000_000_000L
        while (compose.onAllNodes(stationRow(name)).fetchSemanticsNodes().isEmpty()) {
            check(System.nanoTime() < end) { "$name never showed; ${whereTheListStopped()}" }
            compose.onNode(list()).performTouchInput {
                down(Offset(centerX, height * 0.9f))
                repeat(DRAG_STEPS) { moveBy(Offset(0f, -height * 0.8f / DRAG_STEPS), 30) }
                // Still for longer than a fling looks back, so that the list stops where it is.
                advanceEventTime(200)
                up()
            }
            compose.waitForIdle()
        }
    }

    /**
     * Where a list that stopped short stands, to tell a page never asked for or never answered from
     * scrolling that was too slow: the pages asked for and the rows on screen.
     */
    private fun whereTheListStopped(): String {
        val pages =
            searches().map {
                "${it.url.queryParameter("order")}@${it.url.queryParameter("offset")}"
            }
        val rows =
            compose
                .onAllNodes(hasClickAction() and hasAnyAncestor(list()))
                .fetchSemanticsNodes()
                .mapNotNull { node ->
                    node.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text
                }
        return "pages asked for $pages, rows on screen $rows"
    }

    /**
     * The mini player, or the pane, shows [station], and the player has it and plays it
     * (stations.md, actions: a tap on a row starts playback and the mini player appears).
     */
    private fun playsInThePlayer(station: DirectoryStation) {
        compose.waitForNode(playerShowing(station.name))
        app.waitFor("playing ${station.name}") {
            app.player.state.value.item?.station?.id == station.id &&
                app.status() == PlayerStatus.Playing
        }
    }

    /** No row on screen reads "Playing now". */
    private fun assertNothingMarked() {
        compose.onAllNodes(hasText(app.string(R.string.playing_now))).fetchSemanticsNodes().let {
            assertTrue("Marked as playing: $it", it.isEmpty())
        }
    }

    /** The station searches radio-browser has had, in order. */
    private fun searches(): List<RecordedRequest> =
        app.radioBrowser.requests.filter { it.url.encodedPath == Directory.SEARCH }

    /**
     * The offsets of the requests for the list [query] names, as [Directory] names lists, in order;
     * each must ask for a page of 50 (data.md, numbers).
     */
    private fun offsets(query: Map<String, String>): List<Int> =
        searches()
            .filter { request ->
                val url = request.url
                val named =
                    url.queryParameterNames
                        .filter { it !in PAGING_AND_ORDER }
                        .associateWith { url.queryParameter(it).orEmpty() }
                // New stations and Most voted are told from Popular worldwide by their order alone.
                val order =
                    url.queryParameter("order")?.takeIf { it == "changetimestamp" || it == "votes" }
                (if (order != null) named + ("order" to order) else named) == query
            }
            .map {
                assertEquals("50", it.url.queryParameter("limit"))
                it.url.queryParameter("offset")!!.toInt()
            }

    /**
     * How many pages of the list [query] names have been requested, checking that each was asked
     * for once, in order from the first (data.md, paging).
     */
    private fun pages(query: Map<String, String>): Int {
        val offsets = offsets(query)
        assertEquals("Each page once, in order", List(offsets.size) { it * 50 }, offsets)
        return offsets.size
    }

    /** The query that names [list] in [Directory]. */
    private fun query(list: ListKey): Map<String, String> =
        when (list) {
            is ListKey.PopularInCountry -> app.directory.popularIn(list.country.code)
            ListKey.PopularWorldwide -> app.directory.popularWorldwide()
            is ListKey.PopularInLanguage -> app.directory.popularInLanguage(list.language.name)
            ListKey.MostVoted -> app.directory.mostVoted()
            ListKey.NewStations -> app.directory.newStations()
            is ListKey.Genre -> app.directory.genre(list.tag)
            is ListKey.Search -> error("Not a home list")
        }

    /** What the page calls [list]: "Popular in Portugal", "Popular worldwide", "Jazz". */
    private fun title(list: ListKey): String =
        when (list) {
            is ListKey.PopularInCountry ->
                app.string(R.string.stations_popular_in, countryName(list.country, locale))
            ListKey.PopularWorldwide -> app.string(R.string.stations_popular_worldwide)
            is ListKey.PopularInLanguage ->
                app.string(
                    R.string.stations_popular_in_language,
                    languageInSentence(list.language, locale),
                )
            ListKey.MostVoted -> app.string(R.string.stations_most_voted)
            ListKey.NewStations -> app.string(R.string.stations_new)
            is ListKey.Genre -> app.string(Genre.ofTag(list.tag)!!.label)
            is ListKey.Search -> error("A search has no title")
        }

    /** The home page shows: its Genres header, at the top, is there. */
    private fun homeShows() = header(app.string(R.string.stations_genres))

    /** The home page's list of genres, countries and sections, once the home page is read. */
    private fun home(): SemanticsNodeInteraction {
        compose.waitForNode(hasScrollToIndexAction())
        return compose.onNode(hasScrollToIndexAction())
    }

    /** A full list's or the search results' stations. */
    private fun list() = hasScrollToIndexAction() and !isChoices()

    /** A section header, or a full list's title, that opens or names [title]. */
    private fun header(title: String) = isHeading() and hasText(title) and hasClickAction()

    /** A genre or a country on the home page, a button named by it: "Jazz", "Portugal". */
    private fun shortcut(label: String) =
        hasText(label) and
            hasClickAction() and
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)

    /** A filter's chip over the search results, which clears it. */
    private fun filterChip(label: String) = hasText(label) and hasClickAction() and !isChoice()

    /** A choice on a page of the filters. */
    private fun choiceRow(label: String) = hasText(label) and isChoice()

    private fun isChoice() =
        SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)

    private fun isChoices() = SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup)

    private companion object {
        /** The parameters that page and order a list, which [Directory] does not name lists by. */
        val PAGING_AND_ORDER =
            setOf("hidebroken", "order", "reverse", "offset", "limit", "tagExact", "languageExact")

        /** Popular worldwide's key in the lists table (data.md, requests). */
        const val WORLDWIDE_KEY = "hidebroken=true&order=clickcount&reverse=true"

        /** The moves each drag of a list is made of, 30 ms apart. */
        const val DRAG_STEPS = 10
    }
}

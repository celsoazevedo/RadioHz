package com.celsoazevedo.radiohz.ui.stations

import android.content.Context
import android.os.Looper
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertAll
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.height
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.FavouriteRepository
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.SearchSort
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.data.model.Theme
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer.Command
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerState
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.answerRemoveQuestion
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.assertNoRemoveQuestion
import com.celsoazevedo.radiohz.testing.assertRemoveQuestion
import com.celsoazevedo.radiohz.testing.assertScrollsClear
import com.celsoazevedo.radiohz.testing.textLayouts
import com.celsoazevedo.radiohz.testing.useKeyboard
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.format.countryName
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.theme.ContrastLevel
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import com.celsoazevedo.radiohz.ui.theme.themeColorScheme
import java.io.IOException
import java.time.Duration
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * What the Stations page shows and does (docs/features/stations.md), state by state and action by
 * action, against the app graph's fakes, on a phone. The country is the fakes' automatic one, the
 * United Kingdom. StationsAccessibilityTest checks the accessibility of each state.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp")
class StationsScreenTest {
    private val compose = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val britain = Country("GB")

    /**
     * The sample data, with a short "Popular in" section and the countries, so that Popular
     * worldwide shows on the phone without scrolling.
     */
    private val graph =
        TestAppGraph().withSampleData().apply {
            val local = SampleData.harbourJazz.copy(id = id(97), name = "Local Jazz")
            stations.put(local)
            stations.setList(ListKey.PopularInCountry(britain), ListState.Showing(listOf(local)))
            references.countriesByStations.value = ListState.Showing(SampleData.countriesByStations)
        }
    private val navigator = RecordingNavigator()
    private val portugal = Country("PT")
    private val jazzSearch = ListKey.Search("jazz")

    /** Stations only searches find, so that a row shown is a result, not a home section's. */
    private val found = SampleData.harbourJazz.copy(id = id(98), name = "Found Jazz")
    private val alsoFound = SampleData.meadowTalk.copy(id = id(99), name = "Also Found")

    private fun show(layout: WindowLayout = WindowLayout()) =
        compose.showStations(graph, navigator, layout)

    @Test
    fun theHomePageHasTheTitleSearchGenresCountriesAndSections() {
        graph.references.countriesByStations.value =
            ListState.Showing(SampleData.countriesByStations)
        show()

        compose.header("Stations").assertExists()
        compose
            .onNode(hasSetTextAction() and hasContentDescription("Search stations"))
            .assertExists()
        compose.onNodeWithContentDescription("Filters").assertExists()
        compose.header("Genres").assertExists()
        compose.header("Countries").assertExists()
        assertEquals(
            listOf(
                "Pop",
                "Rock",
                "News",
                "Talk",
                "Dance",
                "Oldies",
                "Classical",
                "Jazz",
                "Electronic",
                "Country music",
            ),
            shortcutsAfter("Genres"),
        )
        compose.header("Popular in United Kingdom").assertExists()
        compose.header("Popular worldwide").assertExists()
        compose.row("Harbour Jazz").assert(hasText("Bristol · jazz · swing"))
        compose.scrollTo(isHeading() and hasText("New stations"))
        compose.header("New stations").assertExists()
        // No genre has a section of its own.
        listOf("Rock", "News", "Jazz").forEach { compose.header(it).assertDoesNotExist() }
    }

    /**
     * The device's country first, then the twelve others with the most stations, most first, the
     * device's not again; each with its name alone for screen readers, none marked apart.
     */
    @Test
    fun theCountriesAreTheDevicesFirstThenTwelveByStationCountAllAlike() {
        graph.references.countriesByStations.value =
            ListState.Showing(SampleData.countriesByStations)
        show()

        val names = SampleData.countriesByStations.map { countryName(it, Locale.UK) }
        val britain = countryName(britain, Locale.UK)
        assertEquals(
            listOf(britain) + names.filter { it != britain }.take(12),
            shortcutsAfter("Countries"),
        )
        shortcutsAfter("Countries").forEach {
            compose
                .shortcut(it)
                .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
                .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
        }
    }

    @Test
    fun theCountriesShowLoadingAnErrorWithRetryAndCouldNotUpdate() {
        graph.references.countriesByStations.value = ListState.Loading
        show()
        compose.onNodeWithContentDescription("Loading").assertExists()

        graph.references.countriesByStations.value = ListState.Error
        compose.awaitText("Could not load countries")
        compose.onNodeWithContentDescription("Retry Countries").performClick()
        compose.waitForIdle()
        assertEquals(1, graph.references.countryRetries)

        graph.references.countriesByStations.value =
            ListState.Showing(listOf(Country("US")), refreshFailed = true)
        compose.awaitText("Could not update")
        compose.shortcut("United Kingdom").assertExists()
        compose.shortcut("United States").assertExists()
    }

    @Test
    fun withRadioBrowsersCountriesFoundEmptyTheDevicesCountryShowsAlone() {
        graph.references.countriesByStations.value = ListState.Empty
        show()

        assertEquals(listOf("United Kingdom"), shortcutsAfter("Countries"))
    }

    /**
     * The texts of the shortcuts in the row under the header called [heading], in their order from
     * the row's start, those beyond the window's edge included.
     */
    private fun shortcutsAfter(heading: String): List<String> {
        val top = compose.header(heading).fetchSemanticsNode().boundsInRoot.bottom
        val next =
            compose
                .onAllNodes(isHeading())
                .fetchSemanticsNodes()
                .map { it.boundsInRoot.top }
                .filter { it > top }
                .minOrNull() ?: Float.MAX_VALUE
        return compose
            .onAllNodes(hasRole(Role.Button) and hasClickAction())
            .fetchSemanticsNodes()
            .map { it to it.layoutInfo.coordinates.positionInRoot() }
            .filter { (_, at) -> at.y > top && at.y < next }
            .sortedBy { (_, at) -> at.x }
            .map { (node, _) -> node.config[SemanticsProperties.Text].joinToString { it.text } }
    }

    @Test
    fun scrolledSectionsAreNotDrawnUnderTheTitleOrTheSearchBar() {
        graph.withHomeSections()
        show()
        compose.waitUntilAtLeastOneExists(hasText(SampleData.meadowTalk.name), 5_000)

        compose.assertScrollsClear()
    }

    @Test
    fun aSectionShowsAtMostEightStations() {
        val many = (1..12).map { SampleData.harbourJazz.copy(id = id(it), name = "Station $it") }
        graph.stations.setList(ListKey.PopularWorldwide, ListState.Showing(many))
        show()

        compose.scrollTo(hasText("Station 8"))
        compose.onNodeWithText("Station 8").assertExists()
        compose.onNodeWithText("Station 9").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "en-rGB-w411dp-h600dp")
    fun aSectionsRowsAreComposedOnlyAsTheyScrollIntoView() {
        // A section composed whole, as one item of the list, would compose all eight rows in one
        // frame as soon as its first row showed.
        val eight = (1..8).map { SampleData.harbourJazz.copy(id = id(it), name = "Station $it") }
        graph.stations.setList(ListKey.PopularInCountry(britain), ListState.Showing(eight))
        show()

        compose.row("Station 1").assertExists()
        compose.onNodeWithText("Station 8").assertDoesNotExist()
        compose.scrollTo(hasText("Station 8"))
        compose.row("Station 8").assertExists()
    }

    @Test
    fun sectionsShowLoadingEmptyAndCouldNotUpdate() {
        graph.stations.setList(ListKey.PopularInCountry(britain), ListState.Loading)
        graph.stations.setList(ListKey.PopularWorldwide, ListState.Empty)
        graph.stations.setList(ListKey.MostVoted, ListState.Showing(listOf(SampleData.quietHours)))
        val failed = ListState.Showing(listOf(SampleData.meadowTalk), refreshFailed = true)
        graph.stations.setList(ListKey.NewStations, failed)
        show()

        // Popular in the United Kingdom has nothing saved yet: its indicator shows, at the top of
        // the room its stations will take.
        compose.onNodeWithContentDescription("Loading").assertExists()
        compose.scrollTo(hasText("No stations found"))
        compose.onNodeWithText("No stations found").assertExists()
        compose.scrollTo(hasText("Could not update"))
        compose.onNodeWithText("Could not update").assertExists()
        compose.row("Meadow Talk").assertExists()

        compose.onNodeWithText("Retry").performClick()
        compose.waitForIdle()
        assertEquals(listOf(ListKey.NewStations), graph.stations.retried)
    }

    @Test
    fun aSectionThatFailedWithNothingSavedOffersRetry() {
        graph.stations.setList(ListKey.PopularInCountry(britain), ListState.Error)
        show()

        compose.onNodeWithText("Could not load stations").assertExists()
        compose.onNodeWithText("Retry").performClick()
        compose.waitForIdle()

        assertEquals(listOf(ListKey.PopularInCountry(britain)), graph.stations.retried)
    }

    @Test
    fun eachSectionsRetrySaysWhichSectionItRetries() {
        graph.stations.setList(ListKey.PopularInCountry(britain), ListState.Error)
        val failed = ListState.Showing(listOf(SampleData.meadowTalk), refreshFailed = true)
        graph.stations.setList(ListKey.PopularWorldwide, failed)
        show()

        // Each shows the short word, and reads what it retries.
        compose
            .onNodeWithContentDescription("Retry Popular in United Kingdom")
            .assert(hasText("Retry"))
            .performClick()
        compose.scrollTo(hasContentDescription("Retry Popular worldwide"))
        compose
            .onNodeWithContentDescription("Retry Popular worldwide")
            .assert(hasText("Retry"))
            .performClick()
        compose.waitForIdle()

        assertEquals(
            listOf(ListKey.PopularInCountry(britain), ListKey.PopularWorldwide),
            graph.stations.retried,
        )
    }

    /**
     * docs/features/stations.md, popular in a language and most voted: each shows under its own
     * header, after Popular worldwide, and its Retry retries its own list.
     */
    @Test
    @Config(qualifiers = "+h2400dp")
    fun theLanguagesSectionAndMostVotedShowAfterPopularWorldwideAndRetryTheirLists() {
        val english = Language("en", "english")
        graph.references.languages.value = ListState.Showing(listOf(english))
        graph.stations.setList(ListKey.PopularInLanguage(english), ListState.Error)
        graph.stations.setList(ListKey.MostVoted, ListState.Error)
        show()

        val tops =
            listOf("Popular worldwide", "Popular in English", "Most voted", "New stations").map {
                compose.header(it).fetchSemanticsNode().boundsInRoot.top
            }
        assertEquals(tops.sorted(), tops)
        compose
            .onNodeWithContentDescription("Retry Popular in English")
            .assert(hasText("Retry"))
            .performClick()
        compose
            .onNodeWithContentDescription("Retry Most voted")
            .assert(hasText("Retry"))
            .performClick()
        compose.waitForIdle()

        assertEquals(
            listOf(ListKey.PopularInLanguage(english), ListKey.MostVoted),
            graph.stations.retried,
        )
    }

    /** The header of each opens its full list, as every section's does. */
    @Test
    @Config(qualifiers = "+h2400dp")
    fun theHeadersOfTheLanguagesSectionAndMostVotedOpenTheirFullLists() {
        val english = Language("en", "english")
        graph.references.languages.value = ListState.Showing(listOf(english))
        show()

        compose.header("Popular in English").performClick()
        compose.header("Most voted").performClick()

        assertEquals(
            listOf(
                Destination.StationList(ListKey.PopularInLanguage(english)),
                Destination.StationList(ListKey.MostVoted),
            ),
            navigator.calls,
        )
    }

    @Test
    fun theSectionsShowSavedListsAsTheyAreWhileOffline() {
        // Offline, a refresh fails and the saved list stays, under "Could not update".
        val saved = ListState.Showing(SampleData.stations, refreshFailed = true)
        graph.stations.setList(ListKey.PopularWorldwide, saved)
        show()

        compose.scrollTo(hasText("Harbour Jazz"))
        compose.row("Harbour Jazz").assertExists()
        compose.scrollTo(hasText("Quiet Hours Ambient"))
        compose.row("Quiet Hours Ambient").assertExists()
    }

    @Test
    fun withoutACountryNoCountryLeadsTheCountriesAndThereIsNoCountrySection() {
        graph.settings.automaticCountry.value = null
        graph.references.countriesByStations.value =
            ListState.Showing(SampleData.countriesByStations)
        show()

        compose.header("Popular worldwide").assertExists()
        assertEquals("United States", shortcutsAfter("Countries").first())
        assertEquals(12, shortcutsAfter("Countries").size)
        compose.onNode(hasText("Popular in", substring = true)).assertDoesNotExist()
    }

    @Test
    fun theShortcutsAreButtonsNamedByTheirGenreOrCountryWithNoCheckedState() {
        graph.references.countriesByStations.value =
            ListState.Showing(SampleData.countriesByStations)
        show()

        listOf("United Kingdom", "Germany", "Pop", "Jazz", "Country music").forEach { label ->
            compose
                .shortcut(label)
                .assert(hasClickAction())
                .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
                .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
                .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ToggleableState))
        }
        // The headers open the pages of them all, and say so.
        listOf("Genres" to "Show all genres", "Countries" to "Show all countries").forEach {
            (title, action) ->
            compose
                .header(title)
                .assert(
                    SemanticsMatcher("$action") { node ->
                        node.config.getOrNull(SemanticsActions.OnClick)?.label == action
                    },
                )
        }
    }

    @Test
    fun tappingARowPlaysTheStationWithoutOpeningNowPlaying() {
        show()

        compose.row("Harbour Jazz").performClick()
        compose.waitForIdle()

        assertEquals(listOf(Command.PlayStation(SampleData.harbourJazz.id)), graph.player.commands)
        assertTrue(navigator.calls.isEmpty())
    }

    @Test
    fun playingAnotherStationWhileRecordingAsksFirst() {
        graph.player.state.value = SampleData.recording
        show()

        compose.row("Meadow Talk").performClick()

        compose.onNodeWithText("Stop the recording?").assertExists()
        assertTrue(graph.player.commands.isEmpty())
    }

    /** The rows that say "Playing now". */
    private fun playingRows() = compose.onAllNodes(hasClickAction() and hasText("Playing now"))

    /** docs/features/stations.md, station row: the same station is marked in every section. */
    @Test
    @Config(qualifiers = "en-rGB-w411dp-h3000dp")
    fun theHomeSectionsMarkThePlayingStationInEachSection() {
        graph.withHomeSections()
        graph.player.state.value = SampleData.playing
        show()

        val harbour = compose.onAllNodes(hasClickAction() and hasText("Harbour Jazz"))
        harbour.assertCountEquals(3)
        harbour.assertAll(hasText("Playing now"))
        playingRows().assertCountEquals(3)
    }

    @Test
    fun theMarkerFollowsThePlayerAndNeverMarksARecording() {
        show()

        // Nothing loaded.
        playingRows().assertCountEquals(0)

        graph.player.state.value = SampleData.playing
        compose.row("Harbour Jazz").assert(hasText("Playing now"))
        playingRows().assertCountEquals(1)

        // Connecting counts, as does waiting for the network.
        graph.player.state.value = SampleData.connecting
        compose.row("Meadow Talk").assert(hasText("Playing now"))
        compose.row("Harbour Jazz").assert(hasText("Bristol · jazz · swing"))
        playingRows().assertCountEquals(1)
        graph.player.state.value =
            SampleData.connecting.copy(status = PlayerStatus.WaitingForNetwork)
        compose.row("Meadow Talk").assert(hasText("Playing now"))

        listOf(
                SampleData.playing.copy(status = PlayerStatus.Paused),
                SampleData.playing.copy(status = PlayerStatus.Error),
                SampleData.playingRecording,
                PlayerState(),
            )
            .forEach {
                graph.player.state.value = it
                playingRows().assertCountEquals(0)
            }
        compose.row("Harbour Jazz").assert(hasText("Bristol · jazz · swing"))
    }

    /** The colour of the row called [name] just inside its start, half way down. */
    private fun rowColour(name: String): Color {
        val pixels = compose.row(name).captureToImage().toPixelMap()
        return pixels[4, pixels.height / 2]
    }

    @Test
    fun thePlayingRowIsHighlightedInItsGroupAsInFavourites() {
        graph.player.state.value = SampleData.playing
        show()
        val scheme = themeColorScheme(Theme.Blue, ContrastLevel.Standard, SchemeStyle.Light)

        assertEquals(scheme.primaryContainer, rowColour("Harbour Jazz"))
        assertEquals(scheme.surfaceContainer, rowColour("Meadow Talk"))
        val playingNow = compose.onNodeWithText("Playing now", useUnmergedTree = true)
        assertEquals(
            scheme.onPrimaryContainer,
            textLayouts(playingNow.fetchSemanticsNode()).single().layoutInput.style.color,
        )

        graph.player.state.value = SampleData.playing.copy(status = PlayerStatus.Paused)
        compose.waitForIdle()
        assertEquals(scheme.surfaceContainer, rowColour("Harbour Jazz"))
    }

    @Test
    fun theSearchResultsInTwoColumnsMarkThePlayingStation() {
        graph.stations.setList(jazzSearch, ListState.Showing(listOf(found, alsoFound)))
        graph.player.state.value = SampleData.playing.copy(item = PlayerItem.LiveStation(found))
        show(WindowLayout(WidthClass.Expanded))

        compose.searchFor("jazz")
        compose.awaitRow("Found Jazz")

        compose.row("Found Jazz").assert(hasText("Playing now"))
        compose.row("Also Found").assert(hasText("Playing now").not())
        playingRows().assertCountEquals(1)

        graph.player.state.value = SampleData.playing.copy(item = PlayerItem.LiveStation(alsoFound))
        compose.row("Also Found").assert(hasText("Playing now"))
        compose.row("Found Jazz").assert(hasText("Playing now").not())
    }

    private fun favouriteIds() = graph.favourites.current.map { it.station.id }

    @Test
    fun theHeartAddsAFavouriteAndUndoRemovesItAgain() {
        show()

        compose.scrollTo(hasContentDescription("Add Meadow Talk to favourites"))
        compose.onNodeWithContentDescription("Add Meadow Talk to favourites").performClick()

        compose.assertNoRemoveQuestion()
        compose.onNodeWithText("Meadow Talk added to favourites").assertIsDisplayed()
        compose.onNodeWithContentDescription("Remove Meadow Talk from favourites").assertExists()
        assertTrue(SampleData.meadowTalk.id in favouriteIds())

        compose.onNodeWithText("Undo").performClick()
        compose.onNodeWithContentDescription("Add Meadow Talk to favourites").assertExists()
        assertEquals(SampleData.favourites, graph.favourites.current)
        compose.onNodeWithText("Meadow Talk added to favourites").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
    fun theHeartOfAFavouriteAsksFirstAndCancelKeepsIt() {
        show()

        compose.onNodeWithContentDescription("Remove Harbour Jazz from favourites").performClick()

        compose.assertRemoveQuestion("Harbour Jazz")
        compose.assertAccessible()
        compose.answerRemoveQuestion(remove = false)
        compose.assertNoRemoveQuestion()
        compose.onNodeWithContentDescription("Remove Harbour Jazz from favourites").assertExists()
        assertEquals(SampleData.favourites, graph.favourites.current)
        compose.onNodeWithText("Undo").assertDoesNotExist()
    }

    @Test
    fun removeRemovesTheFavouriteAndUndoPutsItBackInItsPlace() {
        show()

        compose.onNodeWithContentDescription("Remove Harbour Jazz from favourites").performClick()
        compose.answerRemoveQuestion()

        compose.onNodeWithText("Harbour Jazz removed from favourites").assertIsDisplayed()
        compose.onNodeWithContentDescription("Add Harbour Jazz to favourites").assertExists()
        assertTrue(SampleData.harbourJazz.id !in favouriteIds())

        compose.onNodeWithText("Undo").performClick()
        compose.onNodeWithContentDescription("Remove Harbour Jazz from favourites").assertExists()
        // First in Your order again, with its times.
        assertEquals(SampleData.favourites, graph.favourites.current)
    }

    @Test
    fun aSecondChangeReplacesTheFirstMessageAndUndoTakesBackOnlyTheSecond() {
        show()

        compose.scrollTo(hasContentDescription("Add Meadow Talk to favourites"))
        compose.onNodeWithContentDescription("Add Meadow Talk to favourites").performClick()
        // As a screen reader taps it, since the first message may lie over the heart.
        compose
            .onNodeWithContentDescription("Remove Harbour Jazz from favourites")
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.answerRemoveQuestion()

        compose.onNodeWithText("Meadow Talk added to favourites").assertDoesNotExist()
        compose.onNodeWithText("Undo").performClick()
        assertEquals(
            SampleData.favourites.map { it.station.id } + SampleData.meadowTalk.id,
            favouriteIds(),
        )
    }

    @Test
    fun withTheFavouritesUnreadableTheHeartsAreHidden() {
        graph.favourites.reads.value = Reads.Fail
        show()

        compose.awaitRow("Meadow Talk")
        compose.onNodeWithContentDescription("Add Meadow Talk to favourites").assertDoesNotExist()
        compose
            .onNodeWithContentDescription("Remove Harbour Jazz from favourites")
            .assertDoesNotExist()
        compose.onNodeWithContentDescription("Add Harbour Jazz to favourites").assertDoesNotExist()
    }

    @Test
    fun aHeartThatFailsSaysSo() {
        val failing =
            object : FavouriteRepository by graph.favourites {
                override suspend fun add(stationId: String) = throw IOException()
            }
        compose.showStations(graph, navigator, favourites = failing)

        compose.scrollTo(hasContentDescription("Add Meadow Talk to favourites"))
        compose.onNodeWithContentDescription("Add Meadow Talk to favourites").performClick()

        compose.onNodeWithText("Could not make the change. Please try again.").assertExists()
        compose.onNodeWithText("Meadow Talk added to favourites").assertDoesNotExist()
        compose.onNodeWithContentDescription("Add Meadow Talk to favourites").assertExists()
    }

    @Test
    fun headersAndShortcutsOpenTheirPagesAndFullLists() {
        graph.references.countriesByStations.value =
            ListState.Showing(SampleData.countriesByStations)
        show()

        compose.header("Popular worldwide").performClick()
        compose.header("Genres").performClick()
        compose.header("Countries").performClick()
        compose.shortcut("United Kingdom").performClick()
        compose.shortcut("Germany").performScrollTo().performClick()
        compose.shortcut("Jazz").performScrollTo().performClick()
        compose.scrollTo(isHeading() and hasText("New stations"))
        compose.header("New stations").performClick()

        assertEquals(
            listOf(
                Destination.StationList(ListKey.PopularWorldwide),
                Destination.Genres,
                Destination.Countries,
                Destination.StationList(ListKey.PopularInCountry(britain)),
                Destination.StationList(ListKey.PopularInCountry(Country("DE"))),
                Destination.StationList(ListKey.Genre("jazz")),
                Destination.StationList(ListKey.NewStations),
            ),
            navigator.calls,
        )
    }

    @Test
    fun theThreeDotButtonOpensTheAppMenu() {
        show()

        compose.onNodeWithContentDescription("More options").performClick()

        compose.onNodeWithText("Settings").assertExists()
        compose.onNodeWithText("Exit").assertExists()
    }

    @Test
    fun submittedTextShowsTheResultsInPlaceOfTheHomePage() {
        graph.stations.setList(jazzSearch, ListState.Showing(listOf(found)))
        show()

        compose.searchFor("jazz")

        compose.awaitRow("Found Jazz")
        compose.header("Popular worldwide").assertDoesNotExist()
        compose.row("Meadow Talk").assertDoesNotExist()

        compose.onNode(hasSetTextAction()).performTextReplacement("")
        compose.onNode(hasSetTextAction()).performImeAction()
        compose.header("Popular worldwide").assertExists()
    }

    /**
     * The search bar gives up its focus, and so the keyboard, on the search key and when the
     * filters open, so that it does not take it back when they close. Whether the keyboard shows is
     * the system's, which the JVM does not draw: the focus is what decides it.
     */
    @Test
    fun theSearchBarLetsGoOfTheKeyboardOnTheSearchKeyAndForTheFilters() {
        show()
        val bar = compose.onNode(hasSetTextAction())

        compose.searchFor("jazz")
        bar.assertIsNotFocused()

        bar.performClick().assertIsFocused()
        compose.openFilters("Genre")
        bar.assertIsNotFocused()
        compose.choice("Jazz").performClick()
        compose.onNodeWithContentDescription("Close").performClick()
        compose.waitForIdle()
        bar.assertIsNotFocused()
    }

    /**
     * Playing a result, by a tap or by its menu's Play, closes the keyboard: the search bar gives
     * up its focus, and the search stays as it is. The heart leaves the focus, and so the keyboard.
     */
    @Test
    fun theSearchBarLetsGoOfTheKeyboardWhenAResultPlays() {
        graph.stations.setList(jazzSearch, ListState.Showing(listOf(found)))
        show()
        val bar = compose.onNode(hasSetTextAction())
        compose.searchFor("jazz")
        compose.awaitRow("Found Jazz")
        bar.performClick().assertIsFocused()

        compose.onNodeWithContentDescription("Add Found Jazz to favourites").performClick()
        bar.assertIsFocused()

        compose.row("Found Jazz").performClick()
        bar.assertIsNotFocused().assert(hasText("jazz"))
        compose.row("Found Jazz").assertExists()

        bar.performClick().assertIsFocused()
        compose.row("Found Jazz").performTouchInput { longClick() }
        compose.onNodeWithText("Play").performClick()
        bar.assertIsNotFocused().assert(hasText("jazz"))
        assertEquals(List(2) { Command.PlayStation(found.id) }, graph.player.commands)
    }

    /** With a keyboard, Enter on a result plays it and the focus stays on it. */
    @Test
    fun withAKeyboardAResultPlayedKeepsTheFocus() {
        graph.stations.setList(jazzSearch, ListState.Showing(listOf(found)))
        show()
        compose.searchFor("jazz")
        compose.awaitRow("Found Jazz")
        compose.useKeyboard()

        compose.row("Found Jazz").requestFocus().performKeyInput { pressKey(Key.Enter) }

        assertEquals(listOf(Command.PlayStation(found.id)), graph.player.commands)
        compose.row("Found Jazz").assertIsFocused()
    }

    @Test
    fun typedTextIsSearchedAfterHalfASecondWithoutTyping() {
        graph.stations.setList(jazzSearch, ListState.Showing(listOf(found)))
        show()

        compose.onNode(hasSetTextAction()).performTextInput("jazz")
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
        compose.waitForIdle()
        compose.header("Popular worldwide").assertExists()

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
        compose.waitForIdle()
        compose.header("Popular worldwide").assertDoesNotExist()
        compose.awaitRow("Found Jazz")
    }

    /**
     * Clear search shows while the bar has text, as Country's does: a tap empties the bar, which
     * keeps the focus and so the keyboard, and the home page shows at once, with no wait for
     * typing.
     */
    @Test
    fun clearSearchEmptiesTheBarKeepingTheKeyboardAndShowsTheHomePageAtOnce() {
        graph.stations.setList(jazzSearch, ListState.Showing(listOf(found)))
        show()
        val bar = compose.onNode(hasSetTextAction())
        val clear = compose.onNodeWithContentDescription("Clear search")
        clear.assertDoesNotExist()

        bar.performClick().performTextInput("jazz")
        clear.assertIsDisplayed()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1_100))
        compose.awaitRow("Found Jazz")
        clear.performClick()

        bar.assert(hasText("")).assertIsFocused()
        assertTrue("The keyboard went down", keyboard().isSoftInputVisible)
        compose.header("Popular worldwide").assertExists()
        compose.row("Found Jazz").assertDoesNotExist()
        clear.assertDoesNotExist()
    }

    /** Emptied by hand, the bar shows the home page at once too: there is nothing to wait for. */
    @Test
    fun theBarEmptiedByHandShowsTheHomePageAtOnce() {
        graph.stations.setList(jazzSearch, ListState.Showing(listOf(found)))
        show()
        compose.searchFor("jazz")
        compose.awaitRow("Found Jazz")

        compose.onNode(hasSetTextAction()).performTextReplacement("")
        compose.waitForIdle()

        compose.header("Popular worldwide").assertExists()
        compose.row("Found Jazz").assertDoesNotExist()
    }

    private fun keyboard() =
        shadowOf(
            ApplicationProvider.getApplicationContext<Context>()
                .getSystemService(InputMethodManager::class.java),
        )

    @Test
    fun textShorterThanThreeCharactersIsNotSearched() {
        show()

        compose.searchFor("ja")

        compose.header("Popular worldwide").assertExists()
        assertTrue(graph.stations.opened.none { it is ListKey.Search })
    }

    @Test
    fun aSearchWithNoResultsSaysSo() {
        graph.stations.setList(jazzSearch, ListState.Empty)
        show()

        compose.searchFor("jazz")

        compose.awaitText("No stations found")
        // A station not found can be added from the app menu.
        compose.onNodeWithText("Cannot find it? Add it from the menu.").assertExists()
    }

    @Test
    fun aSearchStillLoadingShowsTheLoadingIndicator() {
        show()

        compose.searchFor("jazz")

        compose.onNodeWithContentDescription("Loading").assertExists()
    }

    @Test
    fun aSearchThatFailsOffersRetry() {
        graph.stations.setList(jazzSearch, ListState.Error)
        show()

        compose.searchFor("jazz")
        compose.awaitText("Could not load stations")
        compose.onNodeWithText("Retry").performClick()
        compose.waitForIdle()

        assertEquals(listOf<ListKey>(jazzSearch), graph.stations.retried)
    }

    @Test
    fun aSearchWhoseRefreshFailedKeepsItsResults() {
        graph.stations.setList(jazzSearch, ListState.Showing(listOf(found), refreshFailed = true))
        show()

        compose.searchFor("jazz")

        compose.awaitText("Could not update")
        compose.row("Found Jazz").assertExists()
    }

    /**
     * docs/features/stations.md, search results: while radio-browser cannot be reached, a search
     * shows the saved stations, then the Icecast directory's streams, each with its label, under
     * "Could not update". When Retry brings radio-browser's results, they take the streams' places,
     * the saved station staying first; the rows move only as "Could not update" goes with its room,
     * as the list states say.
     */
    @Test
    fun anOfflineSearchShowsTheIcecastStreamsAfterTheSavedStationsUntilRetryBringsResults() {
        val own = found.copy(id = id(96), name = "Jazz at home", source = StationSource.Own)
        val stream =
            alsoFound.copy(id = id(97), name = "Jazz Stream", source = StationSource.Icecast)
        graph.stations.setList(
            jazzSearch,
            ListState.Showing(listOf(own, stream), refreshFailed = true),
        )
        show()

        compose.searchFor("jazz")
        compose.awaitText("Could not update")
        compose.row("Jazz at home").assert(hasText("Your station"))
        compose.row("Jazz Stream").assert(hasText("Icecast"))
        val ownPlace = compose.row("Jazz at home").getBoundsInRoot()
        val streamPlace = compose.row("Jazz Stream").getBoundsInRoot()
        assertTrue(ownPlace.top < streamPlace.top)

        compose.onNodeWithText("Retry").performClick()
        graph.stations.setList(jazzSearch, ListState.Showing(listOf(own, found)))
        compose.awaitText("Found Jazz")

        assertEquals(listOf<ListKey>(jazzSearch), graph.stations.retried)
        compose.onNodeWithText("Could not update").assertDoesNotExist()
        compose.row("Jazz Stream").assertDoesNotExist()
        val ownNow = compose.row("Jazz at home").getBoundsInRoot()
        val foundPlace = compose.row("Found Jazz").getBoundsInRoot()
        assertEquals(streamPlace.top - ownPlace.top, foundPlace.top - ownNow.top)
        assertEquals(streamPlace.height, foundPlace.height)
    }

    /**
     * docs/features/stations.md, station row: only the search results show where a saved station
     * came from: "Your station", and "Icecast" for a copy saved on the phone and an entry of the
     * Icecast directory's list alike; a home section's saved stations have no label.
     */
    @Test
    fun onlyTheSearchResultsShowWhereASavedStationCameFrom() {
        val homeCopy = found.copy(id = id(93), name = "Home Copy", source = StationSource.Icecast)
        val homeOwn = found.copy(id = id(94), name = "Home Own", source = StationSource.Own)
        val own = found.copy(id = id(95), name = "Jazz Own", source = StationSource.Own)
        val copy = found.copy(id = id(96), name = "Jazz Copy", source = StationSource.Icecast)
        val entry =
            alsoFound.copy(id = id(97), name = "Jazz Stream", source = StationSource.Icecast)
        graph.stations.setList(
            ListKey.PopularWorldwide,
            ListState.Showing(listOf(homeCopy, homeOwn)),
        )
        graph.stations.setList(jazzSearch, ListState.Showing(listOf(own, copy, entry)))
        show()

        compose.awaitRow("Home Copy")
        compose.row("Home Copy").assert(hasText("Bristol · jazz · swing"))
        compose.row("Home Own").assert(hasText("Bristol · jazz · swing"))
        compose.onNodeWithText("Icecast", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Your station", substring = true).assertDoesNotExist()

        compose.searchFor("jazz")
        compose.awaitRow("Jazz Stream")
        compose.row("Jazz Own").assert(hasText("Your station"))
        compose.row("Jazz Copy").assert(hasText("Icecast"))
        compose.row("Jazz Stream").assert(hasText("Icecast"))
    }

    @Test
    fun theFiltersShowEachFilterAndNoSort() {
        show()

        compose.openFilters()

        compose.header("Filters").assertExists()
        listOf("Country", "Language", "Genre").forEach {
            compose.row(it).assert(hasText("Any"))
        }
        compose.onNodeWithText("Popular").assertDoesNotExist()
        compose.onNodeWithText("Sort", substring = true).assertDoesNotExist()

        compose.onNodeWithContentDescription("Close").performClick()
        compose.header("Filters").assertDoesNotExist()
    }

    @Test
    fun aCountryAloneIsASearchAndItsChipClearsIt() {
        val search = ListKey.Search(country = portugal)
        graph.stations.setList(search, ListState.Showing(listOf(SampleData.riversideClassical)))
        show()

        compose.openFilters("Country")
        compose.header("Country").assertExists()
        compose.choice("Any").assertIsSelected()
        compose.scrollChoicesTo("Portugal")
        compose.choice("Portugal").performClick()
        compose.row("Country").assert(hasText("Portugal"))
        compose.onNodeWithContentDescription("Close").performClick()

        compose.awaitRow("Riverside Classical")
        compose
            .onNodeWithText("Portugal")
            .assert(
                SemanticsMatcher("offers Clear filter") {
                    it.config.getOrNull(SemanticsActions.OnClick)?.label == "Clear filter"
                },
            )
            .performClick()
        compose.header("Popular worldwide").assertExists()
    }

    @Test
    fun theCountriesAreNamedAndSortedInThePhonesLanguage() {
        show()

        compose.openFilters("Country")

        compose.choice("Afghanistan").assertExists()
        compose.scrollChoicesTo("United Kingdom")
        compose.choice("United Kingdom").assertExists()
    }

    /** The search bar of the open page of the filters, read by [name]. */
    private fun sheetBar(name: String) =
        compose.onNode(hasSetTextAction() and hasContentDescription(name))

    /**
     * With nothing typed, the Country page offers Any, then the stations country, suggested, then
     * every country; the suggestion chooses its country as the list does.
     */
    @Test
    fun theCountryPageSuggestsTheStationsCountryAfterAny() {
        graph.references.countries = listOf(portugal, britain, Country("RE"))
        show()
        compose.openFilters("Country")

        compose.header("Suggested").assertExists()
        compose.header("All countries").assertExists()
        val suggested = compose.onNode(hasText("United Kingdom") and hasText("Your country"))
        suggested.assert(hasRole(Role.RadioButton)).assertIsNotSelected()
        suggested.performClick()

        compose.row("Country").assert(hasText("United Kingdom"))
        compose.row("Country").performClick()
        compose.onNode(hasText("United Kingdom") and hasText("Your country")).assertIsSelected()
    }

    /**
     * Typing keeps only the countries whose names hold the text, at once, ignoring case and
     * accents; Any and the suggestion step aside; with none, the page says so.
     */
    @Test
    fun typingOnTheCountryPageKeepsTheCountriesWhoseNamesHoldIt() {
        graph.references.countries = listOf(portugal, britain, Country("RE"))
        show()
        compose.openFilters("Country")

        sheetBar("Search countries").performTextInput("REU")

        compose.choice("Réunion").assertExists()
        compose.onNodeWithText("Portugal").assertDoesNotExist()
        compose.onNodeWithText("Any").assertDoesNotExist()
        compose.onNodeWithText("Suggested").assertDoesNotExist()
        compose.onNodeWithText("All countries").assertDoesNotExist()

        sheetBar("Search countries").performTextReplacement("klingon")
        compose.awaitText("No country has that name")

        compose.onNodeWithContentDescription("Clear search").performClick()
        compose.choice("Any").assertIsSelected()
        compose.header("Suggested").assertExists()
    }

    /**
     * The Language page suggests the app's language when radio-browser has it, keeps the others in
     * their order, and narrows them as the Country page does.
     */
    @Test
    fun theLanguagePageSuggestsTheAppsLanguageAndNarrowsAsTyped() {
        graph.references.languages.value =
            ListState.Showing(
                listOf(Language("de", "german"), Language("en", "english"), Language("pt", "x")),
            )
        show()
        compose.openFilters("Language")

        compose.header("Suggested").assertExists()
        compose.header("Most stations first").assertExists()
        compose.onNode(hasText("English") and hasText("Your language")).assertExists()

        sheetBar("Search languages").performTextInput("PORTU")
        compose.choice("Portuguese").assertExists()
        compose.onNodeWithText("German").assertDoesNotExist()
        compose.onNodeWithText("Suggested").assertDoesNotExist()

        sheetBar("Search languages").performTextReplacement("klingon")
        compose.awaitText("No language has that name")
    }

    /**
     * The Country and Language pages take the sheet's whole height, however few their choices, so
     * that the keyboard rising moves nothing; Genre keeps the height of its choices.
     */
    @Test
    fun theCountryAndLanguagePagesTakeTheSheetsWholeHeight() {
        graph.references.countries = listOf(portugal)
        graph.references.languages.value = ListState.Showing(listOf(Language("de", "german")))
        show()

        fun top(page: String): Float {
            compose.row(page).performClick()
            val top = compose.header(page).fetchSemanticsNode().boundsInRoot.top
            compose.onNodeWithContentDescription("Back").performClick()
            return top
        }

        compose.openFilters()
        // The sheet's window, the last root.
        val window = compose.onAllNodes(isRoot()).fetchSemanticsNodes().last().size.height
        val country = top("Country")
        val language = top("Language")
        val genre = top("Genre")
        assertEquals(country, language)
        assertTrue("$country < $genre", country < genre)
        assertTrue("$country is near the top of $window px", country * 3 < window)
    }

    @Test
    fun theLanguagesShowLoadingThenTheirErrorWithRetry() {
        graph.stations.setList(
            ListKey.PopularInCountry(britain),
            ListState.Showing(SampleData.stations),
        )
        show()
        compose.openFilters("Language")

        compose.onNodeWithContentDescription("Loading").assertExists()

        graph.references.languages.value = ListState.Error
        compose.onNodeWithText("Could not load languages").assertExists()
        compose.onNodeWithText("Retry").performClick()
        compose.waitForIdle()
        assertEquals(1, graph.references.retries)

        graph.references.languages.value = ListState.Empty
        compose.onNodeWithText("No languages found").assertExists()
    }

    @Test
    fun aLanguageIsNamedFromItsCodeAndChoosingItSearches() {
        val portuguese = Language("pt", "portuguese")
        val search = ListKey.Search(language = portuguese)
        graph.stations.setList(search, ListState.Showing(listOf(SampleData.riversideClassical)))
        graph.references.languages.value =
            ListState.Showing(listOf(portuguese, Language("de", "german")), refreshFailed = true)
        show()
        compose.openFilters("Language")

        compose.onNodeWithText("Could not update").assertExists()
        compose.choice("German").assertExists()
        compose.choice("Portuguese").performClick()
        compose.onNodeWithContentDescription("Close").performClick()

        compose.awaitRow("Riverside Classical")
        compose.onNodeWithText("Portuguese").assertExists()
    }

    @Test
    fun aGenreAndTheSortChangeTheSearch() {
        val search = ListKey.Search(tag = "jazz", sort = SearchSort.Name)
        graph.stations.setList(search, ListState.Showing(listOf(found)))
        show()
        compose.openFilters()

        compose.row("Genre").performClick()
        compose.header("Genre").assertExists()
        compose.choice("Jazz").performClick()
        compose.onNodeWithContentDescription("Close").performClick()
        compose.sortBy("Name")

        compose.awaitRow("Found Jazz")
        compose.onNodeWithText("Jazz").assertExists()
        compose.sortButton("Name").assertExists()
    }

    /** The sort button shows over every search, under the chips, and only there. */
    @Test
    fun theSortButtonShowsOverTheResultsAlone() {
        show()
        compose.sortButton("Popular").assertDoesNotExist()

        compose.searchFor("jazz")

        compose.sortButton("Popular").assertExists()
        compose.sortButton("Popular").performClick()
        compose.choice("Popular").assertIsSelected()
        compose.choice("Name").assertIsNotSelected()
    }

    /** A search by text alone, with no filter, is ordered by name from the sort button. */
    @Test
    fun theSortOrdersASearchWithNoFilter() {
        val byName = ListKey.Search("jazz", sort = SearchSort.Name)
        graph.stations.setList(byName, ListState.Showing(listOf(found)))
        show()
        compose.searchFor("jazz")

        compose.sortBy("Name")

        compose.awaitRow("Found Jazz")
        compose.sortButton("Name").assertExists()
    }

    @Test
    fun aPageOfChoicesReturnsToTheFiltersWithBack() {
        show()
        compose.openFilters("Genre")

        compose.onNodeWithContentDescription("Back").performClick()

        compose.header("Filters").assertExists()
    }

    @Test
    fun fromMediumWidthTheRowsAreInTwoColumns() {
        show(WindowLayout(WidthClass.Medium))

        val first = compose.row("Harbour Jazz").getBoundsInRoot()
        val second = compose.row("Meadow Talk").getBoundsInRoot()
        assertEquals(first.top, second.top)
        assertTrue(second.left > first.right)
    }

    @Test
    fun fromMediumWidthTheSearchResultsAreInTwoColumns() {
        graph.stations.setList(jazzSearch, ListState.Showing(listOf(found, alsoFound)))
        show(WindowLayout(WidthClass.Expanded))

        compose.searchFor("jazz")
        compose.awaitRow("Found Jazz")

        val first = compose.row("Found Jazz").getBoundsInRoot()
        val second = compose.row("Also Found").getBoundsInRoot()
        assertEquals(first.top, second.top)
        assertTrue(second.left > first.right)
    }

    private fun id(n: Int) = "0a1b2c3d-0000-4000-8000-1000000000%02d".format(Locale.ROOT, n)
}

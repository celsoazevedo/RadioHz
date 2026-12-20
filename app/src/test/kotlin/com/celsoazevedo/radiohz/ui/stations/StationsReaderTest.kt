package com.celsoazevedo.radiohz.ui.stations

import android.content.Context
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer.Command
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.serviceInfo
import com.celsoazevedo.radiohz.testing.useKeyboard
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.navigation.Destination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowViewRootImpl

/**
 * The Stations page as a screen reader and a keyboard user meet it (docs/features/stations.md,
 * Accessibility; docs/quality.md). [reader] gives what accessibility services get, in the order a
 * screen reader moves through it; [tabs] what has the keyboard's focus after each Tab.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class StationsReaderTest {
    private val compose = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val navigator = RecordingNavigator()
    private val britain = ListKey.PopularInCountry(Country("GB"))
    private val jazzSearch = ListKey.Search("jazz")

    private fun show(layout: WindowLayout = WindowLayout()) {
        compose.showStations(graph, navigator, layout)
        compose.waitForIdle()
    }

    /** Different stations in each section, so that no two rows on the page read the same. */
    private fun showingDifferentStations() {
        val (first, second, third) = SampleData.stations.chunked(3)
        graph.stations.setList(britain, ListState.Showing(first))
        graph.stations.setList(ListKey.PopularWorldwide, ListState.Showing(second))
        graph.stations.setList(ListKey.NewStations, ListState.Showing(third))
    }

    // 1. What a screen reader reads, page by page.

    @Test
    fun theHomePageReadsInTheOrderItShows() {
        graph.withHomeSections()
        show()

        val read = reader().also { println("Home page:\n" + it.joinToString("\n")) }

        assertEquals(
            listOf(
                "Stations",
                "More options",
                "Search stations",
                "Filters",
                "Genres",
                "Pop",
                "Rock",
                "News",
                "Talk",
                "Dance",
                "Oldies",
                "Countries",
                "United Kingdom",
                "United States",
                "Germany",
                "Popular in United Kingdom",
                "Harbour Jazz, Bristol · jazz · swing, MP3, 128 kbps",
                "Remove Harbour Jazz from favourites",
            ),
            read.take(18).map { it.label },
        )
        assertTrue(read.first().heading)
        listOf("Genres", "Countries", "Popular in United Kingdom").forEach { title ->
            assertTrue(title, read.single { it.label == title }.heading)
        }
        assertEquals("Show all genres", read.single { it.label == "Genres" }.clickLabel)
        assertEquals("Show all countries", read.single { it.label == "Countries" }.clickLabel)
        // The shortcuts are buttons with no checked state, read by their names alone; the one cut
        // by the window's edge is read too, and the flags are not.
        read
            .filter { it.label in listOf("Pop", "Oldies", "United Kingdom", "Germany") }
            .forEach {
                assertEquals("Button", it.role)
                assertNull(it.checked)
            }
    }

    @Test
    fun aStationRowReadsAsOneItemWithItsHeartAsItsOwnButton() {
        graph.withHomeSections()
        show()

        val read = reader()
        val row = read.indexOfFirst { it.label.startsWith("Harbour Jazz") }

        // The logo, the labels' outlines and the row's layout read nothing of their own.
        assertEquals("Harbour Jazz, Bristol · jazz · swing, MP3, 128 kbps", read[row].label)
        assertEquals(
            listOf("Harbour Jazz", "Bristol · jazz · swing", "MP3", "128 kbps"),
            read[row].parts.filter { it != "View" },
        )
        assertEquals("Remove Harbour Jazz from favourites", read[row + 1].label)
        assertEquals("Button", read[row + 1].role)
    }

    /** As in Favourites, the playing row says "Playing now" in place of its place and tags. */
    @Test
    fun thePlayingRowSaysPlayingNowInPlaceOfItsPlaceAndTags() {
        graph.withHomeSections()
        graph.player.state.value = SampleData.playing
        show()

        val read = reader()
        val row = read.indexOfFirst { it.label.startsWith("Harbour Jazz") }

        assertEquals("Harbour Jazz, Playing now, MP3, 128 kbps", read[row].label)
        assertEquals("Play", read[row].clickLabel)
        assertEquals("Remove Harbour Jazz from favourites", read[row + 1].label)
        assertTrue(read.none { it.label.startsWith("Meadow Talk, Playing now") })
    }

    @Test
    fun withTheFavouritesUnknownARowReadsTheSameWithoutAHeart() {
        graph.withHomeSections()
        graph.favourites.reads.value = Reads.Fail
        show()

        val read = reader()

        assertTrue(read.any { it.label == "Harbour Jazz, Bristol · jazz · swing, MP3, 128 kbps" })
        assertTrue(read.none { it.label.contains("favourites") })
    }

    @Test
    fun inTwoColumnsTheRowsReadRowByRowAsTheyShow() {
        graph.withHomeSections()
        show(WindowLayout(WidthClass.Medium))

        val read = reader().map { it.label }
        val section = read.drop(read.indexOf("Popular worldwide") + 1)

        // Each row, then its heart, left to right and then down, as the rows show.
        assertEquals(
            listOf(
                "Harbour Jazz, Bristol · jazz · swing, MP3, 128 kbps",
                "Remove Harbour Jazz from favourites",
                "Meadow Talk, Ireland · talk · news, AAC, 64 kbps",
                "Add Meadow Talk to favourites",
                "Nowhere Pop, pop, AAC+, 48 kbps",
                "Remove Nowhere Pop from favourites",
                "Riverside Classical, Porto · classical",
                "Add Riverside Classical to favourites",
            ),
            section.take(8),
        )
    }

    /** In a window that holds every section. */
    @Test
    @Config(qualifiers = "+h2400dp")
    fun aSectionsStatesAreSpokenAndItsRetryNamesTheSection() {
        val english = Language("en", "english")
        graph.references.languages.value = ListState.Showing(listOf(english))
        graph.stations.setList(britain, ListState.Error)
        graph.stations.setList(ListKey.PopularWorldwide, ListState.Empty)
        graph.stations.setList(ListKey.PopularInLanguage(english), ListState.Error)
        graph.stations.setList(ListKey.MostVoted, ListState.Error)
        val failed = ListState.Showing(listOf(SampleData.meadowTalk), refreshFailed = true)
        graph.stations.setList(ListKey.NewStations, failed)
        show()

        val read = reader().also { println("Sections' states:\n" + it.joinToString("\n")) }

        assertEquals(
            listOf(
                "Popular in United Kingdom",
                "Could not load stations",
                "Retry Popular in United Kingdom",
                "Popular worldwide",
                "No stations found",
                "Popular in English",
                "Could not load stations",
                "Retry Popular in English",
                "Most voted",
                "Could not load stations",
                "Retry Most voted",
                "New stations",
                "Could not update",
                "Retry New stations",
            ),
            read.map { it.label }.dropWhile { it != "Popular in United Kingdom" }.take(14),
        )
        val loading = read.first { it.label == "Loading" }
        assertEquals("ProgressBar", loading.role)
        assertEquals("In progress", loading.state)
    }

    /**
     * A section loading reads its header, then "Loading", then the next section: the room it keeps
     * for its stations is passed over, as a row not loaded yet is. In a window that holds both.
     */
    @Test
    @Config(qualifiers = "+h2400dp")
    fun aLoadingSectionsRoomIsPassedOver() {
        graph.stations.setList(britain, ListState.Loading)
        graph.stations.setList(ListKey.PopularWorldwide, ListState.Loading)
        show()

        val read = reader()

        assertEquals(
            listOf("Popular in United Kingdom", "Loading", "Popular worldwide", "Loading"),
            read.map { it.label }.dropWhile { it != "Popular in United Kingdom" }.take(4),
        )
        val loading = read.first { it.label == "Loading" }
        assertEquals("ProgressBar", loading.role)
    }

    /**
     * A section's Retry is named "Retry Popular in United Kingdom" by its description, which
     * Compose puts on a part of its own, and still holds its text "Retry", another part: a screen
     * reader that reads a button by its parts says "Retry Popular in United Kingdom, Retry".
     */
    @Test
    fun aSectionsRetryReadsItsNameInPlaceOfRetry() {
        graph.stations.setList(britain, ListState.Error)
        show()

        val retry = reader().single { it.label == "Retry Popular in United Kingdom" }
        println("Section's Retry: $retry")

        // docs/design-system.md, Labels: it shows "Retry" and is labelled with what it retries,
        // read in place of the word (ListStates.kt, retryLabel).
        assertFalse("Read by its parts: ${retry.parts}", retry.parts.contains("Retry"))
    }

    /** A station the user added, as one is stored: a name and a stream, nothing more. */
    private fun own(n: Int, name: String) =
        SampleData.meadowTalk.copy(
            id = "0a1b2c3d-0000-4000-8000-30000000000$n",
            name = name,
            tags = "",
            countryCode = "",
            state = "",
            codec = "",
            bitrate = 0,
            source = StationSource.Own,
        )

    /** In a window that lays out the whole home page, so that the reader meets all of it. */
    @Test
    @Config(qualifiers = "+h2600dp")
    fun yourStationsAreReadLastAfterNewStations() {
        graph.withHomeSections()
        graph.stations.put(own(1, "My Station"))
        show()

        val read = reader().also { println("Home page:\n" + it.joinToString("\n")) }

        val labels = read.map { it.label }
        assertEquals(
            listOf("Your stations", "My Station", "Add My Station to favourites"),
            labels.takeLast(3),
        )
        assertTrue(labels.indexOf("New stations") < labels.indexOf("Your stations"))
        assertTrue(read.single { it.label == "Your stations" }.heading)
    }

    @Test
    fun yourStationsPageHasItsTitleAsAHeadingAfterBackThenItsStationsByName() {
        graph.stations.put(own(2, "Bravo"), own(1, "Alpha"))
        compose.showYourStations(graph)
        compose.awaitRow("Bravo")

        val read = reader().also { println("Your stations:\n" + it.joinToString("\n")) }

        assertEquals(
            listOf(
                "Back",
                "Your stations",
                "Alpha",
                "Add Alpha to favourites",
                "Bravo",
                "Add Bravo to favourites",
            ),
            read.map { it.label },
        )
        assertTrue(read[1].heading)
    }

    @Test
    fun aFullListHasItsTitleAsAHeadingAfterBack() {
        graph.stations.setList(ListKey.Genre("jazz"), ListState.Showing(SampleData.stations))
        compose.showStationList(graph, ListKey.Genre("jazz"))
        compose.awaitRow("Quiet Hours Ambient")

        val read = reader().also { println("Full list:\n" + it.joinToString("\n")) }

        assertEquals("Back", read[0].label)
        assertEquals("Jazz", read[1].label)
        assertTrue(read[1].heading)
        assertEquals("Harbour Jazz, Bristol · jazz · swing, MP3, 128 kbps", read[2].label)
    }

    // 2. The search field and the results.

    @Test
    fun theSearchFieldWithTextReadsItsNameAndItsText() {
        show()
        compose.searchFor("jazz")

        val field = reader().single { it.role == "EditText" }

        assertEquals("jazz", field.text)
        assertEquals(listOf("Search stations"), field.parts.filter { it != "View" })
    }

    /**
     * The field is named by its description, so that it keeps its name with text in it; the
     * placeholder, which says the same, is not read as well.
     */
    @Test
    fun theEmptySearchFieldReadsSearchStationsOnce() {
        show()

        val field = reader().single { it.role == "EditText" }
        println("Empty field: $field")

        // docs/features/stations.md, Accessibility: the search bar reads "Search stations".
        assertEquals(
            "Read by its parts: ${field.parts}",
            1,
            field.parts.count { it == "Search stations" },
        )
    }

    /** With text in the field, Clear search is read after it and before the filter button. */
    @Test
    fun clearSearchReadsAsAButtonBetweenTheFieldAndTheFilterButton() {
        show()
        compose.searchFor("jazz")

        val read = reader().map { it.label to it.role }
        val field = read.indexOfFirst { it.second == "EditText" }

        assertEquals(
            listOf("Clear search" to "Button", "Filters" to "Button"),
            read.subList(field + 1, field + 3),
        )
    }

    @Test
    fun theFiltersChipsOverTheResultsReadTheFilterAndOfferClearFilter() {
        val filtered = ListKey.Search(country = Country("PT"), tag = "jazz")
        graph.stations.setList(filtered, ListState.Showing(listOf(SampleData.riversideClassical)))
        setFiltersPortugalAndJazz()

        val read = reader().also { println("Results with filters:\n" + it.joinToString("\n")) }

        listOf("Portugal", "Jazz").forEach { filter ->
            val chip = read.single { it.label == filter }
            assertEquals("Clear filter", chip.clickLabel)
        }
    }

    /**
     * The chips over the results are Material's input chips, selected: they read as checked check
     * boxes ("Portugal, Selected, Checkbox"), a state they do not have and a toggle they do not
     * offer.
     */
    @Test
    fun aFiltersChipDoesNotReadAsACheckedCheckBox() {
        val filtered = ListKey.Search(country = Country("PT"), tag = "jazz")
        graph.stations.setList(filtered, ListState.Showing(listOf(SampleData.riversideClassical)))
        setFiltersPortugalAndJazz()

        val chip = reader().single { it.label == "Portugal" }
        println("Filter's chip: $chip")

        // docs/features/stations.md: the chip "reads the filter and offers Clear filter as its
        // action"; docs/design-system.md, Labels: what it does, not a state it does not have.
        assertNull("Read as $chip", chip.checked)
        assertFalse("Read as $chip", chip.role == "CheckBox")
    }

    /**
     * When the results take the place of the home page, or their state changes to "No stations
     * found" or "Could not load stations", nothing is announced: no live region, no announcement,
     * and the focus stays in the search field.
     */
    @Test
    fun theResultsStateIsAnnouncedWhenTheResultsChange() {
        graph.stations.setList(jazzSearch, ListState.Empty)
        show()
        compose.searchFor("jazz")
        compose.awaitText("No stations found")

        val read = reader()

        // docs/quality.md: WCAG 2.2 AA, whose 4.1.3 (Status messages) asks that a search's result
        // be spoken without moving the focus.
        val empty = read.first { it.label == "No stations found" }
        assertTrue("No live region: $empty", empty.live)
    }

    // 3. The filters.

    @Test
    fun theFiltersReadInOrderWithTheirHeading() {
        show()
        compose.openFilters()

        val read = sheet().also { println("Filters:\n" + it.joinToString("\n")) }

        assertEquals(
            listOf(
                "Close",
                "Filters",
                "Country, Any",
                "Language, Any",
                "Genre, Any",
                "Close sheet",
            ),
            read.map { it.label },
        )
        assertTrue(read[1].heading)
    }

    @Test
    fun eachPageOfChoicesIsOneGroupOfRadioButtonsWithTheCurrentOneSelected() {
        graph.references.countries = listOf(Country("PT"), Country("GB"))
        graph.references.languages.value =
            ListState.Showing(listOf(Language("pt", "portuguese"), Language("de", "german")))
        show()
        compose.openFilters()

        // The stations country, the United Kingdom, is suggested; the app's language, English, is
        // not among the languages, so none is.
        listOf(
                "Country" to
                    listOf(
                        "Search countries",
                        "Any",
                        "Suggested",
                        "United Kingdom, Your country",
                        "All countries",
                        "Portugal",
                        "United Kingdom",
                    ),
                "Language" to listOf("Search languages", "Any", "Portuguese", "German"),
                "Genre" to listOf("Any", "Pop", "Rock"),
            )
            .forEach { (page, items) ->
                compose.row(page).performClick()
                val read = sheet().also { println("$page:\n" + it.joinToString("\n")) }

                assertEquals("Back", read[0].label)
                assertEquals(page, read[1].label)
                assertTrue(read[1].heading)
                val shown = read.drop(2).take(items.size)
                assertEquals(items, shown.map { it.label })
                val headings = listOf("Suggested", "All countries")
                shown.forEach {
                    assertEquals(it.label, it.label in headings, it.heading)
                }
                val choices = shown.filter { it.role == "RadioButton" }
                assertEquals(
                    items.count { it !in headings && !it.startsWith("Search") },
                    choices.size,
                )
                choices.forEachIndexed { index, choice -> assertEquals(index == 0, choice.checked) }
                compose.onNode(hasContentDescription("Back")).performClick()
            }
    }

    @Test
    fun theLanguagesStatesAreSpoken() {
        show()
        compose.openFilters("Language")
        // Under the search bar, which stays as the states change.
        assertEquals("Search languages", sheet()[2].label)
        assertEquals("Loading", sheet()[3].label)

        graph.references.languages.value = ListState.Empty
        assertEquals("No languages found", sheet()[3].label)

        graph.references.languages.value = ListState.Error
        assertEquals(
            listOf("Could not load languages", "Retry"),
            sheet().drop(3).take(2).map { it.label },
        )
    }

    // 4 and 5. The keyboard.

    @Test
    fun tabMovesThroughTheHomePageInTheOrderItShows() {
        graph.withHomeSections()
        show()

        val focus = tabs(40).also { println("Tab on the home page:\n" + it.joinToString("\n")) }

        // The search field has the focus first; then the genres' header and every genre, those
        // beyond the window's edge too, then the countries' header and every country.
        assertEquals("Filters", focus[0])
        assertEquals(
            listOf("Genres") + Genre.entries.map { context.getString(it.label) } + "Countries",
            focus.subList(1, 13),
        )
        assertEquals(
            listOf("United Kingdom", "United States", "Germany"),
            focus.subList(13, 16),
        )
        assertEquals("Canada", focus[25])
        assertEquals(
            listOf(
                "Popular in United Kingdom",
                "Harbour Jazz, Bristol · jazz · swing, MP3, 128 kbps",
                "Remove Harbour Jazz from favourites",
            ),
            focus.subList(26, 29),
        )
    }

    @Test
    fun tabGoesRoundFromTheLastHeartToTheThreeDotButtonThenTheSearchField() {
        graph.withHomeSections()
        show()

        val focus = tabs(70)
        println("Tab round the home page:\n" + focus.joinToString("\n"))

        val more = focus.indexOf("More options")
        // The last heart: New stations', of its second station.
        assertEquals("Add Meadow Talk to favourites", focus[more - 1])
        assertEquals(listOf("Search stations", "Filters"), focus.subList(more + 1, more + 3))
    }

    @Test
    fun tabbingToAShortcutOutOfViewScrollsItsRowToIt() {
        graph.withHomeSections()
        show()

        tabs(12)
        assertWhole("Country music")

        tabs(14)
        assertWhole("Canada")
    }

    /** The shortcut [label] shows whole in its row. */
    private fun assertWhole(label: String) {
        val shortcut = compose.shortcut(label).fetchSemanticsNode()
        val row = shortcut.parent!!
        // Where it is laid out, whether or not the row's edge cuts it.
        val left = shortcut.layoutInfo.coordinates.positionInRoot().x
        val right = left + shortcut.size.width
        assertTrue(
            "$label from $left to $right in ${row.boundsInRoot}",
            right <= row.boundsInRoot.right + 1 && left >= row.boundsInRoot.left - 1,
        )
    }

    /**
     * A focused control is pressed with Enter and with the pad's centre key (docs/quality.md,
     * keyboard). Space never reaches it in the app, which takes Space for play and pause before the
     * focused control; this test sends keys to Compose directly, past the activity, so it presses
     * with those two only.
     */
    @Test
    fun enterAndThePadsCentreKeyOpenAPageAndAShortcutAndPlayARow() {
        graph.withHomeSections()
        show()

        tabs(2)
        press(Key.Enter)
        assertEquals(listOf<Any>(Destination.Genres), navigator.calls)
        tabs(1)
        press(Key.DirectionCenter)
        assertEquals(Destination.StationList(ListKey.Genre("pop")), navigator.calls.last())

        tabs(25)
        press(Key.Enter)
        assertEquals(listOf(Command.PlayStation(SampleData.harbourJazz.id)), graph.player.commands)
        press(Key.DirectionCenter)
        assertEquals(2, graph.player.commands.size)
    }

    @Test
    fun tabStaysInTheOpenFiltersAndEnterOpensAPage() {
        show()
        compose.openFilters()

        val focus = tabs(8).also { println("Tab in the filters:\n" + it.joinToString("\n")) }

        val inSheet = focus.map { it.substringAfter(" + ") }
        assertEquals(
            listOf("Country, Any", "Language, Any", "Genre, Any", "Close"),
            inSheet.take(4),
        )
        assertEquals(inSheet.take(4), inSheet.drop(4))
        tabs(1)
        press(Key.Enter)
        assertEquals("Back", sheet()[0].label)
        assertEquals("Country", sheet()[1].label)
    }

    @Test
    fun backClosesTheFilters() {
        show()
        compose.openFilters()

        key(KeyEvent.KEYCODE_BACK)

        assertEquals(1, windows())
    }

    /**
     * On a page of choices, Back returns to the filters, as the page's back button does, rather
     * than closing the whole sheet, as Material's sheet would on its own (BottomSheet.kt, Material3
     * 1.5.0: its back handler hides the sheet and calls onDismissRequest).
     */
    @Test
    fun backOnAPageOfChoicesReturnsToTheFiltersWhichItCloses() {
        show()
        compose.openFilters("Country")

        key(KeyEvent.KEYCODE_BACK)

        assertEquals(2, windows())
        assertEquals("Filters", sheet()[1].label)
        key(KeyEvent.KEYCODE_BACK)
        assertEquals(1, windows())
    }

    /**
     * Escape does as Back at each depth. Android's dialog would take it as cancel()
     * (Dialog.onKeyDown, Android 16), which Material's sheet dialog makes do nothing
     * (ModalBottomSheetDialogWrapper.cancel, Material3 1.5.0).
     */
    @Test
    fun escapeReturnsFromAPageOfChoicesThenClosesTheFilters() {
        show()
        tabs(1)
        press(Key.Enter)
        tabs(1)
        press(Key.Enter)
        assertEquals("Country", sheet()[1].label)

        key(KeyEvent.KEYCODE_ESCAPE)
        assertEquals("Filters", sheet()[1].label)
        key(KeyEvent.KEYCODE_ESCAPE)

        assertEquals(1, windows())
        assertEquals("Filters", focused())
    }

    /**
     * Escape does as Back also when the filters were opened by touch, which leaves nothing in the
     * sheet with the focus: the key then reaches the sheet's window but none of its elements.
     */
    @Test
    fun escapeClosesTheFiltersOpenedByTouch() {
        show()
        compose.openFilters("Country")
        assertEquals("Country", sheet()[1].label)
        assertEquals("", focused())

        key(KeyEvent.KEYCODE_ESCAPE)
        assertEquals("Filters", sheet()[1].label)
        key(KeyEvent.KEYCODE_ESCAPE)

        assertEquals(1, windows())
    }

    /**
     * A held Escape goes up one level, once, as it is let go: while it is held on a page of
     * choices, its repeats change nothing, and on release it returns to the filters without closing
     * them, as a key acts on its release (docs/features/stations.md, filters).
     */
    @Test
    fun aHeldEscapeGoesUpOneLevelWhenLetGo() {
        show()
        compose.openFilters("Country")
        assertEquals("Country", sheet()[1].label)

        val down = { repeat: Int ->
            KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE, repeat)
        }
        send(down(0), down(1), down(2))
        assertEquals("Country", sheet()[1].label)

        send(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ESCAPE, 0))
        assertEquals(2, windows())
        assertEquals("Filters", sheet()[1].label)
    }

    /**
     * The filter button clears the page's focus as it opens the filters, to put the keyboard down;
     * opened with a keyboard, the filters give the focus back to it when they close, rather than
     * leave Compose to put it on the first thing that takes it: the search field.
     */
    @Test
    fun whenTheFiltersCloseTheFocusIsBackOnTheFilterButton() {
        show()
        tabs(1)
        assertEquals("Filters", focused())
        press(Key.Enter)
        assertEquals(2, windows())

        key(KeyEvent.KEYCODE_BACK)
        assertEquals(1, windows())

        // docs/quality.md: focus moves in a sensible order; WCAG 2.4.3, the focus returns to what
        // opened the sheet.
        assertEquals("Filters", focused())
    }

    /**
     * Tab goes from the field to Clear search, then to the filter button; Enter on Clear search
     * empties the field and puts the focus back in it, to type the next search, rather than lose it
     * with the button.
     */
    @Test
    fun tabReachesClearSearchWhoseEnterEmptiesTheFieldAndFocusesIt() {
        show()
        val field = compose.onNode(hasSetTextAction())
        field.performClick().performTextInput("jazz")
        compose.useKeyboard()

        press(Key.Tab)
        assertEquals("Clear search", focused())
        press(Key.Tab)
        assertEquals("Filters", focused())
        press(Key.Tab, shift = true)
        assertEquals("Clear search", focused())

        press(Key.Enter)

        field.assert(hasText("")).assertIsFocused()
        compose.onNode(hasContentDescription("Clear search")).assertDoesNotExist()
    }

    /**
     * With a keyboard, Back (or Escape, which MainActivity makes Back) in the bar clears the search
     * and leaves the focus in the bar, as a search field's Escape does, with the phone's keyboard
     * still down. Let go, the focus would go back to the first thing that takes it, which Android
     * gives it to in keyboard mode: the bar, whose focus raises the phone's keyboard again.
     */
    @Test
    fun backInTheBarWithAKeyboardClearsTheSearchAndTheFocusStaysThere() {
        show()
        val field = compose.onNode(hasSetTextAction())
        field.performClick().performTextInput("jazz")
        compose.useKeyboard()
        field.assertIsFocused()
        val manager =
            ApplicationProvider.getApplicationContext<Context>()
                .getSystemService(InputMethodManager::class.java)
        val keyboard = shadowOf(manager)
        // The phone's keyboard down, as Android's own first Back leaves it.
        val view = (compose.onRoot().fetchSemanticsNode().root as ViewRootForTest).view
        compose.runOnIdle { manager.hideSoftInputFromWindow(view.windowToken, 0) }
        assertFalse(keyboard.isSoftInputVisible)

        key(KeyEvent.KEYCODE_BACK)

        field.assert(hasText("")).assertIsFocused()
        assertFalse("The phone's keyboard rose", keyboard.isSoftInputVisible)
        compose.onNode(hasContentDescription("Clear search")).assertDoesNotExist()
    }

    // 6. The row.

    @Test
    fun theHeartGivesAccessibilityServices48dp() {
        graph.withHomeSections()
        show()

        val node =
            compose
                .onAllNodes(hasContentDescription("Remove Harbour Jazz from favourites"))
                .fetchSemanticsNodes()
                .first()
        val bounds = android.graphics.Rect().also(node.serviceInfo()::getBoundsInScreen)
        val density = compose.density.density

        assertTrue(bounds.width() / density >= 48f && bounds.height() / density >= 48f)
    }

    /** A row's tap plays its station, and says so: TalkBack says "Double-tap to play". */
    @Test
    fun aRowsTapIsNamedPlay() {
        graph.withHomeSections()
        show()

        val row = reader().first { it.label.startsWith("Harbour Jazz") }

        assertEquals("Play", row.clickLabel)
    }

    // 7. The app's own checks, on states the accessibility tests do not show, on a phone.

    @Test
    fun accessibleWhileASearchLoads() {
        show()
        compose.searchFor("jazz")

        compose.assertAccessible()
    }

    @Test
    fun accessibleWithNoLanguages() {
        graph.references.languages.value = ListState.Empty
        show()
        compose.openFilters("Language")

        compose.assertAccessible()
    }

    @Test
    fun accessibleWithoutHeartsOrACountry() {
        showingDifferentStations()
        graph.favourites.reads.value = Reads.Fail
        graph.settings.automaticCountry.value = null
        show()

        compose.assertAccessible()
    }

    @Test
    fun accessibleWithEveryFilterSet() {
        val language = Language("pt", "portuguese")
        graph.references.countries = listOf(Country("PT"))
        graph.references.languages.value = ListState.Showing(listOf(language))
        show()
        compose.openFilters("Country")
        compose.choice("Portugal").performClick()
        compose.row("Language").performClick()
        compose.choice("Portuguese").performClick()
        compose.row("Genre").performClick()
        compose.choice("Jazz").performClick()

        compose.assertAccessible()
    }

    @Test
    @Config(fontScale = 2f)
    fun accessibleAtLargeTextOnAPhone() {
        showingDifferentStations()
        show()
        compose.assertAccessible()

        compose.openFilters()
        compose.assertAccessible()

        compose.row("Genre").performClick()
        compose.assertAccessible()
    }

    @Test
    @Config(fontScale = 2f)
    fun accessibleWithTextAndClearSearchAtLargeTextOnAPhone() {
        show()
        compose.searchFor("jazz")

        compose.onNode(hasContentDescription("Clear search")).assertExists()
        compose.assertAccessible()
    }

    @Test
    @Config(fontScale = 2f)
    fun accessibleResultsWithFiltersAtLargeTextOnAPhone() {
        val filtered = ListKey.Search(country = Country("PT"), tag = "jazz")
        graph.stations.setList(filtered, ListState.Showing(listOf(SampleData.riversideClassical)))
        setFiltersPortugalAndJazz()

        compose.assertAccessible()
    }

    // The helpers.

    private fun setFiltersPortugalAndJazz() {
        graph.references.countries = listOf(Country("PT"))
        show()
        compose.openFilters("Country")
        compose.choice("Portugal").performClick()
        compose.row("Genre").performClick()
        compose.choice("Jazz").performClick()
        compose.onNode(hasContentDescription("Close")).performClick()
        compose.awaitRow("Riverside Classical")
    }

    private fun windows() = compose.onAllNodes(isRoot()).fetchSemanticsNodes().size

    /**
     * One stop of a screen reader: [role] is the class name accessibility services get, from the
     * node or from its parts; [label] its description or text; [parts] what its parts read.
     */
    data class Read(
        val role: String,
        val label: String,
        val text: String?,
        val state: String?,
        val checked: Boolean?,
        val heading: Boolean,
        val live: Boolean,
        val clickLabel: String?,
        val parts: List<String>,
        val pane: String?,
    ) {
        override fun toString() =
            listOfNotNull(
                    role,
                    "'$label'",
                    text?.let { "text '$it'" },
                    state?.let { "state '$it'" },
                    checked?.let { "checked $it" },
                    "heading".takeIf { heading },
                    "live region".takeIf { live },
                    clickLabel?.let { "click '$it'" },
                    pane?.let { "pane '$it'" },
                    "parts $parts".takeIf { parts.isNotEmpty() },
                )
                .joinToString(" | ")
    }

    /** What a screen reader reads in the sheet, the top window. */
    private fun sheet(): List<Read> =
        reader(compose.onAllNodes(isRoot()).fetchSemanticsNodes().last())

    /** What a screen reader reads, window by window. */
    private fun reader(): List<Read> =
        compose.onAllNodes(isRoot()).fetchSemanticsNodes().flatMap { reader(it) }

    /**
     * What accessibility services get from the window of [root], in the order a screen reader moves
     * through it: each node it stops on. Compose works out that order only while a screen reader is
     * on, so it is turned on for the reading and off again after it, since Robolectric's
     * accessibility manager is off and refuses the events Compose would send.
     */
    private fun reader(root: SemanticsNode): List<Read> {
        compose.waitForIdle()
        val viewRoot = root.root as ViewRootForTest
        viewRoot.forceAccessibilityForTesting(true)
        try {
            val provider = viewRoot.view.accessibilityNodeProvider ?: return emptyList()
            val merged = all(root).associateBy { it.id }
            val unmergedRoot =
                compose.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes().first {
                    it.root == root.root
                }
            val unmerged = all(unmergedRoot)
            val infos = unmerged.associate { it.id to provider.createAccessibilityNodeInfo(it.id) }
            // Each node's next in the reading order (setTraversalValues, Compose UI 1.13).
            val next =
                infos
                    .mapNotNull { (id, info) ->
                        val before = info?.extras?.getInt(TRAVERSAL_BEFORE, Int.MIN_VALUE)
                        if (before == null || before == Int.MIN_VALUE) null else id to before
                    }
                    .toMap()
            val first = next.keys.firstOrNull { it !in next.values } ?: return emptyList()
            return generateSequence(first) { next[it] }
                .take(unmerged.size)
                .mapNotNull { id ->
                    val info = infos[id] ?: return@mapNotNull null
                    if (!info.isScreenReaderFocusable || !info.isVisibleToUser) null
                    else read(merged[id], info, provider)
                }
                .toList()
        } finally {
            viewRoot.forceAccessibilityForTesting(false)
        }
    }

    @Suppress("DEPRECATION") // isChecked: what screen readers read on every API level.
    private fun read(
        node: SemanticsNode?,
        info: AccessibilityNodeInfo,
        provider: AccessibilityNodeProvider,
    ): Read {
        // Compose puts the role and the description of a node that merges its children on parts
        // of its own (fake nodes); their class names and texts are what a screen reader adds. A
        // screen reader reads the parts of the parts too, down to the next node it stops on, as
        // the second line of a station row, inside the box that fades it through.
        val childId = AccessibilityNodeInfo::class.java.getMethod("getChildId", Int::class.java)
        fun partsOf(of: AccessibilityNodeInfo): List<AccessibilityNodeInfo> =
            (0 until of.childCount).flatMap { index ->
                val id = ((childId.invoke(of, index) as Long) shr 32).toInt()
                val part = provider.createAccessibilityNodeInfo(id)
                if (part == null || part.isScreenReaderFocusable) emptyList()
                else listOf(part) + partsOf(part)
            }
        val parts = partsOf(info)
        val config = node?.config
        val label =
            (config?.getOrNull(SemanticsProperties.ContentDescription)
                    ?: config?.getOrNull(SemanticsProperties.Text)?.map { it.text })
                .orEmpty()
                .joinToString(", ")
        val partRole =
            parts
                .mapNotNull { it.className?.toString()?.substringAfterLast('.') }
                .firstOrNull { it != "View" && it != "TextView" }
        val ownRole = info.className?.toString()?.substringAfterLast('.') ?: "View"
        return Read(
            role = if (ownRole == "View" && partRole != null) partRole else ownRole,
            label = label,
            text = info.text?.toString(),
            state = info.stateDescription?.toString(),
            checked = if (info.isCheckable) info.isChecked else null,
            heading = info.isHeading,
            live = info.liveRegion != 0,
            clickLabel =
                info.actionList
                    .firstOrNull { it.id == AccessibilityNodeInfo.ACTION_CLICK }
                    ?.label
                    ?.toString(),
            parts =
                parts.map {
                    (it.contentDescription ?: it.text)?.toString()
                        ?: it.className?.toString()?.substringAfterLast('.').orEmpty()
                },
            pane = info.paneTitle?.toString(),
        )
    }

    private fun all(root: SemanticsNode): List<SemanticsNode> =
        listOf(root) + root.children.flatMap { all(it) }

    /**
     * Presses Tab [count] times in the top window, with each window in keyboard mode, and gives
     * what has the focus after each.
     */
    private fun tabs(count: Int): List<String> {
        val windows = compose.onAllNodes(isRoot())
        repeat(windows.fetchSemanticsNodes().size) { compose.useKeyboard(windows[it]) }
        return (1..count).map {
            press(Key.Tab)
            focused()
        }
    }

    private fun press(key: Key, shift: Boolean = false) {
        val roots = compose.onAllNodes(isRoot())
        roots[roots.fetchSemanticsNodes().lastIndex].performKeyInput {
            if (shift) withKeyDown(Key.ShiftLeft) { pressKey(key) } else pressKey(key)
        }
        compose.waitForIdle()
    }

    /** What has the focus, in each window that has it, joined by " + ". */
    private fun focused(): String =
        compose.onAllNodes(isFocused()).fetchSemanticsNodes().joinToString(" + ") { node ->
            (node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
                    node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text })
                .joinToString(", ")
        }

    /**
     * Sends [code] to the top window as Android does, once the window has the focus, as it has once
     * it shows on a phone: through the window's stages for keys after the keyboard, which give it
     * to its decor view, the window's callback (the activity or the dialog) and so to the views,
     * then to the window's listeners for keys its views did not use, and last to the callback's own
     * handling. Robolectric gives a window no focus of its own, and sends keys to the decor view
     * alone, which reaches no listener for unused keys.
     */
    private fun key(code: Int) =
        send(KeyEvent(KeyEvent.ACTION_DOWN, code), KeyEvent(KeyEvent.ACTION_UP, code))

    /** Sends [events] to the top window, one after another, as [key] sends a key. */
    private fun send(vararg events: KeyEvent) {
        val root = compose.onAllNodes(isRoot()).fetchSemanticsNodes().last()
        // The window's ViewRootImpl, hidden from apps, and its own way in for keys.
        val window = (root.root as ViewRootForTest).view.rootView.parent
        val send = window.javaClass.getDeclaredMethod("dispatchKeyFromIme", KeyEvent::class.java)
        compose.runOnIdle {
            Shadow.extract<ShadowViewRootImpl>(window).callWindowFocusChanged(true)
            events.forEach { send.invoke(window, it) }
        }
        compose.waitForIdle()
    }

    private companion object {
        /** The extra in which Compose gives the node read after this one, for tests. */
        const val TRAVERSAL_BEFORE =
            "android.view.accessibility.extra.EXTRA_DATA_TEST_TRAVERSALBEFORE_VAL"
    }
}

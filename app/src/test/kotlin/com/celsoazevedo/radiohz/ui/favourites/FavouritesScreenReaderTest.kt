package com.celsoazevedo.radiohz.ui.favourites

import android.content.Context
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS
import android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK
import android.view.accessibility.AccessibilityNodeInfo.ACTION_LONG_CLICK
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.FavouritesView
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer.Command
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertNoRemoveQuestion
import com.celsoazevedo.radiohz.testing.assertRemoveQuestion
import com.celsoazevedo.radiohz.testing.performServiceAction
import com.celsoazevedo.radiohz.testing.roots
import com.celsoazevedo.radiohz.testing.screenReaderOn
import com.celsoazevedo.radiohz.testing.screenReaderStops
import com.celsoazevedo.radiohz.testing.serviceInfo
import com.celsoazevedo.radiohz.testing.serviceReadingOrder
import com.celsoazevedo.radiohz.testing.useKeyboard
import com.celsoazevedo.radiohz.ui.FrameTags
import com.celsoazevedo.radiohz.ui.RadioHzApp
import com.celsoazevedo.radiohz.ui.format.isolated
import com.celsoazevedo.radiohz.ui.navigation.Destination
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The Favourites page as a screen reader and a keyboard meet it (docs/quality.md, accessibility;
 * docs/features/favourites.md, accessibility): what is read, in what order, and where focus goes.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class FavouritesScreenReaderTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph().withSampleData()

    private val harbour = SampleData.harbourJazz
    private val rightToLeft = SampleData.rightToLeft
    private val nowhere = SampleData.nowherePop
    private val longName = SampleData.longName

    private val accessibility =
        ApplicationProvider.getApplicationContext<Context>()
            .getSystemService(AccessibilityManager::class.java)

    private fun row(station: Station) = compose.onNode(favourite(station))

    private fun handle(station: Station) = compose.onNodeWithTag(dragHandleTag(station.id))

    private fun heartOf(station: Station) =
        "Remove ${isolated(station.name, Locale.UK)} from favourites"

    private fun showGrid() {
        graph.settings.settings.value = Settings(favouritesView = FavouritesView.Grid)
        compose.showFavourites(graph)
    }

    /** The button labelled [label] in the question before a removal. */
    private fun inQuestion(label: String) =
        compose.onNode(hasText(label) and hasClickAction() and hasAnyAncestor(isDialog()))

    private fun startReordering(station: Station) {
        row(station).performTouchInput { longClick() }
        compose.onNodeWithText("Reorder").performClick()
    }

    // What a screen reader hears.

    /**
     * What a screen reader reads, one line for each place it stops, the page's and then any menu's
     * over it ([screenReaderStops]).
     */
    private fun heard() = compose.screenReaderStops()

    /**
     * What names each place a screen reader stops at on the page, in the order Compose gives
     * services ([serviceReadingOrder]), with [screenReaderOn]: its first content description or
     * text, or that of what it merges.
     */
    private fun readingOrder(): List<String> =
        compose.serviceReadingOrder().filter { it.isOnPage() }.mapNotNull { nameOf(it) }

    private fun nameOf(node: SemanticsNode): String? =
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
            ?: node.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text
            ?: node.children.firstNotNullOfOrNull { nameOf(it) }

    private fun SemanticsNode.isOnPage(): Boolean =
        generateSequence(this) { it.parent }
            .any {
                it.config.getOrNull(SemanticsProperties.TestTag) ==
                    Destination.Favourites.toString()
            }

    /** Has a screen reader perform the action labelled [label] on [node]. */
    private fun performAction(node: SemanticsNodeInteraction, label: String) =
        compose.performServiceAction(
            node,
            node.serviceInfo().actionList.first { it.label == label }.id,
        )

    /**
     * A row's line: its name and its [second] line, then its [state] and the [moves] it offers in
     * reorder mode.
     */
    private fun rowLine(
        station: Station,
        second: String,
        state: String? = null,
        moves: String = "",
    ) = "${station.name}, $second" + itemEnd(state, moves)

    private fun heartLine(station: Station) = "${heartOf(station)} [button] {click}"

    /** A tile's line: its name, then its [state] and the [moves] it offers in reorder mode. */
    private fun tileLine(station: Station, state: String? = null, moves: String = "") =
        station.name + itemEnd(state, moves)

    /**
     * What an item offers: a tap and press and hold, or in reorder mode, where it is for moving
     * alone, only its [moves].
     */
    private fun itemEnd(state: String?, moves: String) =
        state?.let { " [$it]" }.orEmpty() +
            if (moves.isEmpty()) " {click: Play, long click: Open menu}"
            else " {${moves.removePrefix(", ")}}"

    @Test
    fun theTitleIsAHeadingAndTheHeaderAndSortLineReadInOrder() {
        compose.showFavourites(graph)

        assertEquals(
            listOf(
                "Favourites [heading]",
                "More options [button] {click}",
                "Sort: Your order [button] {click}",
                "4 stations",
                "Show as grid [button] {click}",
            ),
            heard().take(5),
        )
    }

    @Test
    fun eachRowReadsAsOneItemThenItsHeart() {
        compose.showFavourites(graph)

        assertEquals(
            listOf(
                rowLine(harbour, "Bristol · jazz · swing"),
                heartLine(harbour),
                rowLine(rightToLeft, "Egypt · arabic · music"),
                heartLine(rightToLeft),
                rowLine(nowhere, "pop"),
                heartLine(nowhere),
                rowLine(longName, "Yukon · community · variety"),
                heartLine(longName),
            ),
            heard().drop(5),
        )
    }

    @Test
    fun thePlayingRowSaysPlayingNowInPlaceOfItsPlace() {
        graph.player.state.value = SampleData.playing
        compose.showFavourites(graph)

        assertEquals(
            listOf(rowLine(harbour, "Playing now"), heartLine(harbour)),
            heard().subList(5, 7),
        )
    }

    @Test
    fun eachTileReadsAsOneItemAndThePlayingOneSaysSo() {
        graph.player.state.value = SampleData.playing
        showGrid()

        assertEquals(
            listOf(
                tileLine(harbour, "Playing now"),
                tileLine(rightToLeft),
                tileLine(nowhere),
                tileLine(longName),
            ),
            heard().drop(5),
        )
    }

    @Test
    fun inReorderModeEachRowSaysItsPlaceOffersItsMovesAndTheHandlesAreNotRead() {
        graph.player.state.value = SampleData.playing
        compose.showFavourites(graph)
        startReordering(nowhere)

        val heard = heard()

        assertEquals(
            listOf(
                "Favourites [heading]",
                "Done [button] {click}",
                "More options [button] {click}",
            ),
            heard.take(3),
        )
        assertEquals(
            listOf(
                rowLine(harbour, "Playing now", "Place 1 of 4", ", Move down"),
                rowLine(rightToLeft, "Egypt · arabic · music", "Place 2 of 4", MOVE_BOTH),
                rowLine(nowhere, "pop", "Place 3 of 4", MOVE_BOTH),
                rowLine(longName, "Yukon · community · variety", "Place 4 of 4", ", Move up"),
            ),
            // The handles, in the hearts' places, are not read.
            heard.drop(6),
        )
    }

    @Test
    fun inReorderModeThePlayingTileSaysPlayingNowAndItsPlaceAndOffersItsMoves() {
        graph.player.state.value = SampleData.playing
        showGrid()
        startReordering(nowhere)

        assertEquals(
            listOf(
                tileLine(harbour, "Playing now, place 1 of 4", ", Move down"),
                tileLine(rightToLeft, "Place 2 of 4", MOVE_BOTH),
                tileLine(nowhere, "Place 3 of 4", MOVE_BOTH),
                tileLine(longName, "Place 4 of 4", ", Move up"),
            ),
            heard().drop(6),
        )
    }

    @Test
    fun aFavouriteMovedByAScreenReaderKeepsItsFocus() {
        screenReaderOn()
        compose.showFavourites(graph)
        startReordering(nowhere)
        val id = row(nowhere).fetchSemanticsNode().id
        compose.performServiceAction(row(nowhere), ACTION_ACCESSIBILITY_FOCUS)

        performAction(row(nowhere), "Move up")
        performAction(row(nowhere), "Move up")
        performAction(row(nowhere), "Move down")

        assertEquals(
            listOf(harbour, nowhere, rightToLeft, longName),
            graph.favourites.current.map { it.station },
        )
        assertEquals(id, row(nowhere).fetchSemanticsNode().id)
        assertTrue(row(nowhere).serviceInfo().isAccessibilityFocused)
    }

    @Test
    fun aFavouriteMovedFarByAScreenReaderKeepsItsFocusAsTheListScrolls() {
        val many = manyFavourites(60)
        graph.favourites.put(many)
        screenReaderOn()
        compose.showFavourites(graph)
        val second = many[1].station
        startReordering(second)
        val id = row(second).fetchSemanticsNode().id
        compose.performServiceAction(row(second), ACTION_ACCESSIBILITY_FOCUS)

        repeat(20) { performAction(row(second), "Move down") }

        assertEquals(second, graph.favourites.current[21].station)
        assertEquals(id, row(second).fetchSemanticsNode().id)
        assertTrue(row(second).serviceInfo().isAccessibilityFocused)
    }

    @Test
    fun aMoveSaysWhereTheFavouriteIsNow() {
        screenReaderOn()
        compose.showFavourites(graph)
        startReordering(nowhere)
        compose.performServiceAction(row(nowhere), ACTION_ACCESSIBILITY_FOCUS)
        val before = shadowOf(accessibility).sentAccessibilityEvents.size

        // From the third place to the second.
        performAction(row(nowhere), "Move up")

        // The favourite's state gives its place, and its change is sent, so TalkBack reads it out
        // for the node it is on. Announcements are deprecated from Android 16.
        val events = shadowOf(accessibility).sentAccessibilityEvents.drop(before)
        val stateChanged = events.any {
            it.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
                it.contentChangeTypes and
                    AccessibilityEvent.CONTENT_CHANGE_TYPE_STATE_DESCRIPTION != 0
        }
        val state = row(nowhere).serviceInfo().stateDescription?.toString().orEmpty()
        assertTrue(
            "nothing says the new place: state \"$state\", state change sent: $stateChanged",
            stateChanged && state == "Place 2 of 4",
        )
    }

    @Test
    fun thePressAndHoldMenuReadsItsSixItems() {
        compose.showFavourites(graph)
        val page = heard()

        compose.performServiceAction(row(nowhere), ACTION_LONG_CLICK)

        assertEquals(
            listOf(
                "Select {click}",
                "Play {click}",
                "Edit station {click}",
                "Set alarm {click}",
                "Reorder {click}",
                "Remove from favourites {click}",
            ),
            heard().drop(page.size),
        )
    }

    @Test
    fun theSortMenuReadsAsRadioButtonsWithTheCurrentSortSelected() {
        compose.showFavourites(graph)
        val page = heard()

        compose.onNode(hasContentDescription("Sort: Your order")).performClick()

        assertEquals(
            listOf(
                "Your order [radio button, selected] {click}",
                "Name [radio button, not selected] {click}",
                "Recently played [radio button, not selected] {click}",
                "Recently added [radio button, not selected] {click}",
            ),
            heard().drop(page.size),
        )
    }

    /**
     * The button's label is on its text, which a screen reader reads in place of the text, so the
     * sort is said once.
     */
    @Test
    fun theSortButtonSaysTheSortOnce() {
        compose.showFavourites(graph)

        assertEquals("Sort: Your order [button] {click}", heard()[2])
    }

    @Test
    fun theSortButtonSaysWhetherItsMenuIsOpen() {
        compose.showFavourites(graph)
        val button = compose.onNode(hasContentDescription("Sort: Your order"))
        // TalkBack reads a node that can expand as collapsed, and one that can collapse as
        // expanded.
        assertTrue(
            "closed, it cannot expand",
            button.fetchSemanticsNode().config.contains(SemanticsActions.Expand),
        )

        button.performClick()

        assertTrue(
            "open, it cannot collapse",
            button.fetchSemanticsNode().config.contains(SemanticsActions.Collapse),
        )
    }

    @Test
    fun theUndoSnackbarIsReadAfterTheList() {
        screenReaderOn()
        compose.showFavourites(graph, snackbars = SnackbarHostState())

        compose.performServiceAction(
            compose.onNodeWithContentDescription(heartOf(nowhere)),
            ACTION_CLICK,
        )
        compose.performServiceAction(inQuestion("Remove"), ACTION_CLICK)

        assertEquals(
            listOf("${nowhere.name} removed from favourites", "Undo [button] {click}"),
            heard().takeLast(2),
        )
    }

    @Test
    fun theQuestionIsReadAsItsHeadingItsTextAndItsTwoButtons() {
        screenReaderOn()
        compose.showFavourites(graph)

        compose.performServiceAction(
            compose.onNodeWithContentDescription(heartOf(nowhere)),
            ACTION_CLICK,
        )

        assertEquals(
            listOf(
                "Remove from favourites? [heading]",
                "${nowhere.name} will be removed from your favourites.",
                "Cancel [button] {click}",
                "Remove [button] {click}",
            ),
            heard().takeLast(4),
        )
    }

    @Test
    fun emptyIsReadAsItsMessageAndWhatToDoThenFindStations() {
        graph.favourites.put(emptyList())
        compose.showFavourites(graph)

        assertEquals(
            listOf(
                "Favourites [heading]",
                "More options [button] {click}",
                "No favourites yet [live]",
                "Tap the heart on a station to add it here.",
                FIND_STATIONS_LINE,
            ),
            heard(),
        )
    }

    @Test
    fun anErrorIsReadAsItsMessageAndRetry() {
        graph.favourites.reads.value = Reads.Fail
        compose.showFavourites(graph)

        assertEquals(
            listOf("Could not read your favourites [live]", "Retry [button] {click}"),
            heard().drop(2),
        )
    }

    @Test
    fun loadingIsReadAsLoading() {
        graph.favourites.reads.value = Reads.Hang
        compose.showFavourites(graph)

        assertEquals(listOf("Loading [busy]"), heard().drop(2))
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun rightToLeftTheTilesAreReadFromTheRight() {
        screenReaderOn()
        showGrid()

        assertEquals(
            listOf(harbour, rightToLeft, nowhere, longName).map { it.name },
            readingOrder().takeLast(4),
        )
    }

    /**
     * Right to left, the page's top is read from the right, as it is drawn: in the frame, which
     * makes the page a traversal group.
     */
    @Test
    @Config(qualifiers = "+ldrtl")
    fun rightToLeftTheTitleRowAndTheSortLineAreReadFromTheRight() {
        screenReaderOn()
        compose.setContent { RadioHzApp(graph) }
        compose
            .onNode(
                hasText("Favourites") and
                    hasClickAction() and
                    hasAnyAncestor(hasTestTag(FrameTags.BOTTOM_BAR)),
            )
            .performClick()
        compose.waitUntilAtLeastOneExists(favourite(harbour), WAIT)

        val heard = readingOrder()
        val at = { start: String -> heard.indexOfFirst { it.startsWith(start) } }

        assertTrue(heard.toString(), at("Favourites") in 0 until at("More options"))
        assertTrue(heard.toString(), at("Sort:") in 0 until at("4 stations"))
        assertTrue(heard.toString(), at("4 stations") < at("Show as grid"))
    }

    // The keyboard. Each test leaves touch mode first ([useKeyboard]), as a key press does on a
    // phone: buttons and rows take focus only then, and the test's keys go straight to the view, so
    // they do not leave touch mode themselves.

    private fun press(key: Key) {
        compose.onAllNodes(isRoot())[0].performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    /** Holds [key] down past the long-press timeout, then lets it go. */
    private fun hold(key: Key) {
        compose.onAllNodes(isRoot())[0].performKeyInput { keyDown(key) }
        compose.mainClock.advanceTimeBy(1_000)
        compose.onAllNodes(isRoot())[0].performKeyInput { keyUp(key) }
        compose.waitForIdle()
    }

    /** Presses and lets go of [keyCode] in [window]'s own window, as the system delivers it. */
    private fun pressInWindow(window: Int, keyCode: Int) {
        val view = (compose.roots()[window].root as ViewRootForTest).view
        compose.runOnUiThread {
            view.rootView.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            view.rootView.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        }
        compose.waitForIdle()
    }

    /** What has keyboard focus: its label, or "handle: <station>" for a drag handle. */
    private fun focused(): String {
        val config = compose.onNode(isFocused()).fetchSemanticsNode().config
        val tag = config.getOrNull(SemanticsProperties.TestTag)
        val handleOf = graph.favourites.current.firstOrNull { dragHandleTag(it.station.id) == tag }
        if (handleOf != null) return "handle: ${handleOf.station.name}"
        return (config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
                config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text })
            .first()
    }

    /** Where focus goes on each of [count] presses of Tab, from [start]. */
    private fun tabOrder(start: SemanticsNodeInteraction, count: Int): List<String> {
        start.requestFocus()
        compose.waitForIdle()
        return List(count) {
            press(Key.Tab)
            focused()
        }
    }

    /** The place of [station] after each of [keys], checking that its handle keeps focus. */
    private fun placesAfter(station: Station, keys: List<Key>): List<Int> = keys.map { key ->
        press(key)
        handle(station).assertIsFocused()
        graph.favourites.current.indexOfFirst { it.station == station }
    }

    private val moreOptions
        get() = compose.onNodeWithContentDescription("More options")

    @Test
    fun tabReachesEveryControlInTheOrderShownAndComesRound() {
        compose.showFavourites(graph)
        compose.useKeyboard()

        assertEquals(
            listOf("Sort: Your order", "Show as grid") +
                listOf(harbour, rightToLeft, nowhere, longName).flatMap {
                    listOf(it.name, heartOf(it))
                } +
                listOf("More options"),
            tabOrder(moreOptions, 11),
        )
    }

    @Test
    fun inReorderModeTabReachesEachHandleAndThenDone() {
        compose.showFavourites(graph)
        compose.useKeyboard()
        startReordering(harbour)

        assertEquals(
            listOf("Sort: Your order", "Show as grid") +
                // Each handle in its heart's place; the rows, which a tap does nothing on in
                // reorder mode, take no focus.
                listOf(harbour, rightToLeft, nowhere, longName).map { "handle: ${it.name}" } +
                listOf("Done", "More options"),
            tabOrder(moreOptions, 8),
        )
    }

    @Test
    fun inTheGridTabReachesEachTileAndInReorderModeEachHandle() {
        showGrid()
        compose.useKeyboard()
        val tiles = listOf(harbour, rightToLeft, nowhere, longName)
        assertEquals(
            listOf("Sort: Your order", "Show as list") +
                tiles.map { it.name } +
                listOf("More options"),
            tabOrder(moreOptions, 7),
        )

        startReordering(harbour)

        assertEquals(
            listOf("Sort: Your order", "Show as list") +
                tiles.map { "handle: ${it.name}" } +
                listOf("Done", "More options"),
            tabOrder(moreOptions, 8),
        )
    }

    @Test
    fun enterAndTheCentreKeyOnARowPlayIt() {
        compose.showFavourites(graph)
        compose.useKeyboard()
        row(nowhere).requestFocus()

        listOf(Key.Enter, Key.NumPadEnter, Key.DirectionCenter).forEach(::press)

        assertEquals(List(3) { Command.PlayStation(nowhere.id) }, graph.player.commands)
    }

    @Test
    fun holdingEnterOnARowOpensItsMenuAndEscapeClosesIt() {
        compose.showFavourites(graph)
        compose.useKeyboard()
        row(nowhere).requestFocus()

        hold(Key.Enter)

        compose.onNodeWithText("Reorder").assertExists()
        compose.onNodeWithText("Edit station").assertExists()
        assertEquals(emptyList<Command>(), graph.player.commands)
        pressInWindow(window = 1, KeyEvent.KEYCODE_ESCAPE)
        compose.onNodeWithText("Reorder").assertDoesNotExist()
        row(nowhere).assertIsFocused()
    }

    @Test
    fun holdingTheCentreKeyOnATileOpensItsMenuAndBackClosesIt() {
        showGrid()
        compose.useKeyboard()
        row(nowhere).requestFocus()

        hold(Key.DirectionCenter)

        compose.onNodeWithText("Reorder").assertExists()
        compose.onNodeWithText("Edit station").assertExists()
        assertEquals(emptyList<Command>(), graph.player.commands)
        pressInWindow(window = 1, KeyEvent.KEYCODE_BACK)
        compose.onNodeWithText("Reorder").assertDoesNotExist()
    }

    @Test
    fun backEndsReorderMode() {
        compose.showFavourites(graph)
        compose.useKeyboard()
        startReordering(harbour)
        handle(harbour).requestFocus()

        pressInWindow(window = 0, KeyEvent.KEYCODE_BACK)

        compose.onNodeWithText("Done").assertDoesNotExist()
        handle(harbour).assertDoesNotExist()
    }

    @Test
    fun theArrowKeysMoveAFavouriteToEitherEndAndItsHandleKeepsFocus() {
        compose.showFavourites(graph)
        compose.useKeyboard()
        startReordering(harbour)
        handle(harbour).requestFocus()

        val places =
            placesAfter(
                harbour,
                listOf(
                    Key.DirectionDown,
                    Key.DirectionRight,
                    Key.DirectionDown,
                    Key.DirectionDown,
                ) + List(4) { Key.DirectionUp } + Key.DirectionLeft,
            )

        // Held at each end: past the last place and before the first, it stays.
        assertEquals(listOf(1, 2, 3, 3, 2, 1, 0, 0, 0), places)
    }

    @Test
    fun aFavouriteMovedFarByTheKeysKeepsFocusAsTheListScrolls() {
        val many = manyFavourites(60)
        graph.favourites.put(many)
        compose.showFavourites(graph)
        compose.useKeyboard()
        val second = many[1].station
        startReordering(second)
        handle(second).requestFocus()

        repeat(20) { press(Key.DirectionDown) }

        assertEquals(second, graph.favourites.current[21].station)
        handle(second).assertIsFocused()
    }

    @Test
    fun inTheGridTheArrowKeysMoveByPlaceAndRowAndTheHandleKeepsFocus() {
        showGrid()
        compose.useKeyboard()
        startReordering(harbour)
        handle(harbour).requestFocus()

        // Three across, four tiles: down a row to the fourth place, where down again stays.
        val places =
            placesAfter(
                harbour,
                listOf(Key.DirectionDown, Key.DirectionDown) +
                    List(4) { Key.DirectionLeft } +
                    Key.DirectionRight,
            )

        assertEquals(listOf(3, 3, 2, 1, 0, 0, 1), places)
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun rightToLeftInTheGridLeftAndRightAreMirroredOverSeveralMoves() {
        showGrid()
        compose.useKeyboard()
        startReordering(harbour)
        handle(harbour).requestFocus()

        val places = placesAfter(harbour, List(3) { Key.DirectionLeft } + Key.DirectionRight)

        assertEquals(listOf(1, 2, 3, 2), places)
    }

    @Test
    fun upOnTheTopRowOfTheGridLeavesTheFavouriteWhereItIs() {
        showGrid()
        compose.useKeyboard()
        startReordering(nowhere)
        handle(nowhere).requestFocus()

        // The third place, at the end of the top row: there is no row above.
        assertEquals(listOf(2), placesAfter(nowhere, listOf(Key.DirectionUp)))
    }

    @Test
    fun removingAFavouriteByKeyboardKeepsFocusInTheList() {
        compose.showFavourites(graph)
        compose.useKeyboard()
        compose.onNodeWithContentDescription(heartOf(nowhere)).requestFocus()

        press(Key.Enter)
        compose.assertRemoveQuestion(nowhere.name)
        // Chosen as a keyboard or a screen reader does, which leaves the phone out of touch mode.
        inQuestion("Remove").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()

        row(nowhere).assertDoesNotExist()
        val focus = focused()
        assertTrue(focus, focus == longName.name || focus == heartOf(longName))
    }

    @Test
    fun cancellingTheQuestionByKeyboardLeavesTheFocusOnTheHeart() {
        compose.showFavourites(graph)
        compose.useKeyboard()
        compose.onNodeWithContentDescription(heartOf(nowhere)).requestFocus()

        press(Key.Enter)
        inQuestion("Cancel").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()

        compose.assertNoRemoveQuestion()
        row(nowhere).assertIsDisplayed()
        assertEquals(heartOf(nowhere), focused())
    }

    @Test
    fun removingTheLastFavouriteByItsMenuWithTheKeyboardKeepsFocusInTheGrid() {
        showGrid()
        compose.useKeyboard()
        row(longName).requestFocus()
        hold(Key.Enter)
        compose.onNodeWithText("Remove from favourites").assertIsDisplayed()

        // Chosen as a keyboard or a screen reader does, which leaves the phone out of touch mode.
        compose
            .onNodeWithText("Remove from favourites")
            .performSemanticsAction(SemanticsActions.OnClick)
        inQuestion("Remove").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()

        row(longName).assertDoesNotExist()
        // The last favourite gone, focus goes to the one before it.
        assertEquals(nowhere.name, focused())
    }

    private companion object {
        /** The screen-reader actions a favourite between the first and the last offers. */
        const val MOVE_BOTH = ", Move up, Move down"

        const val WAIT = 5_000L

        /** What a screen reader reads for Find stations. */
        const val FIND_STATIONS_LINE = "Find stations [button] {click}"
    }
}

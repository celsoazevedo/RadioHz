package com.celsoazevedo.radiohz.ui.favourites

import android.view.ViewConfiguration
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.FavouriteRepository
import com.celsoazevedo.radiohz.data.model.Favourite
import com.celsoazevedo.radiohz.data.model.FavouritesSort
import com.celsoazevedo.radiohz.data.model.FavouritesView
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.data.model.Theme
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer.Command
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.answerRemoveQuestion
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.assertNoRemoveQuestion
import com.celsoazevedo.radiohz.testing.assertRemoveQuestion
import com.celsoazevedo.radiohz.testing.isScrolledToTheTop
import com.celsoazevedo.radiohz.testing.string
import com.celsoazevedo.radiohz.testing.textLayouts
import com.celsoazevedo.radiohz.testing.useKeyboard
import com.celsoazevedo.radiohz.ui.components.RecordedMenuActions
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.format.isolated
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Tab
import com.celsoazevedo.radiohz.ui.theme.ContrastLevel
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import com.celsoazevedo.radiohz.ui.theme.themeColorScheme
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Each state and action of the Favourites page (docs/features/favourites.md). */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class FavouritesScreenTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph().withSampleData()

    private val harbour = SampleData.harbourJazz
    private val rightToLeft = SampleData.rightToLeft
    private val nowhere = SampleData.nowherePop
    private val longName = SampleData.longName

    private fun row(station: Station) = compose.onNode(favourite(station))

    private fun order() = graph.favourites.current.map { it.station }

    private fun showGrid(layout: WindowLayout = WindowLayout()) {
        graph.settings.settings.value = Settings(favouritesView = FavouritesView.Grid)
        compose.showFavourites(graph, layout)
    }

    @Test
    fun loadingWhileTheFavouritesAreRead() {
        graph.favourites.reads.value = Reads.Hang
        compose.showFavourites(graph)

        compose.onNodeWithContentDescription("Loading").assertIsDisplayed()
        compose.onNode(hasContentDescription("Sort: Your order")).assertDoesNotExist()
        compose.assertAccessible()
    }

    @Test
    fun emptySaysWhatToDoAndFindStationsOpensTheStationsTab() {
        val chosen = mutableListOf<Tab>()
        graph.favourites.put(emptyList())
        compose.showFavourites(graph, selectTab = { chosen += it })

        val message = compose.onNodeWithText("No favourites yet").assertIsDisplayed()
        val detail =
            compose.onNodeWithText("Tap the heart on a station to add it here.").assertIsDisplayed()
        compose.onNode(hasContentDescription("Sort: Your order")).assertDoesNotExist()
        // Under the two lines, in the middle of the page as they are.
        val button = findStations().assertIsDisplayed().getBoundsInRoot()
        assertTrue(button.top >= detail.getBoundsInRoot().bottom)
        val middle = message.getBoundsInRoot().let { (it.left + it.right) / 2 }
        assertEquals(middle.value, ((button.left + button.right) / 2).value, 1f)
        compose.assertAccessible()

        findStations().performClick()

        assertEquals(listOf(Tab.Stations), chosen)
    }

    @Test
    fun aFailedReadShowsAnErrorAndRetryReadsAgain() {
        graph.favourites.reads.value = Reads.Fail
        compose.showFavourites(graph)
        compose.onNodeWithText("Could not read your favourites").assertIsDisplayed()
        compose.assertAccessible()

        graph.favourites.reads.value = Reads.Answer
        compose.onNodeWithText("Retry").performClick()

        row(harbour).assertIsDisplayed()
    }

    @Test
    fun theListShowsTheTitleTheSortLineAndRowsWithAFilledHeart() {
        compose.showFavourites(graph)

        compose.onNode(hasText("Favourites") and isHeading()).assertIsDisplayed()
        compose.onNodeWithContentDescription("Sort: Your order").assertIsDisplayed()
        compose.onNodeWithText("4 stations").assertIsDisplayed()
        compose.onNodeWithContentDescription("Show as grid").assertIsDisplayed()
        row(harbour).assert(hasText("Bristol · jazz · swing"))
        // Favourites hide the format and bitrate labels.
        compose.onNodeWithText("MP3").assertDoesNotExist()
        compose
            .onNodeWithContentDescription("Remove Harbour Jazz from favourites")
            .assertIsDisplayed()
        compose.assertAccessible()
    }

    /**
     * docs/features/stations.md, station row: outside the search results a saved station, an
     * Icecast copy or the user's own, has no label, in the list and in the grid.
     */
    @Test
    fun aSavedStationHasNoLabelInTheListOrTheGrid() {
        val copy = harbour.copy(source = StationSource.Icecast)
        val mine = nowhere.copy(source = StationSource.Own)
        graph.favourites.put(
            SampleData.favourites.map {
                when (it.station) {
                    harbour -> it.copy(station = copy)
                    nowhere -> it.copy(station = mine)
                    else -> it
                }
            },
        )
        compose.showFavourites(graph)

        row(copy).assert(hasText("Bristol · jazz · swing"))
        row(mine).assertIsDisplayed()
        compose.onNodeWithText("Icecast", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Your station", substring = true).assertDoesNotExist()

        compose.onNodeWithContentDescription("Show as grid").performClick()
        compose.onNodeWithContentDescription("Show as list").assertIsDisplayed()
        row(copy).assertIsDisplayed()
        row(mine).assertIsDisplayed()
        compose.onNodeWithText("Icecast", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Your station", substring = true).assertDoesNotExist()
    }

    @Test
    fun oneFavouriteIsOneStation() {
        graph.favourites.put(SampleData.favourites.take(1))
        compose.showFavourites(graph)

        compose.onNodeWithText("1 station").assertIsDisplayed()
    }

    @Test
    fun theListMarksThePlayingStation() {
        graph.player.state.value = SampleData.playing
        compose.showFavourites(graph)

        row(harbour).assert(hasText("Playing now"))
        row(nowhere).assert(hasText("Playing now").not())
        compose.onAllNodesWithText("Playing now").assertCountEquals(1)
        compose.assertAccessible()

        graph.player.state.value = SampleData.playing.copy(status = PlayerStatus.Paused)
        compose.onAllNodesWithText("Playing now").assertCountEquals(0)
        row(harbour).assert(hasText("Bristol · jazz · swing"))
    }

    /** The colour of [station]'s row just inside its start, half way down. */
    private fun rowColour(station: Station): Color {
        val pixels = row(station).captureToImage().toPixelMap()
        return pixels[4, pixels.height / 2]
    }

    @Test
    fun theListHighlightsThePlayingStationInItsGroup() {
        graph.player.state.value = SampleData.playing
        compose.showFavourites(graph)
        val scheme = themeColorScheme(Theme.Blue, ContrastLevel.Standard, SchemeStyle.Light)

        assertEquals(scheme.primaryContainer, rowColour(harbour))
        assertEquals(scheme.surfaceContainer, rowColour(nowhere))
        val playingNow = compose.onNodeWithText("Playing now", useUnmergedTree = true)
        assertEquals(
            scheme.onPrimaryContainer,
            textLayouts(playingNow.fetchSemanticsNode()).single().layoutInput.style.color,
        )

        graph.player.state.value = SampleData.playing.copy(status = PlayerStatus.Paused)
        compose.waitForIdle()
        assertEquals(scheme.surfaceContainer, rowColour(harbour))
    }

    @Test
    fun theGridShowsTilesAndMarksThePlayingStationWithABadge() {
        graph.player.state.value = SampleData.playing
        showGrid()

        row(harbour)
            .assert(
                SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Playing now"),
            )
        row(nowhere).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
        compose.onNodeWithContentDescription("Show as list").assertIsDisplayed()
        // Tiles have no heart.
        compose
            .onNodeWithContentDescription("Remove Harbour Jazz from favourites")
            .assertDoesNotExist()
        compose.assertAccessible()
    }

    @Test
    fun aFavouriteThatLeftTheDirectoryShowsAndPlaysLikeAnyOther() {
        // Kept with its stored copy after the re-check found it missing; nothing marks it.
        compose.showFavourites(graph)

        row(longName).performClick()

        assertEquals(listOf(Command.PlayStation(longName.id)), graph.player.commands)
    }

    @Test
    fun tappingARowPlaysTheStation() {
        compose.showFavourites(graph)
        row(nowhere).performClick()
        assertEquals(listOf(Command.PlayStation(nowhere.id)), graph.player.commands)
    }

    @Test
    fun tappingATilePlaysTheStation() {
        showGrid()
        row(rightToLeft).performClick()
        assertEquals(listOf(Command.PlayStation(rightToLeft.id)), graph.player.commands)
    }

    @Test
    fun playingAnotherStationWhileRecordingAsksFirst() {
        graph.player.state.value = SampleData.recording
        compose.showFavourites(graph)

        row(nowhere).performClick()

        compose.onNodeWithText("Stop the recording?").assertIsDisplayed()
        assertEquals(emptyList<Command>(), graph.player.commands)
        compose.assertAccessible()
        compose.onNodeWithText("Play").performClick()
        assertEquals(listOf(Command.PlayStation(nowhere.id)), graph.player.commands)
    }

    @Test
    fun theHeartAsksFirstAndCancelKeepsTheFavourite() {
        compose.showFavourites(graph)

        compose.onNodeWithContentDescription("Remove Harbour Jazz from favourites").performClick()

        compose.assertRemoveQuestion("Harbour Jazz")
        compose.assertAccessible()
        compose.answerRemoveQuestion(remove = false)
        compose.assertNoRemoveQuestion()
        assertEquals(listOf(harbour, rightToLeft, nowhere, longName), order())
        compose.onNodeWithText("Harbour Jazz removed from favourites").assertDoesNotExist()
    }

    @Test
    fun theHeartRemovesTheFavouriteOnceAskedAndUndoPutsItBackWhereItWas() {
        compose.showFavourites(graph)

        compose
            .onNodeWithContentDescription(
                "Remove ${isolated(rightToLeft.name, Locale.UK)} from favourites",
            )
            .performClick()
        compose.assertRemoveQuestion("\u2068${rightToLeft.name}\u2069")
        assertEquals(listOf(harbour, rightToLeft, nowhere, longName), order())
        compose.answerRemoveQuestion()

        // The Arabic name is isolated, so that it does not turn the English sentence right to
        // left (docs/text.md, translation).
        compose
            .onNodeWithText("\u2068${rightToLeft.name}\u2069 removed from favourites")
            .assertIsDisplayed()
        row(rightToLeft).assertDoesNotExist()
        assertEquals(listOf(harbour, nowhere, longName), order())
        compose.onNodeWithText("3 stations").assertIsDisplayed()
        compose.assertAccessible()

        compose.onNodeWithText("Undo").performClick()

        assertEquals(listOf(harbour, rightToLeft, nowhere, longName), order())
        row(rightToLeft).assertIsDisplayed()
        compose
            .onNodeWithText("\u2068${rightToLeft.name}\u2069 removed from favourites")
            .assertDoesNotExist()
    }

    /** In a right-to-left language, the English name keeps its own direction in the sentence. */
    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w411dp-h891dp-xhdpi")
    fun rightToLeftTheRemovedStationsNameIsIsolatedInTheSnackbar() {
        val arabic = Locale.forLanguageTag("ar-EG")
        compose.showFavourites(graph)

        compose
            .onNodeWithContentDescription(
                string(R.string.remove_station_from_favourites, isolated(harbour.name, arabic)),
            )
            .performClick()
        compose.answerRemoveQuestion()

        compose
            .onNodeWithText(string(R.string.favourite_removed, "\u2068${harbour.name}\u2069"))
            .assertIsDisplayed()
    }

    @Test
    fun theUndoSnackbarStaysForTheLongDuration() {
        val snackbars = SnackbarHostState()
        compose.showFavourites(graph, snackbars = snackbars)

        compose.onNodeWithContentDescription("Remove Harbour Jazz from favourites").performClick()
        compose.answerRemoveQuestion()
        compose.onNodeWithText("Harbour Jazz removed from favourites").assertIsDisplayed()

        // Ten seconds, or longer when Android's Time to take action setting asks (Material's
        // SnackbarHost).
        val shown = checkNotNull(snackbars.currentSnackbarData).visuals
        assertEquals(SnackbarDuration.Long, shown.duration)
        assertEquals("Undo", shown.actionLabel)
    }

    @Test
    fun aSecondRemovalReplacesTheSnackbarAndUndoPutsBackOnlyTheSecond() {
        compose.showFavourites(graph)

        compose.onNodeWithContentDescription("Remove Harbour Jazz from favourites").performClick()
        compose.answerRemoveQuestion()
        compose.onNodeWithContentDescription("Remove Nowhere Pop from favourites").performClick()
        compose.answerRemoveQuestion()

        compose.onNodeWithText("Harbour Jazz removed from favourites").assertDoesNotExist()
        compose.onNodeWithText("Undo").performClick()
        assertEquals(listOf(rightToLeft, nowhere, longName), order())
    }

    @Test
    fun pressAndHoldOpensTheMenuWhosePlayPlays() {
        compose.showFavourites(graph)

        row(nowhere).performTouchInput { longClick() }

        compose.onNodeWithText("Remove from favourites").assertIsDisplayed()
        compose.onNodeWithText("Reorder").assertIsDisplayed()
        compose.assertAccessible()
        compose.onNodeWithText("Play").performClick()
        assertEquals(listOf(Command.PlayStation(nowhere.id)), graph.player.commands)
        compose.onNodeWithText("Reorder").assertDoesNotExist()
    }

    /** Play, then Edit station, then Reorder, in the press-and-hold menu of [station]'s row. */
    private fun assertEditStationAfterPlay(station: Station) {
        row(station).performTouchInput { longClick() }
        val play = compose.onNodeWithText("Play").fetchSemanticsNode().boundsInRoot
        val edit = compose.onNodeWithText("Edit station").fetchSemanticsNode().boundsInRoot
        val reorder = compose.onNodeWithText("Reorder").fetchSemanticsNode().boundsInRoot
        assertTrue("after Play", edit.top >= play.bottom)
        assertTrue("before Reorder", reorder.top >= edit.bottom)
    }

    /**
     * The menu's Edit station, right after Play, opens the Edit station page for a station from
     * radio-browser or the Icecast directory, and the form of one the user added, and closes.
     */
    @Test
    fun theMenusEditStationComesAfterPlayAndOpensThePageThatEditsTheStation() {
        val navigator = RecordingNavigator()
        val sources = mapOf(nowhere.id to StationSource.Icecast, longName.id to StationSource.Own)
        graph.favourites.put(
            SampleData.favourites.map {
                val source = sources[it.station.id] ?: return@map it
                it.copy(station = it.station.copy(source = source))
            },
        )
        compose.showFavourites(graph, navigator = navigator)

        for (station in listOf(harbour, nowhere, longName)) {
            assertEditStationAfterPlay(station)
            compose.onNodeWithText("Edit station").performClick()
            compose.waitForIdle()
            compose.onNodeWithText("Edit station").assertDoesNotExist()
        }

        assertEquals(
            listOf(
                Destination.EditStation(harbour.id),
                Destination.EditStation(nowhere.id),
                Destination.StationForm(longName.id),
            ),
            navigator.calls,
        )
        assertEquals(emptyList<Command>(), graph.player.commands)
    }

    /** The grid's menu is the same: Edit station after Play, opening the page that edits it. */
    @Test
    fun theGridsMenuHasEditStationAfterPlay() {
        val navigator = RecordingNavigator()
        graph.settings.settings.value = Settings(favouritesView = FavouritesView.Grid)
        compose.showFavourites(graph, navigator = navigator)

        assertEditStationAfterPlay(nowhere)
        compose.assertAccessible()
        compose.onNodeWithText("Edit station").performClick()

        assertEquals(listOf(Destination.EditStation(nowhere.id)), navigator.calls)
    }

    @Test
    fun theMenuRemovesWithUndo() {
        showGrid()

        row(harbour).performMouseInput { rightClick() }
        compose.assertAccessible()
        compose.onNodeWithText("Remove from favourites").performClick()
        compose.assertRemoveQuestion("Harbour Jazz")
        compose.answerRemoveQuestion()

        assertEquals(listOf(rightToLeft, nowhere, longName), order())
        compose.onNodeWithText("Harbour Jazz removed from favourites").assertIsDisplayed()
        compose.onNodeWithText("Undo").performClick()
        assertEquals(listOf(harbour, rightToLeft, nowhere, longName), order())
    }

    @Test
    fun theMenuIsAScreenReaderActionInTheListAndTheGrid() {
        compose.showFavourites(graph)
        row(harbour).assert(longClickLabelled("Open menu"))
        row(harbour).performSemanticsAction(SemanticsActions.OnLongClick)
        compose.onNodeWithText("Reorder").assertIsDisplayed()
        compose.onNodeWithText("Edit station").assertIsDisplayed()
    }

    @Test
    fun rightClickOpensTheSameMenuInTheList() {
        compose.showFavourites(graph)

        row(harbour).performMouseInput { rightClick() }

        compose.onNodeWithText("Play").assertIsDisplayed()
        compose.onNodeWithText("Edit station").assertIsDisplayed()
        compose.onNodeWithText("Remove from favourites").assertIsDisplayed()
        compose.onNodeWithText("Reorder").assertIsDisplayed()
        assertEquals(emptyList<Command>(), graph.player.commands)
    }

    @Test
    fun theGridTilesOfferTheMenuToScreenReaders() {
        showGrid()
        row(nowhere).assert(longClickLabelled("Open menu"))
    }

    @Test
    fun reorderModeShowsHandlesAndDoneAndOffersMoveUpAndDown() {
        compose.showFavourites(graph)
        compose.onNodeWithTag(dragHandleTag(harbour.id)).assertDoesNotExist()
        assertEquals(emptyList<String>(), compose.customActionsOf(harbour))

        row(harbour).performTouchInput { longClick() }
        compose.onNodeWithText("Reorder").performClick()

        compose.onNodeWithText("Done").assertIsDisplayed()
        compose.onNodeWithTag(dragHandleTag(harbour.id)).assertIsDisplayed()
        assertEquals(listOf("Move down"), compose.customActionsOf(harbour))
        assertEquals(listOf("Move up", "Move down"), compose.customActionsOf(nowhere))
        assertEquals(listOf("Move up"), compose.customActionsOf(longName))
        compose.assertAccessible()

        compose.performCustomAction(nowhere, "Move up")
        assertEquals(listOf(harbour, nowhere, rightToLeft, longName), order())
        compose.performCustomAction(harbour, "Move down")
        assertEquals(listOf(nowhere, harbour, rightToLeft, longName), order())

        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithText("Done").assertDoesNotExist()
        compose.onNodeWithTag(dragHandleTag(harbour.id)).assertDoesNotExist()
        assertEquals(emptyList<String>(), compose.customActionsOf(harbour))
    }

    @Test
    fun reorderModeInTheGridShowsAHandleOnEachTile() {
        graph.settings.settings.value = Settings(favouritesView = FavouritesView.Grid)
        compose.showFavourites(graph)
        row(rightToLeft).performMouseInput { rightClick() }
        compose.onNodeWithText("Reorder").performClick()

        compose.onNodeWithTag(dragHandleTag(longName.id)).assertIsDisplayed()
        compose.performCustomAction(longName, "Move up")

        assertEquals(listOf(harbour, rightToLeft, longName, nowhere), order())
        compose.assertAccessible()
    }

    @Test
    fun movingUnderAnotherSortSwitchesToYourOrder() {
        graph.settings.settings.value = Settings(favouritesSort = FavouritesSort.Name)
        compose.showFavourites(graph)
        row(harbour).performTouchInput { longClick() }
        compose.onNodeWithText("Reorder").performClick()

        // By name: Harbour, Nowhere, The Northern..., the Arabic name. Move the last one up.
        compose.performCustomAction(rightToLeft, "Move up")

        assertEquals(FavouritesSort.YourOrder, graph.settings.settings.value.favouritesSort)
        compose.onNodeWithContentDescription("Sort: Your order").assertIsDisplayed()
        assertEquals(listOf(harbour, nowhere, rightToLeft, longName), order())
    }

    @Test
    fun draggingAHandleMovesTheFavouriteAndSavesTheDropOnce() {
        val moves = mutableListOf<Pair<String, Int>>()
        val counting = graph.countingMoves(moves)
        compose.showFavourites(graph, favourites = counting)
        startReordering(harbour)

        drag(harbour, to = nowhere)

        assertEquals(listOf(rightToLeft, nowhere, harbour, longName), order())
        assertEquals(listOf(harbour.id to 2), moves)
        row(harbour).assertIsDisplayed()
    }

    /** The whole row drags as its handle does: as soon as the finger moves, with no hold. */
    @Test
    fun draggingARowByItsBodyMovesItAtOnceAndSavesTheDropOnce() {
        val moves = mutableListOf<Pair<String, Int>>()
        compose.showFavourites(graph, favourites = graph.countingMoves(moves))
        startReordering(harbour)

        drag(harbour, to = nowhere, byBody = true)

        assertEquals(listOf(rightToLeft, nowhere, harbour, longName), order())
        assertEquals(listOf(harbour.id to 2), moves)
        assertEquals(emptyList<Command>(), graph.player.commands)
    }

    @Test
    fun draggingATileByItsBodyMovesItAtOnce() {
        val moves = mutableListOf<Pair<String, Int>>()
        graph.settings.settings.value = Settings(favouritesView = FavouritesView.Grid)
        compose.showFavourites(graph, favourites = graph.countingMoves(moves))
        startReordering(harbour)

        // Three across: the fourth tile is the first of the second row.
        drag(harbour, to = longName, byBody = true)

        assertEquals(listOf(rightToLeft, nowhere, longName, harbour), order())
        assertEquals(listOf(harbour.id to 3), moves)
    }

    /** A press held before the finger moves is still a drag once it moves. */
    @Test
    fun aHoldThenAMoveStillDragsTheRow() {
        val moves = mutableListOf<Pair<String, Int>>()
        compose.showFavourites(graph, favourites = graph.countingMoves(moves))
        startReordering(harbour)

        drag(harbour, to = nowhere, byBody = true, hold = true)

        assertEquals(listOf(rightToLeft, nowhere, harbour, longName), order())
        assertEquals(listOf(harbour.id to 2), moves)
    }

    /** A quick swipe on a row moves it, rather than scrolling the list. */
    @Test
    fun aQuickSwipeOnARowInReorderModeMovesItAndScrollsNothing() {
        val many = manyFavourites(60)
        graph.favourites.put(many)
        val moves = mutableListOf<Pair<String, Int>>()
        compose.showFavourites(graph, favourites = graph.countingMoves(moves))
        startReordering(many[0].station)
        val moved = many[3].station
        val start = bodyOf(moved)
        // One place: the swipe's moves come with no layout between them, and a drag moves the
        // favourite one place for each layout.
        val distance = row(many[2].station).middle() - row(moved).middle()

        compose.onRoot().performTouchInput {
            swipe(start, start + Offset(0f, distance), durationMillis = 200)
        }
        compose.waitForIdle()

        assertEquals(listOf(moved.id to 2), moves)
        assertEquals(moved, order()[2])
        row(many[0].station).assertIsDisplayed()
    }

    /** A swipe from beside a row, outside its rounded item, still scrolls the list. */
    @Test
    fun aSwipeFromBesideARowInReorderModeScrollsAndMovesNothing() {
        val many = manyFavourites(60)
        graph.favourites.put(many)
        val moves = mutableListOf<Pair<String, Int>>()
        compose.showFavourites(graph, favourites = graph.countingMoves(moves))
        startReordering(many[0].station)
        val start =
            with(compose.density) {
                Offset(
                    row(many[3].station).getBoundsInRoot().left.toPx() - 6.dp.toPx(),
                    row(many[3].station).middle(),
                )
            }

        swipeUp(start)

        assertScrolledAndMovedNothing(many, moves)
    }

    /** A swipe from the gap between two tiles still scrolls the grid. */
    @Test
    fun aSwipeFromBetweenTilesInReorderModeScrollsAndMovesNothing() {
        val many = manyFavourites(60)
        graph.favourites.put(many)
        graph.settings.settings.value = Settings(favouritesView = FavouritesView.Grid)
        val moves = mutableListOf<Pair<String, Int>>()
        compose.showFavourites(graph, favourites = graph.countingMoves(moves))
        startReordering(many[0].station)
        val first = row(many[0].station).getBoundsInRoot()
        val second = row(many[1].station).getBoundsInRoot()
        val start =
            with(compose.density) {
                Offset(((first.right + second.left) / 2).toPx(), row(many[0].station).middle())
            }

        swipeUp(start)

        assertScrolledAndMovedNothing(many, moves)
    }

    /** A swipe from below the last favourite still scrolls the grid, back up. */
    @Test
    fun aSwipeFromBelowTheLastTileInReorderModeScrollsAndMovesNothing() {
        val many = manyFavourites(60)
        graph.favourites.put(many)
        graph.settings.settings.value = Settings(favouritesView = FavouritesView.Grid)
        val moves = mutableListOf<Pair<String, Int>>()
        compose.showFavourites(graph, favourites = graph.countingMoves(moves))
        startReordering(many[0].station)
        compose.onNode(hasScrollAction()).performScrollToIndex(many.lastIndex)
        val last = many.last().station
        val start =
            with(compose.density) {
                Offset(
                    row(last).centre().x,
                    row(last).getBoundsInRoot().bottom.toPx() + 8.dp.toPx(),
                )
            }

        compose.onRoot().performTouchInput {
            swipe(start, start + Offset(0f, 300.dp.toPx()), durationMillis = 200)
        }
        compose.waitForIdle()

        assertEquals(emptyList<Pair<String, Int>>(), moves)
        assertEquals(many.map { it.station }, order())
        row(last).assertDoesNotExist()
    }

    @Test
    fun aTapInReorderModePlaysNothing() {
        compose.showFavourites(graph)
        startReordering(harbour)

        compose.onRoot().performTouchInput { click(bodyOf(nowhere)) }
        compose.waitForIdle()

        assertEquals(emptyList<Command>(), graph.player.commands)
        compose.onNodeWithText("Done").assertIsDisplayed()
    }

    /** Press and hold, let go without moving, opens no menu and moves nothing. */
    @Test
    fun pressAndHoldInReorderModeOpensNoMenu() {
        val moves = mutableListOf<Pair<String, Int>>()
        compose.showFavourites(graph, favourites = graph.countingMoves(moves))
        startReordering(harbour)

        compose.onRoot().performTouchInput { longClick(bodyOf(nowhere)) }
        compose.waitForIdle()

        compose.onNodeWithText("Select").assertDoesNotExist()
        compose.onNodeWithText("Reorder").assertDoesNotExist()
        assertEquals(emptyList<Pair<String, Int>>(), moves)
        assertEquals(listOf(harbour, rightToLeft, nowhere, longName), order())
    }

    @Test
    fun draggingUnderAnotherSortMakesTheOrderShownYourOrder() {
        graph.settings.settings.value = Settings(favouritesSort = FavouritesSort.Name)
        compose.showFavourites(graph)
        startReordering(harbour)

        // By name: Harbour, Nowhere, The Northern..., the Arabic name.
        drag(harbour, to = longName)

        assertEquals(FavouritesSort.YourOrder, graph.settings.settings.value.favouritesSort)
        assertEquals(listOf(nowhere, longName, harbour, rightToLeft), order())
    }

    @Test
    fun aFavouriteMovedByAnActionStaysOnScreen() {
        val many = manyFavourites(60)
        graph.favourites.put(many)
        compose.showFavourites(graph)
        val second = many[1].station
        startReordering(second)

        // Well past the last row on screen at first.
        repeat(20) { compose.performCustomAction(second, "Move down") }

        assertEquals(second, order()[21])
        row(second).assertIsDisplayed()
        compose.onNodeWithText(many[0].station.name).assertDoesNotExist()
    }

    @Test
    fun theArrowKeysMoveTheFavouriteWhoseHandleHasFocus() {
        compose.showFavourites(graph)
        startReordering(harbour)
        val handle = compose.onNodeWithTag(dragHandleTag(harbour.id))

        compose.useKeyboard()
        handle.requestFocus()
        handle.performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        assertEquals(listOf(rightToLeft, harbour, nowhere, longName), order())

        handle.performKeyInput { pressKey(Key.DirectionRight) }
        compose.waitForIdle()
        assertEquals(listOf(rightToLeft, nowhere, harbour, longName), order())

        handle.performKeyInput { pressKey(Key.DirectionUp) }
        compose.waitForIdle()
        assertEquals(listOf(rightToLeft, harbour, nowhere, longName), order())
    }

    @Test
    fun inTheGridUpAndDownMoveByARow() {
        graph.settings.settings.value = Settings(favouritesView = FavouritesView.Grid)
        compose.showFavourites(graph)
        startReordering(harbour)
        val handle = compose.onNodeWithTag(dragHandleTag(harbour.id))

        compose.useKeyboard()
        handle.requestFocus()
        handle.performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()

        // Three across: from the first place to the fourth.
        assertEquals(listOf(rightToLeft, nowhere, longName, harbour), order())
    }

    /** At 200% a 360 dp phone shows two across, not three, and a row is two places. */
    @Test
    @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 2f)
    fun upAndDownMoveByTheRowShownWhenLargeTextNarrowsTheGrid() {
        showGrid()
        assertAcross(2)
        startReordering(harbour)
        val handle = compose.onNodeWithTag(dragHandleTag(harbour.id))

        compose.useKeyboard()
        handle.requestFocus()
        handle.performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        assertEquals(listOf(rightToLeft, nowhere, harbour, longName), order())
        row(harbour)
            .assert(
                SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Place 3 of 4"),
            )

        handle.performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        // Down from the last row stays.
        assertEquals(listOf(rightToLeft, nowhere, harbour, longName), order())

        handle.performKeyInput { pressKey(Key.DirectionUp) }
        compose.waitForIdle()
        assertEquals(listOf(harbour, rightToLeft, nowhere, longName), order())
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun rightToLeftTheArrowKeysAreMirrored() {
        graph.settings.settings.value = Settings(favouritesView = FavouritesView.Grid)
        compose.showFavourites(graph)
        startReordering(harbour)
        val handle = compose.onNodeWithTag(dragHandleTag(harbour.id))

        compose.useKeyboard()
        handle.requestFocus()
        handle.performKeyInput { pressKey(Key.DirectionLeft) }
        compose.waitForIdle()

        assertEquals(listOf(rightToLeft, harbour, nowhere, longName), order())
    }

    @Test
    fun theSortButtonChoosesASort() {
        compose.showFavourites(graph)

        compose.onNodeWithContentDescription("Sort: Your order").performClick()
        compose.assertAccessible()
        compose.onNodeWithText("Name").performClick()

        assertEquals(FavouritesSort.Name, graph.settings.settings.value.favouritesSort)
        compose.onNodeWithContentDescription("Sort: Name").assertIsDisplayed()
        assertTrue(top(nowhere) < top(rightToLeft))
        assertTrue(top(harbour) < top(nowhere))
    }

    @Test
    fun eachSortCanBeChosen() {
        compose.showFavourites(graph)
        listOf(
                "Recently played" to FavouritesSort.RecentlyPlayed,
                "Recently added" to FavouritesSort.RecentlyAdded,
                "Your order" to FavouritesSort.YourOrder,
            )
            .forEach { (label, sort) ->
                compose.onNode(hasContentDescription("Sort:", substring = true)).performClick()
                compose.onAllNodesWithText(label).onLast().performClick()
                assertEquals(sort, graph.settings.settings.value.favouritesSort)
                compose.onNodeWithContentDescription("Sort: $label").assertIsDisplayed()
            }
    }

    @Test
    fun theViewSwitchSwitchesBetweenListAndGrid() {
        compose.showFavourites(graph)

        compose.onNodeWithContentDescription("Show as grid").performClick()

        assertEquals(FavouritesView.Grid, graph.settings.settings.value.favouritesView)
        compose.onNodeWithContentDescription("Show as list").assertIsDisplayed()
        compose
            .onNodeWithContentDescription("Remove Harbour Jazz from favourites")
            .assertDoesNotExist()

        compose.onNodeWithContentDescription("Show as list").performClick()
        assertEquals(FavouritesView.List, graph.settings.settings.value.favouritesView)
    }

    /** The list and the grid are each a lazy grid of their own: the one shown opens in place. */
    @Test
    fun theGridAndTheListOpenAtTheFavouriteShownFirst() {
        val many = manyFavourites(60)
        graph.favourites.put(many)
        compose.showFavourites(graph)
        compose.onNode(hasScrollAction()).performScrollToIndex(20)

        compose.onNodeWithContentDescription("Show as grid").performClick()
        compose.onNode(favourite(many[20].station)).assertIsDisplayed()
        compose.onNode(favourite(many[0].station)).assertDoesNotExist()

        compose.onNodeWithContentDescription("Show as list").performClick()
        compose.onNode(favourite(many[20].station)).assertIsDisplayed()
        compose.onNode(favourite(many[0].station)).assertDoesNotExist()
    }

    @Test
    fun theThreeDotButtonOpensTheAppMenu() {
        val menu = RecordedMenuActions()
        compose.showFavourites(graph, menu = menu.actions)

        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Settings").performClick()

        assertEquals(listOf("settings"), menu.calls)
    }

    private fun findStations() = compose.onNode(hasText("Find stations") and hasClickAction())

    /**
     * With favourites, Find stations is not shown, in the list, the grid or two columns, nor after
     * the last of them: the Stations tab is a tap away in the bar.
     */
    @Test
    @Config(qualifiers = "w620dp-h1000dp-xhdpi")
    fun findStationsIsNotShownWithFavourites() {
        val many = manyFavourites(60)
        graph.favourites.put(many)
        compose.showFavourites(graph, WindowLayout(WidthClass.Medium))
        compose.onNode(hasScrollAction()).performScrollToIndex(many.size - 1)
        compose.onNodeWithText(many.last().station.name).assertIsDisplayed()
        findStations().assertDoesNotExist()

        graph.favourites.put(SampleData.favourites)
        graph.settings.settings.value = Settings(favouritesView = FavouritesView.Grid)
        compose.waitForIdle()
        row(longName).assertIsDisplayed()
        findStations().assertDoesNotExist()
    }

    /** Find stations comes with the empty state as the last favourite goes. */
    @Test
    fun findStationsComesAsTheLastFavouriteGoes() {
        val chosen = mutableListOf<Tab>()
        graph.favourites.put(SampleData.favourites.take(1))
        compose.showFavourites(graph, selectTab = { chosen += it })
        findStations().assertDoesNotExist()

        graph.favourites.put(emptyList())
        compose.waitForIdle()
        findStations().assertIsDisplayed().performClick()

        assertEquals(listOf(Tab.Stations), chosen)
    }

    @Test
    fun aFailedRemoveSaysSo() {
        val failing =
            object : FavouriteRepository by graph.favourites {
                override suspend fun remove(stationId: String) = throw IOException()
            }
        compose.showFavourites(graph, favourites = failing)

        compose.onNodeWithContentDescription("Remove Harbour Jazz from favourites").performClick()
        compose.answerRemoveQuestion()

        compose.onNodeWithText("Could not make the change. Please try again.").assertIsDisplayed()
        row(harbour).assertIsDisplayed()
    }

    @Test
    fun aCompactGridHasThreeAcross() {
        showGrid(WindowLayout(WidthClass.Compact))
        assertAcross(3)
    }

    @Test
    @Config(qualifiers = "w620dp-h1000dp-xhdpi")
    fun aMediumGridHasFourAcross() {
        showGrid(WindowLayout(WidthClass.Medium))
        assertAcross(4)
        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "w800dp-h800dp-xhdpi")
    fun anExpandedGridHasFiveAcross() {
        graph.favourites.put(manyFavourites(6))
        showGrid(WindowLayout(WidthClass.Expanded))

        val tops = (1..6).map { compose.onNodeWithText("Station %04d".format(it)).top() }
        assertEquals(1, tops.take(5).distinct().size)
        assertTrue(tops[5] > tops[0])
        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "w620dp-h1000dp-xhdpi")
    fun fromMediumWidthTheListHasTwoColumns() {
        compose.showFavourites(graph, WindowLayout(WidthClass.Medium))

        assertEquals(top(harbour), top(rightToLeft))
        assertTrue(top(nowhere) > top(harbour))
        compose.assertAccessible()
    }

    @Test
    fun fiveThousandFavouritesComposeOnlyWhatIsOnScreenAndADropSavesOneMove() {
        val many = manyFavourites(5_000)
        graph.favourites.put(many)
        val moves = mutableListOf<Pair<String, Int>>()
        compose.showFavourites(graph, favourites = graph.countingMoves(moves))
        compose.onNodeWithText("5,000 stations").assertIsDisplayed()
        assertTrue(
            compose.onAllNodes(hasText("Station ", substring = true)).fetchSemanticsNodes().size <
                30,
        )

        startReordering(many[0].station)
        drag(many[0].station, to = many[2].station)

        assertEquals(listOf(many[0].station.id to 2), moves)
        assertEquals(
            listOf(many[1], many[2], many[0]).map { it.station },
            order().take(3),
        )
    }

    @Test
    fun holdingAFavouritePastTheBottomScrollsAndMovesItFurther() {
        val many = manyFavourites(60)
        graph.favourites.put(many)
        val moves = mutableListOf<Pair<String, Int>>()
        compose.showFavourites(graph, favourites = graph.countingMoves(moves))
        val first = many[0].station
        startReordering(first)
        val handle = compose.onNodeWithTag(dragHandleTag(first.id)).getBoundsInRoot()
        val bottom = compose.onRoot().getBoundsInRoot().bottom
        val (start, distance) =
            with(compose.density) {
                val x = ((handle.left + handle.right) / 2).toPx()
                val y = ((handle.top + handle.bottom) / 2).toPx()
                Offset(x, y) to (bottom.toPx() - 8.dp.toPx() - y)
            }

        compose.onRoot().performTouchInput { down(start) }
        repeat(8) {
            compose.onRoot().performTouchInput { moveBy(Offset(0f, distance / 8)) }
            compose.waitForIdle()
        }
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()

        // Held at the bottom, the list scrolled to its end, taking the favourite with it.
        assertEquals(listOf(first.id to many.lastIndex), moves)
        assertEquals(first, order().last())
    }

    private fun longClickLabelled(label: String) =
        SemanticsMatcher("long click labelled $label") {
            it.config.getOrNull(SemanticsActions.OnLongClick)?.label == label
        }

    /**
     * docs/features/favourites.md, actions: the Favourites tab tapped while the page shows takes
     * the list, or the grid, back to its top; another tab's does nothing here.
     */
    @Test fun theTabTappedAgainScrollsTheListToItsTop() = theTabTappedAgainScrollsToTheTop()

    @Test
    fun theTabTappedAgainScrollsTheGridToItsTop() {
        graph.settings.settings.value = Settings(favouritesView = FavouritesView.Grid)
        theTabTappedAgainScrollsToTheTop()
    }

    private fun theTabTappedAgainScrollsToTheTop() {
        val many = manyFavourites(60)
        graph.favourites.put(many)
        val reselections = MutableSharedFlow<Tab>(extraBufferCapacity = 1)
        compose.showFavourites(graph, reselections = reselections)
        compose.onNode(hasScrollAction()).performScrollToIndex(50)
        row(many[0].station).assertDoesNotExist()

        reselections.tryEmit(Tab.Stations)
        compose.waitForIdle()
        row(many[0].station).assertDoesNotExist()
        reselections.tryEmit(Tab.Favourites)
        compose.waitForIdle()

        row(many[0].station).assertIsDisplayed()
        compose.onNode(hasScrollAction()).assert(isScrolledToTheTop())
    }

    /** A selection and reorder mode stay as they are while the tab takes the list to its top. */
    @Test
    fun theTabTappedAgainKeepsASelectionAndReorderMode() {
        val many = manyFavourites(60)
        graph.favourites.put(many)
        val reselections = MutableSharedFlow<Tab>(extraBufferCapacity = 1)
        compose.showFavourites(graph, reselections = reselections)
        row(many[0].station).performTouchInput { longClick() }
        compose.onNodeWithText("Select").performClick()
        compose.onNode(hasScrollAction()).performScrollToIndex(50)

        reselections.tryEmit(Tab.Favourites)
        compose.waitForIdle()

        compose.onNode(hasScrollAction()).assert(isScrolledToTheTop())
        compose.onNodeWithContentDescription("Close selection").assertIsDisplayed()
        compose.onNodeWithText("1 selected").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close selection").performClick()

        startReordering(many[0].station)
        compose.onNode(hasScrollAction()).performScrollToIndex(50)
        reselections.tryEmit(Tab.Favourites)
        compose.waitForIdle()

        compose.onNode(hasScrollAction()).assert(isScrolledToTheTop())
        compose.onNodeWithText("Done").assertIsDisplayed()
    }

    private fun startReordering(station: Station) {
        row(station).performTouchInput { longClick() }
        compose.onNodeWithText("Reorder").performClick()
    }

    /**
     * Drags [station] by its handle, or [byBody] by its body, until its middle is over [to]'s, a
     * step at a time so the grid lays out each move, then drops it; with [hold], the press is held
     * past Android's long-press time-out before the finger moves.
     */
    private fun drag(
        station: Station,
        to: Station,
        byBody: Boolean = false,
        hold: Boolean = false,
    ) {
        val handle = compose.onNodeWithTag(dragHandleTag(station.id)).getBoundsInRoot()
        val distance =
            Offset(
                row(to).centre().x - row(station).centre().x,
                row(to).middle() - row(station).middle(),
            )
        val start =
            if (byBody) {
                bodyOf(station)
            } else {
                with(compose.density) {
                    Offset(
                        ((handle.left + handle.right) / 2).toPx(),
                        ((handle.top + handle.bottom) / 2).toPx(),
                    )
                }
            }
        val steps = 8
        compose.onRoot().performTouchInput { down(start) }
        if (hold) {
            compose.mainClock.advanceTimeBy(ViewConfiguration.getLongPressTimeout() + 100L)
        }
        repeat(steps) {
            compose.onRoot().performTouchInput { moveBy(distance / steps.toFloat()) }
            compose.waitForIdle()
        }
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()
    }

    /** Swipes up from [start] by 300 dp, as quickly as a fling. */
    private fun swipeUp(start: Offset) {
        compose.onRoot().performTouchInput {
            swipe(start, start - Offset(0f, 300.dp.toPx()), durationMillis = 200)
        }
        compose.waitForIdle()
    }

    /** The list or the grid of [many] scrolled away from its first, and nothing was moved. */
    private fun assertScrolledAndMovedNothing(
        many: List<Favourite>,
        moves: List<Pair<String, Int>>,
    ) {
        assertEquals(emptyList<Pair<String, Int>>(), moves)
        assertEquals(many.map { it.station }, order())
        row(many[0].station).assertDoesNotExist()
    }

    /**
     * A point on [station]'s row or tile away from its handle, which is at a row's end and over a
     * tile's top corner: across its middle, three quarters of the way down, in pixels.
     */
    private fun bodyOf(station: Station): Offset {
        val bounds = row(station).getBoundsInRoot()
        return with(compose.density) {
            Offset(
                ((bounds.left + bounds.right) / 2).toPx(),
                (bounds.top + (bounds.bottom - bounds.top) * 0.75f).toPx(),
            )
        }
    }

    private fun SemanticsNodeInteraction.centre(): Offset {
        val bounds = getBoundsInRoot()
        return with(compose.density) {
            Offset(
                ((bounds.left + bounds.right) / 2).toPx(),
                ((bounds.top + bounds.bottom) / 2).toPx(),
            )
        }
    }

    private fun SemanticsNodeInteraction.middle(): Float {
        val bounds = getBoundsInRoot()
        return with(compose.density) { ((bounds.top + bounds.bottom) / 2).toPx() }
    }

    private fun SemanticsNodeInteraction.top() = getBoundsInRoot().top

    private fun top(station: Station) = row(station).top()

    private fun assertAcross(columns: Int) {
        val stations = listOf(harbour, rightToLeft, nowhere, longName)
        val tops = stations.map(::top)
        assertEquals(1, tops.take(minOf(columns, 4)).distinct().size)
        if (columns < 4) assertTrue(tops[columns] > tops[0])
    }
}

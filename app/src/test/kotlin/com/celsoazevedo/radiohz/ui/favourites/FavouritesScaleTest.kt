package com.celsoazevedo.radiohz.ui.favourites

import android.content.res.Resources
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.StateRestorationTester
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
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.FavouriteRepository
import com.celsoazevedo.radiohz.data.model.Favourite
import com.celsoazevedo.radiohz.data.model.FavouritesSort
import com.celsoazevedo.radiohz.data.model.FavouritesView
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer.Command
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.answerRemoveQuestion
import com.celsoazevedo.radiohz.testing.useKeyboard
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The Favourites page with 5,000 favourites (docs/quality.md, performance), and what survives
 * leaving it and coming back.
 *
 * Recomposition is counted by favourite: each time a favourite's row or tile runs, it asks for its
 * "Open menu" label once, and nothing else on the page asks for that string, so the page is shown
 * over resources that count those requests. A favourite that is skipped asks for nothing.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class FavouritesScaleTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph()
    private val many = manyFavourites(5_000)
    private val snackbars = SnackbarHostState()

    /** How many favourites have run since it was last set to 0. */
    private var composed = 0

    /**
     * Shows the page through [rule], in [view], over resources that count each favourite that runs.
     * The graph's favourites are [many] unless the test put others; [favourites] stands in for
     * them, for a test that counts writes. With [freshModel] each composition gets a view model of
     * its own, as after the process was ended; otherwise the activity's is kept, as on rotation.
     */
    private fun show(
        view: FavouritesView = FavouritesView.List,
        rule: ComposeContentTestRule = compose,
        freshModel: Boolean = false,
        favourites: FavouriteRepository = graph.favourites,
    ) {
        if (graph.favourites.current.isEmpty()) graph.favourites.put(many)
        graph.settings.settings.value = Settings(favouritesView = view)
        rule.showComponents(
            SchemeStyle.Light,
            graph.logoStore,
            snackbars = snackbars,
            player = graph.player,
            favourites = favourites,
        ) {
            val base = LocalResources.current
            val counting = remember(base) { CountingResources(base) { composed++ } }
            CompositionLocalProvider(LocalResources provides counting) {
                ViewModels(fresh = freshModel) {
                    val model = viewModel {
                        FavouritesViewModel(favourites, graph.settings, graph.player)
                    }
                    FavouritesScreen(model, RecordingNavigator())
                }
            }
        }
        // The counter sees every favourite composed.
        assertTrue(composed >= onScreen())
    }

    /** Runs [action] and gives how many favourites ran meanwhile. */
    private fun recomposedBy(action: () -> Unit): Int {
        compose.waitForIdle()
        composed = 0
        action()
        compose.waitForIdle()
        return composed
    }

    private fun assertAtMost(bound: Int, recomposed: Int) {
        assertTrue("$recomposed favourites recomposed; at most $bound may", recomposed <= bound)
    }

    private fun row(station: Station) = compose.onNode(favourite(station))

    private fun order() = graph.favourites.current.map { it.station }

    /** The names of the favourites on screen, from the top of the page. */
    private fun namesOnScreen(): List<String> =
        compose
            .onAllNodes(hasClickAction() and hasText("Station ", substring = true))
            .fetchSemanticsNodes()
            .sortedBy { it.boundsInRoot.top }
            .map { node ->
                node.config[SemanticsProperties.Text].first { it.text.startsWith("Station ") }.text
            }

    private fun onScreen() = namesOnScreen().size

    private fun firstOnScreen() = namesOnScreen().first()

    private fun scrollTo(index: Int) {
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(index)
        compose.waitForIdle()
    }

    private fun play(station: Station) {
        graph.player.state.value = SampleData.playing.copy(item = PlayerItem.LiveStation(station))
    }

    private fun openMenu(station: Station) {
        row(station).performTouchInput { longClick() }
        compose.waitForIdle()
    }

    private fun startReordering(station: Station) {
        openMenu(station)
        compose.onNodeWithText("Reorder").performClick()
        compose.waitForIdle()
    }

    private fun pressOnHandle(station: Station, key: Key) {
        val handle = compose.onNodeWithTag(dragHandleTag(station.id))
        compose.useKeyboard()
        handle.requestFocus()
        compose.waitForIdle()
        handle.performKeyInput { pressKey(key) }
    }

    /** Where the middle of [station]'s handle is, in pixels. */
    private fun handleOf(station: Station): Offset {
        val handle = compose.onNodeWithTag(dragHandleTag(station.id)).getBoundsInRoot()
        return with(compose.density) {
            Offset(
                ((handle.left + handle.right) / 2).toPx(),
                ((handle.top + handle.bottom) / 2).toPx(),
            )
        }
    }

    /** How far apart the middles of [from]'s and [to]'s rows or tiles are, in pixels. */
    private fun distance(from: Station, to: Station): Offset {
        val a = row(from).getBoundsInRoot()
        val b = row(to).getBoundsInRoot()
        return with(compose.density) {
            Offset(
                ((b.left + b.right) / 2 - (a.left + a.right) / 2).toPx(),
                ((b.top + b.bottom) / 2 - (a.top + a.bottom) / 2).toPx(),
            )
        }
    }

    /**
     * Drags [station] by its handle onto [to], a step at a time, and drops it. Gives how many
     * favourites ran for each step, the last for the drop.
     */
    private fun dragCounting(station: Station, to: Station, steps: Int = 8): List<Int> {
        val start = handleOf(station)
        val step = distance(station, to) / steps.toFloat()
        compose.onRoot().performTouchInput { down(start) }
        val counts =
            List(steps) { recomposedBy { compose.onRoot().performTouchInput { moveBy(step) } } }
        return counts + recomposedBy { compose.onRoot().performTouchInput { up() } }
    }

    /** Removes [station] from favourites elsewhere, as the player's heart does. */
    private fun removeElsewhere(station: Station): Favourite {
        val removed = runBlocking { graph.favourites.remove(station.id) }
        compose.waitForIdle()
        return checkNotNull(removed)
    }

    @Test
    fun onlyTheFavouritesWhoseMarkerChangesRecomposeWhenThePlayingStationChanges() {
        show()
        assertEquals(1, recomposedBy { play(many[3].station) })
        assertEquals(2, recomposedBy { play(many[5].station) })
        row(many[5].station).assert(hasText("Playing now"))
    }

    @Test
    fun inTheGridOnlyTheTilesWhoseBadgeChangesRecomposeWhenThePlayingStationChanges() {
        show(FavouritesView.Grid)
        assertEquals(1, recomposedBy { play(many[3].station) })
        assertEquals(2, recomposedBy { play(many[5].station) })
    }

    @Test
    fun noFavouriteRecomposesWhenOnlyTheSnackbarChanges() {
        show()
        compose
            .onNodeWithContentDescription("Remove ${many[8].station.name} from favourites")
            .performClick()
        compose.answerRemoveQuestion()
        compose.onNodeWithText("${many[8].station.name} removed from favourites").assertExists()

        assertEquals(
            0,
            recomposedBy { compose.runOnUiThread { snackbars.currentSnackbarData?.dismiss() } },
        )
    }

    @Test
    fun aMoveByAnActionOrAKeyRecomposesOnlyTheFavouritesThatChangedPlace() {
        show()
        startReordering(many[1].station)

        // One place each: the favourite moved and the one it swapped with.
        assertAtMost(2, recomposedBy { compose.performCustomAction(many[2].station, "Move down") })
        assertAtMost(2, recomposedBy { pressOnHandle(many[2].station, Key.DirectionUp) })
        assertAtMost(2, recomposedBy { pressOnHandle(many[2].station, Key.DirectionDown) })
    }

    @Test
    fun inTheGridAMoveRecomposesOnlyTheTilesThatChangedPlace() {
        show(FavouritesView.Grid)
        startReordering(many[1].station)

        assertAtMost(2, recomposedBy { compose.performCustomAction(many[4].station, "Move down") })
        assertAtMost(2, recomposedBy { pressOnHandle(many[4].station, Key.DirectionLeft) })
        // Down one row of three: the tile moved and the three it passed.
        assertAtMost(4, recomposedBy { pressOnHandle(many[4].station, Key.DirectionDown) })
    }

    @Test
    fun aDragRecomposesOnlyTheFavouritesThatChangedPlace() {
        show()
        startReordering(many[1].station)

        // Onto the next row: one swap. A step recomposes at most the favourite picked up or the
        // two that swap; the drop, the favourite as it lands and the two whose saved places
        // arrive.
        val counts = dragCounting(many[4].station, to = many[5].station)

        assertEquals(many[4].station, order()[5])
        counts.dropLast(1).forEach { assertAtMost(2, it) }
        assertAtMost(3, counts.last())
    }

    @Test
    fun inTheGridADragRecomposesOnlyTheTilesThatChangedPlace() {
        show(FavouritesView.Grid)
        startReordering(many[1].station)

        // Onto the next tile in the same row: one swap.
        val counts = dragCounting(many[4].station, to = many[5].station)

        assertEquals(many[4].station, order()[5])
        counts.dropLast(1).forEach { assertAtMost(2, it) }
        assertAtMost(3, counts.last())
    }

    @Test
    fun scrollingToTheEndAndEachSortComposeOnlyWhatIsOnScreen() {
        // Your order starts at Station 1001; Station 5000 was added last; only 2500 was played.
        val added = many.map {
            it.copy(addedAt = SampleData.NOW.minus(Duration.ofMinutes(5_001L - it.position)))
        }
        graph.favourites.put(added.drop(1_000) + added.take(1_000))
        graph.favourites.markPlayed(many[2_499].station.id, SampleData.NOW)
        show()
        val screenful = onScreen()
        assertTrue(screenful < 30)
        assertEquals("Station 1001", firstOnScreen())

        // A jump composes at most the new screenful, without composing what lies between.
        assertAtMost(screenful, recomposedBy { scrollTo(4_999) })
        row(many[999].station).assertIsDisplayed()

        listOf(
                "Name" to "Station 0001",
                "Recently played" to "Station 2500",
                "Recently added" to "Station 5000",
                "Your order" to "Station 1001",
            )
            .forEach { (label, first) ->
                compose.onNode(hasContentDescription("Sort:", substring = true)).performClick()
                compose.onAllNodesWithText(label).onLast().performClick()
                compose.waitForIdle()
                assertTrue(onScreen() <= screenful)
                compose.onNodeWithText("5,000 stations").assertIsDisplayed()
                scrollTo(0)
                assertEquals(label, first, firstOnScreen())
            }
    }

    @Test
    fun theGridOfFiveThousandComposesOnlyWhatIsOnScreen() {
        show(FavouritesView.Grid)
        val screenful = onScreen()
        assertTrue(screenful < 40)
        compose.onNodeWithText("5,000 stations").assertIsDisplayed()

        assertAtMost(screenful, recomposedBy { scrollTo(4_999) })

        row(many.last().station).assertIsDisplayed()
        assertTrue(onScreen() <= screenful)
    }

    @Test
    fun removingThePlayingStationTakesItsMarkerAndUndoPutsItBackInItsPlace() {
        val playing = many[3].station
        play(playing)
        show()
        row(playing).assert(hasText("Playing now"))

        compose
            .onNodeWithContentDescription("Remove ${playing.name} from favourites")
            .performClick()
        compose.answerRemoveQuestion()

        compose.onAllNodesWithText("Playing now").assertCountEquals(0)
        compose.onNodeWithText("4,999 stations").assertIsDisplayed()
        assertFalse(playing in order())

        compose.onNodeWithText("Undo").performClick()

        assertEquals(playing, order()[3])
        row(playing).assert(hasText("Playing now"))
        compose.onAllNodesWithText("Playing now").assertCountEquals(1)
        compose.onNodeWithText("5,000 stations").assertIsDisplayed()
        // The page only changes favourites: the player is never told anything.
        assertEquals(emptyList<Command>(), graph.player.commands)
    }

    @Test
    fun removingTheLastFavouriteShowsTheEmptyState() {
        graph.favourites.put(many.take(1))
        show()

        compose
            .onNodeWithContentDescription("Remove ${many[0].station.name} from favourites")
            .performClick()
        compose.answerRemoveQuestion()

        compose.onNodeWithText("No favourites yet").assertIsDisplayed()
        compose.onNode(hasContentDescription("Sort:", substring = true)).assertDoesNotExist()
    }

    @Test
    fun theFirstAndLastOfFiveThousandOfferOnlyTheMoveThatExists() {
        show()
        startReordering(many[0].station)
        assertEquals(listOf("Move down"), compose.customActionsOf(many[0].station))

        scrollTo(4_999)
        val last = many[4_999].station
        assertEquals(listOf("Move up"), compose.customActionsOf(last))
        compose.performCustomAction(last, "Move up")

        assertEquals(last, order()[4_998])
        row(last).assertIsDisplayed()
        assertEquals(listOf("Move up"), compose.customActionsOf(many[4_998].station))

        scrollTo(0)
        compose.performCustomAction(many[0].station, "Move down")
        assertEquals(many[0].station, order()[1])
        assertEquals(listOf("Move down"), compose.customActionsOf(many[1].station))
    }

    @Test
    fun onRotationTheScrollPlaceTheMenusAndReorderModeAreKept() {
        val restoration = StateRestorationTester(compose)
        show(rule = restoring(restoration))
        scrollTo(2_500)
        val shown = namesOnScreen()
        openMenu(many[2_501].station)

        restoration.emulateSavedInstanceStateRestore()

        assertEquals(shown, namesOnScreen())
        // The menu is still open, and is the one for the same favourite.
        compose.onNodeWithText("Remove from favourites").performClick()
        compose.answerRemoveQuestion()
        compose.waitForIdle()
        assertFalse(many[2_501].station in order())

        startReordering(many[2_502].station)
        compose.onNode(hasContentDescription("Sort:", substring = true)).performClick()
        restoration.emulateSavedInstanceStateRestore()

        // Reorder mode is held by the view model, which a rotation keeps.
        compose.onNodeWithText("Done").assertIsDisplayed()
        compose.onNodeWithText("Recently added").performClick()
        assertEquals(FavouritesSort.RecentlyAdded, graph.settings.settings.value.favouritesSort)
    }

    @Test
    fun onRotationTheGridKeepsItsScrollPlace() {
        val restoration = StateRestorationTester(compose)
        show(FavouritesView.Grid, rule = restoring(restoration))
        scrollTo(4_000)
        val shown = namesOnScreen()

        restoration.emulateSavedInstanceStateRestore()

        assertEquals(shown, namesOnScreen())
    }

    @Test
    fun afterTheProcessEndsTheScrollPlaceAndTheMenuAreKept() {
        val restoration = StateRestorationTester(compose)
        show(rule = restoring(restoration), freshModel = true)
        scrollTo(2_500)
        val shown = namesOnScreen()
        openMenu(many[2_501].station)

        restoration.emulateSavedInstanceStateRestore()

        assertEquals(shown, namesOnScreen())
        compose.onNodeWithText("Remove from favourites").performClick()
        compose.answerRemoveQuestion()
        compose.waitForIdle()
        assertFalse(many[2_501].station in order())
    }

    @Test
    fun aFavouriteRemovedElsewhereWhileItsMenuIsOpenDoesNotReopenItLater() {
        show()
        val station = many[2].station
        openMenu(station)

        val removed = removeElsewhere(station)

        compose.onNodeWithText("Reorder").assertDoesNotExist()
        compose.onNodeWithText("4,999 stations").assertIsDisplayed()

        // Put back by another part of the app, it shows without its menu.
        runBlocking { graph.favourites.restore(removed) }
        compose.waitForIdle()
        row(station).assertIsDisplayed()
        compose.onNodeWithText("Reorder").assertDoesNotExist()
    }

    @Test
    fun aFavouriteRemovedElsewhereWhileDraggedLeavesTheOthersDraggable() {
        val moves = mutableListOf<Pair<String, Int>>()
        show(favourites = graph.countingMoves(moves))
        startReordering(many[0].station)
        val dragged = many[3].station
        val next = many[4].station
        val place = row(dragged).getBoundsInRoot().top
        val step = distance(dragged, to = next) / 8f
        compose.onRoot().performTouchInput { down(handleOf(dragged)) }
        repeat(8) {
            compose.onRoot().performTouchInput { moveBy(step) }
            compose.waitForIdle()
        }
        // Held over the next one, which has made way.
        assertEquals(place, row(next).getBoundsInRoot().top)

        removeElsewhere(dragged)
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()

        compose.onNodeWithText("4,999 stations").assertIsDisplayed()
        assertEquals(next, order()[3])
        dragCounting(many[5].station, to = many[6].station)
        assertEquals(many[5].station, order()[5])
        assertEquals(many[5].station.id to 5, moves.last())
    }

    @Test
    fun everyFavouriteReplacedAsByAnImportLeavesThePageWorking() {
        show()
        scrollTo(2_500)
        startReordering(many[2_501].station)
        openMenu(many[2_502].station)
        val imported =
            manyFavourites(3_000).map {
                it.copy(station = it.station.copy(id = it.station.id.replace("0a1b", "1a1b")))
            }

        graph.favourites.put(imported)
        compose.waitForIdle()

        compose.onNodeWithText("3,000 stations").assertIsDisplayed()
        compose.onNodeWithText("Reorder").assertDoesNotExist()
        compose.onNodeWithText("Done").assertIsDisplayed()
        scrollTo(0)
        compose.performCustomAction(imported[0].station, "Move down")
        assertEquals(imported[0].station, order()[1])
    }

    /** [compose], with its content set through [restoration], so it can be recreated. */
    private fun restoring(restoration: StateRestorationTester): ComposeContentTestRule =
        object : ComposeContentTestRule by compose {
            override fun setContent(composable: @Composable () -> Unit) =
                restoration.setContent(composable)
        }
}

/**
 * Gives [content] view models of its own, dropped with the composition, when [fresh]; otherwise
 * those of the activity.
 */
@Composable
private fun ViewModels(fresh: Boolean, content: @Composable () -> Unit) {
    if (!fresh) return content()
    val owner = remember {
        object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }
    }
    DisposableEffect(owner) { onDispose { owner.viewModelStore.clear() } }
    CompositionLocalProvider(LocalViewModelStoreOwner provides owner, content = content)
}

/** [base], counting with [onOpenMenuLabel] each request for a favourite's "Open menu" label. */
@Suppress("DEPRECATION") // The only way to stand in for the resources the page reads.
private class CountingResources(
    private val base: Resources,
    private val onOpenMenuLabel: () -> Unit,
) : Resources(base.assets, base.displayMetrics, base.configuration) {
    override fun getString(id: Int): String {
        if (id == R.string.open_menu) onOpenMenuLabel()
        return base.getString(id)
    }

    override fun getString(id: Int, vararg formatArgs: Any?): String =
        base.getString(id, *formatArgs)

    override fun getQuantityString(id: Int, quantity: Int): String =
        base.getQuantityString(id, quantity)

    override fun getQuantityString(id: Int, quantity: Int, vararg formatArgs: Any?): String =
        base.getQuantityString(id, quantity, *formatArgs)
}

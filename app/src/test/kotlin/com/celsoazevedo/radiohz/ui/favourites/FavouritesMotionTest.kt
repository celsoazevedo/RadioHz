package com.celsoazevedo.radiohz.ui.favourites

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Favourite
import com.celsoazevedo.radiohz.data.model.FavouritesSort
import com.celsoazevedo.radiohz.data.model.FavouritesView
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.testing.AFTER_MOVE_MILLIS
import com.celsoazevedo.radiohz.testing.AnimationsRemoved
import com.celsoazevedo.radiohz.testing.MotionRule
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.assertInstant
import com.celsoazevedo.radiohz.testing.assertMotion
import com.celsoazevedo.radiohz.testing.assertScrollsToTheTop
import com.celsoazevedo.radiohz.testing.isScrolledToTheTop
import com.celsoazevedo.radiohz.testing.useKeyboard
import com.celsoazevedo.radiohz.ui.components.PLAYING_ICON_TAG
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Tab
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Every change of state on the Favourites page keeps the motion rules (docs/design-system.md,
 * motion; docs/features/favourites.md, motion), each walked on the real screen with its view model
 * over the app graph's fakes: the list's states replacing one another; a favourite added from
 * another page, removed, and put back as Undo puts it; reorder mode starting and finishing; a
 * favourite moved by a screen reader's action, a key and a drag, the others making way, also across
 * rows, and its drop; the list and the grid replacing each other, and one order another; the
 * playing marker coming and going; and the list and the grid scrolling back to their top as the tab
 * is tapped again. In the list and the grid, and in the two columns of a wider window, as beside
 * the player pane. [FavouritesMotionTest] checks each with the motion check, and
 * [FavouritesMotionWithoutAnimationsTest] checks that each is instant with animations removed.
 *
 * Each change is emitted by the test through the fakes or made by the test's own input, so that no
 * walk waits on real time.
 */
abstract class FavouritesWalks {
    protected abstract val compose: ComposeContentTestRule

    /** Runs [change] and checks it against [rule]: with the motion check, or as instant. */
    protected abstract fun check(rule: MotionRule, change: () -> Unit)

    private val graph = TestAppGraph().withSampleData()

    private val harbour = SampleData.harbourJazz
    private val rightToLeft = SampleData.rightToLeft
    private val nowhere = SampleData.nowherePop
    private val longName = SampleData.longName

    /** A stored station that is not a favourite. */
    private val meadow = SampleData.meadowTalk

    /** The tabs tapped while their first page shows, as the frame sends them. */
    private val reselections = MutableSharedFlow<Tab>(extraBufferCapacity = 1)

    protected fun show(
        view: FavouritesView = FavouritesView.List,
        sort: FavouritesSort = FavouritesSort.YourOrder,
        layout: WindowLayout = WindowLayout(),
    ) {
        graph.settings.settings.value = Settings(favouritesView = view, favouritesSort = sort)
        compose.showFavourites(graph, layout, reselections = reselections)
        compose.waitForIdle()
    }

    /**
     * Checks [change], named [what] in a failure. The view model's state reaches the screen through
     * work the main thread runs between frames, which the test's stopped clock leaves until the
     * next frame has drawn; it runs here, with the change, so that the screen composes the change
     * on its first frame, as a phone does.
     */
    protected fun walk(what: String, rule: MotionRule, change: () -> Unit) {
        try {
            check(rule) {
                change()
                compose.waitForIdle()
            }
        } catch (failure: AssertionError) {
            throw AssertionError("$what: ${failure.message}", failure)
        }
    }

    // ---------------------------------------------------------------------------------------
    // The list's states.
    // ---------------------------------------------------------------------------------------

    @Test
    fun theListsStatesReplaceOneAnotherInPlace() {
        graph.favourites.reads.value = Reads.Hang
        show()

        // The indicator goes at once, and the favourites' group covers where it was: no replaced
        // area to compare, as for any loading indicator.
        walk("Loading to the favourites", MotionRule(FADE_THROUGH_MILLIS)) {
            graph.favourites.reads.value = Reads.Answer
        }
        walk("The favourites to an error", betweenStates()) {
            graph.favourites.reads.value = Reads.Fail
        }
        walk("Retry", betweenStates()) {
            graph.favourites.reads.value = Reads.Answer
            compose.onNodeWithText("Retry").performClick()
        }
    }

    /**
     * The first favourite, added on another page (as with the player's heart beside the page),
     * replaces the empty page in place, the last removed brings it back, and the favourite put
     * back, as Undo puts it, replaces it again.
     */
    @Test
    fun theFirstFavouriteAndTheLastReplaceTheEmptyPageInPlace() {
        graph.favourites.put(emptyList())
        show()

        walk("The first favourite added", betweenStates()) { add(meadow) }
        lateinit var removed: Favourite
        walk("The last favourite removed", betweenStates()) { removed = remove(meadow) }
        walk("Put back", betweenStates()) { restore(removed) }
    }

    @Test
    fun theGridsStatesReplaceOneAnotherInPlace() {
        graph.favourites.put(emptyList())
        show(FavouritesView.Grid)

        walk("The first favourite added", betweenStates()) { add(meadow) }
        walk("The last favourite removed", betweenStates()) { remove(meadow) }
    }

    // ---------------------------------------------------------------------------------------
    // Favourites coming and going.
    // ---------------------------------------------------------------------------------------

    /**
     * A favourite added on another page, as with the player's heart beside the page, comes in its
     * place at the end; one removed goes, the others moving up to its place, and comes back in it,
     * as Undo puts it, the others making way.
     */
    @Test
    fun aFavouriteComesAndGoesInTheList() {
        show()

        comesAndGoes()
    }

    @Test
    fun aFavouriteComesAndGoesInTheGrid() {
        show(FavouritesView.Grid)

        comesAndGoes()
    }

    /**
     * In two columns, as beside the player pane: those staying in their row slide along it, and
     * those going to another row are hidden while they move.
     */
    @Test
    @Config(qualifiers = WIDE)
    fun aFavouriteComesAndGoesInTwoColumns() {
        show(layout = WindowLayout(WidthClass.Expanded))

        comesAndGoes()
    }

    private fun comesAndGoes(rule: MotionRule = inTheList()) {
        walk("Added at the end", rule) { add(meadow) }
        lateinit var removed: Favourite
        walk("Removed", rule) { removed = remove(harbour) }
        walk("Put back", rule) { restore(removed) }
    }

    /** Recently added first: a favourite added comes at the top, the others moving down. */
    @Test
    fun aFavouriteAddedComesAtTheTopOfRecentlyAdded() {
        graph.favourites.put(manyFavourites(30))
        show(sort = FavouritesSort.RecentlyAdded)

        walk("Added at the top", inTheList()) { add(meadow) }
        compose.onNode(favourite(meadow)).assertExists()
    }

    // ---------------------------------------------------------------------------------------
    // Reorder mode.
    // ---------------------------------------------------------------------------------------

    /**
     * Reorder mode starting: Done opens its room beside the title, and each handle at the end of
     * its row, the row giving it room smoothly; finishing, they close again.
     */
    @Test
    fun reorderModeStartsAndFinishesSteadily() {
        show()

        reorderModeStartsAndFinishes()
    }

    /** In the grid, each handle comes over its tile's logo, moving nothing. */
    @Test
    fun reorderModeStartsAndFinishesSteadilyInTheGrid() {
        show(FavouritesView.Grid)

        reorderModeStartsAndFinishes()
    }

    @Test
    @Config(qualifiers = WIDE)
    fun reorderModeStartsAndFinishesSteadilyInTwoColumns() {
        show(layout = WindowLayout(WidthClass.Expanded))

        reorderModeStartsAndFinishes()
    }

    private fun reorderModeStartsAndFinishes() {
        openMenu(harbour)
        // The title gives Done its room, its text staying where it is.
        val rule = MotionRule(limits.room, mayMove = hasScrollAction() or isHeading())
        walk("Reorder", rule) { compose.onNodeWithText("Reorder").performClick() }
        walk("Done", rule) { compose.onNodeWithText("Done").performClick() }
    }

    /**
     * The Favourites tab tapped while the page shows: the list, or the grid, scrolls back to its
     * top, from near it and from far down, where it first jumps to a screen from the top; nothing
     * outside it moves (docs/features/favourites.md, motion).
     */
    @Test
    fun theTabTappedAgainScrollsTheListToItsTop() {
        graph.favourites.put(manyFavourites(60))
        show()

        scrollsToTheTop()
    }

    @Test
    fun theTabTappedAgainScrollsTheGridToItsTop() {
        graph.favourites.put(manyFavourites(60))
        show(FavouritesView.Grid)

        scrollsToTheTop()
    }

    private fun scrollsToTheTop() {
        for ((what, index) in listOf("Near the top" to 4, "Far down" to 50)) {
            compose.onNode(hasScrollAction()).performScrollToIndex(index)
            compose.waitForIdle()
            try {
                checkScrollToTop(hasScrollAction(), limits.top) {
                    reselections.tryEmit(Tab.Favourites)
                }
            } catch (failure: AssertionError) {
                throw AssertionError("$what, the tab tapped again: ${failure.message}", failure)
            }
            compose.onNode(hasScrollAction()).assert(isScrolledToTheTop())
        }
    }

    /**
     * Checks [change], which takes [list] back to its top, frame by frame, as the motion check
     * cannot ([assertScrollsToTheTop]).
     */
    protected open fun checkScrollToTop(
        list: SemanticsMatcher,
        limitMillis: Long,
        change: () -> Unit,
    ) = compose.assertScrollsToTheTop(list, limitMillis, change)

    /**
     * Selecting starting from the menu's Select, a station ticked and unticked, and Close: the
     * selection bar and the title replace each other in place, in the room of both, and each heart
     * or tile's tick cross-fades in its place, moving nothing (docs/features/favourites.md,
     * motion).
     */
    @Test
    fun selectingStartsAndEndsInPlace() {
        show()

        selectingStartsAndEnds()
    }

    @Test
    fun selectingStartsAndEndsInPlaceInTheGrid() {
        show(FavouritesView.Grid)

        selectingStartsAndEnds()
    }

    private fun selectingStartsAndEnds() {
        openMenu(harbour)
        val rule = MotionRule(FADE_THROUGH_MILLIS)
        walk("Select", rule) { compose.onNodeWithText("Select").performClick() }
        walk("Another ticked", rule) { compose.onNode(favourite(nowhere)).performClick() }
        walk("Unticked", rule) { compose.onNode(favourite(nowhere)).performClick() }
        walk("Close", rule) {
            compose
                .onNode(hasContentDescription("Close selection") and hasClickAction())
                .performClick()
        }
    }

    /**
     * Move up and Move down, as a screen reader offers them: the favourite moved is hidden while it
     * moves and fades in at its new place, the one it passes moving steadily into its room.
     */
    @Test
    fun aMoveByAnActionShowsTheFavouriteOnlyAtItsNewPlace() {
        show()
        startReordering(harbour)

        walk("Move down", inTheList()) { compose.performCustomAction(harbour, "Move down") }
        walk("Move up", inTheList()) { compose.performCustomAction(harbour, "Move up") }
    }

    @Test
    fun aMoveByAnActionShowsTheFavouriteOnlyAtItsNewPlaceInTheGrid() {
        show(FavouritesView.Grid)
        startReordering(harbour)

        walk("Move down", inTheList()) { compose.performCustomAction(harbour, "Move down") }
        walk("Move up", inTheList()) { compose.performCustomAction(harbour, "Move up") }
    }

    /** The top favourite moved down a long list: the list stays where it is, at its top. */
    @Test
    fun movingTheTopFavouriteKeepsTheListStill() {
        val many = manyFavourites(30)
        graph.favourites.put(many)
        show()
        val first = many[0].station
        startReordering(first)

        walk("Move down", inTheList()) { compose.performCustomAction(first, "Move down") }
        compose.onNode(favourite(many[1].station)).assertIsDisplayed()
    }

    /**
     * In two columns, a move to another row: the favourite moved and the one that wraps to the row
     * it left are hidden while they move, and fade in at their new places.
     */
    @Test
    @Config(qualifiers = WIDE)
    fun aMoveByAnActionToAnotherRowInTwoColumns() {
        show(layout = WindowLayout(WidthClass.Expanded))
        startReordering(rightToLeft)

        walk("Move down", inTheList()) { compose.performCustomAction(rightToLeft, "Move down") }
        walk("Move up", inTheList()) { compose.performCustomAction(rightToLeft, "Move up") }
    }

    /**
     * The arrow keys in the grid: down a row, the favourite and the one that wraps to the row it
     * left hidden while they move, the others moving along their row; left, as an action moves it.
     */
    @Test
    fun aMoveByAKeyShowsTheFavouriteOnlyAtItsNewPlace() {
        show(FavouritesView.Grid)
        startReordering(harbour)
        val handle = compose.onNodeWithTag(dragHandleTag(harbour.id))
        compose.useKeyboard()
        handle.requestFocus()

        // A key moves its favourite as it goes down; pressing it whole would run the clock on.
        walk("Down a row", inTheList()) { handle.performKeyInput { keyDown(Key.DirectionDown) } }
        handle.performKeyInput { keyUp(Key.DirectionDown) }
        walk("Left", inTheList()) { handle.performKeyInput { keyDown(Key.DirectionLeft) } }
        handle.performKeyInput { keyUp(Key.DirectionLeft) }
    }

    /**
     * A favourite dragged past another: the other makes way, moving steadily to the dragged one's
     * place, while the dragged one follows the finger. The other slides under the dragged one's
     * surface, which hides it, so that no text is drawn over another.
     */
    @Test
    fun aDraggedFavouritesNeighbourMakesWay() {
        show()
        startReordering(harbour)
        dragToTheEdgeOf(rightToLeft)

        walk("Passing the next", inTheList()) { dragBy(2.dp) }
        compose.onRoot().performTouchInput { up() }
    }

    /** The dropped favourite settles steadily in its place from where the finger left it. */
    @Test
    fun theDroppedFavouriteSettlesInItsPlace() {
        show()
        startReordering(harbour)
        dragToTheEdgeOf(rightToLeft)
        dragBy(2.dp)
        compose.waitForIdle()

        walk("The drop", dropped(limits.drop)) { compose.onRoot().performTouchInput { up() } }
    }

    /**
     * In the grid, a favourite dragged down onto the tile below it: those in its row slide along it
     * to make way, and the one that wraps up to the row it left is hidden while it moves; no text
     * is drawn over another.
     */
    @Test
    fun aDraggedFavouritesNeighboursMakeWayAcrossRowsInTheGrid() {
        show(FavouritesView.Grid)

        dragAcrossRows()
    }

    /** In the grid, the favourite dropped on another row settles steadily in its place. */
    @Test
    fun theDroppedFavouriteSettlesInItsPlaceInTheGrid() {
        show(FavouritesView.Grid)

        // A tile's height from the finger to its place, more than a row's.
        dropAcrossRows(limits.tileDrop)
    }

    /**
     * The same in two columns of rows, as beside the player pane: the row that makes way along its
     * row slides under the dragged favourite's surface, which hides it.
     */
    @Test
    @Config(qualifiers = WIDE)
    fun aDraggedFavouritesNeighboursMakeWayAcrossRowsInTwoColumns() {
        show(layout = WindowLayout(WidthClass.Expanded))

        dragAcrossRows()
    }

    @Test
    @Config(qualifiers = WIDE)
    fun theDroppedFavouriteSettlesInItsPlaceInTwoColumns() {
        show(layout = WindowLayout(WidthClass.Expanded))

        dropAcrossRows(limits.drop)
    }

    private fun dragAcrossRows(rule: MotionRule = inTheList()) {
        startReordering(harbour)
        val below = under(harbour)
        val place = compose.onNode(favourite(below)).getBoundsInRoot()
        dragToTheEdgeOf(below)

        walk("Passing the one below", rule) { dragBy(2.dp) }
        assertNotEquals(
            "Nothing made way",
            place,
            compose.onNode(favourite(below)).getBoundsInRoot(),
        )
        compose.onRoot().performTouchInput { up() }
    }

    private fun dropAcrossRows(limitMillis: Long) {
        startReordering(harbour)
        val start = compose.onNode(favourite(harbour)).getBoundsInRoot()
        dragToTheEdgeOf(under(harbour))
        dragBy(2.dp)
        compose.waitForIdle()

        walk("The drop", dropped(limitMillis)) { compose.onRoot().performTouchInput { up() } }
        // In the row below, in its column.
        val dropped = compose.onNode(favourite(harbour)).getBoundsInRoot()
        assertEquals("Dropped in another column", start.left, dropped.left)
        assertTrue("Dropped in the same row", dropped.top >= start.bottom)
    }

    // ---------------------------------------------------------------------------------------
    // The view and the sort.
    // ---------------------------------------------------------------------------------------

    @Test
    fun theListAndTheGridReplaceEachOtherInPlace() {
        show()

        // Set as the switch sets it, without the switch's ripple, which is still fading after.
        walk("To the grid", betweenViews()) { showAs(FavouritesView.Grid) }
        walk("To the list", betweenViews()) { showAs(FavouritesView.List) }
    }

    /**
     * Another sort: the favourites in the new order replace those in the old in place, by
     * fade-through, as the list and the grid replace each other; at the top of the list, the list
     * shows the top of the new order.
     */
    @Test
    fun anotherSortReplacesTheFavouritesInPlace() {
        val many = manyFavourites(30)
        graph.favourites.put(many.reversed())
        show()

        walk("By name", betweenOrders()) { sortBy(FavouritesSort.Name) }
        compose.onNode(favourite(many.first().station)).assertIsDisplayed()
        walk("Your order", betweenOrders()) { sortBy(FavouritesSort.YourOrder) }
        compose.onNode(favourite(many.last().station)).assertExists()
    }

    // ---------------------------------------------------------------------------------------
    // The playing marker.
    // ---------------------------------------------------------------------------------------

    @Test
    fun thePlayingMarkerComesAndGoesInPlaceInTheList() {
        show()
        // Harbour Jazz's row keeps its height as its second line and "Playing now" replace each
        // other.
        val inHarbour = playingMarker().copy(replacedArea = rowOf(harbour))

        walk("Playing", inHarbour) { play(harbour) }
        walk("Another station", inHarbour) { play(longName) }
        // The long name's row: at large text it changes its height, so it cannot be compared.
        walk("Paused", playingMarker()) {
            graph.player.state.value = graph.player.state.value.copy(status = PlayerStatus.Paused)
        }
    }

    /**
     * In two columns, where a second line may take two lines: "Playing now" takes one, and the
     * favourites below move steadily with the row's height.
     */
    @Test
    @Config(qualifiers = WIDE)
    fun thePlayingMarkerComesAndGoesInPlaceInTwoColumns() {
        show(layout = WindowLayout(WidthClass.Expanded))

        // The row changes its height: no node holds the lines replaced and keeps its size.
        walk("Playing", playingMarker()) { play(longName) }
        walk("Paused", playingMarker()) {
            graph.player.state.value = graph.player.state.value.copy(status = PlayerStatus.Paused)
        }
    }

    @Test
    fun thePlayingMarkerComesAndGoesInPlaceInTheGrid() {
        show(FavouritesView.Grid)

        walk("Playing", playingMarker()) { play(harbour) }
        walk("Another station", playingMarker()) { play(nowhere) }
        walk("Paused", playingMarker()) {
            graph.player.state.value = graph.player.state.value.copy(status = PlayerStatus.Paused)
        }
    }

    // ---------------------------------------------------------------------------------------

    /** A change between the list's states, which must never show both at once. */
    private fun betweenStates() = MotionRule(FADE_THROUGH_MILLIS, replacedArea = page)

    /** The list and the grid replacing each other, which must never show both at once. */
    private fun betweenViews() = MotionRule(FADE_THROUGH_MILLIS, replacedArea = page)

    /**
     * One order of the favourites replacing another, which must never show both at once; the sort
     * button's name above them changes at once.
     */
    private fun betweenOrders() =
        MotionRule(FADE_THROUGH_MILLIS, replacedArea = hasTestTag(FAVOURITES_SHOWN))

    /**
     * A change that moves favourites in the list: what is in the list may move, steadily; but a
     * node in the same place before and after keeps that place on every frame. What comes, and a
     * favourite hidden while it moves, fade in once the others have moved.
     */
    protected fun inTheList() = MotionRule(AFTER_MOVE_MILLIS, mayMove = hasScrollAction())

    /** The dropped favourite settling into its place, which only moves. */
    private fun dropped(limitMillis: Long) = MotionRule(limitMillis, mayMove = hasScrollAction())

    /**
     * The playing marker replacing a row's second line by fade-through, or a tile's badge coming,
     * the favourites below moving with a row's change of height. The playing icon moves by itself
     * while the station's sound plays.
     */
    private fun playingMarker() =
        MotionRule(
            FADE_THROUGH_MILLIS,
            mayMove = hasScrollAction(),
            movesByItself = hasTestTag(PLAYING_ICON_TAG),
        )

    private val page = hasTestTag(Destination.Favourites.toString())

    /** [station]'s row or tile, with all it holds, as the check finds nodes. */
    private fun rowOf(station: Station) =
        hasClickAction() and hasAnyDescendant(hasText(station.name))

    private fun add(station: Station) = runBlocking { graph.favourites.add(station.id) }

    /** Removes [station], as another page does, and gives it as Undo would put it back. */
    private fun remove(station: Station): Favourite =
        checkNotNull(runBlocking { graph.favourites.remove(station.id) })

    private fun restore(favourite: Favourite) = runBlocking { graph.favourites.restore(favourite) }

    private fun showAs(view: FavouritesView) {
        graph.settings.settings.value = graph.settings.settings.value.copy(favouritesView = view)
    }

    private fun sortBy(sort: FavouritesSort) {
        graph.settings.settings.value = graph.settings.settings.value.copy(favouritesSort = sort)
    }

    private fun play(station: Station) {
        graph.player.state.value = SampleData.playing.copy(item = PlayerItem.LiveStation(station))
    }

    private fun openMenu(station: Station) {
        compose.onNode(favourite(station)).performTouchInput { longClick() }
        compose.waitForIdle()
    }

    private fun startReordering(station: Station) {
        openMenu(station)
        compose.onNodeWithText("Reorder").performClick()
        compose.waitForIdle()
    }

    /**
     * Picks Harbour Jazz up by its handle and drags it until its middle is a dp short of [next]'s
     * upper edge, where it would pass it.
     */
    private fun dragToTheEdgeOf(next: Station) {
        val handle = compose.onNodeWithTag(dragHandleTag(harbour.id)).getBoundsInRoot()
        val start =
            with(compose.density) {
                Offset(
                    ((handle.left + handle.right) / 2).toPx(),
                    ((handle.top + handle.bottom) / 2).toPx(),
                )
            }
        compose.onRoot().performTouchInput { down(start) }
        // Past the touch slop, so that the drag has started.
        dragBy(24.dp)
        compose.waitForIdle()
        val onePx = with(compose.density) { 1.dp.toPx() }
        compose.onRoot().performTouchInput {
            moveBy(Offset(0f, top(next) - middle(harbour) - onePx))
        }
        compose.waitForIdle()
    }

    private fun dragBy(distance: Dp) {
        val pixels = with(compose.density) { distance.toPx() }
        compose.onRoot().performTouchInput { moveBy(Offset(0f, pixels)) }
    }

    /** The favourite in the row under [station]'s, in its column. */
    private fun under(station: Station): Station {
        val bounds = compose.onNode(favourite(station)).getBoundsInRoot()
        return SampleData.favourites
            .map { it.station to compose.onNode(favourite(it.station)).getBoundsInRoot() }
            .filter { (_, other) -> other.left == bounds.left && other.top >= bounds.bottom }
            .minBy { (_, other) -> other.top }
            .first
    }

    private fun middle(station: Station): Float {
        val bounds = compose.onNode(favourite(station)).getBoundsInRoot()
        return with(compose.density) { ((bounds.top + bounds.bottom) / 2).toPx() }
    }

    private fun top(station: Station): Float =
        with(compose.density) { compose.onNode(favourite(station)).getBoundsInRoot().top.toPx() }

    /**
     * The limits of the changes that move by a distance in pixels, which differ with the density
     * and the text size: each the smallest, on the test clock's 16 ms frames, by which the change
     * has ended at the class's density and text size; the check adds the frames before an animation
     * starts.
     */
    protected open val limits = Limits(room = 300, drop = 400, tileDrop = 464, top = 208)

    /**
     * @property room Done and the handles opening their room, and closing it at the fast spatial
     *   spring.
     * @property drop The favourite dropped settling into its place at the default spatial spring.
     * @property tileDrop The same in the grid, where it settles from further.
     * @property top The list or the grid scrolling back to its top at the default spatial spring.
     */
    protected data class Limits(val room: Long, val drop: Long, val tileDrop: Long, val top: Long)

    protected companion object {
        /** Material's fade-through, the same at every density. */
        const val FADE_THROUGH_MILLIS = 300L

        /**
         * A window two columns of rows wide, as an expanded one with the player pane beside, at the
         * class's density and text size.
         */
        const val WIDE = "+w840dp"
    }
}

/** The walks with the motion check. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
open class FavouritesMotionTest : FavouritesWalks() {
    private val rule = createAndroidComposeRule<ComponentActivity>()

    override val compose: ComposeContentTestRule = rule

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(rule)

    override fun check(rule: MotionRule, change: () -> Unit) = compose.assertMotion(rule, change)

    /**
     * A favourite removed by its heart, once Remove answers the question, and put back by Undo in
     * the snackbar, moves the others as one removed on another page does. Only with the motion
     * check: the snackbar, Material's own, comes a few frames after the removal, through its host's
     * state, whatever the animations. The question, Material's dialog, is a window of its own,
     * which the check of the page's content leaves out.
     */
    @Test
    fun aFavouriteRemovedByItsHeartAndPutBackByUndo() {
        show()
        compose
            .onNodeWithContentDescription("Remove ${SampleData.harbourJazz.name} from favourites")
            .performClick()
        compose.waitForIdle()

        walk("Removed", inTheList()) {
            compose
                .onNode(hasText("Remove") and hasClickAction() and hasAnyAncestor(isDialog()))
                .performClick()
        }
        walk("Undo", inTheList()) { compose.onNodeWithText("Undo").performClick() }
    }
}

/**
 * The same walks with Android's Remove animations setting on (docs/quality.md): each change is
 * instant, pixels too where the page's content is replaced.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class FavouritesMotionWithoutAnimationsTest : FavouritesWalks() {
    private val rule =
        createAndroidComposeRule<ComponentActivity>(
            ComposeUiTestConfig(effectContext = AnimationsRemoved),
        )

    override val compose: ComposeContentTestRule = rule

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(rule)

    override fun check(rule: MotionRule, change: () -> Unit) =
        compose.assertInstant(rule.replacedArea, change)

    override fun checkScrollToTop(list: SemanticsMatcher, limitMillis: Long, change: () -> Unit) =
        compose.assertInstant(change = change)
}

/**
 * The walks with the motion check at 420 dpi, a density of 2.625, where sizes in dp round to the
 * pixel unlike at xhdpi.
 */
@Config(qualifiers = "en-rGB-w411dp-h891dp-420dpi")
class FavouritesMotionAt420DpiTest : FavouritesMotionTest() {
    override val limits = Limits(room = 316, drop = 400, tileDrop = 464, top = 208)
}

/** The walks with the motion check with text at 200%, where names and lines take more room. */
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi", fontScale = 2f)
class FavouritesMotionAtLargeTextTest : FavouritesMotionTest() {
    // A row in two columns is as tall as a row can be, so at 200% the row dropped across rows
    // travels further, as a tile does, and settles as late.
    override val limits = Limits(room = 316, drop = 464, tileDrop = 464, top = 208)
}

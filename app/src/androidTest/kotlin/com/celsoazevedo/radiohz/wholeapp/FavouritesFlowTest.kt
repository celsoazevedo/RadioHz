package com.celsoazevedo.radiohz.wholeapp

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.db.FavouriteEntity
import com.celsoazevedo.radiohz.data.db.StationEntity
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.station
import com.celsoazevedo.radiohz.testing.WholeApp
import com.celsoazevedo.radiohz.testing.backLeavesTheApp
import com.celsoazevedo.radiohz.testing.closeNowPlaying
import com.celsoazevedo.radiohz.testing.onPage
import com.celsoazevedo.radiohz.testing.openNowPlaying
import com.celsoazevedo.radiohz.testing.openPopularWorldwide
import com.celsoazevedo.radiohz.testing.playerButton
import com.celsoazevedo.radiohz.testing.playerShowing
import com.celsoazevedo.radiohz.testing.showsPage
import com.celsoazevedo.radiohz.testing.showsStations
import com.celsoazevedo.radiohz.testing.string
import com.celsoazevedo.radiohz.testing.tapTab
import com.celsoazevedo.radiohz.testing.waitForNoNode
import com.celsoazevedo.radiohz.testing.waitForNode
import com.celsoazevedo.radiohz.ui.navigation.Destination
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Favourites through the real screens (docs/features/favourites.md): adding with the hearts on the
 * Stations page and in Now playing, reordering, the four sorts, the grid, removing with Undo, and
 * playing a favourite, which the page marks while the user expects sound from it.
 */
@RunWith(AndroidJUnit4::class)
class FavouritesFlowTest {
    @get:Rule(order = 0) val app = WholeApp()

    @get:Rule(order = 1) val compose = app.composeRule()

    private val alpha = "Alpha FM"
    private val bravo = "Bravo FM"
    private val charlie = "Charlie FM"
    private val delta = "Delta FM"

    /**
     * The heart on a station row adds the station at once, with "<Station> added to favourites",
     * and the heart shows filled wherever the station shows: its row, Now playing and Favourites
     * (favourites.md, adding and removing; stations.md, station row; player.md, what it shows).
     */
    @Test
    fun aStationRowsHeartAddsItAndItsHeartShowsFilledEverywhere() {
        val world = app.directory.station(app.directory.popularWorldwide(), 1)
        app.openApp()
        showsPage(Destination.Stations)
        compose.openPopularWorldwide(app)
        val list = Destination.StationList(ListKey.PopularWorldwide)
        showsPage(list)
        val add = hasContentDescription(app.string(R.string.add_station_to_favourites, world.name))
        compose.waitForNode(onPage(list) and add)

        compose.onNode(onPage(list) and add).performClick()

        val remove =
            hasContentDescription(app.string(R.string.remove_station_from_favourites, world.name))
        compose.waitForNode(onPage(list) and remove)
        compose.waitForNode(hasText(app.string(R.string.favourite_added, world.name)))
        app.waitFor("the favourite stored") { favouritesInYourOrder() == listOf(world.name) }

        compose.onNode(onPage(list) and hasClickAction() and hasText(world.name)).performClick()
        compose.openNowPlaying(app, world.name)
        compose.waitForNode(
            onPage(Destination.NowPlaying) and
                hasContentDescription(app.string(R.string.remove_from_favourites)),
        )
        compose.closeNowPlaying(app)
        showsPage(list)

        compose.tapTab(app, R.string.tab_favourites)
        showsPage(Destination.Favourites)
        compose.waitForNode(onFavourites and remove)
    }

    /**
     * The heart in Now playing adds the playing station at once, with "<Station> added to
     * favourites", and it shows in Favourites with a filled heart (player.md, actions).
     */
    @Test
    fun nowPlayingsHeartAddsThePlayingStation() {
        val station = app.givenStation(1, alpha)
        app.openApp()
        showsPage(Destination.Stations)
        app.play(station)
        compose.openNowPlaying(app, alpha)
        val add =
            onPage(Destination.NowPlaying) and
                hasContentDescription(app.string(R.string.add_to_favourites))
        compose.waitForNode(add)

        compose.onNode(add).performClick()

        compose.waitForNode(
            onPage(Destination.NowPlaying) and
                hasContentDescription(app.string(R.string.remove_from_favourites)),
        )
        compose.waitForNode(hasText(app.string(R.string.favourite_added, alpha)))
        app.waitFor("the favourite stored") { favouritesInYourOrder() == listOf(alpha) }
        compose.closeNowPlaying(app)
        compose.tapTab(app, R.string.tab_favourites)
        showsPage(Destination.Favourites)
        compose.waitForNode(favourite(alpha))
        compose.waitForNode(onFavourites and heartOf(alpha))
    }

    /**
     * Menu › Reorder, then Move up and Move down, the screen reader's actions, each saved at once;
     * Done finishes, and so does Back, which leaves the page open (favourites.md, reorder mode).
     */
    @Test
    fun reorderWithMoveUpAndMoveDownThenDoneOrBack() {
        givenFavourites(alpha, bravo, charlie)
        openFavourites()
        assertShownOrder(alpha, bravo, charlie)
        val done = hasText(app.string(R.string.favourites_done)) and hasClickAction()
        compose.onNode(done).assertDoesNotExist()

        openMenuOf(bravo)
        compose.onNode(menuItem(R.string.favourites_reorder)).performClick()
        compose.waitForNode(done)
        performAction(bravo, moveUp)
        assertShownOrder(bravo, alpha, charlie)
        app.waitFor("the move saved") {
            favouritesInYourOrder() == listOf(bravo, alpha, charlie)
        }
        performAction(alpha, moveDown)
        assertShownOrder(bravo, charlie, alpha)
        app.waitFor("the move saved") {
            favouritesInYourOrder() == listOf(bravo, charlie, alpha)
        }
        compose.onNode(done).performClick()

        compose.waitForNoNode(done)
        assertShownOrder(bravo, charlie, alpha)
        assertEquals(listOf(bravo, charlie, alpha), favouritesInYourOrder())

        openMenuOf(alpha)
        compose.onNode(menuItem(R.string.favourites_reorder)).performClick()
        compose.waitForNode(done)
        app.systemBack()
        compose.waitForNoNode(done)
        showsPage(Destination.Favourites)
        assertShownOrder(bravo, charlie, alpha)
    }

    /**
     * Find stations shows only in the empty state (favourites.md, states): not with favourites, and
     * once the last is removed, under the empty state's message, it opens Stations as its tab does:
     * the Stations tab selected, and Back then leaves the app, as after choosing the tab.
     */
    @Test
    fun findStationsShowsOnlyInTheEmptyStateAndOpensStationsAsItsTabDoes() {
        val (station) = givenFavourites(alpha)
        openFavourites()
        compose.waitForNode(favourite(alpha))
        compose.waitForNoNode(findStations)

        runBlocking { app.database.favouriteDao().delete(station.id) }
        compose.waitForNode(onFavourites and hasText(app.string(R.string.favourites_empty)))
        compose.onNode(findStations).performClick()

        compose.showsStations(app)
        compose.waitForNoNode(onFavourites)
        app.backLeavesTheApp()
    }

    /**
     * Each of the four sorts shows the favourites in its order, ties kept in "Your order"; the grid
     * shows tiles in the same order; the sort and the view are remembered when the app is opened
     * again (favourites.md, actions and what it shows; data.md, favourites; settings.md).
     */
    @Test
    fun eachSortOrdersTheFavouritesAndTheSortAndViewAreRemembered() {
        // Your order Bravo, Delta, Alpha, Charlie; added Charlie, Bravo, Alpha, Delta (latest
        // first); played Alpha, Charlie, Bravo, and Delta never.
        val stations =
            listOf(bravo, delta, alpha, charlie).mapIndexed { index, name ->
                app.givenStation(index + 1, name)
            }
        val added = listOf(3L, 1L, 2L, 4L)
        val played = listOf(1L, null, 3L, 2L)
        runBlocking {
            stations.forEachIndexed { index, station ->
                app.database
                    .favouriteDao()
                    .insert(
                        FavouriteEntity(
                            station.id,
                            index,
                            Instant.ofEpochSecond(1_800_000_000 + added[index]),
                            played[index]?.let { Instant.ofEpochSecond(1_800_000_000 + it) },
                        ),
                    )
            }
        }
        val screen = app.openApp()
        // The Automatic start page opens on Favourites, as there are some.
        showsPage(Destination.Favourites)
        assertShownOrder(bravo, delta, alpha, charlie)

        chooseSort(from = R.string.favourites_sort_your_order, to = R.string.favourites_sort_name)
        assertShownOrder(alpha, bravo, charlie, delta)
        chooseSort(
            from = R.string.favourites_sort_name,
            to = R.string.favourites_sort_recently_played,
        )
        assertShownOrder(alpha, charlie, bravo, delta)
        chooseSort(
            from = R.string.favourites_sort_recently_played,
            to = R.string.favourites_sort_recently_added,
        )
        assertShownOrder(charlie, bravo, alpha, delta)

        compose
            .onNode(hasContentDescription(app.string(R.string.favourites_show_grid)))
            .performClick()
        compose.waitForNode(hasContentDescription(app.string(R.string.favourites_show_list)))
        // Tiles have no heart: the grid shows the logo with the name under it.
        compose.waitForNoNode(onFavourites and heartOf(charlie))
        assertShownOrder(charlie, bravo, alpha, delta)

        screen.close()
        app.openApp()
        // The Automatic start page opens on Favourites, as there are some.
        showsPage(Destination.Favourites)
        compose.waitForNode(sortButton(R.string.favourites_sort_recently_added))
        compose.waitForNode(hasContentDescription(app.string(R.string.favourites_show_list)))
        compose.onNode(onFavourites and heartOf(charlie)).assertDoesNotExist()
        assertShownOrder(charlie, bravo, alpha, delta)

        compose
            .onNode(hasContentDescription(app.string(R.string.favourites_show_list)))
            .performClick()
        compose.waitForNode(onFavourites and heartOf(charlie))
        compose.waitForNode(hasContentDescription(app.string(R.string.favourites_show_grid)))
        assertShownOrder(charlie, bravo, alpha, delta)
    }

    /**
     * The heart asks first; Cancel keeps the favourite, and Remove removes it with "<Station>
     * removed from favourites" and Undo, which puts it back where it was (favourites.md, adding and
     * removing).
     */
    @Test
    fun theHeartAsksFirstThenRemovesAndUndoPutsItBackWhereItWas() {
        givenFavourites(alpha, bravo, charlie)
        openFavourites()
        assertShownOrder(alpha, bravo, charlie)

        compose.onNode(onFavourites and heartOf(bravo)).performClick()
        answerQuestion(about = bravo, remove = false)
        compose.waitForNoNode(question())
        assertShownOrder(alpha, bravo, charlie)

        compose.onNode(onFavourites and heartOf(bravo)).performClick()
        answerQuestion(about = bravo)

        compose.waitForNoNode(favourite(bravo))
        app.waitFor("the removal saved") { favouritesInYourOrder() == listOf(alpha, charlie) }
        compose.waitForNode(hasText(app.string(R.string.favourite_removed, bravo)))
        compose.onNode(hasText(app.string(R.string.undo)) and hasClickAction()).performClick()

        compose.waitForNode(favourite(bravo))
        assertShownOrder(alpha, bravo, charlie)
        app.waitFor("the favourite back in its place") {
            favouritesInYourOrder() == listOf(alpha, bravo, charlie)
        }
    }

    /** Menu › Remove from favourites asks, then removes it (favourites.md, actions). */
    @Test
    fun theMenuRemovesAFavourite() {
        givenFavourites(alpha, bravo, charlie)
        openFavourites()
        assertShownOrder(alpha, bravo, charlie)

        openMenuOf(charlie)
        compose.onNode(menuItem(R.string.remove_from_favourites)).performClick()
        answerQuestion(about = charlie)

        compose.waitForNoNode(favourite(charlie))
        assertShownOrder(alpha, bravo)
        app.waitFor("the removal saved") { favouritesInYourOrder() == listOf(alpha, bravo) }
        compose.waitForNode(hasText(app.string(R.string.favourite_removed, charlie)))
    }

    /**
     * The heart in Now playing asks before a removal, and Undo puts the favourite back in its place
     * in Your order (player.md, actions; favourites.md, adding and removing).
     */
    @Test
    fun nowPlayingsHeartAsksBeforeARemovalAndUndoPutsItBack() {
        val station = givenFavourites(alpha, bravo).first()
        app.openApp()
        showsPage(Destination.Favourites)
        app.play(station)
        compose.openNowPlaying(app, alpha)
        val remove =
            onPage(Destination.NowPlaying) and
                hasContentDescription(app.string(R.string.remove_from_favourites))
        compose.waitForNode(remove)

        compose.onNode(remove).performClick()
        answerQuestion(about = alpha)

        compose.waitForNode(hasText(app.string(R.string.favourite_removed, alpha)))
        app.waitFor("the removal saved") { favouritesInYourOrder() == listOf(bravo) }
        compose.onNode(hasText(app.string(R.string.undo)) and hasClickAction()).performClick()
        compose.waitForNode(remove)
        app.waitFor("the favourite back in its place") {
            favouritesInYourOrder() == listOf(alpha, bravo)
        }
    }

    /**
     * A tap on a row plays it, and so does Menu › Play; the row reads "Playing now" while the
     * player plays it, and not once it is paused (favourites.md, what it shows; design-system.md,
     * the playing station).
     */
    @Test
    fun aTapAndMenuPlayPlayTheFavouriteWhichShowsPlayingNowUntilPaused() {
        givenFavourites(alpha, bravo)
        openFavourites()
        assertShownOrder(alpha, bravo)
        compose.onNode(playingNow()).assertDoesNotExist()

        compose.onNode(favourite(alpha)).performClick()

        app.waitFor("Alpha FM playing") { playing() == alpha }
        compose.waitForNode(favourite(alpha) and playingNow())
        compose.onNode(favourite(bravo) and playingNow()).assertDoesNotExist()
        compose.onNode(playerButton(app, R.string.pause)).performClick()
        app.waitFor("paused") { app.status() == PlayerStatus.Paused }
        compose.waitForNoNode(playingNow())

        openMenuOf(bravo)
        compose.onNode(menuItem(R.string.play)).performClick()

        app.waitFor("Bravo FM playing") { playing() == bravo }
        compose.waitForNode(favourite(bravo) and playingNow())
        compose.onNode(favourite(alpha) and playingNow()).assertDoesNotExist()
        compose.waitForNode(playerShowing(bravo))
    }

    private val onFavourites = onPage(Destination.Favourites)

    private val moveUp
        get() = app.string(R.string.favourites_move_up)

    private val moveDown
        get() = app.string(R.string.favourites_move_down)

    /** Find stations, in the empty state. */
    private val findStations
        get() =
            onFavourites and
                hasText(app.string(R.string.favourites_find_stations)) and
                hasClickAction()

    /**
     * The favourite named [name] on the page: its row or tile, which reads as one item, one a tap
     * acts on, or, in reorder mode, where a tap does nothing, one that offers its moves.
     */
    private fun favourite(name: String) =
        onFavourites and
            hasText(name) and
            (hasClickAction() or SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions))

    /** The question asked before a favourite is removed. */
    private fun question() =
        hasText(app.string(R.string.remove_favourite_title)) and hasAnyAncestor(isDialog())

    /** Waits for the question about [about], and answers it: Remove, or Cancel unless [remove]. */
    private fun answerQuestion(about: String, remove: Boolean = true) {
        compose.waitForNode(question())
        compose
            .onNode(
                hasText(app.string(R.string.remove_favourite_text, about)) and
                    hasAnyAncestor(isDialog()),
            )
            .assertExists()
        val button = app.string(if (remove) R.string.remove else R.string.cancel)
        compose
            .onNode(hasText(button) and hasClickAction() and hasAnyAncestor(isDialog()))
            .performClick()
    }

    /** A filled heart: the button that removes [name] from favourites. */
    private fun heartOf(name: String) =
        hasContentDescription(app.string(R.string.remove_station_from_favourites, name))

    private fun playingNow() = onFavourites and hasText(app.string(R.string.playing_now))

    private fun menuItem(label: Int) = hasText(app.string(label)) and hasClickAction()

    private fun sortButton(sort: Int) =
        hasContentDescription(app.string(R.string.sort_by, app.string(sort)))

    private fun showsPage(page: Destination) = compose.showsPage(page)

    /**
     * Stores [names] as stations and adds them to favourites, in that order; gives the stations.
     */
    private fun givenFavourites(vararg names: String): List<StationEntity> {
        val stations: List<StationEntity> = names.mapIndexed { index, name ->
            app.givenStation(index + 1, name)
        }
        runBlocking {
            stations.forEach { app.database.favouriteDao().add(it.id, Instant.now()) }
        }
        return stations
    }

    private fun openFavourites() {
        app.openApp()
        // The Automatic start page opens on Favourites while there are some, and on Stations while
        // there are none, so the tab is chosen: on Favourites it keeps the page.
        compose.tapTab(app, R.string.tab_favourites)
        showsPage(Destination.Favourites)
    }

    /** Runs the screen reader's action labelled [label] on the favourite named [name]. */
    private fun performAction(name: String, label: String) {
        val actions =
            compose
                .onNode(favourite(name))
                .fetchSemanticsNode()
                .config[SemanticsActions.CustomActions]
        app.onMain { actions.single { it.label == label }.action() }
    }

    /** Presses and holds the favourite named [name], which opens its menu. */
    private fun openMenuOf(name: String) {
        compose.onNode(favourite(name)).performTouchInput { longClick() }
        compose.waitForNode(menuItem(R.string.favourites_reorder))
    }

    /** Opens the sort button, which reads [from], and chooses [to] in its menu. */
    private fun chooseSort(from: Int, to: Int) {
        compose.onNode(sortButton(from)).performClick()
        val choice =
            hasText(app.string(to)) and
                SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)
        compose.waitForNode(choice)
        compose.onNode(choice).performClick()
        compose.waitForNode(sortButton(to))
    }

    /** The names of the favourites in "Your order", as stored. */
    private fun favouritesInYourOrder(): List<String?> =
        app.rows(
                "SELECT s.name FROM favourites f JOIN stations s ON s.id = f.station_id " +
                    "ORDER BY f.position",
            )
            .map { it[0] }

    /** The name of the station the player has loaded, or null. */
    private fun playing(): String? =
        app.player.state.value.item?.station?.name?.takeIf { app.status() != PlayerStatus.Paused }

    /**
     * Checks that the page shows exactly the favourites [names], in that order: row by row, and
     * across each row of the grid or of the two columns. Waits for the order first, since rows move
     * to their new places with an animation.
     */
    private fun assertShownOrder(vararg names: String) {
        val expected = names.toList()
        try {
            compose.waitUntil(10_000) { shownOrder() == expected }
        } catch (_: ComposeTimeoutException) {
            // The assertion below says which order the page shows.
        }
        assertEquals(expected, shownOrder())
    }

    /** The favourites the page shows, by where each is drawn. */
    private fun shownOrder(): List<String> =
        listOf(alpha, bravo, charlie, delta)
            .mapNotNull { name ->
                compose.onAllNodes(favourite(name)).fetchSemanticsNodes().singleOrNull()?.let {
                    name to it.boundsInRoot
                }
            }
            .sortedWith(compareBy({ it.second.top.toInt() }, { it.second.left }))
            .map { it.first }
}

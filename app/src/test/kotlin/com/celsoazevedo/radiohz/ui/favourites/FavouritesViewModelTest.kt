package com.celsoazevedo.radiohz.ui.favourites

import androidx.lifecycle.SavedStateHandle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.FavouriteRepository
import com.celsoazevedo.radiohz.data.SettingsRepository
import com.celsoazevedo.radiohz.data.model.Favourite
import com.celsoazevedo.radiohz.data.model.FavouritesSort
import com.celsoazevedo.radiohz.data.model.FavouritesView
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The Favourites page's logic, against the app graph's fakes (docs/testing.md, view models): each
 * state, each action, and a failed write.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FavouritesViewModelTest {
    private val graph = TestAppGraph().withSampleData()

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** A view model whose state is collected, as the screen does, until the test ends. */
    private fun TestScope.model(
        favourites: FavouriteRepository = graph.favourites,
        settings: SettingsRepository = graph.settings,
        savedState: SavedStateHandle = SavedStateHandle(),
    ): FavouritesViewModel {
        val model = FavouritesViewModel(favourites, settings, graph.player, savedState)
        backgroundScope.launch { model.state.collect {} }
        runCurrent()
        return model
    }

    private val FavouritesViewModel.shown: List<String>
        get() = (state.value.favourites as ListState.Showing).items.map { it.station.name.take(12) }

    private fun names(vararg favourites: Favourite) = favourites.map { it.station.name.take(12) }

    private val harbour = SampleData.favourites[0]
    private val rightToLeft = SampleData.favourites[1]
    private val nowhere = SampleData.favourites[2]
    private val longName = SampleData.favourites[3]

    @Test
    fun loadingWhileTheFavouritesAreRead() = runTest {
        graph.favourites.reads.value = Reads.Hang
        val model = model()

        assertEquals(ListState.Loading, model.state.value.favourites)
    }

    @Test
    fun showsTheFavouritesInYourOrderByDefaultAsAList() = runTest {
        val model = model()

        assertEquals(names(harbour, rightToLeft, nowhere, longName), model.shown)
        assertEquals(FavouritesSort.YourOrder, model.state.value.sort)
        assertEquals(FavouritesView.List, model.state.value.view)
    }

    @Test
    fun showsTheRememberedSortAndView() = runTest {
        graph.settings.settings.value =
            Settings(favouritesSort = FavouritesSort.Name, favouritesView = FavouritesView.Grid)
        val model = model()

        // By name: Harbour, Nowhere, The Northern..., then the Arabic name.
        assertEquals(names(harbour, nowhere, longName, rightToLeft), model.shown)
        assertEquals(FavouritesSort.Name, model.state.value.sort)
        assertEquals(FavouritesView.Grid, model.state.value.view)
    }

    @Test
    fun emptyWhenThereAreNoFavourites() = runTest {
        graph.favourites.put(emptyList())
        val model = model()

        assertEquals(ListState.Empty, model.state.value.favourites)
    }

    @Test
    fun aFailedReadIsAnErrorAndRetryReadsAgain() = runTest {
        graph.favourites.reads.value = Reads.Fail
        val model = model()
        assertEquals(ListState.Error, model.state.value.favourites)

        graph.favourites.reads.value = Reads.Answer
        runCurrent()
        // A failed read stays failed until Retry.
        assertEquals(ListState.Error, model.state.value.favourites)
        model.retry()
        runCurrent()

        assertEquals(names(harbour, rightToLeft, nowhere, longName), model.shown)
    }

    @Test
    fun choosingASortRemembersItAndShowsThatOrder() = runTest {
        val model = model()

        model.sortBy(FavouritesSort.RecentlyAdded)
        runCurrent()

        assertEquals(FavouritesSort.RecentlyAdded, graph.settings.settings.value.favouritesSort)
        assertEquals(FavouritesSort.RecentlyAdded, model.state.value.sort)
        assertEquals(names(nowhere, rightToLeft, longName, harbour), model.shown)

        model.sortBy(FavouritesSort.RecentlyPlayed)
        runCurrent()
        // Played newest first, then Nowhere Pop, never played.
        assertEquals(names(harbour, longName, rightToLeft, nowhere), model.shown)
    }

    /**
     * Another sort chosen gives another order, which the page replaces the list with; a move under
     * another sort, which makes the order shown "Your order", keeps it, as the favourites stay as
     * shown.
     */
    @Test
    fun anotherSortGivesAnotherOrderAndAMoveUnderOneKeepsIt() = runTest {
        val model = model()
        val first = model.state.value.order

        model.sortBy(FavouritesSort.Name)
        runCurrent()
        val byName = model.state.value.order
        assertTrue(byName != first)

        model.move(rightToLeft.station.id, 1)
        runCurrent()
        assertEquals(FavouritesSort.YourOrder, model.state.value.sort)
        assertEquals(byName, model.state.value.order)

        model.move(harbour.station.id, 2)
        runCurrent()
        assertEquals(byName, model.state.value.order)

        model.sortBy(FavouritesSort.RecentlyAdded)
        runCurrent()
        assertTrue(model.state.value.order != byName)
        val recentlyAdded = model.state.value.order
        model.sortBy(FavouritesSort.YourOrder)
        runCurrent()
        assertTrue(model.state.value.order != recentlyAdded)
    }

    /**
     * A move under another sort whose switch to "Your order" fails leaves the sort as it was, so
     * choosing "Your order" afterwards is another sort, with another order.
     */
    @Test
    fun aMoveWhoseSwitchFailedLeavesTheNextSortAnotherOrder() = runTest {
        var failing = true
        val settings =
            object : SettingsRepository by graph.settings {
                override suspend fun update(transform: (Settings) -> Settings) =
                    if (failing) throw IOException() else graph.settings.update(transform)
            }
        graph.settings.settings.value = Settings(favouritesSort = FavouritesSort.Name)
        val model = model(settings = settings)
        val byName = model.state.value.order

        model.move(rightToLeft.station.id, 1)
        runCurrent()
        assertEquals(R.string.change_failed, model.state.value.message)
        assertEquals(FavouritesSort.Name, model.state.value.sort)

        failing = false
        model.sortBy(FavouritesSort.YourOrder)
        runCurrent()
        assertEquals(FavouritesSort.YourOrder, model.state.value.sort)
        assertTrue(model.state.value.order != byName)
    }

    /**
     * Another sort chosen before a move's switch to "Your order" has shown replaces that switch, so
     * choosing "Your order" afterwards is another sort, with another order.
     */
    @Test
    fun aSortChosenAsAMoveSwitchesLeavesTheNextSortAnotherOrder() = runTest {
        graph.settings.settings.value = Settings(favouritesSort = FavouritesSort.Name)
        val model = model()

        model.move(rightToLeft.station.id, 1)
        model.sortBy(FavouritesSort.RecentlyAdded)
        runCurrent()
        assertEquals(FavouritesSort.RecentlyAdded, model.state.value.sort)
        val recentlyAdded = model.state.value.order

        model.sortBy(FavouritesSort.YourOrder)
        runCurrent()
        assertEquals(FavouritesSort.YourOrder, model.state.value.sort)
        assertTrue(model.state.value.order != recentlyAdded)
    }

    @Test
    fun aNewSortKeepsTheListShownUntilItsOrderArrives() = runTest {
        val model = model()
        graph.favourites.reads.value = Reads.Hang

        model.sortBy(FavouritesSort.Name)
        runCurrent()

        // Still the list in Your order, never Loading, with the sort it is in.
        assertEquals(names(harbour, rightToLeft, nowhere, longName), model.shown)
        assertEquals(FavouritesSort.YourOrder, model.state.value.sort)

        graph.favourites.reads.value = Reads.Answer
        runCurrent()
        assertEquals(names(harbour, nowhere, longName, rightToLeft), model.shown)
        assertEquals(FavouritesSort.Name, model.state.value.sort)
    }

    @Test
    fun switchingTheViewRemembersIt() = runTest {
        val model = model()

        model.show(FavouritesView.Grid)
        runCurrent()

        assertEquals(FavouritesView.Grid, graph.settings.settings.value.favouritesView)
        assertEquals(FavouritesView.Grid, model.state.value.view)
    }

    @Test
    fun marksThePlayingStationButNotWhenPausedOrInError() = runTest {
        val model = model()
        assertNull(model.state.value.playingStationId)

        graph.player.state.value = SampleData.playing
        runCurrent()
        assertEquals(SampleData.harbourJazz.id, model.state.value.playingStationId)

        graph.player.state.value = SampleData.connecting
        runCurrent()
        assertEquals(SampleData.meadowTalk.id, model.state.value.playingStationId)

        graph.player.state.value = SampleData.playing.copy(status = PlayerStatus.Paused)
        runCurrent()
        assertNull(model.state.value.playingStationId)

        graph.player.state.value = SampleData.playing.copy(status = PlayerStatus.Error)
        runCurrent()
        assertNull(model.state.value.playingStationId)

        graph.player.state.value = SampleData.playingRecording
        runCurrent()
        assertNull(model.state.value.playingStationId)
    }

    @Test
    fun reorderModeStartsAndFinishes() = runTest {
        val model = model()
        assertFalse(model.state.value.reordering)

        model.startReordering()
        runCurrent()
        assertTrue(model.state.value.reordering)

        model.finishReordering()
        runCurrent()
        assertFalse(model.state.value.reordering)
    }

    @Test
    fun reorderModeOutlivesTheViewModel() = runTest {
        val savedState = SavedStateHandle()
        model(savedState = savedState).startReordering()
        runCurrent()

        // A view model made again from what the saved state keeps, as after the process ended.
        val restored = SavedStateHandle(savedState.keys().associateWith { savedState.get<Any>(it) })

        assertTrue(model(savedState = restored).state.value.reordering)
    }

    @Test
    fun movingInYourOrderSavesTheNewOrder() = runTest {
        val model = model()

        model.move(longName.station.id, 0)
        runCurrent()

        assertEquals(names(longName, harbour, rightToLeft, nowhere), model.shown)
        assertEquals(FavouritesSort.YourOrder, graph.settings.settings.value.favouritesSort)
    }

    @Test
    fun movingUnderAnotherSortSavesTheOrderShownAsYourOrderAndSwitchesToIt() = runTest {
        graph.settings.settings.value = Settings(favouritesSort = FavouritesSort.Name)
        val model = model()
        assertEquals(names(harbour, nowhere, longName, rightToLeft), model.shown)

        model.move(rightToLeft.station.id, 1)
        runCurrent()

        assertEquals(FavouritesSort.YourOrder, graph.settings.settings.value.favouritesSort)
        assertEquals(FavouritesSort.YourOrder, model.state.value.sort)
        assertEquals(names(harbour, rightToLeft, nowhere, longName), model.shown)
        assertEquals(
            names(harbour, rightToLeft, nowhere, longName),
            graph.favourites.current.map { it.station.name.take(12) },
        )
    }

    @Test
    fun movingUnderRecentlyPlayedSavesTheOrderShownAsYourOrderAndSwitchesToIt() = runTest {
        graph.settings.settings.value = Settings(favouritesSort = FavouritesSort.RecentlyPlayed)
        val model = model()
        assertEquals(names(harbour, longName, rightToLeft, nowhere), model.shown)

        model.move(nowhere.station.id, 0)
        runCurrent()

        assertEquals(FavouritesSort.YourOrder, model.state.value.sort)
        assertEquals(names(nowhere, harbour, longName, rightToLeft), model.shown)
    }

    @Test
    fun movingUnderRecentlyAddedSavesTheOrderShownAsYourOrderAndSwitchesToIt() = runTest {
        graph.settings.settings.value = Settings(favouritesSort = FavouritesSort.RecentlyAdded)
        val model = model()
        assertEquals(names(nowhere, rightToLeft, longName, harbour), model.shown)

        model.move(harbour.station.id, 1)
        runCurrent()

        assertEquals(FavouritesSort.YourOrder, model.state.value.sort)
        assertEquals(names(nowhere, harbour, rightToLeft, longName), model.shown)
    }

    @Test
    fun aFailedWriteSaysSoUntilShown() = runTest {
        val failing =
            object : FavouriteRepository by graph.favourites {
                override suspend fun move(stationId: String, toIndex: Int, sort: FavouritesSort) =
                    throw IOException()
            }
        val model = model(favourites = failing)

        model.move(harbour.station.id, 2)
        runCurrent()
        assertEquals(R.string.change_failed, model.state.value.message)
        assertEquals(names(harbour, rightToLeft, nowhere, longName), model.shown)

        model.messageShown()
        runCurrent()
        assertNull(model.state.value.message)
    }

    @Test
    fun aFailedSettingsWriteSaysSo() = runTest {
        val failing =
            object : SettingsRepository by graph.settings {
                override suspend fun update(transform: (Settings) -> Settings) = throw IOException()
            }
        val model = model(settings = failing)

        model.sortBy(FavouritesSort.Name)
        runCurrent()

        assertEquals(R.string.change_failed, model.state.value.message)
        assertEquals(FavouritesSort.YourOrder, model.state.value.sort)
    }

    // Selecting (docs/features/favourites.md, selecting).

    @Test
    fun selectStartsSelectingWithThatStationAndATapAddsOrLeavesOut() = runTest {
        val model = model()

        model.select(harbour.station.id)
        runCurrent()
        assertEquals(setOf(harbour.station.id), model.state.value.selected)

        model.toggle(rightToLeft.station.id)
        runCurrent()
        assertEquals(
            setOf(harbour.station.id, rightToLeft.station.id),
            model.state.value.selected,
        )

        model.toggle(harbour.station.id)
        model.toggle(rightToLeft.station.id)
        runCurrent()
        assertEquals(emptySet<String>(), model.state.value.selected)
    }

    @Test
    fun selectAllSelectsEveryFavouriteAndCloseEndsIt() = runTest {
        val model = model()
        model.select(harbour.station.id)

        model.selectAll()
        runCurrent()
        assertEquals(
            SampleData.favourites.map { it.station.id }.toSet(),
            model.state.value.selected,
        )

        model.endSelection()
        runCurrent()
        assertEquals(emptySet<String>(), model.state.value.selected)
    }

    /** Selecting and reorder mode never happen together. */
    @Test
    fun selectingEndsReorderModeAndReorderModeEndsSelecting() = runTest {
        val model = model()
        model.startReordering()

        model.select(harbour.station.id)
        runCurrent()
        assertEquals(false, model.state.value.reordering)
        assertEquals(setOf(harbour.station.id), model.state.value.selected)

        model.startReordering()
        runCurrent()
        assertEquals(true, model.state.value.reordering)
        assertEquals(emptySet<String>(), model.state.value.selected)
    }

    /** A station that stops being a favourite leaves the selection, also if it comes back. */
    @Test
    fun aStationNoLongerAFavouriteLeavesTheSelection() = runTest {
        val model = model()
        model.select(harbour.station.id)
        model.toggle(rightToLeft.station.id)
        runCurrent()

        graph.favourites.remove(harbour.station.id)
        runCurrent()
        assertEquals(setOf(rightToLeft.station.id), model.state.value.selected)

        graph.favourites.restore(harbour)
        runCurrent()
        assertEquals(setOf(rightToLeft.station.id), model.state.value.selected)
    }

    /** The selection outlasts the screen, as when the phone is rotated: it is the view model's. */
    @Test
    fun theSelectionStaysWithTheViewModelThroughAnotherSortAndView() = runTest {
        val model = model()
        model.select(harbour.station.id)

        model.sortBy(FavouritesSort.Name)
        model.show(FavouritesView.Grid)
        runCurrent()

        assertEquals(setOf(harbour.station.id), model.state.value.selected)
    }
}

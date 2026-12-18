package com.celsoazevedo.radiohz.ui.components

import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.FavouriteRepository
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.throughAParcel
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
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The one way every page adds and removes a favourite (docs/features/favourites.md): adding with
 * Undo, removing after the question with Undo that puts it back in its place, a new change
 * replacing the last, a failed write, and the question kept in the saved state and dropped once its
 * station is no longer a favourite. Robolectric runs it, for the parcel a saved state goes through.
 */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalCoroutinesApi::class)
class FavouriteActionsViewModelTest {
    private val graph = TestAppGraph().withSampleData()

    private val harbour = SampleData.favourites[0]
    private val rightToLeft = SampleData.favourites[1]
    private val meadow = SampleData.meadowTalk

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** A view model whose state is collected, as the frame does, until the test ends. */
    private fun TestScope.model(
        favourites: FavouriteRepository = graph.favourites,
        savedState: SavedStateHandle = SavedStateHandle(),
    ): FavouriteActionsViewModel {
        val model = FavouriteActionsViewModel(favourites, savedState)
        backgroundScope.launch { model.state.collect {} }
        runCurrent()
        return model
    }

    private fun ids() = graph.favourites.current.map { it.station.id }

    @Test
    fun addingOffersUndoWhichRemovesItAgain() = runTest {
        val model = model()

        model.add(meadow.id, meadow.name)
        runCurrent()
        assertEquals(meadow.id, ids().last())
        val added = FavouriteChange.Added(meadow.id, meadow.name)
        assertEquals(added, model.state.value.change)

        model.undo(added)
        model.changeShown(added)
        runCurrent()
        assertEquals(SampleData.favourites.map { it.station.id }, ids())
        assertNull(model.state.value.change)
    }

    @Test
    fun removingAsksFirstAndCancelChangesNothing() = runTest {
        val model = model()

        model.ask(harbour.station.id, harbour.station.name)
        runCurrent()
        assertEquals(
            RemoveQuestion(harbour.station.id, harbour.station.name),
            model.state.value.question,
        )
        assertEquals(SampleData.favourites, graph.favourites.current)

        model.cancelRemove()
        runCurrent()
        assertNull(model.state.value.question)
        assertNull(model.state.value.change)
        assertEquals(SampleData.favourites, graph.favourites.current)
    }

    @Test
    fun removeOffersUndoWhichPutsTheFavouriteBackWhereItWas() = runTest {
        val model = model()

        model.ask(rightToLeft.station.id, rightToLeft.station.name)
        model.confirmRemove()
        runCurrent()
        assertNull(model.state.value.question)
        assertEquals(FavouriteChange.Removed(rightToLeft), model.state.value.change)
        assertEquals(
            (SampleData.favourites - rightToLeft).map { it.station },
            graph.favourites.current.map { it.station },
        )

        model.undo(FavouriteChange.Removed(rightToLeft))
        runCurrent()
        assertEquals(SampleData.favourites, graph.favourites.current)
    }

    @Test
    fun aSecondChangeReplacesTheFirst() = runTest {
        val model = model()

        model.ask(harbour.station.id, harbour.station.name)
        model.confirmRemove()
        runCurrent()
        model.add(meadow.id, meadow.name)
        runCurrent()
        // The first snackbar, replaced, reports that it has gone after the second arrived.
        model.changeShown(FavouriteChange.Removed(harbour))
        runCurrent()

        assertEquals(FavouriteChange.Added(meadow.id, meadow.name), model.state.value.change)
    }

    @Test
    fun theQuestionWaitsForTheFavouritesToBeRead() = runTest {
        graph.favourites.reads.value = Reads.Hang
        val model = model()

        model.ask(harbour.station.id, harbour.station.name)
        runCurrent()
        assertNull(model.state.value.question)

        graph.favourites.reads.value = Reads.Answer
        runCurrent()
        assertEquals(harbour.station.id, model.state.value.question?.stationId)
    }

    @Test
    fun theQuestionGoesUnansweredOnceTheStationIsNoLongerAFavourite() = runTest {
        val model = model()
        model.ask(harbour.station.id, harbour.station.name)
        runCurrent()

        // Removed by another page meanwhile.
        graph.favourites.remove(harbour.station.id)
        runCurrent()
        assertNull(model.state.value.question)

        // Added again, it is not asked about again.
        graph.favourites.restore(harbour)
        runCurrent()
        assertNull(model.state.value.question)
        model.confirmRemove()
        runCurrent()
        assertEquals(SampleData.favourites, graph.favourites.current)
        assertNull(model.state.value.change)
    }

    @Test
    fun theQuestionIsKeptWhenAndroidEndsTheProcess() = runTest {
        val savedState = SavedStateHandle()
        model(savedState = savedState).ask(harbour.station.id, harbour.station.name)
        runCurrent()

        val restored = model(savedState = throughAParcel(savedState))

        assertEquals(
            RemoveQuestion(harbour.station.id, harbour.station.name),
            restored.state.value.question,
        )
        restored.confirmRemove()
        runCurrent()
        assertEquals(FavouriteChange.Removed(harbour), restored.state.value.change)
    }

    @Test
    fun aFailedWriteSaysSoUntilShownAndChangesNothing() = runTest {
        val failing =
            object : FavouriteRepository by graph.favourites {
                override suspend fun add(stationId: String) = throw IOException()

                override suspend fun remove(stationId: String) = throw IOException()
            }
        val model = model(favourites = failing)

        model.add(meadow.id, meadow.name)
        runCurrent()
        assertEquals(R.string.change_failed, model.state.value.message)
        assertNull(model.state.value.change)
        model.messageShown()
        runCurrent()
        assertNull(model.state.value.message)

        model.ask(harbour.station.id, harbour.station.name)
        model.confirmRemove()
        runCurrent()
        assertEquals(R.string.change_failed, model.state.value.message)
        assertNull(model.state.value.change)
        assertEquals(SampleData.favourites, graph.favourites.current)
    }

    /**
     * Favourites › the stations selected › Remove from favourites (docs/features/favourites.md).
     */
    @Test
    fun removingSeveralAsksFirstThenUndoPutsEveryOneBackInItsPlace() = runTest {
        val model = model()
        val chosen = listOf(SampleData.favourites[1], SampleData.favourites[3])
        val ids = chosen.map { it.station.id }

        model.askAll(ids)
        runCurrent()
        assertEquals(ids, model.state.value.removingAll)

        model.confirmRemoveAll()
        runCurrent()
        assertNull(model.state.value.removingAll)
        assertEquals(
            listOf(SampleData.favourites[0], SampleData.favourites[2]).map { it.station.id },
            ids(),
        )
        val change = model.state.value.change as FavouriteChange.RemovedAll
        assertEquals(ids, change.favourites.map { it.station.id })

        model.undo(change)
        runCurrent()
        assertEquals(SampleData.favourites, graph.favourites.current)
    }

    @Test
    fun cancellingTheQuestionAboutSeveralChangesNothing() = runTest {
        val model = model()

        model.askAll(SampleData.favourites.map { it.station.id })
        model.cancelRemoveAll()
        runCurrent()

        assertNull(model.state.value.removingAll)
        assertNull(model.state.value.change)
        assertEquals(SampleData.favourites, graph.favourites.current)
    }

    /** It asks only about the stations still favourites, and goes once none is. */
    @Test
    fun theQuestionAboutSeveralKeepsOnlyFavouritesAndGoesWithTheLast() = runTest {
        val model = model()
        val (first, second) = SampleData.favourites

        model.askAll(listOf(first.station.id, second.station.id))
        runCurrent()
        graph.favourites.remove(first.station.id)
        runCurrent()
        assertEquals(listOf(second.station.id), model.state.value.removingAll)

        graph.favourites.remove(second.station.id)
        runCurrent()
        assertNull(model.state.value.removingAll)
        graph.favourites.restore(second)
        runCurrent()
        assertNull(model.state.value.removingAll)
    }

    @Test
    fun theQuestionAboutSeveralIsKeptWhenAndroidEndsTheProcess() = runTest {
        val savedState = SavedStateHandle()
        val ids = SampleData.favourites.take(2).map { it.station.id }
        model(savedState = savedState).askAll(ids)
        runCurrent()

        val restored = model(savedState = throughAParcel(savedState))

        assertEquals(ids, restored.state.value.removingAll)
    }

    /** A write that fails part way says so, and offers Undo for those it removed. */
    @Test
    fun removingSeveralThatFailsPartWayOffersUndoForThoseRemoved() = runTest {
        val second = SampleData.favourites[1].station.id
        val failing =
            object : FavouriteRepository by graph.favourites {
                override suspend fun remove(stationId: String) =
                    if (stationId == second) throw IOException()
                    else graph.favourites.remove(stationId)
            }
        val model = model(favourites = failing)
        val first = SampleData.favourites[0].station.id

        model.askAll(listOf(first, second))
        model.confirmRemoveAll()
        runCurrent()

        assertEquals(R.string.change_failed, model.state.value.message)
        val change = model.state.value.change as FavouriteChange.RemovedAll
        assertEquals(listOf(first), change.favourites.map { it.station.id })
    }
}

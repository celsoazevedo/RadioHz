package com.celsoazevedo.radiohz.ui.components

import com.celsoazevedo.radiohz.data.model.FavouritesSort
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** A short list read from the phone as a list state, against the favourites fake's reads. */
@OptIn(ExperimentalCoroutinesApi::class)
class ShortListStateTest {
    private val graph = TestAppGraph()

    private fun favourites() = graph.favourites.favourites(FavouritesSort.YourOrder).asListState()

    @Test
    fun loadingThenEmptyThenTheItems() = runTest {
        val states = mutableListOf<ListState<List<Any>>>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            favourites().collect { states += it }
        }

        graph.favourites.put(SampleData.favourites)

        assertEquals(ListState.Loading, states[0])
        assertEquals(ListState.Empty, states[1])
        assertShowsTheFavourites(states.last())
    }

    @Test
    fun aReadThatNeverFinishesStaysLoading() = runTest {
        graph.favourites.reads.value = Reads.Hang
        val states = mutableListOf<ListState<List<Any>>>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            favourites().collect { states += it }
        }

        assertEquals(listOf(ListState.Loading), states)
    }

    @Test
    fun aFailedReadIsErrorAndCollectingAgainRetries() = runTest {
        graph.favourites.put(SampleData.favourites)
        graph.favourites.reads.value = Reads.Fail

        assertEquals(listOf(ListState.Loading, ListState.Error), favourites().toList())

        graph.favourites.reads.value = Reads.Answer
        val states = mutableListOf<ListState<List<Any>>>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            favourites().collect { states += it }
        }
        assertShowsTheFavourites(states.last())
    }

    private fun assertShowsTheFavourites(state: ListState<List<Any>>) {
        val shown = (state as ListState.Showing).items
        assertEquals(SampleData.favourites.toSet(), shown.toSet())
    }
}

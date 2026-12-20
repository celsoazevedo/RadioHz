package com.celsoazevedo.radiohz.ui.stations

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.paging.Pager
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.StationRepository
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.testing.ListPagingSource
import com.celsoazevedo.radiohz.testing.PAGING_CONFIG
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.ui.components.showComponents
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * docs/quality.md, performance: a station list, full or a search's results, is read only while its
 * page is started. A list that changes with the app in the background is not read until the app is
 * back, and then read once.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp")
class StationsInTheBackgroundTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()
    private val loads = AtomicInteger()

    /** The stations every list holds; a new value is a change to the stored lists. */
    private val rows = MutableStateFlow(listOf(SampleData.harbourJazz))

    /** The fakes, with every paged list read from [rows], counting the pages read. */
    private val repository =
        object : StationRepository by graph.stations {
            @OptIn(ExperimentalCoroutinesApi::class)
            override fun stations(list: ListKey): Flow<PagingData<Station>> = rows.flatMapLatest {
                Pager(PAGING_CONFIG) { Counted(it) }.flow
            }
        }

    private inner class Counted(rows: List<Station>) : PagingSource<Int, Station>() {
        private val source = ListPagingSource(rows)

        override suspend fun load(params: LoadParams<Int>) =
            source.load(params).also { loads.incrementAndGet() }

        override fun getRefreshKey(state: PagingState<Int, Station>): Int? = null
    }

    @Test
    fun aFullListChangedInTheBackgroundIsReadOnceBack() {
        val list = ListKey.Genre("jazz")
        val model = StationListViewModel(list, repository, graph.favourites, graph.player)
        compose.showComponents(
            player = graph.player,
            logos = graph.logoStore,
            favourites = graph.favourites,
        ) {
            StationListScreen(model, list, RecordingNavigator())
        }

        readsOnlyWhenBack()
    }

    @Test
    fun searchResultsChangedInTheBackgroundAreReadOnceBack() {
        val model =
            StationsViewModel(
                repository,
                graph.ownStations,
                graph.references,
                graph.favourites,
                graph.settings,
                graph.player,
                SavedStateHandle(),
            )
        compose.showComponents(
            player = graph.player,
            logos = graph.logoStore,
            favourites = graph.favourites,
        ) {
            StationsScreen(model, RecordingNavigator())
        }
        compose.searchFor("jazz")

        readsOnlyWhenBack()
    }

    private fun readsOnlyWhenBack() {
        compose.awaitRow(SampleData.harbourJazz.name)
        compose.waitForIdle()
        assertEquals("The first page", 1, loads.get())

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.waitForIdle()
        rows.value = listOf(SampleData.stations.last())
        compose.waitForIdle()
        assertEquals("Reads in the background", 1, loads.get())

        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.awaitRow(SampleData.stations.last().name)
        assertEquals("Reads once back", 2, loads.get())
    }
}

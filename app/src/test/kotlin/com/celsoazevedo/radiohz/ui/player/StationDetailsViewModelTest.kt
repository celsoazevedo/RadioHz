package com.celsoazevedo.radiohz.ui.player

import com.celsoazevedo.radiohz.data.StationEditRepository
import com.celsoazevedo.radiohz.data.model.EditedStation
import com.celsoazevedo.radiohz.data.model.StationEdit
import com.celsoazevedo.radiohz.testing.ReadFailure
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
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

/**
 * A station's details page's logic (docs/features/player.md, station details), against the app
 * graph's fakes: the stored station with the user's edit as either changes, and radio-browser's
 * record asked for once.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StationDetailsViewModelTest {
    private val graph = TestAppGraph().withSampleData()
    private val station = SampleData.harbourJazz

    /** The station as stored, with no edit. */
    private val asStored = EditedStation(station, null)

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** A view model whose state is collected as the page does, until the test ends. */
    private fun TestScope.model(
        edits: StationEditRepository = graph.stationEdits,
        id: String = station.id,
    ): StationDetailsViewModel {
        val model = StationDetailsViewModel(id, graph.stations, edits)
        backgroundScope.launch { model.state.collect {} }
        return model
    }

    @Test
    fun theStoredStationShowsBeforeTheRecordArrives() = runTest {
        graph.stations.details[station.id] = SampleData.harbourJazzDetails
        val arrive = CompletableDeferred<Unit>()
        graph.stations.detailsArrive = arrive
        val model = model()
        runCurrent()

        assertEquals(StationDetailsState(asStored, details = null), model.state.value)

        arrive.complete(Unit)
        runCurrent()

        assertEquals(
            StationDetailsState(asStored, SampleData.harbourJazzDetails),
            model.state.value,
        )
    }

    /** The record is asked for once as the page opens, not again as the stored station changes. */
    @Test
    fun theRecordIsAskedForOnceAndTheStationFollowsItsChanges() = runTest {
        graph.stations.details[station.id] = SampleData.harbourJazzDetails
        val model = model()
        runCurrent()

        val renamed = station.copy(name = "Harbour Jazz FM")
        graph.stations.put(renamed)
        runCurrent()

        assertEquals(listOf(station.id), graph.stations.askedDetails)
        assertEquals(
            StationDetailsState(EditedStation(renamed, null), SampleData.harbourJazzDetails),
            model.state.value,
        )
    }

    /** The station comes with the user's edit, and follows it as it changes. */
    @Test
    fun theStationComesWithItsEdit() = runTest {
        val model = model()
        runCurrent()

        val edit = StationEdit(station.id, name = "Riverside")
        graph.stationEdits.put(edit)
        runCurrent()

        assertEquals(StationDetailsState(EditedStation(station, edit)), model.state.value)
    }

    /** No record, as for a saved station or when the request fails: the stored fields alone. */
    @Test
    fun withNoRecordTheStoredStationShowsAlone() = runTest {
        val model = model()
        runCurrent()

        assertEquals(StationDetailsState(asStored, details = null), model.state.value)
    }

    @Test
    fun aStationThePhoneDoesNotHaveShowsNothing() = runTest {
        val model = model(id = "0a1b2c3d-0000-4000-8000-00000000ffff")
        runCurrent()

        assertEquals(StationDetailsState(), model.state.value)
    }

    /**
     * A stored station that cannot be read leaves the record; a record that cannot be had the row.
     */
    @Test
    fun aFailureOfEitherLeavesTheOther() = runTest {
        graph.stations.details[station.id] = SampleData.harbourJazzDetails
        val unreadable =
            object : StationEditRepository by graph.stationEdits {
                override fun station(stationId: String) = flow<Nothing> { throw ReadFailure() }
            }
        val withoutRow = model(unreadable)
        runCurrent()

        assertNull(withoutRow.state.value.station)
        assertEquals(SampleData.harbourJazzDetails, withoutRow.state.value.details)

        // The database read of whether it is radio-browser's fails.
        graph.stations.detailsArrive =
            CompletableDeferred<Unit>().apply {
                completeExceptionally(ReadFailure())
            }
        val withoutRecord = model()
        runCurrent()

        assertEquals(StationDetailsState(asStored, details = null), withoutRecord.state.value)
    }
}

package com.celsoazevedo.radiohz.ui.components

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.FakeFavouriteRepository
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.SampleData
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** The shared write of the view models, and the hearts' toggle and IDs built on it. */
@OptIn(ExperimentalCoroutinesApi::class)
class WritesTest {
    private val model = object : ViewModel() {}
    private val failures = mutableListOf<Int>()

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun aWriteThatFailsReportsTheChangeFailedMessage() = runTest {
        model.launchWrite(failures::add) { throw IOException() }
        runCurrent()

        assertEquals(listOf(R.string.change_failed), failures)
    }

    @Test
    fun aWriteThatSucceedsOrIsCancelledReportsNothing() = runTest {
        var written = false
        model.launchWrite(failures::add) { written = true }
        model.launchWrite(failures::add) { throw CancellationException() }
        runCurrent()

        assertEquals(true, written)
        assertEquals(emptyList<Int>(), failures)
    }

    /** What the user changed is changed, also when they leave the page before it is written. */
    @Test
    fun aWriteUnderWayRunsToItsEndOnceThePageIsLeft() = runTest {
        val hold = CompletableDeferred<Unit>()
        var written = false
        model.launchWrite(failures::add) {
            hold.await()
            written = true
        }
        runCurrent()

        leave(model)
        hold.complete(Unit)
        runCurrent()

        assertEquals(true, written)
        assertEquals(emptyList<Int>(), failures)
    }

    /**
     * A store takes the changes one at a time, in the order they come: one from the page left stays
     * ahead of one made after it.
     */
    @Test
    fun writesEndInTheOrderTheyWereMadeAlsoFromAPageLeft() = runTest {
        val hold = CompletableDeferred<Unit>()
        val store = Mutex()
        val written = mutableListOf<String>()
        fun ViewModel.change(value: String) =
            launchWrite(failures::add) {
                store.withLock {
                    hold.await()
                    written += value
                }
            }

        model.change("first")
        model.change("second")
        runCurrent()
        leave(model)
        object : ViewModel() {}.change("third")
        runCurrent()
        hold.complete(Unit)
        runCurrent()

        assertEquals(listOf("first", "second", "third"), written)
    }

    /** Ends [model], as Navigation 3 does with a page's once it has left the back stack. */
    private fun leave(model: ViewModel) {
        ViewModelStore().apply { put("page", model) }.clear()
    }

    @Test
    fun heartIdsAreNullUntilReadAndWhenTheReadFails() = runTest {
        val favourites = FakeFavouriteRepository()
        favourites.put(listOf(SampleData.favourites.first()))
        val id = SampleData.favourites.first().station.id

        assertEquals(listOf(null, setOf(id)), favourites.heartIds().take(2).toList())

        favourites.reads.value = Reads.Fail
        assertEquals(listOf<Set<String>?>(null, null), favourites.heartIds().toList())
    }
}

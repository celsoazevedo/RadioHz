package com.celsoazevedo.radiohz.ui.recordings

import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.DataTestRig
import com.celsoazevedo.radiohz.data.db.RecordingDao
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.data.stationRow
import com.celsoazevedo.radiohz.data.testStationId
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer
import com.celsoazevedo.radiohz.playback.PHONE_VOLUME
import com.celsoazevedo.radiohz.playback.RadioPlayer
import com.celsoazevedo.radiohz.playback.RecordingStorage
import com.celsoazevedo.radiohz.testing.stopAndJoin
import java.time.Instant
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What the Recordings tab reads (docs/features/recordings.md, what it shows): the free space is
 * read with the list and again only when the list changes or the tab comes to the front. Room reads
 * the list again on every write to a table its query reads, the stations table too, which lists of
 * stations fetched write; a list read again as it was reads no free space. Run on the real database
 * and the real view model.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class RecordingsReadsTest {
    @get:Rule val rig = DataTestRig(recordStatements = true)
    private val database = rig.database
    private val main = Executors.newSingleThreadExecutor()

    /** The state's collector, as the screen's, on the main dispatcher. */
    private val collecting = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val freeSpaceReads = AtomicInteger()
    private val fake = FakeRadioPlayer()
    private lateinit var model: RecordingsViewModel
    private var recordingId = 0L

    @Before
    fun fill() = runBlocking {
        // The view model's scope runs on one thread of its own, as on the phone's main thread,
        // while Room works on its own threads.
        Dispatchers.setMain(main.asCoroutineDispatcher())
        database.stationDao().upsert(listOf(stationRow(1)))
        recordingId =
            rig.recordings.add(
                testStationId(1),
                Instant.parse("2026-12-06T18:00:00Z"),
                RecordingFormat.Mp3,
                RecordingPlace.Phone,
                PHONE_VOLUME,
                "content://media/1",
                "a.mp3",
            )
        val player =
            object : RadioPlayer by fake {
                override suspend fun recordingStorage(): RecordingStorage {
                    freeSpaceReads.incrementAndGet()
                    return fake.recordingStorage()
                }
            }
        model = RecordingsViewModel(rig.recordings, player)
    }

    /**
     * Ends the work on the main dispatcher and waits for it before the dispatcher is reset, as
     * kotlinx-coroutines-test fails a reset that meets a dispatch from Room's threads. The data rig
     * closes the database after.
     */
    @After
    fun close() {
        collecting.stopAndJoin("The state's collector")
        model.viewModelScope.stopAndJoin("The view model's work")
        Dispatchers.resetMain()
        main.shutdown()
        check(main.awaitTermination(10, TimeUnit.SECONDS)) { "The main thread still runs" }
    }

    @Test
    fun aWriteThatLeavesTheListAsItWasReadsNoFreeSpace() = runBlocking {
        collecting.launch { model.state.collect {} }
        await("the list") { model.state.value.list is ListState.Showing }
        val reads = listReads()
        assertEquals("free space reads with the first list", 1, freeSpaceReads.get())

        // Another station stored, as a fetched list does: Room reads the list again, as it was.
        database.stationDao().upsert(listOf(stationRow(2)))
        await("the list read again after a station was written") { listReads() == reads + 1 }
        // The recording grows, as every 30 seconds while it is made: the list changes. Once the
        // state shows it, the list read for the station's write has been handled before it.
        rig.recordings.update(
            recordingId,
            1.minutes,
            1_000_000,
            "content://media/1",
            "a.mp3",
            inProgress = true,
        )
        await("the longer recording") {
            val list = model.state.value.list as? ListState.Showing
            list?.items?.inProgress?.duration == 1.minutes
        }

        assertEquals(
            "free space read again for a write that left the list as it was",
            2,
            freeSpaceReads.get(),
        )
    }

    /** The tab coming to the front reads the storage once, and the list not at all. */
    @Test
    fun comingToTheFrontReadsTheStorageOnceAndNoList() = runBlocking {
        collecting.launch { model.state.collect {} }
        await("the list") { model.state.value.list is ListState.Showing }
        val reads = listReads()

        fake.freeSpace = 40_000_000_000
        model.readStorage()
        await("the free space read again") {
            val list = model.state.value.list as? ListState.Showing
            list?.items?.storage?.freeBytes == 40_000_000_000
        }

        assertEquals("storage reads", 2, freeSpaceReads.get())
        assertEquals("list reads", reads, listReads())
    }

    private fun listReads() = rig.statements.count { it.startsWith(RecordingDao.RECORDINGS) }

    /** Waits for [condition], checked again and again; a guard ends a test that hangs. */
    private fun await(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
        while (!condition()) {
            check(System.nanoTime() < end) { "Gave up waiting for $what" }
            Thread.sleep(5)
        }
    }
}

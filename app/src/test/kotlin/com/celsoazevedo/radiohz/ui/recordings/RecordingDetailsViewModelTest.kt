package com.celsoazevedo.radiohz.ui.recordings

import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer.Command
import com.celsoazevedo.radiohz.playback.PHONE_VOLUME
import com.celsoazevedo.radiohz.playback.RadioPlayer
import com.celsoazevedo.radiohz.playback.RecordingStorage
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.ui.components.ScreenMessage
import com.celsoazevedo.radiohz.ui.theme.Motion
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * A recording's details page's logic (docs/features/recordings.md, a recording's details), against
 * the app graph's fakes: what it shows of the recording, its storage and its file, when it waits
 * for them, Delete, and the page closing once the recording has gone.
 *
 * The file is read on Dispatchers.IO, a real thread, so a test waits for it in real time
 * ([settle]); the wait while the page is unseen is a timeout on the test's virtual clock.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RecordingDetailsViewModelTest {
    private val graph = TestAppGraph().withSampleData()
    private val recording = SampleData.recordingAac
    private val stereo = AudioDetails(sampleRate = 44_100, channels = 2)

    /** Every recording whose file was read, in order. */
    private val read = CopyOnWriteArrayList<Recording>()

    /** Every state the page was given, in order. */
    private val seen = CopyOnWriteArrayList<RecordingDetailsState>()

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /**
     * A view model for [id] whose state is collected as the page does, until the test ends; its
     * file reads give [audio] once [gate], if given, opens.
     */
    private fun TestScope.model(
        id: Long = recording.id,
        player: RadioPlayer = graph.player,
        gate: () -> CountDownLatch? = { null },
        audio: AudioDetails? = stereo,
    ): RecordingDetailsViewModel {
        val model =
            RecordingDetailsViewModel(id, graph.recordings, player) {
                read += it
                gate()?.await()
                audio
            }
        backgroundScope.launch { model.state.collect { seen += it } }
        return model
    }

    /** Runs what is due until [done] holds, while a read on another thread comes back. */
    private fun TestScope.settle(
        model: RecordingDetailsViewModel,
        done: (RecordingDetailsState) -> Boolean,
    ) {
        val end = System.nanoTime() + 5_000_000_000L
        while (true) {
            runCurrent()
            if (done(model.state.value)) return
            check(System.nanoTime() < end) { "Still ${model.state.value}" }
            Thread.sleep(2)
        }
    }

    private fun RecordingDetailsViewModel.showing(): RecordingDetails? =
        (state.value.content as? DetailsContent.Showing)?.details

    private fun TestScope.settled(model: RecordingDetailsViewModel) =
        settle(model) { (it.content as? DetailsContent.Showing)?.details?.audio != null }

    // States

    @Test
    fun loadingUntilTheIndexIsRead() = runTest {
        graph.recordingIndex.reads.value = Reads.Hang
        val model = model()
        runCurrent()

        assertEquals(RecordingDetailsState(), model.state.value)
    }

    /**
     * While the page is still unseen it waits for the storage and the file, so that its first frame
     * shows the recording whole, sample rate and channels included.
     */
    @Test
    fun theRecordingShowsWholeWithItsStorageAndItsFile() = runTest {
        val model = model()
        settled(model)

        assertEquals(RecordingDetails(recording, reachable = true, stereo), model.showing())
        assertEquals(
            "The first details shown are whole",
            listOf(RecordingDetails(recording, true, stereo)),
            seen.mapNotNull { (it.content as? DetailsContent.Showing)?.details },
        )
        assertEquals(listOf(recording), read)
    }

    @Test
    fun aFileThatCannotBeReadLeavesTheAudioOut() = runTest {
        val model = model(audio = null)
        settle(model) { it.content is DetailsContent.Showing }

        assertEquals(RecordingDetails(recording, reachable = true, audio = null), model.showing())
    }

    /** The recording in progress is not read: its file is still being written. */
    @Test
    fun theRecordingInProgressIsNotRead() = runTest {
        val model = model(SampleData.recordingInProgress.id)
        settle(model) { it.content is DetailsContent.Showing }

        assertEquals(
            RecordingDetails(SampleData.recordingInProgress, reachable = true, audio = null),
            model.showing(),
        )
        assertEquals(emptyList<Recording>(), read)
    }

    /** A recording whose storage is not there is shown so, and its file is not read. */
    @Test
    fun aRecordingOnStorageThatIsNotThereIsNotReachableAndNotRead() = runTest {
        graph.recordingIndex.put(SampleData.recordingOnSdCard)
        val model = model(SampleData.recordingOnSdCard.id)
        settle(model) { it.content is DetailsContent.Showing }

        assertEquals(
            RecordingDetails(SampleData.recordingOnSdCard, reachable = false, audio = null),
            model.showing(),
        )
        assertEquals(emptyList<Recording>(), read)
    }

    @Test
    fun aRecordingOnStorageThatIsThereIsReachable() = runTest {
        graph.recordingIndex.put(SampleData.recordingOnSdCard)
        graph.player.storage =
            RecordingStorage(volumes = setOf(PHONE_VOLUME, SampleData.SD_CARD_VOLUME))
        val model = model(SampleData.recordingOnSdCard.id)
        settled(model)

        assertEquals(true, model.showing()?.reachable)
    }

    /** Storage that cannot be read is taken as there, as Recordings takes it. */
    @Test
    fun storageThatCannotBeReadIsTakenAsThere() = runTest {
        val player =
            object : RadioPlayer by graph.player {
                override suspend fun recordingStorage(): RecordingStorage = throw IOException()
            }
        val model = model(player = player)
        settled(model)

        assertEquals(RecordingDetails(recording, reachable = true, stereo), model.showing())
    }

    @Test
    fun anIndexThatCannotBeReadIsTheErrorStateAndRetryReadsAgain() = runTest {
        graph.recordingIndex.reads.value = Reads.Fail
        val model = model()
        runCurrent()
        assertEquals(DetailsContent.Error, model.state.value.content)

        graph.recordingIndex.reads.value = Reads.Answer
        model.retry()
        settled(model)

        assertEquals(RecordingDetails(recording, true, stereo), model.showing())
    }

    /** The recording is read again as it changes, with its storage and its file. */
    @Test
    fun aChangedRecordingIsReadAgain() = runTest {
        val model = model(SampleData.recordingInProgress.id)
        settle(model) { it.content is DetailsContent.Showing }

        graph.recordingIndex.update(
            SampleData.recordingInProgress.id,
            13.minutes,
            12_500_000,
            SampleData.recordingInProgress.uri,
            "recording-1003.mp3",
            inProgress = false,
        )
        settled(model)

        val details = checkNotNull(model.showing())
        assertEquals(false, details.recording.inProgress)
        assertEquals(12_500_000, details.recording.sizeBytes)
        assertEquals(stereo, details.audio)
    }

    // A read that is slow (the slow-read rule)

    /**
     * A read slower than the time the page is unseen ([Motion.PAGE_UNSEEN_MILLIS]) holds it back no
     * longer: it shows what the index holds, and the rest once read, rows opening for it.
     */
    @Test
    fun aSlowReadHoldsThePageBackOnlyWhileItIsUnseen() = runTest {
        val slow = CountDownLatch(1)
        val model = model(gate = { slow })
        runCurrent()
        assertEquals(DetailsContent.Loading, model.state.value.content)

        advanceTimeBy(Motion.PAGE_UNSEEN_MILLIS + 1)
        runCurrent()
        assertEquals(RecordingDetails(recording, reachable = null, audio = null), model.showing())

        slow.countDown()
        settled(model)
        assertEquals(RecordingDetails(recording, reachable = true, stereo), model.showing())
    }

    /**
     * Once the page has shown, a change is shown at once, with what was read before, as when the
     * media store is busy just after another recording is deleted; what is read comes after.
     */
    @Test
    fun onceThePageHasShownAChangeShowsAtOnceWithWhatWasReadBefore() = runTest {
        var gate: CountDownLatch? = null
        val model = model(gate = { gate })
        settled(model)
        // The page has been on screen longer than it stays unseen.
        Thread.sleep(Motion.PAGE_UNSEEN_MILLIS + 20)
        val slow = CountDownLatch(1)
        gate = slow

        graph.recordingIndex.update(
            recording.id,
            recording.duration,
            24_000_000,
            recording.uri,
            recording.fileName,
            inProgress = false,
        )
        runCurrent()

        val known = checkNotNull(model.showing())
        assertEquals(24_000_000, known.recording.sizeBytes)
        assertEquals(true, known.reachable)
        assertEquals(stereo, known.audio)

        slow.countDown()
        settle(model) { read.size == 2 }
    }

    // Delete, and the page closing

    @Test
    fun deleteDeletesThroughThePlayerAndThePageLeavesSayingSo() = runTest {
        val model = model()
        settled(model)

        model.delete()
        runCurrent()

        assertEquals(listOf(Command.DeleteRecording(recording.id)), graph.player.commands)
        assertEquals(Leaving.Deleted, model.state.value.leaving)
        assertTrue(graph.recordingIndex.current.none { it.id == recording.id })
    }

    @Test
    fun aDeleteThatFailsSaysSoAndThePageStays() = runTest {
        val player =
            object : RadioPlayer by graph.player {
                override suspend fun deleteRecording(recordingId: Long) = throw IOException()
            }
        val model = model(player = player)
        settled(model)

        model.delete()
        runCurrent()

        assertEquals(ScreenMessage.Text(R.string.change_failed), model.state.value.message)
        assertNull(model.state.value.leaving)
        model.messageShown()
        runCurrent()
        assertNull(model.state.value.message)
    }

    /**
     * A recording gone otherwise, as after Settings' Delete recordings, closes the page silently.
     */
    @Test
    fun aRecordingGoneOtherwiseClosesThePageSayingNothing() = runTest {
        val model = model()
        settled(model)

        graph.recordingIndex.remove(recording.id)
        runCurrent()

        assertEquals(DetailsContent.Gone, model.state.value.content)
        assertEquals(Leaving.Gone, model.state.value.leaving)
        assertNull(model.state.value.message)
    }
}

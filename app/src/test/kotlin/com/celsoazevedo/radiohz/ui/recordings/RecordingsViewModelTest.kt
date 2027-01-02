package com.celsoazevedo.radiohz.ui.recordings

import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer.Command
import com.celsoazevedo.radiohz.playback.PHONE_VOLUME
import com.celsoazevedo.radiohz.playback.PlayerProgress
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.RadioPlayer
import com.celsoazevedo.radiohz.playback.RecordingStorage
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.ui.components.RecordedSoFar
import com.celsoazevedo.radiohz.ui.components.ScreenMessage
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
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

/** The Recordings tab's logic, against the app graph's fakes (docs/testing.md, view models). */
@OptIn(ExperimentalCoroutinesApi::class)
class RecordingsViewModelTest {
    private val graph = TestAppGraph().withSampleData()

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** A view model whose state is collected as the screen does, until the test ends. */
    private fun TestScope.model(player: RadioPlayer = graph.player): RecordingsViewModel {
        val model = RecordingsViewModel(graph.recordings, player)
        backgroundScope.launch { model.state.collect {} }
        return model
    }

    private fun RecordingsViewModel.list(): RecordingsList =
        (state.value.list as ListState.Showing).items

    // States

    @Test
    fun loadingUntilTheListIsRead() = runTest {
        graph.recordingIndex.reads.value = Reads.Hang
        val model = model()
        runCurrent()

        assertEquals(RecordingsState(), model.state.value)
    }

    @Test
    fun noRecordingsIsEmpty() = runTest {
        val graph = TestAppGraph()
        val model = RecordingsViewModel(graph.recordings, graph.player)
        backgroundScope.launch { model.state.collect {} }
        runCurrent()

        assertEquals(ListState.Empty, model.state.value.list)
    }

    @Test
    fun theListHasTheRecordingInProgressThenTheSavedOnesNewestFirst() = runTest {
        val model = model()
        runCurrent()

        assertEquals(
            RecordingsList(
                inProgress = SampleData.recordingInProgress,
                saved = listOf(SampleData.recordingAac, SampleData.recordingLongName),
                storage = RecordingStorage(freeBytes = 41_000_000_000),
            ),
            model.list(),
        )
    }

    @Test
    fun withNothingInProgressOnlySavedOnesAreListed() = runTest {
        graph.recordingIndex.remove(SampleData.recordingInProgress.id)
        val model = model()
        runCurrent()

        assertNull(model.list().inProgress)
        assertEquals(2, model.list().saved.size)
    }

    @Test
    fun aReadThatFailsIsTheErrorStateAndRetryReadsAgain() = runTest {
        graph.recordingIndex.reads.value = Reads.Fail
        val model = model()
        runCurrent()
        assertEquals(ListState.Error, model.state.value.list)

        graph.recordingIndex.reads.value = Reads.Answer
        model.retry()
        runCurrent()

        assertEquals(SampleData.recordingInProgress, model.list().inProgress)
    }

    @Test
    fun theFreeSpaceIsReadAgainWhenTheListChanges() = runTest {
        val model = model()
        runCurrent()
        graph.player.freeSpace = 40_000_000_000

        graph.recordingIndex.update(
            SampleData.recordingInProgress.id,
            13.minutes,
            12_500_000,
            SampleData.recordingInProgress.uri,
            "recording.mp3",
            inProgress = true,
        )
        runCurrent()

        assertEquals(40_000_000_000, model.list().storage?.freeBytes)
        assertEquals(13.minutes, model.list().inProgress?.duration)
    }

    @Test
    fun freeSpaceThatCannotBeReadIsLeftOut() = runTest {
        val player =
            object : RadioPlayer by graph.player {
                override suspend fun recordingStorage(): RecordingStorage = throw IOException()
            }
        val model = model(player)
        runCurrent()

        assertNull(model.list().storage)
        assertEquals(2, model.list().saved.size)
    }

    @Test
    fun theSavedRecordingLoadedInThePlayerIsKnownWithWhetherItPlays() = runTest {
        val model = model()
        graph.player.state.value = SampleData.playingRecording
        runCurrent()
        assertEquals(
            LoadedRecording(SampleData.recordingAac.id, playing = true, failed = false),
            model.state.value.loaded,
        )

        graph.player.state.value = SampleData.playingRecording.copy(status = PlayerStatus.Paused)
        runCurrent()
        assertEquals(
            LoadedRecording(SampleData.recordingAac.id, playing = false, failed = false),
            model.state.value.loaded,
        )

        graph.player.state.value = SampleData.playingRecording.copy(status = PlayerStatus.Error)
        runCurrent()
        assertEquals(
            LoadedRecording(SampleData.recordingAac.id, playing = false, failed = true),
            model.state.value.loaded,
        )

        graph.player.state.value = SampleData.playing
        runCurrent()
        assertNull(model.state.value.loaded)
    }

    @Test
    fun theTickingValuesComeFromThePlayersProgress() = runTest {
        val model = model()
        graph.player.state.value = SampleData.playingRecording
        graph.player.progress.value =
            PlayerProgress(
                position = 16.minutes + 42.seconds,
                recorded = 13.minutes,
                recordedBytes = 12_500_000,
            )

        assertEquals(16.minutes + 42.seconds, model.position(SampleData.recordingAac).first())
        assertEquals(RecordedSoFar(13.minutes, 12_500_000), model.recorded.first())
    }

    // Totals

    @Test
    fun theTotalsCountEveryRecordingWithTheOneInProgress() {
        val list =
            RecordingsList(
                SampleData.recordingInProgress,
                listOf(SampleData.recordingAac, SampleData.recordingLongName),
            )

        assertEquals(
            Totals(
                bytes = 12_300_000 + 23_160_000 + 191_000_000L,
                files = 3,
                duration =
                    (12.minutes + 48.seconds) +
                        (32.minutes + 10.seconds) +
                        (133.minutes + 2.seconds),
            ),
            list.totals(live = null),
        )
    }

    @Test
    fun theTotalsTakeThePlayersLiveCountForTheRecordingInProgress() {
        val list = RecordingsList(SampleData.recordingInProgress, listOf(SampleData.recordingAac))

        val totals = list.totals(RecordedSoFar(14.minutes, 14_000_000))

        assertEquals(23_160_000 + 14_000_000L, totals.bytes)
        assertEquals(14.minutes + 32.minutes + 10.seconds, totals.duration)
        assertEquals(2, totals.files)
    }

    @Test
    fun theTotalsOfSavedRecordingsAlone() {
        val totals =
            RecordingsList(null, listOf(SampleData.recordingAac))
                .totals(RecordedSoFar(9.minutes, 1))

        assertEquals(Totals(23_160_000, 1, 32.minutes + 10.seconds), totals)
    }

    @Test
    fun theRecordingInProgressShowsTheLargerOfItsRowAndThePlayersCount() {
        val row = SampleData.recordingInProgress

        assertEquals(RecordedSoFar(row.duration, row.sizeBytes), row.soFar(null))
        // Not recording, the player counts zero: the row's values stay.
        assertEquals(
            RecordedSoFar(row.duration, row.sizeBytes),
            row.soFar(RecordedSoFar(Duration.ZERO, 0)),
        )
        assertEquals(
            RecordedSoFar(row.duration + 20.seconds, row.sizeBytes + 300_000),
            row.soFar(RecordedSoFar(row.duration + 20.seconds, row.sizeBytes + 300_000)),
        )
    }

    // Actions

    @Test
    fun creatingTheModelDropsRecordingsWhoseFileHasGoneOnce() = runTest {
        graph.player.missingRecordings += SampleData.recordingLongName.id
        val model = model()
        runCurrent()

        assertEquals(listOf(Command.RemoveMissingRecordings), graph.player.commands)
        assertEquals(listOf(SampleData.recordingAac), model.list().saved)
    }

    @Test
    fun aFailureToDropMissingRecordingsLeavesTheListAndSaysNothing() = runTest {
        val player =
            object : RadioPlayer by graph.player {
                override suspend fun removeMissingRecordings() = throw IOException()
            }
        val model = model(player)
        runCurrent()

        assertEquals(2, model.list().saved.size)
        assertNull(model.state.value.message)
    }

    @Test
    fun playOnARecordingNotLoadedGoesThroughTheSharedPlayerAction() = runTest {
        val model = model()
        val played = mutableListOf<Long>()

        model.playOrPause(SampleData.recordingAac.id) { played += it }

        assertEquals(listOf(SampleData.recordingAac.id), played)
        assertEquals(emptyList<Command>(), graph.player.commands)
    }

    @Test
    fun playOrPauseOnTheRecordingLoadedPausesOrPlaysOn() = runTest {
        val model = model()
        val played = mutableListOf<Long>()
        graph.player.state.value = SampleData.playingRecording

        model.playOrPause(SampleData.recordingAac.id) { played += it }
        graph.player.state.value = SampleData.playingRecording.copy(status = PlayerStatus.Paused)
        model.playOrPause(SampleData.recordingAac.id) { played += it }

        assertEquals(listOf(Command.Pause, Command.Play), graph.player.commands)
        assertEquals(emptyList<Long>(), played)
    }

    @Test
    fun playOnAnotherRecordingThanTheOneLoadedLoadsIt() = runTest {
        val model = model()
        val played = mutableListOf<Long>()
        graph.player.state.value = SampleData.playingRecording

        model.playOrPause(SampleData.recordingLongName.id) { played += it }

        assertEquals(listOf(SampleData.recordingLongName.id), played)
    }

    @Test
    fun seekingMovesTheRecordingLoadedWithinItsLength() = runTest {
        val model = model()
        graph.player.state.value = SampleData.playingRecording
        val recording = SampleData.recordingAac

        model.seekTo(recording, 10.minutes)
        model.seekTo(recording, 2.hours)
        model.seekTo(recording, (-5).seconds)

        assertEquals(
            listOf(
                Command.SeekTo(10.minutes),
                Command.SeekTo(recording.duration),
                Command.SeekTo(Duration.ZERO),
            ),
            graph.player.commands,
        )
    }

    @Test
    fun seekingARecordingNotLoadedDoesNothing() = runTest {
        val model = model()
        graph.player.state.value = SampleData.playingRecording

        model.seekTo(SampleData.recordingLongName, 10.minutes)
        model.skip(SampleData.recordingLongName, 10.seconds)

        assertEquals(emptyList<Command>(), graph.player.commands)
    }

    @Test
    fun theTenSecondButtonsMoveFromThePositionWithinTheLength() = runTest {
        val model = model()
        val recording = SampleData.recordingAac
        graph.player.state.value = SampleData.playingRecording
        graph.player.progress.value = PlayerProgress(position = 16.minutes + 42.seconds)

        model.skip(recording, (-10).seconds)
        model.skip(recording, 10.seconds)
        graph.player.progress.value = PlayerProgress(position = 4.seconds)
        model.skip(recording, (-10).seconds)
        // The player's estimate may pass the stored length; forward stays at the end.
        graph.player.progress.value = PlayerProgress(position = recording.duration + 3.seconds)
        model.skip(recording, 10.seconds)

        assertEquals(
            listOf(
                Command.SeekTo(16.minutes + 32.seconds),
                Command.SeekTo(16.minutes + 52.seconds),
                Command.SeekTo(Duration.ZERO),
                Command.SeekTo(recording.duration),
            ),
            graph.player.commands,
        )
    }

    @Test
    fun deleteGoesThroughThePlayerAndTheRowGoes() = runTest {
        val model = model()
        runCurrent()

        model.delete(SampleData.recordingAac.id)
        runCurrent()

        assertEquals(
            listOf(Command.DeleteRecording(SampleData.recordingAac.id)),
            graph.player.commands.filterIsInstance<Command.DeleteRecording>(),
        )
        assertEquals(listOf(SampleData.recordingLongName), model.list().saved)
        assertEquals(
            ScreenMessage.Text(R.string.recordings_delete_message),
            model.state.value.message,
        )
    }

    @Test
    fun aFailedDeleteSaysSoUntilTheMessageIsShown() = runTest {
        val player =
            object : RadioPlayer by graph.player {
                override suspend fun deleteRecording(recordingId: Long) = throw IOException()
            }
        val model = model(player)
        runCurrent()

        model.delete(SampleData.recordingAac.id)
        runCurrent()
        assertEquals(ScreenMessage.Text(R.string.change_failed), model.state.value.message)
        assertEquals(2, model.list().saved.size)

        model.messageShown()
        runCurrent()
        assertNull(model.state.value.message)
    }

    // Selecting (docs/features/recordings.md, selecting).

    @Test
    fun pressAndHoldSelectsARecordingAndTapsAddOrLeaveOut() = runTest {
        val model = model()
        runCurrent()

        model.select(SampleData.recordingAac.id)
        model.toggle(SampleData.recordingLongName.id)
        runCurrent()
        assertEquals(
            setOf(SampleData.recordingAac.id, SampleData.recordingLongName.id),
            model.state.value.selected,
        )

        model.toggle(SampleData.recordingAac.id)
        model.toggle(SampleData.recordingLongName.id)
        runCurrent()
        assertEquals(emptySet<Long>(), model.state.value.selected)
    }

    /** Select all is every saved recording; the one in progress cannot be selected. */
    @Test
    fun selectAllLeavesOutTheRecordingInProgress() = runTest {
        val model = model()
        runCurrent()
        model.select(SampleData.recordingAac.id)

        model.selectAll()
        runCurrent()

        assertEquals(
            setOf(SampleData.recordingAac.id, SampleData.recordingLongName.id),
            model.state.value.selected,
        )
        model.endSelection()
        runCurrent()
        assertEquals(emptySet<Long>(), model.state.value.selected)
    }

    /**
     * One left in progress on storage that went is never selected, and so never deleted: its row is
     * what its file is recovered by once the storage is back.
     */
    @Test
    fun aRecordingLeftInProgressOnStorageThatWentCannotBeSelectedNorDeleted() = runTest {
        val card = SampleData.recordingOnSdCard
        val left = card.copy(id = 7, inProgress = true)
        graph.recordingIndex.put(card, left)
        val model = model()
        runCurrent()

        model.select(left.id)
        runCurrent()
        assertEquals(emptySet<Long>(), model.state.value.selected)

        model.select(card.id)
        model.toggle(left.id)
        runCurrent()
        assertEquals(setOf(card.id), model.state.value.selected)

        model.selectAll()
        runCurrent()
        val saved = setOf(SampleData.recordingAac.id, card.id, SampleData.recordingLongName.id)
        assertEquals(saved, model.state.value.selected)

        model.deleteSelected()
        runCurrent()
        assertEquals(
            saved.map { Command.DeleteRecording(it) }.toSet(),
            graph.player.commands.filterIsInstance<Command.DeleteRecording>().toSet(),
        )
        assertEquals(listOf(left), model.list().saved)
    }

    /** Deleting what is selected goes through the player, one recording at a time. */
    @Test
    fun deletingTheRecordingsSelectedGoesThroughThePlayer() = runTest {
        val model = model()
        runCurrent()
        model.select(SampleData.recordingAac.id)
        model.toggle(SampleData.recordingLongName.id)
        runCurrent()

        model.deleteSelected()
        runCurrent()

        assertEquals(
            setOf(
                Command.DeleteRecording(SampleData.recordingAac.id),
                Command.DeleteRecording(SampleData.recordingLongName.id),
            ),
            graph.player.commands.filterIsInstance<Command.DeleteRecording>().toSet(),
        )
        assertEquals(emptySet<Long>(), model.state.value.selected)
        assertEquals(listOf(SampleData.recordingInProgress), graph.recordingIndex.current)
        assertEquals(
            ScreenMessage.Count(R.plurals.recordings_delete_selected_message, 2),
            model.state.value.message,
        )
    }

    /** Deleting what is selected that fails says so, and not that the recordings were deleted. */
    @Test
    fun aFailedDeleteOfTheRecordingsSelectedSaysSo() = runTest {
        val player =
            object : RadioPlayer by graph.player {
                override suspend fun deleteRecording(recordingId: Long) = throw IOException()
            }
        val model = model(player)
        runCurrent()
        model.select(SampleData.recordingAac.id)
        runCurrent()

        model.deleteSelected()
        runCurrent()

        assertEquals(ScreenMessage.Text(R.string.change_failed), model.state.value.message)
        assertEquals(2, model.list().saved.size)
    }

    /** A recording deleted elsewhere, as by its own menu, leaves the selection. */
    @Test
    fun aRecordingThatGoesLeavesTheSelection() = runTest {
        val model = model()
        runCurrent()
        model.select(SampleData.recordingAac.id)
        model.toggle(SampleData.recordingLongName.id)
        runCurrent()

        model.delete(SampleData.recordingAac.id)
        runCurrent()

        assertEquals(setOf(SampleData.recordingLongName.id), model.state.value.selected)
    }

    /**
     * A recording on storage that is not there is listed among the saved ones, as not reachable;
     * one left in progress there too, never as the recording in progress.
     */
    @Test
    fun recordingsOnStorageThatIsNotThereAreListedAsSavedAndNotReachable() = runTest {
        val card = SampleData.recordingOnSdCard
        val left = card.copy(id = 7, inProgress = true, startedAt = SampleData.NOW)
        graph.recordingIndex.remove(SampleData.recordingInProgress.id)
        graph.recordingIndex.put(card, left)
        val model = model()
        runCurrent()

        val list = model.list()
        assertNull(list.inProgress)
        assertEquals(
            listOf(left, SampleData.recordingAac, card, SampleData.recordingLongName),
            list.saved,
        )
        assertFalse(list.reachable(card))
        assertFalse(list.reachable(left))
        assertTrue(list.reachable(SampleData.recordingAac))

        graph.player.storage =
            RecordingStorage(volumes = setOf(PHONE_VOLUME, SampleData.SD_CARD_VOLUME))
        graph.recordingIndex.remove(left.id)
        runCurrent()
        assertTrue(model.list().reachable(card))
    }

    /** A tap on a recording on storage that is not there says what to connect. */
    @Test
    fun aTapOnARecordingOnStorageThatIsNotThereSaysWhatToConnect() = runTest {
        val model = model()
        val card = SampleData.recordingOnSdCard
        val expected =
            mapOf(
                RecordingPlace.SdCard to R.string.recordings_insert_sd_card,
                RecordingPlace.UsbDrive to R.string.recordings_connect_usb_drive,
                RecordingPlace.Folder to R.string.recordings_connect_storage,
            )

        for ((place, message) in expected) {
            model.notReachable(card.copy(place = place))
            runCurrent()
            assertEquals("$place", ScreenMessage.Text(message), model.state.value.message)
            model.messageShown()
        }
    }
}

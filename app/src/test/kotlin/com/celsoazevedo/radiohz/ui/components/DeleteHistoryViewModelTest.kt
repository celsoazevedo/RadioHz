package com.celsoazevedo.radiohz.ui.components

import androidx.lifecycle.SavedStateHandle
import androidx.paging.testing.asSnapshot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.HistoryRepository
import com.celsoazevedo.radiohz.data.model.StationConversion
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer.Command
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.throughAParcel
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
 * Delete history (docs/features/history.md, delete history), shared by History and Settings: the
 * window with everything ticked, the question, what each choice deletes and what it keeps, the
 * message, a failure, and the window kept through Android ending the process. Robolectric runs it,
 * for the parcel a saved state goes through.
 */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalCoroutinesApi::class)
class DeleteHistoryViewModelTest {
    private val graph = TestAppGraph().withSampleData()

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.model(
        history: HistoryRepository = graph.history,
        savedState: SavedStateHandle = SavedStateHandle(),
    ): DeleteHistoryViewModel {
        val model = DeleteHistoryViewModel(history, graph.recordings, graph.player, savedState)
        runCurrent()
        return model
    }

    private val savedRecordings = SampleData.recordings.filterNot { it.inProgress }

    @Test
    fun opensWithEverythingTickedAndAsksBeforeDeleting() = runTest {
        val model = model()
        assertNull(model.state.value.step)

        model.choose(HistoryParts(listening = false, tracks = false, recordings = false))
        model.open()
        runCurrent()
        assertEquals(DeleteHistoryStep.Choosing, model.state.value.step)
        assertEquals(HistoryParts(), model.state.value.parts)

        model.next()
        runCurrent()
        assertEquals(DeleteHistoryStep.Confirming, model.state.value.step)
        assertEquals(4, graph.history.sessions().asSnapshot().size)
    }

    @Test
    fun withNothingTickedDeleteDoesNotAsk() = runTest {
        val model = model()
        model.open()
        model.choose(HistoryParts(listening = false, tracks = false, recordings = false))

        model.next()
        runCurrent()

        assertEquals(DeleteHistoryStep.Choosing, model.state.value.step)
    }

    @Test
    fun cancelDeletesNothing() = runTest {
        val model = model()
        model.open()
        model.next()

        model.close()
        runCurrent()

        assertNull(model.state.value.step)
        assertEquals(4, graph.history.sessions().asSnapshot().size)
        assertEquals(5, graph.history.tracks(null).asSnapshot().size)
        assertEquals(emptyList<Command>(), graph.player.commands)
        assertNull(model.state.value.message)
    }

    /** What is playing now (its session) and the recording in progress are kept. */
    @Test
    fun everythingTickedKeepsTheSessionAndTheRecordingInProgress() = runTest {
        val model = model()
        model.open()
        model.next()

        model.confirm()
        runCurrent()

        assertNull(model.state.value.step)
        assertEquals(
            listOf(SampleData.sessionInProgress.id),
            graph.history.sessions().asSnapshot().map { it.id },
        )
        assertEquals(emptyList<Any>(), graph.history.tracks(null).asSnapshot())
        assertEquals(
            savedRecordings.map { Command.DeleteRecording(it.id) } +
                Command.ForgetStationConversions,
            graph.player.commands,
        )
        assertEquals(listOf(SampleData.recordingInProgress), graph.recordingIndex.current)
        assertEquals(R.string.history_deleted, model.state.value.message)
    }

    @Test
    fun listeningHistoryAloneKeepsTheTracksAndTheRecordings() = runTest {
        val model = model()
        model.open()
        model.choose(HistoryParts(listening = true, tracks = false, recordings = false))
        model.next()

        model.confirm()
        runCurrent()

        assertEquals(1, graph.history.sessions().asSnapshot().size)
        assertEquals(5, graph.history.tracks(null).asSnapshot().size)
        assertEquals(
            listOf<Command>(Command.ForgetStationConversions),
            graph.player.commands,
        )
    }

    /**
     * What the recorder learned of stations says which were recorded: it goes, the counts of
     * messages with it, with listening history or recordings ticked, and stays with tracks alone.
     */
    @Test
    fun whatTheRecorderLearnedGoesWithListeningHistoryOrRecordings() = runTest {
        val learned =
            listOf(
                StationConversion(SampleData.harbourJazz.id, changedAt = SampleData.NOW),
                StationConversion(SampleData.meadowTalk.id, conversionMessages = 1),
            )
        val model = model()
        val eitherWay = listOf(true, false)
        for (listening in eitherWay) for (tracks in eitherWay) for (recordings in eitherWay) {
            val parts = HistoryParts(listening, tracks, recordings)
            if (!parts.any) continue
            learned.forEach { graph.recordingIndex.saveConversion(it) }
            model.open()
            model.choose(parts)
            model.next()

            model.confirm()
            runCurrent()

            assertEquals(
                "$parts",
                if (listening || recordings) emptyList() else learned,
                graph.recordingIndex.conversions(),
            )
        }
    }

    @Test
    fun tracksAloneKeepTheSessions() = runTest {
        val model = model()
        model.open()
        model.choose(HistoryParts(listening = false, tracks = true, recordings = false))
        model.next()

        model.confirm()
        runCurrent()

        assertEquals(4, graph.history.sessions().asSnapshot().size)
        assertEquals(emptyList<Any>(), graph.history.tracks(null).asSnapshot())
    }

    @Test
    fun recordingsAloneKeepTheHistory() = runTest {
        val model = model()
        model.open()
        model.choose(HistoryParts(listening = false, tracks = false, recordings = true))
        model.next()

        model.confirm()
        runCurrent()

        assertEquals(4, graph.history.sessions().asSnapshot().size)
        assertEquals(5, graph.history.tracks(null).asSnapshot().size)
        assertEquals(listOf(SampleData.recordingInProgress), graph.recordingIndex.current)
    }

    @Test
    fun aFailedDeleteSaysTheChangeCouldNotBeMade() = runTest {
        val failing =
            object : HistoryRepository by graph.history {
                override suspend fun clearSessions() = throw IOException()
            }
        val model = model(history = failing)
        model.open()
        model.next()

        model.confirm()
        runCurrent()

        assertEquals(R.string.change_failed, model.state.value.message)
        model.messageShown()
        runCurrent()
        assertNull(model.state.value.message)
    }

    @Test
    fun theWindowAndWhatIsTickedAreKeptWhenAndroidEndsTheProcess() = runTest {
        val savedState = SavedStateHandle()
        val model = model(savedState = savedState)
        model.open()
        model.choose(HistoryParts(listening = false, tracks = true, recordings = true))
        runCurrent()

        val restored = model(savedState = throughAParcel(savedState))

        assertEquals(DeleteHistoryStep.Choosing, restored.state.value.step)
        assertEquals(
            HistoryParts(listening = false, tracks = true, recordings = true),
            restored.state.value.parts,
        )
    }
}

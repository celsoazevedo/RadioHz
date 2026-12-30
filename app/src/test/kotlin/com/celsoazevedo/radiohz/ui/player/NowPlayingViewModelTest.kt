package com.celsoazevedo.radiohz.ui.player

import com.celsoazevedo.radiohz.data.FavouriteRepository
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer.Command
import com.celsoazevedo.radiohz.playback.PlayerProgress
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.SongState
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.ui.components.RecordedSoFar
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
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

/** Now playing's logic, against the app graph's fakes (docs/testing.md, view models). */
@OptIn(ExperimentalCoroutinesApi::class)
class NowPlayingViewModelTest {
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
    private fun TestScope.model(
        favourites: FavouriteRepository = graph.favourites,
    ): NowPlayingViewModel {
        val model = NowPlayingViewModel(graph.player, favourites, graph.settings)
        backgroundScope.launch { model.state.collect {} }
        return model
    }

    private fun NowPlayingViewModel.current() = checkNotNull(state.value)

    @Test
    fun nothingLoadedIsTheEmptyState() = runTest {
        val model = model()
        runCurrent()

        assertEquals(NowPlayingState(), model.current())
    }

    @Test
    fun aStationPlayingWithItsSongAndItsFavouriteState() = runTest {
        graph.player.state.value = SampleData.playing
        val model = model()
        runCurrent()

        val state = model.current()
        assertEquals(SampleData.playing.item, state.item)
        assertEquals(PlayerStatus.Playing, state.status)
        assertEquals(SampleData.playing.song, state.song)
        assertEquals(RecordingState.Available, state.recording)
        // Harbour Jazz is a favourite in the sample data.
        assertEquals(true, state.isFavourite)
    }

    /** The song's picture comes and goes with the player's state. */
    @Test
    fun theSongsPictureIsThePlayers() = runTest {
        val address = "https://pictures.example/cover.jpg"
        graph.player.state.value = SampleData.playing.copy(songArtwork = address)
        val model = model()
        runCurrent()
        assertEquals(address, model.current().songArtwork)

        graph.player.state.value = SampleData.playing
        runCurrent()
        assertEquals(null, model.current().songArtwork)
    }

    @Test
    fun aStationThatIsNotAFavourite() = runTest {
        graph.player.state.value = SampleData.connecting
        val model = model()
        runCurrent()

        assertEquals(false, model.current().isFavourite)
        assertEquals(PlayerStatus.Connecting, model.current().status)
        assertEquals(SongState.NotKnownYet, model.current().song)
        assertEquals(RecordingState.NotKnownYet, model.current().recording)
    }

    @Test
    fun eachStatusAndSongStateIsShownAsThePlayerGivesIt() = runTest {
        graph.player.state.value = SampleData.playing
        val model = model()
        PlayerStatus.entries.forEach { status ->
            graph.player.state.value = SampleData.playing.copy(status = status)
            runCurrent()
            assertEquals(status, model.current().status)
        }
        listOf(SongState.NotKnownYet, SongState.None, SampleData.playing.song).forEach { song ->
            graph.player.state.value = SampleData.playing.copy(song = song)
            runCurrent()
            assertEquals(song, model.current().song)
        }
    }

    @Test
    fun aSavedRecordingHasNoFavouriteState() = runTest {
        graph.player.state.value = SampleData.playingRecording
        val model = model()
        runCurrent()

        assertEquals(SampleData.playingRecording.item, model.current().item)
        assertNull(model.current().isFavourite)
    }

    @Test
    fun thePlayerShowsWhileTheFavouritesAreStillBeingRead() = runTest {
        graph.favourites.reads.value = Reads.Hang
        graph.player.state.value = SampleData.playing
        val model = model()
        runCurrent()

        assertEquals(SampleData.playing.item, model.current().item)
        assertNull(model.current().isFavourite)
    }

    @Test
    fun aFailedReadOfTheFavouritesHidesOnlyTheHeart() = runTest {
        graph.favourites.reads.value = Reads.Fail
        graph.player.state.value = SampleData.playing
        val model = model()
        runCurrent()

        assertEquals(SampleData.playing.item, model.current().item)
        assertNull(model.current().isFavourite)
    }

    @Test
    fun playOrPauseFollowsWhatThePlayerOffers() = runTest {
        val model = model()
        graph.player.state.value = SampleData.playing
        model.playOrPause()
        graph.player.state.value = SampleData.playing.copy(status = PlayerStatus.Paused)
        model.playOrPause()
        graph.player.state.value = SampleData.playing.copy(status = PlayerStatus.Connecting)
        model.playOrPause()

        assertEquals(listOf(Command.Pause, Command.Play, Command.Pause), graph.player.commands)
    }

    @Test
    fun retryIsPlay() = runTest {
        graph.player.state.value = SampleData.playing.copy(status = PlayerStatus.Error)
        val model = model()

        model.retry()

        assertEquals(listOf(Command.Play), graph.player.commands)
    }

    /** At a time, the timer is set to count through pauses; Turn off turns it off. */
    @Test
    fun theSleepTimerIsSetAndTurnedOff() = runTest {
        val model = model()

        model.setSleepTimer(30.minutes, countsThroughPauses = true)
        model.setSleepTimer(null)

        assertEquals(
            listOf(
                Command.SetSleepTimer(30.minutes, countsThroughPauses = true),
                Command.SetSleepTimer(null),
            ),
            graph.player.commands,
        )
    }

    /** After a time, the length is set and kept for the sheet to start with next time. */
    @Test
    fun aLengthAfterATimeIsSetAndKept() = runTest {
        val model = model()
        backgroundScope.launch { model.sleepTimerMinutes.collect {} }
        runCurrent()
        assertEquals(15, model.sleepTimerMinutes.value)

        model.setSleepTimerAfter(50)
        runCurrent()

        assertEquals(listOf(Command.SetSleepTimer(50.minutes)), graph.player.commands)
        assertEquals(50, graph.settings.settings.value.sleepTimerMinutes)
        assertEquals(50, model.sleepTimerMinutes.value)
    }

    @Test
    fun timeIsAddedToTheSleepTimer() = runTest {
        val model = model()

        model.extendSleepTimer(15.minutes)

        assertEquals(listOf(Command.ExtendSleepTimer(15.minutes)), graph.player.commands)
    }

    @Test
    fun theTimeLeftIsReadAtOnce() = runTest {
        val model = model()
        graph.player.progress.value = PlayerProgress(sleepTimerLeft = 29.minutes)

        assertEquals(29.minutes, model.sleepTimerLeftNow())
    }

    @Test
    fun theTickingValuesAreTheirOwnFlowsAndLeaveTheStateAlone() = runTest {
        graph.player.state.value = SampleData.recording.copy(sleepTimerSet = true)
        val model = model()
        val recorded = mutableListOf<RecordedSoFar>()
        val left = mutableListOf<Duration>()
        val states = mutableListOf<NowPlayingState?>()
        backgroundScope.launch { model.recorded.collect { recorded += it } }
        backgroundScope.launch { model.sleepTimerLeft.collect { left += it } }
        backgroundScope.launch { model.state.collect { states += it } }
        runCurrent()
        val statesBefore = states.toList()

        graph.player.progress.value =
            PlayerProgress(
                recorded = 1.seconds,
                recordedBytes = 16_000,
                sleepTimerLeft = 59.seconds,
            )
        runCurrent()
        graph.player.progress.value =
            PlayerProgress(
                recorded = 2.seconds,
                recordedBytes = 32_000,
                sleepTimerLeft = 58.seconds,
            )
        runCurrent()

        assertEquals(
            listOf(
                RecordedSoFar(Duration.ZERO, 0),
                RecordedSoFar(1.seconds, 16_000),
                RecordedSoFar(2.seconds, 32_000),
            ),
            recorded,
        )
        assertEquals(listOf(Duration.ZERO, 59.seconds, 58.seconds), left)
        assertEquals(statesBefore, states)
    }

    @Test
    fun aSavedRecordingsPositionIsItsOwnFlowAndLeavesTheStateAlone() = runTest {
        graph.player.state.value = SampleData.playingRecording
        val model = model()
        val positions = mutableListOf<Duration>()
        val states = mutableListOf<NowPlayingState?>()
        backgroundScope.launch {
            model.position(SampleData.recordingAac).collect { positions += it }
        }
        backgroundScope.launch { model.state.collect { states += it } }
        runCurrent()
        val statesBefore = states.toList()

        graph.player.progress.value = PlayerProgress(position = 16.minutes + 42.seconds)
        runCurrent()
        // A tick that changes only another value is not a new position.
        graph.player.progress.value =
            PlayerProgress(position = 16.minutes + 42.seconds, sleepTimerLeft = 1.minutes)
        runCurrent()
        graph.player.progress.value = PlayerProgress(position = 16.minutes + 43.seconds)
        runCurrent()

        assertEquals(
            listOf(Duration.ZERO, 16.minutes + 42.seconds, 16.minutes + 43.seconds),
            positions,
        )
        assertEquals(statesBefore, states)
    }

    /**
     * Once another item is loaded, the recording's position sends nothing more, so that the player
     * fading the recording out keeps its last position, not the station's zero; and the recording
     * loaded again follows the player again.
     */
    @Test
    fun aRecordingsPositionStopsWhileAnotherItemIsLoaded() = runTest {
        graph.player.state.value = SampleData.playingRecording
        graph.player.progress.value = PlayerProgress(position = 16.minutes + 42.seconds)
        val model = model()
        val positions = mutableListOf<Duration>()
        backgroundScope.launch {
            model.position(SampleData.recordingAac).collect { positions += it }
        }
        runCurrent()

        // As the player publishes it: the new item, then its progress.
        graph.player.state.value = SampleData.playing
        runCurrent()
        graph.player.progress.value = PlayerProgress()
        runCurrent()
        assertEquals(listOf(16.minutes + 42.seconds), positions)
        graph.player.state.value = SampleData.playingRecording
        runCurrent()
        graph.player.progress.value = PlayerProgress(position = 1.seconds)
        runCurrent()

        assertEquals(listOf(16.minutes + 42.seconds, Duration.ZERO, 1.seconds), positions)
    }

    @Test
    fun theSliderSeeksTheRecordingLoadedWithinItsLength() = runTest {
        val model = model()
        val recording = SampleData.recordingAac
        graph.player.state.value = SampleData.playingRecording

        model.seekTo(recording, 10.minutes)
        model.seekTo(recording, recording.duration + 1.minutes)
        model.seekTo(recording, (-1).seconds)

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
    fun theTenSecondButtonsMoveFromThePositionWithinTheLength() = runTest {
        val model = model()
        val recording = SampleData.recordingAac
        graph.player.state.value = SampleData.playingRecording
        graph.player.progress.value = PlayerProgress(position = 16.minutes + 42.seconds)

        model.skip(recording, (-10).seconds)
        model.skip(recording, 10.seconds)
        graph.player.progress.value = PlayerProgress(position = 4.seconds)
        model.skip(recording, (-10).seconds)
        graph.player.progress.value = PlayerProgress(position = recording.duration - 3.seconds)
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

    /** A slider let go, or a 10-second button, after a station replaced the recording. */
    @Test
    fun seekingARecordingNoLongerLoadedDoesNothing() = runTest {
        val model = model()
        graph.player.state.value = SampleData.playing

        model.seekTo(SampleData.recordingAac, 10.minutes)
        model.skip(SampleData.recordingAac, 10.seconds)

        assertEquals(emptyList<Command>(), graph.player.commands)
    }
}

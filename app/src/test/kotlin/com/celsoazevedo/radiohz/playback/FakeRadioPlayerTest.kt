package com.celsoazevedo.radiohz.playback

import com.celsoazevedo.radiohz.data.FakeRecordingIndex
import com.celsoazevedo.radiohz.data.RecordingRepository
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.testing.SampleData
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The fake against the contract the screens rely on. The main dispatcher is a test dispatcher, so
 * `runTest` runs the fake's later removal of a message shown, as it does the real player's work.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FakeRadioPlayerTest : RadioPlayerContract() {
    init {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    private val index = FakeRecordingIndex()
    private val fake = FakeRadioPlayer(index)

    override val player: RadioPlayer = fake

    override val recordings: RecordingRepository = index

    override suspend fun givenMessage(message: PlayerMessage) = fake.send(message)

    override suspend fun givenSavedRecording(recording: Recording) = index.put(recording)

    override suspend fun givenFileGone(id: Long) {
        fake.missingRecordings += id
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun aMessageShownIsRemovedOnALaterDispatchAsTheRealPlayerDoes() = runTest {
        fake.send(PlayerMessage.LowSpace)

        fake.messageShown(PlayerMessage.LowSpace)

        assertEquals(setOf(PlayerMessage.LowSpace), fake.messages.value)
        runCurrent()
        assertEquals(emptySet<PlayerMessage>(), fake.messages.value)
    }

    @Test
    fun recordsCommandsInOrderAndChangesNoState() {
        fake.playStation(SampleData.harbourJazz.id)
        fake.pause()
        fake.seekTo(30.seconds)
        fake.setSleepTimer(15.minutes)
        fake.extendSleepTimer(5.minutes)
        fake.setSleepTimer(null)
        fake.exit()

        assertEquals(
            listOf(
                FakeRadioPlayer.Command.PlayStation(SampleData.harbourJazz.id),
                FakeRadioPlayer.Command.Pause,
                FakeRadioPlayer.Command.SeekTo(30.seconds),
                FakeRadioPlayer.Command.SetSleepTimer(15.minutes),
                FakeRadioPlayer.Command.ExtendSleepTimer(5.minutes),
                FakeRadioPlayer.Command.SetSleepTimer(null),
                FakeRadioPlayer.Command.Exit,
            ),
            fake.commands,
        )
        assertEquals(PlayerState(), fake.state.value)
    }

    @Test
    fun showsTheStateTheTestSets() {
        fake.state.value = SampleData.recording
        fake.progress.value = SampleData.recordingProgress

        assertEquals(true, fake.state.value.wouldEndRecording(SampleData.meadowTalk.id))
        assertEquals(SampleData.recordingInProgress.duration, fake.progress.value.recorded)
    }
}

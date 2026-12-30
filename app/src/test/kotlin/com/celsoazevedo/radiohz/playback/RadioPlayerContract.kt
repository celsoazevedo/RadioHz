package com.celsoazevedo.radiohz.playback

import com.celsoazevedo.radiohz.data.RecordingIndex
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.StationConversion
import com.celsoazevedo.radiohz.testing.SampleData
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What screens rely on from a [RadioPlayer] beyond its state machine: its starting state, its
 * messages, and the commands that change the recordings index (the KDoc of the interface and
 * docs/playback.md, the player interface and messages). Written once, run against the fake and the
 * real player (docs/testing.md, contract tests). How the state changes while playing and recording
 * is the real player's own tests; screens set it on the fake.
 */
abstract class RadioPlayerContract {
    protected abstract val player: RadioPlayer

    /** The recordings index of the same data, to see what the player's commands remove. */
    protected abstract val recordings: RecordingIndex

    /** Makes [message] arrive, as the event behind it would. */
    protected abstract suspend fun givenMessage(message: PlayerMessage)

    /** Adds [recording], saved and with its file in place. */
    protected abstract suspend fun givenSavedRecording(recording: Recording)

    /** Deletes the file of the recording with [id] outside the app, leaving its row. */
    protected abstract suspend fun givenFileGone(id: Long)

    private val saved = SampleData.recordingAac
    private val other = SampleData.recordingLongName

    @Test
    fun aNewPlayerHasNothingLoaded() {
        assertEquals(PlayerState(), player.state.value)
        assertEquals(PlayerProgress(), player.progress.value)
    }

    @Test
    fun aMessageStaysUntilAScreenHasShownIt() = runTest {
        givenMessage(PlayerMessage.LowSpace)
        givenMessage(PlayerMessage.RecordingLost)
        player.messages.first { it.size == 2 }

        player.messageShown(PlayerMessage.LowSpace)

        assertEquals(setOf(PlayerMessage.RecordingLost), player.messages.first { it.size == 1 })
    }

    @Test
    fun deletingARecordingRemovesItsRowOnly() = runTest {
        givenSavedRecording(saved)
        givenSavedRecording(other)

        player.deleteRecording(saved.id)

        assertEquals(listOf(other.id), recordings.recordings.first { it.size == 1 }.map { it.id })
    }

    @Test
    fun removingMissingRecordingsDropsOnlyThoseWhoseFileIsGone() = runTest {
        givenSavedRecording(saved)
        givenSavedRecording(other)
        givenFileGone(other.id)

        player.removeMissingRecordings()

        assertEquals(listOf(saved.id), recordings.recordings.first { it.size == 1 }.map { it.id })
    }

    /** Every station's record goes, the counts of messages with it, and no recording does. */
    @Test
    fun forgettingStationConversionsRemovesThemAllAndNothingElse() = runTest {
        givenSavedRecording(saved)
        recordings.saveConversion(StationConversion(saved.station.id, changedAt = SampleData.NOW))
        recordings.saveConversion(StationConversion(other.station.id, conversionMessages = 1))

        player.forgetStationConversions()

        assertEquals(emptyList<StationConversion>(), recordings.conversions())
        assertEquals(listOf(saved.id), recordings.recordings.first().map { it.id })
    }

    @Test
    fun freeSpaceIsNeverNegative() = runTest {
        assertTrue(checkNotNull(player.recordingStorage().freeBytes) >= 0)
    }
}

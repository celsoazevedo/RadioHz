package com.celsoazevedo.radiohz.playback

import com.celsoazevedo.radiohz.data.model.Station
import kotlin.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** docs/playback.md: the player interface and ending a recording. */
class PlayerStateTest {
    private val recording =
        PlayerState(
            item = PlayerItem.LiveStation(station("kexp")),
            status = PlayerStatus.Playing,
            recording = RecordingState.InProgress,
        )

    @Test
    fun playingAnotherStationWhileRecordingAsksFirst() {
        assertTrue(recording.wouldEndRecording("fip"))
    }

    @Test
    fun playingTheStationBeingRecordedDoesNotAsk() {
        assertFalse(recording.wouldEndRecording("kexp"))
    }

    @Test
    fun playingASavedRecordingOrExitWhileRecordingAsksFirst() {
        assertTrue(recording.wouldEndRecording(null))
    }

    @Test
    fun nothingAsksWhenNotRecording() {
        RecordingState.entries
            .filter { it != RecordingState.InProgress }
            .forEach { state ->
                val playing = recording.copy(recording = state)

                assertFalse(playing.wouldEndRecording("fip"))
                assertFalse(playing.wouldEndRecording(null))
            }
        assertFalse(PlayerState().wouldEndRecording("fip"))
    }

    /**
     * Until the first song information arrives, the song is not known yet, so "No song info" does
     * not show while a station connects; and the record button waits for the stream's format, which
     * is not known yet either, so the screens show radio-browser's until then. There is no picture
     * of the song, so they show the station's logo.
     */
    @Test
    fun aNewStateKnowsNeitherTheSongNorWhetherItCanRecord() {
        assertEquals(SongState.NotKnownYet, PlayerState().song)
        assertNull(PlayerState().songArtwork)
        assertEquals(RecordingState.NotKnownYet, PlayerState().recording)
        assertNull(PlayerState().streamFormat)
    }

    @Test
    fun progressStartsAtZeroWithTheSleepTimerOff() {
        val progress = PlayerProgress()

        assertEquals(Duration.ZERO, progress.position)
        assertEquals(Duration.ZERO, progress.recorded)
        assertEquals(0L, progress.recordedBytes)
        assertEquals(Duration.ZERO, progress.sleepTimerLeft)
        assertFalse(PlayerState().sleepTimerSet)
        assertFalse(PlayerState().sleepTimerCountsThroughPauses)
    }

    private fun station(id: String) =
        Station(
            id = id,
            name = id,
            url = "",
            urlResolved = "",
            homepage = "",
            favicon = "",
            tags = "",
            countryCode = "",
            state = "",
            codec = "",
            bitrate = 0,
            hls = false,
        )
}

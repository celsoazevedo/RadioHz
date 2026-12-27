package com.celsoazevedo.radiohz.playback

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.DebugLog
import com.celsoazevedo.radiohz.data.FakeSettingsRepository
import com.celsoazevedo.radiohz.testing.SampleData
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/**
 * What the player adds to the debug log (docs/features/settings-and-menu.md, the debug log): each
 * change of its status, with what is loaded and the record button, and each message it sends.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class PlayerDebugLogTest {
    @get:Rule val folder = TemporaryFolder()

    private val file by lazy { File(folder.root, "debug_log.txt") }

    @After
    fun switchTheLogOff() {
        DebugLog.keep(false, file)
    }

    /** The lines kept, without their times, after the line the log starts with. */
    private fun kept(): List<String> {
        val report = ByteArrayOutputStream().also { DebugLog.writeReport(it, "Header") }
        return report
            .toString()
            .lines()
            .drop(2)
            .takeWhile { it.isNotEmpty() }
            .map { it.substringAfter(' ').substringAfter(' ') }
    }

    @Test
    fun eachChangeOfStatusIsLoggedWithWhatIsLoaded() =
        runTest(UnconfinedTestDispatcher()) {
            DebugLog.keep(true, file)
            val station = PlayerItem.LiveStation(SampleData.harbourJazz)
            val states = MutableStateFlow(PlayerState())
            backgroundScope.launch { logPlayerStates(states) }

            listOf(
                    PlayerState(station, PlayerStatus.Connecting),
                    PlayerState(
                        station,
                        PlayerStatus.Playing,
                        recording = RecordingState.Available,
                    ),
                    // A song changing is not a change of status.
                    PlayerState(
                        station,
                        PlayerStatus.Playing,
                        song = SongState.None,
                        recording = RecordingState.Available,
                    ),
                    PlayerState(
                        station,
                        PlayerStatus.Playing,
                        recording = RecordingState.InProgress,
                    ),
                )
                .forEach {
                    states.value = it
                    runCurrent()
                }

            assertEquals(
                listOf(
                    "player: Paused, nothing loaded, recording NotKnownYet",
                    "player: Connecting, station Harbour Jazz (${station.station.id}), " +
                        "recording NotKnownYet",
                    "player: Playing, station Harbour Jazz (${station.station.id}), " +
                        "recording Available",
                    "player: Playing, station Harbour Jazz (${station.station.id}), " +
                        "recording InProgress",
                ),
                kept(),
            )
        }

    /** While the log is off, the player's states are not even read for it. */
    @Test
    fun whileOffNothingIsLogged() =
        runTest(UnconfinedTestDispatcher()) {
            val states = MutableStateFlow(PlayerState())
            backgroundScope.launch { logPlayerStates(states) }
            states.value = PlayerState(status = PlayerStatus.Error)
            runCurrent()

            assertEquals(0, states.subscriptionCount.value)
            DebugLog.keep(true, file)
            runCurrent()
            assertEquals(listOf("player: Error, nothing loaded, recording NotKnownYet"), kept())
        }

    @Test
    fun eachMessageSentIsLoggedByItsKey() = runTest {
        DebugLog.keep(true, file)
        val messages = PlayerMessages(FakeSettingsRepository(), backgroundScope)

        messages.send(PlayerMessage.RecordingNotStarted)
        runCurrent()

        assertEquals(listOf("message: recording_not_started"), kept())
    }
}

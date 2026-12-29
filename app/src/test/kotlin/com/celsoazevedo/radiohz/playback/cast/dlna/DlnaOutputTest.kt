package com.celsoazevedo.radiohz.playback.cast.dlna

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.playback.cast.CastDevice
import com.celsoazevedo.radiohz.playback.cast.CastFailure
import com.celsoazevedo.radiohz.playback.cast.CastLink
import com.celsoazevedo.radiohz.playback.cast.CastPlayback
import com.celsoazevedo.radiohz.playback.cast.CastState
import com.celsoazevedo.radiohz.playback.cast.forLog
import com.celsoazevedo.radiohz.testing.DebugLogLines
import java.net.InetAddress
import java.util.concurrent.Executors
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Finding renderers and playing on them, from the search to the end, on this computer alone. */
@RunWith(AndroidJUnit4::class)
class DlnaOutputTest {
    @get:Rule val log = DebugLogLines(fromTheStart = true)

    private val television = FakeRenderer("uuid:television").apply { name = "Television" }
    private val speaker = FakeRenderer("uuid:speaker").apply { name = "Speaker" }
    @Volatile private var answers = emptyList<String>()
    private val group = FakeSearchGroup { answers }

    /** Where the output runs, one thread as the app's main one is. */
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(main)
    private val output = output(group)

    private fun output(group: FakeSearchGroup) =
        DlnaOutput(
            networks = { listOf(loopbackNetwork()) },
            scope = scope,
            timing = quickTiming,
            search =
                SearchTiming(
                    first = listOf(0.seconds, 20.milliseconds),
                    round = 300.milliseconds,
                    description = 60.seconds,
                ),
            group = group.address,
        )

    @After
    fun close() {
        scope.cancel()
        main.close()
        group.close()
        television.close()
        speaker.close()
    }

    private fun onMain(work: () -> Unit) = runBlocking { withContext(main) { work() } }

    private suspend fun untilDevices(condition: (List<CastDevice>) -> Boolean) =
        withTimeout(10.seconds) { output.devices.first(condition) }

    private suspend fun until(condition: (CastState) -> Boolean) =
        withTimeout(10.seconds) { output.state.first(condition) }

    private suspend fun untilTrue(condition: () -> Boolean) =
        withTimeout(10.seconds) { while (!condition()) delay(5) }

    /** Both devices, found, which come in no order: the speaker, then the television. */
    private suspend fun found(): List<CastDevice> {
        answers = listOf(searchAnswer(television.location), searchAnswer(speaker.location))
        onMain { output.search(true) }
        return untilDevices { it.size == 2 }.sortedBy { it.name }
    }

    @Test
    fun renderersAreFoundAndEachIsReadOnce() = runBlocking {
        answers = listOf(searchAnswer("http://127.0.0.1:1/nothing"), "rubbish")
        val devices = found()
        assertEquals(listOf("Speaker", "Television"), devices.map { it.name })
        // By name and model, and not where they are.
        assertEquals(
            devices.map { "DLNA: found ${it.forLog()}" },
            log.lines("DLNA: found ").sorted(),
        )
        untilTrue { group.questions.size >= 6 }
        assertEquals(1, television.requests.size)
        assertEquals(2, group.questions.map { it.substringAfter("ST: ") }.toSet().size)
        onMain { output.search(false) }
        // The round that was on may still ask; after it, nothing does, while another search asks.
        FakeSearchGroup { emptyList() }
            .use { others ->
                val other = output(others)
                onMain { other.search(true) }
                untilStill({ group.questions.size }, pace = { others.questions.size })
                onMain { other.search(false) }
            }
    }

    @Test
    fun aDeviceKeepsItsPlaceUnlessItMovesAtItsOwnAddress() = runBlocking {
        val before = found().last()
        val moved = FakeRenderer("uuid:television").apply { name = "Moved" }
        answers = listOf(searchAnswer(moved.location))
        untilDevices { devices -> devices.any { it.name == "Moved" } }
        assertEquals(2, output.devices.value.size)

        fun place(address: InetAddress) =
            RendererPlace(
                checkNotNull(
                    parseRenderer(
                        moved.usualDescription().toByteArray(),
                        moved.location,
                        LOOPBACK,
                    ),
                ),
                moved.location,
                address,
            )
        val real = place(LOOPBACK)
        val other = place(InetAddress.getByAddress(byteArrayOf(10, 0, 0, 9)))
        assertEquals(real, mapOf(before.id to real).with(other)[before.id])
        moved.close()
    }

    @Test
    fun aStationPlaysAndTheStateFollows() = runBlocking {
        television.formats = "http-get:*:audio/wav:*"
        val (_, device) = found()
        onMain {
            output.choose(device)
            assertEquals(CastState(device, address = LOOPBACK), output.state.value)
            output.load(media("one"))
            assertEquals(CastPlayback.Loading, output.state.value.playback)
        }
        until { it.playback == CastPlayback.Playing && it.volume == 0.2f }
        assertEquals(CastLink.Connected, output.state.value.link)
        assertTrue(output.state.value.listsPcmNotAac)
        onMain {
            output.setVolume(0.4f)
            assertEquals(0.4f, output.state.value.volume)
            output.leave()
            assertEquals(CastState(), output.state.value)
        }
        untilTrue { television.heard.lastOrNull() == "Stop" }
    }

    @Test
    fun choosingAnotherDeviceStopsTheFirstAndShowsNothingMoreOfIt() = runBlocking {
        val (first, second) = found()
        onMain {
            output.choose(first)
            output.load(media("one"))
        }
        until { it.playback == CastPlayback.Playing }
        onMain {
            output.choose(second)
            assertEquals(CastPlayback.Idle, output.state.value.playback)
            output.load(media("two"))
        }
        untilTrue { speaker.heard.lastOrNull() == "Stop" }
        until { it.device == second && it.playback == CastPlayback.Playing }
        assertEquals("http://radio.example/two", television.address)
    }

    @Test
    fun aDeviceLeftAndChosenAgainIsStoppedBeforeItPlaysAnew() = runBlocking {
        val (_, device) = found()
        onMain {
            output.choose(device)
            output.load(media("one"))
        }
        until { it.playback == CastPlayback.Playing }
        onMain {
            output.leave()
            output.choose(device)
            output.load(media("two"))
        }
        until { it.playback == CastPlayback.Playing }
        val after = television.heard.dropWhile { it != "Set http://radio.example/two" }
        assertEquals(listOf("Set http://radio.example/two", "Play"), after)
    }

    @Test
    fun aDeviceThatStaysAwayEndsCastingWithTheReason() = runBlocking {
        val (first, second) = found()
        speaker.down = true
        onMain { output.choose(first) }
        until { it.failure == CastFailure.CouldNotConnect && it.device == null }
        onMain {
            output.choose(second)
            output.load(media("one"))
        }
        until { it.playback == CastPlayback.Playing }
        television.down = true
        until { it.failure == CastFailure.ConnectionLost && it.device == null }
        Unit
    }

    @Test
    fun anotherDeviceAtTheAddressIsNotGivenTheStation() = runBlocking {
        val (_, device) = found()
        val usual = television.usualDescription()
        television.description = { usual.replace("uuid:television", "uuid:burglar") }
        onMain {
            output.choose(device)
            output.load(media("one"))
        }
        until { it.failure == CastFailure.CouldNotConnect }
        assertEquals(emptyList<String>(), television.heard)
    }

    @Test
    fun someoneElsesStreamEndsCastingWithoutAnError() = runBlocking {
        val (_, device) = found()
        onMain {
            output.choose(device)
            output.load(media("one"))
        }
        until { it.playback == CastPlayback.Playing }
        val asked = television.asked["GetVolume"] ?: 0
        untilTrue { (television.asked["GetVolume"] ?: 0) >= asked + 3 }
        television.address = "http://other.example/film"
        until { it == CastState() }
        assertNotEquals("Stop", television.heard.last())
        assertFalse("Stop" in television.heard)
    }

    @Test
    fun aFloodOfPlacesThatNeverAnswerIsHardlyRead() = runBlocking {
        val stalls = (1..500).map { "http://127.0.0.1:${television.location.port}/stall?$it" }
        answers = stalls.take(50).map { searchAnswer(it) }
        onMain { output.search(true) }
        // The search goes on asking meanwhile.
        untilTrue { group.questions.size >= 8 }
        answers = stalls.map { searchAnswer(it) }
        untilTrue { group.questions.size >= 12 }
        assertEquals(emptyList<CastDevice>(), output.devices.value)
        // Two at once of the sixteen places read at one address.
        assertEquals(2, television.requests.size)
    }
}

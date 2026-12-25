package com.celsoazevedo.radiohz.playback.cast

import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.plus
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Choosing devices and leaving them, against Cast devices on this computer. */
class OwnCastOutputTest {
    private val television = FakeCastDevice()
    private val speaker = FakeCastDevice()
    private val byPort = CopyOnWriteArrayList(listOf(television, speaker))
    private val found =
        MutableStateFlow(
            mapOf(
                "a" to television.found("tv", "Television"),
                "b" to speaker.found("sp", "Speaker"),
            ),
        )
    private val looking = MutableStateFlow(false)

    @After fun close() = byPort.forEach { it.close() }

    private fun FakeCastDevice.found(id: String, name: String) =
        CastEndpoint(CastDevice(id, name, "Chromecast"), address, port)

    /** Runs [test] as the app does: all on one thread but the clients' own work. */
    private fun casting(test: suspend CoroutineScope.(OwnCastOutput) -> Unit) = runBlocking {
        val scope = this + Job()
        val output =
            OwnCastOutput(
                scope,
                found,
                look = { looking.value = it },
                connect = { to -> byPort.first { it.port == to.port }.connect() },
                timing =
                    CastTiming(
                        heartbeat = 100.milliseconds,
                        firstWait = 50.milliseconds,
                        longestWait = 100.milliseconds,
                        giveUp = 3.seconds,
                        answer = 300.milliseconds,
                        leave = 2.seconds,
                    ),
            )
        withTimeout(10.seconds) { output.devices.first { it.size == 2 } }
        test(output)
        scope.cancel()
    }

    private suspend fun OwnCastOutput.until(condition: (CastState) -> Boolean) =
        withTimeout(10.seconds) { state.first(condition) }

    private suspend fun OwnCastOutput.playOn(id: String) {
        choose(devices.value.first { it.id == id })
        load(CastMedia("http://radio.example/one", "audio/mpeg", "one", imageUrl = null))
        until { it.playback == CastPlayback.Playing }
    }

    private suspend fun untilClosed(device: FakeCastDevice) =
        withTimeout(10.seconds) { while (device.session != null) delay(5) }

    @Test
    fun aDeviceChosenPlaysAndTellsWhereItIs() = casting { output ->
        output.playOn("tv")
        assertEquals("Television", output.state.value.device?.name)
        assertEquals(television.address, output.state.value.address)
        assertEquals(true, output.state.value.verified)
    }

    @Test
    fun leavingEndsAtOnceAndClosesThePlayerOnTheDevice() = casting { output ->
        output.playOn("tv")
        output.leave()
        assertEquals(CastState(), output.state.value)
        untilClosed(television)
    }

    @Test
    fun ofTwoDevicesChosenQuicklyTheSecondPlaysAndTheFirstIsClosed() = casting { output ->
        television.launches = false
        output.choose(output.devices.value.first { it.id == "tv" })
        television.untilHeard("LAUNCH")
        output.playOn("sp")
        television.launch(television.lastLaunch)
        untilClosed(television)
        assertEquals("sp", output.state.value.device?.id)
        assertEquals(CastPlayback.Playing, output.state.value.playback)
        assertEquals("http://radio.example/one", speaker.url)
    }

    @Test
    fun aDeviceLeftOutOfReachDoesNotDisturbTheNext() = casting { output ->
        output.playOn("tv")
        television.reachable = false
        television.hangUp()
        output.until { it.link == CastLink.Reconnecting }
        output.leave()
        output.playOn("sp")
        television.reachable = true
        untilClosed(television)
        assertEquals("sp", output.state.value.device?.id)
        assertEquals(CastPlayback.Playing, output.state.value.playback)
    }

    @Test
    fun aDeviceChosenAgainRightAfterItWasLeftIsNotClosed() = casting { output ->
        output.playOn("tv")
        television.reachable = false
        television.hangUp()
        output.until { it.link == CastLink.Reconnecting }
        output.leave()
        output.choose(output.devices.value.first { it.id == "tv" })
        television.reachable = true
        output.playOn("tv")
        television.untilTakenIn()
        assertFalse("STOP" in television.heard)
        assertEquals(CastLink.Connected, output.state.value.link)
    }

    @Test
    fun aDeviceThatComesBackElsewhereIsFoundAndJoined() = casting { output ->
        output.playOn("tv")
        assertFalse(looking.value)
        television.reachable = false
        television.hangUp()
        withTimeout(10.seconds) { looking.first { it } }
        // The same device, with another address and all that it played.
        val moved =
            FakeCastDevice().apply {
                session = television.session
                media = television.media
                url = television.url
            }
        byPort += moved
        found.value = mapOf("a" to moved.found("tv", "Television"))
        output.until { it.link == CastLink.Connected }
        moved.untilHeard("GET_STATUS", times = 2)
        withTimeout(10.seconds) { looking.first { !it } }
        assertEquals(CastPlayback.Playing, output.state.value.playback)
    }

    @Test
    fun lookingForAChosenDeviceDoesNotEndTheUsersSearch() = casting { output ->
        output.search(true)
        output.playOn("tv")
        assertTrue(looking.value)
        output.search(false)
        assertFalse(looking.value)
    }
}

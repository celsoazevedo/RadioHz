package com.celsoazevedo.radiohz.playback.cast

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** Two kinds of device as one output. */
@OptIn(ExperimentalCoroutinesApi::class) // UnconfinedTestDispatcher.
class CombinedCastOutputTest {
    private val radio = CastDevice("radio", "Kitchen radio", null, CastKind.Dlna)
    private val chromecasts = FakeCastOutput()
    private val renderers = FakeCastOutput().apply { devices.value = listOf(radio) }

    private fun test(body: suspend TestScope.(CastOutput) -> Unit) =
        runTest(UnconfinedTestDispatcher()) {
            body(CombinedCastOutput(listOf(chromecasts, renderers), backgroundScope))
        }

    @Test
    fun theDevicesAreOneList() = test { output ->
        assertEquals(setOf(radio, FakeCastOutput.TELEVISION), output.devices.value.toSet())
        renderers.devices.value = emptyList()
        assertEquals(listOf(FakeCastOutput.TELEVISION), output.devices.value)
    }

    @Test
    fun commandsGoToTheOutputInUseAndShowAtOnce() = test { output ->
        output.load(CastMedia("http://radio.example/", "audio/mpeg", "none", null))
        output.choose(radio)
        assertEquals(radio, output.state.value.device)
        output.load(CastMedia("http://radio.example/", "audio/mpeg", "one", null))
        assertEquals(CastPlayback.Loading, output.state.value.playback)
        output.setVolume(0.7f)
        assertEquals(0.7f, output.state.value.volume)
        output.pause()
        output.stopMedia()
        assertEquals(listOf("load one", "pause", "stop"), renderers.calls)
        assertEquals(emptyList<String>(), chromecasts.calls)
        output.leave()
        assertEquals(CastState(), output.state.value)
    }

    @Test
    fun choosingADeviceLeavesTheOtherOutputsWithoutEndingBetween() = test { output ->
        val shown = mutableListOf<CastState>()
        backgroundScope.launch { output.state.toList(shown) }
        output.choose(radio)
        output.choose(FakeCastOutput.TELEVISION)
        assertEquals(FakeCastOutput.TELEVISION, output.state.value.device)
        assertEquals(listOf("leave"), renderers.calls)
        assertEquals(
            listOf(null, radio, FakeCastOutput.TELEVISION),
            shown.map { it.device }.distinct(),
        )
        output.choose(radio)
        assertEquals(listOf("leave"), chromecasts.calls)
        assertEquals(radio, output.state.value.device)
    }

    /** As from Android's output menu, or once a device chosen here has answered. */
    @Test
    fun aDeviceAnOutputComesByItselfTakesOver() = test { output ->
        output.choose(radio)
        chromecasts.choose(FakeCastOutput.TELEVISION)
        assertEquals(FakeCastOutput.TELEVISION, output.state.value.device)
        assertEquals(listOf("leave"), renderers.calls)
        chromecasts.state.value = CastState()
        assertEquals(CastState(), output.state.value)
    }

    /** As without Google Play services: the sheet says why it finds no Chromecast. */
    @Test
    fun anOutputThatCannotWorkSaysSoWhileNoDeviceIsChosen() = test { output ->
        val missing = CastState(failure = CastFailure.NotAvailable)
        chromecasts.state.value = missing
        assertEquals(missing, output.state.value)
        output.choose(radio)
        assertEquals(radio, output.state.value.device)
        assertEquals(null, output.state.value.failure)
        output.leave()
        assertEquals(missing, output.state.value)
        renderers.state.value = CastState(failure = CastFailure.ConnectionLost)
        assertEquals(
            "What ended comes first",
            CastFailure.ConnectionLost,
            output.state.value.failure,
        )
        chromecasts.state.value = CastState()
        renderers.state.value = CastState()
        assertEquals(CastState(), output.state.value)
    }

    @Test
    fun whatFailsElsewhereIsNotShown() = test { output ->
        chromecasts.state.value = CastState(failure = CastFailure.CouldNotConnect)
        assertEquals(CastState(), output.state.value)
        output.choose(radio)
        chromecasts.state.value = CastState(failure = CastFailure.ConnectionLost)
        assertEquals(radio, output.state.value.device)
        renderers.state.value = CastState(failure = CastFailure.ConnectionLost)
        assertEquals(CastFailure.ConnectionLost, output.state.value.failure)
    }
}

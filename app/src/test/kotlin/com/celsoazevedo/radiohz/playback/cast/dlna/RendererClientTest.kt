package com.celsoazevedo.radiohz.playback.cast.dlna

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.playback.cast.CastLink
import com.celsoazevedo.radiohz.playback.cast.CastPlayback
import com.celsoazevedo.radiohz.testing.DebugLogLines
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The app's client of a media renderer against one on this computer, which misbehaves. */
@RunWith(AndroidJUnit4::class)
class RendererClientTest {
    @get:Rule val log = DebugLogLines(fromTheStart = true)

    private val device = FakeRenderer()
    private val scope = CoroutineScope(Dispatchers.Default)
    private var client = client()

    /** Everything the client has shown, in order. */
    private val shown = CopyOnWriteArrayList<CastPlayback>()

    private fun client(timing: DlnaTiming = quickTiming, device: FakeRenderer = this.device) =
        RendererClient(
            reach = {
                val local = LocalClient(loopbackNetwork())
                RendererControl(
                    local,
                    local.renderer(device.location, LOOPBACK, timing.question),
                    timing.question,
                    timing.order,
                )
            },
            sonos = false,
            timing = timing,
        )

    @After
    fun close() {
        scope.cancel()
        device.close()
    }

    private fun start(): Deferred<DlnaEnd> {
        scope.launch(Dispatchers.Unconfined, CoroutineStart.UNDISPATCHED) {
            client.state.map { it.playback }.distinctUntilChanged().collect { shown += it }
        }
        return scope.async { client.run() }
    }

    private suspend fun until(condition: (RendererClient.State) -> Boolean) =
        withTimeout(10.seconds) { client.state.first(condition) }

    private suspend fun untilPlayback(playback: CastPlayback) {
        until { it.playback == playback }
    }

    private suspend fun untilTrue(condition: () -> Boolean) =
        withTimeout(10.seconds) { while (!condition()) delay(5) }

    private suspend fun untilHeard(what: String) = untilTrue { what in device.heard }

    /** Until the device has been asked [action] [times] more times. */
    private suspend fun untilAsked(action: String, times: Int) {
        val before = device.asked[action] ?: 0
        untilTrue { (device.asked[action] ?: 0) >= before + times }
    }

    private suspend fun DlnaEnd.isTheEndOf(run: Deferred<DlnaEnd>) =
        assertEquals(this, withTimeout(10.seconds) { run.await() })

    private suspend fun playing(): Deferred<DlnaEnd> {
        client.load(media("one"))
        val end = start()
        untilPlayback(CastPlayback.Playing)
        return end
    }

    @Test
    fun playsPausesAndLeaves() = runBlocking {
        val end = playing()
        assertEquals(CastLink.Connected, client.state.value.link)
        client.pause()
        untilPlayback(CastPlayback.Paused)
        client.leave()
        DlnaEnd.Left.isTheEndOf(end)
        val address = "Set http://radio.example/one"
        assertEquals(listOf(address, "Play", "Pause", "Stop"), device.heard)
    }

    /** What the device's list says of uncompressed audio and AAC is known once it is read. */
    @Test
    fun aListWithUncompressedAudioAndNoAacIsShown() = runBlocking {
        device.formats = "http-get:*:audio/mpeg:*,http-get:*:audio/L16;rate=44100;channels=2:*"
        assertFalse(client.state.value.listsPcmNotAac)
        playing()
        assertTrue(client.state.value.listsPcmNotAac)
    }

    @Test
    fun aDeviceThatPlaysSteadilyIsAskedLessOften() = runBlocking {
        client =
            client(
                DlnaTiming(
                    playing = 30.milliseconds,
                    steadyAfter = 300.milliseconds,
                    steady = 1.hours,
                ),
            )
        playing()
        untilAsked("GetTransportInfo", 2)
        // Another device, asked as often as this one was at first, tells that time goes by.
        FakeRenderer("uuid:other").use { other ->
            val asking = client(DlnaTiming(playing = 30.milliseconds), other)
            asking.load(media("one"))
            val run = scope.launch { asking.run() }
            untilStill({ device.askedWhatItDoes }, pace = { other.askedWhatItDoes })
            run.cancelAndJoin()
        }
        client.pause()
        untilPlayback(CastPlayback.Paused)
    }

    private val FakeRenderer.askedWhatItDoes
        get() = asked["GetTransportInfo"] ?: 0

    @Test
    fun aDeviceOnlyChosenAndLeftIsNotStopped() = runBlocking {
        device.state = "PLAYING"
        val end = start()
        until { it.link == CastLink.Connected && it.volume != null }
        assertEquals(CastPlayback.Idle, client.state.value.playback)
        client.leave()
        DlnaEnd.Left.isTheEndOf(end)
        assertEquals(emptyList<String>(), device.heard)
    }

    @Test
    fun aDeviceThatRefusesToPauseIsStoppedAndShownPaused() = runBlocking {
        playing()
        device.never["Pause"] = 701
        client.pause()
        untilPlayback(CastPlayback.Paused)
        assertEquals("Stop", device.heard.last())
        untilAsked("GetTransportInfo", 3)
        assertEquals(CastPlayback.Paused, client.state.value.playback)
        assertTrue("DLNA: pause refused: error 701" in log.lines())
    }

    @Test
    fun aDeviceThatPlaysOnAfterAPauseIsStopped() = runBlocking {
        playing()
        device.onPause = {}
        client.pause()
        untilPlayback(CastPlayback.Paused)
        assertEquals(listOf("Pause", "Stop"), device.heard.takeLast(2))
    }

    @Test
    fun aStreamPausedWhileItLoadsIsStoppedAndNeverSounds() = runBlocking {
        device.onPlay = { device.state = "TRANSITIONING" }
        client.load(media("one"))
        start()
        untilHeard("Play")
        client.pause()
        untilPlayback(CastPlayback.Paused)
        assertEquals("Stop", device.heard.last())
        assertFalse("Pause" in device.heard)
        assertFalse(CastPlayback.Playing in shown)
    }

    @Test
    fun aDeviceNotReadyIsToldAgain() = runBlocking {
        device.refusals["SetAVTransportURI"] = listOf(705, 701)
        device.refusals["Play"] = listOf(701, 716, 705)
        playing()
        assertFalse(CastPlayback.Failed in shown)
        assertEquals(1, device.heard.count { it == "Play" })
    }

    @Test
    fun aDeviceThatPlaysByItselfAndRefusesPlayIsPlaying() = runBlocking {
        device.never["Play"] = 701
        device.takes = {
            device.state = "PLAYING"
            true
        }
        playing()
        Unit
    }

    @Test
    fun aDeviceIsStoppedBeforeANewAddress() = runBlocking {
        device.takes = { device.state != "PLAYING" }
        playing()
        client.load(media("two"))
        untilHeard("Set http://radio.example/two")
        untilPlayback(CastPlayback.Playing)
        val between = device.heard.dropWhile { it != "Stop" }
        assertEquals(listOf("Stop", "Set http://radio.example/two", "Play"), between)
        assertFalse(CastPlayback.Failed in shown)
    }

    @Test
    fun aDeviceThatSaysItIsStoppedForAMomentAfterPlayHasNotFailed() = runBlocking {
        device.onPlay = {
            var times = 0
            device.onAsked = { if (++times == 10) device.state = "PLAYING" }
        }
        playing()
        assertEquals(listOf(CastPlayback.Loading, CastPlayback.Playing), shown)
    }

    @Test
    fun aDevicePausedAfterItsAddressIsToldToPlayAgain() = runBlocking {
        device.onPlay = {
            device.state = if ("Play" in device.heard) "PLAYING" else "PAUSED_PLAYBACK"
        }
        playing()
        assertEquals(2, device.heard.count { it == "Play" })
        assertFalse(CastPlayback.Paused in shown)
    }

    @Test
    fun aDeviceThatRefusesOneDescriptionIsGivenAnother() = runBlocking {
        device.takes = { "DLNA.ORG_OP" in it }
        playing()
        device.takes = { it.isEmpty() }
        client.load(media("two"))
        untilHeard("Set http://radio.example/two")
        untilPlayback(CastPlayback.Playing)
        assertFalse(CastPlayback.Failed in shown)
    }

    @Test
    fun aStreamTheDeviceRefusesHasFailed() = runBlocking {
        device.takes = { false }
        client.load(media("one"))
        start()
        untilPlayback(CastPlayback.Failed)
        assertFalse("Play" in device.heard)
        val lines = log.lines("DLNA: stream refused: ")
        assertTrue("$lines", lines.isNotEmpty())
    }

    @Test
    fun aStreamTheDeviceGivesUpHasFailed() = runBlocking {
        device.onPlay = {
            device.status = "ERROR_OCCURRED"
            device.state = "STOPPED"
        }
        client.load(media("one"))
        start()
        untilPlayback(CastPlayback.Failed)
        // Another that begins and stops without a word.
        device.status = "OK"
        device.onPlay = {
            device.state = "TRANSITIONING"
            var times = 0
            device.onAsked = { if (++times == 3) device.state = "STOPPED" }
        }
        client.load(media("two"))
        assertEquals(CastPlayback.Loading, client.state.value.playback)
        untilPlayback(CastPlayback.Failed)
    }

    @Test
    fun aStreamThatOnlyPlayedForAMomentHasFailed() = runBlocking {
        client = client(DlnaTiming(played = 1.hours, stopped = 60.milliseconds))
        playing()
        device.state = "STOPPED"
        untilPlayback(CastPlayback.Failed)
    }

    @Test
    fun aStreamThatNeverStopsLoadingHasFailedAndIsStopped() = runBlocking {
        client = client(DlnaTiming(soon = 20.milliseconds, load = 200.milliseconds))
        device.onPlay = { device.state = "LG_TRANSITIONING" }
        client.load(media("one"))
        start()
        untilPlayback(CastPlayback.Failed)
        untilHeard("Stop")
    }

    @Test
    fun aDeviceThatAnswersPlayOnlyOnceItPlaysIsToldOnce() = runBlocking {
        client = client(DlnaTiming(soon = 20.milliseconds, order = 200.milliseconds))
        device.slow = setOf("Play")
        playing()
        assertEquals(1, device.heard.count { it == "Play" })
    }

    @Test
    fun aDeviceThatBreaksOffAtAnOrderEachTimeHasFailed() = runBlocking {
        device.breaksAt = setOf("SetAVTransportURI", "SetVolume")
        client.setVolume(0.7f)
        client.load(media("one"))
        val end = start()
        untilPlayback(CastPlayback.Failed)
        // It is still there for another.
        device.breaksAt = setOf("SetVolume")
        client.load(media("two"))
        untilPlayback(CastPlayback.Playing)
        untilAsked("GetVolume", 2)
        assertTrue(end.isActive)
        assertEquals(CastLink.Connected, client.state.value.link)
    }

    /** As from its remote: the station must not come back by itself. */
    @Test
    fun aDeviceStoppedWithNoReasonGivenIsIdleAndPlaysOnFromItsRemote() = runBlocking {
        playing()
        device.state = "STOPPED"
        untilPlayback(CastPlayback.Idle)
        assertFalse(CastPlayback.Ended in shown)
        device.state = "PLAYING"
        untilPlayback(CastPlayback.Playing)
    }

    @Test
    fun aStreamThatStopsWhileItBuffersHasEndedEachTime() = runBlocking {
        playing()
        repeat(2) {
            device.state = "TRANSITIONING"
            untilPlayback(CastPlayback.Loading)
            device.state = "STOPPED"
            untilPlayback(CastPlayback.Ended)
            client.load(media("one"))
            untilPlayback(CastPlayback.Playing)
        }
    }

    @Test
    fun theDevicesRemotePausesPlaysAndStops() = runBlocking {
        playing()
        device.state = "PAUSED_PLAYBACK"
        untilPlayback(CastPlayback.Paused)
        device.state = "PLAYING"
        untilPlayback(CastPlayback.Playing)
        device.state = "PAUSED_PLAYBACK"
        untilPlayback(CastPlayback.Paused)
        device.state = "STOPPED"
        untilPlayback(CastPlayback.Idle)
    }

    @Test
    fun aDeviceWhosePlayerIsClosedThereIsIdle() = runBlocking {
        playing()
        device.address = ""
        device.state = "NO_MEDIA_PRESENT"
        untilPlayback(CastPlayback.Idle)
        assertFalse(CastPlayback.Ended in shown)
    }

    @Test
    fun aStationPausedHerePlaysOnFromTheRemote() = runBlocking {
        playing()
        client.pause()
        untilPlayback(CastPlayback.Paused)
        device.state = "PLAYING"
        untilPlayback(CastPlayback.Playing)
        assertEquals("Pause", device.heard.last())
    }

    /** The network dropped the stream: nobody stopped it. */
    @Test
    fun aDeviceFoundStoppedAfterItWasOutOfReachHasLostTheStream() = runBlocking {
        playing()
        device.down = true
        untilTrue { client.state.value.link == CastLink.Reconnecting }
        device.state = "STOPPED"
        device.down = false
        untilPlayback(CastPlayback.Ended)
    }

    /** Switched off and on, it has forgotten the station, and must not play it by itself. */
    @Test
    fun aDeviceThatStartedAgainIsIdle() = runBlocking {
        playing()
        device.down = true
        untilTrue { client.state.value.link == CastLink.Reconnecting }
        device.state = "STOPPED"
        device.address = ""
        device.down = false
        untilPlayback(CastPlayback.Idle)
        assertFalse(CastPlayback.Ended in shown)
    }

    /** What plays from there on is followed as if played here: a stream that drops has ended. */
    @Test
    fun aStationPlayedOnFromTheRemoteAndThenDroppedHasEnded() = runBlocking {
        playing()
        client.pause()
        untilPlayback(CastPlayback.Paused)
        device.state = "PLAYING"
        untilPlayback(CastPlayback.Playing)
        device.state = "TRANSITIONING"
        untilPlayback(CastPlayback.Loading)
        device.state = "STOPPED"
        untilPlayback(CastPlayback.Ended)
        // A pause here is one again.
        client.load(media("one"))
        untilPlayback(CastPlayback.Playing)
        client.pause()
        untilPlayback(CastPlayback.Paused)
    }

    @Test
    fun oneMissingAnswerIsNotALostDevice() = runBlocking {
        val links = CopyOnWriteArrayList<CastLink>()
        scope.launch { client.state.collect { links += it.link } }
        playing()
        device.onAsked = {
            device.onAsked = {}
            device.down = true
            scope.launch {
                untilTrue { device.requests.size > 0 }
                delay(10)
                device.down = false
            }
        }
        untilAsked("GetTransportInfo", 5)
        assertFalse(CastLink.Reconnecting in links)
    }

    @Test
    fun whatIsAskedWhileTheDeviceIsAwayReachesItOnceItIsBack() = runBlocking {
        client = client(patient)
        playing()
        device.down = true
        until { it.link == CastLink.Reconnecting }
        client.setVolume(0.6f)
        client.pause()
        client.load(media("two"))
        client.load(media("three"))
        device.down = false
        untilHeard("Set http://radio.example/three")
        untilHeard("Volume 60")
        untilPlayback(CastPlayback.Playing)
        assertEquals(CastLink.Connected, client.state.value.link)
        assertFalse("Set http://radio.example/two" in device.heard)
        assertFalse("Pause" in device.heard)
    }

    /**
     * Asked while the client reaches the device again, it takes the place of what was asked before.
     */
    @Test
    fun anOrderReplacedAsTheDeviceIsReachedIsNotGiven() = runBlocking {
        client = client(patient)
        playing()
        device.down = true
        until { it.link == CastLink.Reconnecting }
        client.pause()
        // Reached, the device is first asked what it does.
        device.onAsked = {
            device.onAsked = {}
            client.load(media("two"))
        }
        device.down = false
        untilHeard("Set http://radio.example/two")
        untilPlayback(CastPlayback.Playing)
        assertFalse("Pause" in device.heard)
    }

    @Test
    fun aStopWhileTheDeviceIsAwayReachesItOnceItIsBack() = runBlocking {
        client = client(patient)
        val end = playing()
        device.down = true
        until { it.link == CastLink.Reconnecting }
        client.stopMedia()
        assertEquals(CastPlayback.Idle, client.state.value.playback)
        device.down = false
        untilHeard("Stop")
        // Until the client has seen that it did: before, it would go on to tell it again.
        untilAsked("GetTransportInfo", 2)
        device.down = true
        client.leave()
        DlnaEnd.Left.isTheEndOf(end)
    }

    @Test
    fun leavingWhileTheDeviceIsAwayStopsItOnceItIsBack() = runBlocking {
        client = client(patient)
        val end = playing()
        device.down = true
        until { it.link == CastLink.Reconnecting }
        client.leave()
        device.down = false
        DlnaEnd.Left.isTheEndOf(end)
        assertEquals("Stop", device.heard.last())
    }

    @Test
    fun aDeviceThatStaysAwayIsGivenUp() = runBlocking {
        val end = playing()
        device.down = true
        DlnaEnd.ConnectionLost.isTheEndOf(end)
    }

    @Test
    fun aDeviceNeverReachedCouldNotBeConnected() = runBlocking {
        device.down = true
        client.load(media("one"))
        DlnaEnd.CouldNotConnect.isTheEndOf(start())
        assertEquals(CastLink.Connecting, client.state.value.link)
    }

    @Test
    fun aDeviceSomeoneElseGivesAStreamIsLetGoAndNotStopped() = runBlocking {
        val end = playing()
        untilAsked("GetVolume", 3)
        device.address = "http://other.example/film"
        DlnaEnd.TakenOver.isTheEndOf(end)
        assertFalse("Stop" in device.heard)
    }

    @Test
    fun aDeviceSomeoneUsesAfterItCouldNotPlayIsLetGo() = runBlocking {
        device.takes = { false }
        client.load(media("one"))
        val end = start()
        untilPlayback(CastPlayback.Failed)
        untilHeard("Stop")
        device.address = "http://other.example/film"
        device.state = "PLAYING"
        DlnaEnd.TakenOver.isTheEndOf(end)
        assertFalse(CastPlayback.Playing in shown)
    }

    /** Before the client has asked again what the device plays. */
    private fun aDeviceTakenOverJustBefore(order: () -> Unit, end: DlnaEnd) = runBlocking {
        client = client(DlnaTiming(playing = 1.hours, seldom = 60.milliseconds))
        val run = playing()
        // Long enough after it began to play for another address to be someone else's.
        delay(100)
        device.address = "http://other.example/film"
        order()
        end.isTheEndOf(run)
        assertEquals("Play", device.heard.last())
    }

    @Test
    fun aDeviceTakenOverJustBeforeItIsLeftIsNotStopped() =
        aDeviceTakenOverJustBefore({ client.leave() }, DlnaEnd.Left)

    @Test
    fun aDeviceTakenOverJustBeforeAPauseIsNotPaused() =
        aDeviceTakenOverJustBefore({ client.pause() }, DlnaEnd.TakenOver)

    @Test
    fun aDeviceTakenOverJustBeforeAStopIsNotStopped() =
        aDeviceTakenOverJustBefore({ client.stopMedia() }, DlnaEnd.TakenOver)

    @Test
    fun aDeviceThatWritesTheAddressItsOwnWayIsNotTakenOver() = runBlocking {
        device.onPlay = {
            device.address = "https://edge.example/one;stream&amp;x"
            device.state = "PLAYING"
        }
        val end = playing()
        untilAsked("GetMediaInfo", 5)
        assertTrue(end.isActive)
        device.never["GetMediaInfo"] = 401
        untilAsked("GetMediaInfo", 3)
        assertTrue(end.isActive)
    }

    @Test
    fun theVolumeIsShownAtOnceAndFollowsTheDevices() = runBlocking {
        start()
        until { it.volume == 0.2f }
        client.setVolume(0.55f)
        assertEquals(0.55f, client.state.value.volume)
        untilHeard("Volume 55")
        device.volume = 30
        until { it.volume == 0.3f }
        Unit
    }

    @Test
    fun theVolumeHasTheStepsTheDeviceGives() = runBlocking {
        device.volumeRange =
            "<allowedValueRange><minimum>0</minimum><maximum>40</maximum></allowedValueRange>"
        start()
        until { it.volume == 0.5f }
        client.setVolume(1f)
        untilHeard("Volume 40")
    }

    @Test
    fun aDeviceWithNoVolumeOffersNone() = runBlocking {
        device.never["GetVolume"] = 401
        playing()
        untilAsked("GetVolume", 2)
        assertEquals(null, client.state.value.volume)
        assertEquals(CastLink.Connected, client.state.value.link)
    }

    private companion object {
        /** Goes on trying for longer than a test takes. */
        val patient =
            DlnaTiming(
                soon = 20.milliseconds,
                playing = 30.milliseconds,
                seldom = 60.milliseconds,
                quiet = 100.milliseconds,
                firstWait = 30.milliseconds,
                longestWait = 50.milliseconds,
            )
    }
}

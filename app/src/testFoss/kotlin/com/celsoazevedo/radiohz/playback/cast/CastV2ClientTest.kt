package com.celsoazevedo.radiohz.playback.cast

import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The app's own Cast client against a Cast device on this computer. */
class CastV2ClientTest {
    private val device = FakeCastDevice()
    private val scope = CoroutineScope(Dispatchers.Default)
    private val timing =
        CastTiming(
            heartbeat = 100.milliseconds,
            authentication = 300.milliseconds,
            launch = 2.seconds,
            load = 500.milliseconds,
            firstWait = 50.milliseconds,
            longestWait = 100.milliseconds,
            giveUp = 3.seconds,
            answer = 300.milliseconds,
            leave = 2.seconds,
        )
    private val client = CastV2Client(device::connect, timing)

    @After
    fun close() {
        scope.cancel()
        device.close()
    }

    private fun start(): Deferred<CastEnd> = scope.async { client.run() }

    private suspend fun until(condition: (CastV2Client.State) -> Boolean) =
        withTimeout(10.seconds) { client.state.first(condition) }

    private suspend fun untilPlayback(playback: CastPlayback) = until { it.playback == playback }

    private fun media(name: String) =
        CastMedia("http://radio.example/$name", "audio/mpeg", name, imageUrl = null)

    @Test
    fun playsPausesAndLeaves() = runBlocking {
        client.load(media("one"))
        val end = start()
        untilPlayback(CastPlayback.Playing)
        assertEquals(CastLink.Connected, client.state.value.link)
        assertEquals(0.5f, client.state.value.volume)
        client.pause()
        untilPlayback(CastPlayback.Paused)
        client.leave()
        assertEquals(CastEnd.Left, withTimeout(10.seconds) { end.await() })
        device.untilHeard("STOP")
        assertEquals(1, device.heard.count { it == "LAUNCH" })
    }

    @Test
    fun aStatusOfTheStreamBeforeIsNotTheNewOnes() = runBlocking {
        client.load(media("one"))
        start()
        untilPlayback(CastPlayback.Playing)
        device.answersLoad = false
        client.load(media("two"))
        device.untilHeard("LOAD http://radio.example/two")
        device.mediaStatus("PLAYING")
        device.mediaStatus("IDLE", idle = "INTERRUPTED")
        device.untilTakenIn()
        assertEquals(CastPlayback.Loading, client.state.value.playback)
    }

    @Test
    fun aStreamStoppedWhileItLoadsIsStoppedOnceTheDeviceHasIt() = runBlocking {
        client.load(media("one"))
        start()
        untilPlayback(CastPlayback.Playing)
        device.answersLoad = false
        client.load(media("two"))
        device.untilHeard("LOAD http://radio.example/two")
        client.stopMedia()
        // Commands are taken in order, so the device would have heard a STOP before this.
        client.setVolume(0.7f)
        device.untilHeard("SET_VOLUME")
        assertFalse("STOP" in device.heard)
        device.take("http://radio.example/two")
        device.mediaStatus("PLAYING")
        device.untilHeard("STOP")
        assertEquals(CastPlayback.Idle, client.state.value.playback)
    }

    @Test
    fun aStreamTheDeviceRefusesOrNeverAnswersHasFailed() = runBlocking {
        device.failsLoad = true
        client.load(media("one"))
        start()
        untilPlayback(CastPlayback.Failed)
        device.failsLoad = false
        device.answersLoad = false
        client.load(media("two"))
        untilPlayback(CastPlayback.Loading)
        untilPlayback(CastPlayback.Failed)
        Unit
    }

    @Test
    fun aLostConnectionIsMadeAgainAndJoinsWhatPlays() = runBlocking {
        client.load(media("one"))
        start()
        untilPlayback(CastPlayback.Playing)
        device.hangUp()
        until { it.link == CastLink.Reconnecting }
        until { it.link == CastLink.Connected }
        device.untilHeard("GET_STATUS", times = 3) // The device's, twice, and the player's.
        device.untilTakenIn()
        assertEquals(CastPlayback.Playing, client.state.value.playback)
        assertEquals(1, device.heard.count { it == "LAUNCH" })
        assertEquals(1, device.heard.count { it.startsWith("LOAD") })
        client.pause()
        untilPlayback(CastPlayback.Paused)
        Unit
    }

    @Test
    fun aStreamThatStoppedWhileTheConnectionWasLostHasEnded() = runBlocking {
        client.load(media("one"))
        start()
        untilPlayback(CastPlayback.Playing)
        device.url = null
        device.hangUp()
        untilPlayback(CastPlayback.Ended)
        Unit
    }

    @Test
    fun theDevicesPlayerClosedThereEndsCasting() = runBlocking {
        client.load(media("one"))
        val end = start()
        untilPlayback(CastPlayback.Playing)
        device.session = null
        device.status()
        assertEquals(CastEnd.ClosedByDevice, withTimeout(10.seconds) { end.await() })
    }

    @Test
    fun anotherPhonesStreamOnTheSamePlayerIsNotShownAsTheAppsOwn() = runBlocking {
        client.load(media("one"))
        start()
        untilPlayback(CastPlayback.Playing)
        device.mediaStatus("IDLE", idle = "INTERRUPTED")
        untilPlayback(CastPlayback.Idle)
        device.mediaStatus("PLAYING", id = 99)
        device.untilTakenIn()
        assertEquals(CastPlayback.Idle, client.state.value.playback)
    }

    @Test
    fun aDeviceWhosePlayerNeverStartsCouldNotBeConnected() = runBlocking {
        device.launches = false
        assertEquals(CastEnd.CouldNotConnect, withTimeout(10.seconds) { start().await() })
    }

    @Test
    fun aDeviceThatStaysAwayIsGivenUp() = runBlocking {
        client.load(media("one"))
        val end = start()
        untilPlayback(CastPlayback.Playing)
        device.close()
        assertEquals(CastEnd.ConnectionLost, withTimeout(10.seconds) { end.await() })
    }

    @Test
    fun aFixedVolumeIsNotOffered() = runBlocking {
        start()
        // Once joined, no answer with the volume of before is still on its way.
        until { it.link == CastLink.Connected && it.volume != null }
        device.status(volume = """"level":1.0,"controlType":"fixed"""")
        until { it.volume == null }
        assertNull(client.state.value.volume)
    }

    /** The stream "one" plays, and the client knows. */
    private suspend fun playOne(): Deferred<CastEnd> {
        client.load(media("one"))
        return start().also { untilPlayback(CastPlayback.Playing) }
    }

    private suspend fun Deferred<CastEnd>.reason() = withTimeout(10.seconds) { await() }

    private suspend fun untilTheDevicePlays(name: String) =
        withTimeout(10.seconds) {
            while (device.url != "http://radio.example/$name") delay(5)
        }

    @Test
    fun pauseGivenWhileReconnectingReachesTheDevice() = runBlocking {
        playOne()
        device.reachable = false
        device.hangUp()
        until { it.link == CastLink.Reconnecting }
        client.pause()
        device.reachable = true
        untilPlayback(CastPlayback.Paused)
        assertEquals(1, device.heard.count { it == "PAUSE" })
    }

    @Test
    fun pauseGivenToADeadConnectionReachesTheDevice() = runBlocking {
        playOne()
        device.loseConnection()
        client.pause()
        untilPlayback(CastPlayback.Paused)
        assertEquals(1, device.heard.count { it == "PAUSE" })
    }

    @Test
    fun stopGivenToADeadConnectionReachesTheDevice() = runBlocking {
        playOne()
        device.loseConnection()
        client.stopMedia()
        device.untilHeard("STOP")
        device.untilTakenIn()
        assertEquals(CastPlayback.Idle, client.state.value.playback)
        assertEquals(CastLink.Connected, client.state.value.link)
    }

    /** Else the television would play on, while the phone shows the station paused. */
    @Test
    fun aDeviceThatWillNotPauseIsStopped() = runBlocking {
        playOne()
        device.failsPause = true
        client.pause()
        device.untilHeard("STOP")
        device.untilTakenIn()
        assertEquals(CastLink.Connected, client.state.value.link)
        assertEquals(CastPlayback.Idle, client.state.value.playback)
    }

    @Test
    fun aPauseTheDeviceAnsweredIsNotGivenAgain() = runBlocking {
        playOne()
        client.pause()
        untilPlayback(CastPlayback.Paused)
        device.playing = "PLAYING" // Someone else plays it again, with the television's remote.
        device.hangUp()
        untilPlayback(CastPlayback.Playing)
        assertEquals(1, device.heard.count { it == "PAUSE" })
    }

    @Test
    fun theLastOfTheCommandsGivenWhileReconnectingHolds() = runBlocking {
        playOne()
        device.reachable = false
        device.hangUp()
        until { it.link == CastLink.Reconnecting }
        client.pause()
        client.load(media("two"))
        client.stopMedia()
        client.load(media("three"))
        device.reachable = true
        untilTheDevicePlays("three")
        untilPlayback(CastPlayback.Playing)
        assertFalse("PAUSE" in device.heard)
        assertFalse("LOAD http://radio.example/two" in device.heard)
    }

    @Test
    fun aStreamGivenToADeadConnectionIsGivenAgain() = runBlocking {
        playOne()
        device.loseConnection()
        client.load(media("two"))
        untilTheDevicePlays("two")
        untilPlayback(CastPlayback.Playing)
        Unit
    }

    @Test
    fun aStreamWhoseAnswerWasLostIsNotGivenTwice() = runBlocking {
        playOne()
        device.answersLoad = false
        client.load(media("two"))
        device.untilHeard("LOAD http://radio.example/two")
        device.take("http://radio.example/two")
        device.hangUp()
        untilPlayback(CastPlayback.Playing)
        assertEquals(1, device.heard.count { it == "LOAD http://radio.example/two" })
    }

    @Test
    fun aStreamStoppedBeforeItsAnswerWasLostIsStopped() = runBlocking {
        playOne()
        device.answersLoad = false
        client.load(media("two"))
        device.untilHeard("LOAD http://radio.example/two")
        device.take("http://radio.example/two")
        device.loseConnection()
        client.stopMedia()
        device.untilHeard("STOP")
        assertEquals(CastPlayback.Idle, client.state.value.playback)
    }

    @Test
    fun theSameStationAskedForAgainWhileItLoadsPlays() = runBlocking {
        start()
        device.answersLoad = false
        client.load(media("one"))
        device.untilHeard("LOAD http://radio.example/one")
        client.stopMedia()
        client.load(media("one"))
        device.untilHeard("LOAD http://radio.example/one", times = 2)
        device.take("http://radio.example/one")
        device.mediaStatus("BUFFERING")
        device.mediaStatus("IDLE", idle = "INTERRUPTED")
        device.untilTakenIn()
        assertEquals(CastPlayback.Loading, client.state.value.playback)
        device.take("http://radio.example/one")
        device.mediaStatus("PLAYING", request = device.lastLoad)
        untilPlayback(CastPlayback.Playing)
        Unit
    }

    @Test
    fun pauseWhileAStreamLoadsStopsIt() = runBlocking {
        start()
        device.answersLoad = false
        client.load(media("one"))
        device.untilHeard("LOAD http://radio.example/one")
        client.pause()
        untilPlayback(CastPlayback.Idle)
        device.take("http://radio.example/one")
        device.mediaStatus("PLAYING", request = device.lastLoad)
        device.untilHeard("STOP")
        device.untilTakenIn()
        assertEquals(CastPlayback.Idle, client.state.value.playback)
    }

    @Test
    fun aStreamGivenUpOnIsStoppedIfItStartsAfterAll() = runBlocking {
        start()
        device.answersLoad = false
        client.load(media("one"))
        device.untilHeard("LOAD http://radio.example/one")
        device.take("http://radio.example/one")
        untilPlayback(CastPlayback.Failed)
        device.untilHeard("STOP")
        device.untilTakenIn()
        assertEquals(CastPlayback.Failed, client.state.value.playback)
    }

    @Test
    fun leavingWhileReconnectingStillClosesThePlayerOnTheDevice() = runBlocking {
        val end = playOne()
        device.reachable = false
        device.hangUp()
        until { it.link == CastLink.Reconnecting }
        client.leave()
        device.reachable = true
        assertEquals(CastEnd.Left, end.reason())
        assertNull(device.session)
    }

    @Test
    fun leavingOverADeadConnectionStillClosesThePlayerOnTheDevice() = runBlocking {
        val end = playOne()
        device.loseConnection()
        client.leave()
        assertEquals(CastEnd.Left, end.reason())
        assertNull(device.session)
    }

    @Test
    fun leavingADeviceThatStaysAwayEndsInTime() = runBlocking {
        val end = playOne()
        device.close()
        client.leave()
        assertEquals(CastEnd.Left, end.reason())
    }

    @Test
    fun leavingBeforeThePlayerHasStartedClosesItOnceItHas() = runBlocking {
        device.launches = false
        val end = start()
        device.untilHeard("LAUNCH")
        client.leave()
        client.setVolume(0.7f) // Commands after Leave are not the device's.
        device.launch(device.lastLaunch)
        assertEquals(CastEnd.Left, end.reason())
        device.untilHeard("STOP")
        assertNull(device.session)
    }

    @Test
    fun leavingBeforeTheDeviceIsReachedEndsAtOnce() = runBlocking {
        device.reachable = false
        val end = start()
        client.leave()
        assertEquals(CastEnd.Left, end.reason())
        assertTrue(device.heard.isEmpty())
    }

    @Test
    fun aPlayerThatClosesItsConnectionWhileAStreamLoadsDoesNotHangIt() = runBlocking {
        start()
        device.answersLoad = false
        client.load(media("one"))
        device.untilHeard("LOAD http://radio.example/one")
        device.closePlayerConnection()
        untilPlayback(CastPlayback.Failed)
        Unit
    }

    @Test
    fun anotherAppTakingTheDeviceOverEndsCastingWithoutAnError() = runBlocking {
        val end = playOne()
        device.app = "233637DE"
        device.session = "session-of-another-app"
        device.status()
        assertEquals(CastEnd.ClosedByDevice, end.reason())
        assertFalse("STOP" in device.heard)
    }

    @Test
    fun theDevicesVolumeIsKeptWithinItsRange() = runBlocking {
        start()
        until { it.link == CastLink.Connected && it.volume != null }
        for (wrong in listOf(""""NaN"""", "1e99", "null", "{}")) {
            device.status(volume = """"level":$wrong""")
            device.untilTakenIn()
            assertEquals(0.5f, client.state.value.volume)
        }
        device.status(volume = """"level":1.7""")
        until { it.volume == 1f }
        device.status(volume = """"level":-3""")
        until { it.volume == 0f }
        Unit
    }

    @Test
    fun theVolumeAskedForWhileReconnectingReachesTheDevice() = runBlocking {
        playOne()
        device.reachable = false
        device.hangUp()
        until { it.link == CastLink.Reconnecting }
        client.setVolume(0.3f)
        assertEquals(0.3f, client.state.value.volume)
        device.reachable = true
        device.untilHeard("SET_VOLUME")
        device.untilTakenIn()
        assertEquals("0.3", device.volume)
        assertEquals(0.3f, client.state.value.volume)
    }

    @Test
    fun theDeviceIsToldWhatAnHlsStreamsSegmentsAre() = runBlocking {
        playOne()
        assertNull(device.asset?.get("hlsSegmentFormat"))
        client.load(media("two").copy(hlsSegments = HlsSegments.Aac))
        untilTheDevicePlays("two")
        assertEquals("aac", device.asset?.get("hlsSegmentFormat")?.jsonPrimitive?.content)
    }

    /**
     * docs/features/player.md, casting: Google's player takes HLS for video, and shows a black
     * picture without the station, unless it is told that it is audio, with a music track's
     * details.
     */
    @Test
    fun anHlsStationIsGivenAsAudioWithAMusicTracksDetails() = runBlocking {
        playOne()
        val plain = checkNotNull(device.asset)
        assertNull(plain["mediaCategory"])
        assertEquals("0", plain.detail("metadataType"))
        assertNull(plain.detail("artist"))
        client.load(
            CastMedia(
                "http://radio.example/two",
                HLS_CONTENT_TYPE,
                "two",
                imageUrl = null,
                subtitle = "Lisbon",
            ),
        )
        untilTheDevicePlays("two")
        val hls = checkNotNull(device.asset)
        assertEquals("AUDIO", hls["mediaCategory"]?.jsonPrimitive?.content)
        assertEquals("3", hls.detail("metadataType"))
        assertEquals("two", hls.detail("title"))
        assertEquals("Lisbon", hls.detail("artist"))
    }

    private fun JsonObject.detail(name: String) =
        this["metadata"]?.jsonObject?.get(name)?.jsonPrimitive?.content

    @Test
    fun aDeviceProvesItselfBeforeAnythingIsAskedOfIt() = runBlocking {
        client.load(media("one"))
        start()
        untilPlayback(CastPlayback.Playing)
        assertEquals("CHALLENGE", device.heard.first())
        assertEquals(true, client.state.value.verified)
    }

    @Test
    fun aDeviceThatProvesItselfWronglyIsAskedForNothing() = runBlocking {
        device.proves = { TestCastCertificates.proof(it, signature = ByteArray(256)) }
        client.load(media("one"))
        val end = start()
        assertEquals(CastEnd.CouldNotConnect, withTimeout(10.seconds) { end.await() })
        // Once, and not tried again.
        assertEquals(listOf("CHALLENGE"), device.heard)
    }

    @Test
    fun aDeviceThatCannotProveItselfIsUsedAndSaidToBeUnproved() = runBlocking {
        device.proves = { TestCastCertificates.error() }
        client.load(media("one"))
        start()
        untilPlayback(CastPlayback.Playing)
        assertEquals(false, client.state.value.verified)
    }

    @Test
    fun aDeviceThatDoesNotAnswerIsUsedAndMayStillProveItself() = runBlocking {
        val asked = CompletableDeferred<ByteArray>()
        device.proves = {
            asked.complete(it)
            null
        }
        client.load(media("one"))
        val end = start()
        untilPlayback(CastPlayback.Playing)
        assertEquals(false, client.state.value.verified)
        device.prove(TestCastCertificates.proof(asked.await()))
        until { it.verified == true }
        device.prove(TestCastCertificates.proof(asked.await(), signature = ByteArray(256)))
        assertEquals(CastEnd.CouldNotConnect, withTimeout(10.seconds) { end.await() })
    }

    /** As Chrome does; unlike one without a proof, it may even follow a right answer. */
    @Test
    fun aDeviceThatAnswersAnotherChallengeIsUsed() = runBlocking {
        client.load(media("one"))
        start()
        untilPlayback(CastPlayback.Playing)
        device.proves = { TestCastCertificates.proof(it, nonce = ByteArray(16)) }
        device.hangUp()
        until { it.link == CastLink.Reconnecting }
        until { it.link == CastLink.Connected }
        assertEquals(false, client.state.value.verified)
    }

    /** Another machine may have taken its address, or announce itself under its name. */
    @Test
    fun aDeviceThatProvedItselfIsNotReplacedByOneThatDoesNot() = runBlocking {
        client.load(media("one"))
        start()
        untilPlayback(CastPlayback.Playing)
        for (answer in listOf(null, TestCastCertificates.error())) {
            val challenges = device.heard.count { it == "CHALLENGE" }
            device.proves = { answer }
            device.hangUp()
            until { it.link == CastLink.Reconnecting }
            val before = device.heard.count { it == "GET_STATUS" }
            device.untilHeard("CHALLENGE", times = challenges + 2)
            assertEquals(before, device.heard.count { it == "GET_STATUS" })
            assertEquals(CastLink.Reconnecting, client.state.value.link)
            device.proves = { TestCastCertificates.proof(it) }
            until { it.link == CastLink.Connected }
            assertEquals(true, client.state.value.verified)
        }
    }

    /**
     * Anyone on the network may pass for a Cast device until it is asked to prove itself. What such
     * a machine asks waits with it, but for the few questions being dealt with, and the answers it
     * does not take are few too: past [MOST_UNSAID] of them the client hangs up.
     */
    @Test
    fun aMachineThatSendsWithoutPauseAndNeverReadsHoldsNothingUp() = runBlocking {
        FloodingMachine().use { machine ->
            // It never gives up by itself, however long the computer takes.
            val flooded = CastV2Client(machine::connect, CastTiming(launch = 1.hours))
            val end = scope.async { flooded.run() }
            withTimeout(30.seconds) { while (machine.hungUpOn < 1) delay(5) }
            // Besides those waiting, one being written, and one read, one passed on and one dealt
            // with.
            assertTrue("${machine.mostHeld} held", machine.mostHeld <= MOST_UNSAID + 4)
            flooded.leave()
            assertEquals(CastEnd.Left, withTimeout(30.seconds) { end.await() })
        }
    }

    @Test
    fun aClientThatIsCancelledEndsThoughTheMachineNeverReads() = runBlocking {
        FloodingMachine().use { machine ->
            val work = scope.async {
                CastV2Client(machine::connect, CastTiming(launch = 1.hours)).run()
            }
            // Its answers wait: the one it writes, for the machine to read.
            withTimeout(30.seconds) { while (machine.mostHeld < MOST_UNSAID / 2) delay(5) }
            withTimeout(30.seconds) { work.cancelAndJoin() }
        }
    }

    @Test
    fun leavingWhileTheDeviceIsYetToProveItselfAgainClosesItsPlayer() = runBlocking {
        client.load(media("one"))
        val end = start()
        untilPlayback(CastPlayback.Playing)
        device.proves = { null }
        device.hangUp()
        device.untilHeard("CHALLENGE", times = 2)
        client.leave()
        assertEquals(CastEnd.Left, withTimeout(10.seconds) { end.await() })
        assertNull(device.session)
    }

    @Test
    fun messagesSurviveTheWire() {
        val long = CastMessage(SENDER, RECEIVER, NS_MEDIA, "Rádio ".repeat(300))
        val read = CastMessage.decode(long.encoded())
        assertEquals(
            listOf(long.source, long.destination, long.namespace, long.text),
            listOf(read.source, read.destination, read.namespace, read.text),
        )
        // As the protocol's definition lays the fields out: an empty message from a to b.
        val bytes = CastMessage("a", "b", "n", "").encoded()
        assertTrue(
            byteArrayOf(8, 0, 18, 1, 97, 26, 1, 98, 34, 1, 110, 40, 0, 50, 0).contentEquals(bytes),
        )
    }
}

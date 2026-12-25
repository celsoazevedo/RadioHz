package com.celsoazevedo.radiohz.playback.cast

import com.celsoazevedo.radiohz.playback.cast.CastCommands.Answer
import com.celsoazevedo.radiohz.playback.cast.CastCommands.Status
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What the app asks of a Cast device through Google's library, over connections that die. */
@OptIn(ExperimentalCoroutinesApi::class) // advanceTimeBy
class CastCommandsTest {
    /** The device, which plays [status]; what it hears waits in [heard] for the test to answer. */
    private class Device {
        var status: Status? = null
        val heard = mutableListOf<String>()
        private val answers = mutableMapOf<String, (Answer) -> Unit>()

        fun answer(what: String, answer: Answer = Answer.Done) = answers.getValue(what)(answer)

        /** A connection to it: the library makes a new player for each, which knows nothing yet. */
        inner class Connection : CastCommands.Player {
            override var status: Status? = null

            override fun load(media: CastMedia, answered: (Answer) -> Unit) =
                hear("load ${media.title}", answered)

            override fun pause(answered: (Answer) -> Unit) = hear("pause", answered)

            override fun stop(answered: (Answer) -> Unit) = hear("stop", answered)

            override fun refresh(answered: (Answer) -> Unit) = hear("refresh", answered)

            private fun hear(what: String, answered: (Answer) -> Unit) {
                heard += what
                answers[what] = answered
            }
        }
    }

    private val device = Device()
    private var shown: CastPlayback? = null
    private lateinit var commands: CastCommands
    private lateinit var connection: Device.Connection

    private fun casting(test: TestScope.() -> Unit) = runTest {
        commands = CastCommands(backgroundScope, loadLimit = 30.seconds) { shown = it }
        test()
    }

    private fun connect() {
        connection = device.Connection()
        commands.connected(connection)
    }

    /** The device says what it does, to everyone. */
    private fun says(playback: CastPlayback?, name: String) {
        connection.status = Status(playback, media(name).url)
        commands.statusChanged()
    }

    private fun answers(what: String, playback: CastPlayback?, name: String) {
        says(playback, name)
        device.answer(what)
    }

    private fun playOne() {
        connect()
        commands.load(media("one"))
        answers("load one", CastPlayback.Playing, "one")
        assertEquals(CastPlayback.Playing, shown)
        device.heard.clear()
    }

    private fun media(name: String) =
        CastMedia("http://radio.example/$name", "audio/mpeg", name, imageUrl = null)

    @Test
    fun aStreamAskedForBeforeTheDeviceIsConnectedPlaysOnceItIs() = casting {
        commands.load(media("one"))
        assertEquals(CastPlayback.Loading, shown)
        connect()
        assertEquals(listOf("load one"), device.heard)
    }

    @Test
    fun aStatusOfTheStreamBeforeIsNotTheNewOnes() = casting {
        playOne()
        commands.load(media("two"))
        says(CastPlayback.Playing, "one")
        says(CastPlayback.Idle, "one")
        assertEquals(CastPlayback.Loading, shown)
        answers("load two", CastPlayback.Playing, "two")
        assertEquals(CastPlayback.Playing, shown)
    }

    @Test
    fun aStreamStoppedWhileItLoadsIsStoppedOnceTheDeviceHasIt() = casting {
        connect()
        commands.load(media("one"))
        commands.stop()
        assertEquals(listOf("load one"), device.heard)
        answers("load one", CastPlayback.Playing, "one")
        assertEquals(listOf("load one", "stop"), device.heard)
        assertEquals(CastPlayback.Idle, shown)
        says(CastPlayback.Playing, "one")
        assertEquals(CastPlayback.Idle, shown)
    }

    @Test
    fun aStreamPausedWhileItLoadsIsStopped() = casting {
        connect()
        commands.load(media("one"))
        commands.pause()
        answers("load one", CastPlayback.Playing, "one")
        assertEquals(listOf("load one", "stop"), device.heard)
        assertEquals(CastPlayback.Idle, shown)
    }

    @Test
    fun anAnswerToAStreamAskedForEarlierIsNotTheLastOnes() = casting {
        connect()
        commands.load(media("one"))
        commands.stop()
        val late = { device.answer("load one") }
        commands.load(media("two"))
        commands.stop()
        late()
        assertEquals(listOf("load one", "load two"), device.heard)
        answers("load two", CastPlayback.Playing, "two")
        assertEquals("stop", device.heard.last())
    }

    @Test
    fun aStreamTheDeviceRefusesHasFailed() = casting {
        connect()
        commands.load(media("one"))
        device.answer("load one", Answer.Refused)
        assertEquals(CastPlayback.Failed, shown)
    }

    @Test
    fun aStreamNeverAnsweredHasFailedAndIsStoppedIfItPlaysAfterAll() = casting {
        connect()
        commands.load(media("one"))
        advanceTimeBy(31.seconds)
        assertEquals(CastPlayback.Failed, shown)
        assertEquals("refresh", device.heard.last())
        says(CastPlayback.Playing, "one")
        assertEquals("stop", device.heard.last())
        assertEquals(CastPlayback.Failed, shown)
    }

    @Test
    fun aStreamLostWithTheConnectionIsGivenAgain() = casting {
        playOne()
        commands.load(media("two"))
        commands.suspended()
        advanceTimeBy(60.seconds)
        assertEquals(CastPlayback.Loading, shown)
        connect()
        assertEquals(listOf("load two", "load two"), device.heard)
        answers("load two", CastPlayback.Playing, "two")
        assertEquals(CastPlayback.Playing, shown)
    }

    @Test
    fun pauseGivenWhileTheConnectionIsLostReachesTheDevice() = casting {
        playOne()
        commands.suspended()
        commands.pause()
        connect()
        assertEquals(listOf("refresh"), device.heard)
        answers("refresh", CastPlayback.Playing, "one")
        assertEquals(listOf("refresh", "pause"), device.heard)
        answers("pause", CastPlayback.Paused, "one")
        assertEquals(CastPlayback.Paused, shown)
    }

    @Test
    fun pauseWrittenToADeadConnectionIsGivenAgainUntilAnswered() = casting {
        playOne()
        commands.pause()
        device.answer("pause", Answer.Lost)
        commands.suspended()
        connect()
        answers("refresh", CastPlayback.Playing, "one")
        assertEquals(listOf("pause", "refresh", "pause"), device.heard)
        answers("pause", CastPlayback.Paused, "one")
        commands.suspended()
        connect()
        answers("refresh", CastPlayback.Playing, "one")
        assertEquals(listOf("pause", "refresh", "pause", "refresh"), device.heard)
        assertEquals(CastPlayback.Playing, shown)
    }

    /** Else the television would play on, while the phone shows the station paused. */
    @Test
    fun aDeviceThatWillNotPauseIsStopped() = casting {
        playOne()
        commands.pause()
        device.answer("pause", Answer.Refused)
        assertEquals(listOf("pause", "stop"), device.heard)
        assertEquals(CastPlayback.Idle, shown)
        device.answer("stop", Answer.Refused)
        says(CastPlayback.Playing, "one")
        assertEquals("Told once", listOf("pause", "stop"), device.heard)
    }

    @Test
    fun stopWithoutAnAnswerIsGivenAgain() = casting {
        playOne()
        commands.stop()
        commands.suspended()
        connect()
        answers("refresh", CastPlayback.Playing, "one")
        assertEquals(listOf("stop", "refresh", "stop"), device.heard)
        assertEquals(CastPlayback.Idle, shown)
    }

    @Test
    fun aNewStreamTakesThePlaceOfAPauseNotGivenYet() = casting {
        playOne()
        commands.suspended()
        commands.pause()
        commands.load(media("two"))
        connect()
        answers("load two", CastPlayback.Playing, "two")
        assertEquals(listOf("load two"), device.heard)
    }

    @Test
    fun aStatusOfTheNewConnectionDoesAsWellAsTheAnswerAskedFor() = casting {
        playOne()
        commands.suspended()
        commands.pause()
        connect()
        says(CastPlayback.Playing, "one")
        device.answer("refresh")
        assertEquals(listOf("refresh", "pause"), device.heard)
    }

    @Test
    fun aStreamThatStoppedWhileTheConnectionWasLostHasEnded() = casting {
        playOne()
        commands.suspended()
        connect()
        device.answer("refresh")
        assertEquals(CastPlayback.Ended, shown)
    }

    @Test
    fun someoneElsesStreamOnTheSamePlayerIsNeitherShownNorStopped() = casting {
        playOne()
        says(CastPlayback.Idle, "one")
        assertEquals(CastPlayback.Idle, shown)
        says(CastPlayback.Playing, "theirs")
        assertEquals(CastPlayback.Idle, shown)
        commands.stop()
        assertEquals(emptyList<String>(), device.heard)
    }

    @Test
    fun theDevicesAnswersAreToldFromMessagesLost() {
        assertEquals(Answer.Done, castAnswerOf(0))
        for (status in listOf(2001, 2100, 2101)) assertEquals(Answer.Refused, castAnswerOf(status))
        // NETWORK_ERROR, TIMEOUT, API_NOT_CONNECTED, CANCELED, the connection suspended, REPLACED.
        for (status in listOf(7, 15, 17, 2002, 2016, 2103)) {
            assertEquals(Answer.Lost, castAnswerOf(status))
        }
    }

    @Test
    fun onlyAnEndNobodyAskedForIsAFailure() {
        // As Google Play services sorts them: stopped, taken over, moved, cancelled.
        for (reason in listOf(2, 3, 9, 11)) assertNull(castFailureOf(true, 2050, reason))
        // As the codes say themselves: closed on the device, a connection cancelled.
        assertNull(castFailureOf(started = true, status = 0, reason = 0))
        assertNull(castFailureOf(started = true, status = 2005, reason = 0))
        assertNull(castFailureOf(started = false, status = 2002, reason = 0))
        // The socket, a time-out, the network.
        for (reason in listOf(0, 6, 7, 8)) {
            assertEquals(CastFailure.ConnectionLost, castFailureOf(true, 7, reason))
            assertEquals(CastFailure.CouldNotConnect, castFailureOf(false, 7, reason))
        }
    }

    private var level: Float? = 0.5f
    private val written = mutableListOf<Float>()
    private var slider: Float? = null

    private fun TestScope.volume() =
        CastVolume(backgroundScope, { level }, { written += it }, limit = 2.seconds) { slider = it }

    @Test
    fun theVolumeAskedForShowsAtOnceAndDoesNotJumpBack() = runTest {
        val volume = volume()
        volume.connected()
        volume.ask(0.55f)
        assertEquals(0.55f, slider)
        volume.ask(0.6f)
        level = 0.55f // The device answers the first.
        volume.changed()
        assertEquals(0.6f, slider)
        level = 0.6f
        volume.changed()
        level = 0.2f // Someone turns it down on the device.
        volume.changed()
        assertEquals(0.2f, slider)
    }

    @Test
    fun aVolumeTheDeviceNeverTookIsNotShownForLong() = runTest {
        val volume = volume()
        volume.connected()
        volume.ask(0.9f)
        advanceTimeBy(3.seconds)
        assertEquals(0.5f, slider)
        volume.suspended()
        volume.connected()
        assertEquals(listOf(0.9f, 0.9f), written)
    }

    @Test
    fun aVolumeAskedForWhileTheConnectionIsLostReachesTheDevice() = runTest {
        val volume = volume()
        volume.connected()
        volume.suspended()
        volume.ask(0.7f)
        advanceTimeBy(3.seconds)
        assertEquals(0.7f, slider)
        volume.connected()
        assertEquals(listOf(0.7f), written)
        assertEquals(0.7f, slider)
    }
}

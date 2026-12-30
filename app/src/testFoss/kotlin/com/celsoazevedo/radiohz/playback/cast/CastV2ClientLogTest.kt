package com.celsoazevedo.radiohz.playback.cast

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.DebugLogLines
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** What the debug log keeps of what a Cast device says. */
@RunWith(AndroidJUnit4::class)
class CastV2ClientLogTest {
    @get:Rule val log = DebugLogLines()

    private val device = FakeCastDevice()

    @After fun close() = device.close()

    /**
     * A device tells everyone connected to it what it shows, whatever app shows it: the log holds
     * only what the client reads, in words of the protocol.
     */
    @Test
    fun whatADeviceShowsIsNotKept() = runBlocking {
        log.on()
        val client = CastV2Client(device::connect, CastTiming())
        client.load(CastMedia("http://radio.example/one", "audio/mpeg", "one", imageUrl = null))
        val work = async { client.run() }
        withTimeout(10.seconds) { client.state.first { it.playback == CastPlayback.Playing } }
        device.say(
            NS_RECEIVER,
            """{"type":"RECEIVER_STATUS","status":{"volume":{"level":0.25},"applications":[
                {"appId":"$DEFAULT_RECEIVER","sessionId":"${device.session}"},
                {"appId":"233637DE","displayName":"$SECRET","statusText":"$SECRET"}]}}""",
        )
        device.say(
            NS_MEDIA,
            """{"type":"MEDIA_STATUS","status":[{"mediaSessionId":7,"playerState":"$SECRET",
                "idleReason":"$SECRET","currentTime":12.9,"media":{"contentId":"$SECRET",
                "metadata":{"title":"$SECRET"}}}]}""",
        )
        device.say(NS_MEDIA, """{"type":"$SECRET"}""")
        device.untilTakenIn()
        work.cancelAndJoin()

        assertEquals(emptyList<String>(), log.lines().filter { SECRET in it })
        assertEquals(
            listOf(
                "cast: received MEDIA_STATUS to request 3, stream 1 PLAYING",
                "cast: received RECEIVER_STATUS, volume 0.25, our player, another app",
                "cast: received MEDIA_STATUS, stream 7 something else something else at 12 s",
                "cast: received something else",
            ),
            log.lines("cast: received ").takeLast(4),
        )
    }

    private companion object {
        const val SECRET = "A film someone watches"
    }
}

package com.celsoazevedo.radiohz.playback.cast

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.withinProcessorTime
import com.celsoazevedo.radiohz.playback.cast.dlna.RefusedException
import com.celsoazevedo.radiohz.playback.recording.PcmForm
import com.celsoazevedo.radiohz.testing.DebugLogLines
import java.lang.management.ManagementFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * How the debug log writes what casting is of (docs/features/settings-and-menu.md, the debug log).
 */
@RunWith(AndroidJUnit4::class)
class CastLogTest {
    @get:Rule val log = DebugLogLines()

    @Test
    fun whatTheRelaySendsIsNamedAndSaidToBeConvertedOrKept() {
        val converted = RelayOutput.Encoded(RecordingFormat.Aac, converted = true)
        val kept = RelayOutput.Encoded(RecordingFormat.Mp3, converted = false)
        assertEquals("Aac (converted)", converted.forLog())
        assertEquals("Mp3 (kept)", kept.forLog())
        assertEquals("Wav", RelayOutput.Pcm(PcmForm.Wav, 44_100).forLog())
        assertEquals("L16", RelayOutput.Pcm(PcmForm.L16, 48_000).forLog())
    }

    @Test
    fun aDeviceHasItsModelWhereItGivesOne() {
        assertEquals("Kitchen (One)", CastDevice("1", "Kitchen", "One").forLog())
        assertEquals("Kitchen", CastDevice("1", "Kitchen", model = null).forLog())
    }

    /** A device that gives no name is shown by its ID, which the log leaves out. */
    @Test
    fun aDeviceKnownOnlyByItsIdIsNotNamed() {
        val id = "0123456789abcdef0123456789abcdef"
        assertEquals("a device with no name", CastDevice(id, id, model = null).forLog())
        assertEquals("a device with no name", CastDevice(id, "Speaker-$id", null).forLog())
    }

    /**
     * The user may attach the log to a public issue: no numeric address is in a line of casting's,
     * whatever an error quotes, a device is sent or a device calls itself, whether the text is a
     * valid address or only looks like one.
     */
    @Test
    fun noLineOfCastingHoldsANumericAddress() {
        val lines =
            mapOf(
                "failed: failed to connect to /192.168.1.19 (port 8009) from /192.168.1.5 " +
                    "(port 40000) after 5000ms" to
                    "failed: failed to connect to /(IPv4 address) (port 8009) from " +
                        "/(IPv4 address) (port 40000) after 5000ms",
                "Failed to connect to /10.0.0.7:9197" to
                    "Failed to connect to /(IPv4 address):9197",
                "connect to /fe80::1a2b:3c4d%wlan0 (port 8009)" to
                    "connect to /(IPv6 address) (port 8009)",
                "connect to /fe80:0:0:0:1:2:3:4%wlan0 (port 8009)" to
                    "connect to /(IPv6 address) (port 8009)",
                "connect to /::ffff:192.168.1.5 (port 8009)" to
                    "connect to /(IPv6 address) (port 8009)",
                "connect to /2001:db8::19 (port 8009)" to "connect to /(IPv6 address) (port 8009)",
                "offered http://192.168.1.5:41234/0a1b" to
                    "offered http://(IPv4 address):41234/0a1b",
                "offered http://[2001:db8::5]:38211/stream" to
                    "offered http://[(IPv6 address)]:38211/stream",
                "load http://185.33.21.112:8000/live" to "load http://(IPv4 address):8000/live",
                "load http://[2a01:4f8::2]:8000/live" to "load http://[(IPv6 address)]:8000/live",
                // No address, though it looks like one: to ask what it is would look its name up.
                "found //1::2::3 (Chromecast)" to "found //(IPv6 address) (Chromecast)",
                "found //12345::1 (Chromecast)" to "found //(IPv6 address) (Chromecast)",
                "found //::1.abc.de (Chromecast)" to "found //(IPv6 address) (Chromecast)",
                "load http://[fe80::1%25wlan0]:8009/x" to "load http://[(IPv6 address)]:8009/x",
                // No interface has a name this long: what follows is other text.
                "found //::1%${"a".repeat(30)}" to "found //(IPv6 address)${"a".repeat(13)}",
                "load https://radio.example/1.2.3/12:48:10" to
                    "load https://radio.example/1.2.3/12:48:10",
            )
        log.on()
        lines.keys.forEach {
            castLog(it)
            relayLog(it)
            dlnaLog(it)
        }
        assertEquals(
            lines.values.flatMap { listOf("cast: $it", "relay: $it", "DLNA: $it") },
            log.lines(),
        )
    }

    /** A device can call itself anything, of any length: each character is read a few times. */
    @Test
    fun aHugeHostileLineIsReadInLinearTime() {
        log.on()
        val hostile =
            listOf("a", "1", ":", "a:", "1::", "1:2:3:4:", "1.2.3.", "//[1::", "-::%a", "1.2.3.4 ")
                .map {
                    it.repeat(HUGE / it.length)
                }
        withinProcessorTime(HUGE_SECONDS) { hostile.forEach { castLog(it) } }
    }

    /**
     * With the log off a line is not read, let alone written anew: the bytes this thread allocates
     * for one full of addresses, once the classes are loaded, are fewer than its characters.
     */
    @Test
    fun nothingIsBuiltWhileTheLogIsOff() {
        val line = "/192.168.1.19 ".repeat(HUGE / 14)
        val threads = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        listOf<(String) -> Unit>(::castLog, ::relayLog, ::dlnaLog).forEach { add ->
            add("connected")
            val before = threads.currentThreadAllocatedBytes
            add(line)
            val allocated = threads.currentThreadAllocatedBytes - before
            assertTrue("Allocated $allocated bytes", allocated < line.length)
        }
    }

    @Test
    fun aRefusalHasItsNumberOrSaysThatThereIsNone() {
        assertEquals("Refused, error 718", RefusedException(718).message)
        assertEquals("Refused, no error number", RefusedException(null).message)
    }

    private companion object {
        const val HUGE = 200_000
        const val HUGE_SECONDS = 5.0
    }
}

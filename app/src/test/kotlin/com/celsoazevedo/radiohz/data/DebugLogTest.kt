package com.celsoazevedo.radiohz.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.DebugLogLines
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/** The debug log (docs/features/settings-and-menu.md, about), in a file of the test's own. */
@RunWith(AndroidJUnit4::class)
class DebugLogTest {
    @get:Rule val folder = TemporaryFolder()

    private val file by lazy { File(folder.root, "debug_log.txt") }

    @After
    fun switchTheLogOff() {
        DebugLog.keep(false, file)
    }

    /** What the log has written, once every line added before has been: the report's lines. */
    private fun kept(): List<String> {
        val report = ByteArrayOutputStream().also { DebugLog.writeReport(it, "Header") }
        return report.toString().lines().drop(1).takeWhile { !it.startsWith("--- Android") }
    }

    @Test
    fun oneIsSingularAndAnyOtherCountPlural() {
        assertEquals("0 servers", counted(0, "server", "servers"))
        assertEquals("1 server", counted(1, "server", "servers"))
        assertEquals("2 entries", counted(2L, "entry", "entries"))
    }

    /** What the log's tests check of every line they collect. */
    @Test
    fun aLineWithoutItsAreaIsFound() {
        val wrong = listOf("connected", "phone: connected", "relay sending", "dlna: found", "> {}")
        val lines = wrong + DebugLogLines.AREAS.map { "$it: something" }
        assertEquals(wrong, DebugLogLines.linesWithoutArea(lines))
    }

    @Test
    fun whileOffNothingIsKeptOrWritten() {
        DebugLog.add("player: Playing")

        assertFalse(DebugLog.on.value)
        assertEquals(listOf(""), kept())
        assertFalse(file.exists())
    }

    /** Each line goes into the file with the date and time it was added, in the order added. */
    @Test
    fun whileOnEachLineIsKeptWithItsTime() {
        DebugLog.keep(true, file)
        DebugLog.add("player: Connecting")
        DebugLog.add("player: Playing")

        val lines = kept()
        assertTrue(DebugLog.on.value)
        assertTrue(lines[0], lines[0].matches(Regex("""$TIME debug log: on, process \d+""")))
        assertTrue(lines[1], lines[1].matches(Regex("""$TIME player: Connecting""")))
        assertTrue(lines[2], lines[2].matches(Regex("""$TIME player: Playing""")))
        assertEquals(lines.dropLast(1).joinToString("\n") + "\n", file.readText())
    }

    /** A file left by the process before, which had the log on, goes on after its lines. */
    @Test
    fun aRestartGoesOnAfterWhatTheFileHeld() {
        file.writeText("2026-12-27 10:00:00.000 before the restart\n")

        DebugLog.keep(true, file)
        DebugLog.add("after the restart")

        val lines = kept()
        assertEquals("2026-12-27 10:00:00.000 before the restart", lines[0])
        assertTrue(lines[2], lines[2].endsWith(" after the restart"))
    }

    @Test
    fun turningItOffDeletesTheFileAndKeepsNoMore() {
        DebugLog.keep(true, file)
        DebugLog.add("player: Playing")
        kept()

        DebugLog.keep(false, file)
        DebugLog.add("player: Paused")

        assertEquals(listOf(""), kept())
        assertFalse(file.exists())
    }

    /**
     * Off as the process starts, a file left by one that ended before it could delete it goes, with
     * what a trim cut short left beside it.
     */
    @Test
    fun offAtTheStartDeletesAFileLeftBehind() {
        file.writeText("2026-12-27 10:00:00.000 left behind\n")
        val trimmed = File(file.path + ".new").apply { writeText("cut short") }

        DebugLog.keep(false, file)

        assertEquals(listOf(""), kept())
        assertFalse(file.exists())
        assertFalse(trimmed.exists())
    }

    /**
     * A process an alarm starts rings before the settings are read: with the file there, as it is
     * only while the switch is on, the log goes on at once, and keeps what follows.
     */
    @Test
    fun resumeGoesOnAtOnceWhenTheFileIsThere() {
        file.writeText("2026-12-27 10:00:00.000 before the restart\n")

        DebugLog.resume(file)
        DebugLog.add("alarms: alarm 1 rings")

        val lines = kept()
        assertTrue(DebugLog.on.value)
        assertEquals("2026-12-27 10:00:00.000 before the restart", lines[0])
        assertTrue(lines[1], lines[1].matches(Regex("""$TIME debug log: on, process \d+""")))
        assertTrue(lines[2], lines[2].endsWith(" alarms: alarm 1 rings"))
    }

    @Test
    fun resumeWithoutTheFileStaysOff() {
        DebugLog.resume(file)
        DebugLog.add("alarms: alarm 1 rings")

        assertFalse(DebugLog.on.value)
        assertEquals(listOf(""), kept())
        assertFalse(file.exists())
    }

    /** Past its cap, the oldest half of the file goes, from the start of a line. */
    @Test
    fun pastItsCapTheOldestHalfGoes() {
        DebugLog.keep(true, file)
        val long = "x".repeat(10_000)
        repeat(150) { DebugLog.add("$it $long") }

        val lines = kept().dropLast(1)
        assertTrue(file.length() <= DebugLog.CAP)
        assertTrue(file.length() > DebugLog.CAP / 4)
        assertTrue(lines.first(), lines.first().matches(Regex("""$TIME \d+ x+""")))
        assertFalse(lines.any { it.contains(" debug log: on") })
        assertTrue(lines.last(), lines.last().matches(Regex("""$TIME 149 x+""")))
    }

    /**
     * The report is the header, the lines kept, then Android's log under its heading, or, where it
     * cannot be read, as on the JVM, a line that says so.
     */
    @Test
    fun theReportHasTheHeaderTheLinesAndAndroidsLog() {
        DebugLog.keep(true, file)
        DebugLog.add("message: recording_not_started")

        val report =
            ByteArrayOutputStream().also { DebugLog.writeReport(it, "Header") }.toString().lines()

        assertEquals("Header", report[0])
        assertTrue(report[2], report[2].endsWith(" message: recording_not_started"))
        assertEquals("", report[3])
        assertEquals("--- Android's log of the app, its last 2,000 lines ---", report[4])
        assertTrue(report[5], report[5].startsWith("Android's log could not be read: "))
    }

    /**
     * The user may attach the report to a public issue. When a connection fails, Android's message
     * gives the device's own address after the server's (libcore,
     * `IoBridge.createMessageForException`): it is not in the report, in any area's line, while the
     * server's is. A line kept before the app took it out, as by an older version, is written
     * without it too.
     */
    @Test
    fun theReportNeverHasTheDevicesOwnAddress() {
        val own =
            listOf(
                "192.168.1.20",
                "2001:db8:1:2:3:4:5:6",
                "2001:db8::20",
                "fd00::20",
                "fe80::1a2b:3c4d%wlan0",
                "fe80::1a2b:3c4d%v4-rmnet_data0",
                "::ffff:192.168.1.20",
                "::",
            )
        val failure = { address: String ->
            "player: connection failed: ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT, " +
                "androidx.media3.datasource.HttpDataSource\$HttpDataSourceException: " +
                "java.net.SocketTimeoutException: failed to connect to " +
                "radio.example/203.0.113.5 (port 80) from /$address (port 41234) after 10000ms: " +
                "isConnected failed: ETIMEDOUT (Connection timed out)"
        }
        file.writeText("2026-12-27 10:00:00.000 ${failure(own.first())}\n")

        DebugLog.keep(true, file)
        own.forEach { DebugLog.add(failure(it)) }
        val toIpv6 = "recording: failed to connect to /2001:db8::5 (port 80) from /"
        DebugLog.add("${toIpv6}fe80::1%wlan0")

        val lines = kept().dropLast(1).filterNot { " debug log: on" in it }
        val without = failure("(this device's address)")
        assertEquals(
            List(own.size + 1) { without } + "$toIpv6(this device's address)",
            lines.map { it.substringAfter(' ').substringAfter(' ') },
        )
    }

    /** A path after "from", casting's words in place of an address and a server's address stay. */
    @Test
    fun theReportKeepsWhatIsNoAddress() {
        val lines =
            listOf(
                "relay: failed to connect to /(IPv4 address) (port 80) from /(IPv4 address) (port 9)",
                "player: loaded from /data/app/base.apk",
                "player: no stream found at http://203.0.113.5:8000/live: java.io.IOException: " +
                    "HTTP 404",
            )
        DebugLog.keep(true, file)
        lines.forEach(DebugLog::add)

        assertEquals(
            lines,
            kept().drop(1).dropLast(1).map { it.substringAfter(' ').substringAfter(' ') },
        )
    }

    /**
     * A line can hold any text a server sent, of any length: each character is read a few times.
     */
    @Test
    fun aHugeHostileLineIsWrittenInLinearTime() {
        val hostile =
            listOf(" from /1", " from /", " from /::", "1:", "f", "from ", " from /a").map {
                it.repeat(HUGE / it.length)
            }
        file.writeText(hostile.joinToString("\n") + "\n" + " from /1" + "1".repeat(HUGE))
        DebugLog.keep(true, file)
        kept()
        withinProcessorTime(HUGE_SECONDS) { kept() }
    }

    private companion object {
        const val HUGE = 100_000
        const val HUGE_SECONDS = 5.0
        const val TIME = """\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}\.\d{3}"""
    }
}

package com.celsoazevedo.radiohz.testing

import com.celsoazevedo.radiohz.data.DebugLog
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.rules.ExternalResource
import org.junit.rules.TemporaryFolder

/**
 * The debug log for a test (docs/features/settings-and-menu.md, the debug log): [on] switches it
 * on, in a file of the test's own, and it goes off after the test; [lines] gives what it kept.
 */
class DebugLogLines : ExternalResource() {
    private val folder = TemporaryFolder()

    private val file
        get() = File(folder.root, "debug_log.txt")

    override fun before() = folder.create()

    override fun after() {
        DebugLog.keep(false, file)
        folder.delete()
    }

    fun on() = DebugLog.keep(true, file)

    /**
     * The lines kept, once every line added before has been written, without their times and the
     * line the log starts with; none while it is off.
     */
    fun lines(): List<String> {
        val report = ByteArrayOutputStream().also { DebugLog.writeReport(it, "Header") }
        return report
            .toString()
            .lines()
            .drop(1)
            .takeWhile { !it.startsWith("--- Android") }
            .filter { it.isNotEmpty() }
            .map { it.substringAfter(' ').substringAfter(' ') }
            .filterNot { it.startsWith("debug log on") }
    }

    /** The lines kept that start with [area], as "alarms: ". */
    fun lines(area: String): List<String> = lines().filter { it.startsWith(area) }
}

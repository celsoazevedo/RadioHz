package com.celsoazevedo.radiohz.data

import android.content.Context
import android.os.Process
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The debug log (docs/features/settings-and-menu.md, the debug log): what the app does, a line at a
 * time, each with the time it was added, kept in a file in the app's private storage while the user
 * has it switched on, and nowhere while it is off. The file outlives the process, so a problem
 * after a restart is in it too; past [CAP] bytes its oldest half goes. Lines are written in the
 * order they were added, on a thread of the log's own, so that adding one never waits for the disk.
 */
object DebugLog {
    private val file = MutableStateFlow<File?>(null)

    /** The one thread that writes, trims and reads the file, in the order asked. */
    private val disk = Executors.newSingleThreadExecutor { Thread(it, "DebugLog") }

    /** The file's size, as the log has written it; read and written on [disk] alone. */
    private var size = 0L

    private val keeping = MutableStateFlow(false)

    /** Whether the log is on, keeping what it is given. */
    val on: StateFlow<Boolean> = keeping.asStateFlow()

    /** Keeps [line], with the time now, while the log is on; while it is off, does nothing. */
    fun add(line: String) {
        val to = file.value ?: return
        val stamped = "${LocalDateTime.now().format(DEBUG_LOG_TIME)} $line\n"
        disk.execute { if (file.value === to) append(to, stamped) }
    }

    /**
     * On, keeps lines in [file] from now on, after what it holds; off, keeps none and deletes
     * [file], as any left by a process that ended before it could. The settings call it with the
     * debug log's switch.
     */
    fun keep(on: Boolean, file: File) {
        if (on && this.file.value == file) return
        this.file.value = if (on) file else null
        disk.execute {
            if (on) {
                size = file.length()
            } else {
                file.delete()
                trimmedOf(file).delete()
            }
        }
        if (on) add("debug log: on, process ${Process.myPid()}")
        // After its first line, so that what follows the switch comes after it.
        keeping.value = on
    }

    /**
     * Goes on at once, keeping lines in [file], when [file] is there: it is only while the switch
     * is on. The app calls it as it starts, since a process an alarm starts rings before the
     * settings, which [keep] follows, can be read.
     */
    fun resume(file: File) {
        if (file.exists()) keep(true, file)
    }

    /**
     * Writes the report the user saves to [out]: [header], the lines kept, then the app's own lines
     * of Android's log, under a heading line, all without the device's own address
     * ([withoutOwnAddress]). Blocks until it is written, so it runs off the main thread; throws
     * when [out] cannot be written.
     */
    fun writeReport(out: OutputStream, header: String) {
        // On the log's thread, after every line added before, and before any added after.
        val kept =
            disk.submit(Callable { file.value?.takeIf { it.exists() }?.readText().orEmpty() }).get()
        val report = "$header\n$kept\n$ANDROID_LOG_HEADING\n${androidLog()}"
        out.write(withoutOwnAddress(report).toByteArray())
        out.flush()
    }

    private fun append(to: File, line: String) {
        try {
            val bytes = line.toByteArray()
            to.appendBytes(bytes)
            size += bytes.size
            if (size > CAP) trim(to)
        } catch (_: IOException) {
            // A full disk loses the line; the next one tries again.
        }
    }

    /** Keeps the newest half of [to], from the start of a line, written whole and moved over it. */
    private fun trim(to: File) {
        val kept =
            RandomAccessFile(to, "r").use { file ->
                val start = maxOf(0L, file.length() - CAP / 2)
                file.seek(start)
                ByteArray((file.length() - start).toInt()).also { file.readFully(it) }
            }
        val from = kept.indexOf('\n'.code.toByte()) + 1
        val trimmed = trimmedOf(to)
        trimmed.outputStream().use { it.write(kept, from, kept.size - from) }
        if (!trimmed.renameTo(to)) throw IOException("The trimmed log could not be moved")
        size = to.length()
    }

    /** Where [trim] writes what it keeps of [file], before moving it over [file]. */
    private fun trimmedOf(file: File) = File(file.path + ".new")

    /**
     * The app's own lines of Android's log, the newest [ANDROID_LOG_LINES]: Android lets an app
     * read only its own. Where it cannot be read, a line that says so.
     */
    private fun androidLog(): String =
        try {
            val process =
                ProcessBuilder(LOGCAT, "-d", "-t", ANDROID_LOG_LINES.toString())
                    .redirectErrorStream(true)
                    .start()
            try {
                process.inputStream.bufferedReader().use { it.readText() }
            } finally {
                process.destroy()
            }
        } catch (e: IOException) {
            "Android's log could not be read: $e\n"
        }

    /** The most the file holds, in bytes, before its oldest half goes. */
    internal const val CAP = 1_000_000L

    private const val ANDROID_LOG_LINES = 2_000
    private const val ANDROID_LOG_HEADING = "--- Android's log of the app, its last 2,000 lines ---"
    private const val LOGCAT = "/system/bin/logcat"
}

/**
 * [report] without the device's own address, which can identify the user's connection: the user may
 * attach the report to a public issue. When a connection fails, Android's message gives both ends,
 * "failed to connect to host/203.0.113.5 (port 80) from /192.168.1.20 (port 41234)", and the
 * server's stays, to find the fault by. Taken from the whole report as it is saved, so that it is
 * in no line, whoever wrote it: the app, an older version of it, or Android. By the look of the
 * text alone, never by a look-up.
 */
private fun withoutOwnAddress(report: String): String =
    report.replace(OWN_ADDRESS, " from /(this device's address)")

/** Any numeric address after "from /": IPv4, or IPv6 with its interface; but not a file's path. */
private val OWN_ADDRESS = Regex(""" from /(?:\d|[0-9A-Fa-f]{0,4}:)\S*""")

/** How the debug log writes a time: "2026-12-27 18:32:05.120", in the device's time zone. */
internal val DEBUG_LOG_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")

/** How the debug log writes how many: "1 connection", "2 connections". */
internal fun counted(count: Number, one: String, many: String): String =
    if (count.toLong() == 1L) "1 $one" else "$count $many"

/** The debug log's file, in the no-backup folder, which is neither backed up nor transferred. */
internal fun debugLogFile(context: Context) = File(context.noBackupFilesDir, "debug_log.txt")

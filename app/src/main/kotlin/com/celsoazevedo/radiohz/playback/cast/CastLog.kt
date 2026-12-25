package com.celsoazevedo.radiohz.playback.cast

import android.util.Log
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** Prototype only: what casting did, kept in memory, for the tester to share from the sheet. */
object CastLog {
    private const val KEPT = 600
    private const val SHARED = 100_000
    private val lines = ArrayDeque<String>()

    @Synchronized
    fun add(line: String) {
        Log.i("RadioHzCast", line)
        lines.addLast("${LocalTime.now().truncatedTo(ChronoUnit.MILLIS)} $line")
        if (lines.size > KEPT) lines.removeFirst()
    }

    /** The newest of it, which fits in what one app can hand another. */
    @Synchronized fun text(): String = lines.joinToString("\n").takeLast(SHARED)
}

package com.celsoazevedo.radiohz.playback.recording

import java.io.BufferedOutputStream
import java.io.OutputStream

/** The size of the buffer frames go through on their way to the file. */
internal const val BUFFER_BYTES = 16 * 1024

/**
 * How often the writer wakes to write what was queued and flush the buffer to the file: a crash
 * loses at most this much audio.
 */
internal const val FLUSH_EVERY_MS = 1_000L

/** How often the file is synced to the storage, besides when the recording stops. */
internal const val SYNC_EVERY_MS = 30_000L

/**
 * How much may be written between two syncs before the file is synced sooner: 24 MB, more than the
 * fastest MP3 or AAC brings in 30 seconds, so that free space is checked often enough for any
 * stream, such as FLAC at a high rate (docs/playback.md, writing).
 */
internal const val SYNC_EVERY_BYTES = 24L * 1024 * 1024

/**
 * The file of a recording in progress (docs/playback.md, writing): frames go through [writer] and a
 * buffer of [BUFFER_BYTES] to [output]; the buffer is flushed each time the writer wakes, every
 * second, and the file synced with [sync] every 30 seconds, or after [SYNC_EVERY_BYTES], and when
 * it is closed. Header bytes known only at the end go to the file through [overwrite] as it is
 * closed. Times are milliseconds on any steady clock, starting at [nowMs].
 */
internal class RecordingFile(
    val writer: FrameWriter,
    output: OutputStream,
    private val sync: () -> Unit,
    private val overwrite: (Overwrite) -> Unit,
    nowMs: Long,
) {
    private val buffer = BufferedOutputStream(output, BUFFER_BYTES)
    private var syncedAtMs = nowMs
    private var syncedBytes = 0L

    fun write(frame: ByteArray) = writer.write(frame, buffer)

    /**
     * Writes what the writer holds back, flushes the buffer, and syncs the file when 30 seconds
     * have passed since it was last synced, or 24 MB have been written. Returns whether it synced.
     * The writer calls it each time it wakes, every second; the flush does not wait for a whole
     * second on [nowMs], or a wake a little early would put it off to the next.
     */
    fun keepUp(nowMs: Long): Boolean {
        writer.flush(buffer)
        buffer.flush()
        val bytes = writer.bytesWritten
        if (nowMs - syncedAtMs < SYNC_EVERY_MS && bytes - syncedBytes < SYNC_EVERY_BYTES) {
            return false
        }
        sync()
        syncedAtMs = nowMs
        syncedBytes = bytes
        return true
    }

    /**
     * Writes the end of the file, flushes the buffer, writes the header bytes known only now, syncs
     * the file and closes it.
     */
    fun close() = buffer.use {
        val header = writer.end(it)
        it.flush()
        header?.let(overwrite)
        sync()
    }
}

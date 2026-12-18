package com.celsoazevedo.radiohz.playback.recording

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** How much audio [BitrateMeter] measures: 10 seconds of frames, in microseconds. */
private const val MEASURE_US = 10_000_000L

/**
 * The bitrates streams are usually sent at, in kbit/s: MPEG audio's bitrates and the usual AAC
 * settings.
 */
private val COMMON_KBPS =
    intArrayOf(8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320)

/**
 * How near a common bitrate a measured one must be to count as it, in per cent: 6. Neighbouring
 * common bitrates are at least 12.5% apart (112 and 128, 224 and 256 kbit/s), so no measured
 * bitrate is within 6% of two of them. AAC measured from its frames reads under its setting: the
 * frames come without their ADTS headers, and an encoder may spend less than it is set to. The test
 * fixtures' AAC reads up to 5.6% under (docs/playback.md, the player interface).
 */
private const val NEAR_COMMON_PERCENT = 6

/**
 * A measured bitrate, in bits per second, as the player shows it: the nearest common bitrate where
 * it is within [NEAR_COMMON_PERCENT] of it, otherwise the nearest whole kbit/s.
 */
internal fun roundedBitrate(bitsPerSecond: Long): Int {
    val common = COMMON_KBPS.minBy { abs(it * 1000L - bitsPerSecond) } * 1000L
    return if (abs(common - bitsPerSecond) * 100 <= common * NEAR_COMMON_PERCENT) common.toInt()
    else ((bitsPerSecond + 500) / 1000 * 1000).toInt()
}

/**
 * Measures the bitrate of the stream loaded from its encoded frames as the player reads them
 * (docs/playback.md, the player interface): the bytes of the frames over the time they span, once
 * they span [MEASURE_US], rounded by [roundedBitrate]. A frame's bytes last from its start to the
 * next frame's, so the bytes of every frame but the newest are over the time from the first frame's
 * start to the newest's.
 *
 * It measures once for the stream loaded, and keeps the figure through pauses and reconnects, so
 * that the line that shows it does not change again; it measures again only when another format is
 * reported, and drops the figure with [newStream]. Times start again with each connection, and a
 * frame read again after a reset is no later than the one before it, so either starts the count
 * again.
 *
 * Not thread-safe: its owner locks around every call. Nothing is allocated for a frame.
 */
@OptIn(UnstableApi::class)
internal class BitrateMeter {
    private val mutableBitrate = MutableStateFlow(0)

    /** The bitrate measured, in bits per second; 0 until it is measured. */
    val bitrate: StateFlow<Int> = mutableBitrate.asStateFlow()

    /** The format of the frames counted, or null until one is known. */
    private var format: Format? = null

    private var measured = false
    private var firstUs = C.TIME_UNSET
    private var lastUs = C.TIME_UNSET
    private var lastBytes = 0
    private var bytes = 0L

    /** Another stream was loaded: nothing of it is measured. */
    fun newStream() {
        format = null
        drop()
    }

    /** A connection began: its times start again. */
    fun newConnection() = restart()

    /**
     * The format of the frames that follow. Another format than the one before is measured afresh;
     * the same format again, as at a reconnect, keeps what was measured.
     */
    fun format(next: Format) {
        val before = format
        format = next
        if (before == null || !sameStream(before, next)) drop()
    }

    /** One frame of [size] bytes, at [timeUs] in its connection's time. */
    fun frame(timeUs: Long, size: Int) {
        if (measured || format == null) return
        if (firstUs == C.TIME_UNSET || timeUs <= lastUs) {
            firstUs = timeUs
            bytes = 0
        } else {
            bytes += lastBytes
            val spanUs = timeUs - firstUs
            if (spanUs >= MEASURE_US) {
                measured = true
                mutableBitrate.value = roundedBitrate(bytes * 8 * 1_000_000 / spanUs)
            }
        }
        lastUs = timeUs
        lastBytes = size
    }

    private fun drop() {
        measured = false
        mutableBitrate.value = 0
        restart()
    }

    private fun restart() {
        firstUs = C.TIME_UNSET
        lastUs = C.TIME_UNSET
        lastBytes = 0
        bytes = 0
    }
}

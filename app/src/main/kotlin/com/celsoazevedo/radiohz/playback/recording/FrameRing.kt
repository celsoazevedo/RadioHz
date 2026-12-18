package com.celsoazevedo.radiohz.playback.recording

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer

/**
 * The most bytes of frames read but not yet heard that [FrameRing] holds: 4 MB, which holds the 50
 * seconds Media3 reads ahead while offloaded up to 640 kbit/s (docs/playback.md, capture).
 */
internal const val RING_BYTES = 4 * 1024 * 1024

/**
 * The most frames [FrameRing] holds: 8,192, 87 seconds even of AAC at 96 kHz, the most frames a
 * second of any format recorded, and nearly three minutes at 48 kHz; so more than the 50 seconds
 * Media3 reads ahead.
 */
internal const val RING_FRAMES = 8_192

/**
 * The frames the player has read from the station's stream but not yet played, oldest first, each
 * with its format and its presentation time in the period's time (docs/playback.md, capture). Each
 * frame is copied once, into one array of bytes made at the first frame and reused after, until
 * [release].
 *
 * Frames leave it as they are heard, through a [Heard], which writes them while recording and drops
 * them otherwise. A frame is heard once the playing position reaches the next frame's start
 * ([heardUntil]), or its own start ([startedBy]), or when it must make room ([read]).
 *
 * A frame whose time is before the newest frame it has held since [clear] is a frame read again,
 * after a reset ([reset]), and is ignored, as is one at the same time while frames are read again:
 * so a frame is never heard twice. Two frames read once may share a time: Media3 gives a Vorbis
 * stream's first packet, which decodes to nothing, the time of the second.
 *
 * Not thread-safe: its owner locks around every call.
 */
@OptIn(UnstableApi::class)
internal class FrameRing(
    private val capacityBytes: Int = RING_BYTES,
    private val capacityFrames: Int = RING_FRAMES,
) {
    /**
     * Where a frame leaves the ring: [bytes] from [offset], [length] long, valid during the call.
     */
    fun interface Heard {
        fun frame(bytes: ByteArray, offset: Int, length: Int, format: Format)
    }

    private var bytes: ByteArray? = null
    private val times = LongArray(capacityFrames)
    private val offsets = IntArray(capacityFrames)
    private val lengths = IntArray(capacityFrames)
    private val formats = arrayOfNulls<Format>(capacityFrames)

    /** The slot of the oldest frame. */
    private var first = 0

    /** How many frames it holds. */
    var size = 0
        private set

    /** The time of the newest frame held or heard since [clear], or [C.TIME_UNSET]. */
    private var newestUs = C.TIME_UNSET

    /** The time of the newest frame heard since [clear], or [C.TIME_UNSET]. */
    private var newestHeardUs = C.TIME_UNSET

    /** Whether frames are read again since [reset], until one comes after [newestUs]. */
    private var readingAgain = false

    /** The format of the oldest frame, or null when empty. */
    val oldestFormat: Format?
        get() = if (size == 0) null else formats[first]

    /** Drops every frame unheard, and the array of bytes: no station plays. */
    fun release() {
        clear()
        bytes = null
    }

    /** Drops every frame unheard, for a new stream or the end of one. */
    fun clear() {
        while (size > 0) removeOldest()
        newestUs = C.TIME_UNSET
        newestHeardUs = C.TIME_UNSET
        readingAgain = false
    }

    /**
     * Copies the frame in [buffer] from [from] to [to], at [timeUs] in [format], leaving the
     * buffer's position as it was. When it would not fit, the oldest frames are heard first, to
     * [heard], to make room. A frame read again is ignored, as is an empty one.
     */
    fun read(timeUs: Long, format: Format, buffer: ByteBuffer, from: Int, to: Int, heard: Heard) {
        val length = to - from
        if (length <= 0 || length > capacityBytes) return
        if (newestUs != C.TIME_UNSET && (timeUs < newestUs || timeUs == newestUs && readingAgain)) {
            return
        }
        readingAgain = false
        var at = placeFor(length)
        while (at < 0 || size == capacityFrames) {
            hearOldest(heard)
            at = placeFor(length)
        }
        val ring = bytes ?: ByteArray(capacityBytes).also { bytes = it }
        val position = buffer.position()
        buffer.position(from)
        buffer.get(ring, at, length)
        buffer.position(position)
        val slot = slot(size)
        times[slot] = timeUs
        offsets[slot] = at
        lengths[slot] = length
        formats[slot] = format
        size++
        newestUs = timeUs
    }

    /**
     * Hears every frame that has ended by [positionUs]: every frame but the newest whose next frame
     * starts at or before it.
     */
    fun heardUntil(positionUs: Long, heard: Heard) {
        while (size >= 2 && times[slot(1)] <= positionUs) hearOldest(heard)
    }

    /** Hears every frame that has started by [positionUs], the one playing at it included. */
    fun startedBy(positionUs: Long, heard: Heard) {
        while (size > 0 && times[first] <= positionUs) hearOldest(heard)
    }

    /** Hears every frame: the stream has played to its end. */
    fun heardAll(heard: Heard) {
        while (size > 0) hearOldest(heard)
    }

    /**
     * The stream was reset to [positionUs] and will be read again from the frame playing there: the
     * frames at or after it are dropped. Those before it stay, and until a frame comes after the
     * newest frame kept or heard, a frame read again that is not after it is ignored ([read]).
     */
    fun reset(positionUs: Long) {
        while (size > 0 && times[slot(size - 1)] >= positionUs) {
            size--
            formats[slot(size)] = null
        }
        newestUs = maxOf(if (size > 0) times[slot(size - 1)] else C.TIME_UNSET, newestHeardUs)
        readingAgain = true
    }

    private fun hearOldest(heard: Heard) {
        heard.frame(
            checkNotNull(bytes),
            offsets[first],
            lengths[first],
            checkNotNull(formats[first]),
        )
        newestHeardUs = times[first]
        removeOldest()
    }

    private fun removeOldest() {
        formats[first] = null
        first = slot(1)
        size--
    }

    /** The slot of the frame [index] places after the oldest. */
    private fun slot(index: Int): Int = (first + index) % capacityFrames

    /**
     * Where a frame of [length] bytes can be copied without overwriting a frame held, or -1. Frames
     * never wrap around the end of the array: one that does not fit at the end starts at 0.
     */
    private fun placeFor(length: Int): Int {
        if (size == 0) return 0
        val start = offsets[first]
        val newest = slot(size - 1)
        val end = offsets[newest] + lengths[newest]
        return when {
            end > start && end + length <= capacityBytes -> end
            end > start && length <= start -> 0
            end <= start && end + length <= start -> end
            else -> -1
        }
    }
}

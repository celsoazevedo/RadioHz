package com.celsoazevedo.radiohz.playback.recording

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * docs/playback.md, capture: the frames read and not yet heard, in the period's time. A frame is
 * heard once the next one has started playing, or at Stop once it has started itself; a frame read
 * again after a reset is never heard twice; and the ring keeps within its bytes and frames, hearing
 * the oldest to make room.
 */
class FrameRingTest {
    private val heard = mutableListOf<Int>()
    private val formats = mutableListOf<Format>()
    private val toHeard = FrameRing.Heard { bytes, offset, length, format ->
        // Each test frame is [length] copies of its number.
        heard += bytes[offset].toInt()
        assertEquals(
            List(length) { bytes[offset] },
            bytes.copyOfRange(offset, offset + length).toList(),
        )
        formats += format
    }

    private val mp3 = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_MPEG).build()
    private val aac = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).build()

    @Test
    fun aFrameIsHeardOnceTheNextHasStarted() {
        val ring = FrameRing()
        (1..4).forEach { read(ring, it) }

        ring.heardUntil(FRAME_US * 2 - 1, toHeard)
        assertEquals("Frame 2 has not started", listOf(1), heard)

        ring.heardUntil(FRAME_US * 2, toHeard)
        assertEquals("Frame 3 starts playing: frame 2 has ended", listOf(1, 2), heard)

        ring.heardUntil(Long.MAX_VALUE, toHeard)
        assertEquals("The newest has no next frame to say it has ended", listOf(1, 2, 3), heard)

        ring.heardAll(toHeard)
        assertEquals(listOf(1, 2, 3, 4), heard)
    }

    @Test
    fun atStopTheFramePlayingIsHeard() {
        val ring = FrameRing()
        (1..4).forEach { read(ring, it) }

        ring.startedBy(FRAME_US + 1, toHeard)

        assertEquals("Frame 2 plays at Stop; frames 3 and 4 were read ahead", listOf(1, 2), heard)
        assertEquals(2, ring.size)
    }

    /**
     * A reset to a position: the frames from there are read again, the one playing there first, and
     * none is heard twice, whether it was still in the ring or heard already.
     */
    @Test
    fun framesReadAgainAfterAResetAreHeardOnce() {
        val ring = FrameRing()
        (1..6).forEach { read(ring, it) }
        ring.heardUntil(FRAME_US * 2, toHeard)

        ring.reset(FRAME_US * 3 + FRAME_US / 2)
        (3..8).forEach { read(ring, it) }
        ring.heardAll(toHeard)

        assertEquals((1..8).toList(), heard)
    }

    /** Stop heard the frame playing; a reset to inside it reads it again, and it is ignored. */
    @Test
    fun aFrameHeardAtStopIsNotHeardAgainAfterAReset() {
        val ring = FrameRing()
        (1..4).forEach { read(ring, it) }
        ring.startedBy(FRAME_US + 1, toHeard)

        ring.reset(FRAME_US + 1)
        (2..5).forEach { read(ring, it) }
        ring.heardAll(toHeard)

        assertEquals((1..5).toList(), heard)
    }

    /**
     * A Vorbis stream's first packet decodes to nothing, so Media3 gives the second the same time.
     * Read once, both are kept; read again after a reset, neither is heard twice.
     */
    @Test
    fun framesWithTheSameTimeAreKeptUnlessReadAgain() {
        val ring = FrameRing()
        read(ring, 1)
        read(ring, 2, timeUs = 0)
        read(ring, 3, timeUs = FRAME_US)
        ring.heardUntil(FRAME_US, toHeard)
        assertEquals(listOf(1, 2), heard)

        ring.reset(0)
        read(ring, 1)
        read(ring, 2, timeUs = 0)
        read(ring, 3, timeUs = FRAME_US)
        read(ring, 4, timeUs = FRAME_US * 2)
        ring.heardAll(toHeard)

        assertEquals(listOf(1, 2, 3, 4), heard)
    }

    /**
     * A new connection's times start again from 0: after [FrameRing.clear], its frames are kept,
     * though their times are not after the old ones.
     */
    @Test
    fun aClearedRingTakesTimesFromTheStartAgain() {
        val ring = FrameRing()
        (1..4).forEach { read(ring, it) }

        ring.clear()
        (1..2).forEach { read(ring, it) }
        ring.heardAll(toHeard)

        assertEquals(listOf(1, 2), heard)
    }

    /**
     * Filled to the byte, with the newest frame ending where the oldest starts, the ring has no
     * room for another frame until the oldest makes way.
     */
    @Test
    fun aRingFullToTheByteHearsTheOldestToMakeRoom() {
        val ring = FrameRing(capacityBytes = 30, capacityFrames = 100)
        (1..4).forEach { read(ring, it) }
        assertEquals("Frame 4 took frame 1's place, at the start", listOf(1), heard)
        assertEquals(3, ring.size)

        read(ring, 5)

        assertEquals("Full to the byte, wrapped round: frame 2 makes way", listOf(1, 2), heard)
        ring.heardAll(toHeard)
        assertEquals((1..5).toList(), heard)
    }

    /**
     * A reset to a position before frames already heard drops only those still held; those heard
     * are not heard again when they are read again.
     */
    @Test
    fun aResetBeforeFramesHeardHearsNoneOfThemAgain() {
        val ring = FrameRing()
        (1..6).forEach { read(ring, it) }
        ring.heardUntil(FRAME_US * 3, toHeard)

        ring.reset(FRAME_US)
        (2..8).forEach { read(ring, it) }
        ring.heardAll(toHeard)

        assertEquals((1..8).toList(), heard)
    }

    /** Released, as when no station plays, the ring holds nothing and takes frames again. */
    @Test
    fun aReleasedRingTakesFramesAgain() {
        val ring = FrameRing()
        (1..3).forEach { read(ring, it) }

        ring.release()
        assertEquals(0, ring.size)
        (1..2).forEach { read(ring, it) }
        ring.heardAll(toHeard)

        assertEquals(listOf(1, 2), heard)
    }

    /** The ring's bytes are full: the oldest frames are heard to make room, in order. */
    @Test
    fun overItsBytesTheOldestFramesAreHeard() {
        val ring = FrameRing(capacityBytes = 100, capacityFrames = 100)
        (1..5).forEach { read(ring, it, length = 30) }

        assertEquals("Three frames of 30 bytes fit in 100, then two make room", listOf(1, 2), heard)
        ring.heardAll(toHeard)
        assertEquals((1..5).toList(), heard)
    }

    @Test
    fun overItsFramesTheOldestFramesAreHeard() {
        val ring = FrameRing(capacityBytes = 1000, capacityFrames = 3)
        (1..5).forEach { read(ring, it) }

        assertEquals(listOf(1, 2), heard)
        ring.heardAll(toHeard)
        assertEquals((1..5).toList(), heard)
    }

    /** Frames of every size go round the bytes many times and come out whole and in order. */
    @Test
    fun framesComeOutWholeAsTheRingWrapsRound() {
        val ring = FrameRing(capacityBytes = 97, capacityFrames = 7)
        (1..120).forEach { read(ring, it, length = 1 + it * 7 % 40) }
        ring.heardAll(toHeard)

        assertEquals((1..120).toList(), heard)
    }

    /** Each frame keeps the format it was read in; the oldest frame's is the ring's to give. */
    @Test
    fun eachFrameKeepsItsFormat() {
        val ring = FrameRing()
        assertNull(ring.oldestFormat)
        read(ring, 1, format = mp3)
        read(ring, 2, format = aac)

        assertSame(mp3, ring.oldestFormat)
        ring.heardAll(toHeard)
        assertEquals(listOf(mp3, aac), formats)
    }

    /** Frame [n] starts at [timeUs], (n - 1) frames' time, [length] bytes of n, from a buffer. */
    private fun read(
        ring: FrameRing,
        n: Int,
        length: Int = 10,
        format: Format = mp3,
        timeUs: Long = (n - 1) * FRAME_US,
    ) {
        val buffer =
            ByteBuffer.allocate(length + 3).put(ByteArray(3)).put(ByteArray(length) { n.toByte() })
        ring.read(timeUs, format, buffer, 3, 3 + length, toHeard)
        assertEquals("The buffer's position is left as it was", 3 + length, buffer.position())
    }

    private companion object {
        const val FRAME_US = 26_122L
    }
}

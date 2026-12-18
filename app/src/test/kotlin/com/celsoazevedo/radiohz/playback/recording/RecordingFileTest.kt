package com.celsoazevedo.radiohz.playback.recording

import com.celsoazevedo.radiohz.playback.fixture
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * docs/playback.md, writing: frames go through a buffer of about 16 KB, which is flushed each time
 * the writer wakes, every second; the file is synced every 30 seconds and when the recording stops.
 */
class RecordingFileTest {
    private val output = ByteArrayOutputStream()
    private var syncs = 0
    private val file = RecordingFile(Mp3Writer(), output, { syncs++ }, { error("MP3") }, nowMs = 0)
    private val frames = mp3Frames(fixture("mp3-44k.mp3")).map { it.bytes }

    @Test
    fun framesWaitInA16KbBuffer() {
        assertEquals(16 * 1024, BUFFER_BYTES)
        frames.take(50).forEach(file::write)

        assertTrue(output.size() > 0)
        assertTrue(
            "At most a buffer behind",
            file.writer.bytesWritten - output.size() < BUFFER_BYTES,
        )
    }

    /** A wake that comes a little early on the steady clock still flushes. */
    @Test
    fun theBufferIsFlushedEachTimeTheWriterWakes() {
        file.write(frames[0])
        assertEquals(0, output.size())

        file.keepUp(nowMs = 999)
        assertArrayEquals(frames[0], output.toByteArray())

        file.write(frames[1])
        file.keepUp(nowMs = 1_998)
        assertEquals(frames[0].size + frames[1].size, output.size())
    }

    @Test
    fun theFileIsSyncedEvery30Seconds() {
        file.write(frames[0])

        assertFalse(file.keepUp(nowMs = 29_999))
        assertEquals(0, syncs)
        assertTrue(file.keepUp(nowMs = 30_000))
        assertEquals(1, syncs)
        assertFalse(file.keepUp(nowMs = 59_999))
        assertTrue(file.keepUp(nowMs = 60_000))
        assertEquals(2, syncs)
    }

    /** Writing: a stream that writes 24 MB in under 30 seconds, as FLAC can, is synced sooner. */
    @Test
    fun theFileIsSyncedSoonerOnce24MbAreWritten() {
        val frame = frames[0]
        repeat((SYNC_EVERY_BYTES / frame.size).toInt()) { file.write(frame) }

        assertFalse(file.keepUp(nowMs = 1_000))
        file.write(frame)
        assertTrue(file.keepUp(nowMs = 2_000))
        assertEquals(1, syncs)
        assertFalse("Counted again from the sync", file.keepUp(nowMs = 3_000))
    }

    @Test
    fun aSyncFlushesFirst() {
        file.keepUp(nowMs = 29_500)
        file.write(frames[0])

        file.keepUp(nowMs = 30_000)

        assertEquals(frames[0].size, output.size())
    }

    @Test
    fun closingFlushesAndSyncs() {
        file.write(frames[0])

        file.close()

        assertArrayEquals(frames[0], output.toByteArray())
        assertEquals(1, syncs)
    }
}

package com.celsoazevedo.radiohz.playback.recording

import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.playback.PlayerMessage
import com.celsoazevedo.radiohz.playback.PlayerRig
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.audio
import com.celsoazevedo.radiohz.playback.fixture
import com.celsoazevedo.radiohz.playback.repeated
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, writing: the writer wakes once a second, and at once when the recording stops,
 * to write what was queued, rather than for each frame; free space is checked each time the file is
 * synced. Each test sets how often the writer wakes: never on its own, or every few milliseconds.
 */
@RunWith(AndroidJUnit4::class)
class WriterWakesTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private lateinit var real: RealRecorder
    private lateinit var rig: PlayerRig<MediaStoreRecorder>

    /** A long stream of AAC-LC whose frames do not repeat within one copy of lc.aac. */
    private val live = repeated(fixture("lc.aac") + fixture("lc64.aac"), 10)

    @After
    fun tearDown() {
        rig.close()
        real.close()
    }

    @Test
    fun framesWaitForTheWriterAndStopWritesThemAllAtOnce() {
        recordWithTheWriterWakingEvery(HOUR_MS)
        val row = rig.startRecording()
        rig.runUntilStopped("/live.aac", requests = 1)

        assertEquals("Nothing written yet", RecordingProgress(), rig.recorder.progress.value)
        assertEquals(0, real.files.bytes(row.uri).size)

        // The writer never wakes on its own here: only the end of the recording wakes it.
        val saved = checkNotNull(rig.stopRecording(row.id))
        val file = real.files.bytes(saved.uri)
        assertTrue(file.isNotEmpty())
        assertArrayEquals(
            "A run of the stream's frames, ending with the stream",
            live.copyOfRange(live.size - file.size, live.size),
            file,
        )
        assertFalse(real.files.isPending(saved.uri))
    }

    @Test
    fun freeSpaceIsCheckedWithEachSyncNotEachTimeTheWriterWakes() {
        recordWithTheWriterWakingEvery(10)
        val row = rig.startRecording()
        // Audio reaches the file only once it is heard, as the player's loop runs, while the
        // writer wakes on real time: a recording stopped before any audio leaves no row.
        rig.runUntil { rig.recorder.progress.value.bytes > 0 }

        rig.runUntilTheWriterWakes(real, times = 20)
        assertEquals("Only the check at the start", 1, real.files.freeSpaceReads.get())
        real.files.freeSpace = MIN_FREE_BYTES - 1
        rig.runUntilTheWriterWakes(real, times = 20)
        assertEquals(RecordingState.InProgress, rig.player.state.value.recording)

        real.elapsedMs.addAndGet(SYNC_EVERY_MS)

        rig.runUntilMessage(PlayerMessage.LowSpace)
        assertEquals(2, real.files.freeSpaceReads.get())
        val saved = checkNotNull(rig.finished(row.id))
        assertTrue(saved.sizeBytes > 0)
        assertFalse(real.files.isPending(saved.uri))
    }

    private fun recordWithTheWriterWakingEvery(ms: Long) {
        real = RealRecorder(flushEveryMs = ms)
        rig = PlayerRig(real::make)
        rig.server.answer("/live.aac", audio(live))
        rig.play(rig.station("/live.aac"))
    }

    private companion object {
        const val HOUR_MS = 60 * 60 * 1000L
    }
}

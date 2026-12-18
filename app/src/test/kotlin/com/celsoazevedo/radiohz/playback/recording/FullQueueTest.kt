package com.celsoazevedo.radiohz.playback.recording

import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.playback.PlayerMessage
import com.celsoazevedo.radiohz.playback.PlayerRig
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.audio
import com.celsoazevedo.radiohz.playback.fixture
import com.celsoazevedo.radiohz.playback.repeated
import java.util.concurrent.CountDownLatch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, writing, and ending a recording: the file cannot be written fast enough. Frames
 * wait for the writer in a bounded queue; when it fills, the recording stops and keeps what was
 * queued, with a message, rather than hold up playback. The queue here holds 64 KB, so that the
 * test fills it quickly; the recorder's own holds a few megabytes.
 */
@RunWith(AndroidJUnit4::class)
class FullQueueTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val real = RealRecorder(queueBytes = QUEUE)
    private val rig = PlayerRig(real::make)

    @After
    fun tearDown() {
        // A failed test may leave the writer held at the gate, where cancelling cannot reach it.
        real.files.openGate?.countDown()
        rig.close()
        real.close()
    }

    @Test
    fun theQueueHoldsMinutesOfAudio() {
        assertEquals(4L * 1024 * 1024, QUEUE_BYTES)
        // At 128 kbit/s, a high radio bitrate: over four minutes.
        assertTrue(QUEUE_BYTES / (128_000 / 8) > 4 * 60)
    }

    @Test
    fun aFullQueueStopsTheRecordingAndKeepsTheFile() {
        val lc = fixture("lc.aac")
        rig.server.answer("/live.aac", audio(repeated(lc, 20)))
        rig.play(rig.station("/live.aac"))
        val gate = CountDownLatch(1)
        real.files.openGate = gate

        rig.player.startRecording()

        rig.runUntilMessage(PlayerMessage.RecordingInterrupted)
        assertEquals(RecordingState.Available, rig.player.state.value.recording)
        rig.runUntilStatus(PlayerStatus.Playing)
        gate.countDown()
        rig.runUntil { rig.recordings.current.isNotEmpty() }
        val saved = checkNotNull(rig.finished(rig.recordings.current.single().id))
        assertFalse(real.files.isPending(saved.uri))
        val file = real.files.bytes(saved.uri)
        val payloads = adtsFrames(file).sumOf { it.payload.size }
        assertTrue("$payloads bytes of audio", payloads in 1..QUEUE)
        val stream = repeated(lc, 20)
        assertTrue(
            "A run of the stream's frames",
            (0..stream.size - file.size).any {
                stream.copyOfRange(it, it + file.size).contentEquals(file)
            },
        )
    }

    private companion object {
        const val QUEUE = 64L * 1024
    }
}

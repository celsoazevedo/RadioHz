package com.celsoazevedo.radiohz.playback.recording

import androidx.media3.common.Player
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.RecordingLimit
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.playback.PlayerMessage
import com.celsoazevedo.radiohz.playback.PlayerRig
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.audio
import com.celsoazevedo.radiohz.playback.fixture
import com.celsoazevedo.radiohz.playback.repeated
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, Recording limit, through the real player and recorder: a recording that reaches
 * the limit stops with its message, keeping and publishing its file; a limit set while it runs
 * applies at once, paused or not; No limit never stops one, and a pause does not count. The
 * shortest limit is 6 hours, so each test gives the recorder shorter lengths for the limits, and
 * has its writer wake every 10 ms.
 */
@RunWith(AndroidJUnit4::class)
class RecordingLimitTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    /** The settings the recorder reads its Recording limit from. */
    private val settings = MutableStateFlow(Settings())

    private lateinit var real: RealRecorder
    private lateinit var rig: PlayerRig<MediaStoreRecorder>

    /** About a minute of AAC-LC whose frames do not repeat within one copy of lc.aac. */
    private val live = repeated(fixture("lc.aac") + fixture("lc64.aac"), 10)

    /** Whether [rig] and [real] are open. */
    private var open = false

    @After
    fun close() {
        if (!open) return
        rig.close()
        real.close()
        open = false
    }

    /** Plays the stream with each Recording limit holding [lengths] of audio. */
    private fun play(lengths: (RecordingLimit) -> Duration? = ::scaled) {
        real = RealRecorder(flushEveryMs = 10, settings = settings, limitLength = lengths)
        rig = PlayerRig(real::make)
        open = true
        rig.server.answer("/live.aac", audio(live))
        rig.play(rig.station("/live.aac"))
    }

    private fun limit(limit: RecordingLimit) {
        settings.value = Settings(recordingLimit = limit)
    }

    private val recorded: Duration
        get() = rig.recorder.progress.value.recorded

    /**
     * Each limit stops the recording at its length, with its own message, keeping and publishing
     * the file. A rig for each, as the stream, played faster than real time, ends soon after.
     */
    @Test
    fun eachLimitStopsTheRecordingWithItsMessageAndKeepsTheFile() {
        mapOf(
                RecordingLimit.SixHours to PlayerMessage.StoppedAfter6Hours,
                RecordingLimit.TwelveHours to PlayerMessage.StoppedAfter12Hours,
                RecordingLimit.TwentyFourHours to PlayerMessage.StoppedAfter24Hours,
                RecordingLimit.FortyEightHours to PlayerMessage.StoppedAfter48Hours,
            )
            .forEach { (limit, message) ->
                limit(limit)
                play()
                val row = rig.startRecording()

                rig.runUntilMessage(message)

                assertEquals(setOf(message), rig.player.messages.value)
                assertEquals(RecordingState.Available, rig.player.state.value.recording)
                val saved = checkNotNull(rig.finished(row.id))
                assertTrue("$limit: ${saved.duration}", saved.duration >= scaled(limit)!!)
                assertFalse(real.files.isPending(saved.uri))
                assertEquals(saved.sizeBytes, real.files.bytes(saved.uri).size.toLong())
                close()
            }
    }

    /** No limit, the default, lets a recording run past the longest limit. */
    @Test
    fun noLimitNeverStopsARecording() {
        play()
        val row = rig.startRecording()

        rig.runUntil { recorded > scaled(RecordingLimit.FortyEightHours)!! + 1.seconds }

        assertEquals(RecordingState.InProgress, rig.player.state.value.recording)
        assertTrue(rig.player.messages.value.isEmpty())
        checkNotNull(rig.stopRecording(row.id))
    }

    /**
     * A limit set while a recording runs applies to it: one it has already reached stops it at the
     * writer's next wake, keeping the file.
     */
    @Test
    fun aLimitAlreadyReachedStopsTheRecordingInProgress() {
        play()
        val row = rig.startRecording()
        rig.runUntil { recorded > scaled(RecordingLimit.SixHours)!! }
        assertEquals(RecordingState.InProgress, rig.player.state.value.recording)

        limit(RecordingLimit.SixHours)

        rig.runUntilMessage(PlayerMessage.StoppedAfter6Hours)
        val saved = checkNotNull(rig.finished(row.id))
        assertTrue(saved.sizeBytes > 0)
        assertFalse(real.files.isPending(saved.uri))
    }

    /** The same while paused: the recording stops with what it held, and its file is kept. */
    @Test
    fun aLimitAlreadyReachedStopsAPausedRecording() {
        play()
        // Held by the pause, which would otherwise have ended it.
        rig.continueAfterPause(true)
        val row = rig.startRecording()
        rig.runUntil { recorded > scaled(RecordingLimit.SixHours)!! }
        rig.player.pause()
        rig.runUntil { rig.exo.playbackState == Player.STATE_IDLE }
        rig.runUntilTheWriterWakes(real)
        val paused = rig.recorder.progress.value
        assertEquals(RecordingState.InProgress, rig.player.state.value.recording)

        limit(RecordingLimit.SixHours)

        rig.runUntilMessage(PlayerMessage.StoppedAfter6Hours)
        val saved = checkNotNull(rig.finished(row.id))
        assertEquals(paused.recorded, saved.duration)
        assertEquals(paused.bytes, saved.sizeBytes)
        assertFalse(real.files.isPending(saved.uri))
    }

    /**
     * Paused time does not count: however long a pause lasts, the recording waits, and after Play
     * it stops once the audio in its one file reaches the limit, which only the audio after Play
     * can reach.
     */
    @Test
    fun pausedTimeDoesNotCount() {
        play { if (it == RecordingLimit.SixHours) PAUSE_LIMIT else null }
        rig.continueAfterPause(true)
        limit(RecordingLimit.SixHours)
        val row = rig.startRecording()
        rig.runUntil { rig.recorder.progress.value.bytes > 0 }
        rig.player.pause()
        rig.runUntil { rig.exo.playbackState == Player.STATE_IDLE }
        rig.runUntilTheWriterWakes(real)
        val paused = recorded
        assertTrue("$paused", paused < PAUSE_LIMIT)

        real.elapsedMs.addAndGet(PAUSE_LIMIT.inWholeMilliseconds * 100)
        rig.runUntilTheWriterWakes(real, times = 100)

        assertEquals(RecordingState.InProgress, rig.player.state.value.recording)
        assertEquals(paused, recorded)
        rig.player.play()
        rig.runUntilMessage(PlayerMessage.StoppedAfter6Hours)
        val saved = checkNotNull(rig.finished(row.id))
        assertTrue("${saved.duration}", saved.duration >= PAUSE_LIMIT)
        assertEquals(1, real.files.created.size)
    }

    private companion object {
        /**
         * In [pausedTimeDoesNotCount], the length 6 hours holds: more than the stream, about a
         * minute, so more than is heard before Pause.
         */
        val PAUSE_LIMIT = 70.seconds

        /** Each limit's length, an hour taken as a sixth of a second: 1, 2, 4 and 8 seconds. */
        fun scaled(limit: RecordingLimit): Duration? = limit.length?.div(21_600)
    }
}

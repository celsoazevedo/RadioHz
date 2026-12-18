package com.celsoazevedo.radiohz.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.BufferBeforePlaying
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, live behaviour: Buffer before playing is the audio loaded before a station's
 * sound starts, and starts again after it stopped: Shorter 1 second, Standard 2.5 seconds, the
 * default, and Longer 8 seconds, read each time Media3 asks, and shorter for a live stream whose
 * target offset is shorter than twice that.
 */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class StationLoadControlTest {
    private val control = StationLoadControl()

    @Test
    fun theChoicesAreTheDocumentedLengths() {
        assertEquals(
            listOf(1_000L, 2_500L, 8_000L),
            BufferBeforePlaying.entries.map { it.millis },
        )
        assertEquals(BufferBeforePlaying.Standard.millis, control.startAfterMs)
    }

    /** Each choice: the sound starts once that much is loaded, at first and after it stopped. */
    @Test
    fun theSoundStartsOnceTheChosenLengthIsLoaded() {
        for (choice in BufferBeforePlaying.entries) {
            control.startAfterMs = choice.millis
            for (rebuffering in listOf(false, true)) {
                val case = "$choice, after it stopped: $rebuffering"
                assertFalse(
                    case,
                    control.shouldStartPlayback(loaded(choice.millis - 1, rebuffering)),
                )
                assertTrue(case, control.shouldStartPlayback(loaded(choice.millis, rebuffering)))
            }
        }
    }

    /** A new choice applies the next time Media3 asks, without a new player. */
    @Test
    fun aNewChoiceAppliesAtTheNextStart() {
        val twoSeconds = loaded(2_000)
        assertFalse(control.shouldStartPlayback(twoSeconds))

        control.startAfterMs = BufferBeforePlaying.Shorter.millis

        assertTrue(control.shouldStartPlayback(twoSeconds))
    }

    /** An HLS stream held 3 seconds behind its live edge starts at half that, as with Media3's. */
    @Test
    fun aShortLiveOffsetStartsSooner() {
        control.startAfterMs = BufferBeforePlaying.Longer.millis
        val offsetUs = Util.msToUs(3_000)

        assertFalse(control.shouldStartPlayback(loaded(1_499, targetLiveOffsetUs = offsetUs)))
        assertTrue(control.shouldStartPlayback(loaded(1_500, targetLiveOffsetUs = offsetUs)))
    }

    /** Media3's parameters with [bufferedMs] of audio loaded ahead. */
    private fun loaded(
        bufferedMs: Long,
        rebuffering: Boolean = false,
        targetLiveOffsetUs: Long = C.TIME_UNSET,
    ) =
        LoadControl.Parameters(
            PlayerId.UNSET,
            Timeline.EMPTY,
            MediaPeriodId(Any()),
            /* playbackPositionUs= */ 0,
            Util.msToUs(bufferedMs),
            /* playbackSpeed= */ 1f,
            /* playWhenReady= */ true,
            rebuffering,
            targetLiveOffsetUs,
            /* lastRebufferRealtimeMs= */ C.TIME_UNSET,
        )
}

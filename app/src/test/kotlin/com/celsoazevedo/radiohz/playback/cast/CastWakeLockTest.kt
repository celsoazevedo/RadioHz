package com.celsoazevedo.radiohz.playback.cast

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowPowerManager

/** What keeps the phone awake while it casts. */
@OptIn(ExperimentalCoroutinesApi::class) // UnconfinedTestDispatcher, advanceTimeBy.
@RunWith(AndroidJUnit4::class)
class CastWakeLockTest {
    private val state = MutableStateFlow(CastState())

    private fun isAwake() = ShadowPowerManager.getLatestWakeLock().isHeld

    @Test
    fun thePhoneStaysAwakeWhileADevicePlaysAndNotForOneThatRests() =
        runTest(UnconfinedTestDispatcher()) {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val job = keepAwakeWhileCasting(context, state, backgroundScope)
            assertFalse(isAwake())
            state.value = CastState(FakeCastOutput.TELEVISION, playback = CastPlayback.Playing)
            advanceTimeBy(CAST_AWAKE_IDLE * 10)
            assertTrue(isAwake())
            state.update { it.copy(playback = CastPlayback.Paused) }
            advanceTimeBy(CAST_AWAKE_IDLE - 1.seconds)
            assertTrue("Not yet", isAwake())
            state.update { it.copy(playback = CastPlayback.Idle, volume = 0.3f) }
            advanceTimeBy(2.seconds)
            assertFalse("It has rested for long", isAwake())
            state.update { it.copy(playback = CastPlayback.Playing) }
            assertTrue(isAwake())
            state.value = CastState()
            assertFalse("Casting has ended", isAwake())
            state.value = CastState(FakeCastOutput.TELEVISION)
            assertTrue("Chosen, and about to play", isAwake())
            job.cancel()
            assertFalse(isAwake())
        }

    /** The player keeps the phone awake for its tries, and knows when to stop doing so. */
    @Test
    fun aDeviceThatCannotPlayDoesNotKeepThePhoneAwake() =
        runTest(UnconfinedTestDispatcher()) {
            val context = ApplicationProvider.getApplicationContext<Context>()
            keepAwakeWhileCasting(context, state, backgroundScope)
            state.value = CastState(FakeCastOutput.TELEVISION)
            repeat(30) {
                state.update { it.copy(playback = CastPlayback.Loading) }
                advanceTimeBy(5.seconds)
                state.update { it.copy(playback = CastPlayback.Failed) }
                advanceTimeBy(30.seconds)
            }
            assertFalse(isAwake())
        }
}

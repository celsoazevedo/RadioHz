package com.celsoazevedo.radiohz.ui.components

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/**
 * A page's state ([stateForPage]) is read while the app is shown ([AppShown]) and while something
 * collects it, and 5 seconds after neither its reads stop and it keeps its last value
 * (docs/architecture.md, screens and view models).
 */
@RunWith(AndroidJUnit4::class)
class PageStateTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    /** Where the state is shared, as a view model's scope: on the main thread. */
    private val scope = CoroutineScope(Dispatchers.Main)

    private val source = MutableStateFlow(1)

    /** How many reads of [source] are running, and how many have started. */
    private val reads = MutableStateFlow(0)
    private var starts = 0

    private val state =
        source
            .onStart {
                starts++
                reads.update { it + 1 }
            }
            .onCompletion { reads.update { it - 1 } }
            .stateForPage(scope, 0)

    @After
    fun stopTheScope() {
        scope.cancel()
    }

    private fun pass(millis: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
    }

    @Test
    fun withoutTheAppShownItIsReadOnlyWhileCollected() {
        pass(0)
        assertEquals("before anything collects it", 0, reads.value)

        val collector = scope.launch { state.collect {} }
        pass(0)
        assertEquals("collected", 1, reads.value)
        assertEquals(1, state.value)

        collector.cancel()
        pass(STOP_MILLIS - 1)
        assertEquals("just under 5 seconds after", 1, reads.value)
        pass(1)
        assertEquals("5 seconds after", 0, reads.value)
        assertEquals("the last value, kept", 1, state.value)
    }

    @Test
    fun whileTheAppIsShownItFollowsItsSourceThoughNothingCollectsIt() {
        compose.setContent { AppShown() }
        pass(0)

        assertEquals(1, reads.value)
        source.value = 2
        pass(0)
        assertEquals(2, state.value)
    }

    @Test
    fun itStops5SecondsAfterTheAppGoesToTheBackgroundAndStartsAgainWhenItComesBack() {
        compose.setContent { AppShown() }
        pass(0)
        source.value = 2
        pass(0)

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        pass(STOP_MILLIS - 1)
        assertEquals("just under 5 seconds in the background", 1, reads.value)
        pass(1)
        assertEquals("5 seconds in the background", 0, reads.value)
        source.value = 3
        pass(0)
        assertEquals("the last value read, kept", 2, state.value)

        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        pass(0)
        assertEquals("shown again", 1, reads.value)
        assertEquals(3, state.value)
    }

    /** As a rotation stops the window for a moment. */
    @Test
    fun aMomentInTheBackgroundStartsNoReadAgain() {
        compose.setContent { AppShown() }
        pass(0)

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        pass(1_000)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        pass(STOP_MILLIS)

        assertEquals(1, reads.value)
        assertEquals("reads started", 1, starts)
    }

    private companion object {
        const val STOP_MILLIS = 5_000L
    }
}

package com.celsoazevedo.radiohz.canary

import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.window.core.layout.WindowSizeClass
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Canary: under Robolectric, the window size set by the test's qualifiers reaches
 * currentWindowAdaptiveInfoV2(), so adaptive layouts can be tested on the JVM per size class.
 */
@RunWith(AndroidJUnit4::class)
class AdaptiveCanaryTest {
    @get:Rule val compose = createComposeRule()

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun compactWidth() {
        assertEquals(WidthClass.COMPACT, widthClass())
    }

    @Test
    @Config(qualifiers = "w700dp-h1000dp")
    fun mediumWidth() {
        assertEquals(WidthClass.MEDIUM, widthClass())
    }

    @Test
    @Config(qualifiers = "w1000dp-h800dp")
    fun expandedWidth() {
        assertEquals(WidthClass.EXPANDED, widthClass())
    }

    private enum class WidthClass {
        COMPACT,
        MEDIUM,
        EXPANDED,
    }

    private fun widthClass(): WidthClass {
        var sizeClass: WindowSizeClass? = null
        compose.setContent { sizeClass = currentWindowAdaptiveInfoV2().windowSizeClass }
        compose.waitForIdle()
        val windowSizeClass = checkNotNull(sizeClass)
        return when {
            windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_LARGE_LOWER_BOUND) ->
                error("Unexpected large width: $windowSizeClass")
            windowSizeClass.isWidthAtLeastBreakpoint(
                WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND,
            ) -> WidthClass.EXPANDED
            windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND) ->
                WidthClass.MEDIUM
            else -> WidthClass.COMPACT
        }
    }
}

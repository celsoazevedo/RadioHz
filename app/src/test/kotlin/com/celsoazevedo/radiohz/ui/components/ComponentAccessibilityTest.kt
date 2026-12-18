package com.celsoazevedo.radiohz.ui.components

import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.celsoazevedo.radiohz.testing.assertAccessible
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import org.robolectric.annotation.Config

/**
 * Every component in each of its states passes the app's accessibility checks (labels, 48 dp
 * targets, no text cut off, and Roborazzi's checks, contrast included) at the default text size.
 * Each is shown alone: a screen of several identical buttons would trip the duplicate-label check.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(qualifiers = "en-rGB-w360dp-h800dp-xxhdpi")
open class ComponentAccessibilityTest(private val case: Case) {
    @get:Rule val compose = createComposeRule()

    @Test
    fun isAccessible() {
        compose.showComponents { case.content() }

        compose.assertAccessible()
    }

    companion object {
        @JvmStatic @Parameters(name = "{0}") fun cases(): List<Array<Any>> = componentParameters()
    }
}

/** The same at 200% text: rows grow, nothing is cut off. */
@Config(fontScale = 2f)
class ComponentAccessibilityLargeTextTest(case: Case) : ComponentAccessibilityTest(case)

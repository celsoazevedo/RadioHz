package com.celsoazevedo.radiohz.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The three-dot button with its open state kept by its caller, as a page does whose layouts draw
 * the button in different places (docs/design-system.md, pages).
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class MoreOptionsButtonTest {
    @get:Rule val compose = createComposeRule()

    private val expanded = mutableStateOf(false)

    private fun button() = compose.onNodeWithContentDescription("More options")

    @Test
    fun aMenuKeptOpenByItsCallerStaysOpenWhenTheButtonMovesToAnotherLayout() {
        var wide by mutableStateOf(false)
        compose.showComponents {
            val expanded = rememberSaveable { mutableStateOf(false) }
            if (wide) Row { MoreOptionsButton(expanded = expanded) }
            else Box { MoreOptionsButton(expanded = expanded) }
        }
        button().performClick()
        compose.onNodeWithText("Settings").assertIsDisplayed()

        wide = true
        compose.waitForIdle()

        compose.onNodeWithText("Settings").assertIsDisplayed()
    }

    @Test
    fun theCallersStateFollowsTheMenuAndOpensAndClosesIt() {
        compose.showComponents { Box { MoreOptionsButton(expanded = expanded) } }

        button().performClick()
        assertEquals("opened by a tap", true, expanded.value)
        compose.onNodeWithText("Help").performClick()
        assertEquals("closed by an item", false, expanded.value)
        compose.onNodeWithText("Help").assertDoesNotExist()

        button().performSemanticsAction(SemanticsActions.Expand)
        assertEquals("opened by Expand", true, expanded.value)
        button().performSemanticsAction(SemanticsActions.Collapse)
        assertEquals("closed by Collapse", false, expanded.value)

        expanded.value = true
        compose.onNodeWithText("Settings").assertIsDisplayed()
        button().assert(SemanticsMatcher.keyIsDefined(SemanticsActions.Collapse))
        expanded.value = false
        compose.onNodeWithText("Settings").assertDoesNotExist()
    }
}

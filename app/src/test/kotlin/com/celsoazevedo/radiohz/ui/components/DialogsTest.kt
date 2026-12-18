package com.celsoazevedo.radiohz.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The windows' shared pieces (docs/design-system.md, states, messages and dialogs): one frame with
 * its title a heading, choices as one group of radio buttons with the chosen one highlighted,
 * checkboxes that need one ticked to confirm, and content that scrolls inside the window while the
 * buttons stay.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-xhdpi")
class DialogsTest {
    @get:Rule val compose = createComposeRule()

    private fun inDialog(text: String) =
        compose.onNode(hasText(text) and hasClickAction() and hasAnyAncestor(isDialog()))

    @Test
    fun aChoiceDialogReadsAsOneGroupOfRadioButtonsAndChoosesFromTheWholeRow() {
        val calls = mutableListOf<String>()
        compose.showComponents {
            ChoiceDialog(
                "Keep history",
                KEEP,
                selected = 1,
                onSelect = { calls += KEEP[it] },
                onDismiss = { calls += "cancel" },
            )
        }

        compose.onNode(hasText("Keep history") and isHeading()).assertIsDisplayed()
        inDialog("1 year").assertIsSelected()
        inDialog("Forever").assertIsNotSelected()
        KEEP.forEach {
            inDialog(it)
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
                .assert(hasAnyAncestor(SemanticsMatcher.keyIsDefined(SELECTABLE_GROUP)))
        }
        inDialog("6 months").performClick()
        inDialog("Cancel").performClick()
        assertEquals(listOf("6 months", "cancel"), calls)
    }

    @Test
    fun aChoiceDialogHighlightsTheChosenRowAsAGroupDoes() {
        var highlight = Color.Unspecified
        var group = Color.Unspecified
        compose.showComponents {
            highlight = MaterialTheme.colorScheme.secondaryContainer
            group = MaterialTheme.colorScheme.surfaceContainer
            ChoiceDialog("Keep history", KEEP, selected = 1, onSelect = {}, onDismiss = {})
        }

        // The colour at the row's end, past its text, which only the highlight or the group fills.
        fun endColour(text: String): Color {
            val pixels = inDialog(text).captureToImage().toPixelMap()
            return pixels[pixels.width - 4, pixels.height / 2]
        }
        assertEquals(highlight, endColour("1 year"))
        assertEquals(group, endColour("Forever"))
    }

    @Test
    fun aCheckboxDialogTogglesEachOptionAndNeedsOneTickedToConfirm() {
        val checked = mutableStateListOf(true, true)
        var confirmed = 0
        compose.showComponents {
            CheckboxDialog(
                "Delete history",
                listOf("Tracks", "Recordings"),
                checked,
                onCheck = { index, ticked -> checked[index] = ticked },
                confirmLabel = "Delete",
                onConfirm = { confirmed++ },
                onDismiss = {},
            )
        }

        compose.onNode(hasText("Delete history") and isHeading()).assertIsDisplayed()
        inDialog("Tracks")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
            .assertIsOn()
            .performClick()
            .assertIsOff()
        inDialog("Delete").assertIsEnabled()
        inDialog("Recordings").performClick().assertIsOff()
        inDialog("Delete").assertIsNotEnabled().performClick()
        assertEquals(listOf(false, false), checked.toList())
        assertEquals(0, confirmed)
        inDialog("Tracks").performClick()
        inDialog("Delete").performClick()
        assertEquals(1, confirmed)
    }

    @Test
    @Config(qualifiers = "en-rGB-w360dp-h480dp-xhdpi", fontScale = 2f)
    fun atLargeTextTheOptionsScrollInsideTheWindowAndTheTitleAndButtonsStay() {
        compose.showComponents {
            ChoiceDialog("Keep history", KEEP + LONGER, selected = 0, onSelect = {}, onDismiss = {})
        }

        val last = inDialog(LONGER.last())
        last.assertIsNotDisplayed()
        last.performScrollTo().assertIsDisplayed()
        compose.onNode(hasText("Keep history") and isHeading()).assertIsDisplayed()
        inDialog("Cancel").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "en-rGB-w360dp-h480dp-xhdpi", fontScale = 2f)
    fun atLargeTextAQuestionsTextScrollsInsideTheWindowAndItsButtonsStay() {
        val text = List(12) { "Your tracks will be deleted from this device." }.joinToString(" ")
        compose.showComponents {
            ConfirmDialog("Delete forever?", text, "Delete", onConfirm = {}, onDismiss = {})
        }

        compose.onNode(hasText(text)).assert(hasAnyAncestor(hasScrollAction()))
        inDialog("Cancel").assertIsDisplayed()
        inDialog("Delete").assertIsDisplayed()
        compose.onNode(hasText("Delete forever?") and isHeading()).assertIsDisplayed()
    }

    private companion object {
        val KEEP = listOf("Forever", "1 year", "6 months")
        val LONGER = listOf("3 months", "1 month", "2 weeks", "1 week", "1 day")
        val SELECTABLE_GROUP = SemanticsProperties.SelectableGroup
    }
}

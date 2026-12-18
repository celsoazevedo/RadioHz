package com.celsoazevedo.radiohz.ui.history

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Theme
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.textLayouts
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.theme.ContrastLevel
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import com.celsoazevedo.radiohz.ui.theme.themeColorScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The session in progress is highlighted in its day's group in the playing colour, its span in the
 * highlight's own colour, the others on the group's colour with the quieter colour of a second line
 * (docs/features/history.md, Listening). Beside the list, the session chosen is highlighted in the
 * selected row's colour and outlined in the accent colour, so that it stands apart from the session
 * in progress (docs/features/history.md, window sizes).
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xxhdpi")
class HistoryAccentTest {
    private val compose = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()

    /** The colour the text [text] is drawn in. */
    private fun colourOf(text: String): Color {
        val node = compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
        return textLayouts(node).single().layoutInput.style.color
    }

    /** The colour of the row holding [text], just inside its start, half way down. */
    private fun rowColour(text: String): Color {
        val row = compose.onNode(hasClickAction() and hasText(text))
        val pixels = row.captureToImage().toPixelMap()
        return pixels[4, pixels.height / 2]
    }

    /** The colour of the row holding [text] at the middle of its top edge. */
    private fun rowEdge(text: String): Color {
        val row = compose.onNode(hasClickAction() and hasText(text))
        val pixels = row.captureToImage().toPixelMap()
        return pixels[pixels.width / 2, 1]
    }

    @Test
    fun theSessionInProgressIsHighlightedInItsGroup() {
        compose.showHistory(graph)
        val scheme = themeColorScheme(Theme.Blue, ContrastLevel.Standard, SchemeStyle.Light)

        assertEquals(scheme.onPrimaryContainer, colourOf("17:50 - now · 2 songs"))
        assertEquals(scheme.primaryContainer, rowColour("17:50 - now · 2 songs"))
        assertEquals(scheme.onSurfaceVariant, colourOf("13:30 - 14:30 · No song info"))
        assertEquals(scheme.surfaceContainer, rowColour("13:30 - 14:30 · No song info"))
    }

    @Test
    @Config(qualifiers = "+w840dp-h891dp")
    fun besideTheListTheChosenSessionIsOutlinedAndTheSessionInProgressIsNot() {
        compose.showHistory(graph, width = WidthClass.Expanded)
        compose.onNodeWithText(SampleData.rightToLeft.name).performClick()
        val scheme = themeColorScheme(Theme.Blue, ContrastLevel.Standard, SchemeStyle.Light)

        val chosen = SampleData.rightToLeft.name
        assertEquals(scheme.primary, rowEdge(chosen))
        // Inside the outline, 2 dp wide (6 pixels at xxhdpi), the selected row's fill.
        val pixels = compose.onNode(hasClickAction() and hasText(chosen)).captureToImage()
        assertEquals(scheme.secondaryContainer, pixels.toPixelMap()[12, pixels.height / 2])
        assertEquals(scheme.primaryContainer, rowEdge("17:50 - now · 2 songs"))
        assertEquals(scheme.surfaceContainer, rowEdge("13:30 - 14:30 · No song info"))
    }

    /** Phones show no session beside the list, so none is outlined. */
    @Test
    fun onAPhoneNoSessionIsOutlined() {
        compose.showHistory(graph)

        listOf(SampleData.rightToLeft.name, "17:50 - now · 2 songs").forEach {
            assertNotEquals(
                themeColorScheme(Theme.Blue, ContrastLevel.Standard, SchemeStyle.Light).primary,
                rowEdge(it),
            )
        }
    }
}

package com.celsoazevedo.radiohz.ui.settings

import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Theme
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.performServiceAction
import com.celsoazevedo.radiohz.testing.screenReaderOn
import com.celsoazevedo.radiohz.testing.serviceInfo
import com.celsoazevedo.radiohz.ui.RadioHzApp
import com.celsoazevedo.radiohz.ui.theme.ContrastLevel
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import com.celsoazevedo.radiohz.ui.theme.themeColorScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Settings › Appearance in the whole app, with a screen reader on: a swatch tapped, or the
 * Wallpaper colours switch, changes the whole app's colours at once, and the screen reader stays on
 * what was tapped, which now reads its new state, rather than losing its place as the page is
 * redrawn.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class AppearanceInTheAppTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph().withSampleData()

    private fun swatch(name: String) =
        compose.onNode(
            hasContentDescription(name) and
                hasClickAction() and
                SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton),
        )

    /** Whether any node is drawn in [colour] as its background: the frame's page. */
    private fun pageIs(colour: Color): Boolean =
        compose
            .onAllNodes(
                SemanticsMatcher("background $colour") {
                    it.config.getOrNull(SemanticsProperties.BackgroundColor)?.invoke() == colour
                },
            )
            .fetchSemanticsNodes()
            .isNotEmpty()

    @Test
    fun aSwatchTappedChangesTheAppsColoursAndTheScreenReaderStaysOnIt() {
        screenReaderOn()
        compose.setContent { RadioHzApp(graph) }
        compose.onAllNodesWithContentDescription("More options").onFirst().performClick()
        compose.onNodeWithText("Settings").performClick()
        compose.onNode(hasText("Appearance") and hasClickAction()).performClick()
        val light = { theme: Theme ->
            themeColorScheme(theme, ContrastLevel.Standard, SchemeStyle.Light).surface
        }
        assertTrue(pageIs(light(Theme.Blue)))

        val pink = swatch("Pink").fetchSemanticsNode().id
        compose.performServiceAction(
            swatch("Pink"),
            AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS,
        )
        compose.performServiceAction(swatch("Pink"), AccessibilityNodeInfo.ACTION_CLICK)

        assertTrue(pageIs(light(Theme.Pink)))
        swatch("Pink").assertIsSelected()
        assertEquals(pink, swatch("Pink").fetchSemanticsNode().id)
        val info = swatch("Pink").serviceInfo()
        assertTrue(info.isAccessibilityFocused)
        assertEquals("Selected", info.stateDescription)
    }

    /**
     * Wallpaper colours switched on changes the whole app's colours to the phone's at once, and the
     * screen reader stays on the switch, which now reads as on; off, the theme kept is back.
     */
    @Test
    fun theWallpaperColoursSwitchChangesTheAppsColoursAndTheScreenReaderStaysOnIt() {
        screenReaderOn()
        graph.settings.settings.value = graph.settings.settings.value.copy(theme = Theme.Pink)
        compose.setContent { RadioHzApp(graph) }
        compose.onAllNodesWithContentDescription("More options").onFirst().performClick()
        compose.onNodeWithText("Settings").performClick()
        compose.onNode(hasText("Appearance") and hasClickAction()).performClick()
        val pink = themeColorScheme(Theme.Pink, ContrastLevel.Standard, SchemeStyle.Light).surface
        val phone = dynamicLightColorScheme(compose.activity).surface
        assertNotEquals(pink, phone)
        assertTrue(pageIs(pink))
        val switch = compose.onNode(hasText("Wallpaper colours") and hasClickAction())
        val id = switch.fetchSemanticsNode().id

        compose.performServiceAction(switch, AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS)
        compose.performServiceAction(switch, AccessibilityNodeInfo.ACTION_CLICK)

        assertTrue(pageIs(phone))
        switch.assertIsOn()
        assertEquals(id, switch.fetchSemanticsNode().id)
        assertTrue(switch.serviceInfo().isAccessibilityFocused)
        swatch("Pink").assertIsSelected().assertIsNotEnabled()

        compose.performServiceAction(switch, AccessibilityNodeInfo.ACTION_CLICK)

        assertTrue(pageIs(pink))
        switch.assertIsOff()
        assertTrue(switch.serviceInfo().isAccessibilityFocused)
    }
}

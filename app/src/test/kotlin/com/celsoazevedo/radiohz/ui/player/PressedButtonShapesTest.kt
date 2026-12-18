package com.celsoazevedo.radiohz.ui.player

import android.view.ViewConfiguration
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.playback.PlayerProgress
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import kotlin.time.Duration.Companion.minutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Every kind of button the app uses changes shape while pressed (docs/design-system.md, controls),
 * shown on Now playing and its sleep timer's sheet: the filled Done, the tonal +5, the outlined
 * Turn off, the text button Custom length, and the icon button Close player.
 *
 * Material draws a pressed button's own layer with Android's ripple, which no JVM test draws
 * (testing/RippleNotDrawn.kt), and a text or icon button has no fill of its own, so the shape is
 * seen through the layer Compose draws under a mouse, inside the button's shape: each button is
 * hovered, then pressed, and pressed it covers more of its bounds, its corners squarer.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class PressedButtonShapesTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph().withSampleData()

    /** Shows Now playing for a live station, with the sleep timer [set] or not. */
    private fun show(set: Boolean = false) {
        graph.player.state.value = SampleData.playing.copy(sleepTimerSet = set)
        graph.player.progress.value =
            if (set) PlayerProgress(sleepTimerLeft = 30.minutes) else PlayerProgress()
        compose.showNowPlaying(graph)
    }

    private fun openSheet() {
        compose.onNodeWithContentDescription("Sleep timer", substring = true).performClick()
        compose.waitForIdle()
    }

    private fun button(text: String) =
        compose.onNode(hasText(text, substring = true) and hasClickAction())

    /** Hovers over [node], then presses it, and returns how much it covers before and while. */
    private fun hoveredThenPressed(node: SemanticsNodeInteraction): Pair<Int, Int> {
        node.performMouseInput { moveTo(center) }
        compose.waitForIdle()
        val resting = node.pixelsInside(compose.density)
        node.performMouseInput { press() }
        // A press inside what scrolls shows only after Android's tap time-out.
        compose.mainClock.advanceTimeBy(ViewConfiguration.getTapTimeout().toLong())
        compose.waitForIdle()
        return resting to node.pixelsInside(compose.density)
    }

    private fun assertChangesShapeWhilePressed(node: SemanticsNodeInteraction) {
        val (resting, pressed) = hoveredThenPressed(node)
        assertTrue("pressed it covers $pressed pixels, at rest $resting", pressed > resting)
    }

    @Test
    fun aFilledButtonChangesShapeWhilePressed() {
        show(set = true)
        openSheet()
        assertChangesShapeWhilePressed(button("Done"))
    }

    @Test
    fun aTonalButtonChangesShapeWhilePressedAndBackWhenLetGo() {
        show(set = true)
        openSheet()
        val add = button("+5")
        val (resting, pressed) = hoveredThenPressed(add)
        assertTrue("pressed it covers $pressed pixels, at rest $resting", pressed > resting)

        add.performMouseInput { release() }
        compose.waitForIdle()
        assertEquals(resting, add.pixelsInside(compose.density))
    }

    @Test
    fun anOutlinedButtonChangesShapeWhilePressed() {
        show(set = true)
        openSheet()
        assertChangesShapeWhilePressed(button("Turn off"))
    }

    @Test
    fun aTextButtonChangesShapeWhilePressed() {
        show()
        openSheet()
        assertChangesShapeWhilePressed(button("Custom length"))
    }

    @Test
    fun anIconButtonChangesShapeWhilePressed() {
        show()
        assertChangesShapeWhilePressed(compose.onNodeWithContentDescription("Close player"))
    }
}

/**
 * How many of the node's pixels are drawn as the inside of its container is, 14 dp above its
 * centre, clear of a label or an icon and inside a button's shape whether pressed or not.
 */
internal fun SemanticsNodeInteraction.pixelsInside(density: Density): Int {
    val image = captureToImage().toPixelMap()
    val above = with(density) { 14.dp.roundToPx() }
    val inside = image[image.width / 2, image.height / 2 - above]
    return (0 until image.width).sumOf { x ->
        (0 until image.height).count { y -> image[x, y] == inside }
    }
}

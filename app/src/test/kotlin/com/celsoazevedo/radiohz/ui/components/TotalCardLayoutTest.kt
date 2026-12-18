package com.celsoazevedo.radiohz.ui.components

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.testing.assertNoWordBroken
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The total card's two cards side by side on a phone, and one above the other where either would
 * break a word beside the other or the folder's name would not keep its line, as at 200% text or in
 * a narrow window (docs/features/recordings.md).
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class TotalCardLayoutTest {
    @get:Rule val compose = createComposeRule()

    private fun show() {
        compose.showComponents {
            TotalCard(214_000_000, 2, 2.hours + 45.minutes, 41_000_000_000, "Music/RadioHz", {})
        }
    }

    private fun total(): Rect = compose.onNode(hasText("214 MB")).fetchSemanticsNode().boundsInRoot

    private fun folder(): Rect =
        compose.onNode(hasText("Music/RadioHz")).fetchSemanticsNode().boundsInRoot

    private fun assertSideBySide() {
        val total = total()
        val folder = folder()
        assertTrue("$total, $folder", total.right <= folder.left)
        assertEquals(total.top, folder.top, 0.5f)
        assertEquals("As tall as each other", total.height, folder.height, 0.5f)
    }

    private fun assertStacked() {
        val total = total()
        val folder = folder()
        assertTrue("$total, $folder", total.bottom <= folder.top)
        assertEquals(total.width, folder.width, 0.5f)
    }

    @Test
    fun onAPhoneTheCardsAreSideBySide() {
        show()

        assertSideBySide()
        compose.assertAccessible()
    }

    @Test
    @Config(fontScale = 2f)
    fun atLargeTextTheyStackKeepingTheirWordsWhole() {
        show()

        assertStacked()
        compose.assertNoWordBroken()
        compose.assertNoTextCutOff()
        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "en-rGB-w240dp-h640dp-xhdpi")
    fun inANarrowWindowTheyStack() {
        show()

        assertStacked()
        compose.assertNoWordBroken()
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun rightToLeftTheFolderIsOnTheLeft() {
        show()

        val total = total()
        val folder = folder()
        assertTrue("$total, $folder", folder.right <= total.left)
    }
}

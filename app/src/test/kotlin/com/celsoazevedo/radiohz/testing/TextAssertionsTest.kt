package com.celsoazevedo.radiohz.testing

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Proves that assertNoWordBroken() fails on a word broken between lines and passes text that wraps
 * between words, that breaksAWord() matches the text it fails on and no other, and that
 * isWholeOnOneLine() matches only text neither wrapped nor shortened.
 */
@RunWith(AndroidJUnit4::class)
class TextAssertionsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun failsOnANameBrokenInsideAWord() {
        show { Box(Modifier.width(40.dp)) { Text(NAME, maxLines = 2, overflow = ELLIPSIS) } }

        val error = assertThrows(AssertionError::class.java) { compose.assertNoWordBroken() }
        assertTrue(error.message, error.message!!.contains("breaks"))
    }

    @Test
    fun passesTextThatWrapsBetweenWordsAndEndsInAnEllipsis() {
        show { Box(Modifier.width(160.dp)) { Text(LONG_TEXT, maxLines = 2, overflow = ELLIPSIS) } }

        compose.assertNoWordBroken()
    }

    @Test
    fun checksEveryWindow() {
        show { Dialog(onDismissRequest = {}) { Box(Modifier.width(40.dp)) { Text(NAME) } } }

        val error = assertThrows(AssertionError::class.java) { compose.assertNoWordBroken() }
        assertTrue(error.message, error.message!!.contains("breaks"))
    }

    @Test
    fun refusesTextWithoutAFontSize() {
        compose.setContent { Box(Modifier.width(40.dp)) { Text(NAME) } }

        val error = assertThrows(IllegalStateException::class.java) { compose.assertNoWordBroken() }
        assertTrue(error.message, error.message!!.contains("show it inside the app's theme"))
    }

    @Test
    fun breaksAWordMatchesOnlyTextBrokenInsideAWord() {
        show {
            Column {
                Box(Modifier.width(40.dp)) { Text(NAME) }
                Box(Modifier.width(160.dp)) { Text(LONG_TEXT) }
            }
        }

        compose.onNodeWithText(NAME).assert(breaksAWord())
        compose.onNodeWithText(LONG_TEXT).assert(!breaksAWord())
    }

    @Test
    fun aLabelWithRoomIsWholeOnOneLine() {
        show { Box(Modifier.width(160.dp)) { Text(LABEL) } }

        compose.onNodeWithText(LABEL).assert(isWholeOnOneLine())
    }

    @Test
    fun aLabelWrappedBetweenItsWordsIsNotWholeOnOneLine() {
        show { Box(Modifier.width(40.dp)) { Text(LABEL) } }

        compose.assertNoWordBroken()
        compose.onNodeWithText(LABEL).assert(!isWholeOnOneLine())
    }

    @Test
    fun aLabelShortenedToAnEllipsisIsNotWholeOnOneLine() {
        show { Box(Modifier.width(48.dp)) { Text(LABEL, maxLines = 1, overflow = ELLIPSIS) } }

        compose.onNodeWithText(LABEL).assert(!isWholeOnOneLine())
    }

    /** Shows [content] in a theme, as every screen is, so that text has a font size. */
    private fun show(content: @Composable () -> Unit) {
        compose.setContent { MaterialTheme(content = content) }
    }

    private companion object {
        // Test-only text; the hard-coded text rule covers main code only.
        const val NAME = "Harbour Jazz"
        const val LABEL = "320 kbps"
        const val LONG_TEXT = "Radio Paradise Main Mix, eclectic online radio from California"
        val ELLIPSIS = TextOverflow.Ellipsis
    }
}

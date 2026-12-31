package com.celsoazevedo.radiohz.testing

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/**
 * Checks that no text [this] rule shows, in any window, breaks a line inside a word, as text does
 * when the space it is given is narrower than its longest word. Each text is laid out again at the
 * width it was given, its line limit and its overflow, as [assertNoTextCutOff] does, and each line
 * that another follows must end at a space, a hyphen or another character that is not a letter or a
 * digit. A text that stops at its line limit may still end in an ellipsis. Words are known by the
 * characters between them, so it suits languages that put spaces between words.
 */
fun ComposeTestRule.assertNoWordBroken() {
    waitForIdle()
    val problems =
        roots(useUnmergedTree = true).flatMap { root ->
            descendants(root).flatMap { node ->
                textLayouts(node).mapNotNull { layout ->
                    brokenWord(layout)?.let {
                        "node ${node.id} (\"${layout.layoutInput.text}\") breaks \"$it\""
                    }
                }
            }
        }
    if (problems.isNotEmpty()) {
        throw AssertionError("Words broken:\n" + problems.joinToString("\n") { "  $it" })
    }
}

/**
 * Matches a text laid out whole on one line, neither wrapped nor shortened, at the width it was
 * given: a label such as "320 kbps", or the words of the playing marker.
 */
fun isWholeOnOneLine(): SemanticsMatcher =
    SemanticsMatcher("whole on one line") { node ->
        val layouts = textLayouts(node)
        layouts.isNotEmpty() &&
            layouts.all { layout ->
                val laidOut = laidOutAgain(layout)
                laidOut.lineCount == 1 && !laidOut.didExceedMaxLines && !laidOut.isLineEllipsized(0)
            }
    }

/** Matches a text that breaks a line inside a word, as [assertNoWordBroken] finds one. */
fun breaksAWord(): SemanticsMatcher =
    SemanticsMatcher("breaks a word") { node -> textLayouts(node).any { brokenWord(it) != null } }

/** The word that [layout] breaks between two lines, or null if it breaks none. */
private fun brokenWord(layout: TextLayoutResult): String? {
    val text = layout.layoutInput.text.text
    val laidOut = laidOutAgain(layout)
    for (line in 0 until laidOut.lineCount - 1) {
        val end = laidOut.getLineEnd(line)
        if (
            end in 1 until text.length &&
                text[end - 1].isLetterOrDigit() &&
                text[end].isLetterOrDigit()
        ) {
            val start = text.lastIndexOfAny(charArrayOf(' ', '\n'), end - 1) + 1
            val stop =
                text.indexOfAny(charArrayOf(' ', '\n'), end).let { if (it < 0) text.length else it }
            return text.substring(start, end) + "|" + text.substring(end, stop)
        }
    }
    return null
}

/**
 * Checks that [text], shown on two lines or more, reads in the direction [textDirection], and that
 * each of its lines starts at the page's start edge in [pageDirection], whichever way the text
 * itself reads (docs/design-system.md, type). The text is looked for in the whole of [this] rule's
 * windows, and laid out again at the width it was given, as [assertNoTextCutOff] does.
 */
fun ComposeTestRule.assertLinesAtTheStart(
    text: String,
    textDirection: ResolvedTextDirection,
    pageDirection: LayoutDirection,
) {
    waitForIdle()
    val shown = onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes()
    val layouts = shown.flatMap(::textLayouts)
    assertTrue("\"$text\" does not show", layouts.isNotEmpty())
    layouts.forEach { layout ->
        val laidOut = laidOutAgain(layout)
        assertTrue("\"$text\" has one line", laidOut.lineCount > 1)
        assertEquals(textDirection, laidOut.getParagraphDirection(0))
        repeat(laidOut.lineCount) { line ->
            val gap =
                if (pageDirection == LayoutDirection.Rtl) laidOut.width - laidOut.getLineRight(line)
                else laidOut.getLineLeft(line)
            assertEquals("Line $line of \"$text\", from the start", 0f, gap, 1f)
        }
    }
}

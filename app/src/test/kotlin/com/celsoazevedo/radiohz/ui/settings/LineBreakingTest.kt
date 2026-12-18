package com.celsoazevedo.radiohz.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.string
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.theme.RadioHzTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The app's text breaks lines as the type scale sets it (docs/design-system.md, type): Japanese
 * between phrases where a phrase fits its line, and never before a mark that may not start a line.
 * Robolectric has no hyphenation patterns, so German's hyphens are seen on a device only.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "ja-rJP-w411dp-h891dp-xhdpi")
class LineBreakingTest {
    @get:Rule val compose = createComposeRule()

    /** [layout]'s lines, as the text it laid out. */
    private fun lines(layout: TextLayoutResult): List<String> {
        val text = layout.layoutInput.text.text
        return (0 until layout.lineCount).map {
            text.substring(layout.getLineStart(it), layout.getLineEnd(it))
        }
    }

    /** "完全に削除しますか？" and "放送局を追加" break between their phrases, not inside a word. */
    @Test
    fun japaneseBreaksBetweenPhrases() {
        val shown = mutableMapOf<String, List<String>>()
        compose.setContent {
            RadioHzTheme {
                listOf("完全に削除しますか？" to 180, "放送局を追加" to 120).forEach { (text, width) ->
                    Box(Modifier.width(width.dp)) {
                        Text(
                            text,
                            style = MaterialTheme.typography.headlineSmall,
                            onTextLayout = { shown[text] = lines(it) },
                        )
                    }
                }
            }
        }
        compose.waitForIdle()

        assertEquals(listOf("完全に", "削除しますか？"), shown["完全に削除しますか？"])
        assertEquals(listOf("放送局を", "追加"), shown["放送局を追加"])
    }

    /**
     * At twice the text size, About's "プライバシーポリシー", too wide for one line, does not leave its last
     * "ー" alone on the next: no line starts with a mark that may not start one.
     */
    @Test
    @Config(qualifiers = "ja-rJP-w411dp-h891dp-xxhdpi", fontScale = 2f)
    fun japaneseStartsNoLineWithAMarkThatMayNotStartOne() {
        compose.showSettingsPage(TestAppGraph(), Destination.About)
        val text = string(R.string.about_privacy_policy)
        val node = compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        check(node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts))
        val lines = lines(layouts.first())

        assertEquals(text, lines.joinToString(""))
        lines.drop(1).forEach { assertFalse(lines.toString(), it.first() in NO_LINE_START) }
    }

    private companion object {
        /** Marks a Japanese line may not start with: the long vowel, small kana and punctuation. */
        const val NO_LINE_START = "ーァィゥェォッャュョぁぃぅぇぉっゃゅょ、。？！"
    }
}

package com.celsoazevedo.radiohz.ui.theme

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What [FadeThroughContent] and [CrossfadeContent] hold while one content replaces another: each
 * content in the order it came, so that what leaves is drawn beneath what comes, which decides a
 * cross-fade's blended pixels, and, where what leaves stays readable, is met first.
 */
@RunWith(AndroidJUnit4::class)
class ReplaceInPlaceTest {
    @get:Rule val compose = createComposeRule()

    /**
     * While "First" fades out, readable, and "Second" replaces it, "First" comes first among what
     * the content holds: it is composed, and so placed and drawn, before what replaces it.
     */
    @Test
    fun whatLeavesComesBeforeWhatReplacesIt() {
        var second by mutableStateOf(false)
        compose.setContent {
            FadeThroughContent(second, Modifier.testTag(AREA), hideLeaving = false) {
                Text(if (it) "Second" else "First")
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false

        second = true
        repeat(2) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }

        val texts = compose.onNodeWithTag(AREA, useUnmergedTree = true).fetchSemanticsNode().texts()
        assertEquals("the contents, in the order they are drawn", listOf("First", "Second"), texts)
        compose.mainClock.autoAdvance = true
    }

    /** The texts in this node and the nodes in it, in their order. */
    private fun SemanticsNode.texts(): List<String> =
        config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            children.flatMap { it.texts() }

    private companion object {
        const val AREA = "area"
    }
}

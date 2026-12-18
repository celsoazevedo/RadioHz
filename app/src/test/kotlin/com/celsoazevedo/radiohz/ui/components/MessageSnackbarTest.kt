package com.celsoazevedo.radiohz.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import com.celsoazevedo.radiohz.testing.breaksAWord
import com.celsoazevedo.radiohz.ui.theme.RadioHzTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A message with an action keeps its words whole and keeps the action beside it wherever its words
 * would stay whole there (docs/features/frame-and-navigation.md, messages). Material's own
 * snackbar, its action always beside the message, is the measure of what fits. The width goes a dp
 * at a time from where the message's longest word just fits on a line of its own to 720 dp: across
 * the width where the word starts to fit beside Undo, and at 200% text across the 600 dp at which
 * Material's snackbar stops growing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rGB-w800dp-h1000dp-xhdpi")
open class MessageSnackbarTest {
    @get:Rule val compose = createComposeRule()

    /** The widths of the sweep, in dp. */
    open val widths = 300..720

    @Test
    fun theActionIsBesideTheMessageWhereverItsWordsStayWhole() {
        var width by mutableIntStateOf(widths.first)
        compose.setContent {
            RadioHzTheme {
                Column {
                    Box(Modifier.width(width.dp).testTag(SHOWN)) { MessageSnackbar(DATA) }
                    Box(Modifier.width(width.dp).testTag(BESIDE)) { Snackbar(DATA) }
                }
            }
        }
        val wrong = mutableListOf<String>()
        var crossings = 0
        var besideBefore: Boolean? = null
        for (w in widths) {
            width = w
            compose.waitForIdle()
            val breaksBeside = breaks(BESIDE)
            val actionBeside = actionBeside()
            if (breaks(SHOWN)) wrong += "$w dp: the message breaks a word"
            if (actionBeside == breaksBeside) {
                wrong +=
                    if (actionBeside) "$w dp: Undo is beside a message whose word it breaks"
                    else "$w dp: Undo is on its own line though the message fits beside it"
            }
            if (besideBefore != null && besideBefore != actionBeside) crossings++
            besideBefore = actionBeside
        }
        assertEquals(emptyList<String>(), wrong)
        assertEquals("times Undo moves beside the message in the sweep", 1, crossings)
    }

    /** Whether the text in the snackbar tagged [tag] breaks a word. */
    private fun breaks(tag: String): Boolean =
        compose
            .onAllNodes(hasAnyAncestor(hasTestTag(tag)) and breaksAWord(), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .isNotEmpty()

    /** Whether the shown snackbar's Undo is beside its message rather than under it. */
    private fun actionBeside(): Boolean {
        val inShown = hasAnyAncestor(hasTestTag(SHOWN))
        val message = compose.onNode(inShown and hasText(MESSAGE))
        val undo = compose.onNode(inShown and hasText(UNDO) and hasClickAction())
        val messageBottom = message.fetchSemanticsNode().boundsInRoot.bottom
        return undo.fetchSemanticsNode().boundsInRoot.top < messageBottom
    }

    private companion object {
        const val SHOWN = "MessageSnackbar"
        const val BESIDE = "Material's snackbar"
        const val MESSAGE = "Rechtsschutzversicherungsgesellschaften removed from favourites"
        const val UNDO = "Undo"

        val DATA =
            object : SnackbarData {
                override val visuals =
                    object : SnackbarVisuals {
                        override val message = MESSAGE
                        override val actionLabel = UNDO
                        override val withDismissAction = false
                        override val duration = SnackbarDuration.Long
                    }

                override fun performAction() {}

                override fun dismiss() {}
            }
    }
}

/** The same at 200% text. */
@Config(qualifiers = "en-rGB-w800dp-h1000dp-xhdpi", fontScale = 2f)
class MessageSnackbarLargeTextTest : MessageSnackbarTest() {
    override val widths = 536..720
}

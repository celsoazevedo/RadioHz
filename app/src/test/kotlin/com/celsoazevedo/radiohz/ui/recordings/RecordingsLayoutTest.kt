package com.celsoazevedo.radiohz.ui.recordings

import android.app.Application
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.playback.PlayerProgress
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.testing.assertNoWordBroken
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Every state of the Recordings tab in every window and language it must hold up in: phones 320 and
 * 360 dp wide, a phone held sideways, 600, 840 and 1,200 dp wide, half a split screen, the largest
 * text, and the pseudo-locales en-XA (long, accented text) and ar-XB (right to left). In each,
 * nothing is cut off, no word is broken, and every control stays reachable. The tab is the same
 * single list at every size (docs/features/recordings.md, window sizes). Controls are found by the
 * station's name, which is data, or by their string in the locale under test.
 */
@RunWith(AndroidJUnit4::class)
class RecordingsLayoutTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph().withSampleData()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val aacName = SampleData.rightToLeft.name

    private fun string(@StringRes id: Int) = app.getString(id)

    /** Checks [state] as it is shown now, naming it in a failure. */
    private fun check(state: String) {
        compose.waitForIdle()
        try {
            compose.assertNoTextCutOff()
            compose.assertNoWordBroken()
            compose.assertAccessible()
        } catch (e: AssertionError) {
            throw AssertionError("In $state: ${e.message}", e)
        }
    }

    private fun withText(@StringRes id: Int) =
        compose.onNode(hasText(string(id)) and hasClickAction())

    /**
     * Walks every state, checking each: the list with the recording in progress; the inline player
     * loaded and playing; its menu; the delete question; the error; and the empty tab.
     */
    private fun checkEveryState() {
        graph.player.progress.value = SampleData.recordingProgress
        compose.showRecordings(graph)
        check("the list")

        graph.player.state.value = SampleData.playingRecording
        graph.player.progress.value = PlayerProgress(position = 16.minutes + 42.seconds)
        compose.onNode(hasText(aacName, substring = true) and hasClickAction()).performClick()
        check("the inline player")

        // Share, then the three-dot button, both named with the recording; the button scrolled
        // into view, which at the largest sizes the player's room takes below the window's edge.
        val menuButton =
            hasContentDescription(aacName, substring = true) and
                SemanticsMatcher.keyIsDefined(SemanticsActions.Expand)
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(menuButton)
        compose.onNode(menuButton).performClick()
        check("the menu")

        compose
            .onNode(hasText(string(R.string.recordings_delete)) and hasAnyAncestor(isPopup()))
            .performClick()
        check("the delete question")
        compose
            .onNode(hasText(string(R.string.cancel)) and hasAnyAncestor(isDialog()))
            .performClick()

        graph.recordingIndex.reads.value = Reads.Fail
        check("the error")

        graph.recordingIndex.reads.value = Reads.Answer
        runBlocking { SampleData.recordings.forEach { graph.recordingIndex.remove(it.id) } }
        withText(R.string.retry).performClick()
        compose.waitUntil {
            compose
                .onAllNodes(hasText(string(R.string.recordings_empty)))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        check("the empty tab")
    }

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp-xhdpi")
    fun aPhone320DpWide() = checkEveryState()

    @Test
    @Config(qualifiers = "en-rGB-w360dp-h640dp-xhdpi")
    fun aPhone360DpWide() = checkEveryState()

    @Test
    @Config(qualifiers = "en-rGB-w891dp-h411dp-xhdpi")
    fun aPhoneHeldSideways() = checkEveryState()

    @Test
    @Config(qualifiers = "en-rGB-w600dp-h960dp-xhdpi")
    fun aWindow600DpWide() = checkEveryState()

    @Test
    @Config(qualifiers = "en-rGB-w840dp-h900dp-xhdpi")
    fun aWindow840DpWide() = checkEveryState()

    @Test
    @Config(qualifiers = "en-rGB-w1200dp-h800dp-xhdpi")
    fun aWindow1200DpWide() = checkEveryState()

    @Test
    @Config(qualifiers = "en-rGB-w411dp-h440dp-xhdpi")
    fun halfASplitScreen() = checkEveryState()

    /** The largest display size makes a phone about 320 dp wide; with the largest text. */
    @Test
    @Config(qualifiers = "en-rGB-w320dp-h569dp-xxxhdpi", fontScale = 2f)
    fun theLargestDisplayAndTextSizes() = checkEveryState()

    @Test
    @Config(qualifiers = "en-rXA-w360dp-h640dp-xhdpi")
    fun longAccentedText() = checkEveryState()

    /**
     * Waits for a fix in the shared accessibility assertion: a Share button whose layout is whole
     * at the bottom of the list, but whose 48 dp touch bounds reach past the list's edge, is
     * measured as clipped (48 by 46 dp), though scrolling brings the rest into view.
     */
    @Test
    @Config(qualifiers = "en-rXA-w320dp-h640dp-xhdpi", fontScale = 2f)
    fun longAccentedTextAtTheLargestSizes() = checkEveryState()

    @Test
    @Config(qualifiers = "ar-rXB-ldrtl-w360dp-h640dp-xhdpi")
    fun rightToLeft() = checkEveryState()
}

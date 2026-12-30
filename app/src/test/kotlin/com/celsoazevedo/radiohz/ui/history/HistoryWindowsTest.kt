package com.celsoazevedo.radiohz.ui.history

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.assertNoWordBroken
import com.celsoazevedo.radiohz.testing.assertScrollsClear
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.navigation.HistoryTab
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * History at the edges of the window sizes (docs/features/history.md, window sizes), at 200% text
 * where it is hardest: the narrowest phone, 320 dp; the narrowest medium and expanded windows; and
 * half of a split screen, which is short. Nothing cut off, every target large enough, no word
 * broken, and on a short window the session's songs scroll clear; and the colours beside a session
 * in dark and pure black.
 */
@RunWith(AndroidJUnit4::class)
@Config(fontScale = 2f)
class HistoryWindowsTest {
    private val compose = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()

    private fun assertLaysOut() {
        compose.assertAccessible()
        compose.assertNoWordBroken()
    }

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp-xhdpi")
    fun narrowestPhoneListening() {
        compose.showHistory(graph)
        assertLaysOut()
    }

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp-xhdpi")
    fun narrowestPhoneTracksFilteredToALongName() {
        compose.showHistory(graph, tab = HistoryTab.Tracks, stationId = SampleData.longName.id)
        assertLaysOut()
    }

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp-xhdpi")
    fun narrowestPhoneSession() {
        compose.showSession(graph, SampleData.sessionWithSongs.id)
        assertLaysOut()
    }

    @Test
    @Config(qualifiers = "en-rGB-w600dp-h900dp-xhdpi")
    fun narrowestMediumListening() {
        compose.showHistory(graph, width = WidthClass.Medium)
        assertLaysOut()
    }

    @Test
    @Config(qualifiers = "en-rGB-w840dp-h610dp-xhdpi")
    fun narrowestExpandedListeningBesideASession() {
        compose.showHistory(graph, width = WidthClass.Expanded)
        compose.waitUntil(WAIT) {
            compose.onAllNodes(hasText("Listen")).fetchSemanticsNodes().isNotEmpty()
        }
        assertLaysOut()
    }

    /** A large phone held sideways: a session with no songs takes the place of one with songs. */
    @Test
    @Config(qualifiers = "en-rGB-w891dp-h411dp-xhdpi")
    fun aSessionWithNoSongsChosenAfterOneWithSongs() {
        compose.showHistory(graph, width = WidthClass.Expanded, short = true)
        compose.waitUntil(WAIT) {
            compose.onAllNodes(hasText("Low Tide")).fetchSemanticsNodes().isNotEmpty()
        }

        compose.onNode(hasClickAction() and hasText("Quiet Hours Ambient")).performClick()
        compose.waitForIdle()

        // On its row, and beside it.
        compose.onAllNodesWithText("No song info", substring = true).assertCountEquals(2)
    }

    /** The chosen row's highlight and the accent line of the session in progress, in the dark. */
    @Test
    @Config(qualifiers = "en-rGB-w840dp-h610dp-xhdpi", fontScale = 1f)
    fun besideASessionInDark() {
        compose.showHistory(graph, width = WidthClass.Expanded, style = SchemeStyle.Dark)
        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "en-rGB-w840dp-h610dp-xhdpi", fontScale = 1f)
    fun besideASessionInPureBlack() {
        compose.showHistory(graph, width = WidthClass.Expanded, style = SchemeStyle.Black)
        compose.assertAccessible()
    }

    /** Half of a phone's screen split top and bottom: short, so the header scrolls. */
    @Test
    @Config(qualifiers = "en-rGB-w411dp-h445dp-xhdpi")
    fun halfASplitScreenSession() {
        compose.showSession(graph, SampleData.sessionWithSongs.id, short = true)
        assertLaysOut()
        compose.assertScrollsClear()
    }

    private companion object {
        const val WAIT = 5_000L
    }
}

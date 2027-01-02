package com.celsoazevedo.radiohz.ui.history

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.paging.testing.asSnapshot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.HistoryRepository
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer.Command
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.ui.navigation.HistoryTab
import com.celsoazevedo.radiohz.ui.recordings.RecordingsTab
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Selecting in History's three tabs (docs/features/history.md, selecting; docs/features/
 * recordings.md, selecting): press and hold selects, the selection bar in the header, taps that
 * select or leave out, Select all, Delete after its question and the message after it, and what
 * cannot be selected.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class HistorySelectionTest {
    private val compose = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()

    private fun bar(label: String) =
        compose.onNode(hasContentDescription(label) and hasClickAction())

    private fun confirm(text: String) {
        compose.onNode(hasText(text) and hasAnyAncestor(isDialog())).assertIsDisplayed()
        compose
            .onNode(hasText("Delete") and hasClickAction() and hasAnyAncestor(isDialog()))
            .performClick()
        compose.waitForIdle()
    }

    private fun selected(on: Boolean) =
        SemanticsMatcher.expectValue(SemanticsProperties.Selected, on)

    @Test
    fun inTracksPressAndHoldSelectsASongAndSelectAllThenDeleteDeletesEvery() {
        compose.showHistory(graph, tab = HistoryTab.Tracks)
        val lowTide = compose.onNode(hasText("Low Tide"))
        lowTide.assert(
            SemanticsMatcher("long click labelled Select") {
                it.config.getOrNull(SemanticsActions.OnLongClick)?.label == "Select"
            },
        )

        lowTide.performTouchInput { longClick() }

        compose.onNodeWithText("1 selected").assertIsDisplayed()
        lowTide.assert(selected(true))
        compose.onNode(hasText("Night Ferry")).assert(selected(false)).performClick()
        compose.onNodeWithText("2 selected").assertIsDisplayed()
        compose.assertAccessible()

        bar("Select all").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("5 selected").assertIsDisplayed()
        bar("Delete").performClick()
        confirm("Delete 5 songs?")

        compose.onNodeWithText("5 selected").assertDoesNotExist()
        assertEquals(emptyList<Long>(), runBlocking { graph.history.trackIds(null) })
        compose.onNodeWithText("5 songs deleted").assertIsDisplayed()
    }

    /** One song deleted says so in the singular. */
    @Test
    fun deletingOneSongSaysSo() {
        compose.showHistory(graph, tab = HistoryTab.Tracks)
        compose.onNode(hasText("Low Tide")).performTouchInput { longClick() }
        bar("Delete").performClick()
        confirm("Delete 1 song?")

        assertEquals(4, runBlocking { graph.history.trackIds(null) }.size)
        compose.onNodeWithText("1 song deleted").assertIsDisplayed()
    }

    /** A delete that fails says so, and nothing says it was deleted. */
    @Test
    fun aFailedDeleteSaysSoAndNotThatItWasDeleted() {
        val failing =
            object : HistoryRepository by graph.history {
                override suspend fun deleteTracks(ids: Collection<Long>) = throw IOException()
            }
        compose.showHistory(graph, tab = HistoryTab.Tracks, history = failing)
        compose.onNode(hasText("Low Tide")).performTouchInput { longClick() }
        bar("Delete").performClick()
        confirm("Delete 1 song?")

        compose.onNodeWithText("Could not make the change. Please try again.").assertIsDisplayed()
        compose.onNode(hasText("deleted", substring = true)).assertDoesNotExist()
    }

    @Test
    fun cancelKeepsTheSelectionAndCloseEndsIt() {
        compose.showHistory(graph, tab = HistoryTab.Tracks)
        compose.onNode(hasText("Low Tide")).performTouchInput { longClick() }
        bar("Delete").performClick()
        compose.onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        compose.waitForIdle()

        compose.onNodeWithText("1 selected").assertIsDisplayed()
        assertEquals(5, runBlocking { graph.history.trackIds(null) }.size)
        compose.onNode(hasText("deleted", substring = true)).assertDoesNotExist()

        bar("Close selection").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("1 selected").assertDoesNotExist()
        compose.onNode(hasText("History")).assertIsDisplayed()
    }

    /** The session with sound cannot be selected: no long click, and a tap does nothing. */
    @Test
    fun inListeningTheSessionInProgressCannotBeSelected() {
        compose.showHistory(graph)
        val inProgress =
            compose.onNode(
                hasText(SampleData.sessionInProgress.station.name) and hasClickAction(),
            )
        inProgress.assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnLongClick))

        compose
            .onNode(hasText(SampleData.sessionNoSongInfo.station.name) and hasClickAction())
            .performTouchInput { longClick() }
        compose.onNodeWithText("1 selected").assertIsDisplayed()
        compose
            .onNode(hasText(SampleData.sessionInProgress.station.name))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))

        bar("Select all").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("3 selected").assertIsDisplayed()
        bar("Delete").performClick()
        confirm("Delete 3 items from listening history?")
        assertEquals(
            listOf(SampleData.sessionInProgress.id),
            runBlocking { graph.history.sessions().asSnapshot().map { it.id } },
        )
        compose.onNodeWithText("3 items deleted from listening history").assertIsDisplayed()
    }

    /** The Recordings tab, another feature's, shows its selection in History's header. */
    @Test
    fun inRecordingsTheSelectionShowsInHistorysHeaderAndDeletesThroughThePlayer() {
        compose.showHistory(
            graph,
            tab = HistoryTab.Recordings,
            recordings = { RecordingsTab(graph, RecordingNavigator()) },
        )

        compose.onNodeWithText("Today, 16:30 · 32:10 · 23MB").performTouchInput { longClick() }
        compose.onNodeWithText("1 selected").assertIsDisplayed()
        compose.assertAccessible()
        bar("Select all").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("2 selected").assertIsDisplayed()
        bar("Delete").performClick()
        confirm("Delete 2 recordings?")

        assertEquals(
            SampleData.recordings
                .filterNot { it.inProgress }
                .map { Command.DeleteRecording(it.id) }
                .toSet(),
            graph.player.commands.filterIsInstance<Command.DeleteRecording>().toSet(),
        )
        compose.onNodeWithText("2 selected").assertDoesNotExist()
        compose.onNodeWithText("2 recordings deleted").assertIsDisplayed()
    }

    /**
     * A recording left in progress on storage that went cannot be selected, as the one in progress:
     * no long click, and while selecting no tick, and a tap does nothing.
     */
    @Test
    fun inRecordingsOneLeftInProgressOnStorageThatWentCannotBeSelected() {
        val left = SampleData.recordingOnSdCard.copy(id = 7, inProgress = true)
        graph.recordingIndex.put(left)
        compose.showHistory(
            graph,
            tab = HistoryTab.Recordings,
            recordings = { RecordingsTab(graph, RecordingNavigator()) },
        )
        val row = compose.onNode(hasText("SD card not available", substring = true))
        row.assert(hasClickAction())
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnLongClick))

        compose.onNodeWithText("Today, 16:30 · 32:10 · 23MB").performTouchInput { longClick() }
        compose.onNodeWithText("1 selected").assertIsDisplayed()
        row.assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnLongClick))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
        compose.assertAccessible()

        bar("Select all").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("2 selected").assertIsDisplayed()
        bar("Delete").performClick()
        confirm("Delete 2 recordings?")
        row.assertIsDisplayed()
    }

    @Test
    fun theDeleteHistoryButtonOpensTheWindow() {
        compose.showHistory(graph)

        bar("Delete history").performClick()

        compose.onNode(hasText("Delete history") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        compose.assertAccessible()
    }
}

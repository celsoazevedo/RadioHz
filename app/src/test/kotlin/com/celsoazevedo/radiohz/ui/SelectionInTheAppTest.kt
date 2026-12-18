package com.celsoazevedo.radiohz.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.paging.testing.asSnapshot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.recreate
import com.celsoazevedo.radiohz.ui.navigation.Destination
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Selecting several items and Delete history, in the whole app (docs/features/favourites.md,
 * selecting; docs/features/history.md, selecting and delete history): Back ends a selection before
 * it can leave the page, and a selection with its question, and the Delete history window, stay
 * open through a rotation.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class SelectionInTheAppTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    /** History's lists are paged ([UiDispatcherReset]). */
    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()

    /** The activity's content, as MainActivity sets it, one lambda for every activity. */
    private val content: @Composable () -> Unit = { RadioHzApp(graph) }

    private fun show(tab: String) {
        compose.runOnUiThread { compose.activity.setContent(content = content) }
        compose.waitForIdle()
        compose
            .onNode(hasText(tab) and hasClickAction() and hasAnyAncestor(navigation()))
            .performClick()
        compose.waitForIdle()
    }

    private fun navigation() = hasTestTag(FrameTags.BOTTOM_BAR) or hasTestTag(FrameTags.RAIL)

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun item(name: String) = compose.onNode(hasText(name) and hasClickAction())

    private fun inDialog(text: String) =
        compose.onNode(hasText(text) and hasAnyAncestor(isDialog()))

    private fun bar(label: String) =
        compose.onNode(hasContentDescription(label) and hasClickAction())

    private fun selected(on: Boolean) =
        SemanticsMatcher.expectValue(SemanticsProperties.Selected, on)

    @Test
    fun inFavouritesBackEndsTheSelectionAndASecondBackLeaves() {
        show("Favourites")
        item(SampleData.harbourJazz.name).performTouchInput { longClick() }
        compose.onNodeWithText("Select").performClick()
        compose.onNodeWithText("1 selected").assertIsDisplayed()

        back()

        compose.onNodeWithText("1 selected").assertDoesNotExist()
        compose.onNodeWithTag(Destination.Favourites.toString()).assertIsDisplayed()
        back()
        compose.onNodeWithTag(Destination.Stations.toString()).assertIsDisplayed()
    }

    @Test
    fun theSelectionAndTheQuestionBeforeRemovingStayThroughARotation() {
        show("Favourites")
        item(SampleData.harbourJazz.name).performTouchInput { longClick() }
        compose.onNodeWithText("Select").performClick()
        item(SampleData.nowherePop.name).performClick()
        bar("Remove from favourites").performClick()
        inDialog("Remove 2 stations from favourites?").assertIsDisplayed()

        compose.recreate(content, qualifiers = "+w891dp-h411dp-land")

        compose.onNodeWithText("2 selected").assertIsDisplayed()
        inDialog("2 stations will be removed from your favourites.").assertIsDisplayed()
        compose
            .onNode(hasText("Remove") and hasClickAction() and hasAnyAncestor(isDialog()))
            .performClick()
        compose.waitForIdle()
        compose.onNodeWithText("2 stations removed from favourites").assertIsDisplayed()
        compose.onNodeWithText("2 selected").assertDoesNotExist()
        assertEquals(
            SampleData.favourites.map { it.station } -
                setOf(SampleData.harbourJazz, SampleData.nowherePop),
            graph.favourites.current.map { it.station },
        )
        compose.onNodeWithText("Undo").performClick()
        compose.waitForIdle()
        assertEquals(SampleData.favourites, graph.favourites.current)
    }

    @Test
    fun inHistoryPressAndHoldSelectsBackEndsItAndTheQuestionStaysThroughARotation() {
        show("History")
        val session = SampleData.sessionNoSongInfo
        item(session.station.name).performTouchInput { longClick() }
        compose.onNodeWithText("1 selected").assertIsDisplayed()
        item(session.station.name).assert(selected(true))

        back()
        compose.onNodeWithText("1 selected").assertDoesNotExist()
        compose.onNodeWithTag(Destination.History().toString()).assertIsDisplayed()

        item(session.station.name).performTouchInput { longClick() }
        bar("Delete").performClick()
        inDialog("Delete 1 item from listening history?").assertIsDisplayed()

        compose.recreate(content, qualifiers = "+w891dp-h411dp-land")

        inDialog("It will be deleted from this device. This cannot be undone.").assertIsDisplayed()
        compose
            .onNode(hasText("Delete") and hasClickAction() and hasAnyAncestor(isDialog()))
            .performClick()
        compose.waitForIdle()
        val left = runBlocking { graph.history.sessions().asSnapshot().map { it.id } }
        assertEquals(SampleData.sessions.map { it.id } - session.id, left)
    }

    /** Another tab ends the selection: selecting is per tab. */
    @Test
    fun inHistoryAnotherTabEndsTheSelection() {
        show("History")
        item(SampleData.sessionNoSongInfo.station.name).performTouchInput { longClick() }
        compose.onNodeWithText("1 selected").assertIsDisplayed()

        compose.onNode(hasText("Tracks") and hasClickAction()).performClick()
        compose.waitForIdle()

        compose.onNodeWithText("1 selected").assertDoesNotExist()
    }

    @Test
    fun theDeleteHistoryWindowAndItsQuestionStayThroughARotation() {
        show("History")
        bar("Delete history").performClick()
        listOf("Listening history", "Tracks", "Recordings").forEach {
            compose.onNode(hasText(it) and hasAnyAncestor(isDialog())).performClick()
        }
        compose
            .onNode(hasText("Delete") and hasClickAction() and hasAnyAncestor(isDialog()))
            .assertIsNotEnabled()
        compose.onNode(hasText("Tracks") and hasAnyAncestor(isDialog())).performClick()

        compose.recreate(content, qualifiers = "+w891dp-h411dp-land")

        compose
            .onNode(hasText("Delete") and hasClickAction() and hasAnyAncestor(isDialog()))
            .performClick()
        compose.waitForIdle()
        inDialog("Delete forever?").assertIsDisplayed()
        inDialog("Your tracks will be deleted from this device. This cannot be undone.")
            .assertIsDisplayed()

        compose.recreate(content, qualifiers = "+w411dp-h891dp-port")

        compose
            .onNode(hasText("Delete") and hasClickAction() and hasAnyAncestor(isDialog()))
            .performClick()
        compose.waitForIdle()
        compose.onNodeWithText("History deleted").assertIsDisplayed()
        assertEquals(emptyList<Long>(), runBlocking { graph.history.trackIds(null) })
        assertEquals(
            SampleData.sessions.size,
            runBlocking { graph.history.endedSessionIds() }.size + 1,
        )
    }
}

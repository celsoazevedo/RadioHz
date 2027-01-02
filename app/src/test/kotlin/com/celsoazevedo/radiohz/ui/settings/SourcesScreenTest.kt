package com.celsoazevedo.radiohz.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.IcecastStatus
import com.celsoazevedo.radiohz.data.model.IcecastUpdate
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.ui.components.RecordedMenuActions
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Settings › Sources (docs/features/settings-and-menu.md, Settings › Sources). */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class SourcesScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph()
    private val navigator = RecordingNavigator()
    private val menu = RecordedMenuActions()

    private fun add(name: String, address: String): String = runBlocking {
        graph.ownStations.add(name, address, "", "")
    }

    private fun show(style: SchemeStyle = SchemeStyle.Light) {
        compose.showSettingsPage(
            graph,
            Destination.Sources,
            navigator = navigator,
            style = style,
            menu = menu.actions,
        )
    }

    @Test
    fun radioBrowserIsAlwaysOnAndTheUsersStationsFollowByName() {
        add("Zephyr Radio", "https://zephyr.example/live")
        add("Harbour Jazz", "https://jazz.example/live.pls")
        show()

        compose.onNodeWithText("Sources").assert(isHeading())
        compose
            .onNode(hasText("Radio Browser") and hasText("The main directory. Always used."))
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.ToggleableState,
                    ToggleableState.On,
                ),
            )
            .assertIsNotEnabled()
        compose.onNodeWithText("Your stations").assert(isHeading())
        compose.onNode(hasClickAction() and hasText("Add a station")).assertIsDisplayed()
        compose.onNodeWithText("https://jazz.example/live.pls").assertIsDisplayed()
        val top = { name: String ->
            compose.onNodeWithText(name).fetchSemanticsNode().boundsInRoot.top
        }
        assertTrue(top("Harbour Jazz") < top("Zephyr Radio"))
        compose.assertAccessible()
    }

    /**
     * Send play reports stands under Radio Browser, over the Icecast directory, and reads as one
     * switch with its line and its state; a tap anywhere on it switches it.
     */
    @Test
    fun sendPlayReportsIsASwitchUnderRadioBrowser() {
        show()
        val row = compose.onNode(hasText("Send play reports") and hasText(PLAY_REPORTS_DETAIL))
        val state = { state: ToggleableState ->
            SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, state)
        }

        row.assert(state(ToggleableState.On)).assertIsEnabled()
        val tops =
            listOf("Radio Browser", "Send play reports", "Icecast directory").map {
                compose.onNodeWithText(it).fetchSemanticsNode().boundsInRoot.top
            }
        assertEquals(tops.sorted(), tops)

        row.performClick()
        compose.waitForIdle()

        row.assert(state(ToggleableState.Off))
        assertFalse(graph.settings.settings.value.playReports)
        compose.assertAccessible()
    }

    /** At 200% on a small phone every word of the row shows, beside its switch. */
    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp-xhdpi", fontScale = 2f)
    fun sendPlayReportsShowsWholeInLargeText() {
        show()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(PLAY_REPORTS_DETAIL))

        for (text in listOf("Send play reports", PLAY_REPORTS_DETAIL)) {
            val layouts = mutableListOf<TextLayoutResult>()
            val layout =
                compose
                    .onNodeWithText(text, useUnmergedTree = true)
                    .fetchSemanticsNode()
                    .config[SemanticsActions.GetTextLayoutResult]
            assertTrue(checkNotNull(layout.action)(layouts))
            assertFalse(text, layouts.single().hasVisualOverflow)
        }
        compose.assertAccessible()
    }

    /**
     * The page is a lazy list: of a thousand stations the user added, as backups can bring, only
     * those on screen are laid out, and the last is reached by scrolling.
     */
    @Test
    fun ofAThousandStationsOnlyThoseOnScreenAreLaidOut() {
        runBlocking {
            repeat(1_000) {
                graph.ownStations.add(
                    "Station %04d".format(it),
                    "https://stream.example/$it",
                    "",
                    "",
                )
            }
        }
        show()

        compose.onNodeWithText("Station 0000").assertIsDisplayed()
        compose.onNodeWithText("Station 0999").assertDoesNotExist()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Station 0999"))
        compose.onNodeWithText("Station 0999").assertIsDisplayed()
    }

    @Test
    fun isAccessibleInDark() {
        add("Harbour Jazz", "https://jazz.example/live")
        show(SchemeStyle.Dark)
        compose.assertAccessible()
    }

    @Test
    fun addAStationOpensTheAppMenusWindow() {
        show()

        compose.onNode(hasClickAction() and hasText("Add a station")).performClick()

        assertEquals(listOf("add station"), menu.calls)
    }

    @Test
    fun aTapOnAStationOpensItsForm() {
        val id = add("Harbour Jazz", "https://jazz.example/live")
        show()

        compose.onNodeWithText("Harbour Jazz").performClick()

        assertEquals(listOf<Any>(Destination.StationForm(id)), navigator.calls)
    }

    @Test
    fun deleteAsksFirstThenDeletesTheStation() {
        add("Harbour Jazz", "https://jazz.example/live")
        show()

        compose.onNodeWithContentDescription("More options for Harbour Jazz").performClick()
        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithText("Delete this station?").assertIsDisplayed()
        compose
            .onNodeWithText(
                "Harbour Jazz will be deleted from this device, with its favourite, its listening " +
                    "history and its tracks. Its recordings will stay where they are saved. This " +
                    "cannot be undone.",
                substring = true,
            )
            .assertIsDisplayed()
        compose.onNode(hasClickAction() and hasText("Delete")).performClick()
        compose.waitForIdle()

        assertEquals(emptyList<Any>(), runBlocking { graph.ownStations.stations.first() })
        compose.onNodeWithText("Harbour Jazz deleted", substring = true).assertIsDisplayed()
    }

    @Test
    fun cancelKeepsTheStation() {
        add("Harbour Jazz", "https://jazz.example/live")
        show()

        compose.onNodeWithContentDescription("More options for Harbour Jazz").performClick()
        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithText("Cancel").performClick()

        assertEquals(1, runBlocking { graph.ownStations.stations.first() }.size)
    }

    @Test
    fun aStationInThePlayerIsNotDeleted() {
        val id = add("Harbour Jazz", "https://jazz.example/live")
        graph.ownStations.inUse = id
        show()

        compose.onNodeWithContentDescription("More options for Harbour Jazz").performClick()
        compose.onNodeWithText("Delete").performClick()
        compose.onNode(hasClickAction() and hasText("Delete")).performClick()
        compose.waitForIdle()

        assertEquals(1, runBlocking { graph.ownStations.stations.first() }.size)
        compose
            .onNodeWithText("This station is in the player. Play another station, then delete it.")
            .assertIsDisplayed()
    }

    // The Icecast directory.

    @Test
    fun theIcecastDirectoryIsOffWithItsDescriptionAndNothingUnderIt() {
        show()

        compose
            .onNode(hasText("Icecast directory") and hasText(ICECAST_DETAIL))
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.ToggleableState,
                    ToggleableState.Off,
                ),
            )
        compose.onNodeWithText("Update the list").assertDoesNotExist()
        compose.onNodeWithText("Last updated").assertDoesNotExist()
        compose.onNode(update).assertDoesNotExist()
    }

    /**
     * Switched on: Update the list at its default, Every 2 weeks, Only on Wi-Fi off by default, and
     * Last updated with its Update button; nothing announced.
     */
    @Test
    fun switchedOnItShowsItsSettingsAndWhenTheListWasUpdated() {
        show()

        compose.onNode(hasText("Icecast directory") and hasClickAction()).performClick()
        compose.waitForIdle()

        assertTrue(graph.settings.settings.value.icecastDirectory)
        compose.onNode(hasText("Update the list") and hasText("Every 2 weeks")).assertIsDisplayed()
        compose
            .onNode(hasText("Only on Wi-Fi"))
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.ToggleableState,
                    ToggleableState.Off,
                ),
            )
        compose.onNode(hasText("Last updated") and hasText("Not yet")).assertIsDisplayed()
        compose.onNode(update).assertIsDisplayed().assertIsEnabled()
        compose
            .onNodeWithTag(ICECAST_ANNOUNCEMENT_TAG)
            .assert(isPoliteLiveRegion)
            .assert(saysNothing)
        compose.assertAccessible()
    }

    @Test
    fun updateTheListOffersTheIntervalsAndAppliesTheOneChosen() {
        graph.settings.settings.value = Settings(icecastDirectory = true)
        show()

        compose.onNode(hasText("Update the list") and hasClickAction()).performClick()
        compose.onAllNodesWithText("Update the list").filterToOne(isHeading()).assertIsDisplayed()
        compose.onNode(hasText("Every 2 weeks") and isSelectable()).assertIsSelected()
        compose.assertAccessible()
        compose.onNodeWithText("Every month").performClick()
        compose.waitForIdle()

        assertEquals(IcecastUpdate.EveryMonth, graph.settings.settings.value.icecastUpdate)
        compose.onNodeWithText("Every 2 weeks").assertDoesNotExist()
        compose.onNode(hasText("Update the list") and hasText("Every month")).assertIsDisplayed()
    }

    @Test
    fun updateDownloadsTheListAndSaysSo() {
        graph.settings.settings.value = Settings(icecastDirectory = true)
        show()

        compose.onNode(update).performClick()
        compose.waitForIdle()

        assertEquals(1, graph.icecast.updatesNow)
        compose.onNodeWithText("List updated").assertIsDisplayed()
        compose.onNode(hasText("Last updated") and hasText("Today, 18:30")).assertIsDisplayed()
    }

    /** Once the list is stored, Update goes, and the row reads its time alone. */
    @Test
    fun updateGoesOnceTheListIsStored() {
        graph.settings.settings.value = Settings(icecastDirectory = true)
        show()

        compose.onNode(update).performClick()
        compose.waitForIdle()

        compose.onNode(update).assertDoesNotExist()
        compose.onNodeWithText("Update").assertDoesNotExist()
        compose
            .onNode(hasText("Last updated") and hasText("Today, 18:30"))
            .assertIsDisplayed()
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
        compose.assertAccessible()
    }

    /** The app's own update, while the page shows, takes Update away once it stores the list. */
    @Test
    fun updateGoesOnceTheAppsUpdateStoresTheList() {
        graph.settings.settings.value = Settings(icecastDirectory = true)
        show()

        graph.icecast.status.value = IcecastStatus(updating = true)
        compose.waitForIdle()
        compose.onNode(update).assertIsNotEnabled()
        graph.icecast.status.value = IcecastStatus(updatedAt = SampleData.NOW)
        compose.waitForIdle()

        compose.onNode(update).assertDoesNotExist()
        compose.onNode(hasText("Last updated") and hasText("Today, 18:30")).assertIsDisplayed()
    }

    @Test
    fun anUpdateThatFailsSaysSo() {
        graph.settings.settings.value = Settings(icecastDirectory = true)
        graph.icecast.updates = false
        show()

        compose.onNode(update).performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Could not update the list. Please try again.").assertIsDisplayed()
        compose.onNode(update).assertIsEnabled()
    }

    /**
     * From the tap, the button shows the progress indicator in place of its word and cannot be
     * pressed again, still called Update and read as unavailable; the row says the update is under
     * way. It ends with the message, and the button, the list stored, gone.
     */
    @Test
    fun whileTheUsersUpdateRunsTheButtonShowsProgressAndCannotBePressed() {
        graph.settings.settings.value = Settings(icecastDirectory = true)
        val held = CompletableDeferred<Unit>()
        graph.icecast.held = held
        show()

        compose.onNode(update).performClick()
        compose.waitForIdle()

        compose.onNode(update).assertIsNotEnabled().performClick()
        compose.onNodeWithTag(ICECAST_SPINNER_TAG, useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Update").assertDoesNotExist()
        compose.onNode(hasText("Last updated") and hasText("Updating")).assertIsDisplayed()
        compose.assertAccessible()
        assertEquals(1, graph.icecast.updatesNow)

        held.complete(Unit)
        compose.waitForIdle()
        compose.onNodeWithText("List updated").assertIsDisplayed()
        compose.onNode(update).assertDoesNotExist()
        compose.onNodeWithTag(ICECAST_SPINNER_TAG, useUnmergedTree = true).assertDoesNotExist()
    }

    /** An update the app started shows as the user's does, and the button cannot be pressed. */
    @Test
    fun whileAnUpdateRunsTheButtonCannotBePressed() {
        graph.settings.settings.value = Settings(icecastDirectory = true)
        graph.icecast.status.value = IcecastStatus(updating = true)
        show()

        compose.onNode(hasText("Last updated") and hasText("Updating")).assertIsDisplayed()
        compose.onNode(update).assertIsNotEnabled().performClick()

        assertEquals(0, graph.icecast.updatesNow)
    }

    /**
     * At 200%, the Icecast directory's rows are accessible, an update running or not, and with
     * Update gone.
     */
    @Test
    @Config(fontScale = 2f)
    fun theIcecastRowsAreAccessibleAtTwiceTheTextSize() {
        graph.settings.settings.value = Settings(icecastDirectory = true)
        show()
        compose.onNode(update).performScrollTo()
        compose.assertAccessible()

        graph.icecast.status.value = IcecastStatus(updating = true)
        compose.waitForIdle()
        compose.onNode(update).performScrollTo()
        compose.assertAccessible()

        graph.icecast.status.value = IcecastStatus(updatedAt = SampleData.NOW)
        compose.waitForIdle()
        compose.onNode(hasText("Last updated")).performScrollTo()
        compose.assertAccessible()
    }

    /**
     * Screen readers hear the update start once, as it starts, without the focus moving: the
     * announcement is a polite live region, there before, which keeps its words while the update
     * runs and has none once it ends.
     */
    @Test
    fun anUpdateStartingIsAnnouncedOnce() {
        graph.settings.settings.value = Settings(icecastDirectory = true)
        show()
        val announcement = compose.onNodeWithTag(ICECAST_ANNOUNCEMENT_TAG)
        announcement.assert(isPoliteLiveRegion).assert(saysNothing)

        graph.icecast.status.value = IcecastStatus(updating = true)
        compose.waitForIdle()
        announcement
            .assertContentDescriptionEquals("Updating the Icecast directory's list")
            .assert(isPoliteLiveRegion)
            .assertIsDisplayed()

        graph.icecast.status.value = IcecastStatus(updatedAt = SampleData.NOW)
        compose.waitForIdle()
        announcement.assert(saysNothing)
    }

    private companion object {
        const val PLAY_REPORTS_DETAIL =
            "Tells Radio Browser which of its stations you played, so that they count towards " +
                "its lists of popular stations. Sent together at most once a day, without the " +
                "times you listened."

        const val ICECAST_DETAIL =
            "Adds streams from the Icecast directory to your search results. Its list, around " +
                "10MB, is downloaded from time to time while you use the app. Streams you play or " +
                "add to your favourites are kept on this device."

        /** The Update button, by its name, which it keeps while an update runs. */
        val update = hasContentDescription("Update") and hasClickAction()

        val isPoliteLiveRegion =
            SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        val saysNothing = SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription)
    }
}

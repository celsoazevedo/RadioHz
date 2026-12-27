package com.celsoazevedo.radiohz.ui.player

import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.playback.PlayerProgress
import com.celsoazevedo.radiohz.playback.PlayerState
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.recreate
import com.celsoazevedo.radiohz.testing.useKeyboard
import com.celsoazevedo.radiohz.ui.FrameTags
import com.celsoazevedo.radiohz.ui.RadioHzApp
import com.celsoazevedo.radiohz.ui.navigation.Destination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Now playing as a page, left and come back to in the whole frame: after Android ends the process
 * in the background, which keeps only the saved state; after the activity is recreated, as on
 * rotation, which keeps the view models too; and after the window changes between the page and the
 * pane (docs/features/player.md and docs/features/frame-and-navigation.md, window sizes).
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class NowPlayingComingBackTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph()

    /**
     * The activity's content, as MainActivity sets it. One lambda for the first activity and the
     * recreated one: Compose keys saved state by the place in the composition, which starts with
     * the content lambda's own key, so content from another lambda would find nothing saved.
     */
    private val content: @Composable () -> Unit = { RadioHzApp(graph) }

    /** Shows the whole app with the player in [state], set as MainActivity sets it. */
    private fun showApp(
        state: PlayerState = SampleData.playing,
        progress: PlayerProgress = PlayerProgress(),
    ) {
        graph.player.state.value = state
        graph.player.progress.value = progress
        compose.runOnUiThread { compose.activity.setContent(content = content) }
        compose.waitForIdle()
    }

    /** Shows the app through a [StateRestorationTester], for a restore as after process death. */
    private fun showRestorable(state: PlayerState = SampleData.playing): StateRestorationTester {
        graph.player.state.value = state
        val tester = StateRestorationTester(compose)
        tester.setContent { RadioHzApp(graph) }
        compose.waitForIdle()
        return tester
    }

    private fun openPlayer() {
        compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()
        compose.waitForIdle()
        assertOpen()
    }

    /** Recreates the activity, as on rotation; with [qualifiers], in a new configuration. */
    private fun recreate(qualifiers: String? = null) = compose.recreate(content, qualifiers)

    private fun page() = compose.onNodeWithTag(NOW_PLAYING_TAG)

    private fun inPlayer(matcher: SemanticsMatcher) =
        compose.onNode(matcher and hasAnyAncestor(hasTestTag(NOW_PLAYING_TAG)))

    private fun label(text: String) = inPlayer(hasContentDescription(text))

    private fun text(text: String) = inPlayer(hasText(text))

    /** The top of Now playing in the window, in pixels, or null unless it shows once. */
    private fun top(): Float? =
        compose
            .onAllNodesWithTag(NOW_PLAYING_TAG)
            .fetchSemanticsNodes()
            .singleOrNull()
            ?.positionInRoot
            ?.y

    /** Now playing open as a page, in its place, with its close button: not the pane. */
    private fun assertOpen() {
        page().assertIsDisplayed()
        assertEquals("Now playing in its place", 0f, top())
        label("Close player").assertIsDisplayed()
        compose.onNodeWithTag(FrameTags.PANE).assertDoesNotExist()
        compose.onNodeWithTag(FrameTags.MINI_PLAYER).assertDoesNotExist()
    }

    /** The page underneath, Stations, with the mini player when something is loaded. */
    private fun assertClosed(miniPlayer: Boolean = true) {
        page().assertDoesNotExist()
        compose.onNodeWithTag(Destination.Stations.toString()).assertIsDisplayed()
        if (miniPlayer) compose.onNodeWithTag(FrameTags.MINI_PLAYER).assertIsDisplayed()
        else compose.onNodeWithTag(FrameTags.MINI_PLAYER).assertDoesNotExist()
    }

    private fun openPlayerMenu() {
        label("More options for Now playing").performClick()
        compose.waitForIdle()
        assertPlayerMenuOpen()
    }

    private fun assertPlayerMenuOpen() {
        compose.onNodeWithText("Station details").assertIsDisplayed()
        compose.onNodeWithText("Settings").assertIsDisplayed()
    }

    /**
     * The tile of 1 hour 30 minutes, found by what it reads, since what it shows takes a wider or
     * narrower form as the window's width changes.
     */
    private fun hourAndAHalf() = hasContentDescription("1\u00A0hour, 30\u00A0minutes")

    /** Opens the sleep timer's sheet and chooses a length in it, which must come back with it. */
    private fun openSleepTimerSheet() {
        label("Sleep timer").performClick()
        compose.waitForIdle()
        compose.onNode(hourAndAHalf()).performClick()
        compose.waitForIdle()
        assertSleepTimerSheetOpen()
    }

    /** The sheet is open, with the length chosen in it. */
    private fun assertSleepTimerSheetOpen() {
        compose.onNode(isDialog()).assertExists()
        compose.onNode(hourAndAHalf() and isSelected()).assertExists()
        // "30 mins" in British English, "30 min" in American, the tablet's (its qualifiers name no
        // locale): the shorter is part of both.
        compose.onNode(hasText("in 1\u00A0hr, 30\u00A0min", substring = true)).assertExists()
    }

    // After Android ends the process

    @Test
    fun afterTheProcessEndsThePageComesBackOpenWithWhatIsLoaded() {
        val tester = showRestorable()
        openPlayer()

        tester.emulateSavedInstanceStateRestore()

        assertOpen()
        text("Harbour Jazz").assertIsDisplayed()
        label("Pause").assertIsDisplayed()
        label("Close player").performClick()
        compose.waitForIdle()
        assertClosed()
    }

    /**
     * The real player comes back with nothing loaded: the page shows its empty state under its
     * close button (docs/features/player.md, states), and closing it leaves no mini player.
     */
    @Test
    fun afterTheProcessEndsThePageComesBackOpenWithNothingLoadedAndCloses() {
        val tester = showRestorable()
        openPlayer()

        graph.player.state.value = PlayerState()
        tester.emulateSavedInstanceStateRestore()

        assertOpen()
        text("Nothing is playing").assertIsDisplayed()
        text("Choose a station to start listening.").assertIsDisplayed()
        label("Close player").performClick()
        compose.waitForIdle()
        assertClosed(miniPlayer = false)
    }

    @Test
    fun afterTheProcessEndsThePlayerMenuIsStillOpen() {
        val tester = showRestorable()
        openPlayer()
        openPlayerMenu()

        tester.emulateSavedInstanceStateRestore()

        assertOpen()
        assertPlayerMenuOpen()
    }

    @Test
    fun afterTheProcessEndsTheSleepTimerSheetIsStillOpen() {
        val tester = showRestorable()
        openPlayer()
        openSleepTimerSheet()

        tester.emulateSavedInstanceStateRestore()

        assertOpen()
        assertSleepTimerSheetOpen()
    }

    // Recreated, as on rotation: each state, with the window kept and turned sideways

    /** Opens the page in [state], checks [shows], recreates the activity and checks again. */
    private fun recreatedItShowsTheSame(
        state: PlayerState,
        progress: PlayerProgress = PlayerProgress(),
        qualifiers: String? = null,
        shows: () -> Unit,
    ) {
        showApp(state, progress)
        openPlayer()
        shows()

        recreate(qualifiers)

        assertOpen()
        if (qualifiers == SIDEWAYS) assertSideways()
        shows()
    }

    /** The window is a phone held sideways: the rail in place of the bottom bar. */
    private fun assertSideways() {
        compose.onNodeWithTag(FrameTags.RAIL).assertIsDisplayed()
        compose.onNodeWithTag(FrameTags.BOTTOM_BAR).assertDoesNotExist()
    }

    private fun showsPlaying() {
        text("Harbour Jazz").assertIsDisplayed()
        text("Low Tide").assertIsDisplayed()
        label("Pause").assertIsDisplayed()
        label("Record").assertIsDisplayed()
    }

    private fun showsConnecting() {
        text("Meadow Talk").assertIsDisplayed()
        text("Connecting").assertIsDisplayed()
    }

    private fun showsError() {
        text("Could not play this station").assertIsDisplayed()
        label("Retry Harbour Jazz").assertIsDisplayed()
    }

    private fun showsWaiting() {
        text("Waiting for network").assertIsDisplayed()
        label("Pause").assertIsDisplayed()
    }

    private fun showsRecording() {
        label("Stop recording").assertIsDisplayed()
        text("Recording · 12:48 · 12MB").assertIsDisplayed()
    }

    private fun showsSavedRecording() {
        text("راديو المدينة").assertIsDisplayed()
        inPlayer(hasText("Saved recording", substring = true)).assertIsDisplayed()
        label("Record").assertDoesNotExist()
    }

    @Test
    fun recreatedWhilePlaying() = recreatedItShowsTheSame(SampleData.playing) { showsPlaying() }

    @Test
    fun recreatedWhileConnecting() =
        recreatedItShowsTheSame(SampleData.connecting) { showsConnecting() }

    @Test
    fun recreatedAfterAnError() =
        recreatedItShowsTheSame(SampleData.playing.copy(status = PlayerStatus.Error)) {
            showsError()
        }

    @Test
    fun recreatedWhileWaitingForTheNetwork() =
        recreatedItShowsTheSame(SampleData.playing.copy(status = PlayerStatus.WaitingForNetwork)) {
            showsWaiting()
        }

    @Test
    fun recreatedWhileRecording() =
        recreatedItShowsTheSame(SampleData.recording, SampleData.recordingProgress) {
            showsRecording()
        }

    @Test
    fun recreatedWithASavedRecording() =
        recreatedItShowsTheSame(SampleData.playingRecording) { showsSavedRecording() }

    @Test
    fun recreatedWithNothingLoaded() {
        showApp()
        openPlayer()
        graph.player.state.value = PlayerState()
        compose.waitForIdle()
        text("Nothing is playing").assertIsDisplayed()

        recreate()

        assertOpen()
        text("Nothing is playing").assertIsDisplayed()
        label("Close player").performClick()
        compose.waitForIdle()
        assertClosed(miniPlayer = false)
    }

    @Test
    fun rotatedWhilePlaying() =
        recreatedItShowsTheSame(SampleData.playing, qualifiers = SIDEWAYS) { showsPlaying() }

    @Test
    fun rotatedWhileConnecting() =
        recreatedItShowsTheSame(SampleData.connecting, qualifiers = SIDEWAYS) { showsConnecting() }

    @Test
    fun rotatedAfterAnError() =
        recreatedItShowsTheSame(
            SampleData.playing.copy(status = PlayerStatus.Error),
            qualifiers = SIDEWAYS,
        ) {
            showsError()
        }

    @Test
    fun rotatedWhileWaitingForTheNetwork() =
        recreatedItShowsTheSame(
            SampleData.playing.copy(status = PlayerStatus.WaitingForNetwork),
            qualifiers = SIDEWAYS,
        ) {
            showsWaiting()
        }

    @Test
    fun rotatedWhileRecording() =
        recreatedItShowsTheSame(
            SampleData.recording,
            SampleData.recordingProgress,
            qualifiers = SIDEWAYS,
        ) {
            showsRecording()
        }

    @Test
    fun rotatedWithASavedRecording() =
        recreatedItShowsTheSame(SampleData.playingRecording, qualifiers = SIDEWAYS) {
            showsSavedRecording()
        }

    @Test
    fun rotatedWithNothingLoaded() {
        showApp()
        openPlayer()
        graph.player.state.value = PlayerState()
        compose.waitForIdle()

        recreate(SIDEWAYS)

        assertOpen()
        assertSideways()
        text("Nothing is playing").assertIsDisplayed()
        label("Close player").performClick()
        compose.waitForIdle()
        assertClosed(miniPlayer = false)
    }

    // Open menus, recreated and rotated

    @Test
    fun recreatedThePlayerMenuIsStillOpen() {
        showApp()
        openPlayer()
        openPlayerMenu()

        recreate()

        assertOpen()
        assertPlayerMenuOpen()
    }

    /**
     * Turned sideways, the page changes from one column to two, which draw the three-dot button in
     * different places: the page keeps the menu's open state above its layouts.
     */
    @Test
    fun rotatedThePlayerMenuIsStillOpen() {
        showApp()
        openPlayer()
        openPlayerMenu()

        recreate(SIDEWAYS)

        assertOpen()
        assertSideways()
        assertPlayerMenuOpen()
    }

    @Test
    fun recreatedTheSleepTimerSheetIsStillOpen() {
        showApp()
        openPlayer()
        openSleepTimerSheet()

        recreate()

        assertOpen()
        assertSleepTimerSheetOpen()
    }

    /** At a time, and the time chosen, stay through a rotation. */
    @Test
    fun rotatedTheSleepTimersTimeIsKept() {
        showApp()
        openPlayer()
        label("Sleep timer").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("At a time").performClick()
        compose
            .onNode(hasSetTextAction() and hasContentDescription("for hour"))
            .performTextReplacement("01")
        compose
            .onNode(hasSetTextAction() and hasContentDescription("for minutes"))
            .performTextReplacement("30")
        compose.waitForIdle()

        recreate(SIDEWAYS)

        compose.onNode(hasText("At a time") and isSelected()).assertExists()
        compose.onNode(hasText("Stops at 01:30", substring = true)).assertExists()
    }

    /** Custom's window, and what is typed in it, stay through a rotation. */
    @Test
    fun rotatedTheSleepTimersCustomWindowIsKept() {
        showApp()
        openPlayer()
        label("Sleep timer").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Custom length").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("77")
        compose.waitForIdle()

        recreate(SIDEWAYS)

        compose.onNodeWithText("From 1 to 720 minutes").assertExists()
        compose.onNode(hasSetTextAction()).assert(hasText("77"))
    }

    @Test
    fun rotatedTheSleepTimerSheetIsStillOpen() {
        showApp()
        openPlayer()
        openSleepTimerSheet()

        recreate(SIDEWAYS)

        assertOpen()
        assertSideways()
        assertSleepTimerSheetOpen()
    }

    /**
     * A tablet turned from upright to sideways, both medium or expanded and not short: the page
     * keeps its one-column layout, so the menus keep their place in it.
     */
    @Test
    @Config(qualifiers = "w700dp-h1000dp-xhdpi")
    fun rotatedOnATabletThePlayerMenuIsStillOpen() {
        showApp()
        openPlayer()
        openPlayerMenu()

        recreate(TABLET_SIDEWAYS)

        assertOpen()
        assertPlayerMenuOpen()
    }

    @Test
    @Config(qualifiers = "w700dp-h1000dp-xhdpi")
    fun rotatedOnATabletTheSleepTimerSheetIsStillOpen() {
        showApp()
        openPlayer()
        openSleepTimerSheet()

        recreate(TABLET_SIDEWAYS)

        assertOpen()
        assertSleepTimerSheetOpen()
    }

    // The window resized between the page and the pane

    /** The pane shows the player, and the page underneath is Stations: the page has closed. */
    private fun assertInThePane() {
        compose.onNodeWithTag(FrameTags.PANE).assertIsDisplayed()
        compose.onAllNodesWithTag(NOW_PLAYING_TAG).assertCountEquals(1)
        compose
            .onNode(hasTestTag(NOW_PLAYING_TAG) and hasAnyAncestor(hasTestTag(FrameTags.PANE)))
            .assertIsDisplayed()
        compose.onNodeWithTag(Destination.Stations.toString()).assertIsDisplayed()
        label("Close player").assertDoesNotExist()
        compose.onNodeWithTag(FrameTags.MINI_PLAYER).assertDoesNotExist()
    }

    @Test
    fun widenedToThePaneThePageClosesAndThePaneShowsThePlayer() {
        showApp()
        openPlayer()

        recreate(LARGE)

        assertInThePane()
        text("Harbour Jazz").assertIsDisplayed()
        // The page is no longer on the back stack: Back leaves Stations, not a hidden page.
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertTrue("Back leaves the app", compose.activity.isFinishing)
    }

    /**
     * Nothing is left open in the pane: no menu's window and no dialog, and its three-dot button
     * offers to open its menu. Nothing has the focus, and a key gives it to a control on screen.
     * Then the menu opens with a tap.
     */
    private fun assertNothingLeftOpenInThePane() {
        compose.onAllNodes(isPopup()).assertCountEquals(0)
        compose.onAllNodes(isDialog()).assertCountEquals(0)
        label("More options for Now playing")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsActions.Expand))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.Collapse))
        compose.onAllNodes(isFocused()).assertCountEquals(0)
        compose.useKeyboard()
        compose.onRoot().performKeyInput { pressKey(Key.Tab) }
        compose.waitForIdle()
        compose.onNode(isFocused()).assertIsDisplayed()
        openPlayerMenu()
    }

    /**
     * The page's menu, open when the window gains the pane, closes with the page: the pane draws a
     * player of its own, with its menus closed (docs/features/player.md, window sizes).
     */
    @Test
    fun widenedToThePaneThePlayerMenuClosesWithThePage() {
        showApp()
        openPlayer()
        openPlayerMenu()

        recreate(LARGE)

        assertInThePane()
        compose.onNodeWithText("Station details").assertDoesNotExist()
        assertNothingLeftOpenInThePane()
    }

    @Test
    fun widenedToThePaneTheSleepTimerSheetClosesWithThePage() {
        showApp()
        openPlayer()
        openSleepTimerSheet()

        recreate(LARGE)

        assertInThePane()
        compose.onNode(hourAndAHalf()).assertDoesNotExist()
        assertNothingLeftOpenInThePane()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun narrowedFromThePaneNoPageOpensAndTheMiniPlayerShows() {
        showApp()
        assertInThePane()

        recreate(COMPACT)

        assertClosed()
    }

    @Test
    fun widenedToThePaneAndBackNoPageOpens() {
        showApp()
        openPlayer()
        recreate(LARGE)
        assertInThePane()

        recreate(COMPACT)

        assertClosed()
    }

    // A gesture in progress when the activity is recreated

    @Test
    fun recreatedDuringASwipeThePageIsBackInItsPlace() {
        showApp()
        openPlayer()
        page().performTouchInput {
            down(Offset(centerX, height / 3f))
            repeat(12) { moveBy(Offset(0f, 20f), delayMillis = 16) }
        }
        compose.waitForIdle()
        val moved = top()!!
        assertTrue("the swipe moved it: $moved", moved > 100f)

        recreate()

        assertOpen()
        text("Harbour Jazz").assertIsDisplayed()
        label("Close player").performClick()
        compose.waitForIdle()
        assertClosed()
    }

    @Test
    fun recreatedDuringTheBackGestureThePageIsBackInItsPlace() {
        showApp()
        openPlayer()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            val dispatcher = compose.activity.onBackPressedDispatcher
            dispatcher.dispatchOnBackStarted(
                BackEventCompat(0f, 400f, 0f, BackEventCompat.EDGE_LEFT),
            )
            dispatcher.dispatchOnBackProgressed(
                BackEventCompat(100f, 400f, 0.5f, BackEventCompat.EDGE_LEFT),
            )
        }
        repeat(12) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }
        val moved = top()!!
        assertTrue("the gesture moved it: $moved", moved > 100f)

        recreate()

        assertOpen()
        text("Harbour Jazz").assertIsDisplayed()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertClosed()
    }

    private companion object {
        /** A phone held sideways: short, so the page in two columns and never the pane. */
        const val SIDEWAYS = "+w891dp-h411dp-land"

        /** A small tablet held sideways: expanded, not short, not large, so still the page. */
        const val TABLET_SIDEWAYS = "+w1000dp-h700dp-land"

        /** A tablet held sideways: the pane. */
        const val LARGE = "+w1280dp-h800dp-land"

        /** A phone held upright. */
        const val COMPACT = "+w411dp-h891dp-port"
    }
}

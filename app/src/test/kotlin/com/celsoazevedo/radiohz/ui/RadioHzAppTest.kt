package com.celsoazevedo.radiohz.ui

import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.WindowSize
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.AppGraph
import com.celsoazevedo.radiohz.data.SettingsRepository
import com.celsoazevedo.radiohz.data.db.Kept
import com.celsoazevedo.radiohz.data.db.Rescued
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.Theme
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer
import com.celsoazevedo.radiohz.playback.PlayerMessage
import com.celsoazevedo.radiohz.playback.PlayerState
import com.celsoazevedo.radiohz.testing.PHONE_SYSTEM_BARS
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.isScrolledToTheTop
import com.celsoazevedo.radiohz.testing.setContentUnder
import com.celsoazevedo.radiohz.ui.favourites.manyFavourites
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.theme.ContrastLevel
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import com.celsoazevedo.radiohz.ui.theme.themeColorScheme
import java.io.IOException
import kotlin.math.abs
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The frame (docs/features/frame-and-navigation.md): its layout in each window size, with nothing
 * playing and with something playing; the tabs, the mini player, the app menu and Exit, Back, the
 * player's messages, the database reset and the theme from the settings.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class RadioHzAppTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    /** History's sessions are a paged list ([UiDispatcherReset]). */
    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph()

    private fun show() = compose.setContent { RadioHzApp(graph) }

    private fun showPlaying() {
        graph.player.state.value = SampleData.recording
        graph.player.progress.value = SampleData.recordingProgress
        show()
    }

    private fun tab(name: String) = compose.onNode(hasText(name) and hasAnyAncestor(navigation()))

    private fun navigation() = hasTestTag(FrameTags.BOTTOM_BAR) or hasTestTag(FrameTags.RAIL)

    private fun assertParts(bar: Boolean, rail: Boolean, miniPlayer: Boolean, pane: Boolean) {
        listOf(
                FrameTags.BOTTOM_BAR to bar,
                FrameTags.RAIL to rail,
                FrameTags.MINI_PLAYER to miniPlayer,
                FrameTags.PANE to pane,
            )
            .forEach { (tag, shown) ->
                compose.onAllNodesWithTag(tag).assertCountEquals(if (shown) 1 else 0)
            }
    }

    @Test
    fun compactWithNothingPlayingHasTheBottomBarOnly() {
        show()

        assertParts(bar = true, rail = false, miniPlayer = false, pane = false)
        compose.onNodeWithTag(Destination.Stations.toString()).assertIsDisplayed()
        tab("Stations").assertIsSelected()
        compose.assertAccessible()
    }

    @Test
    fun compactWhilePlayingShowsTheMiniPlayerAboveTheBottomBar() {
        showPlaying()

        assertParts(bar = true, rail = false, miniPlayer = true, pane = false)
        val mini = compose.onNodeWithTag(FrameTags.MINI_PLAYER).fetchSemanticsNode().boundsInRoot
        val bar = compose.onNodeWithTag(FrameTags.BOTTOM_BAR).fetchSemanticsNode().boundsInRoot
        assertTrue("$mini above $bar", mini.bottom <= bar.top)
        compose.onNodeWithText("Blue Pier Quartet · Low Tide").assertIsDisplayed()
        compose.onNodeWithContentDescription("Recording · 12:48").assertIsDisplayed()
        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "w700dp-h1000dp-xhdpi")
    fun mediumHasTheRailAndTheMiniPlayerAlongTheContent() {
        showPlaying()

        assertParts(bar = false, rail = true, miniPlayer = true, pane = false)
        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "w700dp-h1000dp-xhdpi")
    fun mediumWithNothingPlayingHasTheRailOnly() {
        show()

        assertParts(bar = false, rail = true, miniPlayer = false, pane = false)
        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "w1200dp-h800dp-xhdpi")
    fun largeHasTheRailAndThePaneAndNoMiniPlayer() {
        showPlaying()

        assertParts(bar = false, rail = true, miniPlayer = false, pane = true)
    }

    @Test
    @Config(qualifiers = "w1200dp-h800dp-xhdpi")
    fun largeWithNothingPlayingStillHasThePane() {
        show()

        assertParts(bar = false, rail = true, miniPlayer = false, pane = true)
    }

    /** Expanded but narrower than large: too narrow for the pane beside the pages. */
    @Test
    @Config(qualifiers = "w1199dp-h800dp-xhdpi")
    fun expandedNarrowerThanLargeHasTheRailAndTheMiniPlayerAndNoPane() {
        showPlaying()

        assertParts(bar = false, rail = true, miniPlayer = true, pane = false)
        compose.assertAccessible()
    }

    /** A foldable open: expanded and tall, but too narrow for the pane. */
    @Test
    @Config(qualifiers = "w840dp-h900dp-xhdpi")
    fun onAFoldableOpenTheMiniPlayerOpensNowPlayingAsAPageBesideTheRail() {
        showPlaying()

        compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()

        compose.onNodeWithTag(Destination.NowPlaying.toString()).assertIsDisplayed()
        assertParts(bar = false, rail = true, miniPlayer = false, pane = false)
        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "w840dp-h900dp-xhdpi", fontScale = 2f)
    fun nowPlayingOnAFoldableOpenIsAccessibleAtLargeText() {
        showPlaying()

        compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()

        compose.onNodeWithTag(Destination.NowPlaying.toString()).assertIsDisplayed()
        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "w800dp-h400dp-xhdpi")
    fun shortWindowsHaveTheRail() {
        showPlaying()

        assertParts(bar = false, rail = true, miniPlayer = true, pane = false)
    }

    @Test
    @Config(qualifiers = "w915dp-h412dp-xhdpi")
    fun aPhoneHeldSidewaysHasTheRailAndTheMiniPlayerAndNoPaneThoughItIsExpanded() {
        showPlaying()

        assertParts(bar = false, rail = true, miniPlayer = true, pane = false)
        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "w915dp-h412dp-xhdpi")
    fun onAPhoneHeldSidewaysTheMiniPlayerOpensNowPlayingAsAPageBesideTheRail() {
        showPlaying()

        compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()

        compose.onNodeWithTag(Destination.NowPlaying.toString()).assertIsDisplayed()
        assertParts(bar = false, rail = true, miniPlayer = false, pane = false)
        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-xhdpi", fontScale = 2f)
    fun nowPlayingOnAPhoneHeldSidewaysIsAccessibleAtLargeText() {
        showPlaying()

        compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()

        compose.onNodeWithTag(Destination.NowPlaying.toString()).assertIsDisplayed()
        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "w400dp-h300dp-xhdpi")
    fun shortCompactWindowsHaveTheRailToo() {
        show()

        assertParts(bar = false, rail = true, miniPlayer = false, pane = false)
    }

    @Test
    @Config(fontScale = 2f)
    fun isAccessibleAtLargeText() {
        showPlaying()

        compose.assertAccessible()
    }

    @Test
    fun theMiniPlayerOpensNowPlayingWithTheTabItWasOpenedFromSelected() {
        showPlaying()
        tab("Favourites").performClick()
        compose.onNodeWithTag(Destination.Favourites.toString()).assertIsDisplayed()

        compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()

        compose.onNodeWithTag(Destination.NowPlaying.toString()).assertIsDisplayed()
        assertParts(bar = true, rail = false, miniPlayer = false, pane = false)
        tab("Favourites").assertIsSelected()
        tab("Stations").assertIsNotSelected()
    }

    /** Pause, here while recording, never asks (docs/playback.md, ending a recording). */
    @Test
    fun playOrPauseInTheMiniPlayer() {
        showPlaying()

        compose.onNodeWithContentDescription("Pause").performClick()

        compose.onNode(isDialog()).assertDoesNotExist()
        assertEquals(listOf(FakeRadioPlayer.Command.Pause), graph.player.commands)
    }

    @Test
    fun backFromAnotherTabReturnsToStations() {
        show()
        tab("History").performClick()
        compose.onNodeWithTag(Destination.History().toString()).assertIsDisplayed()

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

        compose.onNodeWithTag(Destination.Stations.toString()).assertIsDisplayed()
        tab("Stations").assertIsSelected()
    }

    /**
     * Favourites' Find stations, in its empty state, opens Stations as its tab does: Stations alone
     * on the back stack, its tab selected, so Back leaves the app, as it does after choosing the
     * Stations tab.
     */
    @Test
    fun findStationsInFavouritesOpensStationsAsItsTabDoes() {
        graph.favourites.put(emptyList())
        show()
        tab("Favourites").performClick()

        compose.onNode(hasText("Find stations") and hasClickAction()).performClick()

        compose.onNodeWithTag(Destination.Stations.toString()).assertIsDisplayed()
        compose.onNodeWithTag(Destination.Favourites.toString()).assertDoesNotExist()
        tab("Stations").assertIsSelected()
        tab("Favourites").assertIsNotSelected()
        assertFalse("The tap left the app", compose.activity.isFinishing)

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

        assertTrue("Back did not leave the app from Stations", compose.activity.isFinishing)
    }

    @Test
    fun backInFavouritesReorderModeEndsItAndASecondBackGoesBack() {
        graph.favourites.put(SampleData.favourites)
        show()
        tab("Favourites").performClick()
        compose
            .onNode(hasClickAction() and hasText(SampleData.harbourJazz.name))
            .performTouchInput { longClick() }
        compose.onNodeWithText("Reorder").performClick()
        compose.onNodeWithText("Done").assertIsDisplayed()

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

        compose.onNodeWithText("Done").assertDoesNotExist()
        compose.onNodeWithTag(Destination.Favourites.toString()).assertIsDisplayed()
        tab("Favourites").assertIsSelected()

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

        compose.onNodeWithTag(Destination.Stations.toString()).assertIsDisplayed()
    }

    /**
     * Once a page is opened over Favourites in reorder mode, Back is that page's at once: a Back in
     * the same frame as the tap, before anything is composed again, goes back from it and leaves
     * reorder mode on (docs/features/frame-and-navigation.md, Back).
     */
    @Test
    fun backInTheSameFrameAsTheTapThatOpensAPageOverReorderModeGoesBackFromIt() {
        graph.favourites.put(SampleData.favourites)
        show()
        tab("Favourites").performClick()
        compose
            .onNode(hasClickAction() and hasText(SampleData.harbourJazz.name))
            .performTouchInput { longClick() }
        compose.onNodeWithText("Reorder").performClick()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Settings").assertIsDisplayed()

        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Settings").performClick()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.mainClock.autoAdvance = true

        assertTrue(
            "Back in the same frame as the tap was reorder mode's, and left Settings open",
            compose.onAllNodesWithTag(Destination.Settings.toString()).fetchSemanticsNodes().none(),
        )
        compose.onNodeWithTag(Destination.Favourites.toString()).assertIsDisplayed()
        compose.onNodeWithText("Done").assertIsDisplayed()
    }

    @Test
    fun theAppMenuOpensItsPagesOnTopOfTheTab() {
        show()
        tab("Favourites").performClick()

        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Settings").performClick()

        compose.onNodeWithTag(Destination.Settings.toString()).assertIsDisplayed()
        tab("Favourites").assertIsSelected()
    }

    @Test
    fun exitWithNothingRecordingExitsAtOnce() {
        graph.player.state.value = SampleData.playing
        show()

        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Exit").performClick()

        compose.onNodeWithText("Stop the recording?").assertDoesNotExist()
        assertEquals(listOf(FakeRadioPlayer.Command.Exit), graph.player.commands)
    }

    @Test
    fun exitWhileRecordingAsksFirst() {
        showPlaying()

        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Exit").performClick()
        compose.onNodeWithText("Stop the recording?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(emptyList<FakeRadioPlayer.Command>(), graph.player.commands)

        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Exit").performClick()
        // The menu has closed; this Exit is the dialog's.
        compose.onNodeWithText("Exit").performClick()
        assertEquals(listOf(FakeRadioPlayer.Command.Exit), graph.player.commands)
    }

    @Test
    fun aPlayerMessageShowsOnceAndIsMarkedShown() {
        show()

        graph.player.send(PlayerMessage.LowSpace)

        compose
            .onNodeWithText(
                "Recording stopped because the device is low on space. The file was kept.",
            )
            .assertIsDisplayed()
        compose.mainClock.advanceTimeBy(15_000)
        compose.waitForIdle()
        assertEquals(emptySet<PlayerMessage>(), graph.player.messages.value)
        compose.onNodeWithText("low on space", substring = true).assertDoesNotExist()
    }

    @Test
    fun aMessageArrivingWhileAnotherShowsComesNextAndTheFirstShowsOnce() {
        show()
        graph.player.send(PlayerMessage.LowSpace)
        compose.onNodeWithText("low on space", substring = true).assertIsDisplayed()

        // The fake, like the real player, removes a message shown on a later dispatch. The first
        // goes after its 6 seconds, and the second then shows for 6 of its own.
        graph.player.send(PlayerMessage.RecordingLost)
        compose.mainClock.advanceTimeBy(8_000)
        compose.waitForIdle()

        compose.onNodeWithText("deleted by another app", substring = true).assertIsDisplayed()
        compose.onNodeWithText("low on space", substring = true).assertDoesNotExist()
        assertEquals(setOf(PlayerMessage.RecordingLost), graph.player.messages.value)
    }

    /** The player's messages that say a station's recordings are converted. */
    private val conversionMessages =
        listOf(
            PlayerMessage.FormatChangesConverted,
            PlayerMessage.ConvertedToOpus,
            PlayerMessage.ConvertedToAac,
            PlayerMessage.ConvertedToFlac,
        )

    /** The action of the message showing, in the snackbar. */
    private fun messageAction(label: String) =
        compose.onNode(hasText(label) and hasClickAction() and hasAnyAncestor(snackbar()))

    private fun snackbar() = SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion)

    /** The messages that a station's recordings are converted offer Settings; others none. */
    @Test
    fun onlyTheConversionMessagesHaveSettingsAsTheirAction() {
        show()
        PlayerMessage.entries.forEach { message ->
            graph.player.send(message)
            compose.waitForIdle()
            val action = messageAction("Settings")
            if (message in conversionMessages) action.assertIsDisplayed()
            else action.assertDoesNotExist()
            compose.mainClock.advanceTimeBy(15_000)
            compose.waitForIdle()
            assertEquals(emptySet<PlayerMessage>(), graph.player.messages.value)
        }
    }

    /**
     * Settings opens Settings › Recording options, over Settings, which Back then shows, and the
     * message is marked shown.
     */
    @Test
    fun aConversionMessagesSettingsOpensRecordingOptionsOverSettings() {
        show()
        tab("Favourites").performClick()

        graph.player.send(PlayerMessage.FormatChangesConverted)
        messageAction("Settings").performClick()
        compose.waitForIdle()

        compose.onNodeWithTag(Destination.RecordingOptions.toString()).assertIsDisplayed()
        compose.onNodeWithText("changes its audio format", substring = true).assertDoesNotExist()
        assertEquals(emptySet<PlayerMessage>(), graph.player.messages.value)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithTag(Destination.Settings.toString()).assertIsDisplayed()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithTag(Destination.Favourites.toString()).assertIsDisplayed()
    }

    /**
     * A conversion message is long, 6 seconds, and has an action, so Android's Time to take action
     * lengthens it by its time for what has controls, not that for what has none.
     */
    @Test
    fun timeToTakeActionLengthensAConversionMessageAsOneWithAnAction() {
        val accessibility = compose.activity.getSystemService(AccessibilityManager::class.java)
        shadowOf(accessibility).setInteractiveUiTimeout(9_000)
        shadowOf(accessibility).setNonInteractiveUiTimeout(8_000)
        show()
        compose.mainClock.autoAdvance = false

        graph.player.send(PlayerMessage.ConvertedToOpus)
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(8_500)
        compose.onNodeWithText("converted to Opus", substring = true).assertIsDisplayed()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()

        compose.onNodeWithText("converted to Opus", substring = true).assertDoesNotExist()
        assertEquals(emptySet<PlayerMessage>(), graph.player.messages.value)
    }

    /** While Recording is off, Recording options is not there, so the message has no action. */
    @Test
    fun withRecordingOffAConversionMessageHasNoAction() {
        graph.settings.settings.update { it.copy(recording = false) }
        show()

        graph.player.send(PlayerMessage.FormatChangesConverted)

        compose.onNodeWithText("changes its audio format", substring = true).assertIsDisplayed()
        messageAction("Settings").assertDoesNotExist()
    }

    /**
     * docs/data.md, a damaged database: the reset is told once, with what came back, by whether the
     * favourites and the history came back whole, in part or not at all.
     */
    @Test
    fun aDatabaseResetIsToldOnceWithWhatCameBackAndMarkedShown() {
        show()
        val messages =
            mapOf(
                Rescued(Kept.All, Kept.Some) to
                    "Some of your history could not be read and was lost. Your favourites and alarms were kept.",
                Rescued(Kept.All, Kept.None) to
                    "Your history could not be read and was lost. Your favourites and alarms were kept.",
                Rescued(Kept.Some, Kept.All) to
                    "Some of your favourites or alarms could not be read and were lost. Your history was kept.",
                Rescued(Kept.Some, Kept.Some) to
                    "Some of your favourites or alarms and some of your history could not be read and were lost. The rest was kept.",
                Rescued(Kept.Some, Kept.None) to
                    "Your history and some of your favourites or alarms could not be read and were lost.",
                Rescued(Kept.None, Kept.All) to
                    "Your favourites and alarms could not be read and were lost. Your history was kept.",
                Rescued(Kept.None, Kept.Some) to
                    "Your favourites, your alarms and some of your history could not be read and were lost.",
                Rescued.NOTHING to
                    "Your favourites, alarms and history could not be read and were lost.",
            )
        for ((rescued, message) in messages) {
            graph.databaseReset.reset(rescued)
            compose.waitForIdle()

            compose.onNodeWithText(message).assertIsDisplayed()
            compose.mainClock.advanceTimeBy(15_000)
            compose.waitForIdle()
            compose.onNodeWithText("could not be read", substring = true).assertDoesNotExist()
            assertEquals(null, graph.databaseReset.owed.value)
        }
        assertEquals(messages.size, graph.databaseReset.shownCount)
    }

    /**
     * docs/data.md, damage to each store: settings the device's storage cannot read show an error
     * with Retry in place of the app, not a failure that ends it; Retry reads them again.
     */
    @Test
    fun settingsThatCannotBeReadShowAnErrorWithRetry() {
        var unreadable = true
        val failing =
            object : AppGraph by graph {
                override val settings =
                    object : SettingsRepository by graph.settings {
                        override val settings =
                            graph.settings.settings.onStart {
                                if (unreadable) throw IOException("The storage failed")
                            }
                    }
            }
        compose.setContent { RadioHzApp(failing) }

        compose.onNodeWithText("Could not read your settings").assertIsDisplayed()
        unreadable = false
        compose.onNodeWithText("Retry").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Could not read your settings").assertDoesNotExist()
        compose.onNodeWithTag(FrameTags.BOTTOM_BAR).assertIsDisplayed()
    }

    @Test
    fun theThemeFollowsTheSettings() {
        graph.settings.settings.value = Settings(theme = Theme.Green, mode = Mode.Dark)
        show()

        val expected =
            themeColorScheme(Theme.Green, ContrastLevel.Standard, SchemeStyle.Dark).surface
        val pixels = compose.onRoot().captureToImage().toPixelMap()
        assertEquals(expected, pixels[pixels.width / 2, pixels.height / 2])
    }

    /** Shows the frame, playing, in a window whose size the test changes through the result. */
    private fun showResizable(start: DpSize): MutableState<DpSize> {
        graph.player.state.value = SampleData.playing
        val size = mutableStateOf(start)
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.WindowSize(size.value)) {
                RadioHzApp(graph)
            }
        }
        return size
    }

    private fun assertNowPlayingIsInThePaneOnly() {
        compose.onNodeWithTag(Destination.Stations.toString()).assertIsDisplayed()
        compose.onAllNodesWithTag(Destination.NowPlaying.toString()).assertCountEquals(1)
        compose
            .onNode(
                hasTestTag(Destination.NowPlaying.toString()) and
                    hasAnyAncestor(hasTestTag(FrameTags.PANE)),
            )
            .assertIsDisplayed()
    }

    // The next two tests start in a window as large as the sizes they try: to fit a larger size
    // into a smaller window, the override shrinks the density and rounds the size to whole pixels,
    // which can turn 1,199 dp into 1,200.
    @Test
    @Config(qualifiers = "w1280dp-h900dp-xhdpi")
    fun nowPlayingLeavesThePagesWhenTheWindowBecomesLarge() {
        val size = showResizable(DpSize(1199.dp, 800.dp))
        compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()
        compose.onNodeWithTag(Destination.NowPlaying.toString()).assertIsDisplayed()
        assertParts(bar = false, rail = true, miniPlayer = false, pane = false)

        size.value = DpSize(1200.dp, 800.dp)

        assertNowPlayingIsInThePaneOnly()
    }

    @Test
    @Config(qualifiers = "w1280dp-h900dp-xhdpi")
    fun whenTheWindowBecomesNarrowerThanLargeThePaneGivesWayToTheMiniPlayer() {
        val size = showResizable(DpSize(1200.dp, 800.dp))
        assertParts(bar = false, rail = true, miniPlayer = false, pane = true)

        size.value = DpSize(1199.dp, 800.dp)

        assertParts(bar = false, rail = true, miniPlayer = true, pane = false)
        compose.onNodeWithTag(Destination.Stations.toString()).assertIsDisplayed()
        compose.onAllNodesWithTag(Destination.NowPlaying.toString()).assertCountEquals(0)
    }

    /**
     * Now playing under the Tracks page its song opened leaves the back stack too when the window
     * becomes large: Back from Tracks then shows no Now playing page beside the pane, on any frame.
     */
    @Test
    @Config(qualifiers = "w1280dp-h900dp-xhdpi")
    fun nowPlayingUnderAPageLeavesTheBackStackWhenTheWindowBecomesLarge() {
        val size = showResizable(DpSize(1199.dp, 800.dp))
        compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()
        compose
            .onNode(
                hasText("Low Tide") and
                    hasAnyAncestor(hasTestTag(Destination.NowPlaying.toString())),
            )
            .performClick()
        compose.waitForIdle()
        size.value = DpSize(1200.dp, 800.dp)
        compose.waitForIdle()
        assertParts(bar = false, rail = true, miniPlayer = false, pane = true)

        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        val pages = mutableListOf<String>()
        repeat(FRAMES) { frame ->
            compose.mainClock.advanceTimeByFrame()
            val page =
                compose
                    .onAllNodes(
                        hasTestTag(Destination.NowPlaying.toString()) and
                            !hasAnyAncestor(hasTestTag(FrameTags.PANE)),
                    )
                    .fetchSemanticsNodes()
            if (page.isNotEmpty()) pages += "frame $frame"
        }
        compose.mainClock.autoAdvance = true

        assertEquals("Now playing shown as a page beside the pane", emptyList<String>(), pages)
        assertNowPlayingIsInThePaneOnly()
    }

    @Test
    fun nowPlayingOpenOnAPhoneHeldSidewaysMovesToThePaneWhenTheWindowGrowsTall() {
        val size = showResizable(DpSize(915.dp, 412.dp))
        compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()
        compose.onNodeWithTag(Destination.NowPlaying.toString()).assertIsDisplayed()

        size.value = DpSize(1200.dp, 800.dp)

        assertNowPlayingIsInThePaneOnly()
    }

    @Test
    fun nowPlayingOpenOnAPhoneHeldSidewaysStaysOpenWhenThePhoneIsTurnedUpright() {
        val size = showResizable(DpSize(915.dp, 412.dp))
        compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()

        size.value = DpSize(412.dp, 915.dp)

        compose.onNodeWithTag(Destination.NowPlaying.toString()).assertIsDisplayed()
        assertParts(bar = true, rail = false, miniPlayer = false, pane = false)
    }

    @Test
    fun whenTheWindowBecomesShortThePaneGivesWayToTheMiniPlayer() {
        val size = showResizable(DpSize(1280.dp, 800.dp))
        assertParts(bar = false, rail = true, miniPlayer = false, pane = true)

        size.value = DpSize(1280.dp, 400.dp)

        assertParts(bar = false, rail = true, miniPlayer = true, pane = false)
        compose.onNodeWithTag(Destination.Stations.toString()).assertIsDisplayed()
        compose.onAllNodesWithTag(Destination.NowPlaying.toString()).assertCountEquals(0)

        compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()
        compose.onNodeWithTag(Destination.NowPlaying.toString()).assertIsDisplayed()
        assertParts(bar = false, rail = true, miniPlayer = false, pane = false)
    }

    /**
     * The pane's menu opening the page already open adds no second copy of it, so one Back leaves
     * it.
     */
    @Test
    @Config(qualifiers = "w1200dp-h800dp-xhdpi")
    fun thePanesMenuOpeningThePageAlreadyOpenAddsNoSecondCopy() {
        show()
        val paneMenu =
            compose.onNode(
                androidx.compose.ui.test.hasContentDescription("More options for Now playing") and
                    hasAnyAncestor(hasTestTag(FrameTags.PANE)),
            )
        repeat(2) {
            paneMenu.performClick()
            compose
                .onNode(hasText("Settings") and hasAnyAncestor(androidx.compose.ui.test.isPopup()))
                .performClick()
            compose.onNodeWithTag(Destination.Settings.toString()).assertIsDisplayed()
        }

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

        compose.onNodeWithTag(Destination.Stations.toString()).assertIsDisplayed()
    }

    /** Each player message reads as its own text, in a snackbar. */
    @Test
    fun eachPlayerMessageHasItsOwnText() {
        show()
        val texts =
            mapOf(
                PlayerMessage.LowSpace to
                    "Recording stopped because the device is low on space. The file was kept.",
                PlayerMessage.RecordingNotStarted to
                    "Could not start recording. The device may be low on space.",
                PlayerMessage.RecordingLost to
                    "A recording was deleted by another app before it finished.",
                PlayerMessage.RecordingInterrupted to
                    "Recording stopped because the stream changed or could not be saved in " +
                        "time. The file was kept.",
                PlayerMessage.StoppedAfter6Hours to "Recording stopped after 6 hours.",
                PlayerMessage.StoppedAfter12Hours to "Recording stopped after 12 hours.",
                PlayerMessage.StoppedAfter24Hours to "Recording stopped after 24 hours.",
                PlayerMessage.StoppedAfter48Hours to "Recording stopped after 48 hours.",
                PlayerMessage.SdCardNotAvailable to
                    "The SD card is not available, so this recording is saved in Music/RadioHz " +
                        "on this device.",
                PlayerMessage.UsbDriveNotAvailable to
                    "The USB drive is not available, so this recording is saved in " +
                        "Music/RadioHz on this device.",
                PlayerMessage.FolderNotAvailable to
                    "The chosen folder is not available, so this recording is saved in " +
                        "Music/RadioHz on this device.",
                PlayerMessage.FormatChangesConverted to
                    "This station changes its audio format, so its recordings are converted.",
                PlayerMessage.ConvertedToOpus to
                    "This station's audio format cannot be saved as it is, so its recordings " +
                        "are converted to Opus.",
                PlayerMessage.ConvertedToAac to
                    "This station's audio format cannot be saved as it is, so its recordings " +
                        "are converted to AAC.",
                PlayerMessage.ConvertedToFlac to
                    "This station's audio format cannot be saved as it is, so its recordings " +
                        "are converted to FLAC.",
                PlayerMessage.CastingFailed to "Could not connect to the device you cast to",
                PlayerMessage.CastingLost to "The connection to the device you cast to was lost",
                PlayerMessage.CastingPlaysHere to
                    "The device you cast to could not reach this device. Playing here instead.",
                PlayerMessage.CastingThroughPhone to "Playing through this device",
                PlayerMessage.CastingThroughPhoneMetered to
                    "Playing through this device. This may use mobile data.",
                PlayerMessage.SettingsReset to "Your settings could not be read and were reset.",
            )
        assertEquals(PlayerMessage.entries.toSet(), texts.keys)
        texts.forEach { (message, text) ->
            graph.player.send(message)
            compose.onNodeWithText(text).assertIsDisplayed()
            compose.mainClock.advanceTimeBy(15_000)
            compose.waitForIdle()
            compose.onNodeWithText(text).assertDoesNotExist()
        }
    }

    /**
     * On Now playing a message sits above the player's controls, which are at the bottom of the
     * page, and covers none of them: a recording stopped for low space, while the user watches it.
     */
    @Test fun onNowPlayingAMessageSitsAboveThePlayersControls() = messageOnNowPlaying()

    /** The same in two columns, on a phone held sideways. */
    @Test
    @Config(qualifiers = "w915dp-h411dp-xhdpi")
    fun onNowPlayingInTwoColumnsAMessageSitsAboveThePlayersControls() = messageOnNowPlaying()

    private fun messageOnNowPlaying() {
        graph.player.state.value = SampleData.recording
        graph.player.progress.value = SampleData.recordingProgress
        compose.setContentUnder(PHONE_SYSTEM_BARS) { RadioHzApp(graph) }
        // On the mini player's text: its node reaches over the navigation bar's inset.
        compose
            .onNode(
                hasClickAction() and
                    hasText(SampleData.harbourJazz.name, substring = true) and
                    hasAnyAncestor(hasTestTag(FrameTags.MINI_PLAYER)),
            )
            .performClick()
        compose.waitForIdle()
        compose.onAllNodesWithTag(FrameTags.MINI_PLAYER).assertCountEquals(0)

        graph.player.send(PlayerMessage.LowSpace)

        val text = compose.onNodeWithText("low on space", substring = true).bounds()
        for (control in listOf("Pause", "Stop recording")) {
            val bounds = compose.onNodeWithContentDescription(control).bounds()
            assertTrue("The message at $text over $control at $bounds", text.bottom <= bounds.top)
        }
    }

    /**
     * Beside the rail the mini player keeps clear of the navigation bar below it, so a message sits
     * as close above it as above the bottom bar, not a navigation bar's height higher.
     */
    @Test
    @Config(qualifiers = "w700dp-h1000dp-xhdpi")
    fun besideTheRailAMessageSitsJustAboveTheMiniPlayer() {
        graph.player.state.value = SampleData.playing
        compose.setContentUnder(PHONE_SYSTEM_BARS) { RadioHzApp(graph) }

        graph.player.send(PlayerMessage.LowSpace)

        val text = compose.onNodeWithText("low on space", substring = true).bounds()
        val mini = compose.onNodeWithTag(FrameTags.MINI_PLAYER).bounds()
        val gap = mini.top - text.bottom
        val navigationBar = with(compose.density) { PHONE_SYSTEM_BARS.navigationBar.toPx() }
        assertTrue("The message ends $gap px above $mini", gap in 0f..<navigationBar)
    }

    /**
     * While Now playing closes over the page beneath, that page ends where the mini player starts,
     * frame by frame, also as the mini player goes because nothing is loaded any more.
     */
    @Test
    fun whileNowPlayingClosesThePageBeneathEndsOnTheMiniPlayerAsItGoes() {
        graph.player.state.value = SampleData.playing
        show()
        compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription("Close player").performClick()
        repeat(2) { compose.mainClock.advanceTimeByFrame() }

        graph.player.state.value = PlayerState()

        val apart = mutableListOf<String>()
        var seen = 0
        repeat(FRAMES) { frame ->
            compose.mainClock.advanceTimeByFrame()
            val page = compose.onAllNodesWithTag(Destination.Stations.toString())
            val mini = compose.onAllNodesWithTag(FrameTags.MINI_PLAYER)
            val pageBounds = page.fetchSemanticsNodes().singleOrNull()?.boundsInRoot
            val miniBounds = mini.fetchSemanticsNodes().singleOrNull()?.boundsInRoot
            val playerShown =
                compose
                    .onAllNodesWithTag(Destination.NowPlaying.toString())
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            if (pageBounds != null && miniBounds != null && playerShown) {
                seen++
                if (abs(pageBounds.bottom - miniBounds.top) > 1f) {
                    apart +=
                        "frame $frame: the page ends at ${pageBounds.bottom}, the mini player " +
                            "starts at ${miniBounds.top}"
                }
            }
        }
        assertTrue("Never both on screen while Now playing closed", seen > 0)
        assertEquals(emptyList<String>(), apart)
    }

    // A tab tapped while its first page shows (docs/features/frame-and-navigation.md, actions).

    /** The page's list that scrolls down, not a row of shortcuts that scrolls sideways. */
    private fun listOf(page: Destination) =
        compose.onNode(
            hasScrollToIndexAction() and
                SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and
                hasAnyAncestor(hasTestTag(page.toString())),
        )

    /** Shows the app on Favourites, with sixty of them, scrolled well down. */
    private fun showFavouritesScrolled() {
        graph.favourites.put(manyFavourites(60))
        show()
        tab("Favourites").performClick()
        listOf(Destination.Favourites).performScrollToIndex(50)
        listOf(Destination.Favourites).assert(!isScrolledToTheTop())
    }

    @Test
    fun theBarsTabTappedWhileItsFirstPageShowsTakesItToItsTop() {
        showFavouritesScrolled()
        assertParts(bar = true, rail = false, miniPlayer = false, pane = false)

        tab("Favourites").performClick()

        listOf(Destination.Favourites).assert(isScrolledToTheTop())
        compose.onNodeWithTag(Destination.Favourites.toString()).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "+w700dp-h1000dp")
    fun theRailsTabTappedWhileItsFirstPageShowsTakesItToItsTop() {
        showFavouritesScrolled()
        assertParts(bar = false, rail = true, miniPlayer = false, pane = false)

        tab("Favourites").performClick()

        listOf(Destination.Favourites).assert(isScrolledToTheTop())
    }

    /** Over Now playing the tab closes it, as Close does, and nothing more. */
    @Test
    fun onNowPlayingTheTabClosesItAndLeavesThePageWhereItWas() {
        graph.player.state.value = SampleData.playing
        showFavouritesScrolled()
        compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()
        compose.onNodeWithTag(Destination.NowPlaying.toString()).assertIsDisplayed()

        tab("Favourites").performClick()

        compose.onNodeWithTag(Destination.NowPlaying.toString()).assertDoesNotExist()
        listOf(Destination.Favourites).assert(!isScrolledToTheTop())
    }

    /** Over a page of the tab's own, the tab returns to its first page, which is where it was. */
    @Test
    fun overAnotherPageTheTabReturnsToItsFirstPageWhereItWas() {
        showFavouritesScrolled()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithTag(Destination.Settings.toString()).assertIsDisplayed()

        tab("Favourites").performClick()

        compose.onNodeWithTag(Destination.Settings.toString()).assertDoesNotExist()
        listOf(Destination.Favourites).assert(!isScrolledToTheTop())
    }

    /** Find stations chooses Stations as its tab does, but from another page: no reselect. */
    @Test
    fun findStationsOpensStationsWhereItWas() {
        graph.withHomeSections()
        show()
        listOf(Destination.Stations).performScrollToIndex(6)
        tab("Favourites").performClick()

        compose.onNode(hasText("Find stations") and hasClickAction()).performClick()

        compose.onNodeWithTag(Destination.Stations.toString()).assertIsDisplayed()
        listOf(Destination.Stations).assert(!isScrolledToTheTop())
    }

    /** Add a station's Search the directory opens Stations from another page: no reselect. */
    @Test
    fun searchTheDirectoryOpensStationsWhereItWas() {
        graph.withHomeSections()
        show()
        listOf(Destination.Stations).performScrollToIndex(6)
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Add a station").performClick()
        compose.onNodeWithTag(Destination.AddStation.toString()).assertIsDisplayed()

        compose.onNode(hasText("Search the directory") and hasClickAction()).performClick()

        compose.onNodeWithTag(Destination.Stations.toString()).assertIsDisplayed()
        listOf(Destination.Stations).assert(!isScrolledToTheTop())
    }

    private fun SemanticsNodeInteraction.bounds() = fetchSemanticsNode().boundsInRoot

    private companion object {
        /** Frames to step through while Now playing closes: more than the move takes. */
        const val FRAMES = 40
    }
}

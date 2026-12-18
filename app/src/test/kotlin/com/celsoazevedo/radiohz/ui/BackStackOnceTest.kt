package com.celsoazevedo.radiohz.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.ui.history.hasTab
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.HistoryTab
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A page is on the back stack at most once (docs/features/frame-and-navigation.md): opening a page
 * already on it brings that page to the top, without the pages opened from it, and History shows
 * the tab and the station filter it is opened with, though the user changed them since. Run through
 * the whole frame, as the player's song opens Tracks filtered to its station.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class BackStackOnceTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    /** History's Tracks and Listening are paged lists ([UiDispatcherReset]). */
    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()
    private val station = SampleData.harbourJazz
    private val tracks = Destination.History(HistoryTab.Tracks, station.id)

    private fun showPlaying() {
        graph.player.state.value = SampleData.playing
        graph.opensOnStations()
        compose.setContent { RadioHzApp(graph) }
    }

    /** The song on Now playing, in its page or, on large windows, in the pane. */
    private fun song(within: String) =
        compose.onNode(hasText("Low Tide") and hasAnyAncestor(hasTestTag(within)))

    /** Tracks' station chip, which clears the filter. */
    private fun chip(): SemanticsNodeInteraction =
        compose.onNode(
            hasText(station.name) and
                SemanticsMatcher("clears the filter") {
                    it.config.getOrNull(SemanticsActions.OnClick)?.label == "Clear filter"
                },
        )

    private fun tracksTab() = compose.onNode(hasTab("Tracks"))

    private fun back() = compose.runOnUiThread {
        compose.activity.onBackPressedDispatcher.onBackPressed()
    }

    /** Clears Tracks' filter, then moves to Listening: what the key named, both changed. */
    private fun clearTheFilterAndLeaveTracks() {
        chip().performClick()
        chip().assertDoesNotExist()
        compose.onNode(hasTab("Listening")).performClick()
        compose.onNode(hasTab("Listening")).assertIsSelected()
    }

    @Test
    fun theSongOpensTracksFilteredAgainFromThePlayerOpenedOverTracks() {
        showPlaying()
        compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()
        song(within = Destination.NowPlaying.toString()).performClick()
        chip().assertIsDisplayed()
        clearTheFilterAndLeaveTracks()

        compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()
        song(within = Destination.NowPlaying.toString()).performClick()

        compose.onNodeWithTag(tracks.toString()).assertIsDisplayed()
        tracksTab().assertIsSelected()
        chip().assertIsDisplayed()
        // Each page is there once: Back leaves Tracks for Now playing, then for Stations.
        back()
        compose.onNodeWithTag(Destination.NowPlaying.toString()).assertIsDisplayed()
        back()
        compose.onNodeWithTag(Destination.Stations.toString()).assertIsDisplayed()
    }

    /**
     * Settings brought up from under the player comes without Appearance, which was opened from it:
     * Back goes Settings, Now playing, Stations, and then leaves the app.
     */
    @Test
    fun settingsBroughtUpFromUnderThePlayerComesWithoutAppearance() {
        showPlaying()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNode(hasText("Settings") and hasAnyAncestor(isPopup())).performClick()
        compose.onNodeWithText("Appearance").performClick()
        page(Destination.Appearance).assertIsDisplayed()
        compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()
        page(Destination.NowPlaying).assertIsDisplayed()

        compose.onNodeWithContentDescription("More options for Now playing").performClick()
        compose.onNode(hasText("Settings") and hasAnyAncestor(isPopup())).performClick()

        page(Destination.Settings).assertIsDisplayed()
        back()
        page(Destination.NowPlaying).assertIsDisplayed()
        page(Destination.Appearance).assertDoesNotExist()
        back()
        page(Destination.Stations).assertIsDisplayed()
        assertFalse("Back left the app before Stations", compose.activity.isFinishing)
        back()
        assertTrue("Back did not leave the app from Stations", compose.activity.isFinishing)
    }

    /**
     * Beside the pane, its menu's Settings over Appearance brings Settings up without Appearance:
     * the back stack is as Back leaves it, and the next Back goes to Stations.
     */
    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun besideThePaneItsSettingsOverAppearanceComesWithoutAppearance() {
        showPlaying()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNode(hasText("Settings") and hasAnyAncestor(isPopup())).performClick()
        compose.onNodeWithText("Appearance").performClick()
        page(Destination.Appearance).assertIsDisplayed()

        compose.onNodeWithContentDescription("More options for Now playing").performClick()
        compose.onNode(hasText("Settings") and hasAnyAncestor(isPopup())).performClick()

        page(Destination.Settings).assertIsDisplayed()
        page(Destination.Appearance).assertDoesNotExist()
        back()
        page(Destination.Stations).assertIsDisplayed()
    }

    private fun page(key: Destination) = compose.onNodeWithTag(key.toString())

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun besideThePaneTheSongOpensTracksFilteredAgainOverTracks() {
        showPlaying()
        song(within = FrameTags.PANE).performClick()
        chip().assertIsDisplayed()
        clearTheFilterAndLeaveTracks()

        song(within = FrameTags.PANE).performClick()

        tracksTab().assertIsSelected()
        chip().assertIsDisplayed()
        back()
        compose.onNodeWithTag(Destination.Stations.toString()).assertIsDisplayed()
    }
}

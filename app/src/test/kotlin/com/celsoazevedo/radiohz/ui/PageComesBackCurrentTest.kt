package com.celsoazevedo.radiohz.ui

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.answerRemoveQuestion
import com.celsoazevedo.radiohz.ui.navigation.Destination
import java.time.Duration
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * A page that comes back shows at once what changed while it was away (docs/architecture.md,
 * screens and view models; docs/features/settings-and-menu.md, motion): on the first frame it is
 * drawn, and on every frame of the move, it shows the new value and never the old one, however long
 * it was away. Settings back from Appearance with another theme chosen; Favourites back from Now
 * playing with the station playing taken out of favourites there.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class PageComesBackCurrentTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph().withSampleData()

    private fun item(text: String) = compose.onNode(hasClickAction() and hasText(text))

    private fun page(destination: Destination) =
        compose.onNodeWithTag(destination.toString()).assertExists()

    /** Lets [millis] pass on the main thread, where view models wait, and on the frame clock. */
    private fun pass(millis: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
        compose.mainClock.advanceTimeBy(millis)
        compose.waitForIdle()
    }

    private fun back() = compose.activity.onBackPressedDispatcher.onBackPressed()

    @Test
    fun settingsShowsTheThemeChosenOnAppearanceAtOnce() {
        compose.setContent { RadioHzApp(graph) }
        compose.onAllNodesWithContentDescription("More options").onFirst().performClick()
        compose.onNodeWithText("Settings").performClick()
        compose.waitForIdle()
        item("Blue · System").assertExists()
        item("Appearance").performClick()
        page(Destination.Appearance)

        pass(AWAY_MILLIS)
        compose.onNode(hasClickAction() and hasContentDescription("Pink")).performClick()
        pass(AWAY_MILLIS)

        assertComesBackShowing(
            Destination.Settings,
            old = hasText("Blue · System"),
            new = hasText("Pink · System"),
            back = ::back,
        )
    }

    @Test
    fun favouritesNoLongerShowsAStationTakenOutOfFavouritesOnNowPlaying() {
        graph.player.state.value = SampleData.playing
        compose.setContent { RadioHzApp(graph) }
        item("Favourites").performClick()
        compose.waitForIdle()
        val station = SampleData.harbourJazz.name
        val onFavourites = hasAnyAncestor(hasTestTag(Destination.Favourites.toString()))
        compose.onNode(hasText(station) and onFavourites).assertExists()
        compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()
        page(Destination.NowPlaying)

        pass(AWAY_MILLIS)
        compose.onNode(hasContentDescription("Remove from favourites")).performClick()
        compose.answerRemoveQuestion()
        pass(AWAY_MILLIS)

        assertComesBackShowing(
            Destination.Favourites,
            old = hasText(station),
            new = hasText(SampleData.rightToLeft.name),
            back = ::back,
        )
    }

    /**
     * Goes back with [back], and on each frame of the move, with the clock stopped, asserts that
     * [page], once drawn, shows a node matching [new] and none matching [old]. What leaves by a
     * fade-through or a list's motion is hidden from the screen reader as it goes, so a frame whose
     * nodes match [old] composed it as current.
     */
    private fun assertComesBackShowing(
        page: Destination,
        old: SemanticsMatcher,
        new: SemanticsMatcher,
        back: () -> Unit,
    ) {
        val onPage = hasAnyAncestor(hasTestTag(page.toString()))
        fun shows(matcher: SemanticsMatcher) =
            compose.onAllNodes(onPage and matcher).fetchSemanticsNodes().isNotEmpty()
        compose.mainClock.autoAdvance = false
        back()
        var drawn = 0
        repeat(MOVE_FRAMES) { index ->
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            if (compose.onAllNodes(hasTestTag(page.toString())).fetchSemanticsNodes().isEmpty()) {
                return@repeat
            }
            drawn++
            val frame = "on frame ${index + 1}"
            if (shows(old)) {
                fail(
                    "$page came back showing what it showed when it was left: ${old.description}, $frame",
                )
            }
            if (!shows(new)) {
                fail(
                    "$page came back without what changed while it was away: ${new.description}, $frame",
                )
            }
        }
        compose.mainClock.autoAdvance = true
        assertTrue("$page was never drawn", drawn > 0)
    }

    private companion object {
        /** Longer than a page's state is read once nothing shows it (5 seconds). */
        const val AWAY_MILLIS = 6_000L

        /** The frames of a move between pages, and some to spare: 400 ms. */
        const val MOVE_FRAMES = 25
    }
}

package com.celsoazevedo.radiohz.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.playback.PlayerMessage
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.announcedWhile
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.testing.assertNoWordBroken
import com.celsoazevedo.radiohz.testing.screenReaderOn
import com.celsoazevedo.radiohz.testing.serviceReadingOrder
import java.util.Locale
import kotlinx.coroutines.flow.update
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The frame for screen readers, at large text and right to left (docs/features/frame-and-
 * navigation.md, accessibility): the whole frame with the Now playing pane passes the accessibility
 * checks; the bottom bar and the rail keep their labels' words whole; a page is read in its own
 * order; and the player's messages are announced once, above the mini player and the bottom bar.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class FrameAccessibilityTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph()

    private fun showPaused() {
        graph.player.state.value = SampleData.playing.copy(status = PlayerStatus.Paused)
        compose.setContent { RadioHzApp(graph) }
    }

    /** The first thing [node] or what it merges says: a content description, or else a text. */
    private fun said(node: SemanticsNode): String? =
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
            ?: node.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text
            ?: node.children.firstNotNullOfOrNull { said(it) }

    private fun tab(name: String, bar: String = FrameTags.BOTTOM_BAR) =
        compose.onNode(hasText(name) and hasAnyAncestor(hasTestTag(bar)))

    /** Each three-dot button reads apart, so the whole frame passes with the pane beside a page. */
    @Test
    @Config(qualifiers = "w1200dp-h800dp-xhdpi")
    fun theWholeFrameWithTheNowPlayingPaneIsAccessible() {
        showPaused()
        compose.onNodeWithTag(FrameTags.PANE).assertExists()
        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "w1200dp-h800dp-xhdpi", fontScale = 2f)
    fun theWholeFrameWithTheNowPlayingPaneIsAccessibleAtLargeText() {
        showPaused()
        compose.assertAccessible()
    }

    /**
     * A label too long for the bar at large text takes one line and ends in an ellipsis, as
     * Material's bar has room for, rather than breaking inside its word; the tab reads it whole.
     */
    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp-xhdpi", fontScale = 2f)
    fun theBottomBarKeepsItsLabelsWordsWholeAndReadsThemWhole() {
        compose.setContent { RadioHzApp(graph) }
        compose.assertNoWordBroken()
        compose.assertNoTextCutOff()
        for (name in listOf("Stations", "Favourites", "History")) {
            val read = tab(name).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)
            assertEquals(listOf(name), read?.map { it.text })
        }
        compose.assertAccessible()
    }

    /**
     * On a short window at the largest text, every rail item keeps its label on one line, ending in
     * an ellipsis where it is too long for the rail rather than breaking inside its word, and read
     * whole; its target; and its own room: no item runs into the next, and all fit the window.
     */
    @Test
    @Config(qualifiers = "en-rGB-w800dp-h360dp-xhdpi", fontScale = 2f)
    fun onAShortWindowAtLargeTextEachRailItemKeepsItsLabelAndItsRoom() {
        showPaused()
        val rail = compose.onNodeWithTag(FrameTags.RAIL).fetchSemanticsNode().boundsInRoot
        val items =
            listOf("Stations", "Favourites", "History").map { name ->
                val item = tab(name, FrameTags.RAIL).fetchSemanticsNode()
                val read = item.config.getOrNull(SemanticsProperties.Text)
                assertEquals(listOf(name), read?.map { it.text })
                item.boundsInRoot
            }
        items.zipWithNext().forEach { (above, below) ->
            assertTrue("$above runs into $below", above.bottom <= below.top)
        }
        assertTrue("$items fit the rail $rail", items.last().bottom <= rail.bottom)
        compose.assertNoWordBroken()
        compose.assertNoTextCutOff()
        compose.assertAccessible()
    }

    /** With the Alarms tab the four do not fit: the rail scrolls to the last. */
    @Test
    @Config(qualifiers = "en-rGB-w800dp-h360dp-xhdpi", fontScale = 2f)
    fun onAShortWindowAtLargeTextTheRailScrollsToItsLastItem() {
        graph.settings.settings.update { it.copy(alarmsTab = true) }
        showPaused()
        val rail = compose.onNodeWithTag(FrameTags.RAIL).fetchSemanticsNode().boundsInRoot

        val alarms = tab("Alarms", FrameTags.RAIL).performScrollTo().fetchSemanticsNode()

        val height = alarms.size.height.toFloat()
        assertEquals("$alarms in $rail", height, alarms.boundsInRoot.height, 1f)
        assertTrue("$alarms in $rail", alarms.boundsInRoot.bottom <= rail.bottom)
        compose.assertAccessible()
    }

    /**
     * Right to left, a page's parts are read from the right, as they are drawn: the page's title
     * before its three-dot button, whatever the order the frame's other parts take.
     */
    @Test
    @Config(qualifiers = "+ldrtl")
    fun rightToLeftAPagesTopRowIsReadFromTheRight() {
        screenReaderOn()
        compose.setContent { RadioHzApp(graph) }
        tab("Favourites").performClick()

        val read = compose.serviceReadingOrder().map { said(it) }
        val title = read.indexOf("Favourites")
        val menu = read.indexOf("More options")
        assertTrue("$read", title != -1 && menu != -1 && title < menu)
    }

    /**
     * With a rail, which is drawn first, the page and the mini player are read before the tabs, as
     * with the bottom bar.
     */
    @Test
    @Config(qualifiers = "en-rGB-w700dp-h900dp-xhdpi")
    fun withTheRailTheTabsAreReadAfterThePageAndTheMiniPlayer() {
        screenReaderOn()
        showPaused()

        val read = compose.serviceReadingOrder().map { said(it) }
        val miniPlayer = read.indexOfFirst { it?.startsWith(SampleData.harbourJazz.name) == true }
        val tabs = listOf("Stations", "Favourites", "History").map { read.lastIndexOf(it) }
        assertTrue("$read", miniPlayer != -1 && tabs.none { it == -1 })
        assertTrue("$read", tabs.all { it > miniPlayer })
        assertEquals("$read", read.size - 1, tabs.last())
    }

    @Test
    fun leftToRightAPagesTopRowIsReadFromTheLeft() {
        screenReaderOn()
        compose.setContent { RadioHzApp(graph) }
        tab("Favourites").performClick()

        val read = compose.serviceReadingOrder().map { said(it) }
        val title = read.indexOf("Favourites")
        val menu = read.indexOf("More options")
        assertTrue("$read", title != -1 && menu != -1 && title < menu)
    }

    /**
     * A player message is announced once, as it appears, and its snackbar sits above the mini
     * player and the bottom bar, covering neither.
     */
    @Test
    fun aPlayerMessageIsAnnouncedOnceAboveTheMiniPlayerAndTheBottomBar() {
        screenReaderOn()
        showPaused()
        val text = "Recording stopped because the device is low on space"

        val heard = compose.announcedWhile { graph.player.send(PlayerMessage.LowSpace) }

        assertEquals(heard.toString(), 1, heard.count { said -> said.any { text in it } })
        val snackbar = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes()
        val miniPlayer = compose.onNodeWithTag(FrameTags.MINI_PLAYER).fetchSemanticsNode()
        val bar = compose.onNodeWithTag(FrameTags.BOTTOM_BAR).fetchSemanticsNode()
        assertTrue(snackbar.isNotEmpty())
        snackbar.forEach {
            assertTrue(
                "${it.boundsInRoot} over ${miniPlayer.boundsInRoot}",
                it.boundsInRoot.bottom <= miniPlayer.boundsInRoot.top,
            )
            assertTrue(it.boundsInRoot.bottom <= bar.boundsInRoot.top)
        }
        val later = compose.announcedWhile {
            graph.player.state.value = graph.player.state.value.copy(status = PlayerStatus.Playing)
        }
        assertTrue("Not announced again: $later", later.none { said -> said.any { text in it } })
    }

    /**
     * Every page the frame hosts remembers the logos that failed in it, Favourites as well as
     * Stations: a row whose logo failed does not ask again as it comes back into view.
     */
    @Test
    fun aFavouriteWhoseLogoFailedDoesNotAskAgainAsItComesBackIntoView() {
        val many =
            (1..60).map { n ->
                SampleData.favourites
                    .first()
                    .copy(
                        station =
                            SampleData.harbourJazz.copy(
                                id = "0a1b2c3d-0000-4000-8000-100000000%03d".format(Locale.ROOT, n),
                                name = "Station $n",
                            ),
                        position = n,
                    )
            }
        graph.favourites.put(many)
        graph.logoStore.failing += many.first().station.id
        compose.setContent { RadioHzApp(graph) }
        tab("Favourites").performClick()
        val list = compose.onNode(hasScrollToIndexAction())
        compose.onNodeWithText("Station 1").assertExists()

        list.performScrollToNode(hasText("Station 60"))
        list.performScrollToNode(hasText("Station 1"))
        compose.waitForIdle()

        val asked = graph.logoStore.requested.count { it.id == many.first().station.id }
        assertEquals("Asked for the failed logo", 1, asked)
    }

    /**
     * The frame gives its pages their width, so station lists show one column where two would be
     * too narrow for the text: at 600 dp and 200% text, beside the rail.
     */
    @Test
    @Config(qualifiers = "en-rGB-w600dp-h900dp-xhdpi", fontScale = 2f)
    fun atMediumWidthAndLargeTextStationListsShowOneColumn() {
        graph.withSampleData()
        compose.setContent { RadioHzApp(graph) }
        tab("Favourites", FrameTags.RAIL).performClick()
        compose.waitForIdle()

        val lefts =
            SampleData.favourites.mapNotNull { favourite ->
                compose
                    .onAllNodesWithText(favourite.station.name)
                    .fetchSemanticsNodes()
                    .firstOrNull()
                    ?.boundsInRoot
                    ?.left
            }
        assertTrue("$lefts", lefts.size >= 2)
        assertEquals("One column: $lefts", 1, lefts.distinct().size)
    }
}

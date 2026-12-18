package com.celsoazevedo.radiohz.ui.history

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.DataTestRig
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.db.SessionEntity
import com.celsoazevedo.radiohz.data.db.TrackEntity
import com.celsoazevedo.radiohz.data.stationRow
import com.celsoazevedo.radiohz.data.testStationId
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer.Command
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.string
import com.celsoazevedo.radiohz.testing.waitWhileTheScreenRuns
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.navigation.HistoryTab
import com.celsoazevedo.radiohz.ui.recordings.RecordingsTab
import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * History's tabs side by side in a pager (docs/features/history.md, the History frame): a sideways
 * swipe on the content moves to the next or previous tab, following the finger, and comes back when
 * let go short of the pager's threshold; the tab row's underline and selected tab follow; each tab
 * keeps its state; what moves sideways inside a tab keeps its drags; a tab not on screen is neither
 * composed nor read; the page opens on its tab without a slide; right to left, the order and the
 * swipe mirror; and on expanded windows a swipe on the songs beside the list changes tab too.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xxhdpi")
class HistorySwipeTest {
    /** The real database, for the test that counts what History reads from it. */
    private val rig = DataTestRig(recordStatements = true)
    private val compose = createComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(rig).around(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()

    private fun pages() = compose.onNode(hasTabPages())

    private fun tab(title: String) = compose.onNode(hasTab(title))

    /** The real Recordings tab, as the History entry shows it. */
    private val realRecordings: @Composable () -> Unit = {
        RecordingsTab(graph, RecordingNavigator())
    }

    /** How many times the Recordings tab's content has been composed anew. */
    private var recordingsComposed = 0

    /** The stand-in for the Recordings tab, counting each time it is composed anew. */
    private val countedRecordings: @Composable () -> Unit = {
        DisposableEffect(Unit) {
            recordingsComposed++
            onDispose {}
        }
        RecordingsStandIn()
    }

    /**
     * Drags across the pages by [fraction] of their width, towards the start for a positive one,
     * slowly enough that letting go is no fling, and holds the finger down.
     */
    private fun TouchInjectionScope.dragAndHold(fraction: Float) {
        down(center)
        val steps = 20
        repeat(steps) { moveBy(Offset(-width * fraction / steps, 0f), delayMillis = 50) }
    }

    // Swiping.

    @Test
    fun aSwipeOnTheContentMovesToTheNextTabAndBack() {
        compose.showHistory(graph)

        pages().performTouchInput { swipeLeft() }

        tab("Tracks").assertIsSelected()
        compose.onNodeWithText("Low Tide").assertIsDisplayed()
        compose.onNodeWithText(LISTENING_TEXT).assertDoesNotExist()
        assertEquals(1f, compose.tabPagesAt())

        pages().performTouchInput { swipeLeft() }

        tab("Recordings").assertIsSelected()
        compose.onNodeWithTag(RECORDINGS_CONTENT).assertIsDisplayed()
        compose.onNodeWithText("Low Tide").assertDoesNotExist()

        pages().performTouchInput { swipeRight() }
        pages().performTouchInput { swipeRight() }

        tab("Listening").assertIsSelected()
        compose.onNodeWithText(LISTENING_TEXT).assertIsDisplayed()
        assertEquals(0f, compose.tabPagesAt())
    }

    @Test
    fun beyondTheFirstAndTheLastTabASwipeChangesNothing() {
        compose.showHistory(graph)

        pages().performTouchInput { swipeRight() }

        tab("Listening").assertIsSelected()
        assertEquals(0f, compose.tabPagesAt())

        tab("Recordings").performClick()
        pages().performTouchInput { swipeLeft() }

        tab("Recordings").assertIsSelected()
        assertEquals(2f, compose.tabPagesAt())
    }

    @Test
    fun aShortSlowDragComesBack() {
        compose.showHistory(graph)

        pages().performTouchInput {
            dragAndHold(0.2f)
            up()
        }

        tab("Listening").assertIsSelected()
        compose.onNodeWithText(LISTENING_TEXT).assertIsDisplayed()
        assertEquals(0f, compose.tabPagesAt())
    }

    @Test
    fun aSlowDragPastHalfwaySettlesOnTheNextTab() {
        compose.showHistory(graph)

        pages().performTouchInput {
            dragAndHold(0.7f)
            up()
        }

        tab("Tracks").assertIsSelected()
        assertEquals(1f, compose.tabPagesAt())
    }

    @Test
    fun whileHeldThePagesFollowTheFingerAndTheSelectedTabFollowsThem() {
        compose.showHistory(graph)

        pages().performTouchInput { dragAndHold(0.3f) }

        // Both tabs' content shows, side by side, the selected tab the one mostly shown.
        val at = compose.tabPagesAt()
        assertTrue("The pages stand at $at", at > 0.15f && at < 0.5f)
        compose.onNodeWithText(LISTENING_TEXT).assertIsDisplayed()
        compose.onNodeWithText("Low Tide").assertIsDisplayed()
        tab("Listening").assertIsSelected()

        pages().performTouchInput { repeat(10) { moveBy(Offset(-width * 0.04f, 0f), 50) } }

        assertTrue("The pages stand at ${compose.tabPagesAt()}", compose.tabPagesAt() > 0.5f)
        tab("Tracks").assertIsSelected()
        pages().performTouchInput { up() }
    }

    /** The underline lies between the two tabs as far as the pages stand between their pages. */
    @Test
    fun theUnderlineFollowsThePages() {
        compose.showHistory(graph)
        val listening = tabCentre("Listening")
        val tracks = tabCentre("Tracks")
        assertEquals(listening, underlineCentre(), 1.5f)

        pages().performTouchInput { dragAndHold(0.3f) }

        val at = compose.tabPagesAt()
        assertTrue("The pages stand at $at", at > 0.15f)
        assertEquals(listening + (tracks - listening) * at, underlineCentre(), 1.5f)

        pages().performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(listening, underlineCentre(), 1.5f)
    }

    /** The centre of the tab with [title], in pixels from the left. */
    private fun tabCentre(title: String): Float {
        val bounds = tab(title).getUnclippedBoundsInRoot()
        return with(compose.density) { ((bounds.left + bounds.right) / 2).toPx() }
    }

    /**
     * The centre of the drawn underline, in pixels from the left: the middle of the run of pixels,
     * 1.5 dp above the tab row's lower edge, that differ from the page's background there.
     */
    private fun underlineCentre(): Float {
        val bottom: Dp = tab("Listening").getUnclippedBoundsInRoot().bottom
        val y = with(compose.density) { (bottom - 1.5.dp).roundToPx() }
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        val background = image.getPixel(0, y)
        val drawn = (0 until image.width).filter { image.getPixel(it, y) != background }
        assertTrue("No underline drawn", drawn.isNotEmpty())
        return (drawn.first() + drawn.last() + 1) / 2f
    }

    // What each tab keeps.

    @Test
    fun eachTabKeepsItsStateWhenSwipedAwayAndBack() {
        graph.player.state.value = SampleData.playingRecording
        compose.showHistory(
            graph,
            stationId = SampleData.harbourJazz.id,
            recordings = realRecordings,
        )
        // Listening scrolled down.
        compose.onNode(hasVerticalList()).performScrollToNode(hasText("Fri 4 Dec"))
        val place = compose.onNodeWithText("Fri 4 Dec").getUnclippedBoundsInRoot().top
        // Tracks filtered to a station; Recordings with a recording open in its player.
        pages().performTouchInput { swipeLeft() }
        compose.onNode(hasText(SampleData.harbourJazz.name) and hasClickAction()).assertExists()
        pages().performTouchInput { swipeLeft() }
        compose.onNodeWithText(AAC_LINE).performClick()
        compose.onNodeWithContentDescription("Position").assertIsDisplayed()

        pages().performTouchInput { swipeRight() }
        compose.onNode(hasText(SampleData.harbourJazz.name) and hasClickAction()).assertExists()
        pages().performTouchInput { swipeRight() }
        assertEquals(place, compose.onNodeWithText("Fri 4 Dec").getUnclippedBoundsInRoot().top)
        pages().performTouchInput { swipeLeft() }
        pages().performTouchInput { swipeLeft() }
        compose.onNodeWithContentDescription("Position").assertIsDisplayed()
    }

    // What moves sideways inside a tab.

    @Test
    fun aDragAlongTheSliderSeeksAndLeavesTheTab() {
        graph.player.state.value = SampleData.playingRecording
        compose.showHistory(graph, tab = HistoryTab.Recordings, recordings = realRecordings)
        compose.onNodeWithText(AAC_LINE).performClick()

        compose.onNodeWithContentDescription("Position").performTouchInput {
            swipe(centerLeft + Offset(width * 0.1f, 0f), centerRight - Offset(width * 0.1f, 0f))
        }

        tab("Recordings").assertIsSelected()
        assertEquals(2f, compose.tabPagesAt())
        assertTrue(graph.player.commands.any { it is Command.SeekTo })
    }

    @Test
    fun aDragAlongTheSliderOfARecordingNotLoadedLeavesTheTab() {
        compose.showHistory(graph, tab = HistoryTab.Recordings, recordings = realRecordings)
        compose.onNodeWithText(AAC_LINE).performClick()

        // Towards Tracks, across most of the slider's width.
        val span = compose.onNodeWithContentDescription("Position").fetchSemanticsNode().size.width
        val towardsTracks: TouchInjectionScope.() -> Unit = {
            swipe(center - Offset(span * 0.4f, 0f), center + Offset(span * 0.4f, 0f))
        }
        compose.onNodeWithContentDescription("Position").performTouchInput(towardsTracks)

        tab("Recordings").assertIsSelected()
        assertEquals(2f, compose.tabPagesAt())
        assertTrue(graph.player.commands.none { it is Command.SeekTo })

        // The same drag starting on the controls under it changes tab.
        compose.onNodeWithContentDescription("Play").performTouchInput(towardsTracks)
        tab("Tracks").assertIsSelected()
    }

    // What is composed and read.

    /**
     * Only the tab on screen is composed: not the one beyond the tab swiped to, which the pager
     * composes ahead of time while it moves; a tab being swiped into view is.
     */
    @Test
    fun aTabIsComposedOnlyWhileItIsOnScreen() {
        compose.showHistory(graph, recordings = countedRecordings)

        pages().performTouchInput { swipeLeft() }
        tab("Tracks").assertIsSelected()
        assertEquals(0, recordingsComposed)

        pages().performTouchInput { dragAndHold(0.2f) }
        assertEquals(1, recordingsComposed)
        compose.onNodeWithTag(RECORDINGS_CONTENT).assertIsDisplayed()

        pages().performTouchInput { up() }
        compose.waitForIdle()
        tab("Tracks").assertIsSelected()
        compose.onNodeWithTag(RECORDINGS_CONTENT).assertDoesNotExist()
        compose.onNodeWithText(LISTENING_TEXT).assertDoesNotExist()
    }

    @Test
    fun recordingsChecksItsFilesOnceWhenFirstReachedAndNotBefore() {
        compose.showHistory(graph, recordings = realRecordings)
        pages().performTouchInput { swipeLeft() }
        assertEquals(0, removals())

        pages().performTouchInput { swipeLeft() }
        compose.onNodeWithText(AAC_LINE).assertIsDisplayed()
        assertEquals(1, removals())

        pages().performTouchInput { swipeRight() }
        pages().performTouchInput { swipeRight() }
        tab("Recordings").performClick()
        compose.onNodeWithText(AAC_LINE).assertIsDisplayed()
        assertEquals(1, removals())
    }

    /**
     * On the real database, counting the statements Room's paging sources send it: swiped from
     * Recordings to Tracks, Listening, beyond Tracks, reads nothing, also when the player writes a
     * session and a song, while Tracks reads its songs again.
     */
    @Test
    fun aTabNotOnScreenReadsNothing() {
        val statements = rig.statements
        val database = rig.database
        runBlocking {
            database.stationDao().upsert((0..20).map { stationRow(it, "Station $it") })
            database.withTransaction { repeat(20) { written(database, it, it) } }
        }
        compose.showHistory(graph, tab = HistoryTab.Recordings, history = rig.history)

        pages().performTouchInput { swipeRight() }
        compose.waitUntil(TIMEOUT) { shown("Song 0") }
        compose.waitForIdle()
        assertEquals(0, statements.count { HistoryQueries.SESSIONS in it })

        val tracksRead = statements.count { HistoryQueries.TRACKS in it }
        runBlocking { written(database, -1, 20) }
        assertTrue(
            "Tracks did not read its songs again",
            compose.waitWhileTheScreenRuns(TIMEOUT) {
                statements.count { HistoryQueries.TRACKS in it } > tracksRead
            },
        )
        compose.waitForIdle()
        assertEquals(0, statements.count { HistoryQueries.SESSIONS in it })
    }

    /** An ended session of an hour, [hoursAgo] hours ago on station [station], with one song. */
    private suspend fun written(database: RadioHzDatabase, hoursAgo: Int, station: Int) {
        val start = SampleData.NOW - Duration.ofHours(hoursAgo.toLong() + 1)
        val end = start + Duration.ofHours(1)
        val id =
            database
                .historyDao()
                .insertSession(SessionEntity(0, testStationId(station), start, end, end, false))
        val song = "Song $hoursAgo"
        database
            .historyDao()
            .insertTrack(TrackEntity(0, testStationId(station), id, start, song, null, song))
    }

    /** Whether the row with [text] is laid out on screen. */
    private fun shown(text: String) =
        compose.onAllNodes(hasText(text)).fetchSemanticsNodes().any { it.layoutInfo.isPlaced }

    private fun removals() = compose.runOnIdle {
        graph.player.commands.count { it == Command.RemoveMissingRecordings }
    }

    // Opening on a tab.

    @Test
    fun thePageOpensOnTheTabItsKeyNamesWithoutASlide() {
        compose.mainClock.autoAdvance = false
        compose.showHistory(graph, tab = HistoryTab.Recordings, recordings = countedRecordings)
        compose.mainClock.advanceTimeByFrame()

        // From the first frame: the tab chosen, its page in place, the other tabs never composed.
        repeat(5) {
            tab("Recordings").assertIsSelected()
            assertEquals(2f, compose.tabPagesAt())
            compose.onNodeWithText(LISTENING_TEXT).assertDoesNotExist()
            compose.onNodeWithText("Low Tide").assertDoesNotExist()
            compose.mainClock.advanceTimeByFrame()
        }
        assertEquals(1, recordingsComposed)
    }

    // Right to left.

    @Test
    @Config(qualifiers = "ar-rEG-w411dp-h891dp-xxhdpi")
    fun rightToLeftTheTabsAndTheSwipeMirror() {
        compose.showHistory(graph)
        val tracks = string(R.string.history_tab_tracks)
        val listeningTab = string(R.string.history_tab_listening)
        assertTrue(tabCentre(tracks) < tabCentre(listeningTab))
        val listening = hasText(SampleData.harbourJazz.name) and hasClickAction()

        // A swipe from left to right brings in what lies to the left: the next tab.
        pages().performTouchInput { swipeRight() }

        tab(tracks).assertIsSelected()
        compose.onNodeWithText("Low Tide").assertIsDisplayed()
        compose.onNode(listening).assertDoesNotExist()

        pages().performTouchInput { swipeLeft() }

        tab(listeningTab).assertIsSelected()
        compose.onNode(listening).assertIsDisplayed()
    }

    // Expanded windows.

    /**
     * On expanded windows a swipe changes tab wherever it starts: on the sessions, or on the chosen
     * session's songs beside them, which scroll only up and down. The chosen session stays.
     */
    @Test
    @Config(qualifiers = "+w1000dp-h800dp")
    fun onExpandedWindowsASwipeOnTheSongsBesideTheListChangesTabToo() {
        compose.showHistory(graph, width = WidthClass.Expanded)
        compose.onNodeWithText(SampleData.rightToLeft.name).performClick()
        compose.onNodeWithText("Sunrise").assertIsDisplayed()

        // From the songs, on the right, towards the list.
        pages().performTouchInput {
            swipe(Offset(width * 0.9f, centerY), Offset(width * 0.55f, centerY), 200)
        }

        tab("Tracks").assertIsSelected()
        compose.onNodeWithText("Listen").assertDoesNotExist()

        // From the left, over where the list will be.
        pages().performTouchInput {
            swipe(Offset(width * 0.1f, centerY), Offset(width * 0.45f, centerY), 200)
        }

        tab("Listening").assertIsSelected()
        compose.onNodeWithText("Listen").assertIsDisplayed()
        compose.onNodeWithText("Sunrise").assertIsDisplayed()
        compose.onNode(hasText(SampleData.rightToLeft.name) and isSelected()).assertIsDisplayed()
    }

    private companion object {
        /** Text that only Listening shows: the session in progress. */
        const val LISTENING_TEXT = "17:50 - now · 2 songs"

        /** The saved AAC recording's line in Recordings. */
        const val AAC_LINE = "Today, 16:30 · 32:10 · 23MB"

        const val TIMEOUT = 10_000L
    }
}

package com.celsoazevedo.radiohz.ui.history

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Session
import com.celsoazevedo.radiohz.data.model.Theme
import com.celsoazevedo.radiohz.playback.PlayerState
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.screenReaderStops
import com.celsoazevedo.radiohz.ui.components.PLAYING_ICON_TAG
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.theme.ContrastLevel
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import com.celsoazevedo.radiohz.ui.theme.themeColorScheme
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The session in progress while its station has no sound (docs/features/history.md, the session in
 * progress): the player's writes end it each time the sound stops, and it shows as in progress for
 * as long as playing the station loaded would go on with it.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class SessionInProgressTest {
    private val compose = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()

    private val session = SampleData.sessionInProgress

    /** The time, which a test moves on. */
    private var now: Instant = SampleData.NOW

    /** How often the time was read. */
    private var reads = 0

    private val clock =
        object : Clock() {
            override fun instant(): Instant {
                reads++
                return now
            }

            override fun getZone() = ZoneOffset.UTC

            override fun withZone(zone: ZoneId) = error("Not used")
        }

    /** The sound of [session] stopped [ago], and the player is now in [state]. */
    private fun soundStopped(
        ago: Duration = Duration.ofMinutes(1),
        state: PlayerState = SampleData.playing.copy(status = PlayerStatus.Paused),
    ) {
        runBlocking { graph.history.endSession(session.id, now - ago) }
        graph.player.state.value = state
        compose.waitForIdle()
    }

    /** The sound of [session] comes back, on Play or a reconnect, and the session goes on. */
    private fun soundComesBack() {
        runBlocking { graph.history.startSession(session.station.id, now) }
        graph.player.state.value = SampleData.playing
        compose.waitForIdle()
    }

    private fun assertInProgress() {
        compose.onNodeWithText("17:50 - now · 2 songs").assertIsDisplayed()
        compose.onNodeWithTag(PLAYING_ICON_TAG, useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Play Harbour Jazz").assertDoesNotExist()
        assertEquals(scheme.primaryContainer, rowColour())
    }

    private fun assertEnded(span: String) {
        compose.onNodeWithText("$span · 2 songs").assertIsDisplayed()
        compose.onNodeWithTag(PLAYING_ICON_TAG, useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("Play Harbour Jazz").assertIsDisplayed()
        assertEquals(scheme.surfaceContainer, rowColour())
    }

    private val scheme = themeColorScheme(Theme.Blue, ContrastLevel.Standard, SchemeStyle.Light)

    private val row = hasText("Harbour Jazz") and hasClickAction()

    /** The colour of the session's row, just inside its start, half way down. */
    private fun rowColour() =
        compose.onNode(row).captureToImage().toPixelMap().let { it[4, it.height / 2] }

    /** The colour of the tick at the end of the session's row, the darkest there. */
    private fun tickColour(): Color {
        val pixels = compose.onNode(row).captureToImage().toPixelMap()
        // The tick is within the last 72 dp of the row, 144 px at xhdpi.
        return (pixels.width - 144 until pixels.width)
            .map { pixels[it, pixels.height / 2] }
            .minBy { it.luminance() }
    }

    @Test
    fun withItsStationLoadedItStaysInProgressWhateverStoppedTheSound() {
        compose.showHistory(graph, clock = clock)

        PlayerStatus.entries.forEach { status ->
            soundStopped(state = SampleData.playing.copy(status = status))
            assertInProgress()
        }
        compose.assertAccessible()
    }

    @Test
    fun withAnotherStationARecordingOrNothingLoadedItHasEnded() {
        compose.showHistory(graph, clock = clock)

        listOf(SampleData.connecting, SampleData.playingRecording, PlayerState()).forEach {
            soundStopped(state = it)
            assertEnded("17:50 - 18:29")
        }
    }

    /** At 5 minutes to the second playing still goes on with it, and after them no longer. */
    @Test
    fun itEndsByItselfOnceFiveMinutesHavePassed() {
        compose.showHistory(graph, clock = clock)
        soundStopped(ago = Duration.ofMinutes(5))
        assertInProgress()

        now += Duration.ofMinutes(1)
        compose.mainClock.advanceTimeBy(60_000)
        compose.waitForIdle()

        assertEnded("17:50 - 18:25")
    }

    /** A gap that is not positive, as after the clock was set back, never goes on with it. */
    @Test
    fun endedAheadOfTheClockItHasEnded() {
        compose.showHistory(graph, clock = clock)
        soundStopped(ago = Duration.ofMinutes(-1))

        assertEnded("17:50 - 18:31")
    }

    /**
     * After an import while the station plays, the session imported ended a moment ago and a new
     * one has the sound: only the new one, the station's last, is in progress, also once paused.
     */
    @Test
    fun onlyTheLastSessionOfTheStationIsInProgress() {
        putAnother(startedAt = now - Duration.ofSeconds(30), endedAt = null)
        compose.showHistory(graph, clock = clock)

        soundStopped(state = SampleData.playing)
        assertSpans("17:50 - 18:29 · 2 songs", "18:29 - now")

        runBlocking { graph.history.endSession(ANOTHER, now) }
        soundStopped()
        assertSpans("17:50 - 18:29 · 2 songs", "18:29 - now")
    }

    /**
     * After the clock was set back, the session with sound can start before one that ended since by
     * the clock: the one with sound alone is in progress. Paused, it is the other, the station's
     * last, that playing goes on with.
     */
    @Test
    fun afterTheClockWasSetBackOneSessionIsInProgress() {
        putAnother(startedAt = now - Duration.ofHours(1), endedAt = null)
        compose.showHistory(graph, clock = clock)

        soundStopped(state = SampleData.playing)
        assertSpans("17:50 - 18:29 · 2 songs", "17:30 - now")

        runBlocking { graph.history.endSession(ANOTHER, now) }
        soundStopped()
        assertSpans("17:50 - now · 2 songs", "17:30 - 18:30")
    }

    @Test
    @Config(qualifiers = "+w1000dp-h800dp")
    fun besideTheListOnlyTheLastSessionSaysNow() {
        putAnother(startedAt = now - Duration.ofSeconds(30), endedAt = null)
        soundStoppedBefore()
        compose.showHistory(graph, width = WidthClass.Expanded)
        compose.onNodeWithText("Today, 18:29 - now").assertIsDisplayed()

        compose.onNodeWithText("17:50 - 18:29 · 2 songs").performClick()

        compose.onNodeWithText("Today, 17:50 - 18:29").assertIsDisplayed()
    }

    /** The station's old sessions, which can no longer go on, read no time as it passes. */
    @Test
    fun oldSessionsOfTheStationReadTheClockNoMore() {
        val old = TestAppGraph()
        repeat(30) {
            val start = now - Duration.ofHours(it + 2L)
            old.history.put(another(100L + it, start, start + Duration.ofMinutes(30)))
        }
        old.player.state.value = SampleData.playing.copy(status = PlayerStatus.Paused)
        compose.showHistory(old, clock = clock)
        compose.waitForIdle()
        val before = reads

        now += Duration.ofMinutes(3)
        compose.mainClock.advanceTimeBy(3 * 60_000)
        compose.waitForIdle()

        assertEquals(before, reads)
    }

    private fun assertSpans(first: String, another: String) {
        compose.onNodeWithText(first).assertIsDisplayed()
        compose.onNodeWithText("$another · No song info").assertIsDisplayed()
    }

    /** A session on [session]'s station with no songs. */
    private fun another(id: Long, startedAt: Instant, endedAt: Instant?) =
        Session(id, session.station, startedAt, endedAt, songCount = 0, sentSongInfo = false)

    private fun putAnother(startedAt: Instant, endedAt: Instant?) =
        graph.history.put(another(ANOTHER, startedAt, endedAt))

    /** A screen reader hears "now", as while the station plays, and no Play button after it. */
    @Test
    fun pausedItReadsAsWhileItPlays() {
        compose.showHistory(graph, clock = clock)
        soundStopped()

        val stops = compose.screenReaderStops()
        val at =
            stops.indexOf(
                "Harbour Jazz, 17:50 - now · 2 songs {click: Show songs, long click: Select}",
            )
        assertTrue(stops.joinToString("\n"), at >= 0)
        assertTrue(stops[at + 1], stops[at + 1].startsWith("Quiet Hours Ambient, "))
    }

    /** Paused, its row can be selected and deleted, as every session whose sound has stopped. */
    @Test
    fun pausedItCanBeSelectedAndDeleted() {
        compose.showHistory(graph, clock = clock)
        soundStopped()

        compose.onNode(row).performTouchInput { longClick() }
        compose.onNode(row).assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
        assertEquals(scheme.secondaryContainer, rowColour())
        // Left out, with another selected, it keeps the playing highlight, its empty tick in the
        // highlight's own colour.
        compose.onNode(hasText("Quiet Hours Ambient") and hasClickAction()).performClick()
        compose.onNode(row).performClick()
        compose
            .onNode(row)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, false))
        assertEquals(scheme.primaryContainer, rowColour())
        assertEquals(scheme.onPrimaryContainer, tickColour())

        compose.onNode(hasContentDescription("Select all") and hasClickAction()).performClick()
        compose.onNodeWithText("4 selected").assertIsDisplayed()
    }

    /** Its sound comes back while it alone is selected: the selection ends, as if left out. */
    @Test
    fun withSoundAgainItLeavesTheSelectionWhichEnds() {
        compose.showHistory(graph, clock = clock)
        soundStopped()
        compose.onNode(row).performTouchInput { longClick() }
        compose.onNodeWithText("1 selected").assertIsDisplayed()

        soundComesBack()

        compose.onNodeWithText("1 selected").assertDoesNotExist()
        assertInProgress()
    }

    /** With another selected, that one stays, and Delete, already asking, counts it alone. */
    @Test
    fun withSoundAgainItIsNotCountedAmongThoseDeleted() {
        compose.showHistory(graph, clock = clock)
        soundStopped()
        compose.onNode(row).performTouchInput { longClick() }
        compose.onNode(hasText("Quiet Hours Ambient") and hasClickAction()).performClick()
        compose.onNode(hasContentDescription("Delete") and hasClickAction()).performClick()
        compose.onNodeWithText("Delete 2 items from listening history?").assertIsDisplayed()

        soundComesBack()

        compose.onNodeWithText("1 selected").assertIsDisplayed()
        compose.onNodeWithText("Delete 1 item from listening history?").assertIsDisplayed()
        compose.onNode(hasText("Delete") and hasAnyAncestor(isDialog())).performClick()
        compose.onNodeWithText("1 item deleted from listening history").assertIsDisplayed()
        assertInProgress()
    }

    @Test
    fun itsOwnPageSaysNowToo() {
        soundStoppedBefore()
        compose.showSession(graph, session.id)

        compose.onNodeWithText("Today, 17:50 - now").assertIsDisplayed()
        graph.player.state.value = SampleData.connecting
        compose.waitForIdle()
        compose.onNodeWithText("Today, 17:50 - 18:29").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "+w1000dp-h800dp")
    fun besideTheListItsSongsSayNowToo() {
        soundStoppedBefore()
        compose.showHistory(graph, width = WidthClass.Expanded)

        compose.onNodeWithText("17:50 - now · 2 songs").assertIsDisplayed()
        compose.onNodeWithText("Today, 17:50 - now").assertIsDisplayed()
    }

    /** As [soundStopped], before the page shows. */
    private fun soundStoppedBefore() {
        runBlocking { graph.history.endSession(session.id, now - Duration.ofMinutes(1)) }
        graph.player.state.value = SampleData.playing.copy(status = PlayerStatus.Paused)
    }

    private companion object {
        const val ANOTHER = 50L
    }
}

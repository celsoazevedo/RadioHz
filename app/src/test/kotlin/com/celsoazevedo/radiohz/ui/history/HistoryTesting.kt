package com.celsoazevedo.radiohz.ui.history

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.lifecycle.SavedStateHandle
import com.celsoazevedo.radiohz.data.HistoryRepository
import com.celsoazevedo.radiohz.data.StationRepository
import com.celsoazevedo.radiohz.data.db.StationDao
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.data.model.Track
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.ui.components.DeleteHistoryViewModel
import com.celsoazevedo.radiohz.ui.components.LocalWindowLayout
import com.celsoazevedo.radiohz.ui.components.TEST_CLOCK
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.format.LocalClock
import com.celsoazevedo.radiohz.ui.navigation.Features
import com.celsoazevedo.radiohz.ui.navigation.HistoryTab
import com.celsoazevedo.radiohz.ui.navigation.LocalFeatures
import com.celsoazevedo.radiohz.ui.navigation.LocalTabReselections
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.navigation.Tab
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import java.time.Clock
import java.time.Duration
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/** The test tag of what stands in for the Recordings tab's content. */
const val RECORDINGS_CONTENT = "recordings_content"

/**
 * A list that scrolls down, such as Listening's or Tracks': not the row of tabs' pages, which also
 * scrolls to an index, sideways.
 */
fun hasVerticalList(): SemanticsMatcher =
    hasScrollToIndexAction() and
        SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)

/** The tabs' pages side by side, which scroll sideways, a tab at a time. */
fun hasTabPages(): SemanticsMatcher =
    hasScrollToIndexAction() and
        SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange)

/**
 * What tells each of History's paged lists' queries from the others (HistoryDao), as the database
 * is sent them, with `?` for each value. The sessions' query counts each session's songs with a
 * condition on `t.session_id` too, so a session's songs are told by the value compared.
 */
object HistoryQueries {
    const val SESSIONS = "se.id AS session_id"
    const val TRACKS = "${StationDao.EDITS} ORDER BY t.played_at"
    const val SESSION_TRACKS = "WHERE t.session_id = ?"
}

/** A tab of the row, read by its title. */
fun hasTab(title: String): SemanticsMatcher =
    hasText(title) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

/**
 * Where the tabs' pages stand, as they tell accessibility services, in pages: 1 on the second tab,
 * 1.5 halfway from it to the third.
 */
fun ComposeTestRule.tabPagesAt(): Float {
    val node = onNode(hasTabPages()).fetchSemanticsNode()
    return node.config[SemanticsProperties.HorizontalScrollAxisRange].value() / node.size.width
}

/** What stands in for the Recordings tab's content: an empty box with [RECORDINGS_CONTENT]. */
val RecordingsStandIn: @Composable () -> Unit = {
    Box(Modifier.fillMaxSize().testTag(RECORDINGS_CONTENT))
}

/**
 * Shows the History page as the frame would, for [graph] with its history read from [history] and
 * its stations from [stations], opening on [tab] with Tracks filtered to [stationId], in a window
 * of [width], [short] when it is under 480 dp tall, with [recordings] under the Recordings tab, the
 * History and Recording switches read from [features] and the page told it was asked for again by
 * [reopened], with [reselections] sending the tabs tapped while their first page shows, as the
 * frame does, and the time read from [clock], and returns its view model.
 */
fun ComposeContentTestRule.showHistory(
    graph: TestAppGraph,
    navigator: Navigator = RecordingNavigator(),
    tab: HistoryTab = HistoryTab.Listening,
    stationId: String? = null,
    width: WidthClass = WidthClass.Compact,
    short: Boolean = false,
    style: SchemeStyle = SchemeStyle.Light,
    history: HistoryRepository = graph.history,
    stations: StationRepository = graph.stations,
    recordings: @Composable () -> Unit = RecordingsStandIn,
    deleteHistory: DeleteHistoryViewModel =
        DeleteHistoryViewModel(history, graph.recordings, graph.player),
    features: () -> Features = { Features() },
    reopened: Flow<Unit> = emptyFlow(),
    reselections: Flow<Tab> = emptyFlow(),
    clock: Clock = TEST_CLOCK,
): HistoryViewModel {
    val model = HistoryViewModel(history, stations, SavedStateHandle(), stationId)
    showComponents(style = style, logos = graph.logoStore, player = graph.player) {
        CompositionLocalProvider(
            LocalWindowLayout provides WindowLayout(width, short = short),
            LocalFeatures provides features(),
            LocalTabReselections provides reselections,
            LocalClock provides clock,
        ) {
            HistoryScreen(model, deleteHistory, navigator, tab, recordings, reopened = reopened)
        }
    }
    return model
}

/** Forty songs of a session of their own, "Song 1" the oldest: enough for Tracks to scroll. */
fun TestAppGraph.putManySongs() {
    val session = SampleData.sessionWithSongs
    val many =
        (1..40).map { n ->
            Track(
                id = 100L + n,
                playedAt = SampleData.NOW.minus(Duration.ofMinutes(400L - n)),
                song = Song("Artist $n - Song $n", "Artist $n", "Song $n"),
                stationName = session.station.name,
            )
        }
    history.put(session.copy(id = 50, songCount = many.size), many)
}

/**
 * Shows the page of the session with [sessionId] as the frame would, for [graph], in a window that
 * is [short] when it is under 480 dp tall.
 */
fun ComposeContentTestRule.showSession(
    graph: TestAppGraph,
    sessionId: Long,
    navigator: Navigator = RecordingNavigator(),
    style: SchemeStyle = SchemeStyle.Light,
    short: Boolean = false,
) {
    val model = SessionViewModel(graph.history, sessionId)
    showComponents(style = style, logos = graph.logoStore, player = graph.player) {
        CompositionLocalProvider(LocalWindowLayout provides WindowLayout(short = short)) {
            SessionScreen(model, navigator)
        }
    }
}

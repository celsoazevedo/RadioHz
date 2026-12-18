package com.celsoazevedo.radiohz.ui.history

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Session
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.data.model.Track
import com.celsoazevedo.radiohz.testing.PHONE_SYSTEM_BARS
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.assertScrollsClear
import com.celsoazevedo.radiohz.testing.setContentUnder
import com.celsoazevedo.radiohz.ui.FrameTags
import com.celsoazevedo.radiohz.ui.RadioHzApp
import com.celsoazevedo.radiohz.ui.navigation.Destination
import java.time.Duration
import java.util.Locale
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * On a short window, a phone held sideways, a session's header scrolls with its songs, so that the
 * songs can be reached however little height is left (docs/features/history.md, window sizes): in
 * the whole frame, with something playing and a phone's 48 dp navigation bar at the bottom, the
 * session's songs beside the list (891 by 411 dp, expanded) and on their own page (780 by 360 dp,
 * medium) scroll clear of the header and end above what is below them, at 100% and 200% text.
 */
@RunWith(AndroidJUnit4::class)
class HistoryShortWindowTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph()

    @Test
    @Config(qualifiers = "en-rGB-w891dp-h411dp")
    fun besideTheListTheSongsCanBeReached() = songsBesideTheList()

    @Test
    @Config(qualifiers = "en-rGB-w891dp-h411dp", fontScale = 2f)
    fun besideTheListTheSongsCanBeReachedAtLargeText() = songsBesideTheList()

    @Test
    @Config(qualifiers = "en-rGB-w780dp-h360dp")
    fun onTheirOwnPageTheSongsCanBeReached() = songsOnTheirOwnPage()

    @Test
    @Config(qualifiers = "en-rGB-w780dp-h360dp", fontScale = 2f)
    fun onTheirOwnPageTheSongsCanBeReachedAtLargeText() = songsOnTheirOwnPage()

    private fun songsBesideTheList() {
        show()
        compose.waitUntilAtLeastOneExists(hasText("Listen"), WAIT)
        compose.assertScrollsClear(hasTestTag(Destination.History().toString()), PHONE_SYSTEM_BARS)
        assertTheLastSongCanBeReached()
    }

    private fun songsOnTheirOwnPage() {
        show()
        compose.onNode(hasClickAction() and hasText("Session 1")).performClick()
        compose.waitUntilAtLeastOneExists(hasText("Listen"), WAIT)
        compose.assertScrollsClear(hasTestTag(Destination.Session(1).toString()), PHONE_SYSTEM_BARS)
        assertTheLastSongCanBeReached()
    }

    /** The songs' list scrolls to the oldest song, which then shows. */
    private fun assertTheLastSongCanBeReached() {
        compose
            .onNode(hasVerticalList() and hasAnyDescendant(hasText("Listen")))
            .performScrollToNode(hasText("Song 1"))
        compose.onNodeWithText("Song 1").assertIsDisplayed()
    }

    /**
     * Shows the app on History, with something playing, sessions enough to scroll and the newest,
     * Session 1, with [SONGS] songs.
     */
    private fun show() {
        (1..SONGS).forEach { n ->
            val startedAt = SampleData.NOW.minus(Duration.ofHours(n.toLong()))
            val station =
                SampleData.harbourJazz.copy(
                    id = "0a1b2c3d-0000-4000-8000-%012d".format(Locale.ROOT, n),
                    name = "Session $n",
                )
            graph.stations.put(station)
            val tracks =
                if (n != 1) emptyList()
                else
                    (1..SONGS).map {
                        Track(
                            id = it.toLong(),
                            playedAt = startedAt.plus(Duration.ofMinutes(it.toLong())),
                            song = Song("Artist - Song $it", artist = "Artist", title = "Song $it"),
                            stationName = station.name,
                        )
                    }
            graph.history.put(
                Session(
                    id = n.toLong(),
                    station = station,
                    startedAt = startedAt,
                    endedAt = startedAt.plus(Duration.ofMinutes(50)),
                    songCount = tracks.size,
                    sentSongInfo = true,
                ),
                tracks,
            )
        }
        graph.player.state.value = SampleData.playing
        compose.setContentUnder(PHONE_SYSTEM_BARS) { RadioHzApp(graph) }
        compose
            .onNode(
                hasText("History") and
                    hasClickAction() and
                    hasAnyAncestor(hasTestTag(FrameTags.RAIL)),
            )
            .performClick()
        compose.waitUntilAtLeastOneExists(hasText("Session 1"), WAIT)
    }

    private companion object {
        const val SONGS = 30
        const val WAIT = 5_000L
    }
}

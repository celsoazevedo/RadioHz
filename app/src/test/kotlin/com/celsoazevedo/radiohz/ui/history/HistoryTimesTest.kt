package com.celsoazevedo.radiohz.ui.history

import android.content.res.Configuration
import android.text.TextUtils
import android.view.View
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.data.model.Track
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.format.TimeFormats
import com.celsoazevedo.radiohz.ui.format.rememberTimeFormats
import com.celsoazevedo.radiohz.ui.navigation.HistoryTab
import com.celsoazevedo.radiohz.ui.theme.Dimens
import java.time.Duration
import java.time.Instant
import java.util.Locale
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings

/**
 * The songs' titles start at one edge, whatever the width of the times before them
 * (docs/features/history.md, Tracks): in 12 and 24-hour times, every language and its digits, right
 * to left and at 200% text, with no more room than the widest time takes.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h3000dp-xxhdpi")
class HistoryTimesTest {
    private val compose = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    /** A song in each hour of the day, at minutes that hold every digit, the newest first. */
    private val songs =
        List(24) { hour ->
                Track(
                    id = hour + 1L,
                    playedAt =
                        Instant.parse("2026-12-05T00:00:00Z").plus(Duration.ofMinutes(hour * 67L)),
                    song = Song("A - Song $hour", "A", "Song $hour"),
                    stationName = "FIP",
                )
            }
            .reversed()

    /** The bounds of the text [text], in pixels. */
    private fun bounds(text: String): Rect =
        compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    /** Where the titles [titles] start: their left edges, or right edges when [rtl]. */
    private fun starts(titles: List<String>, rtl: Boolean = false): Set<Float> =
        titles.map { bounds(it).run { if (rtl) right else left } }.toSet()

    private fun assertOneEdgeInEveryLanguage() {
        var locale by mutableStateOf(Locale.UK)
        lateinit var formats: TimeFormats
        val rows = flowOf(PagingData.from(songs))
        compose.showComponents {
            key(locale) {
                val configuration = Configuration(LocalConfiguration.current)
                configuration.setLocale(locale)
                CompositionLocalProvider(
                    LocalConfiguration provides configuration,
                    LocalLayoutDirection provides
                        if (isRtl(locale)) LayoutDirection.Rtl else LayoutDirection.Ltr,
                ) {
                    formats = rememberTimeFormats()
                    TrackList(rows.collectAsLazyPagingItems(), LazyListState())
                }
            }
        }
        val gap = with(compose.density) { Dimens.rowGap.toPx() }
        val spare = with(compose.density) { 2.sp.toPx() }
        for (tag in LANGUAGES) for (is24Hour in listOf(true, false)) {
            ShadowSettings.set24HourTimeFormat(is24Hour)
            // Drawn anew, so that the hour setting is read again.
            locale = Locale.ROOT
            compose.waitForIdle()
            locale = Locale.forLanguageTag(tag)
            compose.waitForIdle()

            val rtl = isRtl(locale)
            val case = "$tag, ${if (is24Hour) 24 else 12}-hour"
            val start = starts(songs.map { it.song.title!! }, rtl)
            assertEquals("$case: $start", 1, start.size)
            // The widest time ends the gap before the titles, so none is cut or runs under a title
            // and no room is wasted; 2 sp more at most, for Burmese, whose figures differ in
            // width, so that a time none of the songs has can be a little wider than theirs.
            val timesEnd =
                songs
                    .map { bounds(formats.time(it.playedAt)) }
                    .run { if (rtl) minOf { it.left } else maxOf { it.right } }
            val room = if (rtl) timesEnd - start.single() else start.single() - timesEnd
            assertTrue("$case: $room", room in gap - 1..gap + spare)
            compose.assertNoTextCutOff()
        }
    }

    private fun isRtl(locale: Locale) =
        TextUtils.getLayoutDirectionFromLocale(locale) == View.LAYOUT_DIRECTION_RTL

    @Test fun everyTitleStartsAtOneEdgeInEveryLanguage() = assertOneEdgeInEveryLanguage()

    @Test
    @Config(fontScale = 2f)
    fun atLargeTextEveryTitleStartsAtOneEdgeInEveryLanguage() = assertOneEdgeInEveryLanguage()

    /** "9:05 AM" and "12:41 PM", in Tracks and on their session's page. */
    private fun twoSongs(): TestAppGraph {
        val graph = TestAppGraph()
        val session = SampleData.sessionWithSongs.copy(songCount = 2)
        graph.history.put(
            session,
            listOf(
                Track(
                    1,
                    Instant.parse("2026-12-06T12:41:00Z"),
                    Song("A - Late", "A", "Late"),
                    "FIP",
                ),
                Track(
                    2,
                    Instant.parse("2026-12-06T09:05:00Z"),
                    Song("A - Early", "A", "Early"),
                    "FIP",
                ),
            ),
        )
        return graph
    }

    private fun assertTwoSongsLineUp() {
        val starts = starts(listOf("Early", "Late"))
        assertEquals("$starts", 1, starts.size)
    }

    @Test
    fun theTitlesInTracksLineUp() {
        ShadowSettings.set24HourTimeFormat(false)
        compose.showHistory(twoSongs(), tab = HistoryTab.Tracks)
        assertTwoSongsLineUp()
    }

    @Test
    fun theTitlesOnASessionsPageLineUp() {
        ShadowSettings.set24HourTimeFormat(false)
        compose.showSession(twoSongs(), SampleData.sessionWithSongs.id)
        assertTwoSongsLineUp()
    }

    private companion object {
        /** The app's languages, and others for their digits and for their times of day in words. */
        val LANGUAGES =
            listOf("en-GB", "en-US", "ar", "ar-EG", "de", "es", "es-419", "fa", "fr", "hi", "id") +
                listOf("it", "he", "ja", "nl", "pl", "pt-PT", "pt-BR", "ru", "tr", "uk", "zh-CN") +
                listOf("zh-TW", "bg", "bn", "ca", "cs", "da", "el", "fi", "fil", "hr", "hu", "ko") +
                listOf("nb", "ro", "sk", "sr", "sr-Latn", "sv", "th", "ur", "vi") +
                listOf("am", "mr", "my", "ne", "ta") +
                listOf("ar-XB", "en-XA")
    }
}

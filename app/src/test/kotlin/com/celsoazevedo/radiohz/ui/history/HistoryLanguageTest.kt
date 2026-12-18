package com.celsoazevedo.radiohz.ui.history

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Session
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.data.model.Track
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.assertNoWordBroken
import com.celsoazevedo.radiohz.testing.string
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.format.isolated
import com.celsoazevedo.radiohz.ui.navigation.HistoryTab
import java.time.Duration
import java.time.Instant
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * History in any language (docs/text.md, translation): in the pseudo-locales, long accented text
 * (en-XA) and right to left (ar-XB), every screen lays out with nothing cut off and no word broken,
 * on a small phone and beside the list; and a line that joins names keeps their order whatever
 * their script.
 */
@RunWith(AndroidJUnit4::class)
class HistoryLanguageTest {
    private val compose = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()

    /** Nothing cut off, every target large enough, no word broken. */
    private fun assertLaysOut() {
        compose.assertAccessible()
        compose.assertNoWordBroken()
    }

    @Test
    @Config(qualifiers = "en-rXA-w360dp-h640dp-xxhdpi")
    fun longTextListening() {
        compose.showHistory(graph)
        // The pseudo-locale is in use: the tab's name is not the English one.
        compose.onNode(hasText("Listening")).assertDoesNotExist()
        assertLaysOut()
    }

    @Test
    @Config(qualifiers = "en-rXA-w360dp-h640dp-xxhdpi")
    fun longTextTracksFiltered() {
        compose.showHistory(graph, tab = HistoryTab.Tracks, stationId = SampleData.harbourJazz.id)
        assertLaysOut()
    }

    @Test
    @Config(qualifiers = "en-rXA-w360dp-h640dp-xxhdpi")
    fun longTextTracksFilteredEmpty() {
        compose.showHistory(graph, tab = HistoryTab.Tracks, stationId = SampleData.quietHours.id)
        assertLaysOut()
    }

    @Test
    @Config(qualifiers = "en-rXA-w360dp-h640dp-xxhdpi")
    fun longTextSession() {
        compose.showSession(graph, SampleData.sessionWithSongs.id)
        assertLaysOut()
    }

    @Test
    @Config(qualifiers = "en-rXA-w840dp-h610dp-xxhdpi")
    fun longTextBesideTheList() {
        compose.showHistory(graph, width = WidthClass.Expanded)
        assertLaysOut()
    }

    @Test
    @Config(qualifiers = "ar-rXB-w360dp-h640dp-xxhdpi")
    fun rightToLeftListening() {
        compose.showHistory(graph)
        compose.onNode(hasText("Listening")).assertDoesNotExist()
        assertLaysOut()
    }

    @Test
    @Config(qualifiers = "ar-rXB-w360dp-h640dp-xxhdpi")
    fun rightToLeftTracksFiltered() {
        compose.showHistory(graph, tab = HistoryTab.Tracks, stationId = SampleData.harbourJazz.id)
        assertLaysOut()
    }

    @Test
    @Config(qualifiers = "ar-rXB-w360dp-h640dp-xxhdpi")
    fun rightToLeftSession() {
        compose.showSession(graph, SampleData.sessionWithSongs.id)
        assertLaysOut()
    }

    @Test
    @Config(qualifiers = "ar-rXB-w840dp-h610dp-xxhdpi")
    fun rightToLeftBesideTheList() {
        compose.showHistory(graph, width = WidthClass.Expanded)
        assertLaysOut()
    }

    // Names in another script.

    @Test
    @Config(qualifiers = "en-rGB-w411dp-h891dp-xxhdpi")
    fun onAnEnglishPageAnArabicArtistStaysBeforeItsStation() {
        compose.showHistory(
            withSong(artist = ARABIC_ARTIST, station = "FIP"),
            tab = HistoryTab.Tracks,
        )

        val line = layoutOf(ARABIC_ARTIST)
        assertEquals(ResolvedTextDirection.Ltr, line.getParagraphDirection(0))
        assertTrue("The artist is left of the station", line.leftOf(ARABIC_ARTIST, "FIP"))
    }

    /**
     * In Arabic, which the app falls back to English for: the line's resource has no letters, as
     * its translation would not, so only the names could set its direction. (ar-XB marks every part
     * of every resource as right to left.)
     */
    @Test
    @Config(qualifiers = "ar-rEG-w411dp-h891dp-xxhdpi")
    fun onARightToLeftPageAnEnglishArtistStaysBeforeItsStation() {
        compose.showHistory(
            withSong(artist = "Khruangbin", station = "FIP"),
            tab = HistoryTab.Tracks,
        )

        val line = layoutOf("Khruangbin")
        assertEquals(ResolvedTextDirection.Rtl, line.getParagraphDirection(0))
        assertTrue("The artist is right of the station", line.leftOf("FIP", "Khruangbin"))
    }

    /**
     * The play and copy buttons' labels set the station's name and the song's title apart, so that
     * an Arabic name leaves an English label left to right (docs/text.md, translation).
     */
    @Test
    @Config(qualifiers = "en-rGB-w411dp-h891dp-xxhdpi")
    fun onAnEnglishPageAnArabicStationAndSongAreIsolatedInTheirLabels() {
        compose.showHistory(withSong(artist = "Khruangbin", station = ARABIC_STATION, ARABIC_TITLE))

        val uk = Locale.UK
        compose.onNodeWithContentDescription("Play ${isolated(ARABIC_STATION, uk)}").assertExists()
        compose.onNodeWithText("Tracks").performClick()
        compose.onNodeWithContentDescription("Copy ${isolated(ARABIC_TITLE, uk)}").assertExists()
    }

    /** In Arabic every name in a label is set apart, an English one too. */
    @Test
    @Config(qualifiers = "ar-rEG-w411dp-h891dp-xxhdpi")
    fun onARightToLeftPageAnEnglishStationAndSongAreIsolatedInTheirLabels() {
        compose.showHistory(withSong(artist = "Khruangbin", station = "FIP", title = "Low Tide"))

        val arabic = Locale.forLanguageTag("ar-EG")
        compose
            .onNodeWithContentDescription(
                string(R.string.history_play_station, isolated("FIP", arabic)),
            )
            .assertExists()
        compose.onNodeWithText(string(R.string.history_tab_tracks)).performClick()
        compose
            .onNodeWithContentDescription(
                string(R.string.history_copy_song, isolated("Low Tide", arabic)),
            )
            .assertExists()
    }

    // Times and days. The clock is at SampleData.NOW, Sunday 6 December 2026 at 18:30 UTC.

    @Test
    @Config(qualifiers = "en-rGB-w411dp-h891dp-xxhdpi")
    fun aSessionStartedYesterdayIsUnderYesterdayAndReadsNow() {
        val graph = TestAppGraph()
        graph.history.put(session(1, at("2026-12-05T23:50:00Z"), end = null))
        compose.showHistory(graph)

        compose.onNodeWithText("Yesterday").assertIsDisplayed()
        compose.onNodeWithText("23:50 - now").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "en-rGB-w411dp-h891dp-xxhdpi")
    fun aSessionThatCrossesMidnightIsUnderTheDayItStarted() {
        val crossing = session(1, at("2026-12-04T23:30:00Z"), at("2026-12-05T00:40:00Z"))
        val song = Track(1, at("2026-12-05T00:10:00Z"), Song("A - Late", "A", "Late"), "FIP")
        val graph = TestAppGraph()
        graph.history.put(crossing.copy(songCount = 1), listOf(song))

        compose.showHistory(graph)
        compose.onNodeWithText("Fri 4 Dec").assertIsDisplayed()
        compose.onNodeWithText("23:30 - 00:40 · 1 song").assertIsDisplayed()

        // Its song, heard after midnight, is under the day it was heard.
        compose.onNodeWithText("Tracks").performClick()
        compose.onNodeWithText("Yesterday").assertIsDisplayed()
        compose.onNode(hasText("00:10") and hasText("Late")).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "en-rGB-w411dp-h891dp-xxhdpi")
    fun aSessionThatCrossesMidnightGivesTheDayItStartedOnItsPage() {
        val graph = TestAppGraph()
        graph.history.put(session(1, at("2026-12-04T23:30:00Z"), at("2026-12-05T00:40:00Z")))

        compose.showSession(graph, 1)
        compose.onNodeWithText("Fri 4 Dec, 23:30 - 00:40").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "en-rGB-w411dp-h891dp-xxhdpi")
    fun aSessionFromAnotherYearGivesTheYear() {
        val graph = TestAppGraph()
        graph.history.put(session(1, at("2025-12-29T18:00:00Z"), at("2025-12-29T19:00:00Z")))
        compose.showHistory(graph)

        compose.onNodeWithText("Mon, 29 Dec 2025").assertIsDisplayed()
    }

    /** The span and the count in the locale's own digits, each from its formatter. */
    @Test
    @Config(qualifiers = "ar-rEG-w411dp-h891dp-xxhdpi")
    fun theSessionLineUsesTheLocalesDigits() {
        val graph = TestAppGraph()
        val start = at("2026-12-06T13:30:00Z")
        val songs = List(7) { Track(it + 1L, start, Song("A - B", "A", "B"), "FIP") }
        graph.history.put(
            session(1, start, at("2026-12-06T14:30:00Z")).copy(songCount = 7),
            songs,
        )
        compose.showHistory(graph)

        // 12-hour, as Arabic in Egypt has it: "1:30 pm - 2:30 pm · 7 songs", with the Arabic
        // plural for 3 to 10, and the Arabic script's separator.
        compose.onNodeWithText("١:٣٠ م - ٢:٣٠ م • ٧ أغانٍ").assertIsDisplayed()
    }

    private fun at(time: String) = Instant.parse(time)

    private fun session(id: Long, start: Instant, end: Instant?) =
        Session(
            id = id,
            station = SampleData.harbourJazz,
            startedAt = start,
            endedAt = end,
            songCount = 0,
            sentSongInfo = true,
        )

    /** A graph whose history is one song, [title] by [artist], heard on [station]. */
    private fun withSong(artist: String, station: String, title: String = "Song"): TestAppGraph {
        val graph = TestAppGraph()
        val session =
            Session(
                id = 100,
                station = SampleData.harbourJazz.copy(name = station),
                startedAt = SampleData.NOW.minus(Duration.ofMinutes(30)),
                endedAt = SampleData.NOW.minus(Duration.ofMinutes(10)),
                songCount = 1,
                sentSongInfo = true,
            )
        val song = Song("$artist - $title", artist = artist, title = title)
        val track = Track(100, SampleData.NOW.minus(Duration.ofMinutes(20)), song, station)
        graph.history.put(session, listOf(track))
        return graph
    }

    /** The text layout of the line that contains [text]. */
    private fun layoutOf(text: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        val node =
            compose
                .onNode(hasText(text, substring = true), useUnmergedTree = true)
                .fetchSemanticsNode()
        assertTrue(node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(results))
        return results.single()
    }

    /** Whether [first] is drawn left of [second] in this line. */
    private fun TextLayoutResult.leftOf(first: String, second: String): Boolean {
        val text = layoutInput.text.text
        val a = getBoundingBox(text.indexOf(first)).left
        val b = getBoundingBox(text.indexOf(second)).left
        return a < b
    }

    private companion object {
        const val ARABIC_ARTIST = "عمرو دياب"
        const val ARABIC_STATION = "راديو المدينة"
        const val ARABIC_TITLE = "تملي معاك"
    }
}

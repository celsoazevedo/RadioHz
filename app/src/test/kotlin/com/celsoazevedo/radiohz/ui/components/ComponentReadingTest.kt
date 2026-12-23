package com.celsoazevedo.radiohz.ui.components

import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.celsoazevedo.radiohz.testing.screenReaderStops
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import org.robolectric.annotation.Config

/**
 * What TalkBack gets from every component in each of its states, stop by stop
 * (`screenReaderStops`): each clickable says what it does and to what, a row reads as one item with
 * its own buttons after it, states are spoken, headings are headings, nothing decorative is read
 * and nothing is read twice.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(qualifiers = "en-rGB-w360dp-h800dp-xhdpi")
class ComponentReadingTest(private val case: Case) {
    @get:Rule val compose = createComposeRule()

    @Test
    fun readsAsItShould() {
        compose.showComponents { case.content() }

        assertEquals(READINGS.getValue(case.toString()), compose.screenReaderStops())
    }

    companion object {
        @JvmStatic @Parameters(name = "{0}") fun cases(): List<Array<Any>> = componentParameters()

        private const val LONG_NAME =
            "The Northern Valleys Community Broadcasting Association Evening Service for Late " +
                "Listeners and Night Workers"

        /** What each case of [componentCases] reads, by its name. */
        private val READINGS: Map<String, List<String>> =
            mapOf(
                "station row" to
                    listOf(
                        "Harbour Jazz, Bristol · jazz · swing, MP3, 128 kbps {click: Play}",
                        "Remove Harbour Jazz from favourites [button] {click}",
                    ),
                "station row, long name, no logo" to
                    listOf(
                        "$LONG_NAME, Yukon · community · variety, MP3, 192 kbps {click: Play}",
                        "Add $LONG_NAME to favourites [button] {click}",
                    ),
                "station row, right to left, no place" to
                    listOf(
                        "راديو المدينة, Egypt · arabic · music, AAC, 96 kbps {click: Play}",
                        "Remove \u2068راديو المدينة\u2069 from favourites [button] {click}",
                    ),
                "station row, unknown format, heart not known" to
                    listOf("Riverside Classical, Porto · classical {click: Play}"),
                "station row, playing, with press and hold" to
                    listOf(
                        "Harbour Jazz, Playing now {click: Play, long click: Open the menu}",
                        "Remove Harbour Jazz from favourites [button] {click}",
                    ),
                "list row, accent, clickable" to
                    listOf(
                        "Harbour Jazz, 17:50 - now · 2 songs {click}",
                        "Share Harbour Jazz [button] {click}",
                    ),
                "list row, selected" to listOf("FIP, 18:20 - 19:05 · 7 songs [selected] {click}"),
                "list row, long text, with press and hold" to
                    listOf(
                        "$LONG_NAME, Today, 16:30 · 2:13:02 · 191MB · $LONG_NAME " +
                            "{click, long click: Open the menu}",
                    ),
                "list row with a copy button" to
                    listOf(
                        "Low Tide, Blue Pier Quartet · Harbour Jazz",
                        "Copy Low Tide [button] {click}",
                    ),
                "choice rows" to
                    listOf(
                        "Automatic, Portugal [radio button, selected] {click}",
                        "France [radio button, not selected] {click}",
                    ),
                "tile, playing" to listOf("$LONG_NAME [Playing now] {click: Play, long click}"),
                "tile" to listOf("راديو المدينة {click: Play}"),
                "mini player, playing" to
                    listOf(
                        "Harbour Jazz, Blue Pier Quartet · Low Tide {click: Open the player}",
                        "Pause [button] {click}",
                    ),
                "mini player, connecting" to
                    listOf("Meadow Talk {click: Open the player}", "Pause [button] {click}"),
                "mini player, paused, no song info" to
                    listOf(
                        "Quiet Hours Ambient, No song info {click: Open the player}",
                        "Play [button] {click}",
                    ),
                "mini player, recording" to
                    listOf(
                        "Harbour Jazz, Blue Pier Quartet · Low Tide, Recording · 12:48 {click: Open the player}",
                        "Pause [button] {click}",
                    ),
                "mini player, saved recording" to
                    listOf(
                        "راديو المدينة, Saved recording · Today, 16:30 {click: Open the player}",
                        "Pause [button] {click}",
                    ),
                "mini player, error" to
                    listOf(
                        "Quiet Hours Ambient, No song info {click: Open the player}",
                        "Play [button] {click}",
                    ),
                "mini player, long name and song, recording for hours" to
                    listOf(
                        "$LONG_NAME, Karim Haddad · A Very Long Song Title That Goes On Well Past " +
                            "the Width of Any Phone Screen, Recording · 10:02:00 {click: Open the player}",
                        "Pause [button] {click}",
                    ),
                "mini player, right-to-left name and song, recording" to
                    listOf(
                        "راديو المدينة, \u2068كريم حداد\u2069 · \u2068أغنية الصباح\u2069, Recording · 1:00 {click: Open the player}",
                        "Pause [button] {click}",
                    ),
                "playing line, moving" to emptyList(),
                "playing line, still" to emptyList(),
                "recording label" to listOf("Recording · 12:48 · 12MB"),
                "recording label, contained" to listOf("Recording · 12:48"),
                "filled play or pause button, play, the player's pill" to
                    listOf("Play [button] {click}"),
                "filled play or pause button, pause" to listOf("Pause [button] {click}"),
                "skip buttons, tonal rounded squares, disabled and enabled" to
                    listOf(
                        "Back 10 seconds [button] {click}",
                        "Forward 10 seconds [button] {click}",
                    ),
                "total card" to
                    listOf(
                        "232MB, 5 files · 2\u00A0hrs",
                        "Music/RadioHz, 41GB free [button] {click: Open the folder}",
                    ),
                "total card, free space not known" to
                    listOf(
                        "12MB, 1 file · 12\u00A0mins",
                        "Music/RadioHz [button] {click: Open the folder}",
                    ),
                "page header" to listOf("Favourites [heading]", "More options [button] {click}"),
                "page header with an action" to
                    listOf(
                        "History [heading]",
                        "Search [button] {click}",
                        "More options [button] {click}",
                    ),
                "sub-page header" to listOf("Back [button] {click}", "Appearance [heading]"),
                "section header" to listOf("Popular worldwide [heading] {click: Show all}"),
                "group header" to listOf("Yesterday [heading]"),
                "shortcut with a flag" to listOf("Portugal [button] {click}"),
                "shortcut" to listOf("Jazz [button] {click}"),
                "shortcut row" to
                    listOf("Pop", "Rock", "News").map {
                        "$it [button] {click}"
                    },
                "removable chip" to listOf("$LONG_NAME [button] {click: Clear filter}"),
                "page tabs" to
                    listOf(
                        "Listening [tab, not selected] {click}",
                        "Tracks [tab, selected] {click}",
                        "Recordings [tab, not selected] {click}",
                    ),
                "sort line" to
                    listOf(
                        "Sort: Your order [button] {click}",
                        "12 stations",
                        "Show as grid [button] {click}",
                    ),
                "switch row, on, with a description" to
                    listOf("Pure black, Black backgrounds when dark [switch, on] {click}"),
                "switch row, off" to listOf("Pure black [switch, off] {click}"),
                "choice button group" to
                    listOf(
                        "System [radio button, not selected] {click}",
                        "Light [radio button, not selected] {click}",
                        "Dark [radio button, selected] {click}",
                    ),
                "favourite button" to listOf("Add to favourites [button] {click}"),
                "favourite button, naming the station" to
                    listOf("Remove FIP from favourites [button] {click}"),
                "copy button" to listOf("Copy Low Tide [button] {click}"),
                "dialog" to
                    listOf(
                        "Stop the recording? [heading]",
                        "The recording in progress will stop. Its file will be kept.",
                        "Cancel [button] {click}",
                        "Exit [button] {click}",
                    ),
                "confirm dialog" to
                    listOf(
                        "Clear listening history? [heading]",
                        "Tracks, favourites, recordings and settings will be kept.",
                        "Cancel [button] {click}",
                        "Clear [button] {click}",
                    ),
                "choice dialog" to
                    listOf(
                        "Keep history [heading]",
                        "Forever [radio button, not selected] {click}",
                        "1 year [radio button, selected] {click}",
                        "6 months [radio button, not selected] {click}",
                        "Cancel [button] {click}",
                    ),
                "checkbox dialog" to
                    listOf(
                        "Delete history [heading]",
                        "Listening history [checkbox, checked] {click}",
                        "Tracks [checkbox, not checked] {click}",
                        "Recordings [checkbox, checked] {click}",
                        "Cancel [button] {click}",
                        "Delete [button] {click}",
                    ),
                "menu" to
                    listOf(
                        "More options [button] {click}",
                        "Add a station {click}",
                        "Alarms {click}",
                        "Settings {click}",
                        "Help {click}",
                        "About {click}",
                        "Exit {click}",
                    ),
                "menu of a row's own" to listOf("Open with another app {click}", "Delete {click}"),
                "more options button" to listOf("More options [button] {click}"),
                "more options button, naming the item" to
                    listOf("More options for Low Tide [button] {click}"),
                "loading" to listOf("Loading [busy]"),
                "empty" to listOf("No favourites yet [live]"),
                "empty, with detail" to
                    listOf("Nothing is playing [live]", "Choose a station to start listening."),
                "error" to listOf("Could not load stations [live]", "Retry [button] {click}"),
                "error, naming what it retries" to
                    listOf(
                        "Could not load stations [live]",
                        "Retry Popular in Portugal [button] {click}",
                    ),
                "could not update" to listOf("Could not update", "Retry [button] {click}"),
                "could not update, naming what it retries" to
                    listOf("Could not update", "Retry Jazz [button] {click}"),
                "could not load more, naming what it retries" to
                    listOf("Could not load more [live]", "Retry Listening [button] {click}"),
            )
    }
}

package com.celsoazevedo.radiohz.ui

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.playback.RingingAlarm
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The frame in each window size, with nothing playing and with a station playing and recording,
 * over the Stations page with its sections loaded. Baselines live in src/test/screenshots;
 * ./gradlew check compares against them and ./gradlew recordRoborazziFossDebug records them again.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-mdpi")
class RadioHzAppScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph()

    private fun capture(name: String, playing: Boolean = true, openPlayer: Boolean = false) {
        graph.withHomeSections()
        if (playing) {
            graph.player.state.value = SampleData.recording
            graph.player.progress.value = SampleData.recordingProgress
        }
        compose.setContent { RadioHzApp(graph) }
        // The home page read: its first country, which only it shows.
        compose.waitUntilAtLeastOneExists(hasText("United Kingdom"), 5_000)
        if (openPlayer) compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()
        compose.onRoot().captureRoboImage("frame/$name.png")
    }

    @Test fun compactNothingPlaying() = capture("compact_nothing_playing", playing = false)

    /** An export under way: its line along the bottom bar's top edge, under the mini player. */
    @Test fun compactExporting() = exporting { capture("compact_exporting") }

    /** An export under way beside the rail: its line at the top of the pages. */
    @Test
    @Config(qualifiers = "en-rGB-w700dp-h1000dp")
    fun mediumExporting() = exporting { capture("medium_exporting") }

    /** Runs [block] while an export of the backup is held at 45%. */
    private fun exporting(block: () -> Unit) {
        val scope = CoroutineScope(Dispatchers.IO)
        val hold = graph.backup.runningExport(scope, 45)
        try {
            block()
        } finally {
            hold.complete(Unit)
            scope.cancel()
        }
    }

    @Test fun compactPlaying() = capture("compact_playing")

    @Test
    fun compactPlayingDark() {
        graph.settings.settings.value = Settings(mode = Mode.Dark)
        capture("compact_playing_dark")
    }

    @Test
    fun compactPlayingPureBlack() {
        graph.settings.settings.value = Settings(mode = Mode.Dark, pureBlack = true)
        capture("compact_playing_black")
    }

    @Test @Config(fontScale = 2f) fun compactPlayingLargeText() = capture("compact_playing_200")

    @Test
    @Config(qualifiers = "+ldrtl")
    fun compactPlayingRightToLeft() = capture("compact_playing_rtl")

    /** An alarm ringing over the page, and over Now playing, whose colour goes on behind it. */
    @Test fun compactRinging() = ringing("compact_ringing")

    @Test
    fun compactRingingDark() {
        graph.settings.settings.value = Settings(mode = Mode.Dark)
        ringing("compact_ringing_dark")
    }

    @Test fun compactRingingPlayer() = ringing("compact_ringing_player", openPlayer = true)

    @Test
    fun compactRingingPlayerDark() {
        graph.settings.settings.value = Settings(mode = Mode.Dark)
        ringing("compact_ringing_player_dark", openPlayer = true)
    }

    /** One from Try it, which cannot be snoozed. */
    @Test
    fun compactRingingTrial() = ringing("compact_ringing_trial", openPlayer = true, trial = true)

    @Test @Config(fontScale = 2f) fun compactRingingLargeText() = ringing("compact_ringing_200")

    @Test
    @Config(qualifiers = "+ldrtl")
    fun compactRingingRightToLeft() = ringing("compact_ringing_rtl")

    @Test @Config(qualifiers = "en-rGB-w891dp-h411dp") fun shortRinging() = ringing("short_ringing")

    @Test
    @Config(qualifiers = "en-rGB-w700dp-h1000dp")
    fun mediumRingingPlayer() = ringing("medium_ringing_player", openPlayer = true)

    private fun ringing(name: String, openPlayer: Boolean = false, trial: Boolean = false) {
        val station = SampleData.harbourJazz
        val alarm = Alarm(stationId = station.id, hour = 7, minute = 0)
        graph.alarmControls.ringing.value =
            RingingAlarm(alarm, station, phoneSound = false, trial = trial)
        capture(name, openPlayer = openPlayer)
    }

    @Test
    @Config(qualifiers = "en-rGB-w700dp-h1000dp")
    fun mediumNothingPlaying() = capture("medium_nothing_playing", playing = false)

    @Test
    @Config(qualifiers = "en-rGB-w700dp-h1000dp")
    fun mediumPlaying() = capture("medium_playing")

    @Test
    @Config(qualifiers = "+ldrtl-w700dp-h1000dp")
    fun mediumPlayingRightToLeft() = capture("medium_playing_rtl")

    @Test
    @Config(qualifiers = "en-rGB-w1280dp-h800dp")
    fun expandedNothingPlaying() = capture("expanded_nothing_playing", playing = false)

    @Test
    @Config(qualifiers = "en-rGB-w1280dp-h800dp")
    fun expandedPlaying() = capture("expanded_playing")

    /** The narrowest window with the pane, Material 3's large width class. */
    @Test
    @Config(qualifiers = "en-rGB-w1200dp-h800dp")
    fun largeNarrowPlaying() = capture("large_narrow_playing")

    /** Expanded at its narrowest, and not short: no pane, the mini player instead. */
    @Test
    @Config(qualifiers = "en-rGB-w840dp-h610dp")
    fun expandedNarrowPlaying() = capture("expanded_narrow_playing")

    /** A foldable open: too narrow for the pane, so Now playing is a page beside the rail. */
    @Test
    @Config(qualifiers = "en-rGB-w840dp-h900dp")
    fun expandedNarrowNowPlaying() = capture("expanded_narrow_now_playing", openPlayer = true)

    @Test
    @Config(qualifiers = "en-rGB-w840dp-h900dp", fontScale = 2f)
    fun expandedNarrowNowPlayingLargeText() =
        capture("expanded_narrow_now_playing_200", openPlayer = true)

    @Test @Config(qualifiers = "en-rGB-w720dp-h340dp") fun shortPlaying() = capture("short_playing")

    /** A phone held sideways, wide enough to be expanded: the mini player, and no pane. */
    @Test
    @Config(qualifiers = "en-rGB-w915dp-h412dp")
    fun sidewaysPlaying() = capture("sideways_playing")

    @Test
    @Config(qualifiers = "en-rGB-w915dp-h412dp")
    fun sidewaysNowPlaying() = capture("sideways_now_playing", openPlayer = true)

    @Test
    @Config(qualifiers = "en-rGB-w800dp-h360dp", fontScale = 2f)
    fun sidewaysNowPlayingLargeText() = capture("sideways_now_playing_200", openPlayer = true)
}

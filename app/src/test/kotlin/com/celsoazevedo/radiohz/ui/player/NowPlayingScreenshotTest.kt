package com.celsoazevedo.radiohz.ui.player

import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.StationEdit
import com.celsoazevedo.radiohz.playback.CastSent
import com.celsoazevedo.radiohz.playback.PlayerProgress
import com.celsoazevedo.radiohz.playback.PlayerState
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.cast.FakeCastOutput
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.testing.string
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings

/**
 * Now playing's key screens (docs/testing.md, screenshots): each state on a phone in light; dark,
 * pure black, 200% text and right to left; and each window size where the layout differs. Times are
 * 24-hour (en-GB), but in the sleep timer's At a time in 12-hour times.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-mdpi")
class NowPlayingScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph().withSampleData()

    private fun capture(
        name: String,
        state: PlayerState = SampleData.playing,
        progress: PlayerProgress = PlayerProgress(),
        style: SchemeStyle = SchemeStyle.Light,
        layout: WindowLayout = WindowLayout(),
        pane: Boolean = false,
    ) {
        graph.player.state.value = state
        graph.player.progress.value = progress
        compose.showNowPlaying(graph, layout = layout, pane = pane, style = style)
        compose.onRoot().captureRoboImage("player/$name.png")
        compose.assertNoTextCutOff()
    }

    @Test fun playing() = capture("playing")

    @Test fun connecting() = capture("connecting", SampleData.connecting)

    @Test fun paused() = capture("paused", SampleData.playing.copy(status = PlayerStatus.Paused))

    @Test fun noSongInfo() = capture("no_song_info", SampleData.playingNoSongInfo)

    @Test
    fun waitingForNetwork() =
        capture(
            "waiting_for_network",
            SampleData.playing.copy(status = PlayerStatus.WaitingForNetwork),
        )

    @Test fun error() = capture("error", SampleData.playing.copy(status = PlayerStatus.Error))

    @Test fun recording() = capture("recording", SampleData.recording, SampleData.recordingProgress)

    /** On another device through this one: the Cast button and the chip with the device's name. */
    @Test
    fun castingThroughThisDevice() {
        graph.player.cast.choose(FakeCastOutput.TELEVISION)
        capture(
            "casting_through_this_device",
            SampleData.playing.copy(castSent = CastSent.Uncompressed),
        )
    }

    @Test fun savedRecording() = capture("saved_recording", SampleData.playingRecording, played)

    @Test
    fun savedRecordingError() =
        capture(
            "saved_recording_error",
            SampleData.playingRecording.copy(status = PlayerStatus.Error),
        )

    @Test
    @Config(fontScale = 2f)
    fun savedRecordingLargeText() =
        capture("saved_recording_200", SampleData.playingRecording, played)

    /** The slider, its times and the 10-second buttons stay left to right; the rest mirrors. */
    @Test
    @Config(qualifiers = "+ldrtl")
    fun savedRecordingRightToLeft() =
        capture("saved_recording_rtl", SampleData.playingRecording, played)

    @Test
    fun sleepTimerSet() =
        capture(
            "sleep_timer",
            SampleData.playing.copy(sleepTimerSet = true),
            PlayerProgress(sleepTimerLeft = 29.minutes + 59.seconds),
        )

    /**
     * The question [button], "Record" or "Stop recording", asks, over the page with the player in
     * [state]: "Start recording?" or "Stop the recording?".
     */
    @OptIn(ExperimentalRoborazziApi::class)
    private fun captureQuestion(
        name: String,
        state: PlayerState,
        button: String,
        style: SchemeStyle = SchemeStyle.Light,
    ) {
        graph.player.state.value = state
        graph.player.progress.value = SampleData.recordingProgress
        compose.showNowPlaying(graph, style = style)
        compose.onNodeWithContentDescription(button).performClick()
        compose.onNode(isDialog()).assertExists()
        compose.waitForIdle()
        captureScreenRoboImage("player/$name.png")
        compose.assertNoTextCutOff()
    }

    @Test fun recordQuestion() = captureQuestion("record_question", SampleData.playing, "Record")

    @Test
    fun recordQuestionDark() =
        captureQuestion("record_question_dark", SampleData.playing, "Record", SchemeStyle.Dark)

    @Test
    @Config(fontScale = 2f)
    fun recordQuestionLargeText() =
        captureQuestion("record_question_200", SampleData.playing, "Record")

    @Test
    @Config(qualifiers = "+ldrtl")
    fun recordQuestionRightToLeft() =
        captureQuestion("record_question_rtl", SampleData.playing, "Record")

    @Test
    fun stopQuestion() = captureQuestion("stop_question", SampleData.recording, "Stop recording")

    @Test
    fun stopQuestionDark() =
        captureQuestion(
            "stop_question_dark",
            SampleData.recording,
            "Stop recording",
            SchemeStyle.Dark,
        )

    @Test
    @Config(fontScale = 2f)
    fun stopQuestionLargeText() =
        captureQuestion("stop_question_200", SampleData.recording, "Stop recording")

    @Test
    @Config(qualifiers = "+ldrtl")
    fun stopQuestionRightToLeft() =
        captureQuestion("stop_question_rtl", SampleData.recording, "Stop recording")

    /** The menu open over the page with the player in [state]: Station or Recording details. */
    @OptIn(ExperimentalRoborazziApi::class)
    private fun captureMenu(name: String, state: PlayerState) {
        graph.player.state.value = state
        compose.showNowPlaying(graph)
        compose.onNodeWithContentDescription("More options for Now playing").performClick()
        compose.waitForIdle()
        captureScreenRoboImage("player/$name.png")
    }

    @Test fun menu() = captureMenu("menu", SampleData.playing)

    @Test
    fun savedRecordingMenu() = captureMenu("saved_recording_menu", SampleData.playingRecording)

    /** A station's details, with radio-browser's record, in [style]. */
    private fun captureStationDetails(name: String, style: SchemeStyle = SchemeStyle.Light) {
        graph.stations.details[SampleData.harbourJazz.id] = SampleData.harbourJazzDetails
        compose.showStationDetails(graph, style = style)
        compose.onRoot().captureRoboImage("player/$name.png")
        compose.assertNoTextCutOff()
    }

    @Test fun stationDetails() = captureStationDetails("station_details")

    @Test fun stationDetailsDark() = captureStationDetails("station_details_dark", SchemeStyle.Dark)

    @Test
    @Config(fontScale = 2f)
    fun stationDetailsLargeText() = captureStationDetails("station_details_200")

    @Test
    @Config(qualifiers = "+ldrtl")
    fun stationDetailsRightToLeft() = captureStationDetails("station_details_rtl")

    /**
     * A station's details, with radio-browser's record, after the user gave it a name and a logo
     * from the device, in [style]: each says it is edited, with radio-browser's value under it.
     */
    private fun captureEditedStationDetails(name: String, style: SchemeStyle = SchemeStyle.Light) {
        graph.stationEdits.put(
            StationEdit(
                SampleData.harbourJazz.id,
                name = "Harbour Jazz Bristol",
                favicon = "own-logo:" + "0".repeat(64),
            ),
        )
        captureStationDetails(name, style)
    }

    @Test fun editedStationDetails() = captureEditedStationDetails("station_details_edited")

    @Test
    fun editedStationDetailsDark() =
        captureEditedStationDetails("station_details_edited_dark", SchemeStyle.Dark)

    @Test
    @Config(fontScale = 2f)
    fun editedStationDetailsLargeText() = captureEditedStationDetails("station_details_edited_200")

    @Test
    @Config(qualifiers = "+ldrtl")
    fun editedStationDetailsRightToLeft() =
        captureEditedStationDetails("station_details_edited_rtl")

    /**
     * Opens the sleep timer's sheet over the page, with the player in [state] and [progress], does
     * [then] in it, and captures the screen: by default the timer off, After, 15 min chosen.
     */
    @OptIn(ExperimentalRoborazziApi::class)
    private fun captureSleepTimerSheet(
        name: String,
        style: SchemeStyle = SchemeStyle.Light,
        state: PlayerState = SampleData.playing,
        progress: PlayerProgress = PlayerProgress(),
        then: () -> Unit = {},
    ) {
        graph.player.state.value = state
        graph.player.progress.value = progress
        compose.showNowPlaying(graph, style = style)
        compose
            .onNodeWithContentDescription(string(R.string.player_sleep_timer), substring = true)
            .performClick()
        compose.onNode(isDialog()).assertExists()
        then()
        compose.waitForIdle()
        captureScreenRoboImage("player/$name.png")
        compose.assertNoTextCutOff()
    }

    private fun atATime() = compose.onNodeWithText("At a time").performClick()

    private fun custom() = compose.onNodeWithText("Custom length").performClick()

    @Test fun sleepTimerSheet() = captureSleepTimerSheet("sleep_timer_sheet")

    @Test
    fun sleepTimerSheetDark() = captureSleepTimerSheet("sleep_timer_sheet_dark", SchemeStyle.Dark)

    @Test
    fun sleepTimerSheetPureBlack() =
        captureSleepTimerSheet("sleep_timer_sheet_black", SchemeStyle.Black)

    @Test
    @Config(fontScale = 2f)
    fun sleepTimerSheetLargeText() = captureSleepTimerSheet("sleep_timer_sheet_200")

    @Test
    @Config(qualifiers = "+ldrtl")
    fun sleepTimerSheetRightToLeft() = captureSleepTimerSheet("sleep_timer_sheet_rtl")

    /** On a narrow phone, where the tiles are at their narrowest three to a row. */
    @Test
    @Config(qualifiers = "+w320dp-h640dp")
    fun sleepTimerSheetNarrow() = captureSleepTimerSheet("sleep_timer_sheet_320")

    /** The narrowest phone at 200% text, where the tiles stack and show the lengths in full. */
    @Test
    @Config(qualifiers = "+w320dp-h640dp", fontScale = 2f)
    fun sleepTimerSheetNarrowLargeText() = captureSleepTimerSheet("sleep_timer_sheet_320_200")

    /**
     * In German, whose units are longer, on a narrow phone: the tiles show its narrowest form, "1
     * Std., 30 Min.", breaking between its parts.
     */
    @Test
    @Config(qualifiers = "+de-rDE-w360dp-h800dp")
    fun sleepTimerSheetGerman() = captureSleepTimerSheet("sleep_timer_sheet_de")

    /** At a time, Material's time input at the time 15 minutes from now would stop at. */
    @Test
    fun sleepTimerAtATime() = captureSleepTimerSheet("sleep_timer_at_a_time", then = ::atATime)

    @Test
    fun sleepTimerAtATimeDark() =
        captureSleepTimerSheet("sleep_timer_at_a_time_dark", SchemeStyle.Dark, then = ::atATime)

    @Test
    @Config(fontScale = 2f)
    fun sleepTimerAtATimeLargeText() =
        captureSleepTimerSheet("sleep_timer_at_a_time_200", then = ::atATime)

    @Test
    @Config(qualifiers = "+ldrtl")
    fun sleepTimerAtATimeRightToLeft() =
        captureSleepTimerSheet("sleep_timer_at_a_time_rtl", then = ::atATime)

    /** At a time at 200% text on a narrow phone, in 24-hour times and in 12-hour times (en-US). */
    @Test
    @Config(qualifiers = "+w320dp-h640dp", fontScale = 2f)
    fun sleepTimerAtATimeNarrowLargeText() =
        captureSleepTimerSheet("sleep_timer_at_a_time_320_200", then = ::atATime)

    @Test
    @Config(qualifiers = "+w320dp-h640dp", fontScale = 2f)
    fun sleepTimerAtATimeNarrowLargeTextDark() =
        captureSleepTimerSheet(
            "sleep_timer_at_a_time_320_200_dark",
            SchemeStyle.Dark,
            then = ::atATime,
        )

    @Test
    @Config(qualifiers = "+ldrtl-w320dp-h640dp", fontScale = 2f)
    fun sleepTimerAtATimeNarrowLargeTextRightToLeft() =
        captureSleepTimerSheet("sleep_timer_at_a_time_320_200_rtl", then = ::atATime)

    @Test
    @Config(qualifiers = "+en-rUS-w320dp-h640dp", fontScale = 2f)
    fun sleepTimerAtATime12HourNarrowLargeText() =
        captureSleepTimerSheet("sleep_timer_at_a_time_12_hour_320_200", then = ::atATime)

    @Test
    @Config(qualifiers = "+en-rUS-w320dp-h640dp", fontScale = 2f)
    fun sleepTimerAtATime12HourNarrowLargeTextDark() =
        captureSleepTimerSheet(
            "sleep_timer_at_a_time_12_hour_320_200_dark",
            SchemeStyle.Dark,
            then = ::atATime,
        )

    /**
     * Right to left, in en-GB with the phone set to 12-hour times: "a.m." and "p.m.". In en-US,
     * Robolectric lays the page out left to right whatever the qualifiers say.
     */
    @Test
    @Config(qualifiers = "+ldrtl-w320dp-h640dp", fontScale = 2f)
    fun sleepTimerAtATime12HourNarrowLargeTextRightToLeft() {
        ShadowSettings.set24HourTimeFormat(false)
        captureSleepTimerSheet("sleep_timer_at_a_time_12_hour_320_200_rtl", then = ::atATime)
    }

    /** At a time in 12-hour times at the default text size, on the usual phone. */
    @Test
    @Config(qualifiers = "+en-rUS")
    fun sleepTimerAtATime12Hour() =
        captureSleepTimerSheet("sleep_timer_at_a_time_12_hour", then = ::atATime)

    /** Custom's window over the sheet, holding the length chosen. */
    @Test fun sleepTimerCustom() = captureSleepTimerSheet("sleep_timer_custom", then = ::custom)

    @Test
    @Config(fontScale = 2f)
    fun sleepTimerCustomLargeText() =
        captureSleepTimerSheet("sleep_timer_custom_200", then = ::custom)

    /** A custom length chosen: no tile is, and the button under them reads "Custom: 50 mins". */
    @Test
    fun sleepTimerCustomChosen() {
        graph.settings.settings.value = graph.settings.settings.value.copy(sleepTimerMinutes = 50)
        captureSleepTimerSheet("sleep_timer_custom_chosen")
    }

    @Test
    fun sleepTimerRunning() =
        captureSleepTimerSheet("sleep_timer_running", state = timerSet, progress = timerLeft)

    @Test
    fun sleepTimerRunningDark() =
        captureSleepTimerSheet(
            "sleep_timer_running_dark",
            SchemeStyle.Dark,
            state = timerSet,
            progress = timerLeft,
        )

    @Test
    fun sleepTimerRunningPureBlack() =
        captureSleepTimerSheet(
            "sleep_timer_running_black",
            SchemeStyle.Black,
            state = timerSet,
            progress = timerLeft,
        )

    @Test
    @Config(fontScale = 2f)
    fun sleepTimerRunningLargeText() =
        captureSleepTimerSheet("sleep_timer_running_200", state = timerSet, progress = timerLeft)

    @Test
    @Config(qualifiers = "+ldrtl")
    fun sleepTimerRunningRightToLeft() =
        captureSleepTimerSheet("sleep_timer_running_rtl", state = timerSet, progress = timerLeft)

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun sleepTimerRunningNarrow() =
        captureSleepTimerSheet("sleep_timer_running_320", state = timerSet, progress = timerLeft)

    /** Paused, the timer holds, and the sheet says so in place of when it stops. */
    @Test
    fun sleepTimerHeld() =
        captureSleepTimerSheet(
            "sleep_timer_held",
            state = timerSet.copy(status = PlayerStatus.Paused),
            progress = timerLeft,
        )

    @Test
    @Config(qualifiers = "w400dp-h800dp")
    fun paneWithNothingPlaying() = capture("pane_nothing_playing", PlayerState(), pane = true)

    @Test fun playingDark() = capture("playing_dark", style = SchemeStyle.Dark)

    @Test
    fun recordingPureBlack() =
        capture(
            "recording_black",
            SampleData.recording,
            SampleData.recordingProgress,
            style = SchemeStyle.Black,
        )

    @Test @Config(fontScale = 2f) fun playingLargeText() = capture("playing_200")

    @Test @Config(qualifiers = "+ldrtl") fun playingRightToLeft() = capture("playing_rtl")

    @Test
    @Config(qualifiers = "w700dp-h1000dp")
    fun medium() =
        capture(
            "recording_medium",
            SampleData.recording,
            SampleData.recordingProgress,
            layout = WindowLayout(width = WidthClass.Medium),
        )

    @Test
    @Config(qualifiers = "w400dp-h800dp")
    fun expandedPane() =
        capture(
            "recording_expanded",
            SampleData.recording,
            SampleData.recordingProgress,
            pane = true,
        )

    @Test
    @Config(qualifiers = "w400dp-h800dp", fontScale = 2f)
    fun expandedPaneLargeText() =
        capture(
            "recording_expanded_200",
            SampleData.recording,
            SampleData.recordingProgress,
            pane = true,
        )

    @Test
    @Config(qualifiers = "w640dp-h340dp")
    fun short() =
        capture(
            "recording_short",
            SampleData.recording,
            SampleData.recordingProgress,
            layout = WindowLayout(width = WidthClass.Medium, short = true),
        )

    /** A phone held sideways, wide enough to be expanded: a page, as on any short window. */
    @Test
    @Config(qualifiers = "w915dp-h412dp")
    fun sideways() =
        capture(
            "recording_sideways",
            SampleData.recording,
            SampleData.recordingProgress,
            layout = WindowLayout(width = WidthClass.Expanded, short = true),
        )

    @Test
    @Config(qualifiers = "w800dp-h360dp", fontScale = 2f)
    fun sidewaysLargeText() =
        capture(
            "recording_sideways_200",
            SampleData.recording,
            SampleData.recordingProgress,
            layout = WindowLayout(width = WidthClass.Medium, short = true),
        )

    @Test
    fun tabletop() =
        capture(
            "recording_tabletop",
            SampleData.recording,
            SampleData.recordingProgress,
            layout = WindowLayout(tabletop = true),
        )

    @Test
    @Config(qualifiers = "w400dp-h800dp")
    fun savedRecordingInThePane() =
        capture("saved_recording_expanded", SampleData.playingRecording, played, pane = true)

    @Test
    @Config(qualifiers = "w640dp-h340dp")
    fun savedRecordingShort() =
        capture(
            "saved_recording_short",
            SampleData.playingRecording,
            played,
            layout = WindowLayout(width = WidthClass.Medium, short = true),
        )

    /** The position under the buttons, so that Play or Pause stays in the middle of its half. */
    @Test
    fun savedRecordingTabletop() =
        capture(
            "saved_recording_tabletop",
            SampleData.playingRecording,
            played,
            layout = WindowLayout(tabletop = true),
        )

    private companion object {
        /** A saved recording 16:42 into its 32:10. */
        val played = PlayerProgress(position = 16.minutes + 42.seconds)

        /** The sleep timer set, with 29:59 left. */
        val timerSet = SampleData.playing.copy(sleepTimerSet = true)
        val timerLeft = PlayerProgress(sleepTimerLeft = 29.minutes + 59.seconds)
    }
}

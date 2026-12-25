package com.celsoazevedo.radiohz.ui.alarms

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.playback.AlarmObstacle
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import java.time.DayOfWeek
import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The key screens of alarms (docs/testing.md, screenshots), on a phone in light unless named
 * otherwise; the page of the ringing alarm is always dark. Baselines live in
 * src/test/screenshots/alarms.
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-mdpi")
class AlarmsScreenshotTest {
    private val compose = createComposeRule()

    /** The search results in the sheet of stations are a paged list ([UiDispatcherReset]). */
    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()

    @Test
    fun list() {
        showList()
        capture("list")
    }

    @Test
    fun listDark() {
        showList(SchemeStyle.Dark)
        capture("list_dark")
    }

    @Test
    @Config(fontScale = 2f)
    fun listLargeText() {
        showList()
        capture("list_200")
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun listRightToLeft() {
        showList()
        capture("list_rtl")
    }

    /** A small phone with 12-hour times: the stations go under them. */
    @Test
    @Config(qualifiers = "en-rUS-w360dp-h740dp")
    fun listTwelveHours() {
        showList()
        capture("list_360")
    }

    @Test
    fun empty() {
        show { Page() }
        capture("list_empty")
    }

    /** Two alarms selected, one of them off. */
    @Test
    fun listSelecting() {
        showSelecting()
        capture("list_selecting")
    }

    @Test
    fun listSelectingDark() {
        showSelecting(SchemeStyle.Dark)
        capture("list_selecting_dark")
    }

    /** The narrowest phone at the largest text: the count is set smaller beside its buttons. */
    @Test
    @Config(qualifiers = "+w320dp-h891dp", fontScale = 2f)
    fun listSelectingNarrowLargeText() {
        showSelecting()
        capture("list_selecting_320_200")
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun listSelectingRightToLeft() {
        showSelecting()
        capture("list_selecting_rtl")
    }

    /** The menu of a card held at its middle. */
    @Test
    fun cardMenu() {
        showList()
        compose.waitForIdle()
        hold("07:00")
        captureScreenRoboImage("alarms/list_menu.png")
    }

    /** What to do with the alarms selected, besides Delete. */
    @Test
    fun selectingMenu() {
        showSelecting()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.waitForIdle()
        captureScreenRoboImage("alarms/list_selecting_menu.png")
    }

    /** Every card at once: what stops an alarm first, in place of the next alarm. */
    @Test
    fun obstacles() {
        graph.alarmControls.obstacles = AlarmObstacle.entries.toSet()
        showList()
        capture("list_obstacles")
    }

    /** The first alarm's card open. */
    @Test
    fun open() {
        showOpen()
        capture("open")
    }

    @Test
    fun openBlack() {
        showOpen(SchemeStyle.Black)
        capture("open_black")
    }

    @Test
    @Config(qualifiers = "+h1600dp", fontScale = 2f)
    fun openLargeText() {
        showOpen()
        capture("open_200")
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun openRightToLeft() {
        showOpen()
        capture("open_rtl")
    }

    /** The narrowest phone: the days take the card's whole width. */
    @Test
    @Config(qualifiers = "+w320dp-h891dp")
    fun openNarrow() {
        showOpen()
        capture("open_320")
    }

    @Test
    fun timeWindow() {
        showOpen()
        tap("07:00")
        captureScreenRoboImage("alarms/open_time.png")
    }

    /** The least room 12-hour times have the clock in, with AM and PM beside the hour. */
    @Test
    @Config(qualifiers = "en-rUS-w360dp-h740dp", fontScale = 1.3f)
    fun timeWindowTwelveHours() {
        showOpen()
        compose.onNode(hasText("7:00", substring = true) and hasClickAction()).performClick()
        compose.waitForIdle()
        captureScreenRoboImage("alarms/open_time_360_130.png")
        compose.assertNoTextCutOff()
    }

    /** The narrowest phone, with 12-hour times and large text: the hour, the minute, AM and PM. */
    @Test
    @Config(qualifiers = "en-rUS-w320dp-h640dp", fontScale = 2f)
    fun timeWindowNarrowLargeText() {
        showOpen()
        compose.onNode(hasText("7:00", substring = true) and hasClickAction()).performClick()
        compose.waitForIdle()
        captureScreenRoboImage("alarms/open_time_320_200.png")
    }

    /** Typed in place of the clock, by Material's own switch. */
    @Test
    fun timeWindowTyped() {
        showOpen()
        tap("07:00")
        compose.onNodeWithContentDescription("Switch to text input mode").performClick()
        compose.waitForIdle()
        captureScreenRoboImage("alarms/open_time_typed.png")
    }

    @Test
    fun snoozeChoices() {
        showOpen()
        tap("Snooze")
        capture("open_snooze")
    }

    @Test
    fun stations() {
        showStations()
        captureScreenRoboImage("alarms/stations.png")
    }

    @Test
    fun stationsDark() {
        showStations(SchemeStyle.Dark)
        captureScreenRoboImage("alarms/stations_dark.png")
    }

    /** The narrowest phone at the largest text: the title and the names wrap. */
    @Test
    @Config(qualifiers = "+w320dp-h891dp", fontScale = 2f)
    fun stationsNarrowLargeText() {
        showStations()
        captureScreenRoboImage("alarms/stations_320_200.png")
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun stationsRightToLeft() {
        showStations()
        captureScreenRoboImage("alarms/stations_rtl.png")
    }

    /** The first alarm's sheet of stations. */
    private fun showStations(style: SchemeStyle = SchemeStyle.Light) {
        showOpen(style)
        compose.onNode(hasText("Station") and hasClickAction()).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun showList(style: SchemeStyle = SchemeStyle.Light) {
        addAlarms()
        show(style) { Page() }
    }

    /** On weekdays, once, snoozed, and one that is off. */
    private fun addAlarms() {
        val week = DayOfWeek.entries.toSet()
        val workdays = week - DayOfWeek.SATURDAY - DayOfWeek.SUNDAY
        runBlocking {
            graph.alarms.save(alarm(7, 0, days = workdays))
            graph.alarms.save(alarm(9, 30, SampleData.meadowTalk.id, week - workdays, on = false))
            graph.alarms.save(alarm(22, 15, SampleData.meadowTalk.id))
            val snoozed = graph.alarms.save(alarm(18, 25, days = week))
            graph.alarms.snoozed(
                checkNotNull(graph.alarms.alarm(snoozed)).alarm,
                SampleData.NOW + Duration.ofMinutes(5),
            )
        }
    }

    private fun alarm(
        hour: Int,
        minute: Int,
        station: String = SampleData.harbourJazz.id,
        days: Set<DayOfWeek> = emptySet(),
        on: Boolean = true,
    ) = Alarm(stationId = station, hour = hour, minute = minute, days = days, on = on)

    private fun showOpen(style: SchemeStyle = SchemeStyle.Light) {
        showList(style)
        compose.waitForIdle()
        compose.onNode(hasText(":00", substring = true) and hasClickAction()).performClick()
        compose.waitForIdle()
    }

    /** The alarm of the weekdays selected, from its menu, then the one that is off. */
    private fun showSelecting(style: SchemeStyle = SchemeStyle.Light) {
        showList(style)
        compose.waitForIdle()
        hold("07:00")
        tap("Select")
        tap("09:30")
    }

    private fun hold(text: String) {
        compose.onNode(hasText(text) and hasClickAction()).performTouchInput { longClick() }
        compose.waitForIdle()
    }

    private fun tap(text: String) {
        compose.onNode(hasText(text) and hasClickAction()).performClick()
        compose.waitForIdle()
    }

    @Composable
    private fun Page() {
        val model = viewModel {
            AlarmsViewModel(graph.alarms, graph.alarmControls, graph.stations, graph.settings)
        }
        val stations = viewModel {
            AlarmStationViewModel(graph.stations, graph.ownStations, graph.favourites)
        }
        AlarmsScreen(model, stations, Destination.Alarms, RecordingNavigator())
    }

    private fun show(
        style: SchemeStyle = SchemeStyle.Light,
        content: @Composable () -> Unit,
    ) = compose.showComponents(style, graph.logoStore, content = content)

    private fun capture(name: String) {
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("alarms/$name.png")
        compose.assertNoTextCutOff()
    }
}

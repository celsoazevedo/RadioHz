package com.celsoazevedo.radiohz.ui.alarms

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.playback.AlarmObstacle
import com.celsoazevedo.radiohz.playback.RingingAlarm
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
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
    @get:Rule val compose = createComposeRule()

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

    @Test
    fun empty() {
        show { Page() }
        capture("list_empty")
    }

    /** Every card at once: what stops an alarm first, in place of the next alarm. */
    @Test
    fun obstacles() {
        graph.alarmControls.obstacles = AlarmObstacle.entries.toSet()
        showList()
        capture("list_obstacles")
    }

    @Test
    fun form() {
        show { Form() }
        capture("form")
    }

    @Test
    fun formBlack() {
        show(SchemeStyle.Black) { Form() }
        capture("form_black")
    }

    @Test
    @Config(fontScale = 2f)
    fun formLargeText() {
        show { Form() }
        capture("form_200")
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun formRightToLeft() {
        show { Form() }
        capture("form_rtl")
    }

    /** An alarm to edit, scrolled to its end: Try it, Save and Delete alarm. */
    @Test
    fun formEnd() {
        addAlarms()
        show { Form(Destination.AlarmForm(alarmId = 1)) }
        compose.waitForIdle()
        compose.onNode(hasText("Delete alarm")).performScrollTo()
        capture("form_end")
    }

    @Test
    fun snoozeWindow() {
        show { Form() }
        compose.waitForIdle()
        compose.onNode(hasText("Snooze") and hasClickAction()).performScrollTo().performClick()
        compose.waitForIdle()
        captureScreenRoboImage("alarms/form_snooze.png")
    }

    @Test
    fun ringing() {
        show(SchemeStyle.Dark) { Ringing() }
        capture("ringing")
    }

    @Test
    fun ringingBlack() {
        show(SchemeStyle.Black) { Ringing() }
        capture("ringing_black")
    }

    @Test
    @Config(fontScale = 2f)
    fun ringingLargeText() {
        show(SchemeStyle.Dark) { Ringing() }
        capture("ringing_200")
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun ringingRightToLeft() {
        show(SchemeStyle.Dark) { Ringing() }
        capture("ringing_rtl")
    }

    /** A phone held sideways: the buttons beside the rest. */
    @Test
    @Config(qualifiers = "en-rGB-w891dp-h411dp-mdpi")
    fun ringingShort() {
        show(SchemeStyle.Dark) { Ringing() }
        capture("ringing_short")
    }

    /** The station did not play: the phone's sound rings, and there is nothing to listen on to. */
    @Test
    fun ringingWithThePhonesSound() {
        show(SchemeStyle.Dark) { Ringing(phoneSound = true) }
        capture("ringing_phone_sound")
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

    @Composable
    private fun Page() {
        val model = viewModel { AlarmsViewModel(graph.alarms, graph.alarmControls) }
        AlarmsScreen(model, RecordingNavigator())
    }

    @Composable
    private fun Form(
        key: Destination.AlarmForm = Destination.AlarmForm(stationId = SampleData.harbourJazz.id),
    ) {
        val model = viewModel {
            AlarmFormViewModel(
                key.alarmId,
                key.stationId,
                graph.alarms,
                graph.stations,
                graph.alarmControls,
            )
        }
        AlarmFormScreen(model, key, StationChoice(), RecordingNavigator())
    }

    @Composable
    private fun Ringing(phoneSound: Boolean = false) =
        RingingScreen(
            RingingAlarm(alarm(7, 0), SampleData.harbourJazz, phoneSound),
            Song("Chet Baker - Almost Blue", "Chet Baker", "Almost Blue"),
            onSnooze = {},
            onStop = {},
            onKeepListening = {},
        )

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

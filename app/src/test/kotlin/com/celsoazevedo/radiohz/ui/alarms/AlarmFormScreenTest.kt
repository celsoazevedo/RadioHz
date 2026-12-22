package com.celsoazevedo.radiohz.ui.alarms

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.navigation.Destination
import java.time.DayOfWeek
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Add alarm (docs/features/alarms.md), against the app graph's fakes. */
@RunWith(AndroidJUnit4::class)
class AlarmFormScreenTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph()

    /**
     * The alarm saved is the one the page shows: the time typed, the days turned on and off, each
     * choice made in its window, and what was left as the alarm saved last had it.
     */
    @Test
    fun addAlarmSavesWhatItShows() {
        val station = SampleData.harbourJazz
        graph.stations.put(station, SampleData.meadowTalk)
        val last =
            Alarm(
                stationId = SampleData.meadowTalk.id,
                hour = 6,
                minute = 30,
                days = setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY),
                playMinutes = 120,
                on = false,
            )
        runBlocking { graph.alarms.save(last) }
        show(Destination.AlarmForm(stationId = station.id))

        compose.onNode(hasSetTextAction() and hasText("06")).performTextReplacement("08")
        compose.onNode(hasSetTextAction() and hasText("30")).performTextReplacement("15")
        tap(hasContentDescription("Monday"))
        tap(hasContentDescription("Friday"))
        choose("Snooze", "5\u00A0minutes")
        choose("Snooze at most", "3 times")
        choose("Volume rises over", "Off")
        tap(hasText("Vibrate"))
        tap(hasText("Save"))
        compose.waitForIdle()

        val saved = graph.alarms.current.value.last()
        val expected =
            Alarm(
                id = saved.id,
                stationId = station.id,
                hour = 8,
                minute = 15,
                days = setOf(DayOfWeek.TUESDAY, DayOfWeek.FRIDAY),
                riseSeconds = 0,
                snoozeMinutes = 5,
                snoozeLimit = 3,
                playMinutes = 120,
                vibrate = true,
                savedAt = saved.savedAt,
            )
        assertEquals(expected, saved)
        assertEquals("One alarm was added", 2, graph.alarms.current.value.size)
    }

    /** The time input keeps the last time that is one behind what it shows, which must not ring. */
    @Test
    fun aTimeThatIsNotOneIsNeitherSavedNorTried() {
        graph.stations.put(SampleData.harbourJazz)
        show(Destination.AlarmForm(stationId = SampleData.harbourJazz.id))

        compose.onNode(hasSetTextAction() and hasText("07")).performTextReplacement("25")

        compose.onNode(hasText("Save")).assertIsNotEnabled()
        compose.onNode(hasText("Try it") and hasClickAction()).assertDoesNotExist()

        compose.onNode(hasSetTextAction() and hasText("25")).performTextReplacement("08")

        compose.onNode(hasText("Save")).assertIsEnabled()
        compose.onNode(hasText("Try it") and hasClickAction()).assertExists()
    }

    /** Material's hour field, while it is the one chosen, moves on to the minutes when touched. */
    @Test
    fun touchingTheHourAndTypingChangesTheHour() {
        graph.stations.put(SampleData.harbourJazz)
        show(Destination.AlarmForm(stationId = SampleData.harbourJazz.id))

        compose.onAllNodes(hasText("07"))[0].performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction() and isFocused()).performTextInput("1")
        compose.onNode(hasSetTextAction() and isFocused()).performTextInput("0")
        tap(hasText("Save"))

        val saved = graph.alarms.current.value.single()
        assertEquals(10 to 0, saved.hour to saved.minute)
    }

    /** The saved state is all that is left of the form when Android has ended the app. */
    @Test
    fun theChoicesComeBackFromTheSavedState() {
        graph.stations.put(SampleData.harbourJazz)
        val saved = SavedStateHandle()
        val days = setOf(DayOfWeek.MONDAY, DayOfWeek.SUNDAY)
        fun model() =
            AlarmFormViewModel(
                alarmId = null,
                SampleData.harbourJazz.id,
                graph.alarms,
                graph.stations,
                graph.alarmControls,
                saved,
            )
        model().change { it.copy(days = days, snoozeLimit = 3, playMinutes = null) }

        val restored = model()
        restored.save(hour = 6, minute = 5)
        compose.waitForIdle()

        val alarm = graph.alarms.current.value.single()
        assertEquals(days, alarm.days)
        assertEquals(3, alarm.snoozeLimit)
        assertEquals(null, alarm.playMinutes)
    }

    private fun show(key: Destination.AlarmForm) = compose.showComponents {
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

    /** Opens the window of the row named [row] and taps [choice] in it. */
    private fun choose(row: String, choice: String) {
        tap(hasText(row))
        compose.onNode(hasClickAction() and hasText(choice)).performClick()
        compose.waitForIdle()
    }

    private fun tap(matcher: SemanticsMatcher) {
        compose.onNode(matcher and hasClickAction()).performScrollTo().performClick()
        compose.waitForIdle()
    }
}

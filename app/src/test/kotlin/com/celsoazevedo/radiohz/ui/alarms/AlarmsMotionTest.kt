package com.celsoazevedo.radiohz.ui.alarms

import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.playback.AlarmObstacle
import com.celsoazevedo.radiohz.playback.RingingAlarm
import com.celsoazevedo.radiohz.testing.AFTER_MOVE_MILLIS
import com.celsoazevedo.radiohz.testing.AnimationsRemoved
import com.celsoazevedo.radiohz.testing.MotionRule
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertInstant
import com.celsoazevedo.radiohz.testing.assertMotion
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.navigation.Destination
import java.time.DayOfWeek
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The walks with the motion check ([assertMotion]). */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
open class AlarmsMotionTest : AlarmsWalks() {
    @get:Rule override val compose = createComposeRule()

    override fun check(rule: MotionRule, change: () -> Unit) = compose.assertMotion(rule, change)
}

/**
 * The same walks at 420 dpi (a density of 2.625), where sizes in dp round to pixels unlike text.
 */
@Config(qualifiers = "en-rGB-w411dp-h891dp-420dpi")
class AlarmsMotionAt420DpiTest : AlarmsMotionTest()

/** The same walks with text at 200%. */
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi", fontScale = 2f)
class AlarmsMotionAtLargeTextTest : AlarmsMotionTest()

/**
 * The same walks with Android's Remove animations setting on (docs/quality.md): each change is
 * there at once ([assertInstant]).
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class AlarmsMotionWithoutAnimationsTest : AlarmsWalks() {
    @get:Rule
    override val compose = createComposeRule(ComposeUiTestConfig(effectContext = AnimationsRemoved))

    override fun check(rule: MotionRule, change: () -> Unit) =
        compose.assertInstant(change = change)
}

/**
 * The cards of the page of alarms keep the motion rules (docs/features/alarms.md, motion), each
 * change checked by [check]: a card opened alone and closed, one opened as another closes, below it
 * and above it, the choices inside an open one, an alarm deleted and put back, selecting, and what
 * stands in the way of alarms as the last goes off and on.
 */
abstract class AlarmsWalks {
    abstract val compose: ComposeContentTestRule

    /** Runs [change] and checks that it keeps [rule], or that it is instant. */
    protected abstract fun check(rule: MotionRule, change: () -> Unit)

    private val graph = TestAppGraph().withSampleData()

    @Before
    fun showAlarms() {
        for (hour in listOf(7, 9, 11)) save(hour)
        compose.showComponents(logos = graph.logoStore) {
            val model = viewModel {
                AlarmsViewModel(graph.alarms, graph.alarmControls, graph.settings)
            }
            val stations = viewModel {
                AlarmStationViewModel(graph.stations, graph.ownStations, graph.favourites)
            }
            AlarmsScreen(model, stations, Destination.Alarms, RecordingNavigator())
        }
        compose.waitForIdle()
    }

    @Test
    fun aCardOpeningAndClosingMovesTheCardsBelowSteadily() {
        walk("Opening") { open("07:00") }
        walk("Closing") {
            compose
                .onNode(
                    hasContentDescription("Alarm at 07:00") and
                        hasClickAction() and
                        !isToggleable(),
                )
                .performClick()
        }
    }

    /** The choices of an open card: the rows and the cards below move with the edge of the room. */
    @Test
    fun choicesOpeningAndClosingMoveWhatIsBelowSteadily() {
        open("07:00")
        compose.waitForIdle()

        walk("Opening Snooze") { open("Snooze") }
        walk("Opening Play for as Snooze closes") { open("Play for") }
        walk("Closing Play for") { open("Play for") }
    }

    /** The card below keeps its distance: it does not slide over a card whose height changes. */
    @Test
    @Config(qualifiers = OPEN_CARD_AND_BELOW)
    fun aRowTappedAsAnotherOpensKeepsTheNextCardBelow() {
        open("07:00")
        compose.waitForIdle()
        fun gap() =
            compose.onNode(hasText("09:00") and hasClickAction()).getUnclippedBoundsInRoot().top -
                compose.onNode(hasText("Try it")).getUnclippedBoundsInRoot().bottom
        val before = gap()

        compose.mainClock.autoAdvance = false
        open("Snooze")
        compose.mainClock.advanceTimeBy(96)
        open("Play for")
        repeat(60) {
            compose.mainClock.advanceTimeByFrame()
            assertEquals("Frame $it", before.value, gap().value, 1f)
        }
    }

    @Test
    @Config(qualifiers = OPEN_CARD_AND_BELOW)
    fun aCardOpeningAsAnotherClosesMovesTheCardsWithTheRooms() {
        open("07:00")
        compose.waitForIdle()

        walk("Opening the one two below") { open("11:00") }
        walk("Opening the one two above") { open("07:00") }
    }

    /** With the station under the time, whose line opens and closes with the rooms. */
    @Test
    @Config(qualifiers = "+w320dp-h2600dp-mdpi", fontScale = 2f)
    fun aCardOpeningAsAnotherClosesAtLargeTextMovesTheCardsWithTheRooms() {
        open("07:00")
        compose.waitForIdle()

        walk("Opening the one two below") { open("11:00") }
        walk("Opening the one two above") { open("07:00") }
    }

    @Test
    fun anAlarmDeletedAndPutBackMovesTheCardsBelowSteadily() {
        val first = graph.alarms.current.value.first()

        walk("Deleted") { runBlocking { graph.alarms.delete(listOf(first.id)) } }
        walk("Put back") { graph.alarms.current.value = listOf(first) + graph.alarms.current.value }
    }

    /** The bar and the header, and each switch and its tick, replace each other in place. */
    @Test
    fun selectingStartsAndEndsInPlace() {
        val rule = MotionRule(FADE_THROUGH_MILLIS)
        compose.onNode(hasText("07:00") and hasClickAction()).performTouchInput { longClick() }
        compose.waitForIdle()

        walk("Select", rule) { compose.onNodeWithText("Select").performClick() }
        walk("Another ticked", rule) { open("09:00") }
        walk("Unticked", rule) { open("09:00") }
        walk("Close", rule) {
            compose
                .onNode(hasContentDescription("Close selection") and hasClickAction())
                .performClick()
        }
    }

    /** The card over the list goes at once, or fades in once the alarms have moved. */
    @Test
    fun whatStandsInTheWayGoesAndComesWithTheAlarmsThatAreOn() {
        graph.alarmControls.obstacles = setOf(AlarmObstacle.NoNotifications)
        val (first, second, third) = graph.alarms.current.value
        runBlocking { graph.alarms.setOn(listOf(second.id, third.id), false) }
        compose.waitForIdle()

        walk("Off") { runBlocking { graph.alarms.setOn(listOf(first.id), false) } }
        walk("On") { runBlocking { graph.alarms.setOn(listOf(first.id), true) } }
    }

    /** What a card says of an alarm that rings once, beside its days' letters or under them. */
    @Test fun whatACardSaysOfAnAlarmThatRingsOnceChangesSteadily() = walkWhatItSays(emptySet())

    /** And of one that rings on days, which says more only while it rings or is snoozed. */
    @Test
    fun whatACardSaysOfAnAlarmThatRingsOnDaysComesAndGoesSteadily() =
        walkWhatItSays(setOf(DayOfWeek.MONDAY))

    private fun walkWhatItSays(days: Set<DayOfWeek>) {
        val id = graph.alarms.current.value.first().id
        fun change(change: (Alarm) -> Alarm) = runBlocking { graph.alarms.change(id, change) }
        change { it.copy(days = days) }
        compose.waitForIdle()

        walk("Off") { change { it.copy(on = false) } }
        walk("On") { change { it.copy(on = true) } }
        walk("Snoozed") { change { it.copy(snoozedUntil = SampleData.NOW.plusSeconds(600)) } }
        walk("Snooze over") { change { it.copy(snoozedUntil = null) } }
        walk("Ringing") {
            val alarm = graph.alarms.current.value.single { it.id == id }
            graph.alarmControls.ringing.value = RingingAlarm(alarm, SampleData.harbourJazz)
        }
        walk("Rung") { graph.alarmControls.ringing.value = null }
    }

    private fun save(hour: Int) = runBlocking {
        graph.alarms.save(Alarm(stationId = SampleData.harbourJazz.id, hour = hour, minute = 0))
    }

    private fun open(time: String) {
        compose.onNode(hasText(time) and hasClickAction()).performClick()
    }

    private fun walk(
        what: String,
        rule: MotionRule = MotionRule(AFTER_MOVE_MILLIS, mayMove = hasScrollAction()),
        change: () -> Unit,
    ) {
        try {
            check(rule, change)
        } catch (failure: AssertionError) {
            throw AssertionError("$what: ${failure.message}", failure)
        }
    }

    private companion object {
        /** Tall enough for an open card and those below it with text at 200% too. */
        const val OPEN_CARD_AND_BELOW = "+h1800dp"

        /** How long a fade-through lasts. */
        const val FADE_THROUGH_MILLIS = 300L
    }
}

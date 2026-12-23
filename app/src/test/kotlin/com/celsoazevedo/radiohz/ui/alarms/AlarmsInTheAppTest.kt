package com.celsoazevedo.radiohz.ui.alarms

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.BackupType
import com.celsoazevedo.radiohz.data.ReadResult
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.playback.AlarmObstacle
import com.celsoazevedo.radiohz.playback.RingingAlarm
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.ui.RadioHzApp
import com.celsoazevedo.radiohz.ui.navigation.Destination
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.DayOfWeek
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The pages of alarms in the frame (docs/features/alarms.md), against the app graph's fakes: a
 * second tap that lands while a page leaves, and what the frame says of alarms from elsewhere.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class AlarmsInTheAppTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    /** Choose a station's results are a paged list ([UiDispatcherReset]). */
    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()
    private val station = SampleData.harbourJazz
    private val asked = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    @Test
    fun twoTapsOnAStationLeaveTheFormOpenWithIt() {
        openForm()
        tap("Choose a station")

        tapTwice(station.name)

        page(Destination.AlarmForm()).assertIsDisplayed()
        compose.onNodeWithText(station.name).assertIsDisplayed()
    }

    @Test
    fun twoTapsOnBackLeaveOnePage() {
        openForm()
        tap("Choose a station")

        tapTwice(compose.onNode(hasContentDescription("Back")), after = 100)

        page(Destination.AlarmForm()).assertIsDisplayed()
    }

    @Test
    fun backFromAFormWithNothingChangedLeavesAtOnce() {
        openForm()

        compose.onNode(hasContentDescription("Back")).performClick()
        compose.waitForIdle()

        page(Destination.Alarms).assertIsDisplayed()
    }

    /** The header's back button and the device's Back alike; Cancel stays, Discard leaves. */
    @Test
    fun backFromAFormWithAChangeAsksFirst() {
        openForm()
        tap("Vibrate")

        compose.onNode(hasContentDescription("Back")).performClick()
        window("Discard changes?")
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        page(Destination.AlarmForm()).assertIsDisplayed()

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        window("Discard changes?")
        compose.onNodeWithText("Discard").performClick()
        compose.waitForIdle()

        page(Destination.Alarms).assertIsDisplayed()
        assertEquals(emptyList<Alarm>(), graph.alarms.current.value)
    }

    @Test
    fun backFromAFormWithAnotherTimeAsksFirst() {
        openForm()
        compose.onNode(hasSetTextAction() and hasText("07")).performTextReplacement("08")

        compose.onNode(hasContentDescription("Back")).performClick()

        window("Discard changes?")
    }

    @Test
    fun twoTapsOnSaveAddOneAlarm() {
        openForm()
        tap("Choose a station")
        tap(station.name)

        tapTwice("Save", after = 32)

        assertEquals(1, graph.alarms.current.value.size)
        page(Destination.Alarms).assertIsDisplayed()
    }

    /**
     * A second tap outside the window would refuse the permission, and one on Continue would answer
     * the next window too: each comes once a second tap has gone by.
     */
    @Test
    fun eachPermissionWindowComesAfterASecondTapHasGoneBy() {
        graph.alarmControls.obstacles =
            setOf(AlarmObstacle.NotAllowed, AlarmObstacle.NoNotifications)
        openForm()
        tap("Choose a station")
        tap(station.name)

        tapTwice("Save")
        window("Allow alarms")
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Cancel").performClick()
        pass(250)
        compose.onAllNodes(isDialog()).assertCountEquals(0)

        compose.mainClock.autoAdvance = true
        window("Allow notifications")
    }

    @Test
    fun anImportThatBringsAnAlarmSaysThatItCannotRing() {
        graph.alarmControls.obstacles = setOf(AlarmObstacle.NotAllowed)
        show()
        runBlocking {
            graph.alarms.save(alarm())
            val file = ByteArrayOutputStream()
            graph.backup.export(setOf(BackupType.Alarms)) { file }
            graph.backup.outcomeShown(graph.backup.outcomes.value.first())
            val read = graph.backup.read(null) { ByteArrayInputStream(file.toByteArray()) }
            graph.backup.import((read as ReadResult.Read).file, setOf(BackupType.Alarms))
        }

        compose.waitUntil(30_000) { shows("Your alarms cannot ring") }
    }

    /** Asked for from outside the app, Alarms does not take the form's choices with it. */
    @Test
    fun alarmsAskedForOverAFormLeavesTheFormOpen() {
        openForm()

        asked.tryEmit(Unit)
        compose.waitForIdle()

        page(Destination.AlarmForm()).assertIsDisplayed()
    }

    @Test
    fun anAlarmForOnceIsNotTheNextOneWhileItRings() {
        val id = runBlocking { graph.alarms.save(alarm()) }
        graph.alarmControls.ringing.value = RingingAlarm(alarm().copy(id = id), station)
        show()
        asked.tryEmit(Unit)
        compose.waitForIdle()

        compose.onNodeWithText("Ringing now").assertIsDisplayed()
        assertEquals(false, shows("Next alarm"))
    }

    /** Turned on again while it rings, it is a new alarm, whose next time counts. */
    @Test
    fun anAlarmForOnceSetAgainWhileItRingsIsTheNextOne() {
        val id = runBlocking { graph.alarms.save(alarm()) }
        graph.alarmControls.ringing.value = RingingAlarm(alarm().copy(id = id), station)
        show()
        asked.tryEmit(Unit)
        compose.waitForIdle()

        repeat(2) {
            compose.onNode(isToggleable()).performClick()
            compose.waitForIdle()
        }

        assertEquals(false, shows("Ringing now"))
        assertEquals(true, shows("Next alarm"))
    }

    @Test
    fun undoOfAnAlarmThatCannotRingSaysSo() {
        val id = runBlocking { graph.alarms.save(alarm()) }
        openForm()
        graph.alarmControls.obstacles = setOf(AlarmObstacle.NotAllowed)
        runBlocking { graph.alarms.setOn(id, true) }
        compose.onNode(hasContentDescription("Back")).performClick()
        compose.waitForIdle()
        compose.onNode(hasText("07:00") and hasClickAction()).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Delete alarm").performScrollTo().performClick()
        compose.waitUntil(5_000) { shows("Alarm deleted") }
        // Away from the page of alarms, a tab since the alarm, which has a card for it.
        tap("Stations")

        compose.onNodeWithText("Undo").performClick()

        compose.waitUntil(30_000) { shows("Your alarms cannot ring") }
    }

    private fun alarm(days: Set<DayOfWeek> = emptySet()) =
        Alarm(stationId = station.id, hour = 7, minute = 0, days = days)

    private fun show() {
        compose.setContent { RadioHzApp(graph, asked) }
        compose.waitForIdle()
    }

    private fun openForm() {
        show()
        asked.tryEmit(Unit)
        compose.waitForIdle()
        tap("Add alarm")
    }

    private fun page(destination: Destination) = compose.onNode(hasTestTag(destination.toString()))

    private fun shows(text: String) =
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    private fun node(text: String) =
        compose.onNode(hasText(text) and hasClickAction() and !hasAnyAncestor(isDialog()))

    private fun tap(text: String) {
        node(text).performClick()
        compose.waitForIdle()
    }

    private fun window(title: String) =
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText(title)).fetchSemanticsNodes().isNotEmpty()
        }

    /** Taps [text] and, [after] that many milliseconds, the same place, whatever is there then. */
    private fun tapTwice(text: String, after: Long = 100) =
        tapTwice(node(text).performScrollTo(), after)

    private fun tapTwice(node: SemanticsNodeInteraction, after: Long) {
        val at = node.fetchSemanticsNode().boundsInRoot.center
        compose.mainClock.autoAdvance = false
        node.performClick()
        pass(after)
        compose.onAllNodes(isDialog()).assertCountEquals(0)
        compose.onRoot().performTouchInput { click(at) }
        pass(1_000)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    /** Lets [ms] pass a frame at a time, with what the main thread has to do between them. */
    private fun pass(ms: Long) {
        repeat((ms / FRAME_MS).toInt()) {
            compose.mainClock.advanceTimeByFrame()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private companion object {
        const val FRAME_MS = 16
    }
}

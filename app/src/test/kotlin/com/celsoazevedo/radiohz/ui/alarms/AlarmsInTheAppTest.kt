package com.celsoazevedo.radiohz.ui.alarms

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle.State.CREATED
import androidx.lifecycle.Lifecycle.State.RESUMED
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.BackupType
import com.celsoazevedo.radiohz.data.ReadResult
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.playback.AlarmObstacle
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.RingingAlarm
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.ui.FrameTags
import com.celsoazevedo.radiohz.ui.RadioHzApp
import com.celsoazevedo.radiohz.ui.navigation.Destination
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.DayOfWeek
import java.time.LocalTime
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.update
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
 * second tap that lands while a page leaves, Set alarm and the way back from it, and what the frame
 * says of alarms.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class AlarmsInTheAppTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    /** The search results in the sheet of stations are a paged list ([UiDispatcherReset]). */
    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()
    private val station = SampleData.harbourJazz
    private val asked = MutableSharedFlow<Destination>(extraBufferCapacity = 1)

    @Test
    fun twoTapsOnStationsAddOneAlarmWithTheFirst() {
        addAlarm()

        chooseStation(thenTap = SampleData.nowherePop)

        assertEquals(listOf(station.id), graph.alarms.current.value.map { it.stationId })
        page(Destination.Alarms).assertIsDisplayed()
    }

    /** Back closes the sheet of stations alone, and adds nothing. */
    @Test
    fun backFromTheSheetOfStationsStaysOnThePageAndAddsNothing() {
        addAlarm()

        Espresso.pressBack()
        compose.waitForIdle()

        compose.onAllNodes(isDialog()).assertCountEquals(0)
        page(Destination.Alarms).assertIsDisplayed()
        assertEquals(emptyList<Alarm>(), graph.alarms.current.value)
    }

    /**
     * A second tap outside the window would refuse the permission, and one on Continue would answer
     * the next window too: each comes once a second tap has gone by.
     */
    @Test
    fun eachPermissionWindowComesAfterASecondTapHasGoneBy() {
        graph.alarmControls.obstacles =
            setOf(AlarmObstacle.NotAllowed, AlarmObstacle.NoNotifications)
        addAlarm()

        chooseStation(thenTap = SampleData.nowherePop)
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

        // The import's own message shows first, for 6 seconds. The clock goes past them at once, as
        // the wait would run them a frame at a time, for seconds of its limit.
        compose.waitUntil(5_000) { shows("Backup imported") }
        compose.mainClock.advanceTimeBy(6_000)
        compose.waitUntil(30_000) { shows("Your alarms cannot ring") }
    }

    @Test
    fun anAlarmForOnceIsNotTheNextOneWhileItRings() {
        runBlocking { graph.alarms.save(alarm()) }
        graph.alarmControls.ringing.value =
            RingingAlarm(graph.alarms.current.value.single(), station)
        show()
        asked.tryEmit(Destination.Alarms)
        compose.waitForIdle()

        compose.onNodeWithText("Ringing now").assertIsDisplayed()
        assertEquals(false, shows("Next alarm"))
    }

    /** Turned off while it rings, it rings on, and its card says so. */
    @Test
    fun anAlarmTurnedOffWhileItRingsStillSaysItRings() {
        runBlocking { graph.alarms.save(alarm()) }
        graph.alarmControls.ringing.value =
            RingingAlarm(graph.alarms.current.value.single(), station)
        show()
        asked.tryEmit(Destination.Alarms)
        compose.waitForIdle()

        compose.onNode(isToggleable()).performClick()
        graph.alarmControls.ringing.update { it?.copy(turnedOff = true) }
        compose.waitForIdle()

        compose.onNodeWithText("Ringing now").assertIsDisplayed()
    }

    /** Turned on again while it rings, it is a new alarm, whose next time counts. */
    @Test
    fun anAlarmForOnceSetAgainWhileItRingsIsTheNextOne() {
        runBlocking { graph.alarms.save(alarm()) }
        graph.alarmControls.ringing.value =
            RingingAlarm(graph.alarms.current.value.single(), station)
        show()
        asked.tryEmit(Destination.Alarms)
        compose.waitForIdle()

        repeat(2) {
            compose.onNode(isToggleable()).performClick()
            compose.waitForIdle()
        }
        graph.alarmControls.ringing.update { it?.copy(changed = true) }
        compose.waitForIdle()

        assertEquals(false, shows("Ringing now"))
        assertEquals(true, shows("Next alarm"))
    }

    @Test
    fun undoOfAnAlarmThatCannotRingSaysSo() {
        runBlocking { graph.alarms.save(alarm()) }
        show()
        asked.tryEmit(Destination.Alarms)
        compose.waitForIdle()
        graph.alarmControls.obstacles = setOf(AlarmObstacle.NotAllowed)
        tap("07:00")
        compose.onNodeWithText("Delete").performScrollTo().performClick()
        compose.waitUntil(5_000) { shows("Alarm deleted") }
        // Away from the page of alarms, a tab since the alarm, which has a card for it.
        tap("Stations")

        compose.onNodeWithText("Undo").performClick()

        compose.waitUntil(30_000) { shows("Your alarms cannot ring") }
    }

    /** Off, an alarm that cannot ring is nothing to warn of; on again, it is. */
    @Test
    fun alarmsSwitchedOnThatCannotRingSaySo() {
        graph.alarmControls.obstacles = setOf(AlarmObstacle.NotAllowed)
        runBlocking { graph.alarms.save(alarm()) }
        switchAlarms(on = false)
        show()
        assertEquals(false, shows("Your alarms cannot ring"))

        switchAlarms(on = true)

        compose.waitUntil(30_000) { shows("Your alarms cannot ring") }
    }

    @Test
    fun whenAnAlarmRingsIsNotSaidAnyMoreOnceAlarmsAreOff() {
        addAlarm()
        chooseStation()
        compose.waitUntil(5_000) { saysWhen() }

        switchAlarms(on = false)
        compose.waitForIdle()

        assertEquals(false, saysWhen())
    }

    /** What followed Save follows a new alarm: when it rings, in the snackbar. */
    @Test
    fun aNewAlarmAnotherTimeAndTheSwitchSayWhenItRings() {
        addAlarm()
        chooseStation()
        compose.waitUntil(5_000) { saysWhen() }
        dismissMessage()

        tap("07:00")
        inWindow("Save").performClick()
        compose.waitForIdle()
        assertEquals("The same time says nothing", false, saysWhen())

        compose.onNode(hasContentDescription("Monday")).performClick()
        compose.waitForIdle()
        assertEquals("A day says nothing", false, saysWhen())

        compose.onNode(isToggleable() and hasContentDescription("Alarm at 07:00")).performClick()
        compose.waitForIdle()
        assertEquals("Off says nothing", false, saysWhen())
        compose.onNode(isToggleable() and hasContentDescription("Alarm at 07:00")).performClick()
        compose.waitUntil(5_000) { saysWhen() }
    }

    /**
     * The message says that the screen can be turned off. Off at once, it hides before its time,
     * and comes back with the screen, unless the alarm has rung by then.
     */
    @Test
    fun thatTryItRingsInAMinuteIsNotSaidAnyMoreOnceItHasRung() {
        fun tried() = shows("Rings in 1 minute")
        fun screen(on: Boolean) {
            compose.activityRule.scenario.moveToState(if (on) RESUMED else CREATED)
            compose.waitForIdle()
        }
        runBlocking { graph.alarms.save(alarm()) }
        showAlarms()
        tap("07:00")
        compose.onNode(hasText("Try it") and hasClickAction()).performScrollTo().performClick()
        compose.waitUntil(5_000) { tried() }

        screen(on = false)
        screen(on = true)
        compose.waitUntil(5_000) { tried() }

        screen(on = false)
        val alarm = graph.alarms.current.value.single()
        graph.alarmControls.ringing.value = RingingAlarm(alarm, station, trial = true)
        compose.waitForIdle()
        graph.alarmControls.ringing.value = null
        screen(on = true)

        assertEquals(false, tried())
    }

    /** Keep listening in the bar goes on in Now playing, and Back returns to the page shown. */
    @Test
    fun keepListeningOpensNowPlaying() {
        showAlarms()

        keepListening()

        page(Destination.NowPlaying).assertIsDisplayed()
        back()
        page(Destination.Alarms).assertIsDisplayed()
    }

    /** The pane shows Now playing already. */
    @Test
    @Config(qualifiers = "en-rGB-w1280dp-h900dp-xhdpi")
    fun keepListeningBesideThePaneStaysOnThePage() {
        showAlarms()
        compose.onNodeWithTag(FrameTags.PANE).assertIsDisplayed()

        keepListening()

        page(Destination.Alarms).assertIsDisplayed()
    }

    /** The time it says would be wrong once the alarm rings on another day, or not at all. */
    @Test
    fun whenItRingsIsNotSaidAnyMoreOnceThatChanges() {
        addAlarm()
        chooseStation()
        compose.waitUntil(5_000) { saysWhen() }
        compose.onNode(hasText("Vibrate") and hasClickAction()).performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals("Vibrate changes no time", true, saysWhen())

        compose.onNode(hasContentDescription("Monday")).performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals("Another day", false, saysWhen())

        val switch = isToggleable() and hasContentDescription("Alarm at 07:00")
        repeat(2) {
            compose.onNode(switch).performScrollTo().performClick()
            compose.waitForIdle()
        }
        compose.waitUntil(5_000) { saysWhen() }
        compose.onNode(switch).performClick()
        compose.waitForIdle()
        assertEquals("Off", false, saysWhen())
    }

    /** From a station's menu, over its page, though Alarms is a tab further down by then. */
    @Test
    fun setAlarmReturnsToThePageItWasOpenedOver() {
        runBlocking { graph.alarms.save(alarm()) }
        show()
        tap("Alarms")
        tap("Favourites")

        setAlarm()
        page(Destination.SetAlarm(station.id)).assertIsDisplayed()
        inWindow("Cancel").performClick()
        compose.waitForIdle()
        page(Destination.Favourites).assertIsDisplayed()
        assertEquals(1, graph.alarms.current.value.size)

        setAlarm()
        inWindow("Save").performClick()
        compose.waitForIdle()
        page(Destination.SetAlarm(station.id)).assertIsDisplayed()
        node("Delete").assertIsDisplayed()
        assertEquals(2, graph.alarms.current.value.size)
        back()
        page(Destination.Favourites).assertIsDisplayed()
    }

    /** Back on the time window is its Cancel. */
    @Test
    fun backFromTheTimeWindowOfSetAlarmLeavesItsPageToo() {
        show()
        tap("Favourites")
        setAlarm()

        Espresso.pressBack()
        compose.waitForIdle()

        page(Destination.Favourites).assertIsDisplayed()
        assertEquals(emptyList<Alarm>(), graph.alarms.current.value)
    }

    /** Its page is on the back stack once: brought up from under the player, it asks again. */
    @Test
    fun setAlarmAgainForTheSameStationAsksAgain() {
        graph.player.state.value = SampleData.playing
        val playing = (SampleData.playing.item as PlayerItem.LiveStation).station
        show()
        compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()
        setAlarmInThePlayer()
        inWindow("Save").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()
        page(Destination.NowPlaying).assertIsDisplayed()

        setAlarmInThePlayer()
        page(Destination.SetAlarm(playing.id)).assertIsDisplayed()
        inWindow("Cancel").performClick()
        compose.waitForIdle()

        page(Destination.NowPlaying).assertIsDisplayed()
        assertEquals(1, graph.alarms.current.value.size)
    }

    @Test
    fun undoPutsADeletedAlarmBackAsItWas() {
        runBlocking { graph.alarms.save(alarm(setOf(DayOfWeek.MONDAY)).copy(vibrate = true)) }
        val before = graph.alarms.current.value
        show()
        asked.tryEmit(Destination.Alarms)
        compose.waitForIdle()
        tap("07:00")

        compose.onNodeWithText("Delete").performScrollTo().performClick()
        compose.waitUntil(5_000) { shows("Alarm deleted") }
        assertEquals(emptyList<Alarm>(), graph.alarms.current.value)
        assertEquals(true, shows("No alarms yet"))
        compose.onNodeWithText("Undo").performClick()
        compose.waitForIdle()

        assertEquals(before, graph.alarms.current.value)
        node("07:00").assertIsDisplayed()
    }

    /** Selected on the page, deleted together, and put back together. */
    @Test
    fun undoPutsBackEveryAlarmDeletedTogether() {
        saveThree()
        val before = graph.alarms.current.value
        showAlarms()
        select("07:00")
        tap("09:00")

        bar("Delete")
        compose.waitUntil(5_000) { shows("2 alarms deleted") }
        assertEquals(1, graph.alarms.current.value.size)
        compose.onNodeWithText("Undo").performClick()
        compose.waitForIdle()

        assertEquals(before.toSet(), graph.alarms.current.value.toSet())
        assertEquals("Selected no more", false, shows("selected"))
    }

    @Test
    fun backEndsSelectingAndThenLeavesThePage() {
        saveThree()
        showAlarms()
        select("07:00")

        back()
        assertEquals(false, shows("selected"))
        page(Destination.Alarms).assertIsDisplayed()

        back()
        page(Destination.Alarms).assertDoesNotExist()
    }

    /** Whatever order they are told in. */
    @Test
    fun ofAlarmsSetTogetherTheMessageIsOfTheNextToRing() {
        val now = LocalTime.now()
        val (next, later) =
            listOf(now.plusHours(2), now.plusHours(5)).map {
                alarm().copy(hour = it.hour, minute = it.minute)
            }
        val frame =
            AlarmsFrameViewModel(graph.alarms, graph.alarmControls, graph.settings, graph.backup)

        for (told in listOf(listOf(next, later), listOf(later, next))) {
            frame.set(told)
            assertEquals(next, (frame.state.value.notice as AlarmNotice.Set).alarm)
        }
    }

    /** Add alarm takes the place of Delete, which asks nothing. */
    @Test
    fun aDoubleTapOnDeleteAddsNoAlarm() {
        saveThree()
        showAlarms()
        select("07:00")
        val delete = compose.onNode(hasContentDescription("Delete") and hasClickAction())
        val at = delete.fetchSemanticsNode().boundsInRoot.center

        compose.mainClock.autoAdvance = false
        delete.performClick()
        pass(150)
        compose.onRoot().performTouchInput { click(at) }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        assertEquals(2, graph.alarms.current.value.size)
        compose.onAllNodes(isDialog()).assertCountEquals(0)
    }

    @Test
    fun alarmsTurnedOnTogetherSayWhenTheNextOfThemRings() {
        // From the device's clock, as the message is.
        val now = LocalTime.now()
        val times =
            listOf(now.plusHours(5), now.plusHours(2)).map {
                "%02d:%02d".format(it.hour, it.minute)
            }
        runBlocking {
            for (time in times) {
                val (hour, minute) = time.split(":").map(String::toInt)
                graph.alarms.save(alarm().copy(hour = hour, minute = minute, on = false))
            }
        }
        showAlarms()
        select(times[0])
        bar("Select all")

        turnOn()
        compose.waitUntil(5_000) { saysWhen() }

        assertEquals(true, shows("rings in 1\u00A0hr") || shows("rings in 2\u00A0hrs"))
        assertEquals(listOf(true, true), graph.alarms.current.value.map { it.on })
    }

    @Test
    fun alarmsTurnedOnTogetherAskForThePermission() {
        graph.alarmControls.obstacles = setOf(AlarmObstacle.NotAllowed)
        saveThree(on = false)
        showAlarms()
        select("07:00")
        bar("Select all")

        turnOn()

        window("Allow alarms")
    }

    private fun turnOn() {
        bar("More options")
        compose.onNode(hasText("Turn on") and hasAnyAncestor(isPopup())).performClick()
        compose.waitForIdle()
    }

    private fun saveThree(on: Boolean = true) = runBlocking {
        for (hour in listOf(7, 9, 11)) graph.alarms.save(alarm().copy(hour = hour, on = on))
    }

    private fun showAlarms() {
        show()
        asked.tryEmit(Destination.Alarms)
        compose.waitForIdle()
    }

    /** Not offered in the bar until the station sounds. */
    private fun keepListening() {
        val connecting = RingingAlarm(alarm(), station)
        graph.alarmControls.ringing.value = connecting
        compose.waitForIdle()
        compose.onNode(hasText("Stop") and hasClickAction()).assertIsDisplayed()
        compose.onNodeWithText("Keep listening").assertDoesNotExist()
        graph.alarmControls.ringing.value = connecting.copy(phoneSound = false)
        compose.waitForIdle()
        tap("Keep listening")
        assertEquals(listOf("keepListening"), graph.alarmControls.calls)
    }

    private fun select(time: String) {
        node(time).performTouchInput { longClick() }
        compose.onNode(hasText("Select") and hasAnyAncestor(isPopup())).performClick()
        compose.waitForIdle()
    }

    /** Taps the button of the selection bar labelled [label]. */
    private fun bar(label: String) {
        compose.onNode(hasContentDescription(label) and hasClickAction()).performClick()
        compose.waitForIdle()
    }

    private fun alarm(days: Set<DayOfWeek> = emptySet()) =
        Alarm(stationId = station.id, hour = 7, minute = 0, days = days)

    /** The Alarms switch in Settings. */
    private fun switchAlarms(on: Boolean) = graph.settings.settings.update { it.copy(alarms = on) }

    private fun show() {
        compose.setContent { RadioHzApp(graph, asked) }
        compose.waitForIdle()
    }

    /** Add alarm, up to the sheet of stations: no alarm has one to start from. */
    private fun addAlarm() {
        show()
        asked.tryEmit(Destination.Alarms)
        compose.waitForIdle()
        tap("Add alarm")
        inWindow("Save").performClick()
        compose.waitForIdle()
    }

    /** Chooses the station in the sheet, and [thenTap] while the sheet slides away. */
    private fun chooseStation(thenTap: Station? = null) {
        fun row(station: Station) =
            compose.onNode(
                hasText(station.name) and isSelectable() and hasAnyAncestor(isDialog()),
            )
        val second = thenTap?.let(::row)
        compose.mainClock.autoAdvance = second == null
        row(station).performClick()
        if (second != null) {
            pass(50)
            second.performClick()
            pass(1_000)
            compose.mainClock.autoAdvance = true
        }
        compose.waitForIdle()
    }

    /** Set alarm, in the menu of a station of Favourites. */
    private fun setAlarm() {
        node(station.name).performTouchInput { longClick() }
        compose.onNode(hasText("Set alarm") and hasAnyAncestor(isPopup())).performClick()
        compose.waitForIdle()
    }

    private fun setAlarmInThePlayer() {
        compose.onNode(hasContentDescription("More options for Now playing")).performClick()
        compose.onNode(hasText("Set alarm") and hasAnyAncestor(isPopup())).performClick()
        compose.waitForIdle()
    }

    private fun inWindow(text: String) =
        compose.onNode(hasText(text) and hasClickAction() and hasAnyAncestor(isDialog()))

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    /** Waits for the message shown to go by itself. */
    private fun dismissMessage() {
        compose.mainClock.advanceTimeBy(20_000)
        compose.waitUntil(5_000) { !saysWhen() }
    }

    private fun page(destination: Destination) = compose.onNode(hasTestTag(destination.toString()))

    /** The message of when an alarm rings, within a day or later. */
    private fun saysWhen() = shows("Alarm rings in") || shows("Alarm set for")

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

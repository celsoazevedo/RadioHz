package com.celsoazevedo.radiohz.ui.alarms

import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityNodeInfo.ACTION_COLLAPSE
import android.view.accessibility.AccessibilityNodeInfo.ACTION_EXPAND
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.AlarmRepository
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.data.model.AlarmChoices
import com.celsoazevedo.radiohz.data.model.Favourite
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.StationAlarm
import com.celsoazevedo.radiohz.playback.AlarmObstacle
import com.celsoazevedo.radiohz.playback.RingingAlarm
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.menuActions
import com.celsoazevedo.radiohz.testing.performServiceAction
import com.celsoazevedo.radiohz.testing.screenReaderStops
import com.celsoazevedo.radiohz.testing.textLayouts
import com.celsoazevedo.radiohz.testing.throughAParcel
import com.celsoazevedo.radiohz.ui.components.LocalLogoLoader
import com.celsoazevedo.radiohz.ui.components.LocalSnackbarHostState
import com.celsoazevedo.radiohz.ui.components.TEST_CLOCK
import com.celsoazevedo.radiohz.ui.format.LocalClock
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.stations.SearchFilters
import com.celsoazevedo.radiohz.ui.stations.searchFor
import com.celsoazevedo.radiohz.ui.theme.RadioHzTheme
import java.io.IOException
import java.time.DayOfWeek
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The page of alarms (docs/features/alarms.md), against the app graph's fakes. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class AlarmsScreenTest {
    private val compose = createComposeRule()

    /** The search results in the sheet of stations are a paged list ([UiDispatcherReset]). */
    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val graph = TestAppGraph().withSampleData()
    private val jazz = SampleData.harbourJazz
    private val talk = SampleData.meadowTalk
    private val alarms = FailingAlarms(graph.alarms)
    private val navigator = RecordingNavigator()

    /** The page's, but for one made after the process has ended. */
    private lateinit var model: AlarmsViewModel
    private val snackbars = SnackbarHostState()
    private val weekdays =
        setOf(
            DayOfWeek.MONDAY,
            DayOfWeek.TUESDAY,
            DayOfWeek.WEDNESDAY,
            DayOfWeek.THURSDAY,
            DayOfWeek.FRIDAY,
        )

    /** Its time, days and station come from the last alarm, the rest from Settings. */
    @Test
    fun addAlarmStartsFromTheAlarmSavedLastAndRingsAsSettingsSay() {
        val last =
            alarm(6, talk.id, setOf(DayOfWeek.MONDAY), on = false)
                .copy(minute = 30, riseSeconds = 0, snoozeLimit = 3, playMinutes = 120)
        save(alarm(5))
        save(last)
        val choices = AlarmChoices(15, snoozeLimit = 1, 300, playMinutes = null, vibrate = true)
        runBlocking { graph.settings.update { it.copy(newAlarms = choices) } }
        show()

        tapAdd()
        type("06", "08")
        type("30", "15")
        tapInWindow("Save")

        val added = stored().last()
        assertEquals(
            Alarm(added.id, talk.id, 8, 15, setOf(DayOfWeek.MONDAY), savedAt = added.savedAt)
                .with(choices),
            added,
        )
        assertEquals(3, stored().size)
        compose.onNodeWithText("Delete").assertIsDisplayed()
        top("08:15").assertIsDisplayed()
        assertEquals(emptyList<Any>(), navigator.calls)
    }

    @Test
    fun theFirstAlarmIsForSevenAndTakesTheStationChosen() {
        show()

        tapAdd()
        tapInWindow("Save")
        window("Station for 07:00")
        assertEquals(emptyList<Alarm>(), stored())
        choose(jazz)

        assertEquals(alarm(7), stored().single().asChosen())
        top("07:00").assertIsDisplayed()
    }

    /** Closing the sheet adds nothing; Add alarm then starts at the time that was chosen. */
    @Test
    fun aNewAlarmLeftWithoutAStationKeepsItsTimeForTheNextTry() {
        show()
        tapAdd()
        type("07", "05")
        type("00", "40")
        tapInWindow("Save")

        compose.onNode(hasContentDescription("Close") and inWindow).performClick()
        compose.waitForIdle()
        compose.onAllNodes(isDialog()).assertCountEquals(0)
        assertEquals(emptyList<Alarm>(), stored())

        tapAdd()
        tapInWindow("Save")
        choose(jazz)
        assertEquals(alarm(5).copy(minute = 40), stored().single().asChosen())
    }

    /** What the directories find joins the favourites, and can be chosen as they are. */
    @Test
    fun aStationFoundBySearchCanBeChosen() {
        val found = SampleData.riversideClassical
        val search = checkNotNull(searchFor(found.name, SearchFilters()))
        graph.stations.setList(search, ListState.Showing(listOf(found)))
        save(alarm(7))
        show()
        tap(hasText("07:00"))
        tap(hasText(jazz.name) and hasText("Station"))
        compose.onAllNodes(hasText(found.name) and inWindow).assertCountEquals(0)

        compose.onNode(hasSetTextAction() and inWindow).performTextInput(found.name)
        compose.waitUntil(5_000) {
            compose
                .onAllNodes(hasText(found.name) and isSelectable() and inWindow)
                .fetchSemanticsNodes()
                .size == 1
        }
        choose(found)

        assertEquals(found.id, stored().single().stationId)
        compose.onAllNodes(isDialog()).assertCountEquals(0)
    }

    /** Typing goes on for a while before a search starts, when nothing is known to be missing. */
    @Test
    fun noStationIsSaidToBeMissingBeforeTheSearch() {
        graph.stations.setList(
            checkNotNull(searchFor("Riverside", SearchFilters())),
            ListState.Empty,
        )
        save(alarm(7))
        show()
        tap(hasText("07:00"))
        tap(hasText(jazz.name) and hasText("Station"))
        val none = hasText("No stations found") and inWindow

        compose.mainClock.autoAdvance = false
        compose.onNode(hasSetTextAction() and inWindow).performTextInput("Riverside")
        repeat(10) {
            compose.mainClock.advanceTimeByFrame()
            compose.onAllNodes(none).assertCountEquals(0)
        }
        compose.mainClock.autoAdvance = true
        compose.waitUntil(5_000) { compose.onAllNodes(none).fetchSemanticsNodes().size == 1 }
    }

    /**
     * The logos of the five stations past the last on screen are asked for too (docs/data.md,
     * fetching), of the favourites and of what a search finds under them.
     */
    @Test
    fun theSheetAsksForTheLogosOfTheStationsAboutToShow() {
        fun stations(name: String) =
            List(30) { jazz.copy(id = "$name $it", name = "$name $it", favicon = "$name/$it.png") }
        val favourites = stations("Favourite")
        val found = stations("Riverside")
        graph.favourites.put(
            favourites.mapIndexed { n, it -> Favourite(it, n, SampleData.NOW, null) },
        )
        graph.stations.setList(
            checkNotNull(searchFor("Riverside", SearchFilters())),
            ListState.Showing(found),
        )
        save(alarm(7))
        show()
        tap(hasText("07:00"))
        tap(hasText(jazz.name) and hasText("Station"))

        assertAsksForTheNextFive(favourites)
        // One favourite's name holds it too, so its heading and row are above what is found.
        graph.favourites.put(
            listOf(Favourite(jazz.copy(name = "Riverside Jazz"), 0, SampleData.NOW, null)),
        )
        compose.onNode(hasSetTextAction() and inWindow).performTextInput("Riverside")
        compose.waitUntil(5_000) { shown(found) > 0 }
        compose.waitForIdle()
        assertAsksForTheNextFive(found)
    }

    /** How many of [stations], a list's first on, are on screen in the sheet, whole or in part. */
    private fun shown(stations: List<Station>) = stations.count { station ->
        val rows = compose.onAllNodes(hasText(station.name) and isSelectable() and inWindow)
        rows.fetchSemanticsNodes().any { !it.boundsInRoot.isEmpty }
    }

    private fun assertAsksForTheNextFive(stations: List<Station>) {
        val asked = graph.logoStore.requested.map { it.id }.toSet()
        assertEquals(
            stations.take(shown(stations) + 5).map { it.id },
            stations.map { it.id }.filter { it in asked },
        )
    }

    /** The sheet is named by the alarm's time, and each station is a radio button. */
    @Test
    fun theSheetOfStationsReadsAsOneChoice() {
        runBlocking { graph.favourites.add(talk.id) }
        save(alarm(7))
        show()
        tap(hasText("07:00"))
        tap(hasText(jazz.name) and hasText("Station"))

        val stops = compose.screenReaderStops()
        assertEquals("Station for 07:00 [heading]", stops.single { "Station for" in it })
        assertEquals(1, stops.count { jazz.name in it && "[radio button, selected]" in it })
        assertEquals(1, stops.count { talk.name in it && "[radio button, not selected]" in it })
        compose.assertAccessible()
    }

    /** Set alarm is for the station whose menu it was in, at the last one's time. */
    @Test
    fun setAlarmAsksForATimeForItsStation() {
        save(alarm(6, talk.id))
        show(station = jazz.id)

        window("Add alarm")
        tapInWindow("Save")

        assertEquals(alarm(6), stored().last().asChosen())
        assertEquals(emptyList<Any>(), navigator.calls)
    }

    @Test
    fun cancelAddsNothingAndOnlySetAlarmLeavesThePage() {
        save(alarm(6))
        show(station = jazz.id)

        tapInWindow("Cancel")
        assertEquals(listOf<Any>(RecordingNavigator.BACK), navigator.calls)

        // Add alarm on Set alarm's page is the page's own.
        tapAdd()
        tapInWindow("Cancel")
        assertEquals(1, navigator.calls.size)
        assertEquals(1, stored().size)
    }

    /** The clock takes the hour, then the minutes, and the window says when that rings. */
    @Test
    fun theClockSetsTheTimeAndSaysWhenItRings() {
        save(alarm(7, days = weekdays))
        show()
        tap(hasText("07:00"))
        tap(hasText("07:00"))
        compose.onNodeWithText("Rings in 12\u00A0hrs, 30\u00A0mins").assertIsDisplayed()

        tapOnClock("19 hours")
        // Material shows the minutes a moment after the hour is let go.
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasContentDescription("45 minutes")).fetchSemanticsNodes().size == 1
        }
        compose.waitForIdle()
        // Not with the hours, whose two rings Material puts closer than 48 dp: typing is for whom
        // they are too close.
        compose.assertAccessible()
        tapOnClock("45 minutes")
        // It is Sunday evening, past the last of its days before Monday.
        compose.onNodeWithText("Rings Mon 7 Dec, 19:45").assertIsDisplayed()
        tapInWindow("Save")

        assertEquals(listOf(19 to 45), stored().map { it.hour to it.minute })
    }

    /** A new alarm has the days of the one saved last, so its first ring can be days away. */
    @Test
    fun theWindowOfANewAlarmCountsTheDaysItWillHave() {
        save(alarm(7, days = setOf(DayOfWeek.TUESDAY)))
        show()
        tapAdd()

        compose.onNodeWithText("Rings Tue 8 Dec, 07:00").assertIsDisplayed()
    }

    /** Saving the time it has leaves an alarm that is off as it is, so no ring is promised. */
    @Test
    fun theWindowPromisesNoRingThatWouldNotCome() {
        save(alarm(7, on = false))
        show()
        tap(hasText("07:00"))
        tap(hasText("07:00"))
        val rings = hasText("Rings in", substring = true)
        compose.onAllNodes(rings).assertCountEquals(0)

        type("07", "25")
        compose.onAllNodes(rings).assertCountEquals(0)
        type("25", "08")
        compose.onAllNodes(rings).assertCountEquals(1)
    }

    /** The clock shows the last time that was one, and Save takes it. */
    @Test
    fun theClockAfterAMistypedHourHasATimeToSave() {
        save(alarm(7))
        show()
        tap(hasText("07:00"))
        tap(hasText("07:00"))
        type("07", "25")
        compose.onNode(hasText("Save") and inWindow).assertIsNotEnabled()

        compose.onNodeWithContentDescription("Switch to", substring = true).performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Rings in", substring = true).assertIsDisplayed()
        tapInWindow("Save")
        assertEquals(1, stored().size)
        compose.onAllNodes(isDialog()).assertCountEquals(0)
    }

    /** Material's own AM and PM are too small a target. */
    @Test fun theClockWithTwelveHourTimesCanBeTappedAndRead() = twelveHours(clock = true)

    @Test
    @Config(qualifiers = "+w360dp-h740dp", fontScale = 1.3f)
    fun theClockWithTwelveHourTimesFitsANarrowPhone() = twelveHours(clock = true)

    /** Where AM and PM would not fit, the time is typed. */
    @Test
    @Config(qualifiers = "+w320dp-h640dp")
    fun theNarrowestPhoneTypesTwelveHourTimes() = twelveHours(clock = false)

    @Test @Config(fontScale = 2f) fun largeTextTypesTwelveHourTimes() = twelveHours(clock = false)

    private fun twelveHours(clock: Boolean) {
        Settings.System.putString(
            ApplicationProvider.getApplicationContext<Context>().contentResolver,
            Settings.System.TIME_12_24,
            "12",
        )
        save(alarm(7))
        show(station = jazz.id)

        compose
            .onAllNodes(hasContentDescription("Switch to text", substring = true))
            .assertCountEquals(if (clock) 1 else 0)
        compose.assertAccessible()
        compose.onNode(hasText("p.m.") and hasClickAction() and inWindow).performClick()
        tapInWindow("Save")
        assertEquals(19, stored().last().hour)
    }

    /** Where the arrow is, beside the time, nothing but the card answers. */
    @Test
    fun theArrowOpensAndClosesACardFromTheSameSpot() {
        save(alarm(7))
        show()
        val before = stored()
        val time = compose.onNode(hasText("07:00"), useUnmergedTree = true).bounds()
        // 4 dp after the time, 24 dp wide, two pixels to a dp.
        val arrow = Offset(time.right + 2 * (4 + 12), time.center.y)
        val opened = SemanticsMatcher.keyIsDefined(SemanticsActions.Collapse)

        for (open in listOf(true, false)) {
            compose.onRoot().performTouchInput { click(arrow) }
            compose.waitForIdle()
            compose.onAllNodes(opened).assertCountEquals(if (open) 1 else 0)
            compose.onAllNodes(isDialog()).assertCountEquals(0)
        }
        assertEquals(before, stored())
    }

    /** At this size the station is under the time, and leaves no gap there as the card opens. */
    @Test
    @Config(qualifiers = "+w320dp-h1600dp", fontScale = 2f)
    fun anOpenCardHasNoGapUnderItsTime() {
        save(alarm(7))
        show()
        fun time() = compose.onNode(hasText("07:00"), useUnmergedTree = true).bounds()
        val station = compose.onNode(hasText(jazz.name), useUnmergedTree = true).bounds()
        assertTrue("$station is under ${time()}", station.top >= time().bottom)

        tap(hasText("07:00"))

        val day = compose.onNode(hasContentDescription("Monday")).bounds()
        val gap = (day.top - time().bottom) / 2
        assertTrue("$gap dp from the time to the days", gap in 0f..16f)
    }

    /** An open card does not show its logo, which a closed one dims while the alarm is off. */
    @Test
    fun aCardSwitchedWhileOpenLooksTheSameClosedAsOneSwitchedClosed() {
        save(alarm(7))
        show()
        fun card() =
            compose.onNode(hasText("07:00") and hasClickAction()).captureToImage().asAndroidBitmap()
        val on = card()
        tap(switch("07:00"))
        val off = card()
        tap(switch("07:00"))

        for ((switches, expected) in listOf(2 to on, 1 to off, 2 to off, 1 to on)) {
            tap(hasText("07:00"))
            repeat(switches) { tap(switch("07:00")) }
            top("07:00").performClick()
            compose.waitForIdle()
            val now = if (stored().single().on) "on" else "off"
            assertTrue("Switched $switches times, now $now", card().sameAs(expected))
        }
    }

    /**
     * The second tap of a double tap lands on what has come under the finger, not yet seen: the
     * days of the card it opens, or, as another closes above it, Vibrate and Delete.
     */
    @Test
    fun aDoubleTapOnACardChangesNothingInIt() {
        listOf(7, 9, 11).forEach { save(alarm(it)) }
        show()
        val before = stored()
        for (open in listOf(false, true)) {
            for (at in listOf(0.2f, 0.5f, 0.8f)) {
                for (apart in listOf(96L, 144L, 200L, 300L)) {
                    if (open) tap(hasText("07:00"))
                    val card = compose.onNode(hasText("09:00") and hasClickAction()).bounds()
                    val finger = Offset(card.left + card.width * 0.2f, card.top + card.height * at)
                    doubleTap(finger, apart)

                    assertEquals("At $at, $apart ms apart, one open: $open", before, stored())
                    // A second tap on the card's time asks for another, which changes nothing.
                    if (compose.onAllNodes(isDialog()).fetchSemanticsNodes().isNotEmpty()) {
                        tapInWindow("Cancel")
                    }
                    collapse(hasContentDescription("Alarm at", substring = true))
                }
            }
        }
    }

    @Test
    fun aDoubleTapOnAChoiceOnlyOpensIt() {
        save(alarm(7))
        show()
        tap(hasText("07:00"))
        val before = stored()
        for ((open, tapped) in
            listOf("Snooze" to "Play for", "Snooze" to "Snooze limit", "Play for" to "Snooze")) {
            for (apart in listOf(96L, 144L, 200L, 300L)) {
                tap(hasText(open))
                val row = compose.onNode(hasText(tapped) and hasClickAction()).bounds()
                doubleTap(row.center, apart)
                assertEquals("$tapped, $apart ms apart", before, stored())
                collapse(!hasContentDescription("Alarm at 07:00"))
            }
        }
    }

    private fun SemanticsNodeInteraction.bounds(): Rect = fetchSemanticsNode().boundsInRoot

    private fun doubleTap(at: Offset, apartMillis: Long) {
        compose.mainClock.autoAdvance = false
        compose.onRoot().performTouchInput { click(at) }
        compose.mainClock.advanceTimeBy(apartMillis)
        compose.onRoot().performTouchInput { click(at) }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    /** Closes the one of [what] that is open, if any. */
    private fun collapse(what: SemanticsMatcher) {
        val open =
            compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.Collapse) and what)
        if (open.fetchSemanticsNodes().isNotEmpty()) open[0].performClick()
        compose.waitForIdle()
    }

    /** Held sideways, a phone has no room for the clock. */
    @Test
    @Config(qualifiers = "+w891dp-h411dp")
    fun aShortWindowTakesTheTimeTyped() {
        save(alarm(7))
        show()
        tapAdd()
        compose.onAllNodes(hasContentDescription("Switch", substring = true)).assertCountEquals(0)

        type("07", "09")
        tapInWindow("Save")
        assertEquals(9, stored().last().hour)
    }

    /** The time input keeps the last time that is one behind what it shows, which must not ring. */
    @Test
    fun aTimeThatIsNotOneCannotBeSaved() {
        save(alarm(7))
        show()
        tapAdd()

        type("07", "25")
        compose.onNodeWithText("Save").assertIsNotEnabled()

        type("25", "08")
        compose.onNodeWithText("Save").assertIsEnabled()
    }

    /** Material's hour field, while it is the one chosen, moves on to the minutes when touched. */
    @Test
    fun touchingTheHourAndTypingChangesTheHour() {
        save(alarm(7))
        show()
        tap(hasText("07:00"))
        tap(hasText("07:00"))
        window("Edit alarm")

        typeInstead()
        compose.onAllNodes(hasText("07") and inWindow)[0].performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction() and isFocused()).performTextInput("1")
        compose.onNode(hasSetTextAction() and isFocused()).performTextInput("0")
        tapInWindow("Save")

        assertEquals(listOf(10 to 0), stored().map { it.hour to it.minute })
    }

    @Test
    fun aNewTimeTurnsAnAlarmOnAndTheSameTimeChangesNothing() {
        save(alarm(7, on = false))
        val before = stored()
        show()
        tap(hasText("07:00"))

        tap(hasText("07:00"))
        tapInWindow("Save")
        assertEquals(before, stored())

        tap(hasText("07:00"))
        type("07", "08")
        tapInWindow("Save")
        assertEquals(alarm(8), stored().single().asChosen())
        top("08:00").assertIsDisplayed()
    }

    /** Every choice in the card, one after another, and the alarm stays off and as last saved. */
    @Test
    fun eachChoiceIsStoredAtOnceAndLeavesTheAlarmOff() {
        runBlocking { graph.favourites.add(talk.id) }
        val id = save(alarm(7, days = setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY), on = false))
        val savedAt = stored().single().savedAt
        show()
        tap(hasText("07:00"))

        tap(hasContentDescription("Monday"))
        tap(hasContentDescription("Friday"))
        compose.onNodeWithText("Tue and Fri").assertIsDisplayed()
        choose("Snooze", "20\u00A0minutes")
        choose("Snooze limit", "3 times")
        choose("Volume rises over", "Off")
        choose("Play for", "Until stopped")
        tap(hasText("Vibrate"))
        tap(hasText("Harbour Jazz") and hasText("Station"))
        compose.onNode(hasText(jazz.name) and isSelected() and inWindow).assertExists()
        choose(talk)

        assertEquals(
            Alarm(
                id = id,
                stationId = talk.id,
                hour = 7,
                minute = 0,
                days = setOf(DayOfWeek.TUESDAY, DayOfWeek.FRIDAY),
                on = false,
                riseSeconds = 0,
                snoozeMinutes = 20,
                snoozeLimit = 3,
                playMinutes = null,
                vibrate = true,
                savedAt = savedAt,
            ),
            stored().single(),
        )
    }

    /** The card's rows are rows as any other (docs/design-system.md, type). */
    @Test
    fun theNamesOfTheChoicesAreInOneStyle() {
        save(alarm(7))
        show()
        tap(hasText("07:00"))

        fun styleOf(name: SemanticsMatcher) =
            textLayouts(compose.onNode(name, useUnmergedTree = true).fetchSemanticsNode())
                .single()
                .layoutInput
                .style
        val station = styleOf(hasText(jazz.name) and hasAnySibling(hasText("Station")))
        listOf("Snooze", "Snooze limit", "Volume rises over", "Play for", "Vibrate").forEach {
            assertEquals(it, station, styleOf(hasText(it)))
        }
    }

    /** Taps the card has not been drawn again between: each counts from what is stored. */
    @Test
    fun quickTapsAllCount() {
        save(alarm(7))
        show()
        tap(hasText("07:00"))

        compose.mainClock.autoAdvance = false
        listOf("Monday", "Tuesday", "Tuesday", "Friday").forEach {
            compose.onNode(hasContentDescription(it)).performClick()
        }
        compose.onNodeWithText("Vibrate").performClick()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        assertEquals(
            alarm(7, days = setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY)).copy(vibrate = true),
            stored().single().asChosen(),
        )
    }

    @Test
    fun oneCardIsOpenAtATime() {
        save(alarm(7))
        save(alarm(9))
        show()

        tap(hasText("07:00"))
        tap(hasText("09:00"))
        compose.onAllNodesWithText("Delete").assertCountEquals(1)
        top("09:00").assertIsDisplayed()

        top("09:00").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Delete").assertCountEquals(0)
    }

    /** Down to its last button, though it opens under the window's foot or another place. */
    @Test
    fun aCardThatOpensOrMovesIsScrolledIntoView() {
        (8..18).forEach { save(alarm(it)) }
        save(alarm(6))
        show()

        tapAdd()
        type("06", "23")
        tapInWindow("Save")
        top("23:00").assertIsDisplayed()
        compose.onNodeWithText("Try it").assertIsDisplayed()

        tap(hasText("23:00"))
        type("23", "05")
        tapInWindow("Save")
        top("05:00").assertIsDisplayed()
        compose.onNodeWithText("Try it").assertIsDisplayed()
    }

    /** The first one too, under all that can stand in its way, on a small phone. */
    @Test
    @Config(qualifiers = "en-rGB-w360dp-h640dp-xhdpi")
    fun theFirstAlarmIsScrolledIntoView() {
        graph.alarmControls.obstacles = AlarmObstacle.entries.toSet()
        show()

        tapAdd()
        tapInWindow("Save")
        choose(jazz)

        compose.onNodeWithText("Try it").assertIsDisplayed()
    }

    /** A card that leaves the window as it closes, for one under it, is done closing. */
    @Test
    fun aCardScrolledAwayAsItClosesHoldsNothingUp() {
        (6..18).forEach { save(alarm(it)) }
        show()
        tap(hasText("06:00"))
        // Up to its last button, which stays under the header.
        val list = compose.onNode(hasScrollToIndexAction())
        val button = compose.onNodeWithText("Try it").fetchSemanticsNode().boundsInRoot
        val up = button.top - list.fetchSemanticsNode().boundsInRoot.top
        list.performTouchInput {
            down(bottomCenter)
            moveBy(Offset(0f, -viewConfiguration.touchSlop))
            moveBy(Offset(0f, -up))
            advanceEventTime(1_000)
            up()
        }
        compose.waitForIdle()
        compose.onNode(hasText("07:00") and hasClickAction()).performClick()
        compose.waitForIdle()

        tapAdd()
        type("18", "23")
        tapInWindow("Save")
        compose.onNodeWithText("Try it").assertIsDisplayed()
        top("23:00").assertIsDisplayed()
    }

    /** The card shows what is stored, and the snackbar says that it failed. */
    @Test
    fun aWriteThatFailsSaysSoAndTheCardStaysAsStored() {
        save(alarm(7))
        val before = stored()
        show()
        tap(hasText("07:00"))
        alarms.fails = true

        listOf<() -> Unit>(
                { tap(hasContentDescription("Monday")) },
                { compose.onNode(switch("07:00")).performClick() },
                {
                    tap(hasText("07:00"))
                    type("07", "08")
                    tapInWindow("Save")
                },
                {
                    tapAdd()
                    tapInWindow("Save")
                },
                { tap(hasText("Delete")) },
            )
            .forEach { change ->
                change()
                compose.waitForIdle()
                val said = checkNotNull(snackbars.currentSnackbarData)
                assertEquals(
                    "Could not make the change. Please try again.",
                    said.visuals.message,
                )
                said.dismiss()
                compose.waitForIdle()
                assertEquals(before, stored())
                compose.onNode(hasContentDescription("Monday")).assertIsOff()
                compose.onNode(switch("07:00")).assertIsOn()
                top("07:00").assertIsDisplayed()
            }
    }

    @Test fun whatIsOpenStaysThroughARotation() = whatIsOpenComesBack(processEnds = false)

    @Test fun whatIsOpenComesBackAfterTheProcessEnds() = whatIsOpenComesBack(processEnds = true)

    private fun whatIsOpenComesBack(processEnds: Boolean) {
        save(alarm(7))
        val page = show(processEnds)
        tap(hasText("07:00"))
        tap(hasText("Snooze"))

        page.emulateSavedInstanceStateRestore()
        tap(hasContentDescription("15\u00A0minutes"))
        assertEquals(15, stored().single().snoozeMinutes)

        tap(hasText("07:00"))
        type("07", "09")
        page.emulateSavedInstanceStateRestore()
        window("Edit alarm")
        tapInWindow("Save")

        assertEquals(listOf(9), stored().map { it.hour })
        top("09:00").assertIsDisplayed()
    }

    @Test fun aNewAlarmKeepsItsTimeThroughARotation() = aNewAlarmKeepsItsTime(processEnds = false)

    @Test fun aNewAlarmKeepsItsTimeAfterTheProcessEnds() = aNewAlarmKeepsItsTime(processEnds = true)

    /** The alarm waits, with the time typed, for its station, with the sheet open over the page. */
    private fun aNewAlarmKeepsItsTime(processEnds: Boolean) {
        val page = show(processEnds)
        tapAdd()
        type("07", "05")
        tapInWindow("Save")

        page.emulateSavedInstanceStateRestore()
        choose(jazz)

        assertEquals(alarm(5), stored().single().asChosen())
    }

    /** Set alarm asks once: not again as its page comes back with the time given. */
    @Test
    fun setAlarmDoesNotAskAgainAfterTheProcessEnds() {
        val page = show(processEnds = true, station = jazz.id)
        page.emulateSavedInstanceStateRestore()
        window("Add alarm")
        tapInWindow("Save")

        page.emulateSavedInstanceStateRestore()

        compose.onAllNodes(isDialog()).assertCountEquals(0)
        top("07:00").assertIsDisplayed()
        assertEquals(1, stored().size)
    }

    /** Press and hold opens the menu of a card, closed or open, and Delete there deletes. */
    @Test
    fun aCardHeldOpensItsMenu() {
        save(alarm(7))
        val other = save(alarm(9))
        show()

        hold(hasText("07:00"))
        listOf("Select", "Try it", "Delete").forEach { inMenu(it).assertIsDisplayed() }
        inMenu("Delete").performClick()
        compose.waitForIdle()

        assertEquals(listOf(other), stored().map { it.id })
        tap(hasText("09:00"))
        for (part in listOf(hasContentDescription("Alarm at 09:00"), hasText("09:00"))) {
            hold(part and !isToggleable())
            inMenu("Select").assertIsDisplayed()
            Espresso.pressBack()
            compose.waitForIdle()
        }
    }

    /** Selecting closes the open card, and a tap then selects a card and opens none. */
    @Test
    fun selectingTakesTapsUntilNoneIsSelected() {
        listOf(7, 9, 11).forEach { save(alarm(it)) }
        show()
        tap(hasText("07:00"))
        select("09:00")
        compose.onNodeWithText("1 selected").assertIsDisplayed()
        compose.onNodeWithText("Snooze").assertDoesNotExist()
        compose.onAllNodes(isToggleable()).assertCountEquals(0)

        tap(hasText("07:00"))
        hold(hasText("11:00"))
        compose.onNodeWithText("3 selected").assertIsDisplayed()
        compose.onAllNodes(isPopup()).assertCountEquals(0)
        listOf("07:00", "09:00", "11:00").forEach { tap(hasText(it)) }

        compose.onNodeWithText("Alarms").assertIsDisplayed()
        compose.onAllNodes(isToggleable()).assertCountEquals(3)
        compose.onNodeWithText("Snooze").assertDoesNotExist()
        assertEquals(3, stored().size)
    }

    @Test
    fun theAlarmsSelectedAreDeletedTogether() {
        listOf(7, 9, 11).forEach { save(alarm(it)) }
        show()
        select("07:00")
        tap(hasText("11:00"))

        inBar("Delete")

        assertEquals(listOf(9), stored().map { it.hour })
        compose.onNodeWithText("Alarms").assertIsDisplayed()
    }

    @Test
    fun theSelectionOutlastsARotationAndCloseEndsIt() {
        listOf(7, 9).forEach { save(alarm(it)) }
        val page = show()
        select("07:00")
        inBar("Select all")
        page.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("2 selected").assertIsDisplayed()

        inBar("Close selection")

        compose.onNodeWithText("Alarms").assertIsDisplayed()
        assertEquals(2, stored().size)
    }

    /** Also while the alarms are read again, as when the app comes back after a while. */
    @Test
    fun theBarCountsTheAlarmsSelectedWhileTheyAreRead() {
        listOf(7, 9).forEach { save(alarm(it)) }
        show()
        select("07:00")
        inBar("Select all")

        alarms.reads = emptyFlow()
        model.retry()
        compose.waitForIdle()

        compose.onNodeWithText("2 selected").assertIsDisplayed()
    }

    /** The second tap lands on what took the place of the tick, or of Close. */
    @Test
    fun aDoubleTapThatEndsSelectingChangesNothingElse() {
        listOf(7, 9).forEach { save(alarm(it)) }
        show()
        val before = stored()
        val switch = compose.onAllNodes(isToggleable())[0].bounds().center
        for (apart in listOf(96L, 144L, 200L, 300L)) {
            select("07:00")
            doubleTap(switch, apart)
            assertEquals("$apart ms apart", before, stored())
            compose.onNodeWithText("Alarms").assertIsDisplayed()

            select("07:00")
            val close = compose.onNode(hasContentDescription("Close selection")).bounds().center
            doubleTap(close, apart)
            compose.onNodeWithText("Alarms").assertIsDisplayed()
            assertEquals("$apart ms apart", emptyList<Any>(), navigator.calls)
        }
    }

    /** One that has gone meanwhile is not selected any more, nor when it comes back. */
    @Test
    fun anAlarmThatGoesLeavesTheSelection() {
        listOf(7, 9).forEach { save(alarm(it)) }
        val before = stored()
        show()
        select("07:00")

        runBlocking { graph.alarms.delete(listOf(before.first().id)) }
        compose.waitForIdle()
        compose.onNodeWithText("Alarms").assertIsDisplayed()
        graph.alarms.current.value = before
        compose.waitForIdle()

        compose.onNodeWithText("Alarms").assertIsDisplayed()
    }

    /** Only those that are not so already: one that is on keeps its snooze. */
    @Test
    fun turnOnAndTurnOffChangeOnlyTheAlarmsThatNeedIt() {
        val snoozed = save(alarm(7))
        save(alarm(9, on = false))
        save(alarm(11, on = false))
        runBlocking {
            graph.alarms.snoozed(stored().first { it.id == snoozed }, SampleData.NOW.plusSeconds(9))
        }
        val before = stored().first { it.id == snoozed }
        show()

        select("07:00")
        inBar("More options")
        inMenu("Turn off").assertIsDisplayed()
        compose.onNodeWithText("Turn on").assertDoesNotExist()
        Espresso.pressBack()
        compose.waitForIdle()
        tap(hasText("09:00"))
        inBar("More options")
        inMenu("Turn on").performClick()
        compose.waitForIdle()

        assertEquals(listOf(true, true, false), stored().map { it.on })
        assertEquals(before, stored().first { it.id == snoozed })
        compose.onNodeWithText("Alarms").assertIsDisplayed()

        select("11:00")
        inBar("More options")
        inMenu("Turn on").assertIsDisplayed()
        compose.onNodeWithText("Turn off").assertDoesNotExist()
        Espresso.pressBack()
        compose.waitForIdle()
        inBar("Select all")
        inBar("More options")
        inMenu("Turn off").performClick()
        compose.waitForIdle()

        assertEquals(listOf(false, false, false), stored().map { it.on })
    }

    /** While selecting, a card is one stop that says whether it is selected. */
    @Test
    fun aCardReadsWhetherItIsSelected() {
        save(alarm(7, days = weekdays))
        save(alarm(9, talk.id, on = false))
        show()
        select("07:00")

        assertEquals(
            listOf(
                "Close selection [button] {click}",
                "1 selected [live]",
                "Select all [button] {click}",
                "Delete [button] {click}",
                "More options [button] {click}",
                "Next alarm in 12\u00A0hrs, 30\u00A0mins",
                "07:00, Harbour Jazz, Weekdays [selected] {click: Deselect, long click: Deselect}",
                "09:00, Meadow Talk, Once [not selected] {click: Select, long click: Select}",
            ),
            compose.screenReaderStops(),
        )
        compose.assertAccessible()
    }

    /** Alarms that are off have nothing in their way, and notifications come before full screen. */
    @Test
    fun onlyWhatStandsInTheWayOfAnAlarmThatIsOnIsSaid() {
        graph.alarmControls.obstacles =
            setOf(AlarmObstacle.NoNotifications, AlarmObstacle.NoFullScreen)
        save(alarm(7, on = false))
        show()
        val notifications = hasText("Notifications are off", substring = true)
        val fullScreen = hasText("full-screen notifications", substring = true)
        compose.onNodeWithText("All alarms are off").assertIsDisplayed()
        compose.onNode(notifications).assertDoesNotExist()

        compose.onNode(switch("07:00")).performClick()
        compose.waitForIdle()

        compose.onNode(notifications).assertIsDisplayed()
        compose.onNode(fullScreen).assertDoesNotExist()
    }

    /** A closed card is one stop with all it shows, its days in words; its switch is another. */
    @Test
    fun aClosedCardReadsAsOneItemWithItsSwitchApart() {
        save(alarm(7, days = weekdays))
        val snoozed = save(alarm(9, talk.id))
        save(alarm(10, talk.id, on = false))
        val ringing = save(alarm(11, days = setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY)))
        runBlocking {
            graph.alarms.snoozed(
                stored().single { it.id == snoozed },
                SampleData.NOW.plusSeconds(600),
            )
        }
        graph.alarmControls.ringing.value = RingingAlarm(stored().single { it.id == ringing }, jazz)
        show()

        assertEquals(
            listOf(
                "Back [button] {click}",
                "Alarms [heading]",
                "Add alarm [button] {click}",
                "Next alarm in 10\u00A0mins",
                "07:00, Harbour Jazz, Weekdays {click: Edit, long click: Open menu}",
                "Alarm at 07:00 [switch, on] {click}",
                "09:00, Meadow Talk, Today, Snoozed until 18:40 {click: Edit, long click: Open menu}",
                "Alarm at 09:00 [switch, on] {click}",
                "10:00, Meadow Talk, Once {click: Edit, long click: Open menu}",
                "Alarm at 10:00 [switch, off] {click}",
                "11:00, Harbour Jazz, Mon and Thu, Ringing now {click: Edit, long click: Open menu}",
                "Alarm at 11:00 [switch, on] {click}",
            ),
            compose.screenReaderStops(),
        )
        compose.assertAccessible()
    }

    @Test
    fun anOpenCardReadsEachChoiceInFull() {
        save(alarm(7, days = weekdays))
        show()
        tap(hasText("07:00"))
        tap(hasText("Snooze limit"))

        assertEquals(
            listOf(
                "Alarm at 07:00 {click, long click: Open menu}",
                "07:00 {click: Edit, long click: Open menu}",
                "Alarm at 07:00 [switch, on] {click}",
                "Monday [checkbox, checked] {click}",
                "Tuesday [checkbox, checked] {click}",
                "Wednesday [checkbox, checked] {click}",
                "Thursday [checkbox, checked] {click}",
                "Friday [checkbox, checked] {click}",
                "Saturday [checkbox, not checked] {click}",
                "Sunday [checkbox, not checked] {click}",
                "Weekdays",
                "Harbour Jazz, Station {click: Choose}",
                "Snooze, 5\u00A0minutes [button] {click}",
                "Snooze limit, No limit [button] {click}",
                "Once [radio button, not selected] {click}",
                "3 times [radio button, not selected] {click}",
                "5 times [radio button, not selected] {click}",
                "No limit [radio button, selected] {click}",
                "Volume rises over, 30\u00A0seconds [button] {click}",
                "Play for, 30\u00A0minutes [button] {click}",
                "Vibrate [switch, off] {click}",
                "Delete [button] {click}",
                "Try it [button] {click}",
            ),
            compose.screenReaderStops().drop(4),
        )
        compose.assertAccessible()
    }

    /** TalkBack says "collapsed" of what can expand, and "expanded" of what can collapse. */
    @Test
    fun aCardTellsAccessibilityServicesWhetherItIsOpen() {
        save(alarm(7))
        show()

        val closed = compose.onNode(hasText("07:00") and hasClickAction())
        assertEquals(listOf(ACTION_EXPAND), closed.menuActions())
        compose.performServiceAction(closed, ACTION_EXPAND)

        assertEquals(listOf(ACTION_COLLAPSE), top("07:00").menuActions())
        val snooze = compose.onNode(hasText("Snooze") and hasClickAction())
        assertEquals(listOf(ACTION_EXPAND), snooze.menuActions())
        compose.performServiceAction(snooze, ACTION_EXPAND)
        assertEquals(listOf(ACTION_COLLAPSE), snooze.menuActions())

        compose.performServiceAction(top("07:00"), ACTION_COLLAPSE)
        compose.onAllNodesWithText("Delete").assertCountEquals(0)
    }

    private fun alarm(
        hour: Int,
        station: String = jazz.id,
        days: Set<DayOfWeek> = emptySet(),
        on: Boolean = true,
    ) = Alarm(stationId = station, hour = hour, minute = 0, days = days, on = on)

    private fun save(alarm: Alarm) = runBlocking { graph.alarms.save(alarm) }

    private fun stored() = graph.alarms.current.value

    /** Without its ID and when it was saved. */
    private fun Alarm.asChosen() = copy(id = Alarm.NEW, savedAt = null)

    /** Add alarm, in the header, or in the page while there are no alarms. */
    private fun tapAdd() {
        val add =
            if (stored().isEmpty()) hasText("Add alarm") else hasContentDescription("Add alarm")
        compose.onNode(add and hasClickAction()).performClick()
        compose.waitForIdle()
    }

    private val inWindow = hasAnyAncestor(isDialog())

    private fun switch(time: String) = hasContentDescription("Alarm at $time") and isToggleable()

    /** The top of the open card of the alarm at [time], which closes it. */
    private fun top(time: String) =
        compose.onNode(
            hasContentDescription("Alarm at $time") and hasClickAction() and !isToggleable(),
        )

    private fun window(title: String) =
        compose.onNode(hasText(title) and isHeading() and inWindow).assertIsDisplayed()

    private fun tapInWindow(text: String) {
        compose.onNode(hasText(text) and hasClickAction() and inWindow).performClick()
        compose.waitForIdle()
    }

    /** Has the time window take the time typed, in place of its clock. */
    private fun typeInstead() {
        compose.onNodeWithContentDescription("Switch to text input mode").performClick()
        compose.waitForIdle()
    }

    /** Types [to] in the field of the time window that shows [from]. */
    private fun type(from: String, to: String) {
        if (compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty()) typeInstead()
        compose.onNode(hasSetTextAction() and hasText(from)).performTextReplacement(to)
    }

    /** Taps the number read as [number] on the time window's clock. */
    private fun tapOnClock(number: String) {
        compose.onNode(hasContentDescription(number) and inWindow).performClick()
        compose.waitForIdle()
    }

    /** Opens the choices of the row named [row] and taps the one read as [value]. */
    private fun choose(row: String, value: String) {
        tap(hasText(row))
        tap(hasContentDescription(value))
    }

    /** Chooses [station], a favourite, in the sheet of stations. */
    private fun choose(station: Station) {
        compose.onNode(hasText(station.name) and isSelectable() and inWindow).performClick()
        compose.waitForIdle()
    }

    private fun hold(matcher: SemanticsMatcher) {
        compose.onNode(matcher and hasClickAction()).performTouchInput { longClick() }
        compose.waitForIdle()
    }

    private fun inMenu(text: String) =
        compose.onNode(hasText(text) and hasClickAction() and hasAnyAncestor(isPopup()))

    /** Starts selecting, with the alarm at [time] selected, from its menu. */
    private fun select(time: String) {
        // Past the second tap of one that ended selecting.
        compose.mainClock.advanceTimeBy(SECOND_TAP.inWholeMilliseconds)
        compose.waitForIdle()
        hold(hasText(time))
        inMenu("Select").performClick()
        compose.waitForIdle()
    }

    /** Taps the button of the selection bar labelled [label]. */
    private fun inBar(label: String) {
        compose.onNode(hasContentDescription(label) and hasClickAction()).performClick()
        compose.waitForIdle()
    }

    private fun tap(matcher: SemanticsMatcher) {
        compose.onNode(matcher and hasClickAction() and !inWindow).performScrollTo().performClick()
        compose.waitForIdle()
    }

    /**
     * Shows the page through a [StateRestorationTester]. Across a restore it keeps its view model,
     * as after a rotation, or with [processEnds] gets one with what a parcel kept of its state.
     */
    private fun show(
        processEnds: Boolean = false,
        station: String? = null,
    ): StateRestorationTester {
        var state = SavedStateHandle()
        fun model() =
            AlarmsViewModel(
                alarms,
                graph.alarmControls,
                graph.settings,
                state,
                station,
            )
        val kept = model()
        model = kept
        val stations = AlarmStationViewModel(graph.stations, graph.ownStations, graph.favourites)
        var shown = false
        val tester = StateRestorationTester(compose)
        tester.setContent {
            RadioHzTheme(mode = Mode.Light, pureBlack = false) {
                CompositionLocalProvider(
                    LocalClock provides TEST_CLOCK,
                    LocalSnackbarHostState provides snackbars,
                    LocalLogoLoader provides graph.logoStore.imageLoader,
                ) {
                    val model = remember {
                        if (shown && processEnds) {
                            state = throughAParcel(state)
                            model()
                        } else {
                            shown = true
                            kept
                        }
                    }
                    Surface {
                        AlarmsScreen(
                            model,
                            stations,
                            station?.let { Destination.SetAlarm(it) } ?: Destination.Alarms,
                            navigator,
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        return tester
    }

    /** [real], whose writes fail while [fails]. */
    private class FailingAlarms(private val real: AlarmRepository) : AlarmRepository by real {
        var fails = false

        /** What a read of the alarms gives from now on, or null for what is stored. */
        var reads: Flow<List<StationAlarm>>? = null

        override val alarms
            get() = reads ?: real.alarms

        private suspend fun <T> write(write: suspend () -> T): T =
            if (fails) throw IOException("The disk is full") else write()

        override suspend fun save(alarm: Alarm) = write { real.save(alarm) }

        override suspend fun setTime(id: Long, hour: Int, minute: Int) = write {
            real.setTime(id, hour, minute)
        }

        override suspend fun change(id: Long, change: (Alarm) -> Alarm) = write {
            real.change(id, change)
        }

        override suspend fun setOn(ids: List<Long>, on: Boolean) = write { real.setOn(ids, on) }

        override suspend fun delete(ids: List<Long>) = write { real.delete(ids) }
    }
}

package com.celsoazevedo.radiohz.ui.player

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer.Command
import com.celsoazevedo.radiohz.playback.PlayerProgress
import com.celsoazevedo.radiohz.playback.PlayerState
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.assertNoWordBroken
import com.celsoazevedo.radiohz.testing.isWholeOnOneLine
import com.celsoazevedo.radiohz.testing.string
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings

/**
 * The sleep timer's sheet (docs/features/player.md, the sleep timer): its two ways to set the
 * timer, Custom's window, the timer running, and what each control does, reads and keeps. The clock
 * is at 18:30 UTC, in 24-hour times unless a test says otherwise.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class SleepTimerSheetTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph().withSampleData()

    /** Shows the page with the player in [state] and [progress], and opens the sheet. */
    private fun open(
        state: PlayerState = SampleData.playing,
        progress: PlayerProgress = PlayerProgress(),
        style: SchemeStyle = SchemeStyle.Light,
    ) {
        graph.player.state.value = state
        graph.player.progress.value = progress
        compose.showNowPlaying(graph, style = style)
        tapButton()
    }

    private fun tapButton() {
        compose
            .onNodeWithContentDescription(string(R.string.player_sleep_timer), substring = true)
            .performClick()
        compose.waitForIdle()
    }

    private fun openSet(
        left: Duration = 29.minutes + 59.seconds,
        status: PlayerStatus? = null,
        countsThroughPauses: Boolean = false,
    ) =
        open(
            SampleData.playing.copy(
                sleepTimerSet = true,
                sleepTimerCountsThroughPauses = countsThroughPauses,
                status = status ?: SampleData.playing.status,
            ),
            PlayerProgress(sleepTimerLeft = left),
        )

    private fun text(text: String) = compose.onNodeWithText(text)

    private fun tap(text: String) {
        text(text).performClick()
        compose.waitForIdle()
    }

    private fun sheetIsOpen() = compose.onNode(isDialog()).assertExists()

    private fun sheetIsClosed() = compose.onAllNodes(isDialog()).assertCountEquals(0)

    /** A choice among the lengths or the ways: a radio button in a group of radio buttons. */
    private fun choice(text: String) =
        compose.onNode(
            hasText(text) and
                SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton) and
                hasAnyAncestor(SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup)),
        )

    /** The button under the lengths that opens Custom's window, reading [text]. */
    private fun customButton(text: String = "Custom length") =
        compose.onNode(
            hasText(text) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button),
        )

    /** Custom's window's title, which the button that opens it shares. */
    private fun customWindow() = compose.onNode(hasText("Custom length") and !hasClickAction())

    /** [node] spans the sheet, 411 dp wide here, less its margins, 16 dp at each side. */
    private fun assertAcrossTheSheet(node: SemanticsNodeInteraction) {
        val bounds = node.getBoundsInRoot()
        assertEquals(16f, bounds.left.value, 0.5f)
        assertEquals(395f, bounds.right.value, 0.5f)
    }

    /** One of the time input's fields, labelled [label] by Material. */
    private fun field(label: String) =
        compose.onNode(hasSetTextAction() and hasContentDescription(label))

    /** The field of Custom's window, the one field shown while it is open. */
    private fun minutes() = compose.onNode(hasSetTextAction())

    /** The time left, as screen readers read it. */
    private fun timeLeft(read: String) = compose.onNodeWithContentDescription(read)

    /**
     * The lengths as the tiles show them on a phone at the normal text size, in the narrow form.
     */
    private val lengths =
        listOf(
            "15m",
            "30m",
            "45m",
            "1h",
            "1h 30m",
            "2h",
        )

    /** The lengths as screen readers read them, in full. */
    private val lengthsInFull =
        listOf(
            "15\u00A0minutes",
            "30\u00A0minutes",
            "45\u00A0minutes",
            "1\u00A0hour",
            "1\u00A0hour, 30\u00A0minutes",
            "2\u00A0hours",
        )

    // Off: After

    @Test
    fun itOpensAtAfterWithTheLastLengthChosen() {
        graph.settings.settings.value = graph.settings.settings.value.copy(sleepTimerMinutes = 30)
        open()

        compose.onNode(hasText("Sleep timer") and isHeading()).assertIsDisplayed()
        choice("After").assertIsSelected()
        choice("At a time").assertIsNotSelected()
        choice("30m").assertIsSelected()
        (lengths - "30m").forEach { choice(it).assertIsNotSelected() }
        customButton().assertIsDisplayed()
        text("Stops at 19:00, in 30\u00A0mins").assertIsDisplayed()
        assertEquals(emptyList<Command>(), graph.player.commands)
        // Nothing takes the focus, so no keyboard comes up: the room kept for the time input
        // takes none.
        compose.onAllNodes(isFocused()).assertCountEquals(0)
    }

    @Test
    fun startSetsTheTimerKeepsTheLengthAndCloses() {
        open()
        choice("15m").assertIsSelected()

        tap("45m")
        text("Stops at 19:15, in 45\u00A0mins").assertIsDisplayed()
        tap("Start")

        assertEquals(listOf(Command.SetSleepTimer(45.minutes)), graph.player.commands)
        assertEquals(45, graph.settings.settings.value.sleepTimerMinutes)
        sheetIsClosed()
    }

    /** Start is the sheet's one strong action, across it, and there is no Cancel. */
    @Test
    fun startIsAcrossTheSheetWithItsIcon() {
        open()

        assertAcrossTheSheet(text("Start"))
        text("Cancel").assertDoesNotExist()
    }

    /** A tap outside closes the sheet, as Back, a swipe down and Escape do, and sets nothing. */
    @Test
    fun closingChangesNothing() {
        open()
        tap("2h")

        // Material's scrim, above the sheet.
        compose.onNodeWithContentDescription("Close sheet").performTouchInput {
            click(Offset(centerX, 24.dp.toPx()))
        }
        compose.waitForIdle()

        assertEquals(emptyList<Command>(), graph.player.commands)
        assertEquals(15, graph.settings.settings.value.sleepTimerMinutes)
        sheetIsClosed()
        tapButton()
        choice("15m").assertIsSelected()
    }

    /**
     * On a short phone at twice the text size, where the sheet's content is taller than the window,
     * a tap above the sheet still closes it: the sheet stops a touch target's height short of the
     * window's top, and the scrim keeps that room.
     */
    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp-xhdpi", fontScale = 2f)
    fun aTapAboveTheSheetClosesItOnAShortPhoneAtLargeText() {
        open()
        val sheet =
            compose.onNode(
                SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Sleep timer"),
            )
        val top = sheet.getBoundsInRoot().top

        assertEquals(48.dp, top)
        compose.onNodeWithContentDescription("Close sheet").performTouchInput {
            click(Offset(centerX, top.toPx() / 2))
        }
        compose.waitForIdle()

        sheetIsClosed()
    }

    /** The time input keeps the last time that is one behind what it shows, which is not chosen. */
    @Test
    fun atATimeThatIsNotOneDoesNotStart() {
        open()
        tap("At a time")

        compose.onNode(hasSetTextAction() and hasText("18")).performTextReplacement("25")
        text("Start").assertIsNotEnabled()

        // The length is there to start with whatever was typed for the time.
        tap("After")
        text("Start").assertIsEnabled()

        tap("At a time")
        compose.onNode(hasSetTextAction() and hasText("25")).performTextReplacement("20")
        text("Start").assertIsEnabled()
    }

    // Off: Custom

    @Test
    fun customAsksForAnyNumberOfMinutes() {
        open()

        customButton().performClick()
        customWindow().assertIsDisplayed()
        text("From 1 to 720 minutes").assertIsDisplayed()
        minutes().assert(hasText("15"))
        minutes().performTextReplacement("50")
        tap("Set")

        customButton("Custom: 50\u00A0mins").assertIsDisplayed()
        lengths.forEach { choice(it).assertIsNotSelected() }
        text("Stops at 19:20, in 50\u00A0mins").assertIsDisplayed()
        tap("Start")
        assertEquals(listOf(Command.SetSleepTimer(50.minutes)), graph.player.commands)
        assertEquals(50, graph.settings.settings.value.sleepTimerMinutes)
    }

    @Test
    fun customTakesOnlyFromOneTo720() {
        open()
        customButton().performClick()

        for (typed in listOf("0", "721", "999")) {
            minutes().performTextReplacement(typed)
            text("Set").assertIsNotEnabled()
        }
        minutes().performTextReplacement("abc")
        minutes().assert(hasText("999"))
        minutes().performTextReplacement("720")
        text("Set").assertIsEnabled()
        minutes().performTextReplacement("1")
        text("Set").assertIsEnabled()
    }

    @Test
    fun customCancelledChangesNothing() {
        open()
        customButton().performClick()
        minutes().performTextReplacement("50")

        tap("Cancel")

        customWindow().assertDoesNotExist()
        customButton().assertIsDisplayed()
        sheetIsOpen()
        choice("15m").assertIsSelected()
    }

    /** A length typed that a tile has chooses that tile. */
    @Test
    fun customOfATilesLengthChoosesTheTile() {
        open()
        customButton().performClick()
        minutes().performTextReplacement("60")
        tap("Set")

        choice("1h").assertIsSelected()
        customButton().assertIsDisplayed()
    }

    /** A tile chosen after a custom length gives the button its own words back. */
    @Test
    fun aTileChosenAfterACustomLengthIsChosenAlone() {
        graph.settings.settings.value = graph.settings.settings.value.copy(sleepTimerMinutes = 50)
        open()

        tap("45m")

        choice("45m").assertIsSelected()
        customButton().assertIsDisplayed()
        text("Stops at 19:15, in 45\u00A0mins").assertIsDisplayed()
    }

    @Test
    fun aRememberedLengthOfNoChipIsCustoms() {
        graph.settings.settings.value = graph.settings.settings.value.copy(sleepTimerMinutes = 50)
        open()

        customButton("Custom: 50\u00A0mins").assertIsDisplayed()
        lengths.forEach { choice(it).assertIsNotSelected() }
        tap("Custom: 50\u00A0mins")
        minutes().assert(hasText("50"))
    }

    // Off: At a time

    @Test
    fun atATimeSetsTheTimeLeftUntilThatTime() {
        open()

        tap("At a time")
        choice("At a time").assertIsSelected()
        field("for hour").assertExists()
        text("Stops at 18:45, in 15\u00A0mins").assertIsDisplayed()
        field("for hour").performTextReplacement("01")
        field("for minutes").performTextReplacement("30")
        compose.waitForIdle()
        text("Stops at 01:30, in 7\u00A0hrs").assertIsDisplayed()
        tap("Start")

        assertEquals(
            listOf(Command.SetSleepTimer(7.hours, countsThroughPauses = true)),
            graph.player.commands,
        )
        assertEquals("not kept", 15, graph.settings.settings.value.sleepTimerMinutes)
        sheetIsClosed()
    }

    /** A time already past today is tomorrow's. */
    @Test
    fun atATimeAlreadyPastIsTomorrow() {
        open()
        tap("At a time")

        field("for hour").performTextReplacement("18")
        field("for minutes").performTextReplacement("15")
        compose.waitForIdle()
        text("Stops at 18:15, in 23\u00A0hrs, 45\u00A0mins").assertIsDisplayed()
        tap("Start")

        assertEquals(
            listOf(Command.SetSleepTimer(23.hours + 45.minutes, countsThroughPauses = true)),
            graph.player.commands,
        )
    }

    // Running

    @Test
    fun whileSetItShowsTheTimeLeftAndWhenItStops() {
        openSet()

        timeLeft("30\u00A0mins left").assertIsDisplayed()
        text("Stops at 19:00").assertIsDisplayed()
        text("After").assertDoesNotExist()
        graph.player.progress.value = PlayerProgress(sleepTimerLeft = 20.minutes)
        compose.waitForIdle()
        timeLeft("20\u00A0mins left").assertIsDisplayed()
        text("Stops at 18:50").assertIsDisplayed()
    }

    /** Paused, the timer holds, so the sheet says so rather than a time that would not hold. */
    @Test
    fun whilePausedItSaysTheTimerHolds() {
        openSet(status = PlayerStatus.Paused)

        timeLeft("30\u00A0mins left").assertIsDisplayed()
        text("Held while paused").assertIsDisplayed()
        compose.onNode(hasText("Stops at", substring = true)).assertDoesNotExist()
    }

    /** Paused, a timer set at a time goes on counting, so the sheet says when it stops. */
    @Test
    fun whilePausedATimerSetAtATimeSaysWhenItStops() {
        openSet(status = PlayerStatus.Paused, countsThroughPauses = true)

        timeLeft("30\u00A0mins left").assertIsDisplayed()
        text("Stops at 19:00").assertIsDisplayed()
        text("Held while paused").assertDoesNotExist()
    }

    @Test
    fun theAddButtonsExtendTheTimerAndKeepTheSheet() {
        openSet()

        listOf(5, 15, 30).forEach {
            compose.onNodeWithContentDescription("Add $it minutes").performClick()
        }

        assertEquals(
            listOf(5, 15, 30).map { Command.ExtendSleepTimer(it.minutes) },
            graph.player.commands,
        )
        sheetIsOpen()
    }

    /** A button that would take the time left past 24 hours is disabled. */
    @Test
    fun noButtonAddsPastTwentyFourHours() {
        openSet(left = 23.hours + 50.minutes)

        compose.onNodeWithContentDescription("Add 5 minutes").assertIsEnabled()
        compose.onNodeWithContentDescription("Add 15 minutes").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Add 30 minutes").assertIsNotEnabled()
    }

    @Test
    fun turnOffTurnsTheTimerOffAndCloses() {
        openSet()

        tap("Turn off")

        assertEquals(listOf(Command.SetSleepTimer(null)), graph.player.commands)
        sheetIsClosed()
    }

    /** Done is the running timer's one strong action, across the sheet, under the others. */
    @Test
    fun doneIsAcrossTheSheetUnderTurnOffAndChange() {
        openSet()

        assertAcrossTheSheet(text("Done"))
        val done = text("Done").getBoundsInRoot()
        listOf("Turn off", "Change").forEach {
            assertTrue(it, text(it).getBoundsInRoot().bottom <= done.top)
        }
    }

    /** Turn off and Change side by side, each half the sheet's width less 8 dp between them. */
    @Test
    fun turnOffAndChangeShareTheWidthSideBySide() {
        openSet()

        val turnOff = text("Turn off").getBoundsInRoot()
        val change = text("Change").getBoundsInRoot()
        assertEquals(turnOff.top.value, change.top.value, 0.5f)
        assertEquals(16f, turnOff.left.value, 0.5f)
        assertEquals(395f, change.right.value, 0.5f)
        assertEquals(8f, (change.left - turnOff.right).value, 0.5f)
        assertEquals((turnOff.right - turnOff.left).value, (change.right - change.left).value, 0.5f)
    }

    /**
     * Where a label does not fit its half on one line, as at twice the text size on a narrow phone,
     * Turn off and Change stack, each across the sheet, and keep their words whole.
     */
    @Test
    @Config(qualifiers = "w320dp-h640dp", fontScale = 2f)
    fun turnOffAndChangeStackWhereTheyDoNotFitSideBySide() {
        openSet()
        // At this size the sheet scrolls: the buttons are under the fold until scrolled to.
        text("Change").performScrollTo()

        val turnOff = text("Turn off").getBoundsInRoot()
        val change = text("Change").getBoundsInRoot()
        listOf(turnOff, change).forEach {
            assertEquals(16f, it.left.value, 0.5f)
            assertEquals(304f, it.right.value, 0.5f)
        }
        assertTrue(turnOff.bottom <= change.top)
        compose.assertNoWordBroken()
    }

    @Test
    fun doneClosesAndLeavesTheTimer() {
        openSet()

        tap("Done")

        assertEquals(emptyList<Command>(), graph.player.commands)
        sheetIsClosed()
    }

    @Test
    fun changeShowsTheWaysAndStartReplacesTheTimer() {
        openSet()

        tap("Change")
        choice("After").assertIsSelected()
        tap("30m")
        tap("Start")

        assertEquals(listOf(Command.SetSleepTimer(30.minutes)), graph.player.commands)
        sheetIsClosed()
    }

    /** The timer ending while the sheet shows it brings the ways to set it, in its place. */
    @Test
    fun theTimerEndingShowsTheWaysToSetIt() {
        openSet()

        graph.player.state.value = SampleData.playing.copy(status = PlayerStatus.Paused)
        compose.waitForIdle()

        sheetIsOpen()
        choice("After").assertIsSelected()
    }

    /** A saved recording has no sleep timer: the sheet closes as one is loaded. */
    @Test
    fun theSheetClosesWhenASavedRecordingIsLoaded() {
        open()

        graph.player.state.value = SampleData.playingRecording
        compose.waitForIdle()

        sheetIsClosed()
    }

    // Reading

    /** The time left reads in minutes, rounded up, and changes only with the minute. */
    @Test
    fun theTimeLeftIsReadOnceAMinute() {
        openSet()
        val region =
            SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)

        compose.onNode(hasContentDescription("30\u00A0mins left") and region).assertExists()
        graph.player.progress.value = PlayerProgress(sleepTimerLeft = 29.minutes + 1.seconds)
        compose.waitForIdle()
        compose.onNode(hasContentDescription("30\u00A0mins left") and region).assertExists()
        graph.player.progress.value = PlayerProgress(sleepTimerLeft = 29.minutes)
        compose.waitForIdle()
        compose.onNode(hasContentDescription("29\u00A0mins left") and region).assertExists()
        compose.onAllNodes(region and hasAnyAncestor(isDialog())).assertCountEquals(1)
    }

    @Test
    fun theWaysAndTheLengthsReadAsTwoGroupsOfRadioButtons() {
        open()

        compose
            .onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup))
            .assertCountEquals(2)
        (listOf("After", "At a time") + lengths).forEach { choice(it).assertExists() }
        customButton().assertExists()
    }

    /** Each length reads in full, "45 minutes", where "45m" could be misread. */
    @Test
    fun theLengthsReadInFull() {
        open()

        lengths.zip(lengthsInFull).forEach { (shown, read) ->
            choice(shown).assert(hasContentDescription(read))
        }
    }

    /**
     * The lengths take the widest of the locale's forms that keeps every tile to one line beside
     * the tick: on a narrow phone at the normal text size, the narrow form, each whole on one line.
     */
    @Test
    @Config(qualifiers = "en-rGB-w360dp-h800dp-xhdpi")
    fun onANarrowPhoneTheLengthsAreNarrowAndOnOneLine() {
        open()

        assertEquals(lengths, shownLengths())
        lengths.forEach { choice(it).assert(isWholeOnOneLine()) }
    }

    /**
     * At twice the text size on the narrowest phone, the tiles stack, one per row, and so have room
     * for the wide form, each still whole on one line.
     */
    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp-xhdpi", fontScale = 2f)
    fun atLargeTextOnTheNarrowestPhoneTheStackedLengthsAreWider() {
        open()

        val shown = shownLengths()
        assertEquals(lengthsInFull, shown)
        shown.forEach { choice(it).assert(isWholeOnOneLine()) }
        compose.assertNoWordBroken()
    }

    /**
     * In German, whose units are longer, on a narrow phone every form is too wide for a tile beside
     * the tick, so the tiles show the narrowest, "1 Std., 30 Min.", which breaks between its parts,
     * never inside one.
     */
    @Test
    @Config(qualifiers = "de-rDE-w360dp-h800dp-xhdpi")
    fun inGermanOnANarrowPhoneTheLengthsAreTheNarrowestAndBreakBetweenTheirParts() {
        open()

        assertEquals(GERMAN_LENGTHS, shownLengths())
        compose.assertNoWordBroken()
    }

    /**
     * In Japanese on a 411 dp phone the tiles show the short form, written without spaces, each
     * whole on one line: with ICU's spaces, "1 時間 30 分" was too wide beside the tick and every tile
     * fell back to the narrow form in Latin letters, "1h30m".
     */
    @Test
    @Config(qualifiers = "ja-rJP-w411dp-h891dp-xhdpi")
    fun inJapaneseTheLengthsAreTheShortForm() {
        open()

        val shown = shownLengths()
        assertEquals(JAPANESE_LENGTHS, shown)
        shown.forEach { choice(it).assert(isWholeOnOneLine()) }
    }

    /** The lengths the tiles show, in order, as their texts. */
    private fun shownLengths(): List<String> =
        compose
            .onAllNodes(
                SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton) and
                    hasAnyAncestor(
                        SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup),
                    ),
            )
            .fetchSemanticsNodes()
            .mapNotNull { it.config.getOrNull(SemanticsProperties.Text)?.joinToString() }
            .filter {
                it != string(R.string.player_sleep_timer_after) &&
                    it != string(R.string.player_sleep_timer_at_a_time)
            }

    // Accessibility, at both text sizes

    private fun assertAccessibleIn(states: () -> Unit) {
        states()
        compose.assertAccessible()
        compose.assertNoWordBroken()
    }

    @Test fun afterIsAccessible() = assertAccessibleIn { open() }

    @Test @Config(fontScale = 2f) fun afterIsAccessibleAtLargeText() = assertAccessibleIn { open() }

    @Test
    fun atATimeIsAccessible() = assertAccessibleIn {
        open()
        tap("At a time")
    }

    @Test
    @Config(fontScale = 2f)
    fun atATimeIsAccessibleAtLargeText() = assertAccessibleIn {
        open()
        tap("At a time")
    }

    /** With 12-hour times (en-US), At a time with AM and PM, each a 48 dp target at least. */
    @Test
    @Config(qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    fun atATimeIn12HoursIsAccessible() = assertAccessibleIn {
        open()
        tap("At a time")
    }

    @Test
    @Config(qualifiers = "en-rUS-w411dp-h891dp-xhdpi", fontScale = 2f)
    fun atATimeIn12HoursIsAccessibleAtLargeText() = assertAccessibleIn {
        open()
        tap("At a time")
    }

    /**
     * At twice the text size on short phones, where the sheet's content is taller than the window,
     * the sheet stops short of the window's top, so that a tap above it, "Close sheet", still
     * closes it; and AM and PM keep their text whole.
     */
    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp-xhdpi", fontScale = 2f)
    fun afterIsAccessibleAtLargeTextOn320dp() = assertAccessibleIn { open() }

    @Test
    @Config(qualifiers = "en-rGB-w360dp-h640dp-xhdpi", fontScale = 2f)
    fun afterIsAccessibleAtLargeTextOn360dp() = assertAccessibleIn { open() }

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp-xhdpi", fontScale = 2f)
    fun atATimeIsAccessibleAtLargeTextOn320dp() = assertAccessibleIn {
        open()
        tap("At a time")
    }

    @Test
    @Config(qualifiers = "en-rGB-w360dp-h640dp-xhdpi", fontScale = 2f)
    fun atATimeIsAccessibleAtLargeTextOn360dp() = assertAccessibleIn {
        open()
        tap("At a time")
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h640dp-xhdpi", fontScale = 2f)
    fun atATimeIn12HoursIsAccessibleAtLargeTextOn320dp() = assertAccessibleIn {
        open()
        tap("At a time")
    }

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h640dp-xhdpi", fontScale = 2f)
    fun atATimeIn12HoursIsAccessibleAtLargeTextOn360dp() = assertAccessibleIn {
        open()
        tap("At a time")
    }

    /** In en-GB with the phone set to 12-hour times, with "a.m." and "p.m.". */
    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp-xhdpi", fontScale = 2f)
    fun atATimeInBritish12HoursIsAccessibleAtLargeTextOn320dp() = assertAccessibleIn {
        ShadowSettings.set24HourTimeFormat(false)
        open()
        tap("At a time")
        text("a.m.").assertIsDisplayed()
    }

    @Test
    fun customIsAccessible() = assertAccessibleIn {
        open()
        customButton().performClick()
    }

    @Test
    @Config(fontScale = 2f)
    fun customIsAccessibleAtLargeText() = assertAccessibleIn {
        open()
        customButton().performClick()
    }

    @Test
    fun customChosenIsAccessible() = assertAccessibleIn {
        graph.settings.settings.value = graph.settings.settings.value.copy(sleepTimerMinutes = 50)
        open()
    }

    @Test
    @Config(fontScale = 2f)
    fun customChosenIsAccessibleAtLargeText() = assertAccessibleIn {
        graph.settings.settings.value = graph.settings.settings.value.copy(sleepTimerMinutes = 50)
        open()
    }

    @Test fun runningIsAccessible() = assertAccessibleIn { openSet() }

    @Test
    @Config(fontScale = 2f)
    fun runningIsAccessibleAtLargeText() = assertAccessibleIn { openSet() }

    @Test
    fun runningIsAccessibleInDarkMode() = assertAccessibleIn {
        open(
            SampleData.playing.copy(sleepTimerSet = true),
            PlayerProgress(sleepTimerLeft = 29.minutes + 59.seconds),
            SchemeStyle.Dark,
        )
    }

    private companion object {
        /** The lengths in German's narrowest form, the same as its short one for these units. */
        val GERMAN_LENGTHS =
            listOf(
                "15\u00A0Min.",
                "30\u00A0Min.",
                "45\u00A0Min.",
                "1\u00A0Std.",
                "1\u00A0Std., 30\u00A0Min.",
                "2\u00A0Std.",
            )

        /** The lengths as the tiles show them in Japanese, each number joined to its unit. */
        val JAPANESE_LENGTHS =
            listOf(
                "15\u2060分",
                "30\u2060分",
                "45\u2060分",
                "1\u2060時間",
                "1\u2060時間30\u2060分",
                "2\u2060時間",
            )
    }
}

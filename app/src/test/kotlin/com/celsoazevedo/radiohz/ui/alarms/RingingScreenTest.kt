package com.celsoazevedo.radiohz.ui.alarms

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.data.model.Theme
import com.celsoazevedo.radiohz.playback.RingingAlarm
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.testing.useKeyboard
import com.celsoazevedo.radiohz.ui.components.LocalWindowLayout
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.format.LocalClock
import com.celsoazevedo.radiohz.ui.theme.ContrastLevel
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import com.celsoazevedo.radiohz.ui.theme.themeColorScheme
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.Clock
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The page of the ringing alarm: how it looks at each time of day, and how Stop slides. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-mdpi")
class RingingScreenTest {
    @get:Rule val compose = createComposeRule()

    private var snoozed = 0
    private var stopped = 0

    @Test fun dawn() = looks("ringing_dawn", "06:30")

    @Test fun morning() = looks("ringing_morning", "09:00")

    @Test fun afternoon() = looks("ringing_afternoon", "14:00")

    @Test fun evening() = looks("ringing_evening", "19:15")

    @Test fun night() = looks("ringing_night", "02:30")

    @Test @Config(fontScale = 2f) fun largeText() = looks("ringing_200", "06:30")

    @Test @Config(qualifiers = "+ldrtl") fun rightToLeft() = looks("ringing_rtl", "09:00")

    /** A phone held sideways: the buttons beside the rest, and no sun. */
    @Test
    @Config(qualifiers = "en-rGB-w891dp-h411dp-mdpi")
    fun sideways() = looks("ringing_short", "09:00")

    @Test
    @Config(qualifiers = "en-rGB-w360dp-h640dp-mdpi")
    fun smallPhone() = looks("ringing_small", "06:30")

    /** A foldable half open on a table: the fold is in the gap between the card and the buttons. */
    @Test
    @Config(qualifiers = "en-rGB-w673dp-h841dp-mdpi")
    fun halfOpenOnATable() {
        show("09:00", layout = WindowLayout(WidthClass.Medium, tabletop = true))
        capture("ringing_tabletop")
    }

    /**
     * A foldable open, held sideways, 673 dp tall with its bars: no room for the sun over the card,
     * so none shows.
     */
    @Test
    @Config(qualifiers = "en-rGB-w841dp-h625dp-mdpi")
    fun foldableSideways() {
        show("09:00", layout = WindowLayout(WidthClass.Expanded))
        capture("ringing_foldable")
        assertFalse(sunShows())
    }

    /**
     * Whatever the page shows, the card ends over the fold, and the buttons are where they are on
     * the same window flat.
     */
    @Test
    @Config(qualifiers = "en-rGB-w673dp-h841dp-mdpi")
    fun onATableOnlyTheCardMoves() {
        var shown by mutableStateOf(ringing)
        val open = WindowLayout(WidthClass.Medium)
        var layout by mutableStateOf(open)
        show("09:00", { shown }, { layout })
        val fold = 841.dp / 2
        val once = ringing.copy(alarm = alarm.copy(snoozeLimit = 1, snoozes = 1))
        listOf(ringing, once, ringing.copy(phoneSound = true)).forEach {
            shown = it
            layout = open
            val flat = buttons()
            layout = open.copy(tabletop = true)
            assertEquals(flat, buttons())
            assertTrue("The buttons are over the fold", flat.first().top > fold)
            assertEquals((fold - 16.dp).value, cardFoot().value, 1f)
            assertTrue("No sun", sunShows())
        }
    }

    /**
     * A flip phone half open on a table has little room over the card, whose place the fold gives:
     * no sliver of the sun shows there, unlike on a phone, where whatever fits of it does.
     */
    @Test
    @Config(qualifiers = "en-rGB-w411dp-h730dp-mdpi")
    fun aFlipPhoneOnATableShowsNoSliverOfTheSun() {
        var layout by mutableStateOf(WindowLayout())
        show("09:00", { ringing }, { layout })
        assertTrue("No sun on a phone", sunShows())

        layout = WindowLayout(tabletop = true)
        compose.waitForIdle()
        assertFalse(sunShows())
    }

    /** At 200% text the card reaches the fold, and Keep listening is still over it. */
    @Test
    @Config(qualifiers = "en-rGB-w673dp-h841dp-mdpi", fontScale = 2f)
    fun onATableWithLargeText() {
        show("09:00", layout = WindowLayout(WidthClass.Medium, tabletop = true))
        compose.assertNoTextCutOff()
        val keep = compose.onNodeWithText("Keep listening").getUnclippedBoundsInRoot()
        assertTrue("Keep listening ends at ${keep.bottom}", keep.bottom <= 841.dp / 2 + 4.dp)
    }

    /** Snooze, when it shows, and Stop, where they are. */
    private fun buttons(): List<DpRect> {
        compose.waitForIdle()
        return listOf("Snooze", "Stop")
            .filter { compose.onAllNodesWithText(it).fetchSemanticsNodes().isNotEmpty() }
            .map { compose.onNodeWithText(it).getUnclippedBoundsInRoot() }
    }

    /** The lowest of the station's card, down the page's middle. */
    private fun cardFoot(): Dp {
        val page = compose.onRoot().captureToImage().toPixelMap()
        val card = Sky.Morning.card
        return (0 until page.height).last { near(page[page.width / 2, it], card) }.dp
    }

    /** Whether any of the morning's sun is on the page. */
    private fun sunShows(): Boolean {
        val page = compose.onRoot().captureToImage().toPixelMap()
        val sun = Sky.Morning.light.colour
        return (0 until page.height).any { y ->
            (0 until page.width).any { x -> near(page[x, y], sun) }
        }
    }

    private fun near(one: Color, other: Color) =
        maxOf(
            abs(one.red - other.red),
            abs(one.green - other.green),
            abs(one.blue - other.blue),
        ) < 0.01f

    // At a text size at which a star would fall among the words, as at those after it.
    @Test @Config(fontScale = 1.15f) fun noStarIsAmongTheText() = assertNoStarAmongTheText()

    @Test @Config(fontScale = 2f) fun noStarIsAmongLargeText() = assertNoStarAmongTheText()

    @Test
    @Config(qualifiers = "+ldrtl", fontScale = 1.15f)
    fun noStarIsAmongTheTextRightToLeft() = assertNoStarAmongTheText()

    @Test
    @Config(qualifiers = "en-rGB-w891dp-h411dp-mdpi")
    fun noStarIsAmongTheTextSideways() = assertNoStarAmongTheText()

    @Test
    @Config(qualifiers = "de-w1280dp-h800dp-mdpi")
    fun noStarIsAmongTheTextOnATablet() = assertNoStarAmongTheText()

    /** The station did not play and no snooze is left: Stop alone. */
    @Test
    fun withTheDevicesSound() {
        show(
            "02:30",
            ringing.copy(phoneSound = true, alarm = alarm.copy(snoozeLimit = 1, snoozes = 1)),
        )
        capture("ringing_phone_sound")
        compose.onNodeWithText("Snooze").assertDoesNotExist()
        compose.onNodeWithText("Keep listening").assertDoesNotExist()
    }

    /** The station connects: Keep listening could leave it silent. */
    @Test
    fun beforeAnySoundKeepListeningIsNotOffered() {
        show("09:00", ringing.copy(phoneSound = null))
        compose.onNodeWithText(SampleData.harbourJazz.name).assertExists()
        compose.onNodeWithText("Snooze").assertExists()
        compose.onNodeWithText("Keep listening").assertDoesNotExist()
    }

    /** The volume has not begun to rise: the sun is still behind the card. */
    @Test
    fun theSunComesUpWithTheVolume() {
        compose.mainClock.autoAdvance = false
        show("06:30", ringing.copy(since = at("06:30").minusSeconds(20)))
        compose.onRoot().captureRoboImage("alarms/ringing_rising.png")
    }

    /** From the button to the right edge, but for the step back in the loop, which is not seen. */
    @Test
    fun theArrowsGlideTowardsTheEdge() {
        compose.mainClock.autoAdvance = false
        show("09:00")
        val stop = compose.onNodeWithText("Stop").fetchSemanticsNode().boundsInRoot
        val strongest =
            List(8) {
                compose.mainClock.advanceTimeBy(80)
                val page = compose.onRoot().captureToImage().toPixelMap()
                val y = stop.center.y.toInt()
                val track = page[page.width - 28, y]
                (stop.right.toInt() + 4 until page.width - 28).maxBy { x ->
                    abs(page[x, y].luminance() - track.luminance())
                }
            }
        val outwards = strongest.zipWithNext().count { (before, after) -> after > before }
        assertTrue("The strongest arrow is at $strongest", outwards >= 5)
    }

    @Test
    fun stopHeldAtTheEnd() {
        show("09:00")
        stop { slide(200f) }
        assertEquals(0, stopped)
        compose.onNodeWithText("Stop").assertExists()
        capture("ringing_held")
        stop { up() }
        assertEquals(1, stopped)
    }

    @Test
    fun slidingEitherWayStops() {
        show("09:00")
        stop {
            slide(-200f)
            up()
        }
        assertEquals(1, stopped)
    }

    @Test
    fun slidingTooLittleOrBackDoesNotStop() {
        show("09:00")
        stop {
            slide(40f)
            up()
        }
        stop {
            slide(200f)
            moveBy(Offset(-150f, 0f))
            up()
        }
        assertEquals(0, stopped)
    }

    /** Android takes the touch away, as for a palm on the screen: nobody let go. */
    @Test
    fun aTouchTakenAwayAtTheEndDoesNotStop() {
        show("09:00")
        stop {
            slide(200f)
            cancel()
        }
        assertEquals(0, stopped)
        stop {
            slide(200f)
            up()
        }
        assertEquals(1, stopped)
    }

    @Test
    fun oneTapDoesNotStopAndASecondDoes() {
        show("09:00")
        stop { click() }
        assertEquals(0, stopped)
        stop { click() }
        assertEquals(1, stopped)
    }

    @Test
    fun aSecondTapTooLateIsAFirst() {
        show("09:00")
        stop { click() }
        compose.mainClock.advanceTimeBy(3_500)
        stop { click() }
        assertEquals(0, stopped)
    }

    @Test
    fun aScreenReaderStopsWithOnePress() {
        show("09:00")
        compose.onNodeWithText("Stop").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(1, stopped)
    }

    @Test
    fun oneTapSnoozes() {
        show("09:00")
        compose.onNodeWithText("Snooze").performClick()
        assertEquals(1, snoozed)
    }

    @Test
    fun eachSkyHasItsHours() {
        val hours = (0..23).groupBy { Sky.at(LocalTime.of(it, 59)) }.mapValues { it.value.toSet() }
        assertEquals(
            mapOf(
                Sky.Dawn to (5..7).toSet(),
                Sky.Morning to (8..11).toSet(),
                Sky.Afternoon to (12..16).toSet(),
                Sky.Evening to (17..20).toSet(),
                Sky.Night to (21..23).toSet() + (0..4),
            ),
            hours,
        )
    }

    /** WCAG 2.2 AA: 3:1 for the large digits at their foot, where the sky is lightest; else 4.5. */
    @Test
    fun textIsReadableOnEverySky() {
        Sky.entries.forEach { sky ->
            assertContrast("$sky, the time", 3f, Color.White, sky.colourAt(DIGITS_FOOT))
            // The day is over the digits, in the upper half of what lies above their foot.
            assertContrast("$sky, the day", 4.5f, Color.White, sky.colourAt(DIGITS_FOOT / 2))
            assertContrast("$sky, the station", 4.5f, Color.White, sky.card)
            assertContrast("$sky, the song", 4.5f, sky.soft, sky.card)
            assertContrast("$sky, the buttons", 4.5f, Color.White, sky.button)
            assertContrast("$sky, the hint", 4.5f, sky.soft, sky.nearHill)
        }
    }

    /** The ring of Stop is round, as Stop is. */
    @Test
    fun stopShowsARoundRing() {
        show("09:00")
        val stop = compose.onNodeWithText("Stop")
        compose.useKeyboard()
        stop.performSemanticsAction(SemanticsActions.RequestFocus)
        compose.waitForIdle()

        val page = compose.onRoot().captureToImage().toPixelMap()
        val ring = themeColorScheme(Theme.Blue, ContrastLevel.Standard, SchemeStyle.Dark).secondary
        val bounds = stop.fetchSemanticsNode().boundsInRoot
        // On the middle of its line, 1 from the edge, half way round the end.
        val radius = bounds.height / 2
        val along = radius - (radius - 1) / sqrt(2f)
        assertTrue(near(page[(bounds.left + along).toInt(), (bounds.top + along).toInt()], ring))
    }

    /**
     * WCAG 2.2 AA: 3:1 for the outer line of the keyboard's focus ring, on what the page's buttons
     * are and stand on. The page is in dark mode or pure black, whose accents are the same.
     */
    @Test
    fun theFocusRingStandsOutOnEverySky() {
        Theme.entries.forEach { theme ->
            ContrastLevel.entries.forEach { level ->
                val ring = themeColorScheme(theme, level, SchemeStyle.Dark).secondary
                Sky.entries.forEach { sky ->
                    val on = "$theme $level, $sky"
                    assertContrast("$on, the buttons", 3f, ring, sky.button)
                    assertContrast("$on, the card", 3f, ring, sky.card)
                    assertContrast("$on, the near hill", 3f, ring, sky.nearHill)
                }
            }
        }
    }

    private fun Sky.colourAt(part: Float): Color {
        val (above, below) = colours.zipWithNext().first { (_, below) -> part <= below.first }
        return lerp(
            above.second,
            below.second,
            (part - above.first) / (below.first - above.first),
        )
    }

    private fun assertContrast(what: String, least: Float, text: Color, on: Color) {
        val (light, dark) = listOf(text.luminance(), on.luminance()).sortedDescending()
        val contrast = (light + 0.05f) / (dark + 0.05f)
        assertTrue("$what: $contrast", contrast >= least)
    }

    /**
     * Behind the test alarm's day and time, drawn here without their letters, there is only the
     * sky, whose lines are each one colour but for a step or two of its gradient.
     */
    private fun assertNoStarAmongTheText() {
        show("02:30", ringing.copy(trial = true), letters = false)
        val page = compose.onRoot().captureToImage().toPixelMap()
        val day = hasText("24", substring = true)
        val time = hasText("02:30")
        val texts = compose.onAllNodes(day or time).fetchSemanticsNodes().map { it.boundsInRoot }
        assertEquals(2, texts.size)
        texts.forEach { text ->
            for (y in text.top.toInt() until text.bottom.toInt()) {
                val line = (text.left.toInt() until text.right.toInt()).map { page[it, y].red }
                assertTrue("A star in $text at $y", line.max() - line.min() < 0.02f)
            }
        }
    }

    /** Drags Stop [by] dp from its middle, and holds it there. */
    private fun TouchInjectionScope.slide(by: Float) {
        down(center)
        repeat(10) { moveBy(Offset(by / 10, 0f)) }
    }

    private fun stop(touch: TouchInjectionScope.() -> Unit) {
        compose.onNodeWithText("Stop").performTouchInput(touch)
        compose.waitForIdle()
    }

    private fun looks(name: String, time: String) {
        show(time)
        capture(name)
    }

    private fun capture(name: String) {
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("alarms/$name.png")
        compose.assertNoTextCutOff()
    }

    private val alarm = Alarm(stationId = SampleData.harbourJazz.id, hour = 7, minute = 0)
    private val ringing = RingingAlarm(alarm, SampleData.harbourJazz, phoneSound = false)

    private fun at(time: String) = Instant.parse("2026-12-24T$time:00Z")

    private fun show(
        time: String,
        ringing: RingingAlarm = this.ringing,
        letters: Boolean = true,
        layout: WindowLayout = WindowLayout(),
    ) = show(time, { ringing }, { layout }, letters)

    private fun show(
        time: String,
        ringing: () -> RingingAlarm,
        layout: () -> WindowLayout,
        letters: Boolean = true,
    ) =
        compose.showComponents(SchemeStyle.Dark) {
            val type = MaterialTheme.typography
            val colour = if (letters) Color.Unspecified else Color.Transparent
            CompositionLocalProvider(
                LocalClock provides Clock.fixed(at(time), ZoneOffset.UTC),
                LocalWindowLayout provides layout(),
            ) {
                MaterialTheme(
                    typography =
                        type.copy(
                            titleMedium = type.titleMedium.copy(color = colour),
                            displayLarge = type.displayLarge.copy(color = colour),
                        ),
                ) {
                    RingingScreen(
                        ringing(),
                        Song("Chet Baker - Almost Blue", "Chet Baker", "Almost Blue"),
                        onSnooze = { snoozed++ },
                        onStop = { stopped++ },
                        onKeepListening = {},
                    )
                }
            }
        }
}

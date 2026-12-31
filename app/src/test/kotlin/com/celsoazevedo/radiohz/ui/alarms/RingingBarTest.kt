package com.celsoazevedo.radiohz.ui.alarms

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.playback.FakeAlarmControls
import com.celsoazevedo.radiohz.playback.RingingAlarm
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.testing.assertNoWordBroken
import com.celsoazevedo.radiohz.ui.components.LocalWindowLayout
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.theme.RadioHzTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The ringing alarm's card over the app (docs/features/alarms.md, in the app). */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w360dp-h740dp-xhdpi")
class RingingBarTest {
    @get:Rule val compose = createComposeRule()

    private val controls = FakeAlarmControls()
    private val station = SampleData.harbourJazz
    private val connecting =
        RingingAlarm(Alarm(stationId = station.id, hour = 7, minute = 0), station)
    private val playing = connecting.copy(phoneSound = false)

    @Test
    fun snoozeAndStopShareALineOverKeepListening() {
        show(playing)

        val snooze = place(R.string.alarms_snooze)
        val stop = place(R.string.stop)
        val keep = place(R.string.alarms_keep_listening)
        assertEquals(snooze.top, stop.top, 1f)
        assertEquals(snooze.width, stop.width, 1f)
        assertTrue("$snooze $stop", snooze.right < stop.left)
        assertTrue("$stop $keep", stop.bottom < keep.top)
        assertEquals(snooze.left, keep.left, 1f)
        assertEquals(stop.right, keep.right, 1f)
        compose.assertAccessible()
    }

    /** A finger on its way to Snooze or Stop finds it where it was. */
    @Test
    fun keepListeningComingMovesNeitherOfTheOthers() {
        keepListeningComing()
    }

    @Test
    @Config(qualifiers = "en-rGB-w891dp-h411dp-xhdpi")
    fun keepListeningComingMovesNeitherOfTheOthersInARow() {
        keepListeningComing(WidthClass.Expanded)

        val lines = listOf(R.string.alarms_keep_listening, R.string.alarms_snooze, R.string.stop)
        val places = lines.map(::place)
        assertEquals(1, places.map { it.top }.toSet().size)
        assertEquals(places.sortedBy { it.left }, places)
        compose.assertAccessible()
    }

    private fun keepListeningComing(width: WidthClass = WidthClass.Compact) {
        show(connecting, width)
        val others = { listOf(place(R.string.alarms_snooze), place(R.string.stop)) }
        val before = others()

        controls.ringing.value = playing
        compose.waitForIdle()

        place(R.string.alarms_keep_listening)
        assertEquals(before, others())
    }

    /** Try it cannot be snoozed: Stop has the line. */
    @Test
    fun stopAloneTakesTheLine() {
        show(playing.copy(trial = true))

        assertEquals(place(R.string.alarms_keep_listening).width, place(R.string.stop).width, 1f)
    }

    @Test
    fun eachButtonDoesAsItSays() {
        var opened = 0
        show(playing) { opened++ }
        for (button in
            listOf(R.string.alarms_snooze, R.string.stop, R.string.alarms_keep_listening)) {
            controls.ringing.value = playing
            compose.waitForIdle()
            node(button).performClick()
            compose.waitForIdle()
        }

        assertEquals(listOf("snooze", "stop", "keepListening"), controls.calls)
        assertEquals(1, opened)
    }

    @Test
    @Config(qualifiers = "de-w320dp-h740dp-xhdpi", fontScale = 2f)
    fun germanAtTheLargestTextBreaksNoWord() = fits()

    @Test
    @Config(qualifiers = "de-w360dp-h740dp-xhdpi", fontScale = 1.5f)
    fun germanAtLargeTextBreaksNoWord() = fits()

    @Test
    @Config(qualifiers = "bg-w320dp-h740dp-xhdpi", fontScale = 1.3f)
    fun bulgarianOnANarrowPhoneBreaksNoWord() = fits()

    @Test
    @Config(qualifiers = "it-w320dp-h740dp-xhdpi")
    fun italianOnANarrowPhoneBreaksNoWord() = fits()

    @Test
    @Config(qualifiers = "bg-w600dp-h360dp-xhdpi", fontScale = 2f)
    fun bulgarianInARowAtTheLargestTextBreaksNoWord() = fits(WidthClass.Medium)

    private fun fits(width: WidthClass = WidthClass.Compact) {
        show(playing, width)
        compose.assertNoWordBroken()
        compose.assertNoTextCutOff()
        compose.assertAccessible()
    }

    private fun show(
        ringing: RingingAlarm,
        width: WidthClass = WidthClass.Compact,
        openPlayer: () -> Unit = {},
    ) {
        controls.ringing.value = ringing
        compose.setContent {
            CompositionLocalProvider(LocalWindowLayout provides WindowLayout(width)) {
                RadioHzTheme { Box { RingingBar(controls, openPlayer) } }
            }
        }
        compose.waitForIdle()
    }

    private fun node(text: Int) =
        compose.onNode(
            hasText(RuntimeEnvironment.getApplication().getString(text)) and hasClickAction(),
        )

    private fun place(text: Int): Rect = node(text).fetchSemanticsNode().boundsInRoot
}

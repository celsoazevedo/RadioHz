package com.celsoazevedo.radiohz.ui.player

import android.icu.text.DecimalFormatSymbols
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.playback.LONGEST_SLEEP_TIMER
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.format.formatClock
import java.util.Locale
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The sleep timer's room is as wide as the widest time it can show (docs/features/player.md, what
 * it shows), also where the locale's digits are not all equally wide, so that the controls beside
 * it never move as the time left counts down. Each numbering system here but the Latin one has
 * digits of differing widths in the fonts these tests draw with, which each test checks first.
 */
@RunWith(AndroidJUnit4::class)
class SleepTimerRoomTest {
    @get:Rule val compose = createComposeRule()

    /** Latin digits, all equally wide: the control. */
    @Test @Config(qualifiers = "en-rGB-xhdpi") fun latin() = assertNoTimeWiderThanTheRoom(false)

    @Test @Config(qualifiers = "my-rMM-xhdpi") fun burmese() = assertNoTimeWiderThanTheRoom(true)

    @Test @Config(qualifiers = "b+ccp-xhdpi") fun chakma() = assertNoTimeWiderThanTheRoom(true)

    @Test @Config(qualifiers = "b+dz-xhdpi") fun tibetan() = assertNoTimeWiderThanTheRoom(true)

    @Test @Config(qualifiers = "b+sat-xhdpi") fun olChiki() = assertNoTimeWiderThanTheRoom(true)

    @Test @Config(qualifiers = "b+nqo-xhdpi") fun nko() = assertNoTimeWiderThanTheRoom(true)

    @Test @Config(qualifiers = "b+ff+Adlm-xhdpi") fun adlam() = assertNoTimeWiderThanTheRoom(true)

    /**
     * Finds the widest of every time the sleep timer can show, from 0:00 to 24:00:00, by its text
     * in the button's style, then shows the sleep timer at that time beside its room and compares
     * their widths. [digitsDiffer] says whether the locale's digits differ in width here.
     */
    private fun assertNoTimeWiderThanTheRoom(digitsDiffer: Boolean) {
        val timeLeft = MutableStateFlow(Duration.ZERO)
        lateinit var measurer: TextMeasurer
        lateinit var style: TextStyle
        lateinit var locale: Locale
        compose.showComponents {
            measurer = rememberTextMeasurer()
            style = MaterialTheme.typography.labelLarge
            locale = LocalConfiguration.current.locales[0]
            Box(Modifier.testTag(ROOM)) { SleepTimerRoom(ControlSize.Regular) }
            SleepTimerButton(
                set = true,
                timeLeft = timeLeft,
                size = ControlSize.Regular,
                onClick = {},
            )
        }
        compose.waitForIdle()
        fun width(text: String) = measurer.measure(text, style).size.width

        val digits = DecimalFormatSymbols.getInstance(locale).digitStrings
        assertEquals(
            "the digits of $locale differ in width",
            digitsDiffer,
            digits.map(::width).distinct().size > 1,
        )
        val widest =
            (0..LONGEST_SLEEP_TIMER.inWholeSeconds)
                .map { it.seconds }
                .maxBy { width(formatClock(it, locale)) }
        timeLeft.value = widest
        compose.waitForIdle()

        val shown =
            compose
                .onNode(hasContentDescription("Sleep timer:", substring = true))
                .fetchSemanticsNode()
                .boundsInRoot
                .width
        val room = compose.onNodeWithTag(ROOM).fetchSemanticsNode().boundsInRoot.width
        assertTrue(
            "the sleep timer at $widest (${formatClock(widest, locale)}) is $shown px wide, " +
                "wider than its room, $room px",
            shown <= room,
        )
    }

    private companion object {
        const val ROOM = "room"
    }
}

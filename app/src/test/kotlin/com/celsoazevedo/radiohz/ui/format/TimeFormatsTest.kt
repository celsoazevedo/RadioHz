package com.celsoazevedo.radiohz.ui.format

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.ui.components.rememberNow
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.TimeZone
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings

/**
 * The time formats a screen remembers follow what changed while the app was away: the phone's 12 or
 * 24-hour setting, changed in Android's settings, its time zone, and the day, after midnight. None
 * of these changes redraws anything by itself, so the formats are read again when the activity
 * starts again. What is drawn again while the app stays in view follows them too. So is the time
 * now, whose wait for the next minute does not count the time the phone sleeps.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB")
class TimeFormatsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val evening = Instant.parse("2026-12-06T21:05:00Z")

    /** A clock whose time the test moves, in UTC, as the phone's own clock moves. */
    private class MovingClock(var now: Instant) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC

        override fun withZone(zone: ZoneId): Clock = this

        override fun instant(): Instant = now
    }

    private val clock = MovingClock(evening)

    private val zone: TimeZone = TimeZone.getDefault()

    @After fun restoreTheTimeZone() = TimeZone.setDefault(zone)

    /** Shows the time and the day of [evening], as a screen formats them. */
    private fun show() {
        compose.setContent {
            CompositionLocalProvider(LocalClock provides clock) {
                val formats = rememberTimeFormats()
                Text(formats.time(evening))
                Text(formats.day(evening))
            }
        }
    }

    /** Leaves the app, as for Android's settings, and comes back to it. */
    private fun leaveAndReturn() {
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.waitForIdle()
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
    }

    @Test
    fun theTimeNowIsReadAgainAsTheAppComesBack() {
        compose.setContent { Text(rememberNow(clock).toString()) }
        compose.onNodeWithText("2026-12-06T21:05:00Z").assertExists()

        clock.now = Instant.parse("2026-12-07T06:20:30Z")
        leaveAndReturn()

        compose.onNodeWithText("2026-12-07T06:20:30Z").assertExists()
    }

    @Test
    fun timesFollowTheHourSettingChangedWhileTheAppWasAway() {
        ShadowSettings.set24HourTimeFormat(false)
        show()
        compose.onNodeWithText("9:05", substring = true).assertExists()

        ShadowSettings.set24HourTimeFormat(true)
        leaveAndReturn()

        compose.onNodeWithText("21:05").assertExists()
    }

    @Test
    fun todayFollowsTheDayWhenTheAppIsOpenedAfterMidnight() {
        show()
        compose.onNodeWithText("Today").assertExists()

        clock.now = Instant.parse("2026-12-07T08:00:00Z")
        leaveAndReturn()

        compose.onNodeWithText("Yesterday").assertExists()
    }

    /**
     * The phone's clock, which screens have when no test provides one, reads its time zone each
     * time: the process, which the playback service keeps for days, outlives a change of zone.
     */
    @Test
    fun timesFollowTheTimeZoneChangedWhileTheAppWasAway() {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/London"))
        compose.setContent { Text(rememberTimeFormats().time(evening)) }
        compose.onNodeWithText("21:05").assertExists()

        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"))
        leaveAndReturn()

        compose.onNodeWithText("06:05").assertExists()
    }

    /**
     * A screen drawn again while the app stays in view, as beside Android's settings in split
     * screen, shows its times in the time zone the phone is set to then, the day being the same: a
     * song that arrives after the change is not timed in the zone before it.
     */
    @Test
    fun aScreenDrawnAgainShowsTimesInTheTimeZoneSetMeanwhile() {
        val clock =
            object : Clock() {
                var setTo: ZoneId = ZoneOffset.UTC

                override fun getZone(): ZoneId = setTo

                override fun withZone(zone: ZoneId): Clock = this

                override fun instant(): Instant = evening
            }
        var song by mutableStateOf(evening)
        compose.setContent {
            CompositionLocalProvider(LocalClock provides clock) {
                Text(rememberTimeFormats().time(song))
            }
        }
        compose.onNodeWithText("21:05").assertExists()

        clock.setTo = ZoneId.of("Europe/Paris")
        song = evening.plusSeconds(60)

        compose.onNodeWithText("22:06").assertExists()
    }
}

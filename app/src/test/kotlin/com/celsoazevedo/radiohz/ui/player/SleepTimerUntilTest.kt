package com.celsoazevedo.radiohz.ui.player

import com.celsoazevedo.radiohz.playback.LONGEST_SLEEP_TIMER
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The sleep timer set at a time of day, as the length it runs (docs/playback.md, sleep timer): to
 * the next time the clock shows that time, today or tomorrow, in the phone's time zone.
 */
class SleepTimerUntilTest {
    private val london = ZoneId.of("Europe/London")

    private fun at(text: String, zone: ZoneId = london) =
        ZonedDateTime.of(LocalDateTime.parse(text), zone)

    @Test
    fun aTimeLaterTodayIsToday() {
        assertEquals(
            3.hours + 12.minutes,
            sleepTimerUntil(at("2026-12-06T22:18:00"), LocalTime.of(1, 30)),
        )
        assertEquals(15.minutes, sleepTimerUntil(at("2026-12-06T18:30:00"), LocalTime.of(18, 45)))
    }

    /** The seconds of now count: the timer stops as the clock shows the time. */
    @Test
    fun theSecondsOfNowCount() {
        assertEquals(
            14.minutes + 20.seconds,
            sleepTimerUntil(at("2026-12-06T18:30:40"), LocalTime.of(18, 45)),
        )
    }

    @Test
    fun aTimeAlreadyPastIsTomorrow() {
        assertEquals(
            23.hours + 45.minutes,
            sleepTimerUntil(at("2026-12-06T18:30:00"), LocalTime.of(18, 15)),
        )
    }

    /** The minute it is now is tomorrow's, not a timer of a few seconds or none. */
    @Test
    fun theMinuteItIsNowIsTomorrow() {
        assertEquals(24.hours, sleepTimerUntil(at("2026-12-06T18:30:00"), LocalTime.of(18, 30)))
        assertEquals(
            24.hours - 20.seconds,
            sleepTimerUntil(at("2026-12-06T18:30:20"), LocalTime.of(18, 30)),
        )
    }

    @Test
    fun aroundMidnight() {
        assertEquals(2.minutes, sleepTimerUntil(at("2026-12-06T23:59:00"), LocalTime.of(0, 1)))
        assertEquals(1.minutes, sleepTimerUntil(at("2026-12-06T23:59:00"), LocalTime.MIDNIGHT))
        assertEquals(
            23.hours + 59.minutes,
            sleepTimerUntil(at("2026-12-07T00:00:00"), LocalTime.of(23, 59)),
        )
        assertEquals(
            24.hours - 1.minutes,
            sleepTimerUntil(at("2026-12-07T00:01:00"), LocalTime.MIDNIGHT),
        )
    }

    /** The night the clocks go forward, 01:00 to 03:00 in London, has an hour less. */
    @Test
    fun theNightTheClocksGoForward() {
        assertEquals(
            3.hours,
            sleepTimerUntil(at("2026-03-28T23:00:00"), LocalTime.of(3, 0)),
        )
        assertEquals(
            8.hours,
            sleepTimerUntil(at("2026-03-28T23:00:00"), LocalTime.of(8, 0)),
        )
    }

    /** The night the clocks go back, 02:00 to 01:00 in London, has an hour more. */
    @Test
    fun theNightTheClocksGoBack() {
        assertEquals(
            9.hours,
            sleepTimerUntil(at("2026-10-24T23:00:00"), LocalTime.of(7, 0)),
        )
    }

    /** A time more than 24 hours away, which only that night can give, runs 24 hours. */
    @Test
    fun noMoreThanTheLongest() {
        assertEquals(
            LONGEST_SLEEP_TIMER,
            sleepTimerUntil(at("2026-10-25T00:30:00"), LocalTime.of(0, 15)),
        )
    }

    @Test
    fun inUtc() {
        assertEquals(
            30.minutes,
            sleepTimerUntil(at("2026-12-06T18:30:00", ZoneId.of("UTC")), LocalTime.of(19, 0)),
        )
    }
}

package com.celsoazevedo.radiohz.playback

import com.celsoazevedo.radiohz.data.model.Alarm
import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.SATURDAY
import java.time.DayOfWeek.SUNDAY
import java.time.DayOfWeek.WEDNESDAY
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * When the alarm rings next (docs/features/alarms.md): the next time the clock shows its time, on
 * one of its days or, with none, on any day, in the phone's time zone, through clock changes.
 */
class NextTimeOfDayTest {
    private val london = ZoneId.of("Europe/London")

    private fun at(text: String, zone: ZoneId = london) =
        ZonedDateTime.of(LocalDateTime.parse(text), zone)

    /** 2026-12-21 is a Monday. */
    @Test
    fun onceIsTodayOrTomorrow() {
        assertEquals(
            at("2026-12-21T18:45:00"),
            nextTimeOfDay(at("2026-12-21T18:30:00"), LocalTime.of(18, 45)),
        )
        assertEquals(
            at("2026-12-22T06:00:00"),
            nextTimeOfDay(at("2026-12-21T18:30:00"), LocalTime.of(6, 0)),
        )
    }

    /** The minute it is now has begun: the next is tomorrow's. */
    @Test
    fun theMinuteItIsNowIsTomorrow() {
        assertEquals(
            at("2026-12-22T06:00:00"),
            nextTimeOfDay(at("2026-12-21T06:00:00"), LocalTime.of(6, 0)),
        )
        assertEquals(
            at("2026-12-22T06:00:00"),
            nextTimeOfDay(at("2026-12-21T06:00:00.050"), LocalTime.of(6, 0)),
        )
    }

    @Test
    fun theNextOfItsDays() {
        val weekdays = setOf(MONDAY, WEDNESDAY, FRIDAY)
        // Monday before the time: today.
        assertEquals(
            at("2026-12-21T07:00:00"),
            nextTimeOfDay(at("2026-12-21T06:00:00"), LocalTime.of(7, 0), weekdays),
        )
        // Monday after it: Wednesday.
        assertEquals(
            at("2026-12-23T07:00:00"),
            nextTimeOfDay(at("2026-12-21T08:00:00"), LocalTime.of(7, 0), weekdays),
        )
        // Friday after it: Monday.
        assertEquals(
            at("2026-12-28T07:00:00"),
            nextTimeOfDay(at("2026-12-25T08:00:00"), LocalTime.of(7, 0), weekdays),
        )
        // One day, already past today: a week on.
        assertEquals(
            at("2026-12-28T07:00:00"),
            nextTimeOfDay(at("2026-12-21T08:00:00"), LocalTime.of(7, 0), setOf(MONDAY)),
        )
        assertEquals(
            at("2026-12-26T09:30:00"),
            nextTimeOfDay(at("2026-12-21T08:00:00"), LocalTime.of(9, 30), setOf(SATURDAY, SUNDAY)),
        )
    }

    /** The clocks go forward 01:00 to 02:00 in London: 01:30 does not come, and 02:30 is that. */
    @Test
    fun aTimeTheClocksSkipComesAsLateAsTheSkip() {
        assertEquals(
            at("2026-03-29T02:30:00"),
            nextTimeOfDay(at("2026-03-28T23:00:00"), LocalTime.of(1, 30)),
        )
        assertEquals(
            at("2026-03-29T07:00:00"),
            nextTimeOfDay(at("2026-03-28T23:00:00"), LocalTime.of(7, 0), setOf(SUNDAY)),
        )
        assertEquals(
            Instant.parse("2026-03-29T06:00:00Z"),
            nextTimeOfDay(at("2026-03-28T23:00:00"), LocalTime.of(7, 0)).toInstant(),
        )
    }

    /** The clocks go back 02:00 to 01:00 in London: 01:30 comes twice. */
    @Test
    fun aTimeTheClocksShowTwiceComesTheFirstTimeStillToCome() {
        val first = nextTimeOfDay(at("2026-10-25T00:00:00"), LocalTime.of(1, 30))
        assertEquals(Instant.parse("2026-10-25T00:30:00Z"), first.toInstant())
        // Between the two, the second.
        val between = ZonedDateTime.ofInstant(Instant.parse("2026-10-25T00:45:00Z"), london)
        assertEquals(
            Instant.parse("2026-10-25T01:30:00Z"),
            nextTimeOfDay(between, LocalTime.of(1, 30)).toInstant(),
        )
        // An alarm with days rings the first time alone, whichever it is asked between.
        val days = setOf(SATURDAY, SUNDAY)
        assertEquals(first, nextTimeOfDay(at("2026-10-25T00:00:00"), LocalTime.of(1, 30), days))
        assertEquals(
            at("2026-10-31T01:30:00"),
            nextTimeOfDay(between, LocalTime.of(1, 30), days),
        )
        // An alarm at 07:00 after the change rings at 07:00 by the new clock.
        assertEquals(
            Instant.parse("2026-10-25T07:00:00Z"),
            nextTimeOfDay(at("2026-10-24T23:00:00"), LocalTime.of(7, 0)).toInstant(),
        )
    }

    /** A move to another time zone counts the time there. */
    @Test
    fun inTheTimeZoneOfNow() {
        val tokyo = ZoneId.of("Asia/Tokyo")
        assertEquals(
            at("2026-12-22T06:00:00", tokyo),
            nextTimeOfDay(at("2026-12-21T18:30:00", tokyo), LocalTime.of(6, 0)),
        )
    }

    /** A snooze still to come rings first; one that has passed gives the next time. */
    @Test
    fun aSnoozeStillToComeRingsFirst() {
        val now = Instant.parse("2026-12-21T06:05:00Z")
        val alarm = Alarm(stationId = "x", hour = 6, minute = 0, days = setOf(MONDAY))
        val snoozed = alarm.copy(snoozedUntil = now.plusSeconds(600))
        assertEquals(now.plusSeconds(600), snoozed.nextRing(now, london))
        assertEquals(
            Instant.parse("2026-12-28T06:00:00Z"),
            alarm.copy(snoozedUntil = now.minusSeconds(1)).nextRing(now, london),
        )
    }
}

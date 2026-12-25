package com.celsoazevedo.radiohz.playback

import com.celsoazevedo.radiohz.data.model.Alarm
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When the alarms ring, and what becomes of each (docs/playback.md, alarms). 2026-12-21 is a
 * Monday, and London is on UTC.
 */
class AlarmPlanTest {
    private val zone = ZoneId.of("Europe/London")
    private val everyDay = DayOfWeek.entries.toSet()

    private fun at(text: String) = Instant.parse("2026-12-${text}Z")

    private fun alarm(
        id: Long,
        time: String,
        days: Set<DayOfWeek> = emptySet(),
        change: Alarm.() -> Alarm = { this },
    ) =
        Alarm(id, "", time.substringBefore(':').toInt(), time.substringAfter(':').toInt(), days)
            .change()

    private fun plan(now: String, vararg alarms: Alarm) =
        AlarmPlan().with(alarms.toList(), at(now), zone)

    private fun AlarmPlan.next() = times.minByOrNull { it.at }?.let { it.alarm.id to it.at }

    private fun AlarmPlan.ringAt(now: String, fired: Fired? = null) =
        ring(at(now), this@AlarmPlanTest.zone, fired)

    @Test
    fun theSoonestOfTheAlarmsThatAreOnRingsNext() {
        val plan =
            plan(
                "21T22:00:00",
                alarm(1, "07:30"),
                alarm(2, "06:00") { copy(on = false) },
                alarm(3, "07:00", setOf(DayOfWeek.WEDNESDAY)),
                alarm(4, "08:00") { copy(snoozedUntil = at("21T22:05:00")) },
            )
        assertEquals(4L to at("21T22:05:00"), plan.next())
        assertEquals(1L to at("22T07:30:00"), plan.copy(times = plan.times.dropLast(1)).next())
        assertEquals(3, plan.times.size)
        assertNull(AlarmPlan().next())
    }

    /** What rings is guarded, set for its next time, and told to its table only once it is over. */
    @Test
    fun anAlarmThatRingsIsGuardedAndIsOverOnlyWhenItEnds() {
        val (ringing, rings) =
            plan("21T22:00:00", alarm(1, "07:00"), alarm(2, "09:00", everyDay))
                .ringAt("22T07:00:00")!!

        assertEquals(1, rings.id)
        assertEquals(at("22T07:03:00"), ringing.guard!!.at)
        assertEquals(emptyList<Untold>(), ringing.untold)
        assertNull("It rings once", ringing.ringAt("22T07:00:01"))

        val over = ringing.over(listOf(rings), at("22T07:10:00"), zone)
        assertNull(over.guard)
        assertEquals(listOf(Untold(rings)), over.untold)
        assertEquals(listOf(2L), over.times.map { it.alarm.id })
        // Its table still has it on until it is told.
        assertEquals(
            listOf(2L),
            over
                .with(
                    listOf(alarm(1, "07:00"), alarm(2, "09:00", everyDay)),
                    at("22T07:10:01"),
                    zone,
                )
                .times
                .map { it.alarm.id },
        )
    }

    @Test
    fun ofTwoAtTheSameMinuteTheFirstAddedRingsAndTheOtherCountsAsRung() {
        val (ringing, rings) =
            plan("21T22:00:00", alarm(2, "07:00"), alarm(1, "07:00", everyDay))
                .ringAt("22T07:00:00")!!
        assertEquals(1, rings.id)
        assertEquals(listOf(2L), ringing.untold.map { it.alarm.id })
        assertEquals(listOf(1L to at("23T07:00:00")), ringing.times.map { it.alarm.id to it.at })
    }

    @Test
    fun aNewAlarmEndsOneThatRingsOrIsSnoozed() {
        val both = plan("21T22:00:00", alarm(1, "07:00"), alarm(2, "07:05"))
        val (first, one) = both.ringAt("22T07:00:00")!!

        val (whileRinging, two) = first.ringAt("22T07:05:00")!!
        assertEquals(2, two.id)
        assertEquals(2L, whileRinging.guard!!.alarm.id)
        assertEquals(listOf(1L), whileRinging.untold.map { it.alarm.id })

        val snoozed = first.snoozed(one, at("22T07:11:00"), at("22T07:01:00"), zone)
        assertEquals(1L to at("22T07:11:00"), snoozed.times.last().let { it.alarm.id to it.at })
        val (whileSnoozed, _) = snoozed.ringAt("22T07:05:00")!!
        assertEquals(listOf(null), whileSnoozed.untold.drop(1).map { it.snoozedUntil })
        assertEquals(listOf(2L), whileSnoozed.times.map { it.alarm.id })
    }

    /** Back on within 15 minutes it rings; later it was missed, and each only once. */
    @Test
    fun anAlarmThePhoneWasOffForRingsLateOrIsMissed() {
        val plan = plan("21T22:00:00", alarm(1, "07:00"), alarm(2, "07:00", everyDay))
        val alarms = plan.times.map { it.alarm }

        val soon = plan.with(alarms, at("22T07:15:00"), zone)
        assertEquals(emptyList<Planned>(), soon.missed(at("22T07:15:00")))
        assertEquals(1L, soon.ringAt("22T07:15:00")!!.second.id)

        val now = at("22T07:15:01")
        val late = plan.with(alarms, now, zone)
        assertNull(late.ring(now, zone))
        assertEquals(listOf(1L, 2L), late.missed(now).map { it.alarm.id })
        val told = late.over(late.missed(now).map { it.alarm }, now, zone)
        assertEquals(emptyList<Planned>(), told.missed(now))
        assertEquals(listOf(2L to at("23T07:00:00")), told.times.map { it.alarm.id to it.at })
        assertEquals(listOf(1L, 2L), told.untold.map { it.alarm.id })
    }

    /** A plan that could not be written, as on a full disk, does not take today's for missed. */
    @Test
    fun theTimeAndroidDeliversStandsInForAnOlderOne() {
        val plan = plan("20T22:00:00", alarm(1, "07:00", everyDay))
        val fired = Fired(plan.times.single().alarm, at("22T07:00:00"))
        assertNull(plan.ringAt("22T07:00:00"))
        val (ringing, rings) = plan.ringAt("22T07:00:00", fired)!!
        assertEquals(1L, rings.id)
        assertNull("It rings once", ringing.ringAt("22T07:00:01", fired))
        val over = ringing.over(listOf(rings), at("22T07:00:02"), zone)
        assertNull(over.ringAt("22T07:00:03", fired))
    }

    /** Nor does one that the plan lacks, unless it was changed or is over. */
    @Test
    fun anAlarmThePlanLacksRingsAsAndroidDeliversIt() {
        val alarm = alarm(1, "07:00") { copy(savedAt = at("20T22:00:00")) }
        val fired = Fired(alarm, at("22T07:00:00"))
        val (ringing, rings) = AlarmPlan().ringAt("22T07:00:00", fired)!!
        assertEquals(alarm, rings)
        val over = ringing.over(listOf(rings), at("22T07:00:02"), zone)
        assertNull(over.ringAt("22T07:00:03", fired))

        val changed = plan("22T06:59:59", alarm(1, "09:00") { copy(savedAt = at("22T06:59:59")) })
        assertNull(changed.ringAt("22T07:00:00", fired))
    }

    /** A clock put right after it rang does not ring it twice; one that was hours ahead does. */
    @Test
    fun aClockPutBackALittleDoesNotBringTheSameTimeAgain() {
        val alarms = listOf(alarm(1, "07:00", everyDay))
        val (ringing, rings) = plan("21T22:00:00", *alarms.toTypedArray()).ringAt("22T07:00:00")!!
        val over = ringing.over(listOf(rings), at("22T07:00:05"), zone)
        val tomorrow = 1L to at("23T07:00:00")
        for (plan in listOf(ringing, over)) {
            fun next(now: String) = plan.with(alarms, at(now), zone, clockSet = true).next()
            assertEquals(tomorrow, next("22T06:59:50"))
            assertEquals(1L to at("22T07:00:00"), next("22T06:54:59"))
            assertEquals(1L to at("22T07:00:00"), next("22T05:00:00"))
        }
        // It is stopped once the clock is put right.
        assertEquals(tomorrow, ringing.over(listOf(rings), at("22T06:59:55"), zone).next())
    }

    @Test
    fun theGuardRingsAgainUntilItIsTooLate() {
        val (ringing, _) = plan("21T22:00:00", alarm(1, "07:00")).ringAt("22T07:00:00")!!
        val guard = ringing.guard!!
        assertFalse(guard.isOver(at("22T07:03:00")))
        assertFalse(guard.isOver(at("22T07:18:00")))
        assertTrue(guard.isOver(at("22T07:18:01")))
        // Play for counts from when it first rang, however often it rings again.
        assertTrue(guard.copy(at = at("22T07:31:00")).isOver(at("22T07:31:00")))
    }

    /** An import gives every alarm a new ID, and a deleted alarm has none. */
    @Test
    fun nothingRingsForAnAlarmThatHasGoneOrWasChanged() {
        val (ringing, rings) =
            plan("21T22:00:00", alarm(1, "07:00", everyDay)).ringAt("22T07:00:00")!!
        val now = at("22T07:01:00")

        assertNull(ringing.with(listOf(alarm(5, "07:00", everyDay)), now, zone).guard)
        assertNull(
            ringing
                .with(listOf(alarm(1, "09:00", everyDay) { copy(savedAt = now) }), now, zone)
                .guard,
        )
        assertEquals(1L, ringing.with(listOf(rings), now, zone).guard?.alarm?.id)

        val snoozed = ringing.snoozed(rings, now + Duration.ofMinutes(10), now, zone)
        val imported =
            snoozed.with(listOf(alarm(1, "09:00", everyDay) { copy(savedAt = now) }), now, zone)
        assertEquals(1L to at("22T09:00:00"), imported.next())
    }

    /**
     * Edited while it rings, or saved again with nothing changed, and then stopped or snoozed, it
     * rings as saved.
     */
    @Test
    fun anAlarmChangedWhileItRingsStaysAsChanged() {
        val (ringing, rings) = plan("21T22:00:00", alarm(1, "07:00")).ringAt("22T07:00:00")!!
        val now = at("22T07:02:00")
        for ((time, next) in listOf("09:00" to at("22T09:00:00"), "07:00" to at("23T07:00:00"))) {
            val saved = ringing.with(listOf(alarm(1, time) { copy(savedAt = now) }), now, zone)
            listOf(
                    saved.over(listOf(rings), now, zone),
                    saved.snoozed(rings, at("22T07:12:00"), now, zone),
                )
                .forEach {
                    assertEquals(1L to next, it.next())
                    assertEquals(emptyList<Untold>(), it.untold)
                }
        }
    }

    /** The limit counts the snoozes since the alarm rang at its own time. */
    @Test
    fun snoozesAreCountedUntilTheAlarmIsOver() {
        var plan = plan("21T22:00:00", alarm(1, "07:00", everyDay) { copy(snoozeLimit = 3) })
        var now = at("22T07:00:00")
        repeat(3) {
            val (ringing, rings) = plan.ring(now, zone)!!
            assertTrue("After $it", rings.canSnooze)
            plan = ringing.snoozed(rings, now + Duration.ofMinutes(10), now, zone)
            now += Duration.ofMinutes(10)
        }
        val (ringing, last) = plan.ring(now, zone)!!
        assertFalse(last.canSnooze)
        val next = ringing.over(listOf(last), now, zone).times.single()
        assertEquals(at("23T07:00:00"), next.at)
        assertTrue(next.alarm.canSnooze)
    }

    @Test
    fun aNewTimeZoneOrAClockSetBackWorksTheTimesOutAgain() {
        val alarms = listOf(alarm(1, "07:00", everyDay))
        val plan = plan("22T08:00:00", *alarms.toTypedArray())
        assertEquals(1L to at("23T07:00:00"), plan.with(alarms, at("22T06:00:00"), zone).next())
        assertEquals(
            1L to at("22T07:00:00"),
            plan.with(alarms, at("22T06:00:00"), zone, clockSet = true).next(),
        )
        val tokyo = ZoneId.of("Asia/Tokyo")
        assertEquals(1L to at("22T22:00:00"), plan.with(alarms, at("22T09:00:00"), tokyo).next())
    }

    /** Slowly at first, and never from silence. */
    @Test
    fun theVolumeRisesOverItsTime() {
        assertEquals(1f, risen(0, 0))
        assertEquals(QUIETEST, risen(0, 60))
        assertTrue(risen(30_000, 60) < 0.5f)
        assertEquals(1f, risen(60_000, 60))
    }
}

package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.model.KeepFor
import com.celsoazevedo.radiohz.testing.SampleData
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlin.time.Duration.Companion.days
import kotlin.time.toJavaDuration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** docs/data.md, retention: each period, in calendar months in the phone's time zone. */
class RetentionTest {
    /** 31 March 2026, 00:30 in Lisbon, which is in summer time then: 23:30 UTC the day before. */
    private val clock =
        Clock.fixed(Instant.parse("2026-03-30T23:30:00Z"), ZoneId.of("Europe/Lisbon"))

    @Test
    fun eachPeriodGoesBackThatManyCalendarMonthsInThePhonesTimeZone() {
        assertNull(KeepFor.Forever.cutoff(clock))
        // 00:30 in Lisbon in summer or winter time as each date has it, on the last day each month
        // has.
        assertEquals(Instant.parse("2025-03-30T23:30:00Z"), KeepFor.OneYear.cutoff(clock))
        assertEquals(Instant.parse("2025-09-29T23:30:00Z"), KeepFor.SixMonths.cutoff(clock))
        assertEquals(Instant.parse("2025-12-31T00:30:00Z"), KeepFor.ThreeMonths.cutoff(clock))
        assertEquals(Instant.parse("2026-02-28T00:30:00Z"), KeepFor.OneMonth.cutoff(clock))
    }

    @Test
    fun theRecordingsNotKeptAreTheSavedOnesStartedBeforeTheCutoff() {
        val now = clock.instant()
        fun daysAgo(days: Int) = now.minus(days.days.toJavaDuration())
        val recording = SampleData.recordingAac
        val old = recording.copy(id = 1, startedAt = daysAgo(40))
        val recent = recording.copy(id = 2, startedAt = daysAgo(10))
        val oldInProgress = recording.copy(id = 3, startedAt = daysAgo(40), inProgress = true)
        val all = listOf(recent, old, oldInProgress)

        assertEquals(listOf(old), all.notKept(KeepFor.OneMonth, clock))
        assertEquals(emptyList<Any>(), all.notKept(KeepFor.ThreeMonths, clock))
        assertEquals(emptyList<Any>(), all.notKept(KeepFor.Forever, clock))
    }
}

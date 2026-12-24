package com.celsoazevedo.radiohz.ui.alarms

import android.content.res.Resources
import android.icu.text.ListFormatter
import android.icu.text.MeasureFormat.FormatWidth
import android.icu.text.NumberFormat
import android.icu.util.Calendar
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.playback.nextTimeOfDay
import com.celsoazevedo.radiohz.ui.format.TimeFormats
import com.celsoazevedo.radiohz.ui.format.formatDuration
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.time.temporal.WeekFields
import java.util.Locale
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toKotlinDuration

/** The alarm's time of day. */
internal val Alarm.time: LocalTime
    get() = LocalTime.of(hour, minute)

/**
 * When this alarm rings next after [now]: at the end of its snooze, or at its time on the next of
 * its days; null while it is off.
 */
internal fun Alarm.nextRing(now: ZonedDateTime): ZonedDateTime? {
    if (!on) return null
    val snoozed = snoozedUntil?.atZone(now.zone)
    return if (snoozed != null && snoozed.isAfter(now)) snoozed else nextTimeOfDay(now, time, days)
}

/** The seven days, from the first day of the week in [locale]. */
internal fun weekDays(locale: Locale): List<DayOfWeek> {
    val first = WeekFields.of(locale).firstDayOfWeek
    return List(DayOfWeek.entries.size) { first.plus(it.toLong()) }
}

/**
 * The days an alarm rings on: "Every day", "Weekdays", "Weekends", by [locale]'s own weekend, or
 * their names, "Mon, Wed and Fri". With none it rings once: "Once, today" or "Once, tomorrow", by
 * when it rings [next] after [now], and "Once" while it is off, when [next] is null.
 */
internal fun daysText(
    resources: Resources,
    locale: Locale,
    days: Set<DayOfWeek>,
    now: ZonedDateTime,
    next: ZonedDateTime?,
): String {
    val week = weekDays(locale)
    val weekend = weekend(locale)
    return when (days) {
        emptySet<DayOfWeek>() ->
            resources.getString(
                when (next?.toLocalDate()) {
                    null -> R.string.alarms_once
                    now.toLocalDate() -> R.string.alarms_once_today
                    else -> R.string.alarms_once_tomorrow
                },
            )
        week.toSet() -> resources.getString(R.string.alarms_every_day)
        weekend -> resources.getString(R.string.alarms_weekends)
        week.toSet() - weekend -> resources.getString(R.string.alarms_weekdays)
        else ->
            ListFormatter.getInstance(locale)
                .format(
                    week.filter { it in days }.map { it.getDisplayName(TextStyle.SHORT, locale) },
                )
    }
}

/** The days of the weekend in [locale]'s country: Saturday and Sunday in most. */
private fun weekend(locale: Locale): Set<DayOfWeek> {
    val week = Calendar.getInstance(locale).weekData
    // ICU counts days from Sunday, as 1.
    fun day(icu: Int) = DayOfWeek.SUNDAY.plus((icu - Calendar.SUNDAY).toLong())
    val last = day(week.weekendCease)
    return generateSequence(day(week.weekendOnset)) { if (it == last) null else it.plus(1) }.toSet()
}

/**
 * [soon] with how long it is from [now] to [next], in hours and minutes, when that is under a day,
 * or else [later] with the day and the time.
 */
internal fun ringText(
    resources: Resources,
    formats: TimeFormats,
    now: ZonedDateTime,
    next: ZonedDateTime,
    soon: Int,
    later: Int,
): String {
    // From the start of this minute, as the clock shows it, so that 06:59 to 07:00 is a minute.
    val wait =
        java.time.Duration.between(now.truncatedTo(ChronoUnit.MINUTES), next).toKotlinDuration()
    return if (wait.inWholeHours < 24) resources.getString(soon, formatDuration(resources, wait))
    else resources.getString(later, formats.dayAndTime(next.toInstant()))
}

/**
 * What the time window says of [hour]:[minute] for the alarm [asked] about: "Rings in 7 hrs, 12
 * mins", or, a day away or more, "Rings Mon 28 Dec, 07:00". Nothing when that would not be so, as
 * for the time an alarm that is off has already, which leaves it off.
 */
internal fun timeText(
    resources: Resources,
    formats: TimeFormats,
    now: ZonedDateTime,
    asked: AskedFor,
    hour: Int,
    minute: Int,
): String {
    if (asked.waits && hour == asked.hour && minute == asked.minute) return ""
    val next = nextTimeOfDay(now, LocalTime.of(hour, minute), asked.days)
    return ringText(
        resources,
        formats,
        now,
        next,
        R.string.alarms_rings_in,
        R.string.alarms_rings_at,
    )
}

/** A choice of Snooze: "10 minutes", or as short as [width] says. */
internal fun snoozeText(resources: Resources, minutes: Int, width: FormatWidth): String =
    formatDuration(resources, minutes.minutes, width)

/** A choice of Snooze at most: "Once", "3 times" or "No limit". */
internal fun snoozeLimitText(resources: Resources, limit: Int?): String =
    when (limit) {
        null -> resources.getString(R.string.alarms_snooze_no_limit)
        1 -> resources.getString(R.string.alarms_snooze_once)
        else ->
            resources.getQuantityString(
                R.plurals.alarms_snooze_times,
                limit,
                NumberFormat.getIntegerInstance(resources.configuration.locales[0]).format(limit),
            )
    }

/** A choice of Volume rises over: "Off", "30 seconds" or "1 minute". */
internal fun riseText(resources: Resources, seconds: Int, width: FormatWidth): String =
    if (seconds == 0) resources.getString(R.string.alarms_rise_off)
    else formatDuration(resources, seconds.seconds, width)

/** A choice of Play for: "30 minutes" or "Until I stop it". */
internal fun lengthText(resources: Resources, minutes: Int?, width: FormatWidth): String =
    if (minutes == null) resources.getString(R.string.alarms_play_until_stopped)
    else formatDuration(resources, minutes.minutes, width)

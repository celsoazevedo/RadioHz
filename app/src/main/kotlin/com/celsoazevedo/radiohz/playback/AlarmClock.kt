package com.celsoazevedo.radiohz.playback

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.celsoazevedo.radiohz.data.model.TrialAlarm
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The next time after [now] that the clock shows [time] on one of [days], or on any day when [days]
 * is empty: today, or a later day for a time already past or the minute it is now. It is worked out
 * in [now]'s time zone, so that a night the clocks change is counted as it is: a time the clocks
 * skip comes as late as the skip, and a time they show twice comes the first of the two still to
 * come. Both the alarm and the sleep timer set at a time use it (docs/features/alarm.md,
 * docs/playback.md).
 */
fun nextTimeOfDay(
    now: ZonedDateTime,
    time: LocalTime,
    days: Set<DayOfWeek> = emptySet(),
): ZonedDateTime {
    val today = now.toLocalDate()
    return (0L..7L)
        .asSequence()
        .map { ZonedDateTime.of(today.plusDays(it), time, now.zone) }
        .flatMap { sequenceOf(it, it.withLaterOffsetAtOverlap()) }
        .first { it.isAfter(now) && (days.isEmpty() || it.dayOfWeek in days) }
}

/** When [alarm] rings next after [now]: its snooze, while one is pending, or its next time. */
internal fun TrialAlarm.nextRing(now: Instant, zone: ZoneId): Instant {
    snoozedUntil
        ?.let(Instant::ofEpochMilli)
        ?.takeIf { it.isAfter(now) }
        ?.let {
            return it
        }
    return nextTimeOfDay(now.atZone(zone), LocalTime.of(hour, minute), days).toInstant()
}

/**
 * Sets Android's alarm clock for the one alarm (docs/features/alarm.md): with `setAlarmClock`,
 * which wakes the phone from Doze and shows the alarm in the system's own places, so that it rings
 * on time. Without the exact alarm permission, which the user grants in Android's Alarms &
 * reminders, nothing can be set; the permission's grant sets it again (`AlarmReceiver`).
 */
internal class AlarmScheduler(private val context: Context) {
    private val manager = context.getSystemService(AlarmManager::class.java)

    /** Sets the alarm clock for [alarm]'s next ring after [now], or cancels it while it is off. */
    fun schedule(alarm: TrialAlarm, now: Instant = Instant.now()) {
        val ring = ringIntent()
        if (!alarm.on || !canSchedule()) return manager.cancel(ring)
        val at = alarm.nextRing(now, ZoneId.systemDefault()).toEpochMilli()
        val show =
            context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
                PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE)
            }
        try {
            manager.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), ring)
        } catch (_: SecurityException) {
            // The permission was taken away since it was checked.
        }
    }

    private fun canSchedule() = Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms()

    private fun ringIntent(): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            0,
            Intent(ACTION_RING).setPackage(context.packageName),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
}

/** The action of the alarm clock's ring, which only the app's own alarm clock sends. */
const val ACTION_RING = "com.celsoazevedo.radiohz.RING_ALARM"

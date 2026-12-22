package com.celsoazevedo.radiohz.playback

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.celsoazevedo.radiohz.data.model.Alarm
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
 * come. Both the alarm and the sleep timer set at a time use it (docs/features/alarms.md,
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

/** When the trial's alarm rings next after [now], for the player's menu. */
internal fun TrialAlarm.nextRing(now: Instant, zone: ZoneId): Instant {
    snoozedUntil
        ?.let(Instant::ofEpochMilli)
        ?.takeIf { it.isAfter(now) }
        ?.let {
            return it
        }
    return nextTimeOfDay(now.atZone(zone), LocalTime.of(hour, minute), days).toInstant()
}

/** When the alarm rings next after [now]: at the end of its snooze, or else at its next time. */
internal fun Alarm.nextRing(now: Instant, zone: ZoneId): Instant =
    snoozedUntil?.takeIf { it.isAfter(now) }
        ?: nextTimeOfDay(now.atZone(zone), LocalTime.of(hour, minute), days).toInstant()

/**
 * Sets Android's alarms for the user's alarms (docs/playback.md, alarms), each with
 * `setAlarmClock`, the only kind that wakes the phone from Doze on time, rings under Battery Saver
 * and with the app restricted, and lets the app start a foreground service: the alarm that rings
 * next, which Android also shows as the phone's next alarm; the guard of the one ringing ([Guard]);
 * and Try it. Without the exact alarm permission, which the user grants in Android's Alarms &
 * reminders, nothing can be set; its grant sets them again (`AlarmReceiver`).
 */
internal class AlarmScheduler(private val context: Context) {
    private val manager = context.getSystemService(AlarmManager::class.java)

    /** Whether Android lets the app set alarms. */
    val allowed: Boolean
        get() = Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms()

    /**
     * Sets what [plan] rings next and its guard, replacing what was set; a time already past rings
     * at once.
     */
    fun set(plan: AlarmPlan) {
        val next = plan.times.minByOrNull { it.at }
        set(next?.at, Intent(ACTION_RING).apply { next?.let(::putRing) })
        set(plan.guard?.at, Intent(ACTION_RING_AGAIN))
    }

    /** Rings [alarm] at [at] for Try it, with its choices and its station carried along. */
    fun setTrial(alarm: Alarm, at: Instant) = set(at, Intent(ACTION_TRY).putTrial(alarm))

    /** Sets [ring] for [at], or cancels it for null. */
    private fun set(at: Instant?, ring: Intent) {
        val pending =
            PendingIntent.getBroadcast(
                context,
                0,
                ring.setPackage(context.packageName),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        if (at == null || !allowed) return manager.cancel(pending)
        try {
            manager.setAlarmClock(
                AlarmManager.AlarmClockInfo(at.toEpochMilli(), showAlarms(context)),
                pending,
            )
        } catch (_: SecurityException) {
            // The permission was taken away since it was checked.
        }
    }
}

/** Opens the page of alarms: a tap on the phone's next alarm, or on Missed alarm. */
internal fun showAlarms(context: Context): PendingIntent =
    PendingIntent.getActivity(
        context,
        0,
        Intent(ACTION_SHOW_ALARMS)
            .setPackage(context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE,
    )

// What only the app's own alarms and notifications send, to its receiver, which no other app can
// reach (`AlarmReceiver`).

/** The next alarm's time has come. */
const val ACTION_RING = "com.celsoazevedo.radiohz.RING_ALARM"

/** The guard's time has come: the app ended as an alarm rang. */
const val ACTION_RING_AGAIN = "com.celsoazevedo.radiohz.RING_ALARM_AGAIN"

/** Try it's minute has passed. */
const val ACTION_TRY = "com.celsoazevedo.radiohz.TRY_ALARM"

/** The buttons of the alarm's notification. */
const val ACTION_SNOOZE = "com.celsoazevedo.radiohz.SNOOZE_ALARM"
const val ACTION_STOP = "com.celsoazevedo.radiohz.STOP_ALARM"
const val ACTION_KEEP_LISTENING = "com.celsoazevedo.radiohz.KEEP_LISTENING"

package com.celsoazevedo.radiohz.playback

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.celsoazevedo.radiohz.data.DebugLog
import com.celsoazevedo.radiohz.data.model.Alarm
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The next time after [now] that the clock shows [time] on one of [days], or on any day when [days]
 * is empty: today, or a later day for a time already past or the minute it is now. It is worked out
 * in [now]'s time zone, so that a night the clocks change is counted as it is: a time the clocks
 * skip comes as late as the skip. A time they show twice comes the first of the two still to come
 * without [days], and only the first of the two with them: a daily alarm rings once that night.
 * Both the alarm and the sleep timer set at a time use it (docs/features/alarms.md,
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
        .flatMap {
            if (days.isEmpty()) sequenceOf(it, it.withLaterOffsetAtOverlap()) else sequenceOf(it)
        }
        .first { it.isAfter(now) && (days.isEmpty() || it.dayOfWeek in days) }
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
 * reminders, nothing can be set; its grant sets them again.
 *
 * [resetReceiver] takes Android's broadcasts after which they are set again. It is on only while
 * the plan holds anything, so that whoever has no alarm that is on has nothing started for one.
 */
internal class AlarmScheduler(
    private val context: Context,
    private val resetReceiver: ComponentName,
) {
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
        listen(next != null || plan.guard != null || plan.untold.isNotEmpty())
    }

    private fun listen(on: Boolean) {
        val packages = context.packageManager
        val state =
            if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        if (packages.getComponentEnabledSetting(resetReceiver) == state) return
        packages.setComponentEnabledSetting(resetReceiver, state, PackageManager.DONT_KILL_APP)
    }

    /** Rings [alarm] at [at] for Try it, with its choices and its station carried along. */
    fun setTrial(alarm: Alarm, at: Instant) = set(at, Intent(ACTION_TRY).putAlarm(alarm))

    /** Takes back what [setTrial] set. */
    fun cancelTrial() = set(null, Intent(ACTION_TRY))

    /**
     * Sets [ring] for [at], or cancels it for null. Without its flag, Android 13 and earlier
     * deliver it after the background broadcasts of every other app, each of which can take a
     * minute.
     */
    private fun set(at: Instant?, ring: Intent) {
        val pending =
            PendingIntent.getBroadcast(
                context,
                0,
                ring.setPackage(context.packageName).addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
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
            DebugLog.add("alarms: not set: exact alarms no longer allowed")
        }
    }
}

/** A tap on the phone's next alarm, or on Missed alarm: it opens the page of alarms. */
internal fun showAlarms(context: Context): PendingIntent =
    PendingIntent.getActivity(
        context,
        0,
        showIntent(context, ACTION_SHOW_ALARMS),
        PendingIntent.FLAG_IMMUTABLE,
    )

/** Opens the page that [action] names, in the app's open screen when there is one. */
internal fun showIntent(context: Context, action: String): Intent =
    Intent(action)
        .setPackage(context.packageName)
        .addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP,
        )

// What only the app's own alarms and notifications send, to its receiver (`AlarmReceiver`), which
// no other app can reach.

/** The next alarm's time has come. */
const val ACTION_RING = "com.celsoazevedo.radiohz.RING_ALARM"

/** The guard's time has come: the app ended as an alarm rang. */
const val ACTION_RING_AGAIN = "com.celsoazevedo.radiohz.RING_ALARM_AGAIN"

/** Try it's minute has passed. */
const val ACTION_TRY = "com.celsoazevedo.radiohz.TRY_ALARM"

/** The buttons of the alarm's notification. */
const val ACTION_SNOOZE = "com.celsoazevedo.radiohz.SNOOZE_ALARM"
const val ACTION_STOP = "com.celsoazevedo.radiohz.STOP_ALARM"

/** The user swiped the alarm's notification away. */
const val ACTION_NOTIFICATION_GONE = "com.celsoazevedo.radiohz.ALARM_NOTIFICATION_GONE"

package com.celsoazevedo.radiohz.playback

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Station
import java.time.Instant
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.Date

/**
 * The alarms' own notifications, beside Media3's of the player (docs/playback.md, alarms), in a
 * channel of their own without a sound: the alarm as it rings, which opens over the lock screen
 * where Android allows it, and Missed alarm. Android shows them only with the notification
 * permission; an alarm rings all the same.
 */
internal class AlarmNotifications(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    /**
     * The notification of the alarm [ringing], or of one about to, for null. A [silent] one never
     * drops down over what is on screen.
     */
    fun ringing(ringing: RingingAlarm?, silent: Boolean): Notification {
        val alarm = ringing?.alarm
        val show = activity(ACTION_SHOW_RINGING)
        val title =
            when {
                alarm == null -> context.getString(R.string.playback_alarm)
                // It rings now, not at the alarm's own time.
                ringing.trial -> context.getString(R.string.alarms_trial)
                else -> titled(R.string.playback_alarm_at, todayAt(alarm.hour, alarm.minute))
            }
        return builder()
            .setContentTitle(title)
            .setContentText(
                if (ringing?.phoneSound == true && ringing.station != null) {
                    context.getString(R.string.alarms_could_not_play, ringing.station.name)
                } else {
                    ringing?.station?.name
                },
            )
            .setContentIntent(show)
            .setFullScreenIntent(show, /* highPriority= */ true)
            .setOngoing(true)
            .setDeleteIntent(broadcast(ACTION_NOTIFICATION_GONE))
            .setOnlyAlertOnce(true)
            .setSilent(silent)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .apply {
                if (ringing?.canSnooze == true) {
                    addAction(button(R.string.alarms_snooze, broadcast(ACTION_SNOOZE)))
                }
                addAction(button(R.string.stop, broadcast(ACTION_STOP)))
                if (ringing?.canKeep == true) {
                    addAction(
                        button(R.string.alarms_keep_listening, activity(ACTION_KEEP_LISTENING)),
                    )
                }
            }
            .build()
    }

    /** Says that the alarm with [id] did not ring at [at], with its [station] when it is known. */
    fun missed(id: Long, at: Instant, station: Station?) {
        val notification =
            builder()
                .setContentTitle(titled(R.string.playback_alarm_missed, at))
                .setContentText(station?.name)
                .setContentIntent(showAlarms(context))
                .setAutoCancel(true)
                .setWhen(at.toEpochMilli())
                .setShowWhen(true)
                .build()
        try {
            manager.notify(id.toString(), MISSED_NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Without the notification permission it is not said.
        }
    }

    /** Gives the channel, if there is one yet, its name in the language of the app's text now. */
    fun renameChannel() {
        if (manager.getNotificationChannel(ALARM_CHANNEL_ID) != null) createChannel()
    }

    /** Creates the channel, or gives the one there is its name again. */
    private fun createChannel() =
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(
                    ALARM_CHANNEL_ID,
                    NotificationManager.IMPORTANCE_HIGH,
                )
                .setName(context.getString(R.string.playback_alarm_channel))
                .setSound(null, null)
                .setVibrationEnabled(false)
                .build(),
        )

    private fun builder(): NotificationCompat.Builder {
        createChannel()
        return NotificationCompat.Builder(context, ALARM_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_alarm)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
    }

    private fun button(@StringRes label: Int, pressed: PendingIntent) =
        NotificationCompat.Action(0, context.getString(label), pressed)

    /** Sends [action] to the ringing alarm's activity. */
    private fun activity(action: String) =
        PendingIntent.getActivity(
            context,
            0,
            Intent(action).setPackage(context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE,
        )

    /** Sends [action] to the alarms' receiver. */
    private fun broadcast(action: String) =
        PendingIntent.getBroadcast(
            context,
            0,
            Intent(action)
                .setPackage(context.packageName)
                // So that it does not wait for other apps' broadcasts (AlarmScheduler).
                .addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
            PendingIntent.FLAG_IMMUTABLE,
        )

    /** The text [title] with the time of day at [at], as the phone writes times. */
    private fun titled(@StringRes title: Int, at: Instant): String =
        context.getString(
            title,
            DateFormat.getTimeFormat(context).format(Date(at.toEpochMilli())),
        )

    private fun todayAt(hour: Int, minute: Int): Instant =
        ZonedDateTime.now().with(LocalTime.of(hour, minute)).toInstant()
}

/** The channel of the alarms' notifications. */
internal const val ALARM_CHANNEL_ID = "alarms"

/** The notification of the alarm ringing, and of those missed, each with its alarm's ID as tag. */
internal const val ALARM_NOTIFICATION_ID = 2002
internal const val MISSED_NOTIFICATION_ID = 2003

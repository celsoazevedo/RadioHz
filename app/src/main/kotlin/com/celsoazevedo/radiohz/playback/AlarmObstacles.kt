package com.celsoazevedo.radiohz.playback

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.os.Build

/**
 * What stands in the way of alarms now, read without a permission (docs/playback.md, alarms):
 * [allowed] says whether Android lets the app set alarms.
 */
internal fun obstacles(context: Context, allowed: Boolean): Set<AlarmObstacle> {
    val notifications = context.getSystemService(NotificationManager::class.java)
    val audio = context.getSystemService(AudioManager::class.java)
    val silent =
        notifications.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_NONE ||
            audio.isStreamMute(AudioManager.STREAM_ALARM)
    val volume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
    val loudest = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
    val shown =
        notifications.areNotificationsEnabled() &&
            notifications.getNotificationChannel(ALARM_CHANNEL_ID)?.importance !=
                NotificationManager.IMPORTANCE_NONE
    return buildSet {
        if (!allowed) add(AlarmObstacle.NotAllowed)
        if (silent) add(AlarmObstacle.DoNotDisturb)
        // A muted stream says 0 whatever volume it goes back to.
        else if (volume * LOW_VOLUME_PARTS <= loudest) add(AlarmObstacle.LowVolume)
        if (!shown) add(AlarmObstacle.NoNotifications)
        if (Build.VERSION.SDK_INT >= 34 && !notifications.canUseFullScreenIntent()) {
            add(AlarmObstacle.NoFullScreen)
        }
    }
}

/** An alarm volume of at most one part in this many of the loudest is too low. */
private const val LOW_VOLUME_PARTS = 4

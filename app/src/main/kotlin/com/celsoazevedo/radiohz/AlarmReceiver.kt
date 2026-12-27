package com.celsoazevedo.radiohz

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.celsoazevedo.radiohz.data.DebugLog
import com.celsoazevedo.radiohz.playback.ACTION_NOTIFICATION_GONE
import com.celsoazevedo.radiohz.playback.ACTION_RING
import com.celsoazevedo.radiohz.playback.ACTION_RING_AGAIN
import com.celsoazevedo.radiohz.playback.ACTION_SNOOZE
import com.celsoazevedo.radiohz.playback.ACTION_STOP
import com.celsoazevedo.radiohz.playback.ACTION_TRY
import com.celsoazevedo.radiohz.playback.Alarms
import com.celsoazevedo.radiohz.playback.alarm
import com.celsoazevedo.radiohz.playback.fired

/**
 * The alarms' receiver (docs/playback.md, alarms), not exported: Android's alarms the app set, and
 * Snooze and Stop of the alarm's notification and its being swiped away.
 */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val alarms = alarms(context)
        when (intent.action) {
            ACTION_RING -> alarms.ring(intent.fired())
            ACTION_RING_AGAIN -> alarms.ringAgain()
            ACTION_TRY -> intent.alarm()?.let(alarms::ringTrial)
            ACTION_SNOOZE -> alarms.snooze()
            ACTION_STOP -> alarms.stop()
            ACTION_NOTIFICATION_GONE -> alarms.notificationGone()
        }
    }
}

/**
 * Android's broadcasts after which the alarms are set again: the phone started, before its first
 * unlock and after it, the time or the time zone changed, the app was updated, or the exact alarm
 * permission was granted. It is off in the manifest, and on while an alarm is on
 * (`AlarmScheduler`): phones keep that by the class's name, which must not change. It starts no
 * sound.
 */
class AlarmResetReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val alarms = alarms(context)
        // After the graph, which switches the debug log on, is built.
        DebugLog.add("alarms: set again after ${intent.action?.substringAfterLast('.')}")
        alarms.check(
            clockSet = intent.action == Intent.ACTION_TIME_CHANGED,
            done = goAsync()::finish,
        )
    }
}

/** The user's alarms, with the app's data if it can be read. */
private fun alarms(context: Context): Alarms {
    val app = context.applicationContext as RadioHzApplication
    app.buildGraphIfUnlocked()
    return app.alarms
}

/** The alarms of the process, for the application, or for a graph without it. */
internal fun alarmsIn(context: Context) =
    Alarms(context, ComponentName(context, AlarmResetReceiver::class.java))

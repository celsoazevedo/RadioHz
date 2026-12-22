package com.celsoazevedo.radiohz

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.celsoazevedo.radiohz.playback.ACTION_KEEP_LISTENING
import com.celsoazevedo.radiohz.playback.ACTION_RING
import com.celsoazevedo.radiohz.playback.ACTION_RING_AGAIN
import com.celsoazevedo.radiohz.playback.ACTION_SNOOZE
import com.celsoazevedo.radiohz.playback.ACTION_STOP
import com.celsoazevedo.radiohz.playback.ACTION_TRY
import com.celsoazevedo.radiohz.playback.fired
import com.celsoazevedo.radiohz.playback.trial

/**
 * The alarms' receiver (docs/playback.md, alarms), not exported: Android's alarms the app set, the
 * buttons of the alarm's notification, and Android's broadcasts after which the alarms are set
 * again: the phone started, before its first unlock and after it, the time or the time zone
 * changed, the app was updated, or the exact alarm permission was granted. Only the app's own
 * alarms start a sound.
 */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as RadioHzApplication
        app.buildGraphIfUnlocked()
        val alarms = app.alarms
        when (intent.action) {
            ACTION_RING -> alarms.ring(intent.fired())
            ACTION_RING_AGAIN -> alarms.ringAgain()
            ACTION_TRY -> intent.trial()?.let(alarms::ringTrial)
            ACTION_SNOOZE -> alarms.snooze()
            ACTION_STOP -> alarms.stop()
            ACTION_KEEP_LISTENING -> alarms.keepListening()
            else ->
                alarms.check(
                    clockSet = intent.action == Intent.ACTION_TIME_CHANGED,
                    done = goAsync()::finish,
                )
        }
    }
}

package com.celsoazevedo.radiohz

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.celsoazevedo.radiohz.playback.ACTION_RING

/**
 * The alarm's receiver, not exported: the alarm clock's ring, which plays the alarm's station
 * (`AlarmRinger`), and Android's broadcasts after which the alarm clock is set again: the phone
 * started (once unlocked: the app does not run before), the time or the time zone changed, the app
 * was updated, or the exact alarm permission was granted. Only the ring starts playback.
 */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val playback = (context.applicationContext as RadioHzApplication).graph.playback
        if (intent.action == ACTION_RING) playback.alarmRinger.ring() else playback.scheduleAlarm()
    }
}

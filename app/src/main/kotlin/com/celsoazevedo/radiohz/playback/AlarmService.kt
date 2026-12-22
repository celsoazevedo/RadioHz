package com.celsoazevedo.radiohz.playback

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.ServiceCompat
import com.celsoazevedo.radiohz.RadioHzApplication

/**
 * Keeps the app in the foreground for as long as an alarm rings, whether its station or the phone's
 * alarm sound plays, and shows the alarm's notification (docs/playback.md, alarms). [Alarms] starts
 * and ends it, and does everything else.
 */
class AlarmService : Service() {
    private var lastStartId = 0

    private val alarms
        get() = (application as RadioHzApplication).graph.playback.alarms

    /** Android ends an app whose service does not answer this start in the foreground. */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        val rings = alarms.serviceStarted(this)
        show()
        if (!rings) end()
        // The guard rings again an alarm whose app ended: Android need not start this again.
        return START_NOT_STICKY
    }

    /** Shows the alarm as it rings now. */
    fun show() {
        try {
            ServiceCompat.startForeground(
                this,
                ALARM_NOTIFICATION_ID,
                alarms.notification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
        } catch (_: IllegalStateException) {
            // Refused in the background: ForegroundServiceStartNotAllowedException. The alarm rings
            // for as long as Android lets it.
        }
    }

    /** The alarm is over: stops, unless Android has a start on its way for another. */
    fun end() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelfResult(lastStartId)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        alarms.serviceEnded(this)
        super.onDestroy()
    }
}

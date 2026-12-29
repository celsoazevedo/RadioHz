package com.celsoazevedo.radiohz.playback

import android.app.KeyguardManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.ServiceCompat
import com.celsoazevedo.radiohz.RadioHzApplication

/**
 * How long the alarm's notifications are silent after its first on Android 10: well over the few
 * milliseconds the next takes to come, which Android has not drawn the first by, and short, as a
 * silent one takes away one that dropped down.
 */
internal const val SILENT_FOR_MS = 1_000L

/**
 * Keeps the app in the foreground for as long as an alarm rings, whether its station or the phone's
 * alarm sound plays, and shows the alarm's notification (docs/playback.md, alarms). [Alarms] starts
 * and ends it, and does everything else.
 */
class AlarmService : Service() {
    private var lastStartId = 0

    /** Whether Android let it into the foreground, with its notification. */
    var shown = false
        private set

    /** Whether Android answers the alarm's first notification with the page, not a heads-up. */
    private var opensPage = false

    /** When the alarm's first notification was shown, in the time since the phone started. */
    private var firstShownMs = 0L

    private val alarms
        get() = (application as RadioHzApplication).alarms

    /** Android ends an app whose service does not answer this start in the foreground. */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        val rings = alarms.serviceStarted(this)
        show()
        if (!rings) end()
        // The guard rings again an alarm whose app ended: Android need not start this again.
        return START_NOT_STICKY
    }

    /**
     * Shows the alarm as it rings now. Android 10 takes a notification that comes before it has
     * drawn the last one, as the one with the station's name does, for a new one. When the first
     * opened the page, which turned the screen on, that one would drop down over the page and stay.
     * So those that follow the first at once are silent then ([SILENT_FOR_MS]), and Android drops
     * none down. Later ones are not, nor any while the phone is in use: a silent one takes away the
     * one that dropped down, which is the alarm's only face in use, and over an app that shows on
     * the lock screen, as a call or the camera.
     */
    fun show() {
        val nowMs = SystemClock.elapsedRealtime()
        if (!shown) {
            opensPage = !inUse()
            firstShownMs = nowMs
        }
        val silent =
            Build.VERSION.SDK_INT == 29 &&
                shown &&
                opensPage &&
                nowMs - firstShownMs < SILENT_FOR_MS
        try {
            ServiceCompat.startForeground(
                this,
                ALARM_NOTIFICATION_ID,
                alarms.notification(silent),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
            shown = true
        } catch (_: IllegalStateException) {
            // ForegroundServiceStartNotAllowedException, as just after the phone started.
            alarms.notShown()
        }
    }

    private fun inUse() =
        getSystemService(PowerManager::class.java).isInteractive &&
            !getSystemService(KeyguardManager::class.java).isKeyguardLocked

    /** The alarm is over: stops, unless Android has a start on its way for another. */
    fun end() {
        shown = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelfResult(lastStartId)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        alarms.serviceEnded(this)
        super.onDestroy()
    }
}

package com.celsoazevedo.radiohz.playback

import android.app.ActivityManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.RadioHzApplication
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The media session service that hosts the one player (docs/playback.md). It is declared in the
 * manifest as a media playback foreground service. Media3 shows the notification and keeps the
 * service in the foreground while something plays; this adds the notification's own buttons and
 * stops the service once nothing is loaded, after Exit, Close or Stop. When the service ends for
 * any other reason, as when the app is swiped away while paused, playback and any recording stop
 * with it, keeping the file.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private val scope = MainScope()
    private var session: MediaSession? = null
    private lateinit var playback: PlaybackGraph
    private lateinit var notificationProvider: NotificationProvider

    /** The last of Android's starts the service has seen, or -1 before the first ([stop]). */
    private var lastStartId = -1

    /** Whether Android refused the last stop for a start on its way ([stop]). */
    private var stopRefused = false

    override fun onCreate() {
        super.onCreate()
        // The buttons and the notification take their text from the application, not the service,
        // whose own resources before Android 13 are in the device's language, not the one chosen.
        val app = application as RadioHzApplication
        playback = app.graph.playback
        val player = playback.radioPlayer
        notificationProvider = NotificationProvider(app, player, playback.alarms)
        setMediaNotificationProvider(notificationProvider)
        setForegroundServiceTimeoutMs(playback.foregroundTimeoutMs)
        val builder =
            MediaSession.Builder(this, playback.sessionPlayer)
                .setBitmapLoader(playback.artwork)
                .setCallback(playback.sessionCallback)
                .setMediaButtonPreferences(notificationButtons(app, recording = false))
                // Controllers work out the position from the last one sent, which the session
                // sends again with each change of the player's state and each seek it is asked
                // for. Media3 would also send it every 3 seconds while something plays, waking the
                // app and every controller, with nothing new for a station, which has no position.
                .setPeriodicPositionUpdateEnabled(false)
        // The notification opens the app where it was. Android starts another screen on top of the
        // open one when this intent differs from the one that started the app's task, so the flags
        // bring back the open screen however the task was started. Without the package, which the
        // launch intent names and the launcher's does not, the intent is the launcher's own, so the
        // launcher's icon brings back a task that the notification started.
        packageManager.getLaunchIntentForPackage(packageName)?.let {
            it.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            it.setPackage(null)
            builder.setSessionActivity(
                PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE),
            )
        }
        val session = builder.build()
        this.session = session
        // Media3 adds a session to the service, and so shows its notification and puts the service
        // in the foreground while it plays, only when a controller binds or a media button arrives.
        // Playing from the app's own screen does neither, so it is added here.
        addSession(session)
        scope.launch {
            val recording =
                player.state
                    .map { it.recording == RecordingState.InProgress }
                    .distinctUntilChanged()
            // With the languages, as the buttons' names are in the one they were made in.
            combine(recording, playback.alarms.ringing, app.languages) { records, ringing, _ ->
                    notificationButtons(app, records, ringing)
                }
                .collect { session.setMediaButtonPreferences(it) }
        }
        scope.launch {
            app.languages.collect {
                notificationProvider.nameChannel()
                playback.sessionPlayer.languageChanged()
                // Media3 names Play and Pause only as it posts the notification, which it does by
                // itself only when the texts above differ between the two languages.
                triggerNotificationUpdate()
            }
        }
        scope.launch {
            player.state
                .map { it.item != null }
                .distinctUntilChanged()
                .drop(1)
                .filter { loaded -> !loaded }
                .collect { stop() }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /**
     * Any app can start the service, with extras of its own making. An extra that cannot be read,
     * such as one of a class the app does not have, throws where Media3 reads it, and would crash
     * the app. An intent with one is ignored, with the answer Media3 gives an intent it has no use
     * for.
     *
     * Any app can also start it in the foreground with nothing for it to do. Android then ends the
     * app unless the service goes into the foreground within seconds, which Media3 does only for
     * something to play. So when, after the start, the service is not in the foreground and the
     * player neither plays nor tries to, the service answers the start ([answerForegroundStart]).
     * Unless the player plays or tries to, the service then stops if nothing is loaded, or if a
     * stop was refused for this start.
     */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        val answer =
            if (intent?.extras?.let(::readable) == false) START_STICKY
            else super.onStartCommand(intent, flags, startId)
        val player = playback.radioPlayer
        if (player.wantsToPlay.value) {
            stopRefused = false
        } else {
            if (!inForeground()) answerForegroundStart()
            if (stopRefused || player.state.value.item == null) stop()
        }
        return answer
    }

    /**
     * Whether Android has the service in the foreground. Neither of the plainer answers holds once
     * Media3 has taken the service out of the foreground, 10 minutes after a pause: Media3's
     * `isPlaybackOngoing` stays true, and Android 10's `getForegroundServiceType` keeps the type.
     */
    private fun inForeground(): Boolean =
        @Suppress("DEPRECATION") // Still returns the caller's own services, all this needs.
        getSystemService(ActivityManager::class.java).getRunningServices(Int.MAX_VALUE).any {
            it.service == ComponentName(this, javaClass) && it.foreground
        }

    /**
     * Goes into the foreground with a notification that is never shown and out again at once, as a
     * start in the foreground requires. The service cannot tell whether it was started in the
     * foreground. If it was not, Android 12 and later may refuse the foreground from the
     * background, and nothing then waits for it.
     */
    private fun answerForegroundStart() {
        try {
            val channel = notificationProvider.notificationChannelInfo
            val manager = getSystemService(NotificationManager::class.java)
            Util.ensureNotificationChannel(manager, channel.id, channel.name)
            val hidden =
                NotificationCompat.Builder(this, channel.id)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setVisibility(NotificationCompat.VISIBILITY_SECRET)
                    .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED)
                    .build()
            Util.setForegroundServiceNotification(
                this,
                ANSWER_NOTIFICATION_ID,
                hidden,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                "mediaPlayback",
            )
            Util.stopForeground(this, /* removeNotification= */ true)
        } catch (_: IllegalStateException) {
            // Refused from the background: ForegroundServiceStartNotAllowedException.
        }
    }

    /**
     * Stops the service unless Android has received a start the service has not seen yet. Any app
     * can start the service in the foreground at any moment, and Android ends an app whose service
     * stops while such a start waits for it to go into the foreground. So each stop names the last
     * start seen, which Android refuses once a later one has arrived; the stop is then made again
     * when that start arrives, unless the player plays or tries to by then ([onStartCommand]).
     *
     * Its notification stays the foreground service's until Media3 removes it, as when it finds
     * nothing loaded or the session is released, by leaving the foreground with it. Media3's
     * `pauseAllPlayersAndStopSelf` would first post the notification again out of the foreground,
     * while the service is still in it, and its view of the player may still hold the station;
     * Media3 cancels it moments later. Android ignores an app's cancel of a foreground service's
     * notification, and takes that mark off only a moment after the service leaves the foreground,
     * so the notification could stay behind, with nothing to play.
     */
    private fun stop() {
        stopRefused = !stopSelfResult(lastStartId)
    }

    /**
     * The app was swiped away from recent apps. Playback goes on while the player plays or tries
     * to, as when it connects, waits for the network or is held by a call; otherwise the service
     * stops, and playback and any recording stop with it. Media3's own stops unless the player
     * plays at that moment. An alarm that rings goes on, also with the phone's alarm sound while
     * its station has failed.
     *
     * Android tells the same of the ringing alarm's page, a task of its own that closes as the
     * alarm ends. The app was not swiped away then: what is loaded stays, as however else the alarm
     * ends.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (rootIntent?.action in RINGING_PAGE_ACTIONS) return
        if (!playback.radioPlayer.wantsToPlay.value && playback.alarms.ringing.value == null) stop()
    }

    override fun onDestroy() {
        scope.cancel()
        playback.radioPlayer.stop()
        session?.release()
        session = null
        super.onDestroy()
    }
}

/** What opens the ringing alarm's page, and so is the action of its task. */
private val RINGING_PAGE_ACTIONS = setOf(ACTION_SHOW_RINGING, ACTION_KEEP_LISTENING)

/** The notification of [PlaybackService.answerForegroundStart], apart from Media3's own. */
internal const val ANSWER_NOTIFICATION_ID = 2001

/**
 * Whether every value in [extras] can be read, and when [nested], every value in the bundles inside
 * it, such as the extras of a notification action. Android 10 to 12 read a bundle's values all at
 * once, later versions each one as it is asked for; this asks for each.
 */
private fun readable(extras: Bundle, nested: Boolean = true): Boolean =
    try {
        extras.keySet().all { key ->
            @Suppress("DEPRECATION") val value = extras.get(key)
            !nested || value !is Bundle || readable(value, nested = false)
        }
    } catch (_: RuntimeException) {
        false
    }

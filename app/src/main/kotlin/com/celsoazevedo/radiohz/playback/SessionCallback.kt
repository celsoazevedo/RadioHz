package com.celsoazevedo.radiohz.playback

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.StationRepository
import com.celsoazevedo.radiohz.data.validation.stationIdOrNull
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.google.common.util.concurrent.SettableFuture
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Decides what each controller of the media session may do (docs/playback.md, the media session and
 * other apps). Media3's defaults stand: the system, apps allowed to control media and the app
 * itself get the player's commands; any other app gets read-only access. Only the media
 * notification gets the two buttons of its own, Stop recording and Close. The notification's own
 * buttons never reach the session: [NotificationProvider] checks their token and carries them out.
 * They reach the session from the system's media controls, from Android 13, which send them in the
 * notification's name. An item may be set only by a station ID that is in the database; the address
 * or any other part of the request is never used.
 */
@OptIn(UnstableApi::class)
internal class SessionCallback(
    private val player: ExoRadioPlayer,
    private val alarm: AlarmControls,
    private val stations: StationRepository,
    private val scope: CoroutineScope,
) : MediaSession.Callback {
    override fun onConnectAsync(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
    ): ListenableFuture<MediaSession.ConnectionResult> {
        val result = MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
        if (session.isMediaNotificationController(controller)) {
            result.setAvailableSessionCommands(
                MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                    .add(STOP_RECORDING)
                    .add(CLOSE)
                    .add(SNOOZE)
                    .add(STOP_ALARM)
                    .build(),
            )
        }
        return Futures.immediateFuture(result.build())
    }

    override fun onCustomCommand(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        customCommand: SessionCommand,
        args: Bundle,
    ): ListenableFuture<SessionResult> {
        if (customCommand !in NOTIFICATION_COMMANDS) {
            return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
        }
        // Media3 gives the notification's commands to any controller whose package name is the
        // system's user interface, and below Android 13 Android passes on whatever name a
        // controller gives. There the system never sends them to the session, so one that does is
        // not the system.
        if (Build.VERSION.SDK_INT < 33) {
            return Futures.immediateFuture(SessionResult(SessionError.ERROR_PERMISSION_DENIED))
        }
        carryOut(customCommand, player, alarm)
        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
    }

    /**
     * One station, by an ID that is in the database, or nothing. A station whose row cannot be
     * read, as in a damaged database, is refused too, so that the request is always answered.
     */
    override fun onSetMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        val stationId =
            mediaItems.singleOrNull()?.mediaId?.let(::stationIdOrNull) ?: return refused()
        return scope.future {
            if (stations.station(stationId).first() == null) {
                throw UnsupportedOperationException("Not a stored station")
            }
            val item = MediaItem.Builder().setMediaId(stationId).build()
            MediaSession.MediaItemsWithStartPosition(listOf(item), 0, C.TIME_UNSET)
        }
    }

    /** One thing plays at a time: nothing is added to it. */
    override fun onAddMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: List<MediaItem>,
    ): ListenableFuture<List<MediaItem>> = refused()

    private fun <T> refused(): ListenableFuture<T> =
        Futures.immediateFailedFuture(UnsupportedOperationException("Only stored stations play"))
}

/**
 * A future of what [block] gives, run in this scope: it takes the value [block] returns, or the
 * failure it throws. Cancelling the future cancels [block].
 */
internal fun <T> CoroutineScope.future(block: suspend () -> T): ListenableFuture<T> {
    val result = SettableFuture.create<T>()
    val job = launch {
        try {
            result.set(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            result.setException(e)
        }
    }
    result.addListener({ if (result.isCancelled) job.cancel() }, MoreExecutors.directExecutor())
    return result
}

/** The notification's Stop recording, shown while recording. */
internal val STOP_RECORDING =
    SessionCommand("com.celsoazevedo.radiohz.STOP_RECORDING", Bundle.EMPTY)

/** The notification's Close, which does what Exit does. */
internal val CLOSE = SessionCommand("com.celsoazevedo.radiohz.CLOSE", Bundle.EMPTY)

/** While an alarm rings, the notification's Snooze, which rings it again after its snooze. */
internal val SNOOZE = SessionCommand("com.celsoazevedo.radiohz.SNOOZE", Bundle.EMPTY)

/** While an alarm rings, the notification's Stop, which ends the ringing. */
internal val STOP_ALARM = SessionCommand("com.celsoazevedo.radiohz.STOP_ALARM", Bundle.EMPTY)

/** The notification's own buttons, which carry [NOTIFICATION_TOKEN]. */
private val NOTIFICATION_COMMANDS = listOf(STOP_RECORDING, CLOSE, SNOOZE, STOP_ALARM)

/** Does what the notification's [command] says. */
private fun carryOut(command: SessionCommand, player: ExoRadioPlayer, alarm: AlarmControls) =
    when (command) {
        STOP_RECORDING -> player.stopRecording()
        SNOOZE -> alarm.snooze()
        STOP_ALARM -> alarm.stop()
        else -> player.exit()
    }

/**
 * Made once per process and known only to it: the notification's own Stop recording and Close carry
 * it, and are refused without it (docs/playback.md, the media session and other apps). It is never
 * in [STOP_RECORDING] or [CLOSE], which every controller of the session is given, and which the
 * platform's media session shows to any app that holds its token.
 */
private val NOTIFICATION_TOKEN = UUID.randomUUID().toString()

private const val TOKEN_KEY = "com.celsoazevedo.radiohz.TOKEN"

/**
 * The media notification: Media3's own, whose Stop recording and Close send [NOTIFICATION_TOKEN].
 * Media3 gives a notification action to [handleCustomCommand] before it would send it to the
 * session; this carries out Stop recording and Close that have the token, on [player], and refuses
 * those that lack it, as from another app that started the exported service with a notification
 * action of its own making. So neither reaches the session from here. Android 13 and later show the
 * buttons from the media session instead, and send them to the session as the system's own
 * commands.
 */
@OptIn(UnstableApi::class)
internal class NotificationProvider(
    private val context: Context,
    private val player: ExoRadioPlayer,
    private val alarm: AlarmControls,
) : MediaNotification.Provider {
    /**
     * Media3's notification, whose text is the session's second line, which is never empty
     * ([SessionPlayer]).
     */
    private val default =
        DefaultMediaNotificationProvider(
                context,
                { DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID },
                DefaultMediaNotificationProvider.DEFAULT_CHANNEL_ID,
                R.string.playback_notification_channel,
            )
            .apply { setSmallIcon(R.drawable.ic_notification) }

    override fun createNotification(
        mediaSession: MediaSession,
        mediaButtonPreferences: ImmutableList<CommandButton>,
        actionFactory: MediaNotification.ActionFactory,
        onNotificationChangedCallback: MediaNotification.Provider.Callback,
    ): MediaNotification =
        default.createNotification(
            mediaSession,
            mediaButtonPreferences,
            TokenActions(actionFactory),
            onNotificationChangedCallback,
        )

    override fun handleCustomCommand(
        session: MediaSession,
        action: String,
        extras: Bundle,
    ): Boolean {
        val command = NOTIFICATION_COMMANDS.find { it.customAction == action } ?: return false
        if (extras.getString(TOKEN_KEY) == NOTIFICATION_TOKEN) carryOut(command, player, alarm)
        return true
    }

    /**
     * Creates the notification's channel, as Media3 does, or gives the one there is its name in the
     * language of the app's text now: Media3 leaves a channel that exists as it is.
     */
    fun nameChannel() =
        context
            .getSystemService(NotificationManager::class.java)
            .createNotificationChannel(
                NotificationChannel(
                    notificationChannelInfo.id,
                    notificationChannelInfo.name,
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )

    override fun getNotificationChannelInfo(): MediaNotification.Provider.NotificationChannelInfo =
        default.notificationChannelInfo

    /** Media3's actions, with [NOTIFICATION_TOKEN] in those of Stop recording and Close. */
    private inner class TokenActions(private val actions: MediaNotification.ActionFactory) :
        MediaNotification.ActionFactory by actions {
        override fun createCustomActionFromCustomCommandButton(
            mediaSession: MediaSession,
            customCommandButton: CommandButton,
        ): NotificationCompat.Action {
            val command = customCommandButton.sessionCommand
            if (command == null || command !in NOTIFICATION_COMMANDS) {
                return actions.createCustomActionFromCustomCommandButton(
                    mediaSession,
                    customCommandButton,
                )
            }
            return actions.createCustomAction(
                mediaSession,
                IconCompat.createWithResource(context, customCommandButton.iconResId),
                customCommandButton.displayName,
                command.customAction,
                Bundle().apply { putString(TOKEN_KEY, NOTIFICATION_TOKEN) },
            )
        }

        override fun createNotificationDismissalIntent(mediaSession: MediaSession): PendingIntent =
            actions.createNotificationDismissalIntent(mediaSession)
    }
}

/**
 * The notification's own buttons: Stop recording while [recording], and Close; while an alarm is
 * [ringing], Stop, and Snooze while it is offered, in their place.
 */
@OptIn(UnstableApi::class)
internal fun notificationButtons(
    context: Context,
    recording: Boolean,
    ringing: RingingAlarm? = null,
): List<CommandButton> =
    if (ringing != null) {
        listOfNotNull(
            CommandButton.Builder(CommandButton.ICON_UNDEFINED)
                .setCustomIconResId(R.drawable.ic_snooze)
                .setDisplayName(context.getString(R.string.alarms_snooze))
                .setSessionCommand(SNOOZE)
                .setSlots(CommandButton.SLOT_BACK)
                .build()
                .takeIf { ringing.canSnooze },
            CommandButton.Builder(CommandButton.ICON_UNDEFINED)
                .setCustomIconResId(R.drawable.ic_alarm_off)
                .setDisplayName(context.getString(R.string.stop))
                .setSessionCommand(STOP_ALARM)
                .setSlots(CommandButton.SLOT_FORWARD)
                .build(),
        )
    } else
        listOfNotNull(
            if (recording) {
                CommandButton.Builder(CommandButton.ICON_UNDEFINED)
                    .setCustomIconResId(R.drawable.ic_stop_recording)
                    .setDisplayName(context.getString(R.string.stop_recording))
                    .setSessionCommand(STOP_RECORDING)
                    .setSlots(CommandButton.SLOT_BACK)
                    .build()
            } else {
                null
            },
            CommandButton.Builder(CommandButton.ICON_UNDEFINED)
                .setCustomIconResId(R.drawable.ic_close)
                .setDisplayName(context.getString(R.string.playback_close))
                .setSessionCommand(CLOSE)
                .setSlots(CommandButton.SLOT_FORWARD)
                .build(),
        )

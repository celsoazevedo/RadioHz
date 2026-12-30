package com.celsoazevedo.radiohz.playback.cast

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import androidx.mediarouter.media.MediaRouterParams
import com.google.android.gms.cast.Cast
import com.google.android.gms.cast.CastDevice as GoogleCastDevice
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.HlsSegmentFormat
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.SessionProvider
import com.google.android.gms.cast.framework.SessionTransferCallback
import com.google.android.gms.cast.framework.media.CastMediaOptions
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.common.api.PendingResult
import com.google.android.gms.common.images.WebImage
import java.io.IOException
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Casting with Google's Cast library, as a build for the Play Store would. */
fun createCastOutput(context: Context, scope: CoroutineScope): CastOutput =
    GoogleCastOutput(context, scope)

/** Google's library reads its options from this class, named in the manifest. */
class CastOptionsProvider : OptionsProvider {
    override fun getCastOptions(context: Context): CastOptions =
        CastOptions.Builder()
            .setReceiverApplicationId(
                CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID,
            )
            // The app's own media session and notification show casting; the library makes none.
            .setCastMediaOptions(
                CastMediaOptions.Builder()
                    .setMediaSessionEnabled(false)
                    .setNotificationOptions(null)
                    .build(),
            )
            .setStopReceiverApplicationWhenEndingSession(true)
            // The player would not know the station a session of an earlier process plays.
            .setResumeSavedSession(false)
            // Android's output menu offers the phone while casting; moved there, the station plays
            // on there, as Google asks of an audio app (GoogleCastOutput's transfers).
            .setRemoteToLocalEnabled(true)
            .build()

    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}

private class GoogleCastOutput(private val context: Context, private val scope: CoroutineScope) :
    CastOutput {
    private val mutableState = MutableStateFlow(CastState())
    override val state: StateFlow<CastState> = mutableState.asStateFlow()
    private val mutableDevices = MutableStateFlow(emptyList<CastDevice>())
    override val devices: StateFlow<List<CastDevice>> = mutableDevices.asStateFlow()

    private val router = MediaRouter.getInstance(context)
    private val selector =
        MediaRouteSelector.Builder()
            .addControlCategory(
                CastMediaControlIntent.categoryForCast(
                    CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID,
                ),
            )
            .build()

    private var library: CastContext? = null
    private var preparing = false
    private var searching = false

    /** The session shown; null while the phone plays, and until one starts with a device chosen. */
    private var session: CastSession? = null

    /** The session's player, whose status is followed. */
    private var followed: RemoteMediaClient? = null

    /** Gives a device chosen up when no session starts. */
    private var starting: Job? = null

    /**
     * A device left before its session had started, or while it was out of reach: the library can
     * close the player there only once connected, so it is given a while to.
     */
    private class Leaving(val device: String, val session: CastSession?, val limit: Job)

    private var leaving: Leaving? = null

    private val commands =
        CastCommands(scope) { playback -> mutableState.update { it.copy(playback = playback) } }

    private val volume =
        CastVolume(scope, read = ::volumeNow, write = ::writeVolume) { level ->
            mutableState.update { it.copy(volume = level) }
        }

    init {
        // From Android 13 the library sets these itself, from its options.
        if (Build.VERSION.SDK_INT < 33) {
            router.routerParams =
                MediaRouterParams.Builder().setTransferToLocalEnabled(true).build()
        }
    }

    /**
     * Loads the library, which Google Play services holds, away from the main thread. Not before
     * the user first looks for a device: once loaded it may send Google statistics on its use, and
     * most people never cast. Until then, Android's output menu offers no Cast devices. Without
     * Google Play services it is tried again at each search.
     */
    private fun prepare() {
        if (library != null || preparing) return
        preparing = true
        CastContext.getSharedInstance(context, Dispatchers.IO.asExecutor())
            .addOnSuccessListener {
                castLog("Google's Cast library is ready")
                preparing = false
                library = it
                it.sessionManager.addSessionManagerListener(sessions, CastSession::class.java)
                it.addSessionTransferCallback(transfers)
                mutableState.update { now ->
                    if (now.failure == CastFailure.NotAvailable) CastState() else now
                }
                showDevices()
            }
            .addOnFailureListener {
                castLog("Google's Cast library is not available: $it")
                preparing = false
                if (searching) mutableState.value = CastState(failure = CastFailure.NotAvailable)
            }
    }

    private val routes =
        object : MediaRouter.Callback() {
            override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) {
                castLog("found ${route.forLog()}")
                showDevices()
            }

            override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) {
                showDevices()
                if (route.isSelected && session?.isConnected == true) showRoute()
            }

            override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) {
                castLog("gone ${route.forLog()}")
                showDevices()
            }
        }

    /**
     * Hears of the routes while the user looks for one, and of the one chosen: Android's router
     * selects a route only while someone listens.
     */
    private fun followRoutes() {
        val looking =
            MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY or
                MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN
        when {
            searching -> router.addCallback(selector, routes, looking)
            state.value.device != null || leaving != null -> router.addCallback(selector, routes, 0)
            else -> router.removeCallback(routes)
        }
    }

    private fun castRoutes() =
        router.routes.filter {
            !it.isDefault && !it.isBluetooth && it.isEnabled && it.matchesSelector(selector)
        }

    private fun MediaRouter.RouteInfo.device() = GoogleCastDevice.getFromBundle(extras)

    private fun MediaRouter.RouteInfo.toCastDevice() =
        device()?.toCastDevice() ?: castDevice(id, name, description)

    /** Not with the route's own description, which may say what the device plays. */
    private fun MediaRouter.RouteInfo.forLog() = device()?.toCastDevice()?.forLog() ?: name

    private fun GoogleCastDevice.toCastDevice() =
        castDevice(deviceId, friendlyName, modelName)
            .copy(hasScreen = hasCapability(GoogleCastDevice.CAPABILITY_VIDEO_OUT))

    private fun castDevice(id: String, name: String?, model: String?): CastDevice {
        val shownModel = castDeviceText(model)
        return CastDevice(
            id,
            castDeviceText(name) ?: shownModel ?: castDeviceText(id).orEmpty(),
            shownModel,
        )
    }

    private fun showDevices() {
        // One chosen before the library is there would never start.
        if (library == null) return
        mutableDevices.value =
            castRoutes().take(MOST_CAST_DEVICES).map { it.toCastDevice() }.distinctBy { it.id }
    }

    override fun search(on: Boolean) {
        if (on == searching) return
        searching = on
        followRoutes()
        if (!on) return
        castLog("search started")
        prepare()
        showDevices()
    }

    override fun choose(device: CastDevice) {
        val route = castRoutes().find { it.toCastDevice().id == device.id } ?: return
        if (state.value.device?.id == device.id) return
        castLog("chosen ${device.forLog()}")
        // Left while out of reach and chosen again, its session is still there to come back.
        val again = leaving?.takeIf { it.device == device.id }?.session
        stopLeaving()
        val before = session
        val waitedFor = state.value.device?.id
        forget()
        if (before != null) endSession() else if (waitedFor != null) leaveOnceStarted(waitedFor)
        expect(device, route)
        if (again == null) return route.select()
        begin(again, "taken up again")
        if (again.isConnected) connected(again, "is connected")
    }

    /** Shows [device] as connecting, and gives it up when no session with it starts. */
    private fun expect(device: CastDevice, route: MediaRouter.RouteInfo) {
        mutableState.value = CastState(device = device, address = route.device()?.inetAddress)
        followRoutes()
        starting = scope.launch {
            delay(START_LIMIT)
            castLog("session did not start in time")
            finish(CastFailure.CouldNotConnect)
            leaveOnceStarted(device.id)
            router.unselect(MediaRouter.UNSELECT_REASON_STOPPED)
        }
    }

    // Each callback names its session: one of a device left before, for another or for the phone,
    // may still come, and says nothing about the one shown.
    private val sessions =
        object : SessionManagerListener<CastSession> {
            override fun onSessionStarting(session: CastSession) {
                if (!isLeft(session)) begin(session, "starting")
            }

            override fun onSessionStarted(session: CastSession, sessionId: String) =
                connected(session, "started")

            override fun onSessionStartFailed(session: CastSession, error: Int) =
                over(session, error, started = false)

            override fun onSessionEnding(session: CastSession) {
                castLog("session ending")
            }

            override fun onSessionEnded(session: CastSession, error: Int) =
                over(session, error, started = true)

            override fun onSessionResuming(session: CastSession, sessionId: String) {
                if (!isLeft(session)) begin(session, "resuming")
            }

            override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) =
                connected(session, "resumed")

            override fun onSessionResumeFailed(session: CastSession, error: Int) =
                over(session, error, started = true)

            override fun onSessionSuspended(session: CastSession, reason: Int) {
                castLog("session suspended: code $reason")
                if (session !== this@GoogleCastOutput.session) return
                commands.suspended()
                volume.suspended()
                mutableState.update { it.copy(link = CastLink.Reconnecting) }
            }
        }

    private fun isLeft(one: CastSession) =
        leaving?.run { one === session || idOf(one) == device } == true

    /** A session that starts names its device, or else its route does. */
    private fun idOf(one: CastSession): String? =
        (one.castDevice ?: router.selectedRoute.device())?.deviceId

    private fun begin(next: CastSession, what: String) {
        castLog("session $what")
        if (next !== session) {
            stopLeaving()
            val waitedFor = session == null && state.value.device?.id == idOf(next)
            if (!waitedFor) {
                // Chosen in Android's output menu.
                forget()
                val device = next.castDevice?.toCastDevice() ?: router.selectedRoute.toCastDevice()
                mutableState.value = CastState(device = device)
            }
            starting?.cancel()
            session = next
            followRoutes()
            mutableState.update { it.copy(address = next.castDevice?.inetAddress ?: it.address) }
        }
        if (next.isSuspended || next.isResuming) {
            mutableState.update { it.copy(link = CastLink.Reconnecting) }
        }
    }

    private fun connected(next: CastSession, what: String) {
        if (isLeft(next)) {
            castLog("session $what, after the device was left")
            stopLeaving()
            if (library?.sessionManager?.currentCastSession === next) endSession()
            followRoutes()
            return
        }
        if (next !== session) begin(next, what) else castLog("session $what")
        unfollow()
        next.addCastListener(volumeListener)
        mutableState.update { it.copy(link = CastLink.Connected) }
        showRoute()
        volume.connected()
        // Another object each time the session is connected.
        val player = next.remoteMediaClient ?: return
        followed = player
        player.registerCallback(media)
        commands.connected(GooglePlayer(player))
    }

    private fun showRoute() {
        // Android's name for the route in use, by which its output menu knows the media session.
        val controller = router.selectedRoute.mediaRouteDescriptor?.routingControllerId
        mutableState.update { it.copy(routingControllerId = controller) }
        // A route says late whether its volume can be changed.
        if ((state.value.volume == null) != (volumeNow() == null)) volume.changed()
    }

    private fun over(one: CastSession, status: Int, started: Boolean) {
        val reason = library?.getCastReasonCodeForCastStatusCode(status) ?: 0
        val how = if (started) "session ended" else "session did not start"
        castLog("$how: status $status, reason $reason")
        if (leaving?.session === one) stopLeaving()
        if (one !== session) return followRoutes()
        // Android's output menu moves casting from one device to another: the next one's session is
        // about to start, and the station is to play on there.
        val route = router.selectedRoute
        val next = route.device()
        if (started && next != null && next.deviceId != state.value.device?.id) {
            forget()
            expect(next.toCastDevice(), route)
            return
        }
        finish(castFailureOf(started, status, reason))
    }

    private fun finish(failure: CastFailure?) {
        forget()
        mutableState.value = CastState(failure = failure, movedHere = movingHere && failure == null)
        movingHere = false
        followRoutes()
    }

    /**
     * Whether Android's output menu is moving casting to the phone: the session then ends, and the
     * station is to play on here (Google's Output Switcher guide, for an audio app). The library
     * says so before the session ends.
     */
    private var movingHere = false

    private val transfers =
        object : SessionTransferCallback() {
            override fun onTransferring(transferType: Int) {
                castLog("session moves, type $transferType")
                if (transferType == TRANSFER_TYPE_FROM_REMOTE_TO_LOCAL) movingHere = true
            }

            override fun onTransferFailed(transferType: Int, reason: Int) {
                castLog("session move failed, type $transferType: code $reason")
                movingHere = false
            }
        }

    /** Lets go of the session shown: nothing of it shows any more. */
    private fun forget() {
        starting?.cancel()
        starting = null
        unfollow()
        session = null
        commands.ended()
        volume.ended()
    }

    private fun unfollow() {
        session?.removeCastListener(volumeListener)
        followed?.unregisterCallback(media)
        followed = null
    }

    override fun leave() {
        val device = state.value.device ?: return
        val now = session
        finish(null)
        if (now?.isConnected == true) endSession() else leaveOnceStarted(device.id, now)
    }

    /** Closes the player on [device] once its session has started, or is back. */
    private fun leaveOnceStarted(device: String, session: CastSession? = null) {
        val limit = scope.launch {
            delay(LEAVE_LIMIT)
            castLog("device left: no answer in time")
            leaving = null
            if (state.value.device != null) return@launch
            endSession()
            router.unselect(MediaRouter.UNSELECT_REASON_STOPPED)
            followRoutes()
        }
        leaving = Leaving(device, session, limit)
        followRoutes()
    }

    private fun stopLeaving() {
        leaving?.limit?.cancel()
        leaving = null
    }

    /** Ends the library's session, and closes the player on the device. */
    private fun endSession() {
        library?.sessionManager?.endCurrentSession(true)
    }

    private val volumeListener =
        object : Cast.Listener() {
            override fun onVolumeChanged() = volume.changed()
        }

    private val media =
        object : RemoteMediaClient.Callback() {
            override fun onStatusUpdated() {
                followed?.mediaStatus?.let {
                    castLog(mediaStateForLog(it.playerState, it.idleReason, it.streamPosition))
                }
                commands.statusChanged()
            }
        }

    override fun load(media: CastMedia) = commands.load(media)

    override fun pause() = commands.pause()

    override fun stopMedia() = commands.stop()

    override fun setVolume(level: Float) {
        // Not known, or fixed.
        if (state.value.volume != null) volume.ask(level)
    }

    private fun writeVolume(level: Float) {
        try {
            session?.volume = level.toDouble()
        } catch (e: IOException) {
            castLog("volume not set: $e")
        } catch (e: IllegalStateException) {
            castLog("volume not set: $e")
        }
    }

    /** The device's volume; null when it cannot be changed. */
    private fun volumeNow(): Float? {
        if (router.selectedRoute.volumeHandling == MediaRouter.RouteInfo.PLAYBACK_VOLUME_FIXED) {
            return null
        }
        return try {
            session?.volume?.toFloat()?.takeIf { it.isFinite() }?.coerceIn(0f, 1f)
        } catch (_: IllegalStateException) {
            null
        }
    }

    private companion object {
        /** How long a device chosen has to start its session, a television in standby included. */
        val START_LIMIT = 30.seconds

        /** How long a device out of reach is waited for after it was left. */
        val LEAVE_LIMIT = 30.seconds
    }
}

/**
 * The player's [state], and why it is [idle], as the debug log writes them: in the names of
 * Google's library, as the app's own client does, or as a number where there is none. Then how far
 * into the stream it says it is, [positionMs]: one that moves on between two states has played.
 */
internal fun mediaStateForLog(state: Int, idle: Int, positionMs: Long): String {
    val stateName =
        when (state) {
            MediaStatus.PLAYER_STATE_UNKNOWN -> "UNKNOWN"
            MediaStatus.PLAYER_STATE_IDLE -> "IDLE"
            MediaStatus.PLAYER_STATE_PLAYING -> "PLAYING"
            MediaStatus.PLAYER_STATE_PAUSED -> "PAUSED"
            MediaStatus.PLAYER_STATE_BUFFERING -> "BUFFERING"
            MediaStatus.PLAYER_STATE_LOADING -> "LOADING"
            else -> "$state"
        }
    val idleName =
        when (idle) {
            MediaStatus.IDLE_REASON_NONE -> "NONE"
            MediaStatus.IDLE_REASON_FINISHED -> "FINISHED"
            MediaStatus.IDLE_REASON_CANCELED -> "CANCELED"
            MediaStatus.IDLE_REASON_INTERRUPTED -> "INTERRUPTED"
            MediaStatus.IDLE_REASON_ERROR -> "ERROR"
            else -> "$idle"
        }
    return "media state $stateName, idle reason $idleName, position ${positionMs / 1000} s"
}

/** The player on the device, as Google's library has it on one connection. */
private class GooglePlayer(private val client: RemoteMediaClient) : CastCommands.Player {
    override val status: CastCommands.Status?
        get() =
            client.mediaStatus?.let {
                CastCommands.Status(playbackOf(it), it.mediaInfo?.contentId)
            }

    override fun load(media: CastMedia, answered: (CastCommands.Answer) -> Unit) {
        castLog("load ${media.contentType} ${media.url}")
        client
            .load(
                MediaLoadRequestData.Builder()
                    .setMediaInfo(mediaInfoOf(media))
                    .setAutoplay(true)
                    .build(),
            )
            .then("load", answered)
    }

    override fun pause(answered: (CastCommands.Answer) -> Unit) =
        client.pause().then("pause", answered)

    override fun stop(answered: (CastCommands.Answer) -> Unit) =
        client.stop().then("stop", answered)

    override fun refresh(answered: (CastCommands.Answer) -> Unit) =
        client.requestStatus().then("status", answered)

    private fun PendingResult<RemoteMediaClient.MediaChannelResult>.then(
        what: String,
        answered: (CastCommands.Answer) -> Unit,
    ) = setResultCallback {
        castLog("$what answered: status ${it.status.statusCode}")
        answered(castAnswerOf(it.status.statusCode))
    }

    private fun playbackOf(status: MediaStatus): CastPlayback? =
        when (status.playerState) {
            MediaStatus.PLAYER_STATE_PLAYING -> CastPlayback.Playing
            MediaStatus.PLAYER_STATE_PAUSED -> CastPlayback.Paused
            MediaStatus.PLAYER_STATE_BUFFERING,
            MediaStatus.PLAYER_STATE_LOADING -> CastPlayback.Loading
            MediaStatus.PLAYER_STATE_IDLE ->
                when (status.idleReason) {
                    MediaStatus.IDLE_REASON_CANCELED,
                    MediaStatus.IDLE_REASON_INTERRUPTED -> CastPlayback.Idle
                    MediaStatus.IDLE_REASON_FINISHED -> CastPlayback.Ended
                    MediaStatus.IDLE_REASON_ERROR -> CastPlayback.Failed
                    else -> null
                }
            else -> null
        }
}

/**
 * [media] as Google's library is given it to load. HLS is told apart as audio by a music track's
 * details, whose line under the title is its artist ([CastMedia.audioToldApart]); the library has
 * no way to name the media's category.
 */
internal fun mediaInfoOf(media: CastMedia): MediaInfo {
    val audio = media.audioToldApart
    val kind = if (audio) MediaMetadata.MEDIA_TYPE_MUSIC_TRACK else MediaMetadata.MEDIA_TYPE_GENERIC
    val details =
        MediaMetadata(kind).apply {
            putString(MediaMetadata.KEY_TITLE, media.title)
            media.subtitle?.let {
                putString(MediaMetadata.KEY_SUBTITLE, it)
                if (audio) putString(MediaMetadata.KEY_ARTIST, it)
            }
            media.imageUrl?.let { addImage(WebImage(Uri.parse(it))) }
        }
    return MediaInfo.Builder(media.url)
        .setContentType(media.contentType)
        .setStreamType(MediaInfo.STREAM_TYPE_LIVE)
        .setHlsSegmentFormat(media.hlsSegments?.castName())
        .setMetadata(details)
        .build()
}

private fun HlsSegments.castName() =
    when (this) {
        HlsSegments.Aac -> HlsSegmentFormat.AAC
        HlsSegments.Mp3 -> HlsSegmentFormat.MP3
        HlsSegments.MpegTs -> HlsSegmentFormat.TS
        HlsSegments.Fmp4 -> HlsSegmentFormat.FMP4
    }

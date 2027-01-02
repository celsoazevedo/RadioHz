package com.celsoazevedo.radiohz.playback

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.LocaleList
import androidx.annotation.OptIn
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.session.MediaSessionService
import com.celsoazevedo.radiohz.data.DataGraph
import com.celsoazevedo.radiohz.data.DebugLog
import com.celsoazevedo.radiohz.data.StorageFailures
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.readAgainAfterStorageFailures
import com.celsoazevedo.radiohz.playback.cast.CombinedCastOutput
import com.celsoazevedo.radiohz.playback.cast.PhoneCastRelay
import com.celsoazevedo.radiohz.playback.cast.castSoundOf
import com.celsoazevedo.radiohz.playback.cast.createCastOutput
import com.celsoazevedo.radiohz.playback.cast.dlna.DlnaOutput
import com.celsoazevedo.radiohz.playback.cast.keepAwakeWhileCasting
import com.celsoazevedo.radiohz.playback.recording.MediaStoreRecorder
import com.celsoazevedo.radiohz.playback.recording.PhoneRecordingPlaces
import com.celsoazevedo.radiohz.playback.recording.Recorder
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.withContext

/**
 * Builds playback: the player the screens use and what the playback service needs. Creating the
 * graph builds the recorder, which starts recovering recordings a killed app left in progress, in
 * the background, then deletes those Keep recordings no longer keeps; each other part is built when
 * first used, on the main thread, and nothing starts the service until something plays. It gives
 * [alarms], which may ring before there is a graph, the app's data, and they are set for Android
 * again; their notifications follow the app's [languages]. [stationDetails] gives a station's
 * details as the player shows them under its name, with the stream's format once known, and
 * [playingOn] the line that names the Cast device, both for the media session ([SessionPlayer]).
 */
@OptIn(UnstableApi::class)
class PlaybackGraph
internal constructor(
    private val context: Context,
    private val data: DataGraph,
    internal val alarms: Alarms,
    languages: Flow<LocaleList>,
    private val playingOn: (String) -> String,
    private val stationDetails: (Station, StreamFormat?) -> String,
    castDetails: (Station) -> String?,
) {
    /**
     * Where the player, its messages and the media session's parts run: the main thread. A failure
     * of storage ends only the work it stopped ([StorageFailures]), as in [background].
     */
    private val scope = MainScope() + StorageFailures

    /** Where the recorder's disk work runs, in the background. */
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO + StorageFailures)

    /** The player's messages, which the recorder sends too. */
    internal val messages by lazy { PlayerMessages(data.settings, scope) }

    private val mediaStoreRecorder =
        MediaStoreRecorder(
            context,
            PhoneRecordingPlaces(context),
            data.recordings,
            { messages.send(it) },
            background,
            settings = data.settings.settings,
        )

    /** The recorder; building it starts the start-up recovery (docs/playback.md, recording). */
    internal val recorder: Recorder = mediaStoreRecorder

    private val recovery = mediaStoreRecorder.recover()

    /**
     * At start-up, after the recovery, whether Recording is on or off: the rows of recordings whose
     * file has gone from storage that is there are dropped (docs/playback.md, recovery and missing
     * files), then Keep recordings (docs/data.md, retention) deletes the saved recordings older
     * than it keeps with their files, through the recorder's delete, never the recording in
     * progress. Each failure leaves its work for the next start, and the other still runs.
     */
    private val retention = background.launch {
        untilNextStart { mediaStoreRecorder.removeMissing() }
        untilNextStart {
            mediaStoreRecorder.deleteNotKept(data.settings.settings.first().keepRecordings)
        }
    }

    /** Runs [work], leaving it for the next start when the index, a file or the settings fail. */
    private suspend fun untilNextStart(work: suspend () -> Unit) {
        try {
            work()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Nothing to tell: the next start tries again.
        }
    }

    /**
     * Returns once the start-up work on recordings has ended: their recovery, dropping the rows of
     * those whose file has gone, and deleting those Keep recordings no longer keeps. For tests only
     * ([com.celsoazevedo.radiohz.RadioHzGraph.awaitStartUpWork]).
     */
    internal suspend fun awaitStartUpWork() {
        recovery.join()
        retention.join()
    }

    private val builtPlayer = lazy {
        val streamClient = data.httpClients.streamClient()
        val connections = StreamConnections(streamClient)
        val loadControl = StationLoadControl()
        val relay = PhoneCastRelay(context)
        val exo = buildExoPlayer(context, recorder, connections, loadControl, relay)
        // Buffer before playing applies from Media3's next start (docs/playback.md, live
        // behaviour).
        scope.launch {
            data.settings.settings
                .map { it.bufferBeforePlaying }
                .distinctUntilChanged()
                .readAgainAfterStorageFailures()
                .collect { loadControl.startAfterMs = it.millis }
        }
        val cast =
            CombinedCastOutput(
                listOf(createCastOutput(context, scope), DlnaOutput(context, scope)),
                scope,
            )
        val player =
            ExoRadioPlayer(
                exo = exo,
                clock = Clock.DEFAULT,
                stations = data.stations,
                stationEdits = data.stationEdits,
                recordings = data.recordings,
                listening =
                    ListeningHistory(
                        data.history,
                        data.stations,
                        data.settings.settings.map { it.history }.readAgainAfterStorageFailures(),
                        exo::streamPositionUs,
                        Clock.DEFAULT,
                        scope,
                    ),
                recorder = recorder,
                continueAfterPause =
                    data.settings.settings
                        .map { it.continueAfterPause }
                        .distinctUntilChanged()
                        .readAgainAfterStorageFailures(),
                playerMessages = messages,
                resolver = StreamResolver(streamClient),
                online = data.online,
                network = data.network,
                keepTrying =
                    data.settings.settings
                        .map { it.keepTrying }
                        .distinctUntilChanged()
                        .readAgainAfterStorageFailures(),
                songArtwork =
                    data.settings.settings
                        .map(::songArtworkChoiceOf)
                        .distinctUntilChanged()
                        .readAgainAfterStorageFailures(),
                unmetered = data.unmetered,
                connections = connections,
                setStationInUse = { data.stationInUse = it },
                startService = {
                    try {
                        context.startService(Intent(context, PlaybackService::class.java))
                    } catch (_: IllegalStateException) {
                        // Android refuses to start a service from the background. Playing is
                        // asked for from there through the media session, whose service runs, or
                        // on the Cast device after a long pause, when the service may have ended:
                        // the station then plays there without the notification.
                    }
                },
                newAudioSession = { Util.generateAudioSessionId(context) },
                // An alarm that rings with the phone's sound alone is nothing to the player.
                onExit = {
                    alarms.stop()
                    context.getSystemService(ActivityManager::class.java).appTasks.forEach {
                        it.finishAndRemoveTask()
                    }
                },
                scope = scope,
                cast = cast,
                castOn =
                    data.settings.settings
                        .map { it.cast }
                        .distinctUntilChanged()
                        .readAgainAfterStorageFailures(),
                relay = relay,
                castDetails = castDetails,
                castPicture = { artwork.jpeg(it) },
                castThroughPhone =
                    data.settings.settings
                        .map { it.castThroughPhone }
                        .distinctUntilChanged()
                        .readAgainAfterStorageFailures(),
                castSound =
                    data.settings.settings
                        .map(::castSoundOf)
                        .distinctUntilChanged()
                        .readAgainAfterStorageFailures(),
            )
        keepAwakeWhileCasting(context, cast.state, scope)
        scope.launch { logPlayerStates(player.state) }
        keepAwakeWhileReconnecting(context, player.awakeUntilMs, Clock.DEFAULT, scope)
        // Recording switched off stops a recording in progress, keeping its file
        // (docs/features/settings-and-menu.md, settings).
        scope.launch {
            data.settings.settings
                .map { it.recording }
                .distinctUntilChanged()
                .readAgainAfterStorageFailures()
                .collect { if (!it) player.stopRecording() }
        }
        player
    }

    internal val radioPlayer by builtPlayer

    val player: RadioPlayer
        get() = radioPlayer

    /**
     * The check of a stream address before a station the user adds is saved, through the stream
     * client and the player's playlist handling, apart from the player.
     */
    val streamCheck: StreamCheck by lazy { HttpStreamCheck(data.httpClients.streamClient()) }

    internal val sessionPlayer by lazy {
        SessionPlayer(context, radioPlayer, artwork, scope, playingOn, stationDetails)
    }

    internal val sessionCallback by lazy {
        SessionCallback(radioPlayer, alarms, data.stations, scope)
    }

    init {
        alarms.connect(
            AlarmSources(
                data.alarms,
                data.settings.settings.map { it.alarms }.distinctUntilChanged(),
                data.stations,
                player = { radioPlayer },
                playerIfBuilt = { if (builtPlayer.isInitialized()) radioPlayer else null },
                scope,
            ),
        )
        scope.launch { languages.collect { alarms.languageChanged() } }
    }

    val alarmControls: AlarmControls
        get() = alarms

    internal val artwork by lazy {
        StationArtwork(context, data.stations, data.logos.imageLoader, scope)
    }

    /**
     * How long Media3 keeps the service in the foreground after a pause or an error, read when the
     * service is created (docs/playback.md, the player and its service: 10 minutes). Emulator tests
     * shorten it to reach what follows in seconds.
     */
    internal var foregroundTimeoutMs = MediaSessionService.DEFAULT_FOREGROUND_SERVICE_TIMEOUT_MS

    /**
     * Stops playback's background work and returns once what can be waited for has ended; the graph
     * is unusable after. For tests only, through RadioHzGraph's (GraphSeamRuleTest). The player's
     * coroutines run on the main thread, which may be the caller's own, blocked while it waits (as
     * under Robolectric), so they are cancelled and not waited for. The player, if built, is
     * released on the main thread, which ends Media3's threads. The recorder's disk work is
     * cancelled and waited for.
     */
    internal suspend fun stopBackgroundWork() {
        scope.cancel()
        if (builtPlayer.isInitialized()) {
            withContext(Dispatchers.Main.immediate) { radioPlayer.release() }
        }
        background.coroutineContext.job.cancelAndJoin()
    }
}

/**
 * Adds each change of the player's status, what it has loaded and its recording to the debug log,
 * while the log is on (docs/features/settings-and-menu.md, the debug log): "player: Playing,
 * station Harbour Jazz (its ID), recording InProgress".
 */
internal suspend fun logPlayerStates(states: Flow<PlayerState>): Nothing =
    DebugLog.on.collectLatest { on ->
        if (!on) return@collectLatest
        states.map(::logLine).distinctUntilChanged().collect { DebugLog.add("player: $it") }
    }

private fun logLine(state: PlayerState): String {
    val item =
        when (val item = state.item) {
            null -> "nothing loaded"
            is PlayerItem.LiveStation -> "station ${item.station.name} (${item.station.id})"
            is PlayerItem.SavedRecording ->
                "saved recording of ${item.station.name} (${item.station.id})"
        }
    return "${state.status}, $item, recording ${state.recording}"
}

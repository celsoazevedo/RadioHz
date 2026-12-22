package com.celsoazevedo.radiohz.playback

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSessionService
import com.celsoazevedo.radiohz.data.DataGraph
import com.celsoazevedo.radiohz.data.StorageFailures
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.readAgainAfterStorageFailures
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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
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
 * first used, on the main thread, and nothing starts the service until something plays.
 * [stationDetails] gives a station's details as the player shows them under its name, with the
 * stream's format once known, for the media session ([SessionPlayer]).
 */
@OptIn(UnstableApi::class)
class PlaybackGraph(
    private val context: Context,
    private val data: DataGraph,
    private val stationDetails: (Station, StreamFormat?) -> String,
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
        val exo = buildExoPlayer(context, recorder, connections, loadControl)
        // Buffer before playing applies from Media3's next start (docs/playback.md, live
        // behaviour).
        scope.launch {
            data.settings.settings
                .map { it.bufferBeforePlaying }
                .distinctUntilChanged()
                .readAgainAfterStorageFailures()
                .collect { loadControl.startAfterMs = it.millis }
        }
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
                connections = connections,
                setStationInUse = { data.stationInUse = it },
                startService = {
                    try {
                        context.startService(Intent(context, PlaybackService::class.java))
                    } catch (_: IllegalStateException) {
                        // Android refuses to start a service from the background. Playing is
                        // asked for from the background only through the media session, whose
                        // service runs.
                    }
                },
                closeScreens = {
                    context.getSystemService(ActivityManager::class.java).appTasks.forEach {
                        it.finishAndRemoveTask()
                    }
                },
                scope = scope,
            )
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
        SessionPlayer(context, radioPlayer, scope, stationDetails)
    }

    internal val sessionCallback by lazy {
        SessionCallback(radioPlayer, alarmRinger, data.stations, scope)
    }

    val alarmControls: AlarmControls by lazy { TODO("The alarms' ringing") }

    private val alarmScheduler = AlarmScheduler(context)

    /** Rings the alarm, through the player. */
    internal val alarmRinger by lazy {
        AlarmRinger(context, radioPlayer, data.settings, ::scheduleAlarm, scope)
    }

    /**
     * Sets Android's alarm clock again for the alarm as stored: after the phone starts, the time or
     * time zone changes, the app is updated or the exact alarm permission is granted, and after a
     * ring. Each change of the alarm, an import's among them, sets it too ([followAlarm]).
     */
    internal fun scheduleAlarm() {
        scope.launch { alarmScheduler.schedule(data.settings.settings.first().alarm) }
    }

    /**
     * At each start of the process and each change of the alarm, sets Android's alarm clock for it
     * and tells the data layer which station it plays, which the sweep of unused stations spares.
     * An alarm whose station has gone, as when the user deleted a station they added, is turned
     * off.
     */
    private val followAlarm = scope.launch {
        val alarms =
            data.settings.settings
                .map { it.alarm }
                .distinctUntilChanged()
                .readAgainAfterStorageFailures()
        launch {
            alarms.collect {
                data.alarmStation = it.stationId?.takeIf { _ -> it.on }
                alarmScheduler.schedule(it)
            }
        }
        alarms
            .map { it.stationId?.takeIf { _ -> it.on } }
            .distinctUntilChanged()
            .collectLatest { id ->
                if (id == null) return@collectLatest
                data.stations.station(id).filter { it == null }.first()
                data.settings.update { it.copy(alarm = it.alarm.copy(on = false)) }
            }
    }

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

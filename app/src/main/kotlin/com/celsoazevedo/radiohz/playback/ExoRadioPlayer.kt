package com.celsoazevedo.radiohz.playback

import android.database.SQLException
import android.os.Looper
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.celsoazevedo.radiohz.data.RecordingRepository
import com.celsoazevedo.radiohz.data.StationEditRepository
import com.celsoazevedo.radiohz.data.StationRepository
import com.celsoazevedo.radiohz.data.isStorageFailure
import com.celsoazevedo.radiohz.data.model.ConvertedFormat
import com.celsoazevedo.radiohz.data.model.EditedStation
import com.celsoazevedo.radiohz.data.model.KeepTrying
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.data.songOf
import com.celsoazevedo.radiohz.data.validation.webAddressOrNull
import com.celsoazevedo.radiohz.playback.cast.CastFailure
import com.celsoazevedo.radiohz.playback.cast.CastLog
import com.celsoazevedo.radiohz.playback.cast.CastOutput
import com.celsoazevedo.radiohz.playback.cast.CastPlayback
import com.celsoazevedo.radiohz.playback.cast.CastRelay
import com.celsoazevedo.radiohz.playback.cast.CastState
import com.celsoazevedo.radiohz.playback.cast.castMediaOf
import com.celsoazevedo.radiohz.playback.cast.castRelayOf
import com.celsoazevedo.radiohz.playback.recording.Recorder
import com.celsoazevedo.radiohz.playback.recording.RecordingProgress
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl

/** The first wait before connecting again after a failure (docs/playback.md, live behaviour). */
internal const val FIRST_WAIT_MS = 1_000L

/** The longest wait between tries; the waits double from [FIRST_WAIT_MS] up to this. */
internal const val LONGEST_WAIT_MS = 30_000L

/**
 * Keep trying for's default: a station trying to connect for this long without sound stops with an
 * error. With Until you stop it, the player keeps the phone awake for its tries this long.
 */
internal const val GIVE_UP_AFTER_MS = 120_000L

/** The least time between two new connections for a change of the default network. */
internal const val NETWORK_SWITCH_EVERY_MS = 3_000L

/**
 * With Continue after a pause off, a recording ends once the player has waited this long for the
 * network (docs/playback.md, ending a recording). As long as History's continuation window, but a
 * rule of its own: it is counted on the elapsed real time, not the time of day, and a wait of
 * exactly this long ends the recording, where a gap of exactly the window continues a session.
 */
internal const val NETWORK_WAIT_ENDS_RECORDING_MS = 300_000L

/** How often History hears that sound goes on ("about once a minute"). */
internal const val HEARD_EVERY_MS = 60_000L

/**
 * After this long with sound on a connection and no song information, the station sends none
 * (docs/playback.md, song information).
 */
internal const val NO_SONG_INFO_AFTER_MS = 10_000L

/**
 * How long a station cast through the phone waits, once it sounds, for its picture, which the logo
 * store has already for a station seen on screen.
 */
internal const val PICTURE_WAIT_MS = 2_000L

/** How often the position in a saved recording is updated while it plays and is shown. */
internal const val POSITION_EVERY_MS = 250L

/** How often the sleep timer's time left is updated while it counts down and is shown. */
internal const val TICK_MS = 1_000L

/** The wait after one of [waitMs]: double, up to [LONGEST_WAIT_MS]. */
internal fun waitAfterMs(waitMs: Long): Long = (waitMs * 2).coerceAtMost(LONGEST_WAIT_MS)

/**
 * A stream's format as the player shows it (docs/playback.md, the player interface), from the
 * [format] of the audio track Media3 selected. AAC is AAC+ only where the stream says it is HE-AAC
 * (`mp4a.40.5` or `mp4a.40.29`); xHE-AAC and formats other than MP3, AAC, Vorbis, Opus and FLAC
 * have no label. The bitrate is the average the stream declares (an ICY stream's `icy-br`, an HLS
 * variant's `AVERAGE-BANDWIDTH`, an MP3 frame's own bitrate where the stream sends no ICY headers),
 * otherwise its peak (an HLS variant's `BANDWIDTH`), otherwise 0.
 */
@OptIn(UnstableApi::class)
internal fun streamFormatOf(format: Format): StreamFormat {
    val codec =
        when (format.sampleMimeType) {
            MimeTypes.AUDIO_MPEG -> StreamCodec.Mp3
            MimeTypes.AUDIO_AAC ->
                when (MimeTypes.getEncoding(MimeTypes.AUDIO_AAC, format.codecs)) {
                    C.ENCODING_AAC_HE_V1,
                    C.ENCODING_AAC_HE_V2 -> StreamCodec.AacPlus
                    C.ENCODING_AAC_XHE -> null
                    else -> StreamCodec.Aac
                }
            MimeTypes.AUDIO_VORBIS -> StreamCodec.Vorbis
            MimeTypes.AUDIO_OPUS -> StreamCodec.Opus
            MimeTypes.AUDIO_FLAC -> StreamCodec.Flac
            else -> null
        }
    val bitrate = listOf(format.averageBitrate, format.peakBitrate).firstOrNull { it > 0 } ?: 0
    return StreamFormat(codec, bitrate)
}

/**
 * The stream's format with the bitrate [measured] from its frames where neither the stream nor
 * radio-browser's [listed] bitrate gives one (docs/features/player.md, what it shows, item 3): a
 * declared bitrate always wins over a measured one, and 0 is none.
 */
internal fun StreamFormat.withMeasuredBitrate(listed: Int, measured: Int): StreamFormat =
    if (bitrate > 0 || listed > 0 || measured <= 0) this else copy(bitrate = measured)

/**
 * The player (docs/playback.md): one ExoPlayer, driven by the screens through [RadioPlayer] and by
 * the media session through [SessionPlayer]. Everything runs on the main thread, and the timers run
 * on [clock].
 *
 * A live station never resumes: Pause stops loading and Play connects again to the live stream. A
 * progressive stream that drops is opened again underneath while what is buffered plays
 * ([connections], [ReconnectingDataSource]), as it is when the phone's default network changes
 * ([network]). When a connection fails or ends otherwise, the player waits for the network if there
 * is none, and otherwise tries again after waits that double from 1 second to 30 seconds, moving
 * between the station's addresses until one gives sound. After Keep trying for without sound
 * ([keepTrying]) it stops with an error and refreshes the station's data once.
 *
 * @param stationEdits reads the station to play as its source has it, with the user's edit: the
 *   station shows as edited, while its song information is read with its source's name and website,
 *   which its stream sends (docs/data.md, station edits).
 * @param continueAfterPause Settings' Continue after a pause: off, the user's pause ends a
 *   recording; on, it holds it (docs/playback.md, ending a recording).
 * @param keepTrying Settings' Keep trying for.
 * @param setStationInUse tells the data layer which station is in use: the one loaded, or one
 *   chosen, from before its row is read.
 * @param startService starts the playback service, so that playing goes on outside the app.
 * @param onExit does what Exit does besides stopping the player.
 * @param cast where a station plays while a Cast device is chosen; a saved recording always plays
 *   on the phone.
 * @param relay sends the station on to the Cast device while [castThroughPhone], Settings' choice,
 *   is on; otherwise the device fetches the station itself.
 * @param castDetails the line a Cast device shows under a station's name.
 * @param castPicture the station's picture, a JPEG, that the [relay] serves beside the station.
 */
@OptIn(UnstableApi::class)
internal class ExoRadioPlayer(
    private val exo: ExoPlayer,
    private val clock: Clock,
    private val stations: StationRepository,
    private val stationEdits: StationEditRepository,
    private val recordings: RecordingRepository,
    private val listening: ListeningHistory,
    private val recorder: Recorder,
    continueAfterPause: Flow<Boolean>,
    private val playerMessages: PlayerMessages,
    private val resolver: StreamResolver,
    private val online: StateFlow<Boolean>,
    network: StateFlow<Long?>,
    keepTrying: Flow<KeepTrying>,
    private val connections: StreamConnections,
    private val setStationInUse: (String?) -> Unit,
    val startService: () -> Unit,
    private val onExit: () -> Unit,
    private val scope: CoroutineScope,
    override val cast: CastOutput? = null,
    private val relay: CastRelay? = null,
    castThroughPhone: Flow<Boolean> = emptyFlow(),
    private val castDetails: (Station) -> String? = { null },
    private val castPicture: suspend (Station) -> ByteArray? = { null },
) : RadioPlayer {
    private sealed interface Loaded {
        val item: PlayerItem
    }

    private class Live(val edited: EditedStation) : Loaded {
        val station = edited.shown
        override val item = PlayerItem.LiveStation(station)
    }

    private class Saved(val recording: Recording) : Loaded {
        override val item = PlayerItem.SavedRecording(recording)
    }

    /** Where a live station's connection is. */
    private enum class Phase {
        /** Paused, or nothing loaded: nothing loads. */
        Stopped,

        /** Finding the address, connecting, or playing. */
        Connecting,

        /** Waiting to try again after the connection failed or ended. */
        Waiting,

        /** Waiting for the phone to have a network. */
        Offline,

        /** Gave up after Keep trying for without sound: the error state. */
        Failed,
    }

    private val handler = clock.createHandler(Looper.getMainLooper(), null)
    private val mutableState = MutableStateFlow(PlayerState())
    private val mutableProgress = MutableStateFlow(PlayerProgress())
    private val mutableWantsToPlay = MutableStateFlow(false)
    private val mutableAwakeUntil = MutableStateFlow<Long?>(null)
    private val mutableSeeks =
        MutableSharedFlow<Long>(
            extraBufferCapacity = 1,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )

    override val state: StateFlow<PlayerState> = mutableState.asStateFlow()
    override val progress: StateFlow<PlayerProgress> = mutableProgress.asStateFlow()
    override val messages: StateFlow<Set<PlayerMessage>> = playerMessages.pending

    private var loaded: Loaded? = null

    /** The live station loaded, by its ID, whose row the player follows ([onStationRead]). */
    private val followed = MutableStateFlow<String?>(null)

    /**
     * Reading the row of what is to play, which then replaces what is loaded. Until it is read,
     * what is loaded stays as it is (docs/playback.md, the player interface).
     */
    private var loadJob: Job? = null

    /** The station whose row [loadJob] reads; null while it reads a recording's. */
    private var readingStation: String? = null

    /** Whether what [loadJob] reads plays once read; Pause during the read loads it paused. */
    private var playWhenRead = true

    /**
     * While one item replaces another, nothing is published: stopping the old one would show it,
     * for a moment, in another status.
     */
    private var replacing = false

    /** Where the sound of what is loaded comes out. */
    private enum class Output {
        Phone,

        /** On the Cast device, which fetches the station itself while Media3 is stopped. */
        Device,

        /** On the Cast device, from the phone: Media3 plays with its sound off, and [relay]. */
        Relay,
    }

    /** Casting, as the player last took it in ([onCast]). */
    private var castSeen = CastState()

    /** Settings' choice to cast through the phone, as last read. */
    private var throughPhone = false

    private val output
        get() =
            when {
                castSeen.device == null || loaded !is Live -> Output.Phone
                throughPhone -> Output.Relay
                else -> Output.Device
            }

    /**
     * Whether the device was given the station loaded, by this connection or, through the phone,
     * this start of [relay]: what it says until then is of what it played before.
     */
    private var given = false

    /** Whether the device said it is paused or stopped: playing after that is someone's doing. */
    private var pausedOnDevice = false

    /** Whether Media3 plays with its sound off ([applyOutput]). */
    private var silent = false

    /** Where [relay] serves the station, while it runs. */
    private var relayUrl: String? = null

    /** Gives the relay to the device, once the station's picture is ready. */
    private var relayGiving: Job? = null
    private var relayJob: Job? = null
    private var relayWaitMs = FIRST_WAIT_MS

    // A live station's connection.
    private var phase = Phase.Stopped
    private var addresses = emptyList<HttpUrl>()
    private var address = 0
    private var connectJob: Job? = null
    private var waitMs = FIRST_WAIT_MS
    private var startedByUser = false
    private var hadSound = false
    private var soundOnThisConnection = false
    private var soundReported = false
    private var song: SongState = SongState.NotKnownYet

    /** Where the song known came into the stream, its metadata's presentation time. */
    private var songTimeUs = C.TIME_UNSET

    /** The live station's stream format, once read; kept until another item is loaded. */
    private var streamFormat: StreamFormat? = null

    /** Trying again after a connection failed or ended, since the last sound. */
    private var retrying = false

    /** When the trying without sound began, on [clock]'s elapsed real time, while it counts. */
    private var tryingSinceMs: Long? = null

    /**
     * When Keep trying for runs out, or with Until you stop it the time the player keeps the phone
     * awake for its tries, on [clock]'s elapsed real time.
     */
    private var giveUpAtMs = 0L

    /** Settings' Keep trying for, as last read: null until the user stops it. */
    private var keepTryingMs: Long? = GIVE_UP_AFTER_MS

    /**
     * With Until you stop it, the player has tried for [GIVE_UP_AFTER_MS] without sound: it tries
     * only on its own timers, which stop while the phone sleeps, and when the network changes.
     */
    private var triedLong = false

    /** The phone's default network last seen, and when the connection last followed a change. */
    private var lastNetwork: Long? = null
    private var lastSwitchMs = Long.MIN_VALUE / 2

    /** When the wait for the network began, on [clock]'s elapsed real time. */
    private var offlineSinceMs = 0L

    /** Whether anything collects [progress]: its ticks run only then. */
    private var watched = false

    /** Settings' Continue after a pause, as last read: off until read, as by default. */
    private var holdOnPause = false

    private var sleepSet = false

    /** Whether the sleep timer counts through pauses, calls and the error state, as at a time. */
    private var sleepThroughPauses = false
    private var sleepCounting = false
    private var sleepHeldMs = 0L
    private var sleepEndsAtMs = 0L

    private val retry = Timer(::connect)
    private val giveUp = Timer(::triedTooLong)
    private val networkSwitch = Timer(::followNetwork)
    private val relayRetry = Timer(::startRelay)
    private val heard = Timer(::onHeard)
    private val noSongInfo = Timer(::onNoSongInfo)
    private val positionTick = Timer(::onPositionTick)
    private val secondTick = Timer(::onSecondTick)
    private val sleepEnd = Timer(::sleepEnded)
    private val longNetworkWait = Timer(::endRecordingAfterLongNetworkWait)

    private val exoListener =
        object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                val failed =
                    events.contains(Player.EVENT_PLAYER_ERROR) && player.playerError != null
                val ended =
                    events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED) &&
                        player.playbackState == Player.STATE_ENDED
                // A live stream that ends has dropped.
                if (loaded is Live && (failed || ended)) connectionFailed()
                // A saved recording that ends is paused, so that a seek from there stays paused.
                if (loaded is Saved && ended) exo.playWhenReady = false
                if (events.contains(Player.EVENT_TRACKS_CHANGED)) readStreamFormat()
                waitIfSilentOffline()
                giveRelay()
                publish()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) =
                if (output == Output.Phone) onSound(isPlaying) else onCastSound()

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                // Another app took audio focus for good, or the headphones were unplugged: as if
                // the user paused. The player's own changes are user requests.
                if (!playWhenReady && reason != Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) {
                    pause()
                }
            }

            override fun onMetadata(metadata: Metadata) {
                songText(metadata)?.let { onSongText(it, metadata.presentationTimeUs) }
            }
        }

    /**
     * While Media3 sleeps for offload it holds no wake lock, so the phone may sleep, and the
     * player's timers with it: as Media3 wakes, the state, the sleep timer's end with it, is worked
     * out again from the clock.
     */
    private val offloadListener =
        object : ExoPlayer.AudioOffloadListener {
            override fun onSleepingForOffloadChanged(isSleepingForOffload: Boolean) = publish()
        }

    init {
        exo.addListener(exoListener)
        exo.addAudioOffloadListener(offloadListener)
        scope.launch { online.collect(::onNetwork) }
        scope.launch { network.collect(::onDefaultNetwork) }
        scope.launch { keepTrying.collect(::onKeepTrying) }
        scope.launch { continueAfterPause.collect(::onContinueAfterPause) }
        cast?.let { cast -> scope.launch { cast.state.collect(::onCast) } }
        scope.launch { castThroughPhone.collect(::onThroughPhone) }
        scope.launch { recorder.state.collect { publish() } }
        scope.launch { recorder.measuredBitrate.collect { publish() } }
        scope.launch {
            followed.collectLatest { id ->
                if (id == null) return@collectLatest
                stationEdits
                    .station(id)
                    .catch { e ->
                        // A row that cannot be read leaves the station as it was loaded.
                        if (!isStorageFailure(e)) throw e
                    }
                    .collect { it?.let(::onStationRead) }
            }
        }
        // Immediate, so that progress is brought up to date as a collector subscribes, before the
        // main thread does anything else: a screen that opens shows the current values at once.
        scope.launch(Dispatchers.Main.immediate) {
            mutableProgress.subscriptionCount
                .map { it > 0 }
                .distinctUntilChanged()
                .collectLatest { collected ->
                    watched = collected
                    // Through the state, so that a screen that opens takes a sleep timer's end
                    // that passed while the phone slept, paused.
                    publish()
                    // The recorded time and size change as the recorder writes, once a second.
                    if (collected) recorder.progress.collect { updateProgress() }
                }
        }
    }

    /**
     * Whether the player plays or tries to: something is loaded, and it plays, connects,
     * reconnects, waits for the network or is held by a call. False when nothing is loaded, after
     * the user's pause, in the error state, and at the end of a saved recording. A call and the
     * user's pause both show as Paused in [state], so this is a flow of its own.
     */
    val wantsToPlay: StateFlow<Boolean> = mutableWantsToPlay.asStateFlow()

    private fun wantsToPlayNow(): Boolean =
        when (loaded) {
            null -> false
            is Live -> phase != Phase.Stopped && phase != Phase.Failed
            is Saved ->
                exo.playWhenReady &&
                    exo.playerError == null &&
                    exo.playbackState != Player.STATE_ENDED
        }

    /**
     * Until when, on [clock]'s elapsed real time, the processor must stay awake while the player
     * tries to reconnect; null when it need not (docs/playback.md, live behaviour). Between tries
     * the player stops Media3, which then releases its wake lock, and its timers stop while the
     * processor sleeps. It is set from the first failed connection, or with a Cast device from the
     * start, until sound, the error, a pause, the loss of the network or the end of what is loaded,
     * and is never later than the moment Keep trying for runs out, or with Until you stop it,
     * [GIVE_UP_AFTER_MS] after the trying began. The playback graph holds a wake lock by it.
     */
    val awakeUntilMs: StateFlow<Long?> = mutableAwakeUntil.asStateFlow()

    /**
     * Each seek in a saved recording, as the position it moved to, in milliseconds. A seek changes
     * nothing in [state], and while paused nothing else would tell the media session.
     */
    val seeks: SharedFlow<Long> = mutableSeeks.asSharedFlow()

    /** How far into a saved recording playback is, in milliseconds; 0 for a station. */
    val positionMs: Long
        get() = if (loaded is Saved) exo.currentPosition.coerceAtLeast(0) else 0

    override fun messageShown(message: PlayerMessage) = playerMessages.shown(message)

    override fun playStation(stationId: String) {
        if (reading() && readingStation == stationId) return play()
        if ((loaded as? Live)?.station?.id == stationId) {
            // The last choice wins: the item chosen before it is not loaded.
            stopReading()
            return play()
        }
        startStation(stationId)
    }

    override fun playRecording(recordingId: Long) {
        stopReading()
        read(station = null) {
            val recording =
                recordings.recordings.first().find { it.id == recordingId } ?: return@read
            if (!isRecordingAddress(recording.uri.toUri())) return@read
            replaceWith(Saved(recording))
            setStationInUse(null)
            // A saved recording has no sleep timer: one set on the station would pause it unseen.
            sleepSet = false
            if (playWhenRead) startService()
            prepare(MediaItem.fromUri(recording.uri))
            exo.playWhenReady = playWhenRead
            publish()
        }
    }

    override fun play() {
        // What is being read plays once read, and replaces what is loaded: Play leaves the read to
        // finish, and does not start what it replaces.
        if (reading()) {
            playWhenRead = true
            return
        }
        when (val item = loaded) {
            null -> Unit
            is Saved -> {
                startService()
                when (exo.playbackState) {
                    Player.STATE_IDLE -> prepare()
                    Player.STATE_ENDED -> exo.seekToDefaultPosition()
                    else -> Unit
                }
                exo.play()
            }
            is Live ->
                if (phase == Phase.Stopped || phase == Phase.Failed) startStation(item.station.id)
        }
    }

    override fun pause() {
        // What is being read is loaded paused: the last choice wins.
        playWhenRead = false
        when (loaded) {
            null -> Unit
            is Saved -> exo.pause()
            is Live -> {
                if (output != Output.Phone && given && active()) cast?.pause()
                stopForPause()
                publish()
            }
        }
    }

    /** Whether the live station plays or tries to. */
    private fun active() = phase != Phase.Stopped && phase != Phase.Failed

    /** The phone's part of a pause of the live station. */
    private fun stopForPause() {
        // Unless Continue after a pause is on, the user's pause ends a recording as Stop does,
        // with the frame playing now, so before the connection stops.
        if (!holdOnPause) recorder.stop()
        stopConnection()
        stopRelay()
        phase = Phase.Stopped
        if (output != Output.Phone) onCastSound()
    }

    override fun seekTo(position: Duration) {
        if (loaded !is Saved) return
        exo.seekTo(position.inWholeMilliseconds)
        mutableSeeks.tryEmit(positionMs)
        publish()
    }

    override fun startRecording() {
        // What is loaded is about to be replaced, or its stream goes to the Cast device.
        if (reading() || output == Output.Device) return
        val live = loaded as? Live ?: return
        if (recorder.state.value == RecordingState.Available) {
            recorder.start(live.station)
        }
    }

    override fun stopRecording() = recorder.stop()

    override fun setSleepTimer(duration: Duration?, countsThroughPauses: Boolean) {
        sleepEnd.cancel()
        sleepSet = duration != null
        sleepThroughPauses = countsThroughPauses
        sleepCounting = false
        sleepHeldMs = duration?.coerceAtMost(LONGEST_SLEEP_TIMER)?.inWholeMilliseconds ?: 0
        publish()
    }

    override fun extendSleepTimer(time: Duration) {
        if (!sleepSet) return
        val leftMs =
            (sleepLeftMs() + time.inWholeMilliseconds).coerceAtMost(
                LONGEST_SLEEP_TIMER.inWholeMilliseconds,
            )
        if (sleepCounting) sleepEndsAtMs = clock.elapsedRealtime() + leftMs
        else sleepHeldMs = leftMs
        // Its end is set again from the new time left as the state is published, and its tick
        // again from the new part of a second.
        secondTick.cancel()
        publish()
    }

    /**
     * While an alarm rings ([ringing]), the sound plays on the alarm stream, and the alarm holds
     * audio focus itself, since Media3 handles it only for media: headphones unplugged do not pause
     * it. Otherwise the sound is media again, with Media3's focus handling (docs/playback.md,
     * alarms).
     *
     * Each has an audio session of its own: Android keeps a session to one stream, and refuses
     * sound on the other for as long as the old output lingers, which a station that plays on
     * through the change would be heard to stop for.
     */
    fun ringOnAlarmStream(ringing: Boolean) {
        exo.setAudioAttributes(if (ringing) ALARM_AUDIO else MEDIA_AUDIO, !ringing)
        exo.audioSessionId = C.AUDIO_SESSION_ID_UNSET
        exo.setHandleAudioBecomingNoisy(!ringing)
        exo.volume = 1f
    }

    /** How loud the station sounds while an alarm rings, from 0 to 1 of the alarm volume. */
    fun setAlarmVolume(volume: Float) {
        exo.volume = volume
    }

    override fun exit() {
        stop()
        onExit()
    }

    /**
     * Stops playback and any recording, keeping the file, and unloads what was loaded: Exit without
     * closing the screens. The media session's Stop, as when the paused notification is swiped
     * away, and the end of the playback service come here.
     */
    fun stop() {
        cast?.leave()
        recorder.stop()
        loadJob?.cancel()
        stopConnection()
        stopRelay()
        given = false
        exo.clearMediaItems()
        loaded = null
        applyOutput()
        phase = Phase.Stopped
        song = SongState.NotKnownYet
        streamFormat = null
        sleepSet = false
        setStationInUse(null)
        publish()
    }

    /**
     * Drops the player's timers and releases Media3's player, which ends its threads. Only for the
     * end of the graph, in tests: the app's player lives as long as its process.
     */
    fun release() {
        handler.removeCallbacksAndMessages(null)
        exo.release()
    }

    override suspend fun deleteRecording(recordingId: Long) {
        withContext(Dispatchers.Main.immediate) {
            if ((loaded as? Saved)?.recording?.id == recordingId) stop()
        }
        recorder.delete(recordingId)
    }

    override suspend fun removeMissingRecordings() = recorder.removeMissing()

    override suspend fun recordingStorage(): RecordingStorage = recorder.storage()

    override suspend fun chooseRecordingFolder(tree: String): Boolean = recorder.chooseFolder(tree)

    override suspend fun convertedFormats(): List<ConvertedFormat> = recorder.convertedFormats()

    /**
     * Reads the station's row, after telling the data layer it is in use, and connects, unless
     * Pause came during the read. The service starts only for a stored station that is to play, so
     * that it never runs with nothing loaded.
     */
    private fun startStation(stationId: String) {
        setStationInUse(stationId)
        read(station = stationId) {
            val station =
                try {
                    // An Icecast entry a search shows is played from its copy (docs/data.md).
                    stations.copyIcecastEntry(stationId)
                    stationEdits.station(stationId).first() ?: return@read stop()
                } catch (e: SQLException) {
                    if (!isStorageFailure(e)) throw e
                    return@read unreadable(stationId)
                }
            // Play reads the station loaded again: its recording goes on.
            if ((loaded as? Live)?.station?.id == stationId) loaded = Live(station)
            else replaceWith(Live(station))
            addresses = streamCandidates(station.original)
            address = 0
            waitMs = FIRST_WAIT_MS
            startedByUser = true
            hadSound = false
            if (!playWhenRead) return@read publish()
            startService()
            if (addresses.isEmpty()) fail() else connect()
        }
    }

    /**
     * The row of the station [stationId] could not be read, as in a damaged database (docs/data.md,
     * damage to each store): the error state, with Retry, which reads it again. The station shows
     * as it was loaded or, when another item was, by its ID alone, with no name.
     */
    private fun unreadable(stationId: String) {
        if ((loaded as? Live)?.station?.id != stationId) {
            replaceWith(
                Live(
                    EditedStation(
                        Station(
                            id = stationId,
                            name = "",
                            url = "",
                            urlResolved = "",
                            homepage = "",
                            favicon = "",
                            tags = "",
                            countryCode = "",
                            state = "",
                            codec = "",
                            bitrate = 0,
                            hls = false,
                        ),
                        edit = null,
                    ),
                ),
            )
        }
        addresses = emptyList()
        phase = Phase.Failed
        publish()
    }

    private fun reading() = loadJob?.isActive == true

    /**
     * Starts [load], the read of [station]'s row or, with null, of a recording's, replacing any.
     */
    private fun read(station: String?, load: suspend () -> Unit) {
        loadJob?.cancel()
        readingStation = station
        playWhenRead = true
        loadJob = scope.launch { load() }
    }

    /** Drops the read in progress, telling the data layer again which station is loaded. */
    private fun stopReading() {
        if (!reading()) return
        loadJob?.cancel()
        if (readingStation != null) setStationInUse((loaded as? Live)?.station?.id)
    }

    /**
     * Stops what is loaded, ending any recording, and puts [next] in its place, stopped. Nothing is
     * published until [next] is in place.
     */
    private fun replaceWith(next: Loaded) {
        replacing = true
        try {
            recorder.stop()
            stopConnection()
            // The device stops at once, as the phone does: the next station may take a while to
            // find, or never be found, and a saved recording plays on the phone.
            if (output != Output.Phone) {
                onSound(false)
                stopRelay()
                if (castSeen.playback != CastPlayback.Idle) cast?.stopMedia()
                given = false
            }
            recorder.newStream()
            noSongInfo.cancel()
            // The time without sound is the item's own: the next one starts it afresh.
            giveUp.cancel()
            tryingSinceMs = null
            triedLong = false
            connections.underneath = true
            loaded = next
            applyOutput()
            phase = Phase.Stopped
            song = SongState.NotKnownYet
            streamFormat = null
        } finally {
            replacing = false
        }
    }

    /** One try at playing the live station loaded, at its current address. */
    private fun connect() {
        val live = loaded as? Live ?: return
        if (!online.value) {
            waitForNetwork()
            return publish()
        }
        phase = Phase.Connecting
        soundOnThisConnection = false
        song = SongState.NotKnownYet
        noSongInfo.cancel()
        if (output == Output.Device) {
            given = false
            onCastSound()
        }
        publish()
        val url = addresses[address]
        connectJob?.cancel()
        connectJob = scope.launch {
            val stream =
                try {
                    // A saved station's address is as the user entered it: a playlist may be
                    // known only by its content type (docs/playback.md, stream addresses).
                    val saved = live.station.source != StationSource.RadioBrowser
                    resolver.resolve(url, live.station.hls, byType = saved)
                } catch (_: IOException) {
                    null
                }
            if (stream == null) {
                if (output != Output.Phone) CastLog.add("no stream found at $url")
                connectionFailed()
            } else if (cast != null && output == Output.Device) {
                // The device asks from inside the home network, and radio-browser's stations can be
                // edited by anyone.
                if (resolver.refuses(stream.url)) {
                    CastLog.add("not given to the device: ${stream.url} is not a public address")
                    return@launch connectionFailed()
                }
                val logo =
                    webAddressOrNull(live.station.favicon)?.takeUnless { resolver.refuses(it) }
                val segments = if (stream.hls) resolver.hlsSegments(stream.url) else null
                val details = castDetails(live.station)
                cast.load(castMediaOf(live.station, stream, details, logo, segments))
                given = true
                pausedOnDevice = false
                onCast(cast.state.value)
            } else {
                if (output == Output.Relay) startRelay()
                exo.playWhenReady = true
                prepare(stream.mediaItem())
            }
        }
    }

    /**
     * The connection failed or the stream ended. Without a network, waits for one; otherwise tries
     * again after the wait, at the station's next address if this one gave no sound.
     */
    private fun connectionFailed() {
        if (phase != Phase.Connecting) return
        stopConnection()
        if (!soundOnThisConnection) address = (address + 1) % addresses.size
        if (online.value) {
            phase = Phase.Waiting
            retrying = true
            retry.start(waitMs)
            waitMs = waitAfterMs(waitMs)
        } else {
            waitForNetwork()
        }
        publish()
    }

    /**
     * Keep trying for has run out without sound: the error. With Until you stop it, the player
     * keeps trying, but no longer keeps the phone awake for it: Media3 stops, a connection that
     * drops no longer opens again underneath, and the tries come on the player's own timers, with
     * waits that double up to 30 seconds, and at once when the network changes.
     */
    private fun triedTooLong() {
        if (keepTryingMs != null) return fail()
        triedLong = true
        connections.underneath = false
        if (phase == Phase.Connecting) {
            stopConnection()
            phase = Phase.Waiting
            retrying = true
            retry.start(waitMs)
            waitMs = waitAfterMs(waitMs)
        }
        publish()
    }

    /** Keep trying for changed: a trying under way counts from its start against the new value. */
    private fun onKeepTrying(value: KeepTrying) {
        keepTryingMs = value.millis
        if (!giveUp.pending && !triedLong) return
        giveUp.cancel()
        if (triedLong) {
            triedLong = false
            connections.underneath = true
        }
        publish()
    }

    /**
     * The phone's default network is [network], null while offline. When it becomes another
     * network, the station's connection follows it: at once, or [NETWORK_SWITCH_EVERY_MS] after it
     * last did.
     */
    private fun onDefaultNetwork(network: Long?) {
        if (network == null) return
        val changed = lastNetwork != null && network != lastNetwork
        lastNetwork = network
        if (!changed) return
        val sinceMs = clock.elapsedRealtime() - lastSwitchMs
        if (sinceMs >= NETWORK_SWITCH_EVERY_MS) followNetwork()
        else networkSwitch.start(NETWORK_SWITCH_EVERY_MS - sinceMs)
    }

    /**
     * Has the live station's connection follow the new default network: a connection that has given
     * sound opens again over it at once, under what is buffered, and a wait between tries ends with
     * a try now. A connection still opening goes over whichever network it has.
     */
    private fun followNetwork() {
        networkSwitch.cancel()
        if (output == Output.Device) return
        lastSwitchMs = clock.elapsedRealtime()
        if (loaded !is Live) return
        when (phase) {
            // Off the main thread: closing a connection over TLS writes to the network.
            Phase.Connecting ->
                if (soundOnThisConnection) {
                    scope.launch(Dispatchers.IO) { connections.openAgainNow() }
                }
            Phase.Waiting -> {
                retry.cancel()
                connect()
            }
            else -> Unit
        }
    }

    /**
     * Without a network, a live station with nothing left to play waits for one, as when its
     * connection fails offline: Media3 stops, and its buffer is spent.
     */
    private fun waitIfSilentOffline() {
        if (
            loaded is Live &&
                output != Output.Device &&
                phase == Phase.Connecting &&
                !online.value &&
                !exo.isPlaying &&
                exo.playbackState != Player.STATE_READY
        ) {
            stopConnection()
            waitForNetwork()
        }
    }

    /** Keep trying for without sound: stops with an error and refreshes the station's data once. */
    private fun fail() {
        val live = loaded as? Live ?: return
        stopConnection()
        phase = Phase.Failed
        if (output != Output.Phone) {
            stopRelay()
            onCastSound()
            cast?.stopMedia()
            given = false
        }
        recorder.stop()
        scope.launch {
            try {
                stations.refreshStation(live.station.id)
            } catch (_: IOException) {
                // The refresh only helps the next try; the error shows either way.
            }
        }
        publish()
    }

    /**
     * Continue after a pause changed. Switched off while the user's pause holds a recording, that
     * recording ends now, as Pause would have ended it: a live station stopped and not failed is
     * one the user paused, since a call, a reconnect and a wait for the network leave it trying.
     */
    private fun onContinueAfterPause(on: Boolean) {
        holdOnPause = on
        if (!on && loaded is Live && phase == Phase.Stopped) recorder.stop()
        endRecordingAfterLongNetworkWait()
    }

    private fun onNetwork(isOnline: Boolean) {
        if (isOnline && phase == Phase.Offline) {
            // A wait that passed its time while the phone slept ends the recording before any new
            // sound can reach it.
            endRecordingAfterLongNetworkWait()
            longNetworkWait.cancel()
            waitMs = FIRST_WAIT_MS
            connect()
        } else if (!isOnline && phase == Phase.Waiting) {
            retry.cancel()
            waitForNetwork()
            publish()
        } else if (!isOnline) {
            // What is buffered plays on; the player waits for the network once it is spent.
            waitIfSilentOffline()
            publish()
        }
    }

    /**
     * Starts the wait for the network. Its timer ends the recording on time while the phone is
     * awake; while it sleeps, Android's timers stop with it and nothing keeps it awake, so the
     * network returning, a screen that opens and a change of Continue after a pause compare the
     * clock with the wait's start instead.
     */
    private fun waitForNetwork() {
        phase = Phase.Offline
        offlineSinceMs = clock.elapsedRealtime()
        longNetworkWait.start(NETWORK_WAIT_ENDS_RECORDING_MS)
    }

    /**
     * With Continue after a pause off, ends the recording, keeping the file, once the player has
     * waited for the network for [NETWORK_WAIT_ENDS_RECORDING_MS]. Nothing has been heard since the
     * network was lost, so the file ends where it did.
     */
    private fun endRecordingAfterLongNetworkWait() {
        if (
            !holdOnPause &&
                phase == Phase.Offline &&
                recorder.state.value == RecordingState.InProgress &&
                clock.elapsedRealtime() - offlineSinceMs >= NETWORK_WAIT_ENDS_RECORDING_MS
        ) {
            recorder.stop()
        }
    }

    /**
     * Has Media3 load [item], or the item it holds when null: every connection to a station and
     * every saved recording loaded passes here.
     */
    private fun prepare(item: MediaItem? = null) {
        item?.let(exo::setMediaItem)
        exo.prepare()
    }

    /** Stops loading and any try in progress. */
    private fun stopConnection() {
        connectJob?.cancel()
        retry.cancel()
        longNetworkWait.cancel()
        retrying = false
        exo.playWhenReady = false
        exo.stop()
    }

    /** Casting changed: the device chosen, or what it does with the station. */
    private fun onCast(now: CastState) {
        val before = castSeen
        castSeen = now
        when {
            now.device != before.device -> onCastDevice(now)
            output == Output.Phone -> Unit
            given -> if (now.playback != before.playback) onCastPlayback(now.playback)
            // The relay may have waited for where the device is, but not for its next try.
            output == Output.Relay && phase == Phase.Connecting && !relayRetry.pending ->
                startRelay()
        }
        publish()
    }

    /**
     * Choosing a device moves the live station that plays, or tries to, to it, tries one that
     * failed again there, and pauses a saved recording. Casting that ends, for whatever reason,
     * leaves the station paused on the phone, never playing aloud by itself, with a message when it
     * was nobody's doing.
     */
    private fun onCastDevice(now: CastState) {
        given = false
        pausedOnDevice = false
        relayWaitMs = FIRST_WAIT_MS
        stopRelay()
        onSound(false)
        val live = loaded is Live
        when {
            now.device == null -> {
                if (live && active()) stopForPause()
                when (now.failure) {
                    CastFailure.CouldNotConnect -> playerMessages.send(PlayerMessage.CastingFailed)
                    CastFailure.ConnectionLost -> playerMessages.send(PlayerMessage.CastingLost)
                    CastFailure.NotAvailable,
                    null -> Unit
                }
            }
            loaded is Saved -> exo.pause()
            live && phase == Phase.Failed -> play()
            output == Output.Relay ->
                // The station goes on underneath, and the device joins it.
                if (active()) {
                    applyOutput()
                    hadSound = false
                    startedByUser = true
                    startRelay()
                }
            live -> {
                // A recording a pause holds ends too: nothing more of its stream comes.
                recorder.stop()
                if (active()) castAgain()
            }
        }
        applyOutput()
    }

    /** Has the device play the live station from a new connection. */
    private fun castAgain() {
        stopConnection()
        hadSound = false
        startedByUser = true
        connect()
    }

    /** Settings' choice to cast through the phone changed: it holds at once. */
    private fun onThroughPhone(on: Boolean) {
        if (on == throughPhone) return
        if (output == Output.Phone) {
            throughPhone = on
            return
        }
        val wasActive = active()
        val failed = phase == Phase.Failed
        // Without the phone's stream, a recording has nothing more to record.
        if (!on) recorder.stop()
        stopConnection()
        stopRelay()
        phase = Phase.Stopped
        onCastSound()
        cast?.stopMedia()
        given = false
        pausedOnDevice = false
        throughPhone = on
        applyOutput()
        // A station the device could not play is tried again, now that it plays another way.
        if (wasActive) castAgain() else if (failed) play()
        publish()
    }

    /**
     * What the device does with the station changed. A pause or a stop there, as with the
     * television's remote, shows as if done here, and so does playing after it.
     */
    private fun onCastPlayback(playback: CastPlayback) {
        when (playback) {
            CastPlayback.Loading -> Unit
            CastPlayback.Playing -> {
                relayWaitMs = FIRST_WAIT_MS
                val resumed = phase == Phase.Stopped && pausedOnDevice
                pausedOnDevice = false
                // Through the phone, the station is read afresh.
                if (resumed && output == Output.Relay) return play()
                if (resumed) phase = Phase.Connecting
            }
            CastPlayback.Paused,
            CastPlayback.Idle -> {
                pausedOnDevice = true
                if (active()) stopForPause()
            }
            CastPlayback.Ended,
            CastPlayback.Failed ->
                if (output == Output.Relay) {
                    if (active()) relayFailed()
                } else {
                    given = false
                    connectionFailed()
                }
        }
        onCastSound()
    }

    /** Whether the station sounds on the device: [onSound], where Media3 does not say it. */
    private fun onCastSound() {
        val sounds =
            given &&
                phase == Phase.Connecting &&
                castSeen.playback == CastPlayback.Playing &&
                (output == Output.Device || exo.isPlaying)
        if (sounds != soundReported) onSound(sounds)
    }

    /**
     * Has Media3 play aloud, or for the relay with its sound off: then it neither asks for audio
     * focus nor pauses for headphones unplugged, since nothing sounds on the phone.
     */
    private fun applyOutput() {
        val relayed = output == Output.Relay
        if (relayed == silent) return
        silent = relayed
        exo.volume = if (relayed) 0f else 1f
        exo.setAudioAttributes(exo.audioAttributes, /* handleAudioFocus= */ !relayed)
        exo.setHandleAudioBecomingNoisy(!relayed)
    }

    /** Starts the relay for the device, unless it runs, and gives the station to the device. */
    private fun startRelay() {
        val relay = relay ?: return
        val device = castSeen.address ?: return
        if (output != Output.Relay || relayUrl != null || relayJob?.isActive == true) return
        relayRetry.cancel()
        given = false
        pausedOnDevice = false
        relayJob = scope.launch {
            val url = relay.start(device)
            if (url == null) {
                relayFailed()
            } else {
                relayUrl = url
                giveRelay()
            }
            publish()
        }
    }

    /**
     * Gives the device the relay's address once the station sounds here, unseen: before that, the
     * device would wait on a stream with nothing in it, and give up. The station's picture goes
     * with it, if the phone has it soon: it cannot be given later without starting the stream
     * again.
     */
    private fun giveRelay() {
        if (!canGiveRelay() || relayGiving?.isActive == true) return
        val url = relayUrl ?: return
        val station = (loaded as? Live ?: return).station
        relayGiving = scope.launch {
            val jpeg = withTimeoutOrNull(PICTURE_WAIT_MS) { castPicture(station) }
            // Another start of the relay has another address, and gives itself.
            if (relayUrl != url || !canGiveRelay()) return@launch
            val picture = jpeg?.let { relay?.picture(it) }
            cast?.load(castRelayOf(station, url, castDetails(station), picture))
            given = true
            publish()
        }
    }

    private fun canGiveRelay() =
        output == Output.Relay && relayUrl != null && !given && exo.isPlaying

    /**
     * The device stopped playing what the phone sends, or it cannot be sent: tried again from a new
     * start, with a new address, since the phone's own may have changed. The waits double as
     * between connections, and Keep trying for ends them.
     */
    private fun relayFailed() {
        given = false
        stopRelay()
        relayRetry.start(relayWaitMs)
        relayWaitMs = waitAfterMs(relayWaitMs)
    }

    private fun stopRelay() {
        relayRetry.cancel()
        relayJob?.cancel()
        relayGiving?.cancel()
        relayUrl = null
        relay?.stop()
    }

    private fun onSound(isPlaying: Boolean) {
        val live = loaded as? Live
        if (isPlaying && live != null) {
            hadSound = true
            soundOnThisConnection = true
            waitMs = FIRST_WAIT_MS
            listening.soundStarted(live.station.id, startedByUser)
            soundReported = true
            // Song information can arrive just before the sound; it belongs to this session.
            (song as? SongState.Known)?.let { listening.song(it.song, songTimeUs) }
            startedByUser = false
            heard.start(HEARD_EVERY_MS)
            // A station the device fetches may send song information, which only it sees.
            if (song == SongState.NotKnownYet && output != Output.Device) {
                noSongInfo.start(NO_SONG_INFO_AFTER_MS)
            }
        } else if (!isPlaying && soundReported) {
            soundReported = false
            listening.soundStopped()
            heard.cancel()
            noSongInfo.cancel()
        }
    }

    private fun onHeard() {
        listening.heard()
        heard.start(HEARD_EVERY_MS)
    }

    private fun onNoSongInfo() {
        if (song == SongState.NotKnownYet) {
            song = SongState.None
            publish()
        }
    }

    /** Song information [text] that came into the stream at [timeUs]. */
    private fun onSongText(text: String, timeUs: Long) {
        // The stream sends its source's name and website, never the user's (docs/data.md).
        val source = (loaded as? Live)?.edited?.original ?: return
        if (text.isEmpty()) {
            // Empty song information says the station sends none, until it sends some.
            return onNoSongInfo()
        }
        val next = songOf(text, source.name, source.homepage) ?: return onNoSongInfo()
        if ((song as? SongState.Known)?.song == next) return
        song = SongState.Known(next)
        songTimeUs = timeUs
        noSongInfo.cancel()
        if (soundReported) listening.song(next, timeUs)
        publish()
    }

    /**
     * Reads the live station's stream format from the audio track Media3 has selected. The tracks
     * are emptied whenever Media3 stops, between connections, so the format read last is kept until
     * another item is loaded: a reconnect changes it only if the stream's format changed.
     */
    private fun readStreamFormat() {
        if (loaded !is Live) return
        val group =
            exo.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
                ?: return
        val track = (0 until group.length).first(group::isTrackSelected)
        streamFormat = streamFormatOf(group.getTrackFormat(track))
    }

    /**
     * The row of the live station loaded and its edit, read again as either changes: the user's
     * edit of its name, logo or website shows at once, on Now playing, the mini player and the
     * media session (docs/data.md, station edits). Its stream addresses, and whether they are HLS,
     * stay as read when it was loaded: they are what it plays from, which a play reads again.
     */
    private fun onStationRead(read: EditedStation) {
        val live = loaded as? Live ?: return
        val loadedRow = live.edited.original
        if (loadedRow.id != read.original.id) return
        val next =
            read.copy(
                original =
                    read.original.copy(
                        url = loadedRow.url,
                        urlResolved = loadedRow.urlResolved,
                        hls = loadedRow.hls,
                    ),
            )
        if (next == live.edited) return
        loaded = Live(next)
        publish()
    }

    /** Works out the state from what is loaded and what Media3 reports, and shows it. */
    private fun publish() {
        if (replacing) return
        followed.value = (loaded as? Live)?.station?.id
        // An end that passed while the phone slept, and Android's timers with it, comes first, in
        // the state the player was in, so that Play after it does not stop at once.
        if (sleepSet && sleepCounting && sleepLeftMs() == 0L) endSleep()
        endRecordingAfterLongNetworkWait()
        val item = loaded
        val status =
            when (item) {
                null -> PlayerStatus.Paused
                is Live -> liveStatus()
                is Saved -> savedStatus()
            }
        val trying = status == PlayerStatus.Connecting || status == PlayerStatus.Reconnecting
        if (item is Live && trying) {
            if (!giveUp.pending && !triedLong) {
                val nowMs = clock.elapsedRealtime()
                val since = tryingSinceMs ?: nowMs
                tryingSinceMs = since
                giveUpAtMs = since + (keepTryingMs ?: GIVE_UP_AFTER_MS)
                giveUp.start((giveUpAtMs - nowMs).coerceAtLeast(0))
            }
        } else {
            giveUp.cancel()
            tryingSinceMs = null
            retrying = false
            if (triedLong) {
                triedLong = false
                connections.underneath = true
            }
        }
        // On the phone, Media3 keeps it awake for the first try.
        val keepAwake = retrying || item is Live && trying && output != Output.Phone
        mutableAwakeUntil.value = if (keepAwake && !triedLong) giveUpAtMs else null
        countSleep(
            item != null &&
                (sleepThroughPauses ||
                    status != PlayerStatus.Paused && status != PlayerStatus.Error),
        )
        val recording =
            if (item is Live && output != Output.Device) recorder.state.value
            else RecordingState.NotKnownYet
        mutableState.value =
            PlayerState(
                item = item?.item,
                status = status,
                song = if (item is Live) song else SongState.NotKnownYet,
                recording = recording,
                streamFormat =
                    if (item is Live) {
                        streamFormat?.withMeasuredBitrate(
                            item.station.bitrate,
                            recorder.measuredBitrate.value,
                        )
                    } else {
                        null
                    },
                sleepTimerSet = sleepSet,
                sleepTimerCountsThroughPauses = sleepSet && sleepThroughPauses,
            )
        mutableWantsToPlay.value = wantsToPlayNow()
        showProgress()
    }

    /**
     * Updates [progress], and runs its ticks while something collects it: the position four times a
     * second while a saved recording plays, and the sleep timer's time left once a second while it
     * counts down. Nothing ticks for a screen that is not there.
     */
    private fun showProgress() {
        updateProgress()
        if (watched && loaded is Saved && mutableState.value.status == PlayerStatus.Playing) {
            if (!positionTick.pending) positionTick.start(POSITION_EVERY_MS)
        } else {
            positionTick.cancel()
        }
        if (watched && sleepSet && sleepCounting) {
            if (!secondTick.pending) secondTick.start(untilNextSecondMs())
        } else {
            secondTick.cancel()
        }
    }

    private fun liveStatus(): PlayerStatus =
        when (phase) {
            Phase.Stopped -> PlayerStatus.Paused
            Phase.Failed -> PlayerStatus.Error
            Phase.Offline -> PlayerStatus.WaitingForNetwork
            Phase.Waiting -> trying()
            Phase.Connecting ->
                when {
                    output != Output.Phone -> if (soundReported) PlayerStatus.Playing else trying()
                    exo.isPlaying -> PlayerStatus.Playing
                    // Ready but silent: a call or another short focus loss holds the sound.
                    exo.playbackState == Player.STATE_READY -> PlayerStatus.Paused
                    else -> trying()
                }
        }

    private fun trying() = if (hadSound) PlayerStatus.Reconnecting else PlayerStatus.Connecting

    private fun savedStatus(): PlayerStatus =
        when {
            exo.playerError != null -> PlayerStatus.Error
            exo.isPlaying -> PlayerStatus.Playing
            exo.playWhenReady && exo.playbackState == Player.STATE_BUFFERING ->
                PlayerStatus.Connecting
            else -> PlayerStatus.Paused
        }

    private fun updateProgress() {
        val recorded =
            if (mutableState.value.recording == RecordingState.InProgress) recorder.progress.value
            else RecordingProgress()
        mutableProgress.value =
            PlayerProgress(
                position = positionMs.milliseconds,
                recorded = recorded.recorded,
                recordedBytes = recorded.bytes,
                // Whole seconds, rounded up, so that the value changes once a second.
                sleepTimerLeft =
                    if (sleepSet) ((sleepLeftMs() + 999) / 1000).seconds else Duration.ZERO,
            )
    }

    private fun onPositionTick() {
        updateProgress()
        positionTick.start(POSITION_EVERY_MS)
    }

    private fun onSecondTick() {
        updateProgress()
        secondTick.start(untilNextSecondMs())
    }

    /** Until the sleep timer's next whole second, so that the time left changes on time. */
    private fun untilNextSecondMs(): Long {
        val partSecond = sleepLeftMs() % TICK_MS
        return if (partSecond != 0L) partSecond else TICK_MS
    }

    /**
     * Starts or holds the sleep timer: it counts down except while paused, in a call or after an
     * error, or always if it counts through pauses. One timer waits for its end; the time left is
     * worked out from the clock when it is read.
     *
     * While it counts, its end is set again from the elapsed time at each change of state.
     * Android's `Handler` delays stop while the phone sleeps, and it may sleep while the player
     * waits for the network or is paused, when nothing keeps it awake; the next change of state, or
     * a screen that shows the timer, then brings an end that has passed at once ([publish]).
     */
    private fun countSleep(counting: Boolean) {
        if (!sleepSet) return sleepEnd.cancel()
        if (counting && sleepCounting) return sleepEnd.start(sleepLeftMs())
        if (counting == sleepCounting) return
        if (counting) {
            sleepEndsAtMs = clock.elapsedRealtime() + sleepHeldMs
            sleepEnd.start(sleepHeldMs)
        } else {
            sleepHeldMs = sleepLeftMs()
            sleepEnd.cancel()
        }
        sleepCounting = counting
    }

    private fun sleepLeftMs(): Long =
        if (sleepCounting) (sleepEndsAtMs - clock.elapsedRealtime()).coerceAtLeast(0)
        else sleepHeldMs

    private fun sleepEnded() {
        endSleep()
        publish()
    }

    /**
     * Ends the sleep timer, in the state last published: if the player played or tried to, as
     * during a call, playback stops and a recording ends, keeping the file. Paused or in the error
     * state, where a timer set at a time can end, only the timer turns off.
     */
    private fun endSleep() {
        sleepSet = false
        sleepCounting = false
        sleepEnd.cancel()
        if (mutableWantsToPlay.value) {
            recorder.stop()
            pause()
        }
    }

    /** One action on the main thread after a delay on [clock]; starting it again replaces it. */
    private inner class Timer(private val action: () -> Unit) {
        var pending = false
            private set

        private val runnable = Runnable {
            pending = false
            action()
        }

        fun start(delayMs: Long) {
            cancel()
            pending = true
            handler.postDelayed(runnable, delayMs)
        }

        fun cancel() {
            if (!pending) return
            pending = false
            handler.removeCallbacks(runnable)
        }
    }
}

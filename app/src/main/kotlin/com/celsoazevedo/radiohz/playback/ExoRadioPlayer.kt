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
import androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.extractor.metadata.id3.Id3Frame
import com.celsoazevedo.radiohz.data.DebugLog
import com.celsoazevedo.radiohz.data.RecordingRepository
import com.celsoazevedo.radiohz.data.StationEditRepository
import com.celsoazevedo.radiohz.data.StationRepository
import com.celsoazevedo.radiohz.data.isStorageFailure
import com.celsoazevedo.radiohz.data.model.ConvertedFormat
import com.celsoazevedo.radiohz.data.model.EditedStation
import com.celsoazevedo.radiohz.data.model.KeepTrying
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.data.songOf
import com.celsoazevedo.radiohz.data.validation.webAddressOrNull
import com.celsoazevedo.radiohz.playback.cast.CastFailure
import com.celsoazevedo.radiohz.playback.cast.CastLink
import com.celsoazevedo.radiohz.playback.cast.CastOutput
import com.celsoazevedo.radiohz.playback.cast.CastPlayback
import com.celsoazevedo.radiohz.playback.cast.CastRelay
import com.celsoazevedo.radiohz.playback.cast.CastSound
import com.celsoazevedo.radiohz.playback.cast.CastState
import com.celsoazevedo.radiohz.playback.cast.RelayEnd
import com.celsoazevedo.radiohz.playback.cast.RelayOutput
import com.celsoazevedo.radiohz.playback.cast.castLog
import com.celsoazevedo.radiohz.playback.cast.castMediaOf
import com.celsoazevedo.radiohz.playback.cast.castRelayOf
import com.celsoazevedo.radiohz.playback.cast.forLog
import com.celsoazevedo.radiohz.playback.cast.pcmFormOf
import com.celsoazevedo.radiohz.playback.cast.relayLog
import com.celsoazevedo.radiohz.playback.recording.Recorder
import com.celsoazevedo.radiohz.playback.recording.RecordingProgress
import com.celsoazevedo.radiohz.playback.recording.recorded
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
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

/**
 * How long a station given up waits for its data from radio-browser before the error. The request
 * may take over a minute, with its place among the others and a second server name to try
 * (docs/data.md, servers); one that comes later still updates the station for the next Play.
 */
internal const val FRESH_DATA_WITHIN_MS = 10_000L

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
 * How long a station cast through the phone waits for its picture, which the logo store has already
 * for a station seen on screen. The wait begins as the relay starts, and runs while the phone
 * buffers.
 */
internal const val PICTURE_WAIT_MS = 2_000L

/**
 * How long a relay started while the station sounds here may take to know what it sends, at the
 * next frame read, which comes within a fraction of a second; one that still knows nothing then has
 * ended by itself.
 */
internal const val RELAY_KNOWN_WITHIN_MS = 2_000L

/**
 * How long a device has, once connected, to begin to play a station the phone sends in another
 * format than converted AAC or uncompressed audio, before it is sent the next: the relay's cushion,
 * and time to start its player, as a television that was off does, and to load.
 */
internal const val RELAY_REFUSED_AFTER_MS = 20_000L

/** A device that stops playing such a format sooner than this does not play it. */
internal const val RELAY_PLAYS_AFTER_MS = 10_000L

/**
 * How long a device that fetches the station itself may load or buffer on end, while connected,
 * before the station goes through the phone.
 */
internal const val DEVICE_PLAYS_WITHIN_MS = 30_000L

/**
 * How long after an ID3 tag with a picture's address alone, in the stream's time, its song's title
 * may come (docs/playback.md, song artwork). RTL 102.5's stations send the two within a fifth of a
 * second.
 */
internal const val TITLE_AFTER_ARTWORK_US = 2_000_000L

/** How often the position in a saved recording is updated while it plays and is shown. */
internal const val POSITION_EVERY_MS = 250L

/** How often the sleep timer's time left is updated while it counts down and is shown. */
internal const val TICK_MS = 1_000L

/** Settings' Song artwork and its Only on Wi-Fi, in one value, so that a change of both is one. */
internal data class SongArtworkChoice(val on: Boolean, val wifiOnly: Boolean)

internal fun songArtworkChoiceOf(settings: Settings) =
    SongArtworkChoice(settings.songArtwork, settings.songArtworkWifiOnly)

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
 * ([keepTrying]) it asks radio-browser for the station's data, tries once more if that gives it
 * something new to try, and otherwise stops with an error.
 *
 * @param stationEdits reads the station to play as its source has it, with the user's edit: the
 *   station shows as edited, while its song information is read with its source's name and website,
 *   which its stream sends (docs/data.md, station edits).
 * @param continueAfterPause Settings' Continue after a pause: off, the user's pause ends a
 *   recording; on, it holds it (docs/playback.md, ending a recording).
 * @param keepTrying Settings' Keep trying for.
 * @param songArtwork Settings' Song artwork and its Only on Wi-Fi: no picture's address is in
 *   [state] while the first is off, or the second is on and the phone's network metered.
 * @param unmetered whether the phone's network is not metered, or without one, the last was not:
 *   for songs' artwork, and for what is said when a station goes through this device.
 * @param setStationInUse tells the data layer which station is in use: the one loaded, or one
 *   chosen, from before its row is read.
 * @param startService starts the playback service, so that playing goes on outside the app.
 * @param newAudioSession gives the ID of a new audio session of Android's.
 * @param onExit does what Exit does besides stopping the player.
 * @param cast where a station or a saved recording plays while a Cast device is chosen.
 * @param castOn Settings' Cast: off, a device chosen is left, and nothing is looked for or cast to.
 * @param relay sends the station on to the Cast device while [castThroughPhone], Settings' choice,
 *   is on, otherwise the device fetches the station itself; and a saved recording, always.
 * @param castSound what the [relay] sends the station as.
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
    songArtwork: Flow<SongArtworkChoice>,
    private val unmetered: StateFlow<Boolean>,
    private val connections: StreamConnections,
    private val setStationInUse: (String?) -> Unit,
    val startService: () -> Unit,
    private val newAudioSession: () -> Int,
    private val onExit: () -> Unit,
    private val scope: CoroutineScope,
    override val cast: CastOutput,
    castOn: Flow<Boolean>,
    private val relay: CastRelay,
    castThroughPhone: Flow<Boolean>,
    castSound: Flow<CastSound>,
    private val castDetails: (Station) -> String?,
    private val castPicture: suspend (Station) -> ByteArray?,
) : RadioPlayer {
    private sealed interface Loaded {
        val item: PlayerItem

        /** The station, or the one a saved recording was made of. */
        val station: Station
    }

    private class Live(val edited: EditedStation) : Loaded {
        override val station = edited.shown
        override val item = PlayerItem.LiveStation(station)
    }

    private class Saved(val recording: Recording) : Loaded {
        override val item = PlayerItem.SavedRecording(recording)
        override val station = recording.station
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

        /**
         * Gave up, and waiting for the station's fresh data, which may give it something new to try
         * ([fail]): it shows as connecting or reconnecting still.
         */
        Refreshing,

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

        /**
         * On the Cast device, which fetches the station itself, while Media3 reads it with its
         * sound off for a recording: where the device cannot reach the phone ([cannotReachPhone]).
         */
        Beside,
    }

    /** Casting, as the player last took it in ([onCast]). */
    private var castSeen = CastState()

    /** Settings' Cast, as last read: on until read, as by default. */
    private var castAllowed = true

    /** Settings' choice to cast through the phone, as last read. */
    private var throughPhone = false

    /**
     * Whether the station goes through the phone for a recording, whatever Settings says: from
     * Record while casting, or a device chosen while recording, until another station plays or
     * casting ends (docs/playback.md, casting and recording).
     */
    private var forRecording = false

    /**
     * Whether the station goes through the phone because the device could not play it by itself
     * ([throughPhoneInstead]): until another station plays, casting ends, another device is chosen,
     * Settings' choice changes or the station starts again after the error (docs/playback.md, a
     * device that cannot play a station).
     */
    private var deviceCouldNot = false

    /**
     * Whether Record was asked while the device fetched the station: it starts once the phone
     * reads.
     */
    private var recordAsked = false

    /** Whether the device fetches the station beside the phone, as it could not reach the phone. */
    private var beside = false

    /** The stream the phone reads now, which a device beside it is given. */
    private var givenStream: StreamAddress? = null

    /** Whether casting is being ended here, with the station to play on on the phone. */
    private var playOnHere = false

    /**
     * Whether the saved recording sent to the device is held where its stream begins ([hold]),
     * until the device asks for the stream ([playHeld]): it plays, as the user sees it, and Media3
     * is paused.
     */
    private var held = false

    /** Whether an alarm rings with this player, on this phone alone ([ringOnAlarmStream]). */
    private var ringing = false

    private val output
        get() =
            when {
                castSeen.device == null || loaded == null -> Output.Phone
                // A saved recording goes to the device through the phone, whatever Settings says.
                loaded is Saved -> Output.Relay
                beside -> Output.Beside
                throughPhone || forRecording || deviceCouldNot -> Output.Relay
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

    /** Settings' choice of what [relay] sends, as last read. */
    private var relaySound = CastSound()

    /** What the device was last given of [relay]'s, and when it began to play it, if it did. */
    private var relaySent: RelayOutput? = null
    private var relayPlayingSinceMs: Long? = null

    /**
     * What each device did not play of what [relay] can send, by its ID: it is sent AAC, and where
     * it did not play that either, uncompressed audio.
     */
    private val refusedBy = mutableMapOf<String, Set<RelayOutput>>()

    /**
     * What the device just did not play, until it plays what is sent in its place: if it plays
     * nothing, uncompressed audio either, the format was not why.
     */
    private var doubted = emptySet<RelayOutput>()

    /** Where [relay] serves the station, while it runs. */
    private var relayUrl: String? = null

    /** Gives the relay to the device, once the station's picture is ready. */
    private var relayGiving: Job? = null

    /** The station's picture for the device, fetched from the relay's start; null without one. */
    private var relayPicture: Deferred<ByteArray?>? = null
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

    /**
     * How many stops of a connection Media3 has not yet done: until then, metadata and failures
     * that come are the stopped connection's ([stopConnection]).
     */
    private var stopsUnderWay = 0

    /** Where the song known came into the stream, its metadata's presentation time. */
    private var songTimeUs = C.TIME_UNSET

    /**
     * The checked address of the picture the stream sent for the song on air, or null, whether or
     * not it may show ([artworkAllowed]).
     */
    private var artworkAddress: String? = null

    /** Whether [artworkAddress] came on a connection before this one, whose song may have ended. */
    private var artworkFromBefore = false

    /**
     * Where [artworkAddress] came into the stream when it came in an ID3 tag of its own, without
     * song information: a title right after it is its song's ([TITLE_AFTER_ARTWORK_US]). Unset once
     * any song information has come after it.
     */
    private var artworkAloneAtUs = C.TIME_UNSET

    /**
     * Whether [publish] shows [artworkAddress]: while Settings' Song artwork is on and, with its
     * Only on Wi-Fi, the phone's network is not metered. Not until the settings are read.
     */
    private var artworkAllowed = false

    /** The live station's stream format, once read; kept until another item is loaded. */
    private var streamFormat: StreamFormat? = null

    /** Trying again after a connection failed or ended, since the last sound. */
    private var retrying = false

    /**
     * Whether the station was tried again with fresh data since the user started it or it last
     * sounded: it is tried so once, even where radio-browser's servers answer differently. With
     * Until you stop it, whether the data was asked for: the tries go on, so it would be again.
     */
    private var triedFresh = false

    /**
     * Until when the phone is kept awake for fresh data asked for, on [clock]'s elapsed real time;
     * null once it has come.
     */
    private var refreshUntilMs: Long? = null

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
    private val refreshLate = Timer(::showError)
    private val networkSwitch = Timer(::followNetwork)
    private val relayRetry = Timer(::startRelay)
    private val relayRefused = Timer(::relayNotPlayed)
    private val relayUnknown = Timer(::relayStillUnknown)
    private val deviceLoads = Timer {
        throughPhoneInstead("the device did not play it in ${DEVICE_PLAYS_WITHIN_MS.milliseconds}")
    }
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
                // A live stream that ends has dropped. The failure of a connection already stopped
                // can come after the stop, when the next try may have begun, and is not the next's.
                if (loaded is Live && stopsUnderWay == 0 && (failed || ended)) {
                    val error = player.playerError
                    DebugLog.add(
                        if (error == null) "player: the stream ended"
                        else
                            "player: connection failed: ${error.errorCodeName}, " +
                                "${error.cause ?: error}",
                    )
                    connectionFailed()
                }
                // A saved recording that ends is paused, so that a seek from there stays paused.
                // The device, a little behind, plays to the end of what it was sent.
                if (loaded is Saved && ended) {
                    exo.playWhenReady = false
                    if (output == Output.Relay) {
                        // Held at its very end, it has nothing to send.
                        if (held) stopRelay() else relay.finish()
                    }
                    held = false
                }
                if (events.contains(Player.EVENT_TRACKS_CHANGED)) readStreamFormat()
                waitIfSilentOffline()
                giveRelay()
                publish()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (output == Output.Relay && isPlaying) relayLog("the phone plays")
                if (output == Output.Phone) onSound(isPlaying) else onCastSound()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                // Another app took audio focus for good, or the headphones were unplugged: as if
                // the user paused. The player's own changes are user requests.
                if (!playWhenReady && reason != Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) {
                    pause()
                }
            }

            override fun onMetadata(metadata: Metadata) = onStreamMetadata(metadata)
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
        scope.launch {
            combine(songArtwork, unmetered) { choice, unmetered ->
                    choice.on && (unmetered || !choice.wifiOnly)
                }
                .collect {
                    artworkAllowed = it
                    publish()
                }
        }
        scope.launch { continueAfterPause.collect(::onContinueAfterPause) }
        scope.launch { cast.state.collect(::onCast) }
        scope.launch { castOn.collect(::onCastSwitched) }
        scope.launch { castThroughPhone.collect(::onThroughPhone) }
        scope.launch { castSound.collect(::onCastSoundChosen) }
        scope.launch {
            relay.output.collect {
                if (it == null) return@collect
                giveRelay()
                publish()
            }
        }
        scope.launch { relay.ended.collect { if (it != null) relayEndedItself(it) } }
        scope.launch {
            relay.reached.collect {
                // A device that only looks at the stream of a recording held has had nothing to
                // play: its time to begin to starts again now, and once it asks for it.
                if (it && held && given) relayRefused.start(RELAY_REFUSED_AFTER_MS)
            }
        }
        scope.launch { relay.fetched.collect { playHeld() } }
        scope.launch {
            recorder.state.collect {
                startAskedRecording()
                publish()
            }
        }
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
            is Saved -> savedPlays() && exo.playerError == null
        }

    /**
     * Until when, on [clock]'s elapsed real time, the processor must stay awake while the player
     * tries to reconnect; null when it need not (docs/playback.md, live behaviour). Between tries
     * the player stops Media3, which then releases its wake lock, and its timers stop while the
     * processor sleeps. It is set from the first failed connection, or with a Cast device from the
     * start, until sound, the error, a pause, the loss of the network or the end of what is loaded,
     * and is never later than the moment Keep trying for runs out, or with Until you stop it,
     * [GIVE_UP_AFTER_MS] after the trying began, or while fresh data is on its way,
     * [FRESH_DATA_WITHIN_MS] after it was asked for. The playback graph holds a wake lock by it.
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
            exo.setMediaItem(MediaItem.fromUri(recording.uri))
            if (playWhenRead && output == Output.Relay) {
                sendSavedFrom(0)
            } else {
                prepare()
                exo.playWhenReady = playWhenRead
            }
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
                val ended = exo.playbackState == Player.STATE_ENDED
                if (output == Output.Relay) {
                    // The device is given a new stream, from where the phone is.
                    if (!wantsToPlayNow()) sendSavedFrom(if (ended) 0 else exo.currentPosition)
                    return publish()
                }
                if (ended) exo.seekToDefaultPosition() else prepare()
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
            is Saved -> {
                if (output == Output.Relay && given && savedPlays()) cast.pause()
                pauseSaved()
                // Media3 has nothing to say of a pause while the recording is held.
                publish()
            }
            is Live -> {
                if (output != Output.Phone && given && active()) cast.pause()
                stopForPause()
                publish()
            }
        }
    }

    /** Whether the live station plays or tries to. */
    private fun active() = phase != Phase.Stopped && phase != Phase.Failed

    /**
     * Whether the player gave the live station up. What then changes where it can play, as a device
     * chosen, starts it again at once.
     */
    private fun gaveUp() = phase == Phase.Refreshing || phase == Phase.Failed

    /** Starts the station given up again, unless another choice is being read, which then plays. */
    private fun playGivenUp() {
        if (reading()) play() else (loaded as? Live)?.let { startStation(it.station.id) }
    }

    /** Whether the saved recording loaded plays, or is held to: not paused, nor at its end. */
    private fun savedPlays() =
        loaded is Saved && (held || exo.playWhenReady && exo.playbackState != Player.STATE_ENDED)

    /** The phone's part of a pause of a saved recording: its stream to the device ends. */
    private fun pauseSaved() {
        held = false
        exo.pause()
        if (output == Output.Relay) stopRelay()
    }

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
        val ms = position.inWholeMilliseconds
        // Through the phone, the device is given a new stream, from there, once it plays.
        if (output == Output.Relay && savedPlays()) {
            sendSavedFrom(ms)
        } else {
            if (output == Output.Relay) {
                // One that has ended may still be sent to its end.
                stopRelay()
                given = false
            }
            exo.seekTo(ms)
        }
        mutableSeeks.tryEmit(positionMs)
        publish()
    }

    override fun startRecording() {
        // What is loaded is about to be replaced.
        if (reading()) return
        val live = loaded as? Live ?: return
        if (output == Output.Device) {
            // The phone records what it reads, so the device is given the station through it, and
            // the recording starts once the phone reads it.
            recordAsked = true
            forRecording = true
            castAnotherWay()
            return
        }
        if (recorder.state.value == RecordingState.Available) {
            recorder.start(live.station)
        }
    }

    /**
     * Starts the recording Record asked for while the device fetched the station, once the phone
     * has read the station's format, if it can be recorded.
     */
    private fun startAskedRecording() {
        if (!recordAsked || output == Output.Device) return
        val live = loaded as? Live ?: return
        when (recorder.state.value) {
            RecordingState.Available -> {
                recordAsked = false
                recorder.start(live.station)
            }
            // The phone has nothing to read the station for: the device fetches it itself again.
            RecordingState.UnsupportedFormat -> {
                val before = output
                recordAsked = false
                forRecording = false
                beside = false
                if (output != before) castAnotherWay()
            }
            RecordingState.NotKnownYet,
            RecordingState.InProgress -> Unit
        }
    }

    override fun stopRecording() = recorder.stop()

    override fun setSleepTimer(duration: Duration?, countsThroughPauses: Boolean) {
        when {
            duration != null ->
                DebugLog.add(
                    "sleep timer: set for $duration" +
                        if (countsThroughPauses) ", counting through pauses" else "",
                )
            sleepSet -> DebugLog.add("sleep timer: cleared")
        }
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
        DebugLog.add("sleep timer: extended by $time, ${(leftMs / 1000).seconds} left")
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
     * An alarm rings on this phone: a Cast device is left, and what plays there plays on here until
     * the alarm's station replaces it, so that the alarm's own station goes on, recording and all.
     *
     * Each change is to an audio session of its own ([moveSoundTo]): Android keeps a session to one
     * stream, and refuses sound on the other for as long as the old output lingers, which a station
     * that plays on through the change would be heard to stop for.
     */
    fun ringOnAlarmStream(ringing: Boolean) {
        exo.moveSoundTo(if (ringing) ALARM_AUDIO else MEDIA_AUDIO, !ringing, newAudioSession())
        exo.setHandleAudioBecomingNoisy(!ringing)
        this.ringing = ringing
        if (ringing) leaveDevice(playOn = true)
        // An alarm waits for no fresh data: the station was given up before it, and is asked anew.
        if (ringing && phase == Phase.Refreshing) showError()
        exo.volume = 1f
    }

    /**
     * Ends casting for an alarm, and takes that in at once, before the alarm's sound starts: taken
     * in later, it would pause the alarm's station. What plays on the device plays on here with
     * [playOn], and is otherwise left paused.
     */
    fun leaveDevice(playOn: Boolean) {
        if (cast.state.value.device != null) {
            DebugLog.add("alarms: the Cast device is left: an alarm rings on this phone")
        }
        playOnHere = playOn && castSeen.device != null
        cast.leave()
        onCast(cast.state.value)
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
        cast.leave()
        recorder.stop()
        loadJob?.cancel()
        stopConnection()
        stopRelay()
        given = false
        exo.clearMediaItems()
        loaded = null
        applyOutput()
        phase = Phase.Stopped
        forgetSong()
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

    override suspend fun forgetStationConversions() = recorder.forgetConversions()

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
            startedByUser = true
            hadSound = false
            triedFresh = false
            if (playWhenRead) startService()
            begin(station, play = playWhenRead)
        }
    }

    /**
     * Has the live station loaded start from its first address, as [station], its row just read,
     * has them, unless it is not to [play].
     */
    private fun begin(station: EditedStation, play: Boolean = true) {
        addresses = streamCandidates(station.original)
        address = 0
        waitMs = FIRST_WAIT_MS
        if (!play) return publish()
        if (gaveUp() && deviceCouldNot) {
            // The device tries it itself again: it may reach the station by now, and the phone is
            // no way out where the device cannot reach that.
            deviceCouldNot = false
            applyOutput()
        }
        connect()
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
            forRecording = false
            deviceCouldNot = false
            recordAsked = false
            beside = false
            stopConnection()
            // The device stops at once, as the phone does: the next station may take a while to
            // find, or never be found, and a saved recording is given a stream of its own.
            if (output != Output.Phone) {
                onSound(false)
                stopRelay()
                if (castSeen.playback != CastPlayback.Idle) cast.stopMedia()
                given = false
            }
            recorder.newStream()
            noSongInfo.cancel()
            // The time without sound is the item's own: the next one starts it afresh.
            endTrying()
            loaded = next
            applyOutput()
            phase = Phase.Stopped
            forgetSong()
            streamFormat = null
        } finally {
            replacing = false
        }
    }

    /** One try at playing the live station loaded, at its current address. */
    private fun connect() {
        val live = loaded as? Live ?: return
        cancelTries()
        if (addresses.isEmpty()) return fail()
        if (!online.value) {
            waitForNetwork()
            return publish()
        }
        phase = Phase.Connecting
        soundOnThisConnection = false
        song = SongState.NotKnownYet
        // The last connection's picture stays until this one's metadata decides, but nothing comes
        // here from a device that fetches the station itself.
        artworkFromBefore = true
        artworkAloneAtUs = C.TIME_UNSET
        if (output == Output.Device) artworkAddress = null
        noSongInfo.cancel()
        if (output == Output.Device || output == Output.Beside) {
            given = false
            onCastSound()
        }
        publish()
        val url = addresses[address]
        connectJob = scope.launch {
            val stream =
                try {
                    // A saved station's address is as the user entered it: a playlist may be
                    // known only by its content type (docs/playback.md, stream addresses).
                    val saved = live.station.source != StationSource.RadioBrowser
                    resolver.resolve(url, live.station.hls, byType = saved)
                } catch (e: IOException) {
                    DebugLog.add("player: no stream found at $url: $e")
                    null
                }
            if (stream == null) {
                connectionFailed()
            } else if (output == Output.Device) {
                giveStation(live, stream)
            } else {
                givenStream = stream
                if (output == Output.Relay) startRelay()
                // Beside the phone, the device fetches the station itself.
                if (output == Output.Beside && !giveStation(live, stream)) {
                    return@launch
                }
                exo.playWhenReady = true
                prepare(stream.mediaItem())
            }
        }
    }

    /**
     * Has the device play [live]'s [stream] itself; false where it may not, a failed connection.
     * The device asks from inside the home network, and radio-browser's stations can be edited by
     * anyone.
     */
    private suspend fun giveStation(live: Live, stream: StreamAddress): Boolean {
        if (resolver.refuses(stream.url)) {
            castLog("stream not given to the device: its address is not public")
            connectionFailed()
            return false
        }
        val logo = webAddressOrNull(live.station.favicon)?.takeUnless { resolver.refuses(it) }
        val segments = if (stream.hls) resolver.hlsSegments(stream.url) else null
        val details = castDetails(live.station)
        cast.load(castMediaOf(live.station, stream, details, logo, segments))
        given = true
        pausedOnDevice = false
        onCast(cast.state.value)
        return true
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
     * waits that double up to 30 seconds, and at once when the network changes. Meanwhile
     * radio-browser is asked for the station's data, as for one given up, and the tries move to
     * what is new in it ([playFreshData]).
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
        askForFreshData()?.let { asked ->
            triedFresh = true
            scope.launch {
                asked.join()
                if (!playFreshData()) publish()
            }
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

    /**
     * Gives the station up, after Keep trying for without sound or with nothing to try: everything
     * stops, and radio-browser is asked for the station's data. The error waits for that, for
     * [FRESH_DATA_WITHIN_MS] at most, as it may give the player something new to try
     * ([playFreshData]). It comes at once where nothing can come of it, offline or for a station
     * that is not radio-browser's; where that was tried already; and while an alarm rings, whose
     * phone sound goes by the error, and which plays the station again itself.
     */
    private fun fail() {
        if (loaded !is Live) return
        phase = Phase.Refreshing
        if (output == Output.Phone) stopConnection() else takeBack()
        val asked = askForFreshData()
        if (asked == null || ringing) return showError()
        recorder.stop()
        refreshLate.start(FRESH_DATA_WITHIN_MS)
        connectJob = scope.launch {
            asked.join()
            if (!playFreshData()) showError()
        }
        publish()
    }

    /**
     * Asks radio-browser for the live station's data, which updates its row, whatever becomes of
     * the player meanwhile. Null where nothing can come of it: offline, for a station that is not
     * radio-browser's, and where fresh data was tried already.
     */
    private fun askForFreshData(): Job? {
        val station = (loaded as? Live)?.edited?.original ?: return null
        refreshUntilMs = null
        if (triedFresh || !online.value || station.source != StationSource.RadioBrowser) return null
        refreshUntilMs = clock.elapsedRealtime() + FRESH_DATA_WITHIN_MS
        return scope.launch {
            try {
                stations.refreshStation(station.id)
            } catch (_: IOException) {
                // The station stays as stored.
            }
        }
    }

    /**
     * Starts the station once more, as Play does after the error, if its row, just refreshed, holds
     * an address not tried or says anew whether it is HLS; otherwise gives false. It is no start by
     * the user: it goes on as a reconnect does, with the phone kept awake. Nor does it start one
     * that sounds, waits for the network or was paused since the data was asked for.
     */
    private suspend fun playFreshData(): Boolean {
        refreshUntilMs = null
        val id = (loaded as? Live)?.station?.id ?: return false
        val fresh =
            try {
                stationEdits.station(id).first()
            } catch (e: SQLException) {
                if (!isStorageFailure(e)) throw e
                null
            }
        val live = loaded as? Live
        if (fresh == null || live?.station?.id != id) return false
        if (phase != Phase.Refreshing && !triedLong) return false
        val sameKind = fresh.original.hls == live.edited.original.hls
        if (streamCandidates(fresh.original).all { it in addresses && sameKind }) return false
        DebugLog.add("player: trying again with the station's fresh data")
        if (phase == Phase.Connecting) stopConnection()
        endTrying()
        triedFresh = true
        retrying = true
        loaded = Live(fresh)
        begin(fresh)
        return true
    }

    /** The error, the station given up having nothing left to try. */
    private fun showError() {
        cancelTries()
        phase = Phase.Failed
        // The last tries brought no metadata: the song is not known any more, and its picture goes.
        if (artworkFromBefore) artworkAddress = null
        recorder.stop()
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
        } else if (!isOnline && (phase == Phase.Waiting || phase == Phase.Refreshing)) {
            cancelTries()
            waitForNetwork()
            publish()
        } else if (!isOnline) {
            // What is buffered plays on; the player waits for the network once it is spent.
            waitIfSilentOffline()
            publish()
        } else {
            timeDevice()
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
     * Has Media3 load [item], or the item it holds when null, unless it has: every connection to a
     * station and every saved recording loaded passes here.
     */
    private fun prepare(item: MediaItem? = null) {
        item?.let(exo::setMediaItem)
        exo.prepare()
    }

    /** Ends finding the address, a wait between tries and the wait for fresh data. */
    private fun cancelTries() {
        connectJob?.cancel()
        retry.cancel()
        refreshLate.cancel()
    }

    /** Stops loading and any try in progress. */
    private fun stopConnection() {
        cancelTries()
        longNetworkWait.cancel()
        retrying = false
        held = false
        exo.playWhenReady = false
        // Media3's playback thread posts each piece of metadata to the main thread and takes none
        // back. The message goes the same way, so it comes after the last of what is stopped.
        stopsUnderWay++
        exo.stop()
        exo.createMessage { _, _ -> stopsUnderWay-- }.setLooper(Looper.getMainLooper()).send()
    }

    /** Casting changed: the device chosen, or what it does with the station. */
    private fun onCast(now: CastState) {
        // Left at once: a device chosen while an alarm rings here, as nothing rings on a device, or
        // while Cast is off, as in Android's output menu.
        if ((ringing || !castAllowed) && now.device != null) {
            cast.leave()
            return
        }
        val before = castSeen
        castSeen = now
        if (relayRefused.pending && now.link != before.link) {
            relayRefused.start(RELAY_REFUSED_AFTER_MS)
        }
        when {
            now.device != before.device -> onCastDevice(now)
            output == Output.Phone -> Unit
            given -> if (now.playback != before.playback) onCastPlayback(now.playback)
            // The relay may have waited for where the device is, but not for its next try.
            output == Output.Relay && (phase == Phase.Connecting || held) && !relayRetry.pending ->
                startRelay()
        }
        publish()
    }

    /**
     * Choosing a device moves the live station that plays, or tries to, or the saved recording that
     * plays, to it, and tries a station that failed again there. Casting that ends leaves the
     * station or the recording paused on the phone, with a message when it was nobody's doing; but
     * moved to the phone in Android's output menu, it plays on here, as Google asks of an audio
     * app.
     */
    private fun onCastDevice(now: CastState) {
        given = false
        pausedOnDevice = false
        doubted = emptySet()
        beside = false
        recordAsked = false
        // A recording goes on through the phone on the device chosen.
        forRecording = now.device != null && recorder.state.value == RecordingState.InProgress
        deviceCouldNot = false
        val here = now.movedHere || playOnHere
        playOnHere = false
        relayWaitMs = FIRST_WAIT_MS
        stopRelay()
        onSound(false)
        val live = loaded is Live
        when {
            now.device == null && here -> {
                // Through the phone, it reads the station already, unheard; otherwise it begins.
                // A saved recording plays on, heard (applyOutput), or begins to.
                playHere()
                if (live && active()) {
                    if (silent) {
                        applyOutput()
                        // Media3 plays on, so it does not say that the station sounds here now.
                        onSound(exo.isPlaying)
                    } else {
                        stopForPause()
                        play()
                    }
                }
            }
            now.device == null -> {
                if (live && active()) stopForPause()
                if (savedPlays()) pauseSaved()
                when (now.failure) {
                    CastFailure.CouldNotConnect -> playerMessages.send(PlayerMessage.CastingFailed)
                    CastFailure.ConnectionLost -> playerMessages.send(PlayerMessage.CastingLost)
                    CastFailure.NotAvailable,
                    null -> Unit
                }
            }
            loaded is Saved ->
                if (savedPlays()) {
                    applyOutput()
                    sendSavedFrom(exo.currentPosition)
                }
            live && gaveUp() -> playGivenUp()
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

    /**
     * Settings' Cast changed: off, the app looks for no device, and one chosen is left as Stop
     * casting leaves it.
     */
    private fun onCastSwitched(on: Boolean) {
        castAllowed = on
        if (on) return
        cast.search(false)
        cast.leave()
    }

    /** Has the device play the live station from a new connection. */
    private fun castAgain() {
        stopConnection()
        hadSound = false
        startedByUser = true
        connect()
    }

    /**
     * Settings' choice to cast through the phone changed: it holds at once, except that a recording
     * keeps the station going through the phone until another station plays or casting ends.
     */
    private fun onThroughPhone(on: Boolean) {
        if (on == throughPhone) return
        val before = output
        val couldNot = deviceCouldNot
        throughPhone = on
        deviceCouldNot = false
        if (on) beside = false
        if (before == Output.Phone) return
        if (!on && recorder.state.value == RecordingState.InProgress) forRecording = true
        if (output != before) castAnotherWay()
        // It ended in the error the same way: the user asks for it again.
        else if (couldNot && gaveUp()) playGivenUp()
    }

    /**
     * The device plays the station another way now, from a new connection: a station it could not
     * play is tried again.
     */
    private fun castAnotherWay() {
        val wasActive = active()
        val gaveUp = gaveUp()
        phase = Phase.Stopped
        takeBack()
        applyOutput()
        if (gaveUp) play() else if (wasActive) castAgain()
        publish()
    }

    /**
     * The device that fetches the station itself cannot play it, for the reason [why]: it is given
     * the station through the phone, from a new connection, and the message says so. The trying
     * goes on, as Keep trying for counts it: the station is not stopped in between, nor started by
     * the user anew, as [castAnotherWay] has it.
     */
    private fun throughPhoneInstead(why: String) {
        castLog("station goes through the phone instead: $why")
        takeBack()
        deviceCouldNot = true
        applyOutput()
        playerMessages.send(
            if (unmetered.value) PlayerMessage.CastingThroughPhone
            else PlayerMessage.CastingThroughPhoneMetered,
        )
        connect()
    }

    /** Ends what the device was given of the station, which then comes to it another way. */
    private fun takeBack() {
        stopConnection()
        stopRelay()
        given = false
        pausedOnDevice = false
        onCastSound()
        cast.stopMedia()
    }

    /**
     * Times a device that fetches the station itself while it loads or buffers: from when it was
     * given it, or last played, or was connected again, as a lost connection is not its doing. Not
     * while the phone is offline, which could not play it either.
     */
    private fun timeDevice() {
        val loads =
            output == Output.Device &&
                given &&
                phase == Phase.Connecting &&
                online.value &&
                castSeen.link == CastLink.Connected &&
                castSeen.playback == CastPlayback.Loading
        if (!loads) deviceLoads.cancel()
        else if (!deviceLoads.pending) deviceLoads.start(DEVICE_PLAYS_WITHIN_MS)
    }

    /** Settings' choice of what is sent changed: it holds at once, and every device may try it. */
    private fun onCastSoundChosen(sound: CastSound) {
        if (sound == relaySound) return
        relaySound = sound
        refusedBy.clear()
        doubted = emptySet()
        if (output != Output.Relay || gaveUp() || !active() && !savedPlays()) return
        sendAnew()
        onCastSound()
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
                // It has nothing to play before it asks for the recording that waits for it, and
                // counts from then (playHeld).
                if (held) return
                relayWaitMs = FIRST_WAIT_MS
                relayRefused.cancel()
                if (relayPlayingSinceMs == null) {
                    relayPlayingSinceMs = clock.elapsedRealtime()
                    castLog("the device plays")
                }
                if (relaySent.let { it != null && it !in doubted }) doubted = emptySet()
                val stopped =
                    if (loaded is Saved) {
                        !savedPlays() && exo.playbackState != Player.STATE_ENDED
                    } else {
                        phase == Phase.Stopped
                    }
                val resumed = stopped && pausedOnDevice
                pausedOnDevice = false
                // Where the phone reads the station, it is read afresh.
                if (resumed && (output == Output.Relay || output == Output.Beside)) return play()
                if (resumed) phase = Phase.Connecting
            }
            CastPlayback.Paused,
            CastPlayback.Idle -> {
                pausedOnDevice = true
                if (active()) stopForPause()
                if (savedPlays()) pauseSaved()
            }
            CastPlayback.Ended,
            CastPlayback.Failed ->
                if (output == Output.Relay) {
                    // A saved recording paused at its end here plays to its end there.
                    if (active() || savedPlays()) {
                        relayEnded(failed = playback == CastPlayback.Failed)
                    }
                } else if (
                    // A stream that ends without having played was not played either; one that
                    // played has dropped.
                    (playback == CastPlayback.Failed || !soundOnThisConnection) &&
                        output == Output.Device &&
                        phase == Phase.Connecting &&
                        online.value
                ) {
                    throughPhoneInstead("the device could not play it")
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
                (output == Output.Device || output == Output.Beside || exo.isPlaying)
        if (sounds != soundReported) onSound(sounds)
    }

    /**
     * Has Media3 play aloud, or for the relay with its sound off: then it neither asks for audio
     * focus nor pauses for headphones unplugged, since nothing sounds on the phone. Nor does it
     * while an alarm rings, which holds the focus itself.
     */
    private fun applyOutput() {
        val relayed = output == Output.Relay || output == Output.Beside
        allowOffload(!relayed || loaded !is Saved)
        if (relayed == silent) return
        silent = relayed
        exo.volume = if (relayed) 0f else 1f
        val handles = !relayed && !ringing
        exo.setAudioAttributes(exo.audioAttributes, /* handleAudioFocus= */ handles)
        exo.setHandleAudioBecomingNoisy(handles)
    }

    /**
     * Allows Media3 to offload the audio, as it was built to, or not. A saved recording sent to the
     * device is decoded: read from storage far faster than it plays, offloaded it would be read up
     * to a minute ahead (docs/playback.md, capture), and the relay, which takes the frames as they
     * are read, would hold that much, more than it keeps of uncompressed audio, and give a device
     * that connects only the newest of it. Decoded, it is read less than a second ahead, at the
     * pace it plays, as a station is. Media3 selects the track again, and reads again from where
     * the sound is.
     */
    private fun allowOffload(allowed: Boolean) {
        val parameters = exo.trackSelectionParameters
        val wanted = if (allowed) builtOffload() else AudioOffloadPreferences.DEFAULT
        if (parameters.audioOffloadPreferences == wanted) return
        exo.trackSelectionParameters =
            parameters.buildUpon().setAudioOffloadPreferences(wanted).build()
    }

    /**
     * Gives the device a new stream of the saved recording, from [positionMs]: the one before ends,
     * and the recording is held there until the device asks for the new one.
     */
    private fun sendSavedFrom(positionMs: Long) {
        stopRelay()
        given = false
        hold()
        exo.seekTo(positionMs)
        startRelay()
    }

    /**
     * Gives the device a new stream of what plays: a station's from what the phone reads next, a
     * saved recording's from where it is.
     */
    private fun sendAnew() {
        if (loaded is Saved) return sendSavedFrom(exo.currentPosition)
        given = false
        stopRelay()
        startRelay()
    }

    /**
     * Holds the saved recording where it is, for a new stream to begin there. A device may take
     * half a minute to ask for its stream, as a television in standby does, and is then given at
     * most the newest 10 seconds read: played meanwhile, the recording would lose its start. Media3
     * stops, and loads the recording again, paused, once the relay has started ([startRelay]), so
     * that the relay takes all that is read from there on, and nothing read before: after a seek
     * back, frames from before it would pass for frames read again, and leave out all up to them.
     */
    private fun hold() {
        held = true
        exo.playWhenReady = false
        exo.stop()
    }

    /** The device has asked for the stream of the saved recording held, if it has: it plays. */
    private fun playHeld() {
        if (!held || !given || !relay.fetched.value) return
        relayLog("the device asked for the recording, which waited for it")
        // It has had no sound to play until now.
        relayRefused.start(RELAY_REFUSED_AFTER_MS)
        playHere()
        // One that said before it asked that it plays, as a DLNA device may as it takes the order
        // to, does not say it again.
        if (cast.state.value.playback == CastPlayback.Playing) onCastPlayback(CastPlayback.Playing)
        publish()
    }

    /** Has Media3 play the saved recording held, if one is, from where it is. */
    private fun playHere() {
        if (!held) return
        held = false
        prepare()
        exo.play()
    }

    /** Starts the relay for the device, unless it runs, and gives the station to the device. */
    private fun startRelay() {
        val device = castSeen.address ?: return
        // A device that lists what it plays, with uncompressed audio and without AAC, gets the
        // first.
        val refused =
            refusedBy[castSeen.device?.id].orEmpty() +
                listOfNotNull(RelayOutput.Safe.takeIf { castSeen.listsPcmNotAac })
        val pcm = pcmFormOf(castSeen.device?.kind)
        if (output != Output.Relay || relayUrl != null || relayJob?.isActive == true) return
        relayRetry.cancel()
        given = false
        pausedOnDevice = false
        relayLog("starting")
        val station = loaded?.station
        relayPicture = station?.let {
            scope.async { withTimeoutOrNull(PICTURE_WAIT_MS) { castPicture(it) } }
        }
        relayJob = scope.launch {
            val url = relay.start(device, relaySound, refused, pcm, anew = loaded is Saved)
            if (url == null) {
                // Only for a recording, the device can fetch the station itself beside the phone.
                if (forRecording && !throughPhone) cannotReachPhone() else relayFailed()
            } else {
                relayUrl = url
                if (held) prepare()
                // Where the phone reads already, as a station that goes on, what is sent is known
                // at the next frame read, and given then (init).
                if (relay.output.value != null) giveRelay()
                // It may have ended before its address was known here.
                relay.ended.value?.let(::relayEndedItself)
            }
            publish()
        }
    }

    /**
     * Gives the device the relay's address as soon as the relay knows what it sends, which it does
     * once the phone has read the station's format, as it begins to buffer: the device starts its
     * player meanwhile, and the relay holds its connection until there is sound. The station's
     * picture goes with it, if the phone has it soon: it cannot be given later without starting the
     * stream again. A relay that still knows nothing [RELAY_KNOWN_WITHIN_MS] after the station
     * sounds here, or a saved recording held is ready to, has ended by itself: one just started, as
     * when the format chosen changes while the station plays, knows at the next frame read.
     */
    private fun giveRelay() {
        if (!canGiveRelay() || relayGiving?.isActive == true) return
        val url = relayUrl ?: return
        val station = (loaded ?: return).station
        if (relay.output.value == null) {
            val reads = exo.isPlaying || held && exo.playbackState == Player.STATE_READY
            if (reads && !relayUnknown.pending) relayUnknown.start(RELAY_KNOWN_WITHIN_MS)
            return
        }
        relayUnknown.cancel()
        relayGiving = scope.launch {
            val jpeg = relayPicture?.await()
            // Another start of the relay has another address, and gives itself.
            if (relayUrl != url || !canGiveRelay()) return@launch
            val sent = relay.output.value
            if (sent == null) return@launch relayEndedItself(relay.ended.value)
            val picture = jpeg?.let { relay.picture(it) }
            relayLog("given to the device, sending ${sent.forLog()}")
            cast.load(castRelayOf(station, url, sent, castDetails(station), picture))
            given = true
            relaySent = sent
            relayPlayingSinceMs = null
            relayRefused.start(RELAY_REFUSED_AFTER_MS)
            playHeld()
            publish()
        }
    }

    private fun canGiveRelay() =
        output == Output.Relay && relayUrl != null && !given && (held || exo.playWhenReady)

    /** The device has not begun to play what it was given: a lost connection is not its doing. */
    private fun relayNotPlayed() {
        when {
            castSeen.link != CastLink.Connected -> relayRefused.start(RELAY_REFUSED_AFTER_MS)
            !relay.reached.value -> cannotReachPhone()
            // It looked at the stream of a recording, and never asked for it: AAC too is not what
            // it plays. Nothing else would end the recording's wait, as Keep trying for ends a
            // station's.
            held -> {
                relayEnded(failed = true)
                // Media3 has nothing to say of a pause while the recording is held.
                publish()
            }
            // AAC plays nearly everywhere, and uncompressed audio is the last thing to send: one
            // that does not sound yet is not refused.
            relaySent != RelayOutput.Safe && relaySent !is RelayOutput.Pcm -> relayEnded()
        }
    }

    /**
     * The device cannot get the station from the phone at all, as a VPN on the phone can stop it.
     * Through the phone only for a recording, the device fetches the station itself, while the
     * phone reads it on unheard and records it. Through the phone as the device could not play it
     * by itself, nothing is left to try: the error. Through the phone by Settings' choice, which
     * the device cannot follow, or with a recording under way, casting ends, and the station plays
     * on here, recording and all.
     */
    private fun cannotReachPhone() {
        relayLog("the device cannot reach the phone")
        stopRelay()
        given = false
        if (!throughPhone && forRecording) {
            beside = true
            applyOutput()
            val live = loaded as? Live ?: return publish()
            val stream = givenStream
            if (stream != null && active()) {
                scope.launch { giveStation(live, stream) }
            }
        } else if (deviceCouldNot && recorder.state.value != RecordingState.InProgress) {
            fail()
        } else {
            playOnHere = true
            cast.leave()
            playerMessages.send(PlayerMessage.CastingPlaysHere)
        }
        publish()
    }

    /**
     * The device stopped playing what the phone sends, or did not begin to; it [failed], when it
     * says it could not play it. What it did not play, or not for long, may be why, and it is sent
     * the next in line. AAC, which nearly every device plays, is why only where it failed without
     * having begun to play: AAC that played at all or dropped did so for another reason. Otherwise
     * the first in line is tried again; a saved recording is not, but paused here, as a pause on
     * the device would.
     */
    private fun relayEnded(failed: Boolean = false) {
        val sent = relaySent
        val played = relayPlayingSinceMs?.let {
            clock.elapsedRealtime() - it >= RELAY_PLAYS_AFTER_MS
        }
        val refused = if (sent == RelayOutput.Safe) failed && played == null else played != true
        if (refused && sendNextInLine(sent)) return
        trustDoubted()
        if (loaded is Saved) pauseSaved() else relayFailed()
    }

    /**
     * Sends the device the next in line of what [relay] can send after [sent], at once, and so from
     * then on, if it plays that: AAC, and after AAC uncompressed audio. False where nothing comes
     * after it.
     */
    private fun sendNextInLine(sent: RelayOutput?): Boolean {
        val device = castSeen.device?.id
        if (sent == null || sent is RelayOutput.Pcm || device == null) return false
        relayLog("${sent.forLog()} did not play")
        refusedBy[device] = refusedBy[device].orEmpty() + sent
        doubted = doubted + sent
        sendAnew()
        onCastSound()
        publish()
        return true
    }

    /** Nothing in line played, so the format was not why: what is [doubted] may be sent again. */
    private fun trustDoubted() {
        val device = castSeen.device?.id
        if (device != null && doubted.isNotEmpty()) {
            refusedBy[device] = refusedBy[device].orEmpty() - doubted
        }
        doubted = emptySet()
    }

    /**
     * The device stopped playing what the phone sends, or it cannot be sent: tried again from a new
     * start, with a new address, since the phone's own may have changed. The waits double as
     * between connections, and Keep trying for ends them. A saved recording waits meanwhile, and
     * plays on here once half a minute of tries has given it no stream.
     */
    private fun relayFailed() {
        if (loaded is Saved && relayWaitMs == LONGEST_WAIT_MS) return cannotReachPhone()
        given = false
        stopRelay()
        if (loaded is Saved) hold()
        relayRetry.start(relayWaitMs)
        relayWaitMs = waitAfterMs(relayWaitMs)
    }

    /**
     * What the device is sent of the station or the saved recording while it is cast; null until
     * the relay knows.
     */
    private fun castSent(): CastSent? =
        when (output) {
            Output.Phone -> null
            Output.Device,
            Output.Beside -> CastSent.FromStation
            Output.Relay -> {
                when (val sent = relay.output.value) {
                    null -> null
                    is RelayOutput.Pcm -> CastSent.Uncompressed
                    is RelayOutput.Encoded if !sent.converted -> CastSent.AsItIs(sent.format)
                    is RelayOutput.Encoded -> {
                        val target = ConvertedFormat.entries.first { it.recorded == sent.format }
                        CastSent.Converted(sent.format, relaySound.bitrateOf(target))
                    }
                }
            }
        }

    /**
     * The relay has ended its stream by itself, whether the device had it yet or not: the device is
     * given another, whatever it makes of this one. A Chromecast says that it ended; a DLNA device
     * only that it is stopped, as by someone there. What the phone could not convert to is followed
     * by the next in line. Where the station changed its format, or [end] is not known, the same is
     * tried again.
     */
    private fun relayEndedItself(end: RelayEnd?) {
        if (relayUrl == null || !active() && !savedPlays()) return
        relayLog("ended by itself: ${end?.why ?: "reason not known"}")
        if (end?.why == RelayEnd.Why.ConversionFailed) {
            if (sendNextInLine(end.sent)) return
            trustDoubted()
        }
        relayFailed()
        onCastSound()
        publish()
    }

    /** The relay still knows nothing of what it sends, the station sounding here: it has ended. */
    private fun relayStillUnknown() {
        if (given || relay.output.value != null) return
        relayEndedItself(relay.ended.value)
    }

    private fun stopRelay() {
        relayRetry.cancel()
        relayRefused.cancel()
        relayUnknown.cancel()
        relayJob?.cancel()
        relayGiving?.cancel()
        relayPicture?.cancel()
        relayPicture = null
        relayUrl = null
        relay.stop()
    }

    private fun onSound(isPlaying: Boolean) {
        val live = loaded as? Live
        if (isPlaying && live != null) {
            hadSound = true
            triedFresh = false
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
            if (artworkFromBefore) artworkAddress = null
            publish()
        }
    }

    /** No song is known, nor its picture, as something else is loaded, or nothing. */
    private fun forgetSong() {
        song = SongState.NotKnownYet
        artworkAddress = null
    }

    /**
     * One piece of the stream's timed [metadata]: its song information and the address of its
     * picture, shown in one change. The address is text from the network, so it is checked as any
     * address is, and one that fails counts as none. A piece with neither text nor an address, as
     * stations send between songs, keeps the song and its picture. HLS stations may send a song's
     * address and its title in two tags, one right after the other: a title keeps the address that
     * came alone right before it (docs/playback.md, song artwork).
     *
     * A piece of a connection already stopped is not read ([stopsUnderWay]): another station may be
     * loaded by then.
     */
    private fun onStreamMetadata(metadata: Metadata) {
        if (loaded !is Live || stopsUnderWay > 0) return
        val timeUs = metadata.presentationTimeUs
        val text = songText(metadata)
        val address = webAddressOrNull(songArtworkAddress(metadata))?.toString()
        if (address != null) {
            artworkAddress = address
            artworkFromBefore = false
        } else if (!text.isNullOrEmpty()) {
            val justBefore =
                artworkAloneAtUs != C.TIME_UNSET &&
                    timeUs - artworkAloneAtUs <= TITLE_AFTER_ARTWORK_US
            if (!justBefore) artworkAddress = null
            artworkFromBefore = false
        }
        if (address != null || text != null) {
            val alone = text == null && metadata.get(0) is Id3Frame
            artworkAloneAtUs = if (alone) timeUs else C.TIME_UNSET
        }
        text?.let { onSongText(it, timeUs) }
        publish()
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
        timeDevice()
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
        // The wait for fresh data has a time of its own, and Keep trying for starts again after it.
        val refreshing = phase == Phase.Refreshing
        val trying =
            !refreshing &&
                (status == PlayerStatus.Connecting || status == PlayerStatus.Reconnecting)
        if (item is Live && trying) {
            if (!giveUp.pending && !triedLong) {
                val nowMs = clock.elapsedRealtime()
                val since = tryingSinceMs ?: nowMs
                tryingSinceMs = since
                giveUpAtMs = since + (keepTryingMs ?: GIVE_UP_AFTER_MS)
                giveUp.start((giveUpAtMs - nowMs).coerceAtLeast(0))
            }
        } else {
            endTrying()
        }
        // On the phone, Media3 keeps it awake for the first try.
        val keepAwake = retrying || item is Live && trying && output != Output.Phone
        mutableAwakeUntil.value =
            when {
                refreshing || triedLong -> refreshUntilMs
                keepAwake -> giveUpAtMs
                else -> null
            }
        countSleep(
            item != null &&
                (sleepThroughPauses ||
                    status != PlayerStatus.Paused && status != PlayerStatus.Error),
        )
        val recording =
            when {
                item !is Live -> RecordingState.NotKnownYet
                // Record moves the station through the phone, which then records it, unless the
                // phone has read it and knows that it cannot.
                output == Output.Device &&
                    recorder.state.value != RecordingState.UnsupportedFormat ->
                    RecordingState.Available
                else -> recorder.state.value
            }
        mutableState.value =
            PlayerState(
                item = item?.item,
                status = status,
                song = if (item is Live) song else SongState.NotKnownYet,
                songArtwork = artworkAddress.takeIf { artworkAllowed && item is Live },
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
                castSent = castSent(),
            )
        mutableWantsToPlay.value = wantsToPlayNow()
        showProgress()
    }

    /** The trying without sound is over, and the next has all of Keep trying for again. */
    private fun endTrying() {
        giveUp.cancel()
        tryingSinceMs = null
        retrying = false
        triedLong = false
        connections.underneath = true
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
            Phase.Waiting,
            Phase.Refreshing -> trying()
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
            held || exo.playWhenReady && exo.playbackState == Player.STATE_BUFFERING ->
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
            DebugLog.add("sleep timer: ended, stopping playback and any recording")
            recorder.stop()
            pause()
        } else {
            DebugLog.add("sleep timer: ended, nothing playing")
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

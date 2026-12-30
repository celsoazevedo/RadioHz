package com.celsoazevedo.radiohz.playback

import android.content.Context
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.test.utils.FakeClock
import androidx.media3.test.utils.robolectric.RobolectricUtil
import androidx.media3.test.utils.robolectric.TestPlayerRunHelper
import androidx.test.core.app.ApplicationProvider
import com.celsoazevedo.radiohz.data.FakeFavouriteRepository
import com.celsoazevedo.radiohz.data.FakeHistoryRepository
import com.celsoazevedo.radiohz.data.FakeRecordingIndex
import com.celsoazevedo.radiohz.data.FakeSettingsRepository
import com.celsoazevedo.radiohz.data.FakeStationEditRepository
import com.celsoazevedo.radiohz.data.FakeStationRepository
import com.celsoazevedo.radiohz.data.HistoryRepository
import com.celsoazevedo.radiohz.data.RecordingRepository
import com.celsoazevedo.radiohz.data.StationEditRepository
import com.celsoazevedo.radiohz.data.image.FakeLogoStore
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.playback.cast.CastOutput
import com.celsoazevedo.radiohz.playback.cast.CastRelay
import com.celsoazevedo.radiohz.playback.cast.FakeCastOutput
import com.celsoazevedo.radiohz.playback.cast.FakeRelay
import com.celsoazevedo.radiohz.playback.cast.castSoundOf
import com.celsoazevedo.radiohz.playback.recording.FakeRecorder
import com.celsoazevedo.radiohz.playback.recording.Recorder
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.backgroundWorkScope
import com.celsoazevedo.radiohz.testing.stopAndJoin
import com.celsoazevedo.radiohz.testing.testHttpClientFactory
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.robolectric.Shadows.shadowOf

/**
 * Makes the recorder for a [PlayerRig] from the rig's context, Media3's [clock], the recordings
 * [index], the player's [send] for messages and the [scope] for the recorder's background work.
 */
internal typealias MakeRecorder<R> =
    (
        context: Context,
        clock: Clock,
        index: FakeRecordingIndex,
        send: (PlayerMessage) -> Unit,
        scope: CoroutineScope,
    ) -> R

/**
 * Runs the main looper, and Media3 with it, until [condition] holds. This wait is the one part of
 * the playback tests that runs in real time, on Media3's loader threads and Robolectric's codec
 * threads, so its guard is long enough for a machine busy with other builds: it only ends a test
 * that would otherwise hang.
 */
internal fun runMainLooperUntil(condition: () -> Boolean) =
    try {
        RobolectricUtil.runMainLooperUntil({ condition() }, REAL_TIME_GUARD_MS, Clock.DEFAULT)
    } catch (e: TimeoutException) {
        // What every thread was doing, so that a wait that never ends can be told from a slow one.
        val threads =
            Thread.getAllStackTraces().entries.joinToString("\n\n") { (thread, stack) ->
                "${thread.name} (${thread.state})\n" + stack.joinToString("\n") { "    at $it" }
            }
        throw AssertionError("No result in ${REAL_TIME_GUARD_MS / 1000} s. Threads:\n$threads", e)
    }

private const val REAL_TIME_GUARD_MS = 60_000L

/**
 * Media3's fake clock, starting at [bootTimeMs] and not moving by itself, on which the phone can
 * also [sleep]: in a phone's deep sleep the elapsed real time and the time of day move on, while
 * the uptime, on which Android's `Handler` delays count, stands still, so no timer runs.
 */
@OptIn(UnstableApi::class)
internal class SleepingClock(bootTimeMs: Long) :
    FakeClock(bootTimeMs, 0, /* isAutoAdvancing= */ false) {
    private var sleptMs = 0L

    @Synchronized
    fun sleep(ms: Long) {
        sleptMs += ms
    }

    @Synchronized override fun elapsedRealtime(): Long = super.elapsedRealtime() + sleptMs

    @Synchronized override fun currentTimeMillis(): Long = super.currentTimeMillis() + sleptMs

    @Synchronized override fun uptimeMillis(): Long = super.elapsedRealtime()
}

/**
 * The rig with the recorder seam's fake, for the player's own tests. The player can cast, as in the
 * app: with the test's [cast] and [relay], or with fakes, and then no device is chosen. It runs on
 * [main].
 */
@OptIn(UnstableApi::class)
internal fun PlayerRig(
    cast: CastOutput = FakeCastOutput(),
    relay: CastRelay = FakeRelay(),
    main: CoroutineDispatcher = Dispatchers.Main.immediate,
): PlayerRig<FakeRecorder> =
    PlayerRig(cast, relay, main) { context, clock, index, _, _ ->
        FakeRecorder(context, clock, index)
    }

/**
 * The real player for JVM tests, under Robolectric, with the shared data fakes, the recorder
 * [makeRecorder] makes (the recorder seam's fake, or the real one for the recording tests) and a
 * local [server] reached through the test HTTP client factory. Media3 runs on [mediaClock], which
 * moves by itself, as in Media3's own tests. The player's timers run on [timers], which starts at
 * [SampleData.NOW] and moves only when the test calls [passTime] or lets the phone sleep, so every
 * wait the player makes is the test's to give.
 *
 * The player's coroutines run on [main]. `Dispatchers.Main.immediate` starts and resumes each at
 * once. `Dispatchers.Main` posts, as the app's `MainScope()` does, so that whatever the main thread
 * is doing ends first: a test about the order of things runs on it too.
 *
 * Tests that decode MP3 or AAC need `ShadowMediaCodecConfig` as a rule. Call [close] after each: it
 * stops the player's and the recorder's work, releases Media3's player, and fails a test whose
 * player gave [cast] a command with no device chosen.
 */
@OptIn(UnstableApi::class)
internal class PlayerRig<R : Recorder>(
    private val cast: CastOutput,
    relay: CastRelay,
    main: CoroutineDispatcher = Dispatchers.Main.immediate,
    makeRecorder: MakeRecorder<R>,
) {
    /** With no Cast device chosen, as every test but casting's. */
    constructor(
        makeRecorder: MakeRecorder<R>,
    ) : this(FakeCastOutput(), FakeRelay(), makeRecorder = makeRecorder)

    val context: Context = ApplicationProvider.getApplicationContext()
    val server = StreamServer()
    val timers = SleepingClock(SampleData.NOW.toEpochMilli())
    val mediaClock = FakeClock(/* isAutoAdvancing= */ true)

    val stations = FakeStationRepository()

    /** The user's edits of [stations], over which the player reads the station to play. */
    val stationEdits = FakeStationEditRepository(stations)

    val favourites = FakeFavouriteRepository(stations)
    val history = FakeHistoryRepository(stations, favourites)

    /** Where the player's writes to History go: [history], or the app's own, given by a test. */
    var historyStore: HistoryRepository = history

    /** The History switch the player's listening history follows. */
    val historyOn = MutableStateFlow(true)
    val recordings = FakeRecordingIndex(stations)
    val settings = FakeSettingsRepository()
    val online = MutableStateFlow(true)

    /** The phone's default network, by its handle; null while offline. */
    val network = MutableStateFlow<Long?>(1)

    /** Whether the phone's network is not metered; it stays as it was while offline. */
    val unmetered = MutableStateFlow(true)

    /**
     * What the player told the data layer and read from it, in order: `inUse <id>`, `read <id>`.
     */
    val dataEvents = CopyOnWriteArrayList<String>()
    var serviceStarts = 0
        private set

    var screensClosed = 0
        private set

    /** The picture of a station that a relay serves; none unless a test gives one. */
    var castPicture: suspend (Station) -> ByteArray? = { null }

    val scope = CoroutineScope(SupervisorJob() + main)

    val logos = FakeLogoStore()

    /** The media session's artwork, from [logos], made only for the tests that build a session. */
    val artwork by lazy { StationArtwork(context, stations, logos.imageLoader, scope) }

    val messages = PlayerMessages(settings, scope)
    private val background = backgroundWorkScope()
    val recorder = makeRecorder(context, mediaClock, recordings, messages::send, background)
    private val streamClient = testHttpClientFactory().streamClient()
    val connections = StreamConnections(streamClient)
    /**
     * Media3's stuck-player checks are off. They time out on [mediaClock], which moves on as fast
     * as the playback thread loops while it waits for Media3's other threads, Robolectric's codec
     * threads and the loader reading from the [server]: on a busy machine their minutes pass in a
     * few seconds of real time, and playback would fail as stuck. No test is about them.
     *
     * Media3's buffer takes any test stream whole. Robolectric's audio decoders give no sound, so
     * the audio renderer never holds sound waiting to play, and it is ready only once it has read
     * the stream to its end. By default Media3 stops loading 50 seconds ahead, and with a longer
     * stream whether the loader has reached the end by then depends on how the threads are
     * scheduled: when it has not, the player stays connecting for ever (`PlayerRigTest`).
     */
    val exo =
        buildExoPlayer(context, recorder, connections, StationLoadControl(), relay) {
            setClock(mediaClock)
            setStuckBufferingDetectionTimeoutMs(Int.MAX_VALUE)
            setStuckPlayingDetectionTimeoutMs(Int.MAX_VALUE)
            setStuckPlayingNotEndingTimeoutMs(Int.MAX_VALUE)
            setStuckSuppressedDetectionTimeoutMs(Int.MAX_VALUE)
            setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(
                        Int.MAX_VALUE,
                        Int.MAX_VALUE,
                        DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS,
                        DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
                    )
                    .build(),
            )
        }

    /** The player's writes to History, in order: `start`, `heard`, `track <text>`, `end`. */
    val historyWrites = CopyOnWriteArrayList<String>()

    /** The times the player gave the tracks it wrote to History, in order. */
    val trackTimes = CopyOnWriteArrayList<Instant>()

    private val watchedHistory =
        object : HistoryRepository by history {
            override suspend fun startSession(stationId: String, at: Instant) =
                historyStore.startSession(stationId, at).also { historyWrites += "start" }

            override suspend fun heard(sessionId: Long, at: Instant) =
                historyStore.heard(sessionId, at).also { historyWrites += "heard" }

            override suspend fun addTrack(sessionId: Long, at: Instant, song: Song) =
                historyStore.addTrack(sessionId, at, song).also {
                    trackTimes += at
                    historyWrites += "track ${song.text}"
                }

            override suspend fun endSession(sessionId: Long, at: Instant) =
                historyStore.endSession(sessionId, at).also { historyWrites += "end" }
        }

    /**
     * While set, each read of a station's or a recording's row waits until it completes: a read
     * slower than everything else the main looper runs, as the app's database read can be.
     */
    var readsHeld: CompletableDeferred<Unit>? = null

    /** Whether a station's row cannot be read, as in a damaged database. */
    @Volatile var rowsUnreadable = false

    /**
     * The stations with their edits, read as the app's database reads them: the row comes later, on
     * a later turn of the main looper, so that whatever the player is asked in between finds it
     * still reading.
     */
    private val watchedStationEdits =
        object : StationEditRepository by stationEdits {
            override fun station(stationId: String) =
                stationEdits.station(stationId).onStart {
                    dataEvents += "read $stationId"
                    readsHeld?.await()
                    yield()
                    if (rowsUnreadable) throw SQLiteDatabaseCorruptException()
                }
        }

    /**
     * The recordings, read as the app's database reads them, on a later turn of the main looper.
     */
    private val watchedRecordings =
        object : RecordingRepository by recordings {
            override val recordings =
                this@PlayerRig.recordings.recordings.onStart {
                    readsHeld?.await()
                    yield()
                }
        }

    val player =
        ExoRadioPlayer(
            exo = exo,
            clock = timers,
            stations = stations,
            stationEdits = watchedStationEdits,
            recordings = watchedRecordings,
            listening =
                ListeningHistory(
                    watchedHistory,
                    stations,
                    historyOn,
                    exo::streamPositionUs,
                    timers,
                    scope,
                ),
            recorder = recorder,
            continueAfterPause = settings.settings.map { it.continueAfterPause },
            playerMessages = messages,
            resolver = StreamResolver(streamClient),
            online = online,
            network = network,
            keepTrying = settings.settings.map { it.keepTrying },
            songArtwork = settings.settings.map(::songArtworkChoiceOf),
            unmetered = unmetered,
            connections = connections,
            setStationInUse = { dataEvents += "inUse $it" },
            startService = { serviceStarts++ },
            newAudioSession = { Util.generateAudioSessionId(context) },
            onExit = { screensClosed++ },
            scope = scope,
            cast = cast,
            castOn = settings.settings.map { it.cast },
            relay = relay,
            castThroughPhone = settings.settings.map { it.castThroughPhone },
            castSound = settings.settings.map(::castSoundOf),
            castDetails = { "About ${it.name}" },
            castPicture = { castPicture(it) },
        )

    init {
        // Media3 makes the audio session's ID on a thread of its own as its player is built, and
        // tells the player once it has, as an event (ExoPlayerImpl, Media3 1.11). Each event brings
        // the player's state and progress up to date, so this one would otherwise come at any
        // moment of a test, the later the busier the machine.
        runMainLooperUntil { exo.audioSessionId != C.AUDIO_SESSION_ID_UNSET }
    }

    /** A stored station whose resolved address is [path] on the [server], with no plain address. */
    fun station(
        path: String,
        hls: Boolean = false,
        id: String = SampleData.harbourJazz.id,
        name: String = SampleData.harbourJazz.name,
    ): Station =
        SampleData.harbourJazz
            .copy(id = id, name = name, urlResolved = server.url(path), url = "", hls = hls)
            .also { stations.put(it) }

    /** Has radio-browser hold [path] on the [server] as [station]'s address by now. */
    fun move(station: Station, path: String): Station =
        station.copy(urlResolved = server.url(path)).also { stations.fresh[it.id] = it }

    /** Has radio-browser's answer to each refresh of a station wait for [answer]. */
    fun holdTheAnswer() {
        stations.freshArrives = CompletableDeferred()
    }

    /** Gives the answers held. */
    fun answer() {
        stations.freshArrives.complete(Unit)
        passTime(0)
    }

    /** The time on [timers]. */
    fun now(): Instant = Instant.ofEpochMilli(timers.currentTimeMillis())

    /** Runs the main looper, and Media3 with it, until [condition] holds. */
    fun runUntil(condition: () -> Boolean) = runMainLooperUntil(condition)

    fun runUntilStatus(status: PlayerStatus) = runUntil { player.state.value.status == status }

    /**
     * Runs the main looper, and Media3 with it, until [condition] holds or [BOUNDED_WAIT_MS] of
     * real time have passed, and says whether it held: for a wait that ends only if the player does
     * what the test asserts, so that the assertion, not the guard, names the fault.
     */
    fun holdsSoon(condition: () -> Boolean): Boolean =
        try {
            RobolectricUtil.runMainLooperUntil({ condition() }, BOUNDED_WAIT_MS, Clock.DEFAULT)
            true
        } catch (_: TimeoutException) {
            false
        }

    /**
     * Runs until Media3's playback thread has handled every command the player has given it, and
     * the main thread what that sent back (TestPlayerRunHelper), with the same guard as [runUntil].
     */
    fun runUntilMedia3HasHandledItsCommands() =
        TestPlayerRunHelper.advance(exo)
            .withTimeoutMs(REAL_TIME_GUARD_MS)
            .untilPendingCommandsAreFullyHandled()

    /**
     * Runs until the player has handled the end or failure of its [connections]th connection and
     * stopped Media3: it is waiting to try again, or for the network. Media3 reports an error
     * before the player reacts to it, and keeps it after stopping, so the sign is that the player
     * no longer wants Media3 to play.
     */
    fun runUntilStopped(connections: Int = server.requests.size.coerceAtLeast(1)) = runUntil {
        server.requests.size >= connections &&
            exo.playbackState == Player.STATE_IDLE &&
            !exo.playWhenReady
    }

    /**
     * Moves the player's timers on by [ms] and runs what falls due on the main looper. The tasks
     * run are counted: Media3's clock, which moves by itself, can keep the main looper busy for
     * ever.
     */
    fun passTime(ms: Long) {
        timers.advanceTime(ms)
        val main = shadowOf(Looper.getMainLooper())
        repeat(MAX_TASKS) {
            if (main.isIdle) return
            main.runOneTask()
        }
    }

    /** Turns Settings' Song artwork [on] or off, as [continueAfterPause] turns its own setting. */
    fun songArtwork(on: Boolean) {
        settings.settings.update { it.copy(songArtwork = on) }
        passTime(0)
    }

    /**
     * Turns Settings' Continue after a pause [on] or off, and runs what is due on the main looper,
     * where the player reads it.
     */
    fun continueAfterPause(on: Boolean) {
        settings.settings.update { it.copy(continueAfterPause = on) }
        passTime(0)
    }

    /**
     * Has Android tell Media3 of a [change] of audio focus (`AudioManager.AUDIOFOCUS_LOSS`,
     * `AUDIOFOCUS_LOSS_TRANSIENT`, `AUDIOFOCUS_GAIN`), on its playback thread, as Android does.
     */
    fun changeAudioFocus(change: Int) {
        val audioManager = context.getSystemService(AudioManager::class.java)
        Handler(exo.playbackLooper).post {
            shadowOf(audioManager).lastAudioFocusRequest.listener.onAudioFocusChange(change)
        }
    }

    fun close() {
        scope.cancel()
        player.release()
        background.stopAndJoin()
        server.close()
        // The real outputs do nothing with them, so nothing else would show the fault.
        if (cast is FakeCastOutput && !cast.expectsNoDevice) {
            assertEquals("Given to no Cast device", emptyList<String>(), cast.toNoDevice)
        }
    }

    private companion object {
        const val MAX_TASKS = 2_000

        /** A third of the guard: long for a local server on a busy machine, short for a failure. */
        const val BOUNDED_WAIT_MS = REAL_TIME_GUARD_MS / 3
    }
}

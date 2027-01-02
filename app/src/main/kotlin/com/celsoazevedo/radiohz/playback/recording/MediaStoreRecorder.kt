package com.celsoazevedo.radiohz.playback.recording

import android.content.Context
import android.os.Handler
import android.os.ParcelFileDescriptor
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.source.MediaSource
import com.celsoazevedo.radiohz.data.DebugLog
import com.celsoazevedo.radiohz.data.PhoneClock
import com.celsoazevedo.radiohz.data.RecordingIndex
import com.celsoazevedo.radiohz.data.isStorageFailure
import com.celsoazevedo.radiohz.data.model.ConvertedFormat
import com.celsoazevedo.radiohz.data.model.KeepFor
import com.celsoazevedo.radiohz.data.model.RecordingConversion
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.model.RecordingLimit
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.SourceFormat
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.StationConversion
import com.celsoazevedo.radiohz.data.notKept
import com.celsoazevedo.radiohz.data.readAgainAfterStorageFailures
import com.celsoazevedo.radiohz.data.storedFormat
import com.celsoazevedo.radiohz.data.validation.recordingFileName
import com.celsoazevedo.radiohz.data.validation.recordingFileNameOrNull
import com.celsoazevedo.radiohz.data.within
import com.celsoazevedo.radiohz.playback.PlayerMessage
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.RecordingStorage
import com.celsoazevedo.radiohz.playback.StreamCodec
import com.celsoazevedo.radiohz.playback.key
import com.celsoazevedo.radiohz.playback.streamFormatOf
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.time.Clock
import java.time.Duration as JavaDuration
import java.time.Instant
import java.time.LocalDateTime
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration
import kotlin.time.Duration.Companion.microseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Below this much free space on the storage recordings go to, in bytes, recording does not start,
 * and stops: 100 MB (docs/playback.md, writing). It is checked each time the file is synced, every
 * 30 seconds or after [SYNC_EVERY_BYTES], 24 MB, whichever comes first, so at most about 24 MB more
 * is written below it, and a full queue adds about 4 MB. MP3 and AAC never reach 24 MB in 30
 * seconds: ADTS frames of 8,191 bytes 93.75 times a second (96 kHz) are under that; FLAC at a high
 * rate may.
 */
internal const val MIN_FREE_BYTES = 100L * 1024 * 1024

/**
 * The most captured audio, in bytes, waiting for the writer: minutes of audio at radio bitrates. A
 * recording whose writer falls this far behind stops rather than hold up playback.
 */
internal const val QUEUE_BYTES = 4L * 1024 * 1024

/**
 * How long after the last change of format heard in a station's recordings they are converted from
 * the start: then a copy is tried again, in case the station has stopped.
 */
private val CHANGE_REMEMBERED: JavaDuration = JavaDuration.ofDays(90)

/** A change of format heard this soon after the last one kept is not written: one a day will do. */
private val CHANGE_RESOLUTION: JavaDuration = JavaDuration.ofDays(1)

/**
 * The recorder (docs/playback.md, recording): sees the frames of the station playing as the player
 * reads them ([CapturingMediaSource]), keeps those not yet heard in a ring ([FrameRing]), and saves
 * each one as it is heard, while recording, to a file in the place the settings choose, through
 * [places], listed in [index]. It tells the screens through [send] when a recording ends, does not
 * start or goes to the phone in place of the storage chosen, for a reason of its own.
 *
 * Three threads meet here. The player calls the [Recorder] members on the main thread. The
 * station's media source reports formats and frames, and the audio renderer how far the sound has
 * played, on the playback thread: each frame is copied into the ring, and each frame heard while
 * recording is copied and queued for the writer, which never blocks playback. One writer at a time
 * does all the disk work, in the background: making, writing and publishing files, the index,
 * recovery, deleting.
 *
 * Building the recorder does no work on the calling thread; [recover] starts the start-up recovery
 * in the background.
 *
 * @param scope where the writer's work runs: the playback graph's, which owns it and can stop it.
 * @param clock gives the time a recording starts, for its file name and its row.
 * @param elapsedMs a steady clock in milliseconds, for syncing.
 * @param queueBytes the most captured audio waiting for the writer, [QUEUE_BYTES].
 * @param flushEveryMs how often, in milliseconds of real time, the writer wakes to write and flush
 *   what was queued: [FLUSH_EVERY_MS]. Tests change it to control when the writer wakes.
 * @param codecs and [audioSink] are Media3's defaults, which tests replace.
 * @param ring the frames read and not yet heard; tests give a smaller one.
 * @param settings the settings, whose recording choices apply from the next recording, except
 *   Recording limit, which applies to the recording in progress too.
 * @param readCodecs reads what the phone's codecs offer, once, off the main thread; tests give
 *   their own.
 * @param limitLength the audio a recording may hold under each Recording limit: the limit's own
 *   length, or null for none; tests give shorter ones, as the shortest is 6 hours.
 */
@OptIn(UnstableApi::class)
internal class MediaStoreRecorder(
    private val context: Context,
    private val places: RecordingPlaces,
    private val index: RecordingIndex,
    private val send: (PlayerMessage) -> Unit,
    private val scope: CoroutineScope,
    private val clock: Clock = PhoneClock,
    private val elapsedMs: () -> Long = { System.nanoTime() / 1_000_000 },
    private val queueBytes: Long = QUEUE_BYTES,
    private val flushEveryMs: Long = FLUSH_EVERY_MS,
    private val codecs: MediaCodecAdapter.Factory = MediaCodecAdapter.Factory.getDefault(context),
    private val audioSink: () -> AudioSink = { DefaultAudioSink.Builder(context).build() },
    private val ring: FrameRing = FrameRing(),
    private val settings: Flow<Settings> = emptyFlow(),
    readCodecs: () -> Codecs = Codecs::ofPhone,
    private val limitLength: (RecordingLimit) -> Duration? = RecordingLimit::length,
) : Recorder {
    /**
     * A recording in progress, from Record until it stops, or one of its files: a stream whose
     * format changes goes on in a new file, from a new session that follows this one ([previous]).
     */
    private class Session(
        val station: Station,
        /** The station's format, as the file has it; a conversion follows the stream's. */
        var format: Format,
        val writer: FrameWriter,
        val startedAt: Instant,
        /** The settings as last read when Record was pressed. */
        val settings: Settings,
        /** The connection whose frames it took last. */
        var connection: Int,
        /** The session of the recording's file before this one, until this one's file is made. */
        @Volatile var previous: Session? = null,
    ) {
        /** The station's format its file is converted from, or null for a copy. */
        val convertedFrom = if (writer is ConvertingWriter) sourceFormatOf(format) else null

        /** Whether a later file of the recording has taken over from this one; under the lock. */
        var followed = false

        /** Captured frames, waiting for the writer, which takes them all each time it wakes. */
        val frames = Channel<Queued>(Channel.UNLIMITED)

        /**
         * Wakes the writer: once a second, and at once when it is closed, as the recording ends.
         * Frames do not wake it: for each frame that would be about 40 times a second.
         */
        val wake = Channel<Unit>(Channel.CONFLATED)

        /** Bytes of frames queued for the writer and not yet written. */
        val queued = AtomicLong()

        /** The ID of its row in the index, once made. */
        @Volatile var rowId: Long? = null

        /** Where its file was made, once it is: the next file of the recording goes there too. */
        @Volatile var target: Target? = null

        /** Complete once the writer has finished with its file. */
        val done = CompletableDeferred<Unit>()

        /** The audio and bytes in every file of the recording, this one's and those before. */
        val total: Total = previous?.total ?: Total()

        /** How much of this file's audio, in microseconds, and bytes [total] counts. */
        var countedUs = 0L
        var countedBytes = 0L
    }

    /** A frame heard, waiting for the writer, with its format. */
    private class Queued(val frame: ByteArray, val format: Format)

    /** The audio, in microseconds, and the bytes written to a recording's files together. */
    private class Total {
        val durationUs = AtomicLong()
        val bytes = AtomicLong()
    }

    /** The writer: one piece of disk work at a time, in the background. */
    private val io = Dispatchers.IO.limitedParallelism(1)

    /** Guards [format], [session], [ring], [period], [meter] and the state they give. */
    private val lock = Any()

    /** The format of the stream loaded, or null until the player has read one. */
    private var format: Format? = null

    /** The period of the connection whose frames [ring] holds, or null. */
    private var period: Any? = null

    /**
     * Counts the connections, and the loads of a stream again from its start, whose times start
     * again: the frames heard are all of the one counted last, since the ring drops the others.
     */
    private var connection = 0

    /**
     * The settings as last read: a recording takes its choices from them as it starts, and its
     * length limit from them as it goes.
     */
    @Volatile private var choice = Settings()

    /**
     * How many recordings' disk work is under way, from making the file to publishing it: while any
     * is, a row in progress may be one of theirs.
     */
    private val writing = AtomicInteger()

    /** What the phone's codecs offer, read once, in the background, when a station first plays. */
    private val phoneCodecs = lazy(readCodecs)

    /**
     * What the recorder has learned of each station's recordings, by station ID: read once, in the
     * background, as the recorder is built, then kept here and written through ([learn]). Null
     * until read.
     */
    private var learned: MutableMap<String, StationConversion>? = null

    /**
     * Held for the read of what was learned, for each write of one station's record, the newest
     * last, and for forgetting it all ([forgetConversions]), so that none brings back what another
     * removed.
     */
    private val learning = Mutex()

    /** The bitrate of the frames read, for a stream that declares none. */
    private val meter = BitrateMeter()

    /** Where a frame heard goes: to the recording in progress, or nowhere. */
    private val heard = FrameRing.Heard { bytes, offset, length, frameFormat ->
        session?.let { queue(it, bytes.copyOfRange(offset, offset + length), frameFormat) }
    }

    private val capture =
        object : Capture {
            override fun periodCreated(period: Any) =
                synchronized(lock) {
                    ring.clear()
                    heardUs = C.TIME_UNSET
                    meter.newConnection()
                    connection++
                    this@MediaStoreRecorder.period = period
                }

            override fun periodReleased(period: Any): Unit =
                synchronized(lock) {
                    if (this@MediaStoreRecorder.period !== period) return
                    // Nothing plays from it any more: the ring's bytes are made again at the next
                    // station's first frame.
                    ring.release()
                    heardUs = C.TIME_UNSET
                    this@MediaStoreRecorder.period = null
                }

            // A recording goes on until a frame of another format is heard ([queue]), not as the
            // format is read, which may be long before.
            override fun format(period: Any, format: Format): Unit =
                synchronized(lock) {
                    if (this@MediaStoreRecorder.period !== period) return
                    this@MediaStoreRecorder.format = format
                    meter.format(format)
                    showState()
                    if (!phoneCodecs.isInitialized()) {
                        scope.launch(Dispatchers.IO) {
                            phoneCodecs.value.let { synchronized(lock) { showState() } }
                        }
                    }
                }

            override fun frame(period: Any, timeUs: Long, buffer: ByteBuffer, from: Int, to: Int) =
                synchronized(lock) {
                    val known = format
                    if (this@MediaStoreRecorder.period === period && known != null) {
                        ring.read(timeUs, known, buffer, from, to, heard)
                        meter.frame(timeUs, to - from)
                    }
                }

            override fun reset(period: Any, positionUs: Long) =
                synchronized(lock) {
                    if (this@MediaStoreRecorder.period === period) ring.reset(positionUs)
                }

            override fun restart(period: Any): Unit =
                synchronized(lock) {
                    // What was read and not heard is gone; what was heard stays in the file.
                    if (this@MediaStoreRecorder.period !== period) return
                    ring.clear()
                    heardUs = C.TIME_UNSET
                    // Its times start again, as at a new connection.
                    meter.newConnection()
                    connection++
                }
        }

    @Volatile private var session: Session? = null

    /** The renderer, whose clock the playing position is estimated on. */
    @Volatile private var renderer: CapturingAudioRenderer? = null

    /**
     * The playing position the renderer last gave, in the period's time, or [C.TIME_UNSET]; the
     * renderer's elapsed realtime when it read it, and the speed the sound played at, 0 while it
     * did not play.
     */
    private var heardUs = C.TIME_UNSET
    private var heardAtUs = 0L
    private var heardSpeed = 0f

    private val mutableState = MutableStateFlow(RecordingState.NotKnownYet)
    private val mutableProgress = MutableStateFlow(RecordingProgress())

    override val state: StateFlow<RecordingState> = mutableState.asStateFlow()
    override val progress: StateFlow<RecordingProgress> = mutableProgress.asStateFlow()

    override val measuredBitrate: StateFlow<Int> = meter.bitrate

    private val recovery = scope.launch(io, CoroutineStart.LAZY) { recoverAll() }

    /** Counts the recordings deleted, so that [folderRelease] looks again after each. */
    private val deleted = MutableStateFlow(0)

    /**
     * Gives up the lasting permission to each chosen folder that the settings do not save to and no
     * recording in the index is in (docs/playback.md, where files go): once the start-up recovery,
     * which may list recordings again, has ended, then each time the folder saved to changes, as
     * when the place moves away from it, and after each recording deleted.
     */
    private val folderRelease =
        scope.launch(io, CoroutineStart.LAZY) {
            recovery.join()
            combine(
                    settings
                        .readAgainAfterStorageFailures()
                        .map {
                            if (it.recordingPlace == RecordingPlace.Folder) it.recordingFolder
                            else null
                        }
                        .distinctUntilChanged(),
                    deleted,
                ) { folder, _ ->
                    folder
                }
                .collect { releaseFoldersBut(it) }
        }

    init {
        scope.launch { settings.readAgainAfterStorageFailures().collect { choice = it } }
        scope.launch(Dispatchers.IO) {
            learning.withLock {
                val read =
                    try {
                        index.conversions()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // Learned again, as each station changes its format.
                        if (!isStorageFailure(e)) throw e
                        emptyList()
                    }
                synchronized(lock) {
                    learned = read.associateByTo(HashMap()) { it.stationId }
                    showState()
                }
            }
        }
    }

    /**
     * Starts the start-up recovery in the background, in the recorder's [scope], and returns it, so
     * that a test can wait for it: recordings a killed app left in progress are trimmed to their
     * last whole frame and published, or dropped if their file is gone (docs/playback.md, recovery
     * and missing files). It never fails: what it cannot recover is left for the next start.
     * Everything else the writer does waits for it, so a recording started in this process is never
     * taken for one left over. Then the folders no longer needed are given up ([folderRelease]).
     */
    fun recover(): Job = recovery.also {
        it.start()
        folderRelease.start()
    }

    override fun audioRenderer(
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        reselectTracks: () -> Unit,
    ): Renderer =
        CapturingAudioRenderer(
                context,
                codecs,
                eventHandler,
                eventListener,
                audioSink(),
                ::onHeard,
                reselectTracks,
            )
            .also { renderer = it }

    override fun capture(source: MediaSource): MediaSource = CapturingMediaSource(source, capture)

    override fun newStream() =
        synchronized(lock) {
            format = null
            meter.newStream()
            showState()
        }

    override fun start(station: Station) {
        var message: PlayerMessage? = null
        val started =
            synchronized(lock) {
                if (session != null || format == null) return
                val learnt = learntOf(station)
                // The frames heard before Record are not recorded; the first frame recorded is the
                // one playing at it.
                val positionUs = playingNowUs()
                if (positionUs != C.TIME_UNSET) ring.heardUntil(positionUs, heard)
                val known = ring.oldestFormat ?: format ?: return
                val writer =
                    recordingWriter(known, choice, codecsIfRead(), changedLately(learnt)) ?: return
                message = toldAtStart(learnt, known, writer, choice)
                Session(station, known, writer, clock.instant(), choice, connection).also {
                    session = it
                    showState()
                }
            }
        DebugLog.add("recording: started, ${station.name} (${station.id}), ${started.kept()}")
        message?.let(send)
        launch(started)
    }

    /**
     * What the user is told as a recording of [format] by [writer] starts, with [settings], of the
     * station [learnt] is of: that its recordings are converted for a reason of the station's own,
     * at most twice for its changes of format and once for a format a copy cannot hold, never while
     * Settings says Always convert, the user's own choice; or null. Under the lock.
     */
    private fun toldAtStart(
        learnt: StationConversion,
        format: Format,
        writer: FrameWriter,
        settings: Settings,
    ): PlayerMessage? {
        if (writer !is ConvertingWriter) return null
        if (settings.recordingConversion != RecordingConversion.Automatic) return null
        return when {
            // A copy could hold it: it is converted because the station changes its format.
            FrameWriter.forFormat(format) != null -> toldOfChanges(learnt)
            learnt.conversionMessages >= 1 -> null
            else -> {
                learn(learnt.copy(conversionMessages = learnt.conversionMessages + 1))
                writer.target.told
            }
        }
    }

    /**
     * That the station [learnt] is of changes its format, so its recordings are converted, if the
     * user has been told so less than twice; or null. Under the lock.
     */
    private fun toldOfChanges(learnt: StationConversion): PlayerMessage? {
        if (learnt.changeMessages >= 2) return null
        learn(learnt.copy(changeMessages = learnt.changeMessages + 1))
        return PlayerMessage.FormatChangesConverted
    }

    /**
     * Keeps [learnt] for its station, here at once and in the index in the background, in the order
     * learned; one forgotten before it is written is not. Under the lock.
     */
    private fun learn(learnt: StationConversion) {
        learned?.set(learnt.stationId, learnt)
        scope.launch(Dispatchers.IO) {
            learning.withLock {
                synchronized(lock) { learned?.get(learnt.stationId) }
                    ?.let { index.saveConversion(it) }
            }
        }
    }

    /** Starts the writer's work for [recording], once the file before it, if any, is finished. */
    private fun launch(recording: Session) {
        scope.launch(io) {
            try {
                recording.previous?.done?.await()
                record(recording)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The disk or the database failed. What reached the file is kept, and a row left
                // in progress is recovered at the next start.
                DebugLog.add("recording: failed: ${e.javaClass.simpleName}")
                end(recording, PlayerMessage.RecordingInterrupted)
            } finally {
                recording.done.complete(Unit)
            }
        }
    }

    override fun stop(): Unit =
        synchronized(lock) {
            if (session == null) return
            // The last frame recorded is the one playing at Stop.
            val positionUs = playingNowUs()
            if (positionUs != C.TIME_UNSET) ring.startedBy(positionUs, heard)
            // The frames heard may have started another file, or ended the recording.
            session?.let { end(it, message = null) }
        }

    override suspend fun delete(recordingId: Long) =
        withContext(io) {
            recovery.join()
            // The recording in progress can be deleted only once it has stopped.
            if (session?.rowId == recordingId) return@withContext
            val recording = index.recordings.first().find { it.id == recordingId }
            // A file on storage that cannot be reached stays where it is.
            if (recording != null && recording.volume in places.volumes()) {
                places.filesOf(recording.uri).delete(recording.uri)
            }
            index.remove(recordingId)
            deleted.update { it + 1 }
        }

    /**
     * Keep recordings set to [keep] (docs/data.md, retention): deletes, as [delete] does, the saved
     * recordings that started before its cutoff on the recorder's clock, with their files; never
     * the one in progress. After the recovery, so that a recording a killed app left is judged once
     * it is whole.
     */
    suspend fun deleteNotKept(keep: KeepFor) =
        withContext(io) {
            recovery.join()
            index.recordings.first().notKept(keep, clock).forEach { delete(it.id) }
        }

    override suspend fun removeMissing() =
        withContext(io) {
            recovery.join()
            val volumes = places.volumes()
            for (recording in index.recordings.first()) {
                if (recording.volume !in volumes) continue
                val files = places.filesOf(recording.uri)
                when {
                    // Left in progress by a recording whose storage went, which can be reached
                    // again; while a recording is being written, a row in progress may be its.
                    recording.inProgress ->
                        if (writing.get() == 0) {
                            repair(recording.id, recording.uri, recording.format, files)
                        }
                    !files.exists(recording.uri) -> index.remove(recording.id)
                }
            }
        }

    override suspend fun forgetConversions() = learning.withLock {
        synchronized(lock) { learned?.clear() }
        index.clearConversions()
    }

    override suspend fun storage(): RecordingStorage =
        withContext(Dispatchers.IO) { places.storage(settings.firstOrNull() ?: choice) }

    override suspend fun chooseFolder(tree: String): Boolean =
        withContext(io) {
            if (!places.takeFolder(tree)) return@withContext false
            // The folders recordings are in stay reachable; any other chosen before is let go.
            releaseFoldersBut(tree)
            true
        }

    /**
     * Gives up the lasting permission to each chosen folder but [kept], if any, and those the
     * recordings in the index are in.
     */
    private suspend fun releaseFoldersBut(kept: String?) =
        places.releaseFolders(index.recordings.first().map { it.uri } + listOfNotNull(kept))

    override suspend fun convertedFormats(): List<ConvertedFormat> =
        withContext(Dispatchers.IO) {
            val encoders = phoneCodecs.value.encoders
            ConvertedFormat.entries.filter { it in encoders }
        }

    /** What the phone's codecs offer, or null while it is not read yet. */
    private fun codecsIfRead(): Codecs? =
        if (phoneCodecs.isInitialized()) phoneCodecs.value else null

    /**
     * On the playback thread: the sound has played to [positionUs] in the period's time, read at
     * [elapsedRealtimeUs] on the renderer's clock while playing at [speed], or to the end of the
     * stream at [C.TIME_END_OF_SOURCE]. The frames that have ended by then are heard.
     */
    private fun onHeard(positionUs: Long, elapsedRealtimeUs: Long, speed: Float) =
        synchronized(lock) {
            if (positionUs == C.TIME_END_OF_SOURCE) {
                ring.heardAll(heard)
            } else {
                ring.heardUntil(positionUs, heard)
                heardUs = positionUs
                heardAtUs = elapsedRealtimeUs
                heardSpeed = speed
            }
        }

    /**
     * The playing position now, in the period's time, or [C.TIME_UNSET] when none is known: the
     * position the renderer last gave, moved on by the time since at the speed it played, as Media3
     * estimates it while its loop sleeps (`PlaybackInfo`, Media3 1.11). The renderer gives it only
     * each time the loop runs, about once a second while offloaded, and the player's own position
     * moves only then too. It is moved on by at most two seconds, twice the loop's longest wait
     * while playing, so that a loop that runs late is covered and a renderer that has stopped
     * giving the position moves it on no further.
     */
    private fun playingNowUs(): Long {
        if (heardUs == C.TIME_UNSET) return C.TIME_UNSET
        val nowUs = renderer?.elapsedRealtimeUs() ?: return heardUs
        val sinceUs = ((nowUs - heardAtUs) * heardSpeed).toLong()
        return heardUs + sinceUs.coerceIn(0, 2 * LONGEST_LOOP_WAIT_US)
    }

    /**
     * A frame of [frameFormat] heard while recording, queued for the writer. A file goes on only
     * while the stream is the same in every way that matters to it (docs/playback.md, pause,
     * reconnects and format changes). As the first frame of another format is heard, before that
     * frame reaches the file, a conversion that can decode it goes on, and any other recording goes
     * on in a new file; where the change comes within one connection, the station is remembered as
     * one that changes its format. If the writer has fallen too far behind, the recording stops.
     */
    private fun queue(recording: Session, frame: ByteArray, frameFormat: Format) {
        val sameConnection = recording.connection == connection
        recording.connection = connection
        if (!sameStream(recording.format, frameFormat)) {
            if (sameConnection) changesFormat(recording.station)
            if (
                recording.writer !is ConvertingWriter ||
                    codecsIfRead()?.canConvert(frameFormat) != true
            ) {
                return nextFile(recording, frame, frameFormat)
            }
            recording.format = frameFormat
        }
        enqueue(recording, frame, frameFormat)
    }

    /** What was learned of [station]'s recordings, or nothing yet. Under the lock. */
    private fun learntOf(station: Station) =
        learned?.get(station.id) ?: StationConversion(station.id)

    /**
     * Whether the station [learnt] is of was last heard to change its format less than [length]
     * ago: for [CHANGE_REMEMBERED] after it, its recordings are converted from the start. Never
     * where that is ahead of the clock, as after it was set back.
     */
    private fun changedLately(
        learnt: StationConversion,
        length: JavaDuration = CHANGE_REMEMBERED,
    ): Boolean = learnt.changedAt?.let { within(it, clock.instant(), length) } == true

    /**
     * Remembers that [station] changes its format, as heard now, unless that was kept less than
     * [CHANGE_RESOLUTION] ago. Under the lock.
     */
    private fun changesFormat(station: Station) {
        val learnt = learntOf(station)
        if (changedLately(learnt, CHANGE_RESOLUTION)) return
        learn(learnt.copy(changedAt = clock.instant()))
    }

    private fun enqueue(recording: Session, frame: ByteArray, frameFormat: Format) {
        if (recording.queued.addAndGet(frame.size.toLong()) > queueBytes) {
            end(recording, PlayerMessage.RecordingInterrupted)
        } else {
            recording.frames.trySend(Queued(frame, frameFormat))
        }
    }

    /**
     * Finishes the file of [recording], as at any end, and goes on with [frame], of [frameFormat],
     * in a new file, made where that one was once it is finished: converted, as the settings at
     * Record choose, where the phone can decode it, otherwise copied; still one recording in
     * progress, whose time, size and limit count both, so the screens never show it stopped in
     * between. The user is told of the conversion, twice at most for the station, and never where
     * Always convert is their own choice. A format that can be neither ends the recording. Under
     * the lock.
     */
    private fun nextFile(recording: Session, frame: ByteArray, frameFormat: Format) {
        val writer = recordingWriter(frameFormat, recording.settings, codecsIfRead(), true)
        if (writer == null) return end(recording, PlayerMessage.RecordingInterrupted)
        if (
            writer is ConvertingWriter &&
                recording.settings.recordingConversion == RecordingConversion.Automatic
        ) {
            toldOfChanges(learntOf(recording.station))?.let(send)
        }
        val next =
            Session(
                recording.station,
                frameFormat,
                writer,
                clock.instant(),
                recording.settings,
                connection,
                previous = recording,
            )
        DebugLog.add("recording: the format changed, next file ${next.kept()}")
        session = next
        recording.followed = true
        recording.frames.close()
        recording.wake.close()
        enqueue(next, frame, frameFormat)
        launch(next)
    }

    /**
     * Ends [recording], if it is still the one in progress, with [message] for the screens when it
     * ended for a reason of the recorder's own. The writer finishes the file with what was queued.
     */
    private fun end(recording: Session, message: PlayerMessage?) {
        synchronized(lock) {
            if (session !== recording) return
            DebugLog.add("recording: stopped: ${message?.key ?: "as asked"}")
            session = null
            recording.frames.close()
            recording.wake.close()
            mutableProgress.value = RecordingProgress()
            showState()
        }
        message?.let(send)
    }

    /** How the debug log says what [Session.writer] does with the station's format. */
    private fun Session.kept(): String {
        val from = format.sampleMimeType
        return if (convertedFrom != null) "$from converted to ${writer.format}"
        else "$from kept as ${writer.format}"
    }

    /** The record button, from the format and whether a recording is in progress. */
    private fun showState() {
        val known = format
        mutableState.value =
            when {
                session != null -> RecordingState.InProgress
                known == null -> RecordingState.NotKnownYet
                // Until what was learned of stations is read, every format waits.
                learned == null -> RecordingState.NotKnownYet
                FrameWriter.forFormat(known) != null -> RecordingState.Available
                // Until the codecs are read, a format only conversion can record waits.
                codecsIfRead() == null -> RecordingState.NotKnownYet
                codecsIfRead()?.canConvert(known) == true -> RecordingState.Available
                else -> RecordingState.UnsupportedFormat
            }
    }

    /** The writer's work for one recording, from making its file to publishing it. */
    private suspend fun record(recording: Session) {
        writing.incrementAndGet()
        try {
            recovery.join()
            // The next file of a recording goes where the one before went, if that one was made.
            val made = recording.previous?.target
            recording.previous = null
            // Where it goes is read now, off the main thread, as the settings stand at Record.
            val target = made ?: places.target(settings.firstOrNull() ?: recording.settings)
            make(recording, target, first = made == null)
        } finally {
            writing.decrementAndGet()
        }
    }

    /**
     * Makes the file of [recording] where [target] says, writes it and publishes it. A recording
     * that goes to the phone in place of the storage chosen says so once its [first] file is made:
     * the first of its files to be made, as one before may not have been.
     */
    private suspend fun make(recording: Session, target: Target, first: Boolean) {
        val files = target.files
        val name =
            recordingFileName(
                LocalDateTime.ofInstant(recording.startedAt, clock.zone),
                recording.station.name,
                storedFormat(recording.writer.format),
            )
        if (files.freeSpaceBytes() < MIN_FREE_BYTES) {
            recording.frames.cancel()
            return notStarted(recording, first, PlayerMessage.LowSpace)
        }
        val created = files.create(name, recording.writer.format.mimeType)
        val descriptor = created?.let { files.open(it.uri) }
        if (created == null || descriptor == null) {
            created?.let { files.delete(it.uri) }
            recording.frames.cancel()
            return notStarted(recording, first)
        }
        val id =
            try {
                index.add(
                    recording.station.id,
                    recording.startedAt,
                    recording.writer.format,
                    target.place,
                    target.volume,
                    created.uri,
                    created.name,
                    recording.convertedFrom,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                descriptor.close()
                files.delete(created.uri)
                recording.frames.cancel()
                return notStarted(recording, first)
            }
        recording.rowId = id
        recording.target = target
        if (first) {
            // The kind of place alone: a folder's name is the user's.
            val instead = target.missing?.let { ": $it is not there" }.orEmpty()
            DebugLog.add("recording: saving to ${target.place}$instead")
            target.missing?.let { send(notAvailable(it)) }
        }
        val output = ParcelFileDescriptor.AutoCloseOutputStream(descriptor)
        val file =
            RecordingFile(
                recording.writer,
                output,
                descriptor.fileDescriptor::sync,
                { it.writeTo(output.channel) },
                elapsedMs(),
            )
        if (write(recording, file, files, id, created)) {
            finish(id, created.uri, file, files)
        } else {
            // How much reached the file is not known. A file that cannot be opened, as when its
            // storage was taken out, is left in progress, for recovery once it can be.
            repair(id, created.uri, recording.writer.format, files, leaveIfGone = true)
        }
    }

    /**
     * The file of [recording] could not be made: a recording that could not start, or, for a file
     * after the [first] made, one that stops with [stopped]: [PlayerMessage.LowSpace] for want of
     * space, otherwise as when its file cannot be written. Once a later file of the recording has
     * taken over from it, nothing is said: the recording goes on there.
     */
    private fun notStarted(
        recording: Session,
        first: Boolean,
        stopped: PlayerMessage = PlayerMessage.RecordingInterrupted,
    ) {
        val message = if (first) PlayerMessage.RecordingNotStarted else stopped
        synchronized(lock) {
            if (session === recording) return end(recording, message)
            if (recording.followed) return
        }
        send(message)
    }

    /**
     * Writes the frames queued for [recording] to [file] each time the writer wakes, until the
     * recording ends, keeping the buffer flushed, the file synced, the row up to date and an eye on
     * free space and on the length Recording limit allows, in audio written, as "Recording · time"
     * counts it, so that pauses do not count; then writes what is left and closes the file. Returns
     * false if the file could not be written or closed: the recording has ended, and how much of it
     * reached the file is not known.
     */
    private suspend fun write(
        recording: Session,
        file: RecordingFile,
        files: RecordingFiles,
        id: Long,
        created: StoredFile,
    ): Boolean {
        val ticker =
            scope.launch(io) {
                while (true) {
                    delay(flushEveryMs)
                    recording.wake.trySend(Unit)
                }
            }
        return try {
            for (wake in recording.wake) {
                writeQueued(recording, file)
                // Read at each wake, so that a limit changed while recording applies at once.
                val limit = choice.recordingLimit
                val length = limitLength(limit)
                if (length != null && recording.total.durationUs.get().microseconds >= length) {
                    end(recording, limit.reached)
                }
                if (file.keepUp(elapsedMs())) {
                    index.update(
                        id,
                        file.duration(),
                        file.writer.bytesWritten,
                        created.uri,
                        created.name,
                        true,
                    )
                    if (files.freeSpaceBytes() < MIN_FREE_BYTES) {
                        end(recording, PlayerMessage.LowSpace)
                    }
                }
            }
            writeQueued(recording, file)
            file.close()
            count(recording, file)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // As when its storage was taken out.
            DebugLog.add("recording: writing failed: ${e.javaClass.simpleName}")
            end(recording, PlayerMessage.RecordingInterrupted)
            recording.frames.cancel()
            try {
                file.close()
            } catch (_: Exception) {
                // Closing is all that is left to do; repairing the file follows.
            }
            false
        } finally {
            ticker.cancel()
        }
    }

    /** Writes every frame queued for [recording] to [file], and shows how much is written. */
    private fun writeQueued(recording: Session, file: RecordingFile) {
        while (true) {
            val queued = recording.frames.tryReceive().getOrNull() ?: break
            recording.queued.addAndGet(-queued.frame.size.toLong())
            file.writer.source(queued.format)
            file.write(queued.frame)
        }
        count(recording, file)
        showProgress(recording)
    }

    /** Adds what [file] holds that [recording]'s total does not count yet. */
    private fun count(recording: Session, file: RecordingFile) {
        val us = file.writer.durationUs
        val bytes = file.writer.bytesWritten
        recording.total.durationUs.addAndGet(us - recording.countedUs)
        recording.total.bytes.addAndGet(bytes - recording.countedBytes)
        recording.countedUs = us
        recording.countedBytes = bytes
    }

    private fun showProgress(recording: Session) =
        synchronized(lock) {
            if (session === recording) {
                mutableProgress.value =
                    RecordingProgress(
                        recording.total.durationUs.get().microseconds,
                        recording.total.bytes.get(),
                    )
            }
        }

    /**
     * Publishes the closed file of a finished recording, in [files], and stores its address, name,
     * exact duration and size. A recording with no audio is deleted. A file another app deleted is
     * lost: its row is removed and the screens are told.
     */
    private suspend fun finish(id: Long, uri: String, file: RecordingFile, files: RecordingFiles) {
        if (file.writer.bytesWritten == 0L) {
            files.delete(uri)
            return index.remove(id)
        }
        val published = files.publish(uri)
        if (published == null) {
            files.delete(uri)
            index.remove(id)
            return send(PlayerMessage.RecordingLost)
        }
        index.update(
            id,
            file.duration(),
            file.writer.bytesWritten,
            published.uri,
            published.name,
            false,
        )
    }

    private suspend fun recoverAll() {
        try {
            if (index.replaced()) {
                lookForFiles()
                index.lookedFor()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Looked for again at the next start.
        }
        // What cannot be recovered now is left in progress, for the next start to try again.
        val left =
            try {
                index.recordings.first().filter { it.inProgress }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return
            }
        val volumes = places.volumes()
        for (recording in left) {
            // A recording on storage that cannot be reached waits until it can.
            if (recording.volume !in volumes) {
                DebugLog.add(
                    "recording: recording ${recording.id} waits for its storage, " +
                        "was left in progress",
                )
                continue
            }
            try {
                repair(recording.id, recording.uri, recording.format, places.filesOf(recording.uri))
                DebugLog.add("recording: recording ${recording.id} recovered, was left in progress")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DebugLog.add(
                    "recording: recording ${recording.id} not recovered: ${e.javaClass.simpleName}",
                )
                continue
            }
        }
    }

    /**
     * Once the index was replaced with the database (docs/playback.md, recovery and missing files):
     * each file the app made that the index does not list, in a place that can be reached, is added
     * back to it, in progress, when a station stored has the name in the file's, so that the
     * recovery that follows makes it whole, publishes it and stores its length. One still in
     * progress whose station is not stored is made whole and published all the same, so that
     * Android does not delete it after 7 days, and is not listed; or deleted, as [repair] deletes
     * one, if it holds no whole frame.
     */
    private suspend fun lookForFiles() {
        val listed = index.recordings.first().mapTo(HashSet()) { it.uri }
        for (found in places.recordingFiles()) {
            if (found.uri in listed) continue
            val name = recordingFileNameOrNull(shownName(found.name) ?: found.name) ?: continue
            val format =
                RecordingFormat.entries.firstOrNull { storedFormat(it) == name.extension }
                    ?: continue
            try {
                val station = index.stationOf(name)
                if (station != null) {
                    val startedAt = name.startedAt.atZone(clock.zone).toInstant()
                    index.add(
                        station,
                        startedAt,
                        format,
                        found.place,
                        found.volume,
                        found.uri,
                        found.name,
                    )
                } else if (found.pending) {
                    publishWhole(found.uri, trim(found.uri, format, found.files), found.files)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                continue
            }
        }
    }

    /**
     * Trims the file at [uri] in [files], of the recording [id] in [format], to its last whole
     * frame (or Ogg page), writes the header fields known only at the end (Ogg's end-of-stream
     * flag, FLAC's total samples) and publishes it, then stores its address, name, duration and
     * size; or removes the row if the file is gone or holds no whole frame. A file that cannot be
     * opened is left in progress instead with [leaveIfGone]. For a file whose end is not known: one
     * a killed app left, or one that could not be written.
     */
    private suspend fun repair(
        id: Long,
        uri: String,
        format: RecordingFormat,
        files: RecordingFiles,
        leaveIfGone: Boolean = false,
    ) {
        val whole = trim(uri, format, files)
        if (whole == null && leaveIfGone) return
        val published = publishWhole(uri, whole, files)
        if (whole == null || published == null) return index.remove(id)
        index.update(
            id,
            whole.durationUs.microseconds,
            whole.bytes,
            published.uri,
            published.name,
            false,
        )
    }

    /**
     * Publishes the file at [uri] in [files], trimmed to [whole], its whole frames, and returns its
     * address and name; or deletes it, and returns null, if it could not be opened, holds no whole
     * frame or is gone. A file there that cannot be published throws, and stays.
     */
    private fun publishWhole(uri: String, whole: WholeFrames?, files: RecordingFiles): StoredFile? {
        val published = whole?.takeIf { it.bytes > 0 }?.let { files.publish(uri) }
        if (published == null) files.delete(uri)
        return published
    }

    /**
     * Trims the file at [uri] in [files], in [format], to its last whole frame (or Ogg page) and
     * writes the header fields known only at the end; returns its whole frames, or null if it
     * cannot be opened.
     */
    private fun trim(uri: String, format: RecordingFormat, files: RecordingFiles): WholeFrames? =
        files.open(uri)?.use { descriptor ->
            // The streams are not closed: closing either would close the descriptor.
            val frames = wholeFrames(FileInputStream(descriptor.fileDescriptor).buffered(), format)
            val channel = FileOutputStream(descriptor.fileDescriptor).channel
            channel.truncate(frames.bytes)
            frames.overwrite?.writeTo(channel)
            frames
        }

    private fun RecordingFile.duration() = writer.durationUs.microseconds
}

/** The message that says the place chosen, [missing], was not there, so the phone is used. */
private fun notAvailable(missing: RecordingPlace): PlayerMessage =
    when (missing) {
        RecordingPlace.SdCard -> PlayerMessage.SdCardNotAvailable
        RecordingPlace.UsbDrive -> PlayerMessage.UsbDriveNotAvailable
        RecordingPlace.Phone,
        RecordingPlace.Folder -> PlayerMessage.FolderNotAvailable
    }

/** The message that says a recording stopped at [this] limit; none for no limit. */
private val RecordingLimit.reached: PlayerMessage?
    get() =
        when (this) {
            RecordingLimit.SixHours -> PlayerMessage.StoppedAfter6Hours
            RecordingLimit.TwelveHours -> PlayerMessage.StoppedAfter12Hours
            RecordingLimit.TwentyFourHours -> PlayerMessage.StoppedAfter24Hours
            RecordingLimit.FortyEightHours -> PlayerMessage.StoppedAfter48Hours
            RecordingLimit.NoLimit -> null
        }

/**
 * Whether [next] continues the stream of [recorded], for one file or one measured bitrate: the same
 * MIME type, codec configuration, sample rate and channel count. Not the whole format: bitrate, IDs
 * and metadata change between connections (docs/playback.md, pause, reconnects and format changes).
 */
@OptIn(UnstableApi::class)
internal fun sameStream(recorded: Format, next: Format): Boolean =
    recorded.sampleMimeType == next.sampleMimeType &&
        recorded.initializationDataEquals(next) &&
        recorded.sampleRate == next.sampleRate &&
        recorded.channelCount == next.channelCount

/**
 * The writer for a recording of [format], with the choices of [settings] (docs/playback.md,
 * conversion): a copy where the file can hold the station's audio, the settings say Automatic and
 * the station is not to be converted ([convert]), as one that changes its format; otherwise a
 * conversion, to the converted format chosen, or the first the phone can encode of Opus, AAC and
 * FLAC, where [codecs] can decode the station's; otherwise a copy if there can be one; otherwise
 * null: it cannot be recorded. Null [codecs] are not read yet.
 */
internal fun recordingWriter(
    format: Format,
    settings: Settings,
    codecs: Codecs?,
    convert: Boolean = false,
): FrameWriter? {
    val copy = FrameWriter.forFormat(format)
    if (copy != null && !convert && settings.recordingConversion == RecordingConversion.Automatic) {
        return copy
    }
    val convert = codecs?.takeIf { it.canConvert(format) } ?: return copy
    val target = settings.convertedFormat.orFallback(convert.encoders.keys) ?: return copy
    return ConvertingWriter(
        format,
        target,
        convert.encoders.getValue(target),
        settings.bitrateOf(target),
    )
}

/**
 * The station's [format], by the names the app gives formats, for a recording converted from it.
 */
internal fun sourceFormatOf(format: Format): SourceFormat =
    when (streamFormatOf(format).codec) {
        StreamCodec.Mp3 -> SourceFormat.Mp3
        StreamCodec.Aac -> SourceFormat.Aac
        StreamCodec.AacPlus -> SourceFormat.AacPlus
        StreamCodec.Vorbis -> SourceFormat.Vorbis
        StreamCodec.Opus -> SourceFormat.Opus
        StreamCodec.Flac -> SourceFormat.Flac
        null -> SourceFormat.Other
    }

/** The message that says a station's recordings are converted to [this], as a copy cannot be. */
private val ConvertedFormat.told: PlayerMessage
    get() =
        when (this) {
            ConvertedFormat.Opus -> PlayerMessage.ConvertedToOpus
            ConvertedFormat.Aac -> PlayerMessage.ConvertedToAac
            ConvertedFormat.Flac -> PlayerMessage.ConvertedToFlac
        }

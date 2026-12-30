package com.celsoazevedo.radiohz.playback.recording

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.test.utils.CapturingAudioSink
import androidx.media3.test.utils.robolectric.IdlingMediaCodecAdapterFactory
import com.celsoazevedo.radiohz.data.RecordingIndex
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.RecordingLimit
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerMessage
import com.celsoazevedo.radiohz.playback.PlayerRig
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.testing.SampleData
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.io.path.createTempDirectory
import kotlin.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * The real recorder for the player's rig, for JVM tests of recording: `PlayerRig(real::make)`. Its
 * places are [places], in a temporary folder, the phone's media store [files] among them, its file
 * names use the local time of [clock], and its steady clock is [elapsedMs], which the test moves.
 * Call [close] after the rig's.
 *
 * Tests need `ShadowMediaCodecConfig` as a rule.
 *
 * @param clock gives the time a recording starts, in its zone: [SampleData.NOW] in UTC by default.
 * @param audioSink the audio output, which plays nothing by default. One a test gives must take
 *   every format it claims to take: if it fails, Media3 stops and no more frames reach the
 *   recorder.
 * @param queueBytes the most captured audio waiting for the recorder's writer.
 * @param flushEveryMs how often, in real time, the recorder's writer wakes.
 * @param ring the recorder's frames read and not yet heard.
 * @param settings the settings the recorder reads its recording choices from.
 * @param codecs what the phone's codecs offer: none, unless a test gives some.
 * @param codecAdapters the decoders' adapters, given the context and Media3's clock: asynchronous,
 *   as on the phone, with their threads run on Media3's clock, by default.
 * @param limitLength the audio a recording may hold under each Recording limit: the limit's own
 *   length by default.
 */
@OptIn(UnstableApi::class)
internal class RealRecorder(
    private val clock: java.time.Clock = java.time.Clock.fixed(SampleData.NOW, ZoneOffset.UTC),
    private val audioSink: () -> AudioSink = { CapturingAudioSink.create() },
    private val queueBytes: Long = QUEUE_BYTES,
    private val flushEveryMs: Long = FLUSH_EVERY_MS,
    private val ring: FrameRing = FrameRing(),
    private val settings: Flow<Settings> = flowOf(Settings()),
    private val codecs: Codecs = Codecs(emptySet(), emptyMap()),
    private val codecAdapters: (Context, Clock) -> MediaCodecAdapter.Factory =
        ::IdlingMediaCodecAdapterFactory,
    private val limitLength: (RecordingLimit) -> Duration? = RecordingLimit::length,
) {
    private val folder = createTempDirectory("recordings").toFile()

    /** Where recordings go: the phone, and any other place a test adds. */
    val places = FakeRecordingPlaces(folder)

    /** The phone's media store. */
    val files = places.phone

    /** The recorder's steady clock, in milliseconds. */
    val elapsedMs = AtomicLong()

    /**
     * How often the recorder read [elapsedMs]: once as it makes a file, then each time it wakes.
     */
    val clockReads = AtomicInteger()

    fun make(
        context: Context,
        clock: Clock,
        index: RecordingIndex,
        send: (PlayerMessage) -> Unit,
        scope: CoroutineScope,
    ) =
        MediaStoreRecorder(
            context = context,
            places = places,
            index = index,
            send = send,
            scope = scope,
            clock = this.clock,
            elapsedMs = {
                clockReads.incrementAndGet()
                elapsedMs.get()
            },
            queueBytes = queueBytes,
            flushEveryMs = flushEveryMs,
            codecs = codecAdapters(context, clock),
            audioSink = audioSink,
            ring = ring,
            settings = settings,
            readCodecs = { codecs },
            limitLength = limitLength,
        )

    fun close() {
        folder.deleteRecursively()
    }
}

internal fun PlayerRig<MediaStoreRecorder>.runUntilRecording(state: RecordingState) = runUntil {
    player.state.value.recording == state
}

/** Runs until the player has stopped Media3 after [requests] requests to [path]. */
internal fun PlayerRig<MediaStoreRecorder>.runUntilStopped(path: String, requests: Int) = runUntil {
    server.requestsTo(path) >= requests &&
        exo.playbackState == Player.STATE_IDLE &&
        !exo.playWhenReady
}

/**
 * Plays [station] until it is the one loaded and the record button is [state], which it may be
 * already for the station before it.
 */
internal fun PlayerRig<MediaStoreRecorder>.play(
    station: Station,
    state: RecordingState = RecordingState.Available,
) {
    player.playStation(station.id)
    runUntil {
        val now = player.state.value
        (now.item as? PlayerItem.LiveStation)?.station?.id == station.id && now.recording == state
    }
}

/** Starts recording what plays and runs until the row of the recording exists. */
internal fun PlayerRig<MediaStoreRecorder>.startRecording(): Recording {
    player.startRecording()
    // Kept as it is seen: one that cannot be written ends by itself, perhaps before another look.
    var started: Recording? = null
    runUntil {
        started = recordings.current.firstOrNull { it.inProgress }
        started != null
    }
    return checkNotNull(started)
}

/** Stops recording and runs until the writer has finished with the recording [id]. */
internal fun PlayerRig<MediaStoreRecorder>.stopRecording(id: Long): Recording? {
    player.stopRecording()
    return finished(id)
}

/** Runs until the recording [id] is published or removed, and returns its row, if any. */
internal fun PlayerRig<MediaStoreRecorder>.finished(id: Long): Recording? {
    runUntil { recordings.current.none { it.id == id && it.inProgress } }
    return recordings.current.find { it.id == id }
}

/**
 * Runs until the writer of [real] has woken [times] more times. After twice, everything captured
 * before the call is written: the writer reads its clock after writing, so the first may have taken
 * the queue just before the call.
 */
internal fun PlayerRig<MediaStoreRecorder>.runUntilTheWriterWakes(
    real: RealRecorder,
    times: Int = 2,
) {
    val reads = real.clockReads.get()
    runUntil { real.clockReads.get() >= reads + times }
}

/** Runs until the player's messages include [message]. */
internal fun PlayerRig<MediaStoreRecorder>.runUntilMessage(message: PlayerMessage) = runUntil {
    message in player.messages.value
}

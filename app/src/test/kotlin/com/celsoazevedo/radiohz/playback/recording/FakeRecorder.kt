package com.celsoazevedo.radiohz.playback.recording

import android.content.Context
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.test.utils.CapturingAudioSink
import androidx.media3.test.utils.robolectric.IdlingMediaCodecAdapterFactory
import com.celsoazevedo.radiohz.data.FakeRecordingIndex
import com.celsoazevedo.radiohz.data.model.ConvertedFormat
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.RecordingStorage
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The recorder seam, scripted by the test, for the player's tests. Its audio renderer is Media3's,
 * with Robolectric's codecs and an audio sink that plays nothing, on the player's [clock]. It
 * records what the player asks in [calls]; [start] and [stop] move [state] as the recorder would,
 * [newStream] drops [measuredBitrate], and the test sets [state], [progress] and [measuredBitrate]
 * to anything else. [delete], [removeMissing] and [forgetConversions] remove rows from [index].
 */
@OptIn(UnstableApi::class)
internal class FakeRecorder(
    private val context: Context,
    private val clock: Clock,
    private val index: FakeRecordingIndex,
) : Recorder {
    private val received = CopyOnWriteArrayList<String>()

    /** Everything the player asked, in order: `newStream`, `start <station ID>`, `stop`. */
    val calls: List<String>
        get() = received.toList()

    /** IDs of recordings whose file no longer resolves, which [removeMissing] drops. */
    val missing: MutableSet<Long> = mutableSetOf()

    var freeSpace = 41_000_000_000

    /** The folders [chooseFolder] was given, in order. */
    val folders = CopyOnWriteArrayList<String>()

    override val state = MutableStateFlow(RecordingState.NotKnownYet)

    override val progress = MutableStateFlow(RecordingProgress())

    override val measuredBitrate = MutableStateFlow(0)

    override fun audioRenderer(
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        reselectTracks: () -> Unit,
    ): Renderer =
        MediaCodecAudioRenderer(
            context,
            IdlingMediaCodecAdapterFactory(context, clock),
            MediaCodecSelector.DEFAULT,
            /* enableDecoderFallback= */ false,
            eventHandler,
            eventListener,
            CapturingAudioSink.create(),
        )

    override fun capture(source: MediaSource): MediaSource = source

    override fun newStream() {
        received += "newStream"
        state.value = RecordingState.NotKnownYet
        measuredBitrate.value = 0
    }

    override fun start(station: Station) {
        received += "start ${station.id}"
        state.value = RecordingState.InProgress
    }

    override fun stop() {
        received += "stop"
        if (state.value == RecordingState.InProgress) {
            state.value = RecordingState.Available
            progress.value = RecordingProgress()
        }
    }

    override suspend fun delete(recordingId: Long) {
        received += "delete $recordingId"
        index.remove(recordingId)
    }

    override suspend fun removeMissing() {
        missing.forEach { index.remove(it) }
    }

    override suspend fun forgetConversions() = index.clearConversions()

    override suspend fun storage(): RecordingStorage = RecordingStorage(freeBytes = freeSpace)

    override suspend fun chooseFolder(tree: String): Boolean {
        folders += tree
        return true
    }

    override suspend fun convertedFormats(): List<ConvertedFormat> = ConvertedFormat.entries
}

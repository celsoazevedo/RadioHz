package com.celsoazevedo.radiohz.playback.recording

import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.source.MediaSource
import com.celsoazevedo.radiohz.data.model.ConvertedFormat
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.RecordingStorage
import kotlin.time.Duration
import kotlinx.coroutines.flow.StateFlow

/**
 * The recorder as the player sees it (docs/playback.md, recording). The player builds its audio
 * renderer and wraps each station's media source here, says when a new stream is loaded and when to
 * start and stop, and shows the record button, the amount recorded and the bitrate measured from
 * the frames. Everything else is the recorder's: capturing frames, keeping those not yet heard,
 * comparing formats after a reconnect, the file and where it goes, the recordings index, free
 * space, and the messages that tell the screens a recording ended or did not start, which it sends
 * through [com.celsoazevedo.radiohz.playback.PlayerMessages].
 *
 * The player calls every member on the main thread. The renderer runs on the player's playback
 * thread.
 */
@OptIn(UnstableApi::class)
internal interface Recorder {
    /**
     * The player's only audio renderer, built once, when the player is built. It tells the recorder
     * how far the sound has played. [eventHandler] and [eventListener] are the player's, for the
     * renderer's events. [reselectTracks] has the player's tracks selected again, when the renderer
     * finds from the frames that it can offload the track selected, or no longer can
     * (docs/playback.md, audio offload).
     */
    fun audioRenderer(
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        reselectTracks: () -> Unit,
    ): Renderer

    /**
     * A station's media [source], wrapped so that the recorder sees every encoded frame the player
     * reads from it, with its format and time, decoded or offloaded (docs/playback.md, capture).
     * Saved recordings are not wrapped.
     */
    fun capture(source: MediaSource): MediaSource

    /**
     * The record button for the station loaded: not known yet until the player has read the
     * stream's format, then available or unsupported, and in progress while recording. The player
     * shows it only for stations.
     */
    val state: StateFlow<RecordingState>

    /** The recording in progress so far; zero when not recording. */
    val progress: StateFlow<RecordingProgress>

    /**
     * The bitrate of the station loaded, in bits per second, measured from the frames it sees
     * (docs/playback.md, the player interface): 0 until 10 seconds of them have been read, and
     * again when another stream is loaded or a connection brings another format. The player shows
     * it only where neither the stream nor radio-browser gives a bitrate.
     */
    val measuredBitrate: StateFlow<Int>

    /**
     * Another stream was loaded: a station, or a saved recording. The format seen so far belongs to
     * the stream before, so [state] is not known yet until the player reads the next one. Any
     * recording has already been stopped with [stop].
     */
    fun newStream()

    /**
     * Starts recording [station], which is playing and whose format is known and can be recorded,
     * from the frame playing now, as the audio renderer last gave the playing position and moved on
     * since (docs/playback.md, capture). If it cannot start, the recorder sends
     * [com.celsoazevedo.radiohz.playback.PlayerMessage.RecordingNotStarted].
     */
    fun start(station: Station)

    /**
     * Stops the recording in progress, ending it with the frame playing now, as for [start], and
     * keeps the file; does nothing when not recording.
     */
    fun stop()

    /**
     * Deletes the saved recording with [recordingId]: its file, then its row; only its row while
     * its storage cannot be reached.
     */
    suspend fun delete(recordingId: Long)

    /**
     * Removes the rows of recordings whose file is gone from storage that can be reached, and
     * recovers a recording left in progress on storage that can be reached again; rows on storage
     * that cannot be reached stay (docs/playback.md, recovery and missing files).
     */
    suspend fun removeMissing()

    /**
     * Forgets what it has learned of every station's recordings, here and in the index
     * (docs/playback.md, conversion). A recording in progress goes on as it is.
     */
    suspend fun forgetConversions()

    /** Where the settings save recordings, and what of it can be reached (docs/playback.md). */
    suspend fun storage(): RecordingStorage

    /**
     * Takes the folder at [tree], chosen with the system's folder picker, and returns true; one not
     * on the storage's own documents provider is refused with false (docs/playback.md, where files
     * go).
     */
    suspend fun chooseFolder(tree: String): Boolean

    /**
     * The formats the phone can convert recordings to, in the order Opus, AAC, FLAC: those it has
     * an encoder for. Read once, off the main thread.
     */
    suspend fun convertedFormats(): List<ConvertedFormat>
}

/** How much of the recording in progress is written: audio, not clock time, and bytes. */
internal data class RecordingProgress(
    val recorded: Duration = Duration.ZERO,
    val bytes: Long = 0,
)

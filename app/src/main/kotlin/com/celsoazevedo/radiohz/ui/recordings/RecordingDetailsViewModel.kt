package com.celsoazevedo.radiohz.ui.recordings

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.celsoazevedo.radiohz.data.RecordingRepository
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.playback.RadioPlayer
import com.celsoazevedo.radiohz.ui.components.ScreenMessage
import com.celsoazevedo.radiohz.ui.components.launchWrite
import com.celsoazevedo.radiohz.ui.components.readOrNull
import com.celsoazevedo.radiohz.ui.components.stateForPage
import com.celsoazevedo.radiohz.ui.theme.Motion
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** A recording's sample rate, in hertz, and its number of channels, as its file gives them. */
data class AudioDetails(val sampleRate: Int, val channels: Int)

/**
 * What a recording's details page shows of it: the [recording] itself, whether its storage can be
 * [reachable] now, null until it is read, and its [audio] as read from the file, null when it was
 * not read or not yet.
 */
data class RecordingDetails(
    val recording: Recording,
    val reachable: Boolean?,
    val audio: AudioDetails?,
)

/** The details page's content: loading, the details, the recording gone, or an error. */
sealed interface DetailsContent {
    data object Loading : DetailsContent

    data class Showing(val details: RecordingDetails) : DetailsContent

    /** The recording is no longer listed, as once deleted. */
    data object Gone : DetailsContent

    data object Error : DetailsContent
}

/** Why the details page closes: its recording was deleted from it, or went otherwise. */
enum class Leaving {
    Deleted,
    Gone,
}

/**
 * What the details page shows (docs/features/recordings.md, a recording's details): its [content];
 * once the recording has gone, why the page closes, [leaving]; and a one-off [message] for the
 * snackbar.
 */
data class RecordingDetailsState(
    val content: DetailsContent = DetailsContent.Loading,
    val leaving: Leaving? = null,
    val message: ScreenMessage? = null,
)

/**
 * The logic of a recording's details page, for the saved recording with [recordingId]: it reads the
 * recording from the index, the storage from the [player], to tell whether the recording's storage
 * is there, and its sample rate and channels from its file with [readAudio], off the main thread,
 * each time the recording changes. Deleting goes through the player, which owns the files.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RecordingDetailsViewModel(
    private val recordingId: Long,
    recordings: RecordingRepository,
    private val player: RadioPlayer,
    private val readAudio: (Recording) -> AudioDetails?,
) : ViewModel() {
    private val retries = MutableStateFlow(0)
    private val message = MutableStateFlow<ScreenMessage?>(null)

    /** Whether Delete was confirmed here, until it failed. */
    private val deleting = MutableStateFlow(false)

    /** Whether the recording was deleted here. */
    private val deleted = MutableStateFlow(false)

    /** When the page opened, as its view model is made with it. */
    private val opened = TimeSource.Monotonic.markNow()

    /**
     * The recording from the index, with its storage and its file read as it changes. While the
     * page opened is still unseen ([Motion.PAGE_UNSEEN_MILLIS] from when it opened), it waits for
     * the reads; past that, as when the media store is busy just after a recording is deleted, it
     * shows what the index holds at once, with what was read before, and the rest as it comes.
     */
    private val content: Flow<DetailsContent> = retries.flatMapLatest {
        var last: RecordingDetails? = null
        recordings.recordings
            .map { all -> all.find { it.id == recordingId } }
            .distinctUntilChanged()
            .transformLatest { recording ->
                if (recording == null) return@transformLatest emit(DetailsContent.Gone)
                coroutineScope {
                    val read = async { details(recording) }
                    val unseen = Motion.PAGE_UNSEEN_MILLIS.milliseconds - opened.elapsedNow()
                    val quick = withTimeoutOrNull(unseen) { read.await() }
                    if (quick == null) {
                        val known = RecordingDetails(recording, last?.reachable, last?.audio)
                        emit(DetailsContent.Showing(known))
                    }
                    val details = quick ?: read.await()
                    last = details
                    emit(DetailsContent.Showing(details))
                }
            }
            .catch { emit(DetailsContent.Error) }
    }

    /** Shared as a page's state ([stateForPage]), as Recordings' is. */
    val state: StateFlow<RecordingDetailsState> =
        combine(content, deleting, deleted, message) { content, deleting, deleted, message ->
                val leaving =
                    when {
                        deleted -> Leaving.Deleted
                        content != DetailsContent.Gone -> null
                        deleting -> Leaving.Deleted
                        else -> Leaving.Gone
                    }
                RecordingDetailsState(content, leaving, message)
            }
            .distinctUntilChanged()
            .stateForPage(viewModelScope, RecordingDetailsState())

    /**
     * [recording] with whether its storage is there, as the storage reads now (taken as there when
     * it cannot be read, as Recordings does), and its audio, read from its file only while it is
     * there and finished.
     */
    private suspend fun details(recording: Recording): RecordingDetails {
        val storage = readOrNull { player.recordingStorage() }
        val reachable = storage == null || recording.volume in storage.volumes
        val audio =
            if (reachable && !recording.inProgress) {
                withContext(Dispatchers.IO) { readAudio(recording) }
            } else {
                null
            }
        return RecordingDetails(recording, reachable, audio)
    }

    /** Reads the recording again after it could not be read. */
    fun retry() {
        retries.value++
    }

    /**
     * Delete, once confirmed: deletes the recording, its file and its row, through the player, as
     * Recordings does; the page then closes and says "Recording deleted", or says that it failed.
     */
    fun delete() {
        deleting.value = true
        launchWrite(
            onFailure = {
                deleting.value = false
                message.value = ScreenMessage.Text(it)
            },
        ) {
            player.deleteRecording(recordingId)
            deleted.value = true
        }
    }

    /** Clears [RecordingDetailsState.message] once its snackbar has gone. */
    fun messageShown() {
        message.value = null
    }
}

/**
 * The sample rate and channels of [recording]'s file, as Android's extractor reads them from its
 * headers, which takes a few small reads at its start; null when the file cannot be read, and for
 * AAC, whose ADTS header describes only the AAC-LC core of HE-AAC, at half its sample rate and, for
 * HE-AAC v2, in mono (docs/playback.md, formats). Call it off the main thread.
 */
internal fun readAudio(context: Context, recording: Recording): AudioDetails? {
    if (recording.format == RecordingFormat.Aac) return null
    val extractor = MediaExtractor()
    return try {
        extractor.setDataSource(context, recording.uri.toUri(), null)
        if (extractor.trackCount == 0) return null
        val format = extractor.getTrackFormat(0)
        if (
            !format.containsKey(MediaFormat.KEY_SAMPLE_RATE) ||
                !format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
        ) {
            return null
        }
        AudioDetails(
            format.getInteger(MediaFormat.KEY_SAMPLE_RATE),
            format.getInteger(MediaFormat.KEY_CHANNEL_COUNT),
        )
    } catch (_: Exception) {
        // A file gone, refused or not one Android reads: nothing to show.
        null
    } finally {
        extractor.release()
    }
}

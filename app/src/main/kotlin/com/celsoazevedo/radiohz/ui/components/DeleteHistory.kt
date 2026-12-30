package com.celsoazevedo.radiohz.ui.components

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.HistoryRepository
import com.celsoazevedo.radiohz.data.RecordingRepository
import com.celsoazevedo.radiohz.playback.RadioPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn

/** What Delete history deletes: listening history, tracks and recordings, each ticked or not. */
data class HistoryParts(
    val listening: Boolean = true,
    val tracks: Boolean = true,
    val recordings: Boolean = true,
) {
    /** Whether anything is ticked, without which there is nothing to delete. */
    val any: Boolean
        get() = listening || tracks || recordings
}

/** Where Delete history is: choosing what to delete, or asked to confirm it. */
enum class DeleteHistoryStep {
    Choosing,
    Confirming,
}

/**
 * What [DeleteHistoryViewModel] shows: its [step], null while closed, what is ticked, a message.
 */
data class DeleteHistoryState(
    val step: DeleteHistoryStep? = null,
    val parts: HistoryParts = HistoryParts(),
    @get:StringRes val message: Int? = null,
)

/**
 * Delete history (docs/features/history.md, delete history), the same in History's title bar and in
 * Settings: a window with Listening history, Tracks and Recordings, all ticked, then "Delete
 * forever?", then the deletion. The session in progress and the recording in progress are kept, as
 * [HistoryRepository.clearSessions] keeps the one and only saved recordings are deleted. Recordings
 * are deleted through the player, which owns the files and stops one that plays. With listening
 * history or recordings goes what the recorder learned of stations, which says which were recorded.
 * Where it is and what is ticked are kept in [savedState], so the window outlasts a rotation and
 * Android ending the app; the deletion runs in the view model's scope, so it outlasts the page.
 */
class DeleteHistoryViewModel(
    private val history: HistoryRepository,
    private val recordings: RecordingRepository,
    private val player: RadioPlayer,
    private val savedState: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {
    private val message = MutableStateFlow<Int?>(null)

    val state: StateFlow<DeleteHistoryState> =
        combine(
                savedState.getStateFlow<String?>(STEP, null),
                savedState.getStateFlow(LISTENING, true),
                savedState.getStateFlow(TRACKS, true),
                savedState.getStateFlow(RECORDINGS, true),
                message,
            ) { step, listening, tracks, recordings, message ->
                DeleteHistoryState(
                    step = step?.let(DeleteHistoryStep::valueOf),
                    parts = HistoryParts(listening, tracks, recordings),
                    message = message,
                )
            }
            // Only the saved state and the message: nothing is read from the phone.
            .stateIn(viewModelScope, SharingStarted.Eagerly, DeleteHistoryState())

    /** Opens the window, with everything ticked. */
    fun open() {
        savedState[LISTENING] = true
        savedState[TRACKS] = true
        savedState[RECORDINGS] = true
        savedState[STEP] = DeleteHistoryStep.Choosing.name
    }

    /** Ticks or unticks a part. */
    fun choose(parts: HistoryParts) {
        savedState[LISTENING] = parts.listening
        savedState[TRACKS] = parts.tracks
        savedState[RECORDINGS] = parts.recordings
    }

    /** The window's Delete: asks to confirm, when something is ticked. */
    fun next() {
        if (parts().any) savedState[STEP] = DeleteHistoryStep.Confirming.name
    }

    /** Cancel, Back or a tap outside, in the window or the question: nothing is deleted. */
    fun close() {
        savedState[STEP] = null
    }

    /** The question's Delete: deletes what is ticked, then says so. */
    fun confirm() {
        val parts = parts()
        close()
        launchWrite({ message.value = it }) {
            if (parts.listening) history.clearSessions()
            if (parts.tracks) history.clearTracks()
            if (parts.recordings) {
                recordings.recordings
                    .first()
                    .filterNot { it.inProgress }
                    .forEach { player.deleteRecording(it.id) }
            }
            if (parts.listening || parts.recordings) player.forgetStationConversions()
            message.value = R.string.history_deleted
        }
    }

    /** The message has shown. */
    fun messageShown() {
        message.value = null
    }

    /** What is ticked, as the saved state holds it now. */
    private fun parts() =
        HistoryParts(
            savedState[LISTENING] ?: true,
            savedState[TRACKS] ?: true,
            savedState[RECORDINGS] ?: true,
        )

    private companion object {
        const val STEP = "delete_history_step"
        const val LISTENING = "delete_history_listening"
        const val TRACKS = "delete_history_tracks"
        const val RECORDINGS = "delete_history_recordings"
    }
}

/**
 * Delete history's window, its question and its message, as [model] says: shown by History and by
 * Settings, each of which opens it with [DeleteHistoryViewModel.open].
 */
@Composable
fun DeleteHistoryDialogs(model: DeleteHistoryViewModel) {
    val state by model.state.collectAsStateWithLifecycle()
    SnackbarMessage(state.message?.let { stringResource(it) }, model::messageShown)
    when (state.step) {
        DeleteHistoryStep.Choosing -> ChooseParts(state.parts, model)
        DeleteHistoryStep.Confirming ->
            ConfirmDialog(
                title = stringResource(R.string.delete_history_confirm_title),
                text = stringResource(state.parts.confirmText),
                confirmLabel = stringResource(R.string.delete),
                onConfirm = model::confirm,
                onDismiss = model::close,
            )
        null -> Unit
    }
}

/**
 * The window: "Delete history", then Listening history, Tracks and Recordings, each a checkbox;
 * Cancel, and Delete, which needs something ticked.
 */
@Composable
private fun ChooseParts(parts: HistoryParts, model: DeleteHistoryViewModel) {
    CheckboxDialog(
        title = stringResource(R.string.delete_history),
        options =
            listOf(
                stringResource(R.string.delete_history_listening),
                stringResource(R.string.delete_history_tracks),
                stringResource(R.string.delete_history_recordings),
            ),
        checked = listOf(parts.listening, parts.tracks, parts.recordings),
        onCheck = { index, ticked ->
            model.choose(
                when (index) {
                    0 -> parts.copy(listening = ticked)
                    1 -> parts.copy(tracks = ticked)
                    else -> parts.copy(recordings = ticked)
                },
            )
        },
        confirmLabel = stringResource(R.string.delete),
        onConfirm = model::next,
        onDismiss = model::close,
    )
}

/** The question's text, which names only what is ticked. */
private val HistoryParts.confirmText: Int
    @StringRes
    get() =
        when {
            listening && tracks && recordings -> R.string.delete_history_confirm_all
            listening && tracks -> R.string.delete_history_confirm_listening_tracks
            listening && recordings -> R.string.delete_history_confirm_listening_recordings
            tracks && recordings -> R.string.delete_history_confirm_tracks_recordings
            listening -> R.string.delete_history_confirm_listening
            tracks -> R.string.delete_history_confirm_tracks
            else -> R.string.delete_history_confirm_recordings
        }

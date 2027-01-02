package com.celsoazevedo.radiohz.ui.recordings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.RecordingRepository
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.RadioPlayer
import com.celsoazevedo.radiohz.playback.RecordingStorage
import com.celsoazevedo.radiohz.ui.components.RecordedSoFar
import com.celsoazevedo.radiohz.ui.components.ScreenMessage
import com.celsoazevedo.radiohz.ui.components.asListState
import com.celsoazevedo.radiohz.ui.components.keepListed
import com.celsoazevedo.radiohz.ui.components.launchWrite
import com.celsoazevedo.radiohz.ui.components.offersPause
import com.celsoazevedo.radiohz.ui.components.readOrNull
import com.celsoazevedo.radiohz.ui.components.recordedSoFar
import com.celsoazevedo.radiohz.ui.components.recordingPosition
import com.celsoazevedo.radiohz.ui.components.recordingPositionNow
import com.celsoazevedo.radiohz.ui.components.seekRecording
import com.celsoazevedo.radiohz.ui.components.skipRecording
import com.celsoazevedo.radiohz.ui.components.stateForPage
import kotlin.time.Duration
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/**
 * The recordings the tab lists: the one in progress, if any, and the saved ones, newest first; and
 * the [storage] recordings go to, with its free space and the storage that can be reached, read
 * with them, null when it cannot be read. The storage is part of the list it was read with, so that
 * a list leaving the screen, as when the last recording is deleted, shows its own until it has
 * gone.
 */
data class RecordingsList(
    val inProgress: Recording?,
    val saved: List<Recording>,
    val storage: RecordingStorage? = null,
) {
    /**
     * Whether [recording]'s storage can be reached, as last read; one whose storage could not be
     * read is taken as reachable.
     */
    fun reachable(recording: Recording): Boolean =
        storage == null || recording.volume in storage.volumes
}

/** What the total card adds up: the size, the number of files and their length. */
data class Totals(val bytes: Long, val files: Int, val duration: Duration)

/**
 * The saved recording the player has loaded, whether Pause is the action it offers, and whether the
 * player could not play it.
 */
data class LoadedRecording(val id: Long, val playing: Boolean, val failed: Boolean)

/**
 * What the Recordings tab shows (docs/features/recordings.md): the [list] in its states; the saved
 * recording the player has [loaded]; and a one-off [message] for the snackbar.
 */
data class RecordingsState(
    val list: ListState<RecordingsList> = ListState.Loading,
    val loaded: LoadedRecording? = null,
    val message: ScreenMessage? = null,
    /**
     * The saved recordings selected, while the tab is selecting; empty otherwise. Only finished
     * ones still listed: one that is deleted leaves it, and one left in progress is never in it.
     */
    val selected: Set<Long> = emptySet(),
)

/**
 * The recording in progress, [this] row, with the player's live count when there is one. The row is
 * brought up to date only every 30 seconds, and the player counts zero when it is not recording (as
 * for a row a stopped app left behind, before recovery), so the larger of each is shown.
 */
fun Recording.soFar(live: RecordedSoFar?): RecordedSoFar =
    RecordedSoFar(
        time = maxOf(duration, live?.time ?: Duration.ZERO),
        bytes = maxOf(sizeBytes, live?.bytes ?: 0),
    )

/** The totals of every recording, the one in progress counted with the player's [live] count. */
fun RecordingsList.totals(live: RecordedSoFar?): Totals {
    val current = inProgress?.soFar(live)
    return Totals(
        bytes = saved.sumOf { it.sizeBytes } + (current?.bytes ?: 0),
        files = saved.size + if (current == null) 0 else 1,
        duration = saved.fold(current?.time ?: Duration.ZERO) { sum, it -> sum + it.duration },
    )
}

/**
 * The logic of the Recordings tab. [state] holds what changes rarely; the ticking values,
 * [recorded] and [position], are separate flows read only by the parts that show them, so the list
 * does not redraw every second. The list is read-only: the recorder writes it, and deleting goes
 * through the player, which owns the files.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RecordingsViewModel(recordings: RecordingRepository, private val player: RadioPlayer) :
    ViewModel() {
    private val retries = MutableStateFlow(0)
    private val message = MutableStateFlow<ScreenMessage?>(null)

    /** How many times the tab has come to the front, each of which reads the storage. */
    private val storageReads = MutableStateFlow(0)

    /** The recordings selected, as chosen; [state] keeps only finished ones still listed. */
    private val chosen = MutableStateFlow<Set<Long>>(emptySet())

    init {
        // Drops the rows of recordings whose file has gone, once for each view model. It lives in
        // the History entry, so this runs the first time Recordings shows after History opens, and
        // not again as the user switches between History's tabs. A failure leaves the rows as they
        // were, with nothing to tell: the next opening of History tries again.
        launchWrite(onFailure = {}) { player.removeMissingRecordings() }
    }

    /**
     * The list, and the storage with its free space read again each time the list changes: after a
     * delete, when a recording starts or stops, and every 30 seconds while one is made; and as the
     * tab comes to the front ([readStorage]). Room reads the list again on every write to the
     * recordings or the stations table, as when a list of stations is fetched; a read that gives
     * the list as it was reads no storage. Both run in the state's collector, which runs in
     * [viewModelScope].
     */
    private val listAndSpace: Flow<ListState<RecordingsList>> =
        combine(
                retries
                    .flatMapLatest { recordings.recordings.asListState() }
                    .distinctUntilChanged(),
                storageReads,
            ) { state, _ ->
                state
            }
            .map { state ->
                when (state) {
                    is ListState.Showing -> {
                        val all = state.items
                        val storage = readOrNull { player.recordingStorage() }
                        val read = RecordingsList(null, emptyList(), storage)
                        // A recording left in progress on storage that went is listed among the
                        // saved ones on storage that cannot be reached.
                        val inProgress = all.firstOrNull { it.inProgress && read.reachable(it) }
                        val saved = all.filter {
                            it !== inProgress && (!it.inProgress || !read.reachable(it))
                        }
                        ListState.Showing(read.copy(inProgress = inProgress, saved = saved))
                    }
                    ListState.Loading -> ListState.Loading
                    ListState.Empty -> ListState.Empty
                    ListState.Error -> ListState.Error
                }
            }

    private val loaded: Flow<LoadedRecording?> =
        player.state
            .map { state ->
                (state.item as? PlayerItem.SavedRecording)?.recording?.id?.let {
                    LoadedRecording(
                        it,
                        state.status.offersPause,
                        state.status == PlayerStatus.Error,
                    )
                }
            }
            .distinctUntilChanged()

    /**
     * Shared as a page's state ([stateForPage]): once the tab has shown, it is read while the app
     * is shown, also while another of History's tabs or a page opened over History shows, so that
     * the tab coming back shows on its first frame what changed while it was away, never what it
     * showed when it was left, nor loading. What it reads is [listAndSpace]: the list, each time
     * Room reads it again, and the storage when the list has changed; the player's state is in
     * memory. The storage read as the tab comes to the front shows as soon as it is read.
     */
    val state: StateFlow<RecordingsState> =
        combine(listAndSpace, loaded, message, chosen) { list, loaded, message, chosen ->
                // One left in progress on storage that went is listed as saved, but its row is what
                // recovers its file once the storage is back, so it must not be deleted.
                val selected =
                    chosen.keepListed(list) {
                        it.saved.filterNot(Recording::inProgress).map(Recording::id)
                    }
                if (selected.size != chosen.size) this.chosen.value = selected
                RecordingsState(list, loaded, message, selected)
            }
            .distinctUntilChanged()
            .stateForPage(viewModelScope, RecordingsState())

    /** The recording in progress, once a second while recording. */
    val recorded: Flow<RecordedSoFar> = player.recordedSoFar()

    /**
     * The position in [recording], four times a second while it plays, while the player has it
     * loaded: [RadioPlayer.recordingPosition].
     */
    fun position(recording: Recording): Flow<Duration> = player.recordingPosition(recording)

    /** Where [recording] is now, read at once: [RadioPlayer.recordingPositionNow]. */
    fun positionNow(recording: Recording): Duration = player.recordingPositionNow(recording)

    /** Reads the storage again, as the tab comes to the front. */
    fun readStorage() = storageReads.update { it + 1 }

    /** Reads the list again after it could not be read. */
    fun retry() {
        retries.value++
    }

    /**
     * Play or Pause on the saved recording with [recordingId]. When the player has it loaded, this
     * pauses it, or plays it on from where it is (from the start again once it has ended);
     * otherwise [playRecording], the shared player action, loads it and plays it from the start,
     * asking first if a recording is in progress.
     */
    fun playOrPause(recordingId: Long, playRecording: (Long) -> Unit) {
        val state = player.state.value
        val isLoaded = (state.item as? PlayerItem.SavedRecording)?.recording?.id == recordingId
        when {
            !isLoaded -> playRecording(recordingId)
            state.status.offersPause -> player.pause()
            else -> player.play()
        }
    }

    /** The slider let go: [RadioPlayer.seekRecording]. */
    fun seekTo(recording: Recording, position: Duration) = player.seekRecording(recording, position)

    /** Back 10 seconds or Forward 10 seconds: [RadioPlayer.skipRecording]. */
    fun skip(recording: Recording, by: Duration) = player.skipRecording(recording, by)

    /**
     * Deletes the saved recording with [recordingId], its file and its row, through the player,
     * which stops it first if it is playing; then says "Recording deleted" in
     * [RecordingsState.message], or that it failed.
     */
    fun delete(recordingId: Long) =
        launchWrite(::failed) {
            player.deleteRecording(recordingId)
            message.value = ScreenMessage.Text(R.string.recordings_delete_message)
        }

    /** Press and hold on a saved recording: starts selecting, with it selected. */
    fun select(recordingId: Long) {
        chosen.value = setOf(recordingId)
    }

    /** A tap or press and hold while selecting: selects it, or leaves it out; none left ends. */
    fun toggle(recordingId: Long) {
        chosen.update { if (recordingId in it) it - recordingId else it + recordingId }
    }

    /** Select all: every saved recording, of which [state] keeps those that can be selected. */
    fun selectAll() {
        val list = (state.value.list as? ListState.Showing)?.items ?: return
        chosen.value = list.saved.mapTo(HashSet()) { it.id }
    }

    /** Close, Back or another tab: ends the selection. */
    fun endSelection() {
        chosen.value = emptySet()
    }

    /**
     * Delete, once confirmed: deletes the recordings selected, each through the player, as a single
     * delete is, and the selection ends; then says how many, "3 recordings deleted", in
     * [RecordingsState.message], or that it failed.
     */
    fun deleteSelected() {
        val ids = state.value.selected
        chosen.value = emptySet()
        launchWrite(::failed) {
            ids.forEach { player.deleteRecording(it) }
            message.value =
                ScreenMessage.Count(R.plurals.recordings_delete_selected_message, ids.size)
        }
    }

    /** A write that failed: [text] says so. */
    private fun failed(text: Int) {
        message.value = ScreenMessage.Text(text)
    }

    /**
     * A tap on [recording], whose storage cannot be reached: says what to connect to play it, in
     * [RecordingsState.message].
     */
    fun notReachable(recording: Recording) {
        message.value =
            ScreenMessage.Text(
                when (recording.place) {
                    RecordingPlace.SdCard -> R.string.recordings_insert_sd_card
                    RecordingPlace.UsbDrive -> R.string.recordings_connect_usb_drive
                    RecordingPlace.Phone,
                    RecordingPlace.Folder -> R.string.recordings_connect_storage
                },
            )
    }

    /** Clears [RecordingsState.message] once its snackbar has gone. */
    fun messageShown() {
        message.value = null
    }
}

package com.celsoazevedo.radiohz.ui.history

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.HistoryRepository
import com.celsoazevedo.radiohz.data.StationRepository
import com.celsoazevedo.radiohz.data.model.Session
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.Track
import com.celsoazevedo.radiohz.ui.components.ScreenMessage
import com.celsoazevedo.radiohz.ui.components.launchWrite
import com.celsoazevedo.radiohz.ui.components.stateForPage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update

/** A listening session read on its own, for its songs on their own page or beside the list. */
sealed interface SessionState {
    /** Not read yet. */
    data object Loading : SessionState

    data class Showing(val session: Session) : SessionState

    /** It no longer exists: Delete history deleted it, or it was too short to keep. */
    data object Gone : SessionState

    /** It could not be read: a message and Retry. */
    data object Error : SessionState
}

/** The session with [id] as a [SessionState]: Loading, then each value read; Error ends it. */
private fun HistoryRepository.sessionState(id: Long): Flow<SessionState> =
    session(id)
        .map { session -> session?.let(SessionState::Showing) ?: SessionState.Gone }
        .onStart { emit(SessionState.Loading) }
        // A failed read. Cancellation is not caught: catch passes it on.
        .catch { emit(SessionState.Error) }

/**
 * What the History page shows besides its paged lists: whether Tracks is [filtered] to a station
 * and that station, once read, for its chip ([filterStation]); and the session [chosenId] whose
 * songs show beside the list on expanded screens, as [chosen].
 */
data class HistoryState(
    val filtered: Boolean = false,
    val filterStation: Station? = null,
    val chosenId: Long? = null,
    val chosen: SessionState? = null,
    /** The sessions selected in Listening, while it is selecting; empty otherwise. */
    val selectedSessions: Set<Long> = emptySet(),
    /** The songs selected in Tracks, while it is selecting; empty otherwise. */
    val selectedTracks: Set<Long> = emptySet(),
    /**
     * A one-off message for the snackbar, such as "3 songs deleted" or a failed delete; null once
     * it has shown.
     */
    val message: ScreenMessage? = null,
)

/**
 * The History page (docs/features/history.md): the sessions and the songs heard, a page at a time,
 * newest first; Tracks filtered to [stationId], until the filter is cleared; and on expanded
 * screens the chosen session's songs. The filter and the chosen session are kept in [savedState],
 * so they outlive the process as the page does. The sessions and songs selected, for a delete, are
 * kept here, so they outlast a rotation; Select all reads every ID once, which a list of 100,000
 * keeps in a few megabytes.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HistoryViewModel(
    private val history: HistoryRepository,
    stations: StationRepository,
    private val savedState: SavedStateHandle,
    private val stationId: String?,
) : ViewModel() {
    private val filter = savedState.getStateFlow(FILTER, stationId)
    private val chosenId = savedState.getStateFlow<Long?>(CHOSEN, null)
    private val retries = MutableStateFlow(0)
    private val selectedSessions = MutableStateFlow<Set<Long>>(emptySet())
    private val selectedTracks = MutableStateFlow<Set<Long>>(emptySet())
    private val message = MutableStateFlow<ScreenMessage?>(null)

    val sessions: Flow<PagingData<Session>> = history.sessions().cachedIn(viewModelScope)

    /** Every song heard. */
    val tracks: Flow<PagingData<Track>> = history.tracks(null).cachedIn(viewModelScope)

    /**
     * The songs heard on the station Tracks is filtered to: a list of its own, apart from [tracks],
     * so that clearing the filter shows a list of every song that has only ever been at its top.
     */
    val stationTracks: Flow<PagingData<Track>> =
        filter.filterNotNull().flatMapLatest { history.tracks(it) }.cachedIn(viewModelScope)

    /** The songs of the chosen session, for expanded screens; nothing until one is chosen. */
    val chosenTracks: Flow<PagingData<Track>> =
        chosenId
            .filterNotNull()
            .flatMapLatest { history.sessionTracks(it) }
            .cachedIn(viewModelScope)

    private val filterStation: Flow<Station?> = filter.flatMapLatest { id ->
        if (id == null) flowOf(null)
        // Without its station read, the chip is left out; the filter still applies.
        else stations.station(id).catch { emit(null) }
    }

    /** The chosen session as read, with the ID it was read for. */
    private val chosen: Flow<Pair<Long, SessionState>?> =
        combine(chosenId, retries) { id, _ -> id }
            .flatMapLatest { id ->
                if (id == null) flowOf(null) else history.sessionState(id).map { id to it }
            }

    val state: StateFlow<HistoryState> =
        combine(
                combine(filter, filterStation, chosenId, chosen) { filter, station, chosenId, chosen
                    ->
                    // Until the session just chosen is read, it is loading, rather than the one
                    // chosen before it.
                    val read =
                        chosen?.takeIf { (id) -> id == chosenId }?.second
                            ?: chosenId?.let { SessionState.Loading }
                    HistoryState(filter != null, station, chosenId, read)
                },
                selectedSessions,
                selectedTracks,
                message,
            ) { state, sessions, tracks, message ->
                state.copy(selectedSessions = sessions, selectedTracks = tracks, message = message)
            }
            // Until the station and the session are read, what the saved state already says, so
            // that the page shows the filtered list, and the chosen session, from the start.
            .stateForPage(
                viewModelScope,
                HistoryState(filtered = filter.value != null, chosenId = chosenId.value),
            )

    /** Shows the songs heard on every station in Tracks; a selection of its songs ends. */
    fun clearFilter() {
        selectedTracks.value = emptySet()
        savedState[FILTER] = null
    }

    /** Press and hold on a session in Listening: starts selecting, with it selected. */
    fun selectSession(id: Long) {
        selectedSessions.value = setOf(id)
    }

    /** A tap or press and hold while selecting: selects [id], or leaves it out; none left ends. */
    fun toggleSession(id: Long) {
        selectedSessions.update { if (id in it) it - id else it + id }
    }

    /** Leaves out [id], if selected: a session whose sound came back; none left ends. */
    fun leaveOutSession(id: Long) {
        selectedSessions.update { it - id }
    }

    /** Select all in Listening: every session but the one with sound. */
    fun selectAllSessions() =
        launchWrite(::failed) {
            val ids = history.endedSessionIds()
            // Unless the selection ended while the IDs were read.
            selectedSessions.update { if (it.isEmpty()) it else ids.toHashSet() }
        }

    /** Press and hold on a song in Tracks: starts selecting, with it selected. */
    fun selectTrack(id: Long) {
        selectedTracks.value = setOf(id)
    }

    /** A tap or press and hold while selecting: selects [id], or leaves it out; none left ends. */
    fun toggleTrack(id: Long) {
        selectedTracks.update { if (id in it) it - id else it + id }
    }

    /** Select all in Tracks: every song it lists, those of its station while it is filtered. */
    fun selectAllTracks() =
        launchWrite(::failed) {
            val ids = history.trackIds(filter.value)
            selectedTracks.update { if (it.isEmpty()) it else ids.toHashSet() }
        }

    /** Close, Back or another tab: ends the selection in Listening and in Tracks. */
    fun endSelection() {
        selectedSessions.value = emptySet()
        selectedTracks.value = emptySet()
    }

    /**
     * Delete, once confirmed: deletes the sessions selected, and the selection ends; then says how
     * many, "3 items deleted from listening history". One whose sound has just come back is kept
     * and not counted, and when it was the only one nothing is said.
     */
    fun deleteSelectedSessions() {
        val ids = selectedSessions.value
        selectedSessions.value = emptySet()
        launchWrite(::failed) {
            val ended = history.endedSessionIds().filter { it in ids }
            if (ended.isEmpty()) return@launchWrite
            history.deleteSessions(ended)
            message.value =
                ScreenMessage.Count(R.plurals.history_delete_sessions_message, ended.size)
        }
    }

    /**
     * Delete, once confirmed: deletes the songs selected, and the selection ends; then says how
     * many, "3 songs deleted".
     */
    fun deleteSelectedTracks() {
        val ids = selectedTracks.value
        selectedTracks.value = emptySet()
        launchWrite(::failed) {
            history.deleteTracks(ids)
            message.value = ScreenMessage.Count(R.plurals.history_delete_tracks_message, ids.size)
        }
    }

    /** A write that failed: [text] says so. */
    private fun failed(text: Int) {
        message.value = ScreenMessage.Text(text)
    }

    /** The message has shown. */
    fun messageShown() {
        message.value = null
    }

    /** Filters Tracks to [stationId] again, as the page was opened, after a clear. */
    fun filterAsOpened() {
        savedState[FILTER] = stationId
    }

    /** Shows the songs of the session with [sessionId] beside the list (expanded screens). */
    fun choose(sessionId: Long) {
        savedState[CHOSEN] = sessionId
    }

    /** Reads the chosen session again after it could not be read. */
    fun retryChosen() {
        retries.update { it + 1 }
    }

    private companion object {
        const val FILTER = "filter"
        const val CHOSEN = "chosen"
    }
}

/**
 * A listening session's songs on their own page (compact and medium windows): the session, and its
 * songs a page at a time, newest first.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SessionViewModel(history: HistoryRepository, val sessionId: Long) : ViewModel() {
    private val retries = MutableStateFlow(0)

    val state: StateFlow<SessionState> =
        retries
            .flatMapLatest { history.sessionState(sessionId) }
            .stateForPage(viewModelScope, SessionState.Loading)

    val tracks: Flow<PagingData<Track>> = history.sessionTracks(sessionId).cachedIn(viewModelScope)

    /** Reads the session again after it could not be read. */
    fun retry() {
        retries.update { it + 1 }
    }
}

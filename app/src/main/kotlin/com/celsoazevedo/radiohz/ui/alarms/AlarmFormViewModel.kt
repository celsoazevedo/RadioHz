package com.celsoazevedo.radiohz.ui.alarms

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.celsoazevedo.radiohz.data.AlarmRepository
import com.celsoazevedo.radiohz.data.StationRepository
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.StationAlarm
import com.celsoazevedo.radiohz.playback.AlarmControls
import com.celsoazevedo.radiohz.playback.AlarmObstacle
import com.celsoazevedo.radiohz.ui.components.launchWrite
import com.celsoazevedo.radiohz.ui.components.readOrNull
import com.celsoazevedo.radiohz.ui.components.stateForPage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** What Add alarm and Edit alarm show (docs/features/alarms.md). */
data class AlarmFormState(
    /**
     * The alarm as chosen so far, with no station's ID while none is chosen; null until it is read.
     * Its time is the one the form starts with: the time input keeps its own.
     */
    val alarm: Alarm? = null,
    /** Whether a choice differs from the one the form started with; the time's is the page's. */
    val changed: Boolean = false,
    /** The station chosen, or null while none is, or its station is not on the device any more. */
    val station: Station? = null,
    /** Whether the alarm to edit could not be read. */
    val unread: Boolean = false,
    /** What stands in the way of alarms, as last read. */
    val obstacles: Set<AlarmObstacle> = emptySet(),
    /** Set once the page's work is done, and it closes. */
    val end: AlarmFormEnd? = null,
    /** A failed write's message, for the snackbar; null once it has shown. */
    val message: Int? = null,
)

/** How the form ends. */
sealed interface AlarmFormEnd {
    /** [alarm] was saved; [first], the user's first alarm. */
    data class Saved(val alarm: Alarm, val first: Boolean) : AlarmFormEnd

    /** The alarm was deleted: [alarm], or null when it had gone already. */
    data class Deleted(val alarm: StationAlarm?) : AlarmFormEnd
}

/**
 * The logic of Add alarm, or, with [alarmId], of Edit alarm for the alarm with that ID. A new alarm
 * starts with the choices of the alarm saved last, and plays the station with [stationId] when one
 * is given. The choices are kept in [savedState], so that they come back after Android ended the
 * app in the background.
 */
class AlarmFormViewModel(
    private val alarmId: Long?,
    private val stationId: String?,
    private val alarms: AlarmRepository,
    private val stations: StationRepository,
    private val controls: AlarmControls,
    private val savedState: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {
    /** Kept in [savedState] as JSON; one another version of the app left is read anew instead. */
    private val draft = MutableStateFlow(savedState.get<String>(DRAFT)?.let(::alarmOrNull))
    /** The alarm as the form started, which the choices are compared with, kept as they are. */
    private var start = savedState.get<String>(START)?.let(::alarmOrNull)
    private val local = MutableStateFlow(AlarmFormState())

    /**
     * Whether a write runs or has ended the form, which still takes taps as it leaves: a second tap
     * on Save must not add a second alarm. A write that failed leaves the next one free to try.
     */
    private var writing = false

    @OptIn(ExperimentalCoroutinesApi::class)
    private val station: Flow<Station?> =
        draft
            .map { it?.stationId.orEmpty() }
            .distinctUntilChanged()
            .flatMapLatest { id ->
                if (id.isEmpty()) flowOf(null) else stations.station(id).catch { emit(null) }
            }

    val state: StateFlow<AlarmFormState> =
        combine(draft, station, local) { draft, station, local ->
                local.copy(alarm = draft, changed = draft != start, station = station)
            }
            .stateForPage(viewModelScope, AlarmFormState())

    init {
        if (draft.value == null) load()
    }

    /** Retry, after the alarm could not be read: reads it again. */
    fun retry() {
        local.update { it.copy(unread = false) }
        load()
    }

    /** Changes one of the alarm's choices. */
    fun change(change: (Alarm) -> Alarm) {
        setDraft(change(draft.value ?: return))
    }

    /** Reads what stands in the way again: as the page shows, and on coming back from a setting. */
    fun readObstacles() {
        viewModelScope.launch {
            val found = readOrNull { controls.obstacles() }.orEmpty()
            local.update { it.copy(obstacles = found) }
        }
    }

    /**
     * Save: stores the alarm at [hour]:[minute], on, with any snooze over. One that cannot be
     * stored says so, and the page stays as it is.
     */
    fun save(hour: Int, minute: Int) = write {
        val alarm =
            checkNotNull(draft.value)
                .copy(
                    hour = hour,
                    minute = minute,
                    on = true,
                    snoozedUntil = null,
                    snoozes = 0,
                )
        val first = alarmId == null && alarms.alarms.first().isEmpty()
        val id = alarms.save(alarm)
        local.update { it.copy(end = AlarmFormEnd.Saved(alarm.copy(id = id), first)) }
    }

    /** Delete alarm: deletes it at once; the frame offers Undo. */
    fun delete() = write {
        val deleted = alarmId?.let { alarms.delete(it) }
        local.update { it.copy(end = AlarmFormEnd.Deleted(deleted)) }
    }

    /** The message has shown. */
    fun messageShown() = local.update { it.copy(message = null) }

    /**
     * The form's first choices: the alarm's when editing, or those of the alarm saved last. That
     * one is only a start, so a read of it that fails leaves Alarm's own.
     */
    private fun load() {
        viewModelScope.launch {
            val alarm =
                if (alarmId != null) {
                    readOrNull { alarms.alarm(alarmId) }?.alarm
                } else {
                    val last = readOrNull { alarms.savedLast() } ?: NEW_ALARM
                    last.copy(id = Alarm.NEW, stationId = stationId ?: last.stationId)
                }
            if (alarm == null) {
                local.update { it.copy(unread = true) }
            } else {
                start = alarm
                savedState[START] = Json.encodeToString(alarm)
                setDraft(alarm)
            }
        }
    }

    private fun write(block: suspend () -> Unit) {
        if (writing) return
        writing = true
        launchWrite(
            onFailure = { message ->
                writing = false
                local.update { it.copy(message = message) }
            },
            write = block,
        )
    }

    private fun setDraft(alarm: Alarm) {
        draft.value = alarm
        savedState[DRAFT] = Json.encodeToString(alarm)
    }

    private companion object {
        const val DRAFT = "alarm"
        const val START = "start"

        fun alarmOrNull(json: String): Alarm? =
            try {
                Json.decodeFromString<Alarm>(json)
            } catch (_: SerializationException) {
                null
            }

        /** Where the user's first alarm starts: no station, at 7 in the morning. */
        val NEW_ALARM = Alarm(stationId = "", hour = 7, minute = 0)
    }
}

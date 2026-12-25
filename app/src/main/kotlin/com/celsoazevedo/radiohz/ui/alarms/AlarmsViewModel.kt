package com.celsoazevedo.radiohz.ui.alarms

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.celsoazevedo.radiohz.data.AlarmRepository
import com.celsoazevedo.radiohz.data.SettingsRepository
import com.celsoazevedo.radiohz.data.StationRepository
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.data.model.AlarmChoices
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.StationAlarm
import com.celsoazevedo.radiohz.playback.AlarmControls
import com.celsoazevedo.radiohz.playback.AlarmObstacle
import com.celsoazevedo.radiohz.ui.components.asListState
import com.celsoazevedo.radiohz.ui.components.keepListed
import com.celsoazevedo.radiohz.ui.components.launchWrite
import com.celsoazevedo.radiohz.ui.components.readOrNull
import com.celsoazevedo.radiohz.ui.components.stateForPage
import java.time.DayOfWeek
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** What the page of alarms shows (docs/features/alarms.md). */
data class AlarmsState(
    /** The alarms, by time of day. */
    val alarms: ListState<List<StationAlarm>> = ListState.Loading,
    /** What stands in the way of alarms, as last read. */
    val obstacles: Set<AlarmObstacle> = emptySet(),
    /** A failed write's message, for the snackbar; null once it has shown. */
    val message: Int? = null,
    /** The ID of the alarm that rings, or null while none does. */
    val ringing: Long? = null,
    /** The ID of the alarm whose card is open, or null while none is. */
    val open: Long? = null,
    /**
     * The IDs of the alarms selected, while the page is selecting; empty otherwise. An alarm that
     * goes leaves it.
     */
    val selected: Set<Long> = emptySet(),
    /** The alarm whose time the time window asks for, or null while it is closed. */
    val timeFor: AskedFor? = null,
    /** The alarm whose station the sheet of stations asks for, or null while it is closed. */
    val stationFor: AskedFor? = null,
)

/**
 * The alarm something is asked for, its time in the time window or its station in the sheet of
 * stations: the one with [alarmId], or, for null, a new one, which is not stored until all is
 * known.
 */
@Serializable
data class AskedFor(
    val alarmId: Long? = null,
    /** Null for a new alarm with no station yet. */
    val stationId: String? = null,
    /** The time chosen, or the one the time window starts at. */
    val hour: Int,
    val minute: Int,
    /** Whether it comes from Set alarm, so that Cancel returns to where the user was. */
    val setAlarm: Boolean = false,
    /** The days it rings on, so that the time window can say when. */
    val days: Set<DayOfWeek> = emptySet(),
    /** Whether the time it has already leaves it off, or snoozed: it would not ring then next. */
    val waits: Boolean = false,
)

/**
 * The logic of the page of alarms: the alarms, the card open, every change of an alarm, stored at
 * once, and what stands in their way. With [stationId], from Set alarm, it asks for the time of a
 * new alarm with that station as it starts. The card open, and what is asked for, are kept in
 * [savedState], so that they come back after Android ended the app in the background. The alarms
 * selected are kept here, so that they outlast a rotation and another page shown over this one.
 */
class AlarmsViewModel(
    private val alarms: AlarmRepository,
    private val controls: AlarmControls,
    private val stations: StationRepository,
    private val settings: SettingsRepository,
    private val savedState: SavedStateHandle = SavedStateHandle(),
    private val stationId: String? = null,
) : ViewModel() {
    private val retries = MutableStateFlow(0)

    /** The time of a new alarm whose station was not chosen, for Add alarm to start at. */
    private var left: AskedFor? = null

    /** All but the alarms and the one that rings. */
    private val local =
        MutableStateFlow(
            AlarmsState(
                open = savedState[OPEN],
                timeFor = saved(TIME),
                stationFor = saved(STATION),
            ),
        )

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<AlarmsState> =
        combine(
                retries.flatMapLatest { alarms.alarms.asListState() },
                controls.ringing.map { it.realId },
                local,
            ) { alarms, ringing, local ->
                val selected =
                    local.selected.keepListed(alarms) { list -> list.map { it.alarm.id } }
                if (selected.size != local.selected.size) {
                    this.local.update { it.copy(selected = selected) }
                }
                local.copy(alarms = alarms, ringing = ringing, selected = selected)
            }
            .stateForPage(viewModelScope, local.value)

    init {
        if (stationId != null && savedState.get<Boolean>(ASKED) == null) add()
    }

    /** Reads the alarms again after a failed read. */
    fun retry() {
        retries.value++
    }

    /** Reads what stands in the way again: as the page shows, and on coming back from a setting. */
    fun readObstacles() = local.update { it.copy(obstacles = controls.obstacles()) }

    /** Opens the card of the alarm with [id], closing any other, or for null closes it. */
    fun open(id: Long?) {
        savedState[OPEN] = id
        local.update { it.copy(open = id) }
    }

    /**
     * Asks for the time of a new alarm, from that of the alarm saved last, whose station it has:
     * Add alarm. With none saved, it starts at the time of one left without a station, if there is
     * one. The first time, and [again], the page of Set alarm asks for one with its own.
     */
    fun add(again: Boolean = false) {
        val setAlarm = stationId != null && (again || savedState.get<Boolean>(ASKED) == null)
        viewModelScope.launch {
            val last = readOrNull { alarms.savedLast() }
            if (local.value.timeFor != null) return@launch
            savedState[ASKED] = true
            askStation(null)
            askTime(
                AskedFor(
                    stationId = if (setAlarm) stationId else last?.stationId,
                    hour = last?.hour ?: left?.hour ?: FIRST_HOUR,
                    minute = last?.minute ?: left?.minute ?: 0,
                    setAlarm = setAlarm,
                    days = last?.days.orEmpty(),
                ),
            )
        }
    }

    /** Asks for another time for [alarm]. */
    fun changeTime(alarm: Alarm) =
        askTime(
            AskedFor(
                alarm.id,
                alarm.stationId,
                alarm.hour,
                alarm.minute,
                days = alarm.days,
                waits = !alarm.on || alarm.snoozedUntil != null,
            ),
        )

    /** The time window was left without a time. */
    fun timeNotChosen() = askTime(null)

    /**
     * [hour]:[minute] was chosen in the time window. Has the alarm ring then, or adds the new one:
     * [onSet] hears of it, and whether it is the user's first. The time it had already changes
     * nothing. For a new alarm with no station yet, the sheet of stations opens.
     */
    fun timeChosen(hour: Int, minute: Int, onSet: (Alarm, first: Boolean) -> Unit) {
        // A second tap can come before the window has gone.
        val asked = local.value.timeFor ?: return
        askTime(null)
        val chosen = asked.copy(hour = hour, minute = minute)
        when {
            asked.alarmId != null ->
                if (chosen != asked) {
                    write { alarms.setTime(asked.alarmId, hour, minute)?.let { onSet(it, false) } }
                }
            asked.stationId != null -> add(chosen, asked.stationId, onSet)
            else -> askStation(chosen)
        }
    }

    /** Asks for another station for [alarm]. */
    fun changeStation(alarm: Alarm) =
        askStation(AskedFor(alarm.id, alarm.stationId, alarm.hour, alarm.minute))

    /** The sheet of stations was left without a choice: a new alarm is not added. */
    fun stationNotChosen() {
        val asked = local.value.stationFor ?: return
        if (asked.alarmId == null) left = asked
        askStation(null)
    }

    /**
     * The station with [id] was chosen in the sheet of stations. A new alarm is added with it, of
     * which [onSet] hears, as of [timeChosen].
     */
    fun stationChosen(id: String, onSet: (Alarm, first: Boolean) -> Unit) {
        val asked = local.value.stationFor ?: return
        // Its time is kept until it is added, which can fail.
        stationNotChosen()
        if (asked.alarmId == null) add(asked, id, onSet)
        else
            write {
                stations.copyIcecastEntry(id)
                alarms.change(asked.alarmId) { it.copy(stationId = id) }
            }
    }

    /**
     * Adds an alarm at [chosen]'s time and days with the station with [stationId], on, which rings
     * as Settings has new alarms ring, and opens its card. An entry of the Icecast directory is
     * copied into the stations first, as playing it does.
     */
    private fun add(
        chosen: AskedFor,
        stationId: String,
        onSet: (Alarm, first: Boolean) -> Unit,
    ) = write {
        stations.copyIcecastEntry(stationId)
        // Only a start: when they cannot be read, the app's own choices are one too.
        val choices = readOrNull { settings.settings.first().newAlarms } ?: AlarmChoices()
        val alarm =
            Alarm(
                    stationId = stationId,
                    hour = chosen.hour,
                    minute = chosen.minute,
                    days = chosen.days,
                )
                .with(choices)
        val first = alarms.alarms.first().isEmpty()
        val id = alarms.save(alarm)
        left = null
        open(id)
        onSet(alarm.copy(id = id), first)
    }

    /**
     * Gives the alarm with [id] the choices [change] makes of those stored, and leaves it on, off,
     * snoozed or ringing as it is.
     */
    fun change(id: Long, change: (Alarm) -> Alarm) = write { alarms.change(id, change) }

    /** Turns the alarms with [ids] [on] or off; [onSet] hears of those turned on. */
    fun setOn(ids: List<Long>, on: Boolean, onSet: (List<Alarm>) -> Unit) = write {
        ids.forEach { alarms.setOn(it, on) }
        if (on) onSet(ids.mapNotNull { id -> readOrNull { alarms.alarm(id) }?.alarm })
    }

    /**
     * Deletes the alarms with [ids] at once; [onDeleted] hears of them, to offer Undo, also when
     * another of them could not be deleted.
     */
    fun delete(ids: List<Long>, onDeleted: (List<StationAlarm>) -> Unit) = write {
        val deleted = mutableListOf<StationAlarm>()
        try {
            ids.forEach { id -> alarms.delete(id)?.let(deleted::add) }
        } finally {
            if (deleted.isNotEmpty()) onDeleted(deleted)
            if (deleted.any { it.alarm.id == local.value.open }) open(null)
        }
    }

    /** Menu › Select: starts selecting, with the alarm with [id] selected; an open card closes. */
    fun select(id: Long) {
        open(null)
        local.update { it.copy(selected = setOf(id)) }
    }

    /** A tap while selecting: selects the alarm with [id], or leaves it out; none left ends. */
    fun toggle(id: Long) = local.update {
        it.copy(selected = if (id in it.selected) it.selected - id else it.selected + id)
    }

    /** Select all: selects every alarm. */
    fun selectAll() {
        val all = (state.value.alarms as? ListState.Showing)?.items ?: return
        local.update { it.copy(selected = all.mapTo(HashSet()) { alarm -> alarm.alarm.id }) }
    }

    /** Close, Back, or what is done to the alarms selected: ends selecting. */
    fun endSelection() = local.update { it.copy(selected = emptySet()) }

    /** The message has shown. */
    fun messageShown() = local.update { it.copy(message = null) }

    private fun write(block: suspend () -> Unit) =
        launchWrite({ message -> local.update { it.copy(message = message) } }, block)

    private fun askTime(asked: AskedFor?) {
        save(TIME, asked)
        local.update { it.copy(timeFor = asked) }
    }

    private fun askStation(asked: AskedFor?) {
        save(STATION, asked)
        local.update { it.copy(stationFor = asked) }
    }

    /** Kept as JSON; one another version of the app left is taken for none. */
    private fun save(key: String, asked: AskedFor?) {
        savedState[key] = asked?.let { Json.encodeToString(it) }
    }

    private fun saved(key: String): AskedFor? =
        savedState.get<String>(key)?.let {
            try {
                Json.decodeFromString<AskedFor>(it)
            } catch (_: SerializationException) {
                null
            }
        }

    private companion object {
        /** The ID of the alarm whose card is open. */
        const val OPEN = "open"

        /** What the time window asks for. */
        const val TIME = "time"

        /** What the sheet of stations asks for. */
        const val STATION = "station"

        /** Whether the page of Set alarm has asked for the time. */
        const val ASKED = "asked"

        /** Where the user's first alarm starts: 7 in the morning. */
        const val FIRST_HOUR = 7
    }
}

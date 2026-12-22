package com.celsoazevedo.radiohz.ui.alarms

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.celsoazevedo.radiohz.data.AlarmRepository
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.StationAlarm
import com.celsoazevedo.radiohz.playback.AlarmControls
import com.celsoazevedo.radiohz.playback.AlarmObstacle
import com.celsoazevedo.radiohz.ui.components.asListState
import com.celsoazevedo.radiohz.ui.components.launchWrite
import com.celsoazevedo.radiohz.ui.components.readOrNull
import com.celsoazevedo.radiohz.ui.components.stateForPage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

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
)

/** The logic of the page of alarms: the alarms, their switches, and what stands in their way. */
class AlarmsViewModel(
    private val alarms: AlarmRepository,
    private val controls: AlarmControls,
) : ViewModel() {
    private val retries = MutableStateFlow(0)
    private val obstacles = MutableStateFlow(emptySet<AlarmObstacle>())
    private val message = MutableStateFlow<Int?>(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<AlarmsState> =
        combine(
                retries.flatMapLatest { alarms.alarms.asListState() },
                obstacles,
                message,
                controls.ringing.map { it.realId },
                ::AlarmsState,
            )
            .stateForPage(viewModelScope, AlarmsState())

    /** Reads the alarms again after a failed read. */
    fun retry() {
        retries.value++
    }

    /** Reads what stands in the way again: as the page shows, and on coming back from a setting. */
    fun readObstacles() {
        viewModelScope.launch { obstacles.value = readOrNull { controls.obstacles() }.orEmpty() }
    }

    /** Turns [alarm] [on] or off; [onSet] hears of one turned on. */
    fun setOn(alarm: Alarm, on: Boolean, onSet: (Alarm) -> Unit) =
        launchWrite({ message.value = it }) {
            alarms.setOn(alarm.id, on)
            if (on) onSet(alarm.copy(on = true, snoozedUntil = null))
        }

    /** The message has shown. */
    fun messageShown() {
        message.value = null
    }
}

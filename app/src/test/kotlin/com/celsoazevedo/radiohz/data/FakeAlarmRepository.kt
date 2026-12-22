package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.data.model.StationAlarm
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

/** The user's alarms, in memory, with [stored]'s stations. A test reads and sets [current]. */
class FakeAlarmRepository(
    private val stored: FakeStationRepository = FakeStationRepository(),
) : AlarmRepository {
    /** The alarms, in the order they were added. */
    val current = MutableStateFlow(emptyList<Alarm>())

    private var last: Long? = null

    override val alarms: Flow<List<StationAlarm>> =
        combine(current, stored.stored) { alarms, stations ->
            alarms
                .sortedBy { it.hour * 60 + it.minute }
                .mapNotNull { alarm ->
                    stations.find { it.id == alarm.stationId }?.let { StationAlarm(alarm, it) }
                }
        }

    override suspend fun alarm(id: Long) = alarms.first().find { it.alarm.id == id }

    override suspend fun savedLast() = current.value.find { it.id == last }

    override suspend fun save(alarm: Alarm): Long {
        val new = alarm.id == Alarm.NEW
        val id = if (new) (current.value.maxOfOrNull { it.id } ?: 0) + 1 else alarm.id
        val saved = alarm.copy(id = id, snoozedUntil = null, snoozes = 0)
        current.update { all ->
            if (new) all + saved else all.map { if (it.id == id) saved else it }
        }
        last = id
        return id
    }

    override suspend fun setOn(id: Long, on: Boolean) =
        change(id) { it.copy(on = on, snoozedUntil = null, snoozes = 0) }

    override suspend fun delete(id: Long): StationAlarm? =
        alarm(id)?.also { current.update { all -> all.filter { it.id != id } } }

    override suspend fun restore(alarm: StationAlarm) = current.update { all ->
        (all + alarm.alarm).sortedBy { it.id }
    }

    override suspend fun snoozed(id: Long, until: Instant) =
        change(id) { it.copy(on = true, snoozedUntil = until, snoozes = it.snoozes + 1) }

    override suspend fun rang(id: Long) =
        change(id) { it.copy(on = it.on && it.days.isNotEmpty(), snoozedUntil = null, snoozes = 0) }

    private fun change(id: Long, to: (Alarm) -> Alarm) = current.update { all ->
        all.map { if (it.id == id) to(it) else it }
    }
}

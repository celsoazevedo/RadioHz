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

    /** Each save's time: a millisecond after the one before. */
    private var saves = 0L

    override val alarms: Flow<List<StationAlarm>> =
        combine(current, stored.stored) { alarms, stations ->
            alarms
                .sortedBy { it.hour * 60 + it.minute }
                .mapNotNull { alarm ->
                    stations.find { it.id == alarm.stationId }?.let { StationAlarm(alarm, it) }
                }
        }

    override suspend fun alarm(id: Long) = alarms.first().find { it.alarm.id == id }

    override suspend fun savedLast() = current.value.maxByOrNull { it.savedAt ?: Instant.EPOCH }

    override suspend fun save(alarm: Alarm): Long {
        stored.copyIcecastEntry(alarm.stationId)
        val new = alarm.id == Alarm.NEW
        val id = if (new) (current.value.maxOfOrNull { it.id } ?: 0) + 1 else alarm.id
        val saved = alarm.copy(id = id, snoozedUntil = null, snoozes = 0, savedAt = saved())
        current.update { all ->
            if (new) all + saved else all.map { if (it.id == id) saved else it }
        }
        return id
    }

    override suspend fun setTime(id: Long, hour: Int, minute: Int): Alarm? {
        val stored = alarm(id)?.alarm ?: return null
        save(stored.copy(hour = hour, minute = minute, on = true))
        return alarm(id)?.alarm
    }

    override suspend fun change(id: Long, change: (Alarm) -> Alarm) {
        replace(id, change)
        current.value.find { it.id == id }?.let { stored.copyIcecastEntry(it.stationId) }
    }

    override suspend fun setOn(ids: List<Long>, on: Boolean) {
        val now = saved()
        ids.forEach { id ->
            replace(id) {
                it.copy(
                    on = on,
                    snoozedUntil = null,
                    snoozes = 0,
                    savedAt = if (on) now else it.savedAt,
                )
            }
        }
    }

    override suspend fun delete(ids: List<Long>): List<StationAlarm> =
        alarms
            .first()
            .filter { it.alarm.id in ids }
            .also { current.update { all -> all.filter { it.id !in ids } } }

    override suspend fun restore(deleted: List<StationAlarm>) = current.update { all ->
        (all + deleted.map { it.alarm }).sortedBy { it.id }
    }

    override suspend fun snoozed(alarm: Alarm, until: Instant) =
        changeAsRung(alarm) { it.copy(snoozedUntil = until, snoozes = it.snoozes + 1) }

    override suspend fun rang(alarm: Alarm) =
        changeAsRung(alarm) {
            it.copy(on = it.days.isNotEmpty(), snoozedUntil = null, snoozes = 0)
        }

    /** Changes [alarm], unless it is off or was saved since; says whether it did. */
    private fun changeAsRung(alarm: Alarm, to: (Alarm) -> Alarm): Boolean {
        val stands =
            current.value.any {
                it.id == alarm.id && it.on && it.savedAt == alarm.savedAt
            }
        if (stands) replace(alarm.id, to)
        return stands
    }

    private fun saved() = Instant.ofEpochMilli(++saves)

    private fun replace(id: Long, to: (Alarm) -> Alarm) = current.update { all ->
        all.map { if (it.id == id) to(it) else it }
    }
}

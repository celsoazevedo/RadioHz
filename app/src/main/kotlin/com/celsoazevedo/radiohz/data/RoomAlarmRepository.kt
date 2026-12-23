package com.celsoazevedo.radiohz.data

import androidx.room.withTransaction
import com.celsoazevedo.radiohz.data.db.AlarmEntity
import com.celsoazevedo.radiohz.data.db.AlarmRow
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.db.StationEntity
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.data.model.StationAlarm
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * The user's alarms, in the database. A station an alarm no longer names is deleted when nothing
 * else needs it, but for [stationInUse], the station the player has loaded (docs/data.md, the
 * station copy).
 */
internal class RoomAlarmRepository(
    private val database: RadioHzDatabase,
    private val stationInUse: () -> String? = { null },
    private val now: () -> Instant,
) : AlarmRepository {
    private val dao = database.alarmDao()

    /**
     * What the alarms deleted in this process had besides what [delete] returns, by their IDs: the
     * station's row as its source has it, which Undo must write back without the user's edit
     * ([restore]).
     */
    private val deleted = ConcurrentHashMap<Long, Deleted>()

    private class Deleted(val station: StationEntity?)

    /** Read again at every change of a station, so that only a change of an alarm goes on. */
    override val alarms: Flow<List<StationAlarm>> =
        dao.alarms().distinctUntilChanged().map { rows -> rows.map(AlarmRow::toModel) }

    override suspend fun alarm(id: Long): StationAlarm? = dao.alarm(id)?.toModel()

    override suspend fun savedLast(): Alarm? = dao.savedLast()?.toModel()

    override suspend fun save(alarm: Alarm): Long =
        write(alarm.copy(snoozedUntil = null, snoozes = 0).toEntity(now()))

    override suspend fun setTime(id: Long, hour: Int, minute: Int): Alarm? =
        database.withTransaction {
            val stored = dao.alarm(id)?.alarm?.toModel() ?: return@withTransaction null
            save(stored.copy(hour = hour, minute = minute, on = true))
            dao.alarm(id)?.alarm?.toModel()
        }

    override suspend fun change(id: Long, change: (Alarm) -> Alarm) = database.withTransaction {
        val stored = dao.alarm(id)?.alarm ?: return@withTransaction
        write(change(stored.toModel()).toEntity(stored.savedAt))
        Unit
    }

    /** Writes [alarm], new or in place of the one with its ID, and returns its ID. */
    private suspend fun write(alarm: AlarmEntity): Long = database.withTransaction {
        val stations = database.stationDao()
        stations.copyIcecastEntry(alarm.stationId)
        val before = dao.alarm(alarm.id)?.alarm?.stationId
        val row = dao.upsert(alarm)
        if (before != null && before != alarm.stationId) {
            stations.deleteIfUnused(before, spare = stationInUse())
        }
        if (row == REPLACED) alarm.id else row
    }

    override suspend fun setOn(id: Long, on: Boolean) = dao.setOn(id, on, now())

    override suspend fun delete(id: Long): StationAlarm? = database.withTransaction {
        val row = dao.alarm(id) ?: return@withTransaction null
        val stations = database.stationDao()
        val stationId = row.alarm.stationId
        deleted[id] = Deleted(stations.stationEntity(stationId))
        dao.delete(id)
        stations.deleteIfUnused(stationId, spare = stationInUse())
        row.toModel()
    }

    override suspend fun restore(alarm: StationAlarm) = database.withTransaction {
        val before = deleted.remove(alarm.alarm.id)
        // The station's row went with the alarm if nothing else needed it, or has since: it goes
        // back as its source had it.
        database.stationDao().insertIfAbsent(before?.station ?: alarm.station.toEntity())
        dao.insertIfAbsent(alarm.alarm.toEntity(alarm.alarm.savedAt ?: now()))
    }

    override suspend fun snoozed(alarm: Alarm, until: Instant): Boolean =
        alarm.savedAt?.let { dao.setSnoozed(alarm.id, it, until) } == 1

    override suspend fun rang(alarm: Alarm): Boolean =
        alarm.savedAt?.let { dao.setRung(alarm.id, it) } == 1

    private companion object {
        /** What an upsert gives when it replaced a row. */
        const val REPLACED = -1L
    }
}

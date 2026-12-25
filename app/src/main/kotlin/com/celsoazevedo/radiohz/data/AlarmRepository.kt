package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.data.model.StationAlarm
import java.time.Instant
import kotlinx.coroutines.flow.Flow

/**
 * The user's alarms (docs/features/alarms.md), kept until the user deletes them. An alarm's station
 * is never deleted for being unused; a station the user added takes its alarms with it when the
 * user deletes it.
 */
interface AlarmRepository {
    /** Every alarm with its station, by time of day, then in the order they were added. */
    val alarms: Flow<List<StationAlarm>>

    /** The alarm with [id], or null once it has gone. */
    suspend fun alarm(id: Long): StationAlarm?

    /**
     * The alarm saved, given a new time or turned on last, whose time, days and station a new one
     * starts with, or null when there is none.
     */
    suspend fun savedLast(): Alarm?

    /**
     * Adds [alarm] when its ID is [Alarm.NEW], and replaces the one with its ID otherwise, and
     * returns its ID. Any snooze ends. An entry of the Icecast directory is first copied into the
     * stations, as a favourite's is.
     */
    suspend fun save(alarm: Alarm): Long

    /**
     * Has the alarm with [id] ring at [hour]:[minute], which turns it on and ends any snooze, as
     * saving it does ([Alarm.savedAt]). Returns it, or null when there is none.
     */
    suspend fun setTime(id: Long, hour: Int, minute: Int): Alarm?

    /**
     * Gives the alarm with [id] the choices [change] makes of those stored, in one transaction, so
     * that no change made at the same time is lost. It stays on, off, snoozed or ringing as it is,
     * and is not counted as saved: what [snoozed] and [rang] tell of it still holds. A station from
     * the Icecast directory is first copied, as by [save]. Does nothing when there is none.
     */
    suspend fun change(id: Long, change: (Alarm) -> Alarm)

    /**
     * Turns the alarms with [ids] on or off together, which ends any snooze. Turning one on counts
     * as saving it ([Alarm.savedAt]).
     */
    suspend fun setOn(ids: List<Long>, on: Boolean)

    /** Deletes the alarms with [ids] together, and returns those there were for Undo. */
    suspend fun delete(ids: List<Long>): List<StationAlarm>

    /**
     * Puts [deleted] back together as they were, each with its station's row if that went (Undo).
     */
    suspend fun restore(deleted: List<StationAlarm>)

    /**
     * [alarm], as it rang, was snoozed and rings again at [until]. An alarm turned off, deleted,
     * saved or turned on since it rang ([Alarm.savedAt]) is left as the user has it. Returns
     * whether it was changed.
     */
    suspend fun snoozed(alarm: Alarm, until: Instant): Boolean

    /**
     * [alarm], as it rang, is over, or was missed: its snooze and the count of them end, and an
     * alarm for once is turned off. One turned off, deleted, saved or turned on since it rang is
     * left as the user has it. Returns whether it was changed.
     */
    suspend fun rang(alarm: Alarm): Boolean
}

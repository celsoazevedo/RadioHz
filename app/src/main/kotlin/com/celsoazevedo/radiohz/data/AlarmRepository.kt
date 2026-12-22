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
     * The alarm saved or turned on last, whose choices a new one starts with, or null when there is
     * none.
     */
    suspend fun savedLast(): Alarm?

    /**
     * Adds [alarm] when its ID is [Alarm.NEW], and replaces the one with its ID otherwise, and
     * returns its ID. Any snooze ends. An entry of the Icecast directory is first copied into the
     * stations, as a favourite's is.
     */
    suspend fun save(alarm: Alarm): Long

    /**
     * Turns the alarm with [id] on or off, which ends any snooze. Turning it on counts as saving it
     * ([Alarm.savedAt]).
     */
    suspend fun setOn(id: Long, on: Boolean)

    /** Deletes the alarm with [id] and returns it for Undo; null if there is none. */
    suspend fun delete(id: Long): StationAlarm?

    /** Puts a deleted alarm back as it was, with its station's row if that went (Undo). */
    suspend fun restore(alarm: StationAlarm)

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

package com.celsoazevedo.radiohz.data.model

import java.time.DayOfWeek
import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/**
 * An alarm (docs/features/alarms.md): while [on], the station with [stationId] plays at
 * [hour]:[minute], in the phone's time zone, on each of [days], or once, at the next time it comes,
 * when [days] is empty. Add alarm keeps one as JSON in its saved state, without its snooze, which
 * saving it ends.
 */
@Serializable
data class Alarm(
    /** The alarm's key; [NEW] until it is saved. */
    val id: Long = NEW,
    val stationId: String,
    val hour: Int,
    val minute: Int,
    val days: Set<DayOfWeek> = emptySet(),
    val on: Boolean = true,
    /** How long the volume takes to rise, one of [RISES]; 0 when it does not. */
    val riseSeconds: Int = 60,
    /** How long a snooze lasts, one of [SNOOZES]. */
    val snoozeMinutes: Int = 10,
    /**
     * How often it can be snoozed each time it rings, one of [SNOOZE_LIMITS]; null for no limit.
     */
    val snoozeLimit: Int? = null,
    /** How long it plays untouched, one of [LENGTHS]; null until the user stops it. */
    val playMinutes: Int? = 30,
    val vibrate: Boolean = false,
    /** When it rings again, while it is snoozed. */
    @Transient val snoozedUntil: Instant? = null,
    /** How often it has been snoozed since it last rang at its own time. */
    val snoozes: Int = 0,
    /** When the user last saved it or turned it on; null until it is saved. */
    @Transient val savedAt: Instant? = null,
) {
    /** Whether Snooze is offered while it rings. */
    val canSnooze: Boolean
        get() = snoozeLimit == null || snoozes < snoozeLimit

    companion object {
        const val NEW = 0L

        /** The choices of Volume rises, in seconds; 0 is Off. */
        val RISES: List<Int> = listOf(0, 30, 60, 300)

        /** The choices of Snooze, in minutes. */
        val SNOOZES: List<Int> = listOf(5, 10, 15, 20, 30)

        /** The choices of Snooze at most; null is No limit. */
        val SNOOZE_LIMITS: List<Int?> = listOf(1, 3, 5, null)

        /** The choices of Play for, in minutes; null is Until I stop it. */
        val LENGTHS: List<Int?> = listOf(15, 30, 60, 120, null)
    }
}

/** An alarm with its station, as a screen shows it. */
data class StationAlarm(val alarm: Alarm, val station: Station)

package com.celsoazevedo.radiohz.data.model

import java.time.DayOfWeek
import java.time.Instant

/**
 * An alarm (docs/features/alarms.md): while [on], the station with [stationId] plays at
 * [hour]:[minute], in the phone's time zone, on each of [days], or once, at the next time it comes,
 * when [days] is empty.
 */
data class Alarm(
    /** The alarm's key; [NEW] until it is saved. */
    val id: Long = NEW,
    val stationId: String,
    val hour: Int,
    val minute: Int,
    val days: Set<DayOfWeek> = emptySet(),
    val on: Boolean = true,
    /** How long the volume takes to rise, one of [RISES]; 0 when it does not. */
    val riseSeconds: Int = AT_FIRST.riseSeconds,
    /** How long a snooze lasts, one of [SNOOZES]. */
    val snoozeMinutes: Int = AT_FIRST.snoozeMinutes,
    /**
     * How often it can be snoozed each time it rings, one of [SNOOZE_LIMITS]; null for no limit.
     */
    val snoozeLimit: Int? = AT_FIRST.snoozeLimit,
    /** How long it plays untouched, one of [LENGTHS]; null until the user stops it. */
    val playMinutes: Int? = AT_FIRST.playMinutes,
    val vibrate: Boolean = AT_FIRST.vibrate,
    /** When it rings again, while it is snoozed. */
    val snoozedUntil: Instant? = null,
    /** How often it has been snoozed since it last rang at its own time. */
    val snoozes: Int = 0,
    /**
     * When the user last saved it, gave it a new time or turned it on; null until it is saved. A
     * change of any other choice leaves it.
     */
    val savedAt: Instant? = null,
) {
    /** Whether Snooze is offered while it rings. */
    val canSnooze: Boolean
        get() = snoozeLimit == null || snoozes < snoozeLimit

    /** How it rings, apart from when and with which station. */
    val choices: AlarmChoices
        get() = AlarmChoices(snoozeMinutes, snoozeLimit, riseSeconds, playMinutes, vibrate)

    /** This alarm, ringing as [choices] say. */
    fun with(choices: AlarmChoices): Alarm =
        copy(
            riseSeconds = choices.riseSeconds,
            snoozeMinutes = choices.snoozeMinutes,
            snoozeLimit = choices.snoozeLimit,
            playMinutes = choices.playMinutes,
            vibrate = choices.vibrate,
        )

    companion object {
        private val AT_FIRST = AlarmChoices()

        const val NEW = 0L

        /** The choices of Volume rises, in seconds; 0 is Off. */
        val RISES: List<Int> = listOf(0, 30, 60, 300)

        /** The choices of Snooze, in minutes. */
        val SNOOZES: List<Int> = listOf(5, 10, 15, 20, 30)

        /** The choices of Snooze limit; null is No limit. */
        val SNOOZE_LIMITS: List<Int?> = listOf(1, 3, 5, null)

        /** The choices of Play for, in minutes; null is Until stopped. */
        val LENGTHS: List<Int?> = listOf(15, 30, 60, 120, null)
    }
}

/**
 * How an alarm rings, each as in [Alarm]. With the defaults here a new alarm starts, until the user
 * chooses others (docs/settings.md, alarm defaults).
 */
data class AlarmChoices(
    val snoozeMinutes: Int = 5,
    val snoozeLimit: Int? = null,
    val riseSeconds: Int = 30,
    val playMinutes: Int? = 30,
    val vibrate: Boolean = false,
)

/** An alarm with its station, as a screen shows it. */
data class StationAlarm(val alarm: Alarm, val station: Station)

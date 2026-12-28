package com.celsoazevedo.radiohz.playback

import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.data.model.Station
import java.time.Instant
import kotlinx.coroutines.flow.StateFlow

/**
 * What the screens use of the alarms' ringing (docs/features/alarms.md, docs/playback.md). Its
 * commands are called on the main thread and return at once; with nothing ringing they do nothing.
 */
interface AlarmControls {
    /**
     * The alarm ringing now, or null. It is set before anything sends [ACTION_SHOW_RINGING], and
     * goes straight from one alarm to another that takes over from it, never through null: so null
     * means that the ringing is over.
     */
    val ringing: StateFlow<RingingAlarm?>

    /**
     * Silences the alarm and rings it again after its snooze, while [RingingAlarm.canSnooze]; an
     * alarm changed as it rang it ends, as [stop] does.
     */
    fun snooze()

    /** Ends the alarm and stops the station. */
    fun stop()

    /**
     * Ends the alarm, while [RingingAlarm.canKeep]; the station goes on as ordinary playback, at
     * the media volume. Pressed as the station fails, it does nothing: the alarm rings on.
     */
    fun keepListening()

    /**
     * Rings [alarm] in a minute, by the way every alarm takes, and changes nothing stored. A second
     * call replaces the first.
     */
    fun tryIt(alarm: Alarm)

    /** What stands in the way of alarms on this phone now, read anew at each call. */
    fun obstacles(): Set<AlarmObstacle>
}

/** An alarm as it rings. */
data class RingingAlarm(
    val alarm: Alarm,
    /** The station, or null for the moment until its row is read, and when it cannot be. */
    val station: Station?,
    /**
     * Whether the phone's alarm sound plays in the station's place; null until one of them sounds.
     */
    val phoneSound: Boolean? = null,
    /** Whether it rings for Try it. */
    val trial: Boolean = false,
    /**
     * Whether the user set the alarm anew, by a new time or turning it on, or deleted it since it
     * rang: the one among the user's alarms, if any, is no longer the one that rings.
     */
    val changed: Boolean = false,
    /** Whether the user turned the alarm off since it rang, which leaves it the one that rings. */
    val turnedOff: Boolean = false,
    /** When it began to ring, and its volume to rise. */
    val since: Instant = Instant.EPOCH,
) {
    /**
     * Whether Snooze is offered: until the alarm's limit is reached. Not for Try it nor for an
     * alarm changed or turned off meanwhile, whose snooze would show nowhere and could not be
     * turned off.
     */
    val canSnooze: Boolean
        get() = alarm.canSnooze && !trial && !changed && !turnedOff

    /**
     * Whether Keep listening, which leaves the station playing, is offered: while that plays. Not
     * before its first sound, as it may never come, and the alarm would be over.
     */
    val canKeep: Boolean
        get() = station != null && phoneSound == false
}

/** What can stand in the way of an alarm, the ones that stop it from ringing first. */
enum class AlarmObstacle {
    /** Android's Alarms & reminders permission is missing: no alarm rings. */
    NotAllowed,

    /** Do Not Disturb silences alarms now. */
    DoNotDisturb,

    /** The phone's alarm volume is too low to wake anyone. */
    LowVolume,

    /** No notifications: no full-screen alarm and no Missed alarm. */
    NoNotifications,

    /** Android does not let the alarm show over the lock screen. */
    NoFullScreen,
}

/** Opens the page of alarms, in the app's screens: the phone's own next alarm sends it. */
const val ACTION_SHOW_ALARMS = "com.celsoazevedo.radiohz.SHOW_ALARMS"

/** Opens Now playing, in the app's screens: a ringing alarm's Keep listening sends it. */
const val ACTION_SHOW_NOW_PLAYING = "com.celsoazevedo.radiohz.SHOW_NOW_PLAYING"

/** Opens the ringing alarm over the lock screen: its full-screen notification sends it. */
const val ACTION_SHOW_RINGING = "com.celsoazevedo.radiohz.SHOW_RINGING"

/**
 * Keep listening in the alarm's notification. It goes to the ringing alarm's activity, as Android
 * lets no receiver open the app, and as no other app can reach that one.
 */
const val ACTION_KEEP_LISTENING = "com.celsoazevedo.radiohz.KEEP_LISTENING"

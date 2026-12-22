package com.celsoazevedo.radiohz.playback

import android.content.Context
import android.content.Intent
import com.celsoazevedo.radiohz.data.model.Alarm
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** An alarm the app could not ring at its time still rings within this long of it. */
internal val STILL_RINGS: Duration = Duration.ofMinutes(15)

/** While an alarm rings, its guard is set this far ahead. */
internal val GUARD_AHEAD: Duration = Duration.ofMinutes(3)

/**
 * When the alarms ring, worked out from the user's alarms and kept apart from them
 * (docs/playback.md, alarms): so that an alarm whose time passed while the phone was off is known
 * as such, one that was ringing as the app ended rings again, and what the alarms' table could not
 * be told yet is not lost. Its alarms carry no station ([Alarm.stationId] is empty). Each function
 * gives the plan as it is after what its name says; none of them sets or stores anything.
 */
internal data class AlarmPlan(
    /** The alarms that are on, each with the time it rings next, which has passed if it is due. */
    val times: List<Planned> = emptyList(),
    /** What became of alarms that their table has not been told yet, in order. */
    val untold: List<Untold> = emptyList(),
    /** The alarm ringing now, or that rang as the app ended. */
    val guard: Guard? = null,
    /** The time zone [times] were worked out in. */
    val zone: ZoneId? = null,
) {
    /**
     * With [alarms], all the user's. An alarm whose times are as before keeps its next time, so
     * that one that has passed is not skipped; it is worked out again when the time zone or, with
     * [clockSet], the clock changed. An alarm that has gone, or was changed, keeps no guard.
     */
    fun with(alarms: List<Alarm>, now: Instant, zone: ZoneId, clockSet: Boolean = false) =
        copy(
            times =
                alarms
                    .map(::told)
                    .filter { it.on }
                    .map { alarm ->
                        val before = times.find { it.alarm.id == alarm.id }
                        val stands =
                            before != null &&
                                before.alarm.ringsWhen(alarm) &&
                                (before.at <= now || zone == this.zone && !clockSet)
                        Planned(alarm, if (stands) before.at else alarm.nextRing(now, zone))
                    },
            guard =
                guard?.takeIf { rang ->
                    alarms.any { it.id == rang.alarm.id && it.on && it.isAs(rang.alarm) }
                },
            zone = zone,
        )

    /** The alarms whose time passed too long before [now] to ring now: missed. */
    fun missed(now: Instant): List<Planned> = times.filter { it.at + STILL_RINGS < now }

    /**
     * The alarm that is due at [now], and the plan as it rings; null when none is. Of those due,
     * the latest rings, and of those of one minute the one added first; the others count as rung,
     * as do an alarm that is snoozed and the one that was ringing. [fired] is the ring Android
     * delivers: it stands in for a time the plan could not be brought to, as on a full disk.
     */
    fun ring(now: Instant, zone: ZoneId, fired: Fired? = null): Pair<AlarmPlan, Alarm>? {
        val times = times.map {
            if (it.alarm.id == fired?.id && it.at < fired.at) it.copy(at = fired.at) else it
        }
        val due = times.filter { it.at <= now && it.at + STILL_RINGS >= now }
        val rings =
            due.minWithOrNull(
                compareByDescending<Planned> { it.at.truncatedTo(ChronoUnit.MINUTES) }
                    .thenBy { it.alarm.id },
            ) ?: return null
        val alarm = rings.alarm
        val over = times.filter { it in due || it.alarm.snoozedUntil?.isAfter(now) == true } - rings
        return copy(
                times =
                    times.map { if (it == rings) it.copy(at = alarm.nextRing(now, zone)) else it },
                guard = Guard(alarm, at = now + GUARD_AHEAD, rangAt = now),
            )
            .over(
                (over.map { it.alarm } + listOfNotNull(guard?.alarm)).filter { it.id != alarm.id },
                now,
                zone,
            ) to alarm
    }

    /** [alarms] have rung and are over, or were missed. */
    fun over(alarms: List<Alarm>, now: Instant, zone: ZoneId): AlarmPlan =
        alarms.distinctBy { it.id }.fold(this) { plan, it -> plan.after(Untold(it), now, zone) }

    /** [alarm] was snoozed until [until]. */
    fun snoozed(alarm: Alarm, until: Instant, now: Instant, zone: ZoneId): AlarmPlan =
        after(Untold(alarm, until), now, zone)

    /**
     * An alarm the user turned off, deleted or changed while it rang stays as they left it: its
     * ringing ends and nothing more comes of it.
     */
    private fun after(change: Untold, now: Instant, zone: ZoneId): AlarmPlan {
        val id = change.alarm.id
        val ended = copy(guard = guard?.takeIf { it.alarm.id != id })
        val alarm = times.find { it.alarm.id == id }?.alarm?.takeIf { it.isAs(change.alarm) }
        if (alarm == null) return ended
        val changed = change.of(alarm).takeIf { it.on }
        return ended.copy(
            times =
                times.filter { it.alarm.id != id } +
                    listOfNotNull(changed?.let { Planned(it, it.nextRing(now, zone)) }),
            untold = untold + change.copy(alarm = change.alarm.copy(stationId = "")),
        )
    }

    /** [alarm] as its table has it once told what it has not been yet. */
    private fun told(alarm: Alarm): Alarm =
        untold
            .filter { it.alarm.id == alarm.id && it.alarm.isAs(alarm) }
            .fold(alarm) { it, change -> change.of(it) }
            .copy(stationId = "")
}

/** An alarm and when it rings next. */
internal data class Planned(val alarm: Alarm, val at: Instant)

/** [alarm], as it rang, was snoozed until [snoozedUntil], or, for null, is over. */
internal data class Untold(val alarm: Alarm, val snoozedUntil: Instant? = null) {
    /** [stored], the same alarm, after this, as `AlarmRepository.snoozed` and `rang` change it. */
    fun of(stored: Alarm): Alarm =
        stored.copy(
            on = snoozedUntil != null || stored.on && stored.days.isNotEmpty(),
            snoozedUntil = snoozedUntil,
            snoozes = if (snoozedUntil == null) 0 else alarm.snoozes + 1,
        )
}

/**
 * A second alarm behind the one ringing since [rangAt]: moved ahead of the clock for as long as it
 * rings, it comes only when the app ended meanwhile, and rings it again. [heard] says whether
 * anything sounded.
 */
internal data class Guard(
    val alarm: Alarm,
    val at: Instant,
    val rangAt: Instant,
    val heard: Boolean = false,
) {
    /** When the alarm stops by itself, however often it rings again; null until stopped. */
    val until: Instant?
        get() = alarm.playMinutes?.let { rangAt + Duration.ofMinutes(it.toLong()) }

    /** Whether it is too late to ring again. */
    fun isOver(now: Instant): Boolean = at + STILL_RINGS < now || until?.let { it <= now } == true
}

/** The ring of the alarm with [id] that Android was to deliver at [at]. */
internal data class Fired(val id: Long, val at: Instant)

/**
 * Whether the user has neither saved nor turned on this alarm since it was [other]. Its choices do
 * not say: an alarm for once saved again as it rings, with nothing changed, is to ring tomorrow.
 */
internal fun Alarm.isAs(other: Alarm) = savedAt == other.savedAt

/** Whether this and [other] ring at the same times. */
private fun Alarm.ringsWhen(other: Alarm) =
    hour == other.hour &&
        minute == other.minute &&
        days == other.days &&
        snoozedUntil == other.snoozedUntil

/**
 * The plan in a file of its own in the app's private storage: the alarms' times and choices, never
 * a station. Read and written on the main thread, as the ringing must not wait for a turn: it is
 * small, and Android keeps it in memory once read. A file that cannot be read is an empty plan.
 */
internal class AlarmStore(context: Context) {
    private val file =
        context
            .createDeviceProtectedStorageContext()
            .getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun read(): AlarmPlan = file.getString(PLAN, null)?.let(::decoded)?.plan() ?: AlarmPlan()

    /** Keeps [plan], on the disk before it returns, so that an app that ends loses nothing. */
    fun write(plan: AlarmPlan) {
        file.edit().putString(PLAN, JSON.encodeToString(StoredPlan(plan))).commit()
    }

    private fun decoded(text: String): StoredPlan? =
        try {
            JSON.decodeFromString<StoredPlan>(text)
        } catch (_: SerializationException) {
            null
        }

    companion object {
        const val FILE = "alarm_times"
        private const val PLAN = "plan"
    }
}

private val JSON = Json { ignoreUnknownKeys = true }

@Serializable
private data class StoredPlan(
    val times: List<StoredTime> = emptyList(),
    val untold: List<StoredChange> = emptyList(),
    val guard: StoredGuard? = null,
    val zone: String? = null,
) {
    constructor(
        plan: AlarmPlan,
    ) : this(
        plan.times.map { StoredTime(StoredAlarm(it.alarm), it.at.toEpochMilli()) },
        plan.untold.map { StoredChange(StoredAlarm(it.alarm), it.snoozedUntil?.toEpochMilli()) },
        plan.guard?.let {
            StoredGuard(
                StoredAlarm(it.alarm),
                it.at.toEpochMilli(),
                it.rangAt.toEpochMilli(),
                it.heard,
            )
        },
        plan.zone?.id,
    )

    fun plan() =
        AlarmPlan(
            times.map { Planned(it.alarm.alarm(), Instant.ofEpochMilli(it.at)) },
            untold.map { Untold(it.alarm.alarm(), it.snoozedUntil?.let(Instant::ofEpochMilli)) },
            guard?.let {
                Guard(
                    it.alarm.alarm(),
                    Instant.ofEpochMilli(it.at),
                    Instant.ofEpochMilli(it.rangAt),
                    it.heard,
                )
            },
            // A zone a newer Android no longer knows: the times are worked out again.
            zone?.takeIf { it in ZoneId.getAvailableZoneIds() }?.let(ZoneId::of),
        )
}

@Serializable private data class StoredTime(val alarm: StoredAlarm, val at: Long)

@Serializable
private data class StoredChange(
    val alarm: StoredAlarm,
    @SerialName("snoozed_until") val snoozedUntil: Long? = null,
)

@Serializable
private data class StoredGuard(
    val alarm: StoredAlarm,
    val at: Long,
    @SerialName("rang_at") val rangAt: Long,
    val heard: Boolean = false,
)

/** An alarm without its station; its days as Monday 1 to Sunday 7. */
@Serializable
private data class StoredAlarm(
    val id: Long,
    val hour: Int,
    val minute: Int,
    val days: List<Int>,
    val rise: Int,
    val snooze: Int,
    val limit: Int?,
    val play: Int?,
    val vibrate: Boolean,
    @SerialName("snoozed_until") val snoozedUntil: Long?,
    val snoozes: Int,
    @SerialName("saved_at") val savedAt: Long?,
) {
    constructor(
        alarm: Alarm,
    ) : this(
        alarm.id,
        alarm.hour,
        alarm.minute,
        alarm.days.map { it.value },
        alarm.riseSeconds,
        alarm.snoozeMinutes,
        alarm.snoozeLimit,
        alarm.playMinutes,
        alarm.vibrate,
        alarm.snoozedUntil?.toEpochMilli(),
        alarm.snoozes,
        alarm.savedAt?.toEpochMilli(),
    )

    fun alarm(stationId: String = "") =
        Alarm(
            id = id,
            stationId = stationId,
            hour = hour,
            minute = minute,
            days = days.map(DayOfWeek::of).toSet(),
            on = true,
            riseSeconds = rise,
            snoozeMinutes = snooze,
            snoozeLimit = limit,
            playMinutes = play,
            vibrate = vibrate,
            snoozedUntil = snoozedUntil?.let(Instant::ofEpochMilli),
            snoozes = snoozes,
            savedAt = savedAt?.let(Instant::ofEpochMilli),
        )
}

private const val EXTRA_ID = "id"
private const val EXTRA_AT = "at"
private const val EXTRA_ALARM = "alarm"
private const val EXTRA_STATION = "station"

/** Has the ring's intent say which alarm it is for and when it was to come. */
internal fun Intent.putRing(planned: Planned): Intent =
    putExtra(EXTRA_ID, planned.alarm.id).putExtra(EXTRA_AT, planned.at.toEpochMilli())

/** What [putRing] put, or null. */
internal fun Intent.fired(): Fired? =
    if (hasExtra(EXTRA_ID)) {
        Fired(getLongExtra(EXTRA_ID, 0), Instant.ofEpochMilli(getLongExtra(EXTRA_AT, 0)))
    } else {
        null
    }

/** Has Try it's intent carry [alarm], which need not be saved. */
internal fun Intent.putTrial(alarm: Alarm): Intent =
    putExtra(EXTRA_ALARM, JSON.encodeToString(StoredAlarm(alarm)))
        .putExtra(EXTRA_STATION, alarm.stationId)

/** What [putTrial] put, or null. */
internal fun Intent.trial(): Alarm? =
    getStringExtra(EXTRA_ALARM)?.let {
        JSON.decodeFromString<StoredAlarm>(it).alarm(getStringExtra(EXTRA_STATION).orEmpty())
    }

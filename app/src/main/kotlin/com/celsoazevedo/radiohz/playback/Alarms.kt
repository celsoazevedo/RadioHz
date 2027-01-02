package com.celsoazevedo.radiohz.playback

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.celsoazevedo.radiohz.data.AlarmRepository
import com.celsoazevedo.radiohz.data.DebugLog
import com.celsoazevedo.radiohz.data.StationRepository
import com.celsoazevedo.radiohz.data.isStorageFailure
import com.celsoazevedo.radiohz.data.logStorageFailure
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.StationAlarm
import com.celsoazevedo.radiohz.data.readAgainAfterStorageFailures
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** Try it rings this long after it is pressed. */
internal val TRY_AFTER: Duration = Duration.ofMinutes(1)

/** An alarm whose row is not read this soon rings with the phone's alarm sound. */
internal const val ROW_READ_WITHIN_MS = 5_000L

/** How often a ringing alarm moves its guard and its wake lock on. */
internal const val STILL_RINGING_MS = 60_000L

/** The longest the alarm's wake lock is held without being taken again. */
internal const val RING_WAKE_LOCK_MS = 3 * STILL_RINGING_MS

/**
 * When Android refuses the alarm its foreground service, it is started again this much later: just
 * after the phone started, the leave Android then gives apps, which is not enough for it, hides the
 * alarm's own for 20 seconds.
 */
internal val SHOW_AGAIN: Duration = Duration.ofSeconds(21)

/** The longest a broadcast's work is waited for, within the 10 seconds Android gives it. */
private const val BROADCAST_MS = 8_000L

/** What the alarms use of the rest of the app, each read on the main thread. */
internal class AlarmSources(
    val alarms: AlarmRepository,
    /** Whether alarms are on in Settings. */
    val on: Flow<Boolean>,
    val stations: StationRepository,
    val player: () -> ExoRadioPlayer,
    /** The player if anything has used it yet. */
    val playerIfBuilt: () -> ExoRadioPlayer?,
    val scope: CoroutineScope,
)

/**
 * The user's alarms, from their times to their end (docs/playback.md, alarms): keeps the plan of
 * when they ring ([AlarmPlan]) in step with their table and Android's alarms in step with the plan,
 * rings the one that is due ([AlarmRinger]) with a foreground service of its own ([AlarmService]),
 * and carries out Snooze, Stop and Keep listening. What it decides is on the disk before it acts,
 * so that a ring survives the app. Everything runs on the main thread.
 *
 * It lives as long as the process, which may start before the phone's first unlock since a restart:
 * the app's data cannot be read then, so there are no [AlarmSources] until [connect]. Until it is
 * called the alarms go by the plan alone, which carries no station, and ring with the phone's
 * sound.
 */
@OptIn(UnstableApi::class)
internal class Alarms(
    private val context: Context,
    resetReceiver: ComponentName,
    private val now: () -> Instant = Instant::now,
) : AlarmControls {
    private class Ring(
        val alarm: Alarm,
        val since: Instant,
        /** For Try it: nothing is kept of it. */
        val trial: Boolean = false,
        /** Rung by the guard: with the phone's sound alone, in case the station ended the app. */
        val again: Boolean = false,
        /** Whether it took over from another that rang. */
        val takesOver: Boolean = false,
    ) {
        /** Whether the player plays its station. */
        var station = false
        var job: Job? = null
    }

    private val mutableRinging = MutableStateFlow<RingingAlarm?>(null)
    override val ringing: StateFlow<RingingAlarm?> = mutableRinging.asStateFlow()

    /** The rest of the app; null before the first unlock. */
    private var sources: AlarmSources? = null

    private val store = AlarmStore(context)
    private val scheduler = AlarmScheduler(context, resetReceiver)
    private val notifications = AlarmNotifications(context)
    private val handler = Handler(Looper.getMainLooper())
    private val telling = Mutex()
    private val wakeLock =
        context
            .getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, RING_WAKE_LOCK_TAG)
            .apply { setReferenceCounted(false) }

    /** The alarm ringing. */
    private var ring: Ring? = null

    /** Whether the snoozes the table counts were checked in this process ([forgetSnoozes]). */
    private var snoozesChecked = false

    /** The alarms, by ID, whose table counts snoozes of another phone until it is told. */
    private val snoozedElsewhere = mutableSetOf<Long>()

    /** The foreground service while it runs. */
    private var service: AlarmService? = null

    private val ringer =
        AlarmRinger(
            context,
            object : AlarmRinger.Listener {
                override fun onSound(phone: Boolean) = sounds(phone)

                override fun onAnswered() = end("answered in the player", stopPlayer = false)
            },
        )

    private val stillRinging = Runnable { keepRinging() }
    private val untouched = Runnable { end("stopped: Play for is over") }

    /**
     * Follows the alarms' table and the switch in Settings, at each start of the process and each
     * change of an alarm, now that the app's data can be read. An alarm ringing since before then
     * rings on. Once they are switched off none is set.
     */
    fun connect(sources: AlarmSources) {
        this.sources = sources
        sources.scope.launch {
            sources.toRing().readAgainAfterStorageFailures().collect { alarms ->
                if (alarms == null) endAll()
                follow(alarms.orEmpty())
            }
        }
        ring?.let { it.job = sources.scope.launch { endOncePlayed(sources) } }
    }

    /**
     * Works out again when the alarms ring, and says which were missed: after the phone started,
     * its clock ([clockSet]) or time zone changed, the app was updated, or Android let the app set
     * alarms. Then calls [done]. Alarms that cannot be read in time are taken from the plan.
     */
    fun check(clockSet: Boolean = false, done: () -> Unit = {}) {
        val sources = sources
        if (sources == null) {
            follow(null, clockSet)
            return done()
        }
        sources.scope.launch {
            try {
                follow(withTimeoutOrNull(BROADCAST_MS) { alarmsOf(sources) }, clockSet)
            } finally {
                done()
            }
        }
    }

    /**
     * Alarms were switched off: what rings or is snoozed ends as Stop ends it, so that an alarm for
     * once that has rung does not ring again when they are on, and Try it does not come.
     */
    private fun endAll() {
        scheduler.cancelTrial()
        end("stopped: alarms switched off")
        val plan = store.read()
        val snoozed = plan.times.map { it.alarm }.filter { it.snoozedUntil != null }
        if (snoozed.isNotEmpty()) keep(plan.over(snoozed, now(), ZoneId.systemDefault()))
    }

    /** The user's alarms, or null while alarms are off in Settings. */
    private fun AlarmSources.toRing(): Flow<List<StationAlarm>?> =
        combine(alarms.alarms, on) { alarms, on -> alarms.takeIf { on } }

    /** The alarms to follow, none while they are off, or null when they cannot be read. */
    private suspend fun alarmsOf(sources: AlarmSources): List<StationAlarm>? =
        try {
            sources.toRing().first().orEmpty()
        } catch (e: Exception) {
            if (!isStorageFailure(e)) throw e
            logStorageFailure(e)
            null
        }

    /**
     * Brings the plan and Android's alarms in step with [alarms]; for null, when they cannot be
     * read, with those the plan holds. It never rings one itself: an alarm that is due is set for
     * its time, now past, and Android delivers it at once, with the leave to start a foreground
     * service that nothing else gives an app in the background.
     */
    private fun follow(alarms: List<StationAlarm>?, clockSet: Boolean = false) {
        val now = now()
        val zone = ZoneId.systemDefault()
        val before = store.read()
        val checksSnoozes = !alarms.isNullOrEmpty() && !snoozesChecked
        if (checksSnoozes) {
            snoozesChecked = true
            snoozedElsewhere +=
                alarms
                    .map { it.alarm }
                    .filter { it.snoozes > 0 && !before.hasRung(it.id) }
                    .map { it.id }
        }
        val plan =
            before.with(
                alarms?.map { snoozedHere(it.alarm, before) } ?: before.times.map { it.alarm },
                now,
                zone,
                clockSet,
            )
        val late = plan.missed(now)
        // The app ended as this one rang, and it is too late to ring it again.
        val cutOff = plan.guard?.takeIf { ring?.trial != false && it.isOver(now) }
        val kept = plan.over(late.map { it.alarm } + listOfNotNull(cutOff?.alarm), now, zone)
        keep(kept)
        (late + listOfNotNull(cutOff?.takeIf { !it.heard }?.let { Planned(it.alarm, it.rangAt) }))
            .forEach { missed ->
                val id = missed.alarm.id
                DebugLog.add("alarms: alarm $id missed, due at ${logTime(missed.at)}")
                notifications.missed(id, missed.at, alarms?.find { it.alarm.id == id }?.station)
            }
        logNext(kept)
        if (checksSnoozes) forgetSnoozes()
        tell()
        alarms?.let(::markChanged)
    }

    /**
     * [alarm] without the snoozes its table counts of another phone. The plan is written before the
     * table is changed: with that count in it, it would know of a snooze ([AlarmPlan.hasRung]), and
     * the next process, should this one end in between, would take the count for this phone's.
     */
    private fun snoozedHere(alarm: Alarm, plan: AlarmPlan): Alarm =
        if (alarm.id in snoozedElsewhere && !plan.hasRung(alarm.id)) alarm.copy(snoozes = 0)
        else alarm

    /**
     * Puts the count of snoozes of the alarms [snoozedElsewhere] back to none in their table, or
     * the first ring on this phone could offer no Snooze.
     */
    private fun forgetSnoozes() {
        val sources = sources ?: return
        sources.scope.launch {
            try {
                snoozedElsewhere.toList().forEach { id ->
                    sources.alarms.change(id) { it.copy(snoozes = 0) }
                    snoozedElsewhere -= id
                }
            } catch (e: Exception) {
                if (!isStorageFailure(e)) throw e
                logStorageFailure(e)
            }
        }
    }

    /** Says what the user made of the alarm that rings, by [alarms], all there are now. */
    private fun markChanged(alarms: List<StationAlarm>) {
        val ring = ring?.takeIf { !it.trial } ?: return
        val before = mutableRinging.value ?: return
        val stored = alarms.map { it.alarm }.find { it.id == ring.alarm.id && it.isAs(ring.alarm) }
        val after = before.copy(changed = stored == null, turnedOff = stored?.on == false)
        if (after == before) return
        mutableRinging.value = after
        service?.show()
    }

    private fun keep(plan: AlarmPlan) {
        store.write(plan)
        scheduler.set(plan)
    }

    /**
     * Says in the debug log which alarm Android was asked to ring next by [plan], and whether it
     * could be.
     */
    private fun logNext(plan: AlarmPlan) {
        val next = plan.times.minByOrNull { it.at }
        DebugLog.add(
            when {
                next == null -> "alarms: none to set"
                scheduler.allowed ->
                    "alarms: next alarm ${next.alarm.id} at ${logTime(next.at)}, set exactly"
                else ->
                    "alarms: next alarm ${next.alarm.id} at ${logTime(next.at)}, not set: " +
                        "exact alarms not allowed"
            },
        )
    }

    /**
     * Tells the alarms' table what it has not been told yet; what fails, or happens before the
     * table can be read, is told at the next. An alarm changed since it rang, or gone, is left as
     * the user has it.
     */
    private fun tell() {
        val sources = sources ?: return
        sources.scope.launch {
            var left = false
            telling.withLock {
                while (true) {
                    val change = store.read().untold.firstOrNull() ?: break
                    try {
                        if (!tell(sources.alarms, change)) left = true
                    } catch (e: Exception) {
                        if (!isStorageFailure(e)) throw e
                        logStorageFailure(e)
                        break
                    }
                    keep(store.read().let { it.copy(untold = it.untold - change) })
                }
            }
            // The plan took it for told: it is worked out again from the alarm as it stands.
            if (left) check()
        }
    }

    /** Tells [table] of [change], unless its alarm was changed meanwhile; says whether it did. */
    private suspend fun tell(table: AlarmRepository, change: Untold): Boolean =
        if (change.snoozedUntil != null) table.snoozed(change.alarm, change.snoozedUntil)
        else table.rang(change.alarm)

    /**
     * The next alarm's time has come, as Android delivers it with [fired]: rings the alarm that is
     * due, in place of any that rings. Called by the receiver, within the time Android lets an
     * alarm start a foreground service.
     */
    fun ring(fired: Fired?) {
        stayAwake()
        val now = now()
        val due = store.read().ring(now, ZoneId.systemDefault(), fired) ?: return nothingToRing()
        keep(due.first)
        logNext(due.first)
        tell()
        begin(Ring(due.second, now, takesOver = ring != null))
    }

    /**
     * The guard's time has come: rings again the alarm that rang as the app ended, in place of one
     * that rings for Try it. While the alarm itself still rings, because the clock moved ahead or
     * Android refused its service, it goes on, and its service is started again if need be.
     */
    fun ringAgain() {
        stayAwake()
        val ring = ring
        if (ring?.trial == false) {
            moveGuard(GUARD_AHEAD)
            if (service?.shown != true) {
                service?.end()
                startService()
            }
            return
        }
        val now = now()
        val guard = store.read().guard
        if (guard == null || guard.isOver(now)) return nothingToRing()
        moveGuard(GUARD_AHEAD)
        begin(Ring(guard.alarm, guard.rangAt, again = true, takesOver = ring != null))
    }

    private fun moveGuard(ahead: Duration) {
        val plan = store.read()
        plan.guard?.let { keep(plan.copy(guard = it.copy(at = now() + ahead))) }
    }

    /**
     * Android refused the alarm its foreground service, and with it its notification and the page
     * over the lock screen: the guard starts it again. The alarm sounds meanwhile.
     */
    fun notShown() {
        DebugLog.add("alarms: Android refused the alarm its foreground service")
        if (ring?.trial == false) moveGuard(SHOW_AGAIN)
    }

    /** Try it's minute has passed: rings [alarm], unless a real one rings. */
    fun ringTrial(alarm: Alarm) {
        if (ring?.trial == false) return DebugLog.add("alarms: Try it skipped: an alarm rings")
        stayAwake()
        begin(Ring(alarm, now(), trial = true, takesOver = ring != null))
    }

    /** Sets what is due next, and lets the phone sleep only then. */
    private fun nothingToRing() {
        DebugLog.add("alarms: nothing due to ring")
        check { if (ring == null) letSleep() }
    }

    private fun startService() {
        try {
            context.startForegroundService(Intent(context, AlarmService::class.java))
        } catch (_: IllegalStateException) {
            notShown()
        }
    }

    private fun begin(next: Ring) {
        // What stands in the way, as notifications or the page over the lock screen not allowed.
        if (DebugLog.on.value) {
            val id = next.alarm.id
            val how =
                when {
                    next.trial -> "alarm $id rings, by Try it"
                    next.again -> "alarm $id rings again, as the app ended"
                    else -> "alarm $id rings"
                }
            val inTheWay = obstacles().joinToString().ifEmpty { "nothing" }
            DebugLog.add("alarms: $how, in the way: $inTheWay")
        }
        ring?.job?.cancel()
        ring = next
        // Before the notification that opens the page over the lock screen, which closes on null.
        mutableRinging.value =
            RingingAlarm(next.alarm, station = null, trial = next.trial, since = next.since)
        startService()
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed(stillRinging, STILL_RINGING_MS)
        next.alarm.playMinutes?.let {
            val left = Duration.between(now(), next.since + Duration.ofMinutes(it.toLong()))
            handler.postDelayed(untouched, left.toMillis().coerceAtLeast(0))
        }
        val sources = sources
        if (sources == null) sound(next, station = null, player = null)
        else next.job = sources.scope.launch { sound(next, sources) }
    }

    /**
     * Reads the row of [next]'s station and starts its sound. An alarm deleted or turned off as its
     * time came, or with alarms off in Settings, does not ring; one whose row cannot be read rings
     * with the phone's alarm sound.
     */
    private suspend fun sound(next: Ring, sources: AlarmSources) {
        var read = false
        val station =
            try {
                withTimeoutOrNull(ROW_READ_WITHIN_MS) {
                    station(next, sources).also { read = true }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        if (read && station == null && !next.trial) {
            return end("not rung: off, deleted or alarms off", stopPlayer = next.takesOver)
        }
        val player = if (station == null || next.again) null else sources.player()
        val id = next.alarm.id
        DebugLog.add(
            when {
                station != null && player != null ->
                    "alarms: alarm $id plays ${station.name} (${station.id})"
                next.again -> "alarms: alarm $id rings the phone's alarm sound: rung again"
                read -> "alarms: alarm $id rings the phone's alarm sound: its station is gone"
                else -> "alarms: alarm $id rings the phone's alarm sound: its station not read"
            },
        )
        // The alarm takes over from whatever plays, here or on a Cast device, also when its own
        // station cannot.
        if (player == null) {
            sources.playerIfBuilt()?.run {
                leaveDevice(playOn = false)
                if (wantsToPlay.value) pause()
            }
        }
        sound(next, station, player)
        if (player == null) endOncePlayed(sources)
    }

    /**
     * While the phone's sound rings alone the ringer does not follow the player: whatever the user
     * plays then answers the alarm, and plays on. What the alarm paused can say so a moment later.
     */
    private suspend fun endOncePlayed(sources: AlarmSources) {
        val wantsToPlay = sources.player().wantsToPlay
        wantsToPlay.first { !it }
        wantsToPlay.first { it }
        end("answered: something else plays", stopPlayer = false)
    }

    /** Starts the sound of [next]: its [station] with [player], or the phone's for null. */
    private fun sound(next: Ring, station: Station?, player: ExoRadioPlayer?) {
        next.station = player != null
        val alarm = next.alarm.copy(stationId = station?.id.orEmpty())
        mutableRinging.value =
            mutableRinging.value?.copy(
                alarm = alarm,
                station = station,
                phoneSound = if (player == null) true else null,
            )
        service?.show()
        val since = Duration.between(next.since, now()).toMillis().coerceAtLeast(0)
        ringer.start(alarm, player, sources?.scope, since)
    }

    private suspend fun station(next: Ring, sources: AlarmSources): Station? {
        if (!next.trial) {
            if (!sources.on.first()) return null
            return sources.alarms.alarm(next.alarm.id)?.takeIf { it.alarm.on }?.station
        }
        // Its row can go within the minute, as when the alarm is given another station.
        sources.stations.copyIcecastEntry(next.alarm.stationId)
        return sources.stations.station(next.alarm.stationId).first()
    }

    private fun sounds(phone: Boolean) {
        val plan = store.read()
        if (ring?.trial == false && plan.guard?.heard == false) {
            store.write(plan.copy(guard = plan.guard.copy(heard = true)))
        }
        mutableRinging.value = mutableRinging.value?.copy(phoneSound = phone)
        service?.show()
    }

    /** Each minute it rings: the guard moves on ahead, and the phone stays awake. */
    private fun keepRinging() {
        val ring = ring ?: return
        stayAwake()
        handler.postDelayed(stillRinging, STILL_RINGING_MS)
        if (!ring.trial) moveGuard(if (service?.shown == true) GUARD_AHEAD else SHOW_AGAIN)
    }

    override fun snooze() {
        val rings = ringing.value ?: return
        if (rings.changed || rings.turnedOff)
            return end("stopped: changed as it rang, so not snoozed")
        if (!rings.canSnooze) return
        val snooze = Duration.ofMinutes(rings.alarm.snoozeMinutes.toLong())
        val until = (now() + snooze).truncatedTo(ChronoUnit.SECONDS)
        end("snoozed until ${logTime(until)}", snoozedUntil = until)
    }

    override fun stop() = end("stopped")

    /**
     * From Android 17 sound and audio focus on the media stream are allowed in the background only
     * to a service started with the user's leave, which an alarm does not give, but this press
     * does: the player's service is started again for it first.
     */
    override fun keepListening() {
        if (ringing.value?.canKeep != true) return
        if (ring?.station == true) sources?.player()?.startService()
        end("kept listening", stopPlayer = false)
    }

    /**
     * Ends the ringing, as [how] says in the debug log: it is over, or with [snoozedUntil] rings
     * again then. With [stopPlayer] the station stops too, and unless snoozed a recording of it,
     * keeping the file, whatever Continue after a pause says.
     */
    private fun end(how: String, snoozedUntil: Instant? = null, stopPlayer: Boolean = true) {
        val ended = ring ?: return
        DebugLog.add("alarms: alarm ${ended.alarm.id} $how")
        ring = null
        ended.job?.cancel()
        handler.removeCallbacksAndMessages(null)
        if (!ended.trial) {
            val now = now()
            val zone = ZoneId.systemDefault()
            val plan = store.read()
            val kept =
                if (snoozedUntil == null) plan.over(listOf(ended.alarm), now, zone)
                else plan.snoozed(ended.alarm, snoozedUntil, now, zone)
            keep(kept)
            logNext(kept)
            tell()
        }
        if (stopPlayer && (ended.station || ended.takesOver)) {
            sources?.playerIfBuilt()?.run {
                if (snoozedUntil == null) stopRecording()
                pause()
            }
        }
        ringer.stop()
        mutableRinging.value = null
        service?.end()
        letSleep()
    }

    override fun tryIt(alarm: Alarm) {
        val at = now() + TRY_AFTER
        DebugLog.add("alarms: Try it set for alarm ${alarm.id} at ${logTime(at)}")
        scheduler.setTrial(alarm.copy(snoozedUntil = null, snoozes = 0), at)
    }

    override fun obstacles(): Set<AlarmObstacle> = obstacles(context, allowed = scheduler.allowed)

    /**
     * The foreground service started: it shows [notification] and says whether anything rings. If
     * nothing does any more, it is to stop.
     */
    fun serviceStarted(started: AlarmService): Boolean {
        service = started
        return ring != null
    }

    fun serviceEnded(ended: AlarmService) {
        if (service === ended) service = null
    }

    fun notification(silent: Boolean = false) = notifications.ringing(ringing.value, silent)

    /**
     * The user swiped the notification away, as Android 14 and later let them: it comes back while
     * the alarm rings, with its Stop.
     */
    fun notificationGone() {
        service?.show()
    }

    /** The app's text is in another language: the notification and its channel follow. */
    fun languageChanged() {
        notifications.renameChannel()
        service?.show()
    }

    private fun stayAwake() = wakeLock.acquire(RING_WAKE_LOCK_MS)

    private fun letSleep() {
        if (wakeLock.isHeld) wakeLock.release()
    }
}

/** [at] as the debug log writes an alarm's time: on the phone's clock, with its offset. */
internal fun logTime(at: Instant): String =
    at.atZone(ZoneId.systemDefault()).toOffsetDateTime().toString()

/** The alarm's wake lock's name, as Android shows it in its battery statistics. */
internal const val RING_WAKE_LOCK_TAG = "RadioHz:alarm"

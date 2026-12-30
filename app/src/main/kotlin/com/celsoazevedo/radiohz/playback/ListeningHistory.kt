package com.celsoazevedo.radiohz.playback

import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.ExoPlayer
import com.celsoazevedo.radiohz.data.CONTINUATION_WINDOW
import com.celsoazevedo.radiohz.data.HistoryRepository
import com.celsoazevedo.radiohz.data.SHORTEST_SESSION
import com.celsoazevedo.radiohz.data.StationRepository
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.data.sessionIsKept
import com.celsoazevedo.radiohz.data.within
import com.celsoazevedo.radiohz.playback.recording.LONGEST_LOOP_WAIT_US
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** How much of the stream's sound a title must stay to become a track (docs/data.md, history). */
internal const val TITLE_HOLDS_MS = 60_000L

private const val TITLE_HOLDS_US = TITLE_HOLDS_MS * 1000

/**
 * Where the sound plays in the stream, in microseconds, for [ListeningHistory]: the player's
 * position in the period playing, the time in which Media3 gives the frames and their metadata
 * (`Metadata.presentationTimeUs`, set by `MetadataRenderer`, Media3 1.11). [C.TIME_UNSET] while
 * Media3 sleeps for offload: it then outputs no metadata, and estimates its position from the time
 * passed, so that position could pass a title it has not yet delivered.
 */
@OptIn(UnstableApi::class)
internal fun ExoPlayer.streamPositionUs(): Long {
    if (isSleepingForOffload) return C.TIME_UNSET
    val timeline = currentTimeline
    val periodInWindowUs =
        if (timeline.isEmpty) 0
        else timeline.getPeriod(currentPeriodIndex, Timeline.Period()).positionInWindowUs
    return Util.msToUs(currentPosition) - periodInWindowUs
}

/**
 * Reports listening to History (docs/playback.md, the player interface): sound starting and
 * stopping, sound heard, and songs. The history rules are History's own, but one: a title is passed
 * on as a track only once it has stayed for [TITLE_HOLDS_MS] of the stream's sound, with the time
 * its sound played; one that changes first is dropped, so slogans, adverts and jingles sent in the
 * song's place never reach Tracks. This keeps the writes in order, one at a time, each with the
 * session the one before returned.
 *
 * It also reports the play of a station the user started (docs/data.md, play reports), once for
 * each listen, as the listen passes the time that has History keep its session ([sessionIsKept]). A
 * listen is what History makes one session of: a session continued reports nothing again. One that
 * sound stopping cut short of that time is counted again from when its sound comes back, whoever
 * starts it, as History starts its session again, and is still the user's. As with a title's stay,
 * a timer only says when to look.
 *
 * A title's stay is counted in the stream's own time, the sound played, from where the title came
 * into the stream, its presentation time, to where the next title came in, or to where the sound
 * plays, [position], read as sound stops, as sound is heard, and when a timer on [clock]'s handler
 * says to look again; the timer never decides. So titles delivered together, as after the phone or
 * Media3's playback loop slept, are each judged by their own times, and a delay that did not run
 * while the phone slept only makes the look late. The time saved is when the title's sound played:
 * the time it was reported less the stream time played since it came in.
 *
 * Sound stopping pauses the count. When sound comes back on the same station within the
 * continuation window, and the same song is reported, the title goes on with the time its sound
 * played and the stream time it had stayed; a new connection starts its stream times again, so the
 * amount is carried, not the positions. Another song, another station, a longer gap or the switch
 * changing drops it.
 *
 * While the History switch, [saving], is off, nothing is written (docs/data.md, history): a session
 * in progress ends as it goes off, and while sound plays a new one starts as it comes back on. The
 * plays are reported all the same: with no session to tell by, the listens are told apart here, by
 * the rules History has for its sessions. The first write waits until the switch is read.
 *
 * The times are taken when the player reports, from [clock]. The members are called on the main
 * thread, where [position] is read.
 */
@OptIn(UnstableApi::class)
internal class ListeningHistory(
    private val history: HistoryRepository,
    private val stations: StationRepository,
    saving: Flow<Boolean>,
    private val position: () -> Long,
    private val clock: Clock,
    scope: CoroutineScope,
) {
    /**
     * When something was reported: the time [at], where the sound played in the stream,
     * [positionUs], and [clock]'s uptime, [uptimeMs], on which its handler's delays count.
     */
    private class Report(val at: Instant, val positionUs: Long, val uptimeMs: Long)

    private sealed interface Write

    private class Started(val stationId: String, val byUser: Boolean, val report: Report) : Write

    private class Heard(val report: Report) : Write

    /** The title changed to [song], which came into the stream at [timeUs]. */
    private class Title(val song: Song, val timeUs: Long, val report: Report) : Write

    /** Time to look whether the title has stayed. */
    private class Check(val report: Report) : Write

    /** Time to look whether the listen has lasted long enough for its play to be reported. */
    private class ListenCheck(val report: Report) : Write

    private class Stopped(val report: Report) : Write

    /** The History switch went [on] or off. */
    private class Saving(val on: Boolean, val at: Instant) : Write

    /**
     * A title not yet passed on, [song], whose sound began to play at [playedAt]. [stayedUs] is the
     * stream time it stayed before the sound now; [fromUs] where in the stream the sound now began
     * to count for it, or null while the sound is stopped.
     */
    private class Pending(val song: Song, val playedAt: Instant, var fromUs: Long?) {
        var stayedUs = 0L

        /** The stream time it has stayed with the sound at [positionUs]. */
        fun stayedBy(positionUs: Long): Long {
            val from = fromUs
            if (from == null || from == C.TIME_UNSET || positionUs == C.TIME_UNSET) return stayedUs
            return stayedUs + (positionUs - from).coerceAtLeast(0)
        }
    }

    /** Sound stopped at [at], in a listen that began at [from]. */
    private class Stop(val from: Instant, val at: Instant) {
        /** Whether History keeps the session of this listen, or would were it on. */
        val kept
            get() = sessionIsKept(from, at)
    }

    private val writes = Channel<Write>(Channel.UNLIMITED)

    private val handler = clock.createHandler(Looper.getMainLooper(), null)

    private val check = Runnable { writes.trySend(Check(report())) }

    private val listenCheck = Runnable { writes.trySend(ListenCheck(report())) }

    // Used only by the writes, one at a time: the station sound last started on, when the listen
    // began, whether its play is still to be reported, whether sound plays, where in the stream it
    // started, whether the History switch is on, the last stop on each station within the
    // continuation window, and the title not yet passed on.
    private var station: String? = null
    private var listenFrom = Instant.EPOCH
    private var toReport = false
    private var playing = false
    private var soundFromUs = C.TIME_UNSET
    private var on = true
    private val stops = HashMap<String, Stop>()
    private var title: Pending? = null

    init {
        scope.launch { saving.distinctUntilChanged().collect { writes.send(Saving(it, now())) } }
        scope.launch {
            var session: Long? = null
            // The switch as stored, before any write; its first value in the writes changes none.
            on = saving.first()
            for (write in writes) {
                session =
                    try {
                        write(write, session)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Playback goes on whatever happens to History, and so does the session:
                        // the next write tries it again.
                        session
                    }
            }
        }
    }

    /**
     * Sound started on [stationId]. [byUser] is true when the user started it with Play or by
     * choosing the station, not when the player reconnected or a call ended.
     */
    fun soundStarted(stationId: String, byUser: Boolean) {
        writes.trySend(Started(stationId, byUser, report()))
    }

    /** Sound has gone on; called about once a minute. */
    fun heard() {
        writes.trySend(Heard(report()))
    }

    /**
     * The song changed to [song], which came into the stream at [timeUs], its presentation time, or
     * [C.TIME_UNSET] if not known. The player reports the song again when sound starts.
     */
    fun song(song: Song, timeUs: Long) {
        val report = report()
        writes.trySend(
            Title(song, if (timeUs == C.TIME_UNSET) report.positionUs else timeUs, report),
        )
    }

    fun soundStopped() {
        writes.trySend(Stopped(report()))
    }

    private fun now(): Instant = Instant.ofEpochMilli(clock.currentTimeMillis())

    private fun report() = Report(now(), position(), clock.uptimeMillis())

    /** Makes [write] with the session in use, [session], and returns the session to use next. */
    private suspend fun write(write: Write, session: Long?): Long? =
        when (write) {
            is Started -> {
                val at = write.report.at
                // A stop ahead of this start, as after the clock was set back, is not within it.
                stops.values.removeIf {
                    !within(it.at, at, CONTINUATION_WINDOW, inclusive = true)
                }
                val last = stops[write.stationId]
                // A title whose sound stopped on this station within the window waits for its
                // song to be reported again.
                val paused = title?.fromUs == null
                if (!paused || write.stationId != station || last == null) title = null
                val byUser = write.byUser || toReport && write.stationId == station
                toReport = false
                station = write.stationId
                playing = true
                soundFromUs = write.report.positionUs
                val started = if (on) history.startSession(write.stationId, at) else null
                val continues = if (started != null) !started.isNew else last?.kept == true
                listenFrom = last?.from?.takeIf { continues } ?: at
                toReport = byUser && !continues
                reportPlayOnceKept(write.report)
                started?.id
            }
            is Heard -> {
                reportPlayOnceKept(write.report)
                passOnIfStayed(session?.let { history.heard(it, write.report.at) }, write.report)
            }
            is Title -> if (playing) title(write, session) else session
            is Check -> passOnIfStayed(session, write.report)
            is ListenCheck -> {
                reportPlayOnceKept(write.report)
                session
            }
            is Stopped -> {
                reportPlayOnceKept(write.report)
                // The count pauses where the sound stopped; a title that has stayed by then is
                // passed on.
                val held = title?.let {
                    it.stayedUs = it.stayedBy(write.report.positionUs)
                    it.fromUs = null
                    it.takeIf { it.stayedUs >= TITLE_HOLDS_US }
                }
                playing = false
                station?.let { stops[it] = Stop(listenFrom, write.report.at) }
                val next = held?.let { passOn(it, session) } ?: session
                next?.let { history.endSession(it, write.report.at) }
                null
            }
            is Saving -> {
                val turnedOn = write.on && !on
                if (write.on != on) title = null
                on = write.on
                val station = station
                when {
                    !on -> {
                        session?.let { history.endSession(it, write.at) }
                        null
                    }
                    turnedOn && playing && station != null ->
                        history.startSession(station, write.at).id
                    else -> session
                }
            }
        }

    /**
     * Reports the play of the station playing, if it is still to be reported, once its listen has
     * lasted long enough by [report] for History to keep it; or looks again when it may have.
     */
    private fun reportPlayOnceKept(report: Report) {
        val station = station
        if (!toReport || !playing || station == null) return
        if (sessionIsKept(listenFrom, report.at)) {
            toReport = false
            stations.reportPlay(station)
            return
        }
        val left = SHORTEST_SESSION - Duration.between(listenFrom, report.at)
        lookAt(report.uptimeMs + left.toMillis(), listenCheck)
    }

    /** Runs [look] when the uptime is [atMs], in place of when it was to run. */
    private fun lookAt(atMs: Long, look: Runnable) {
        handler.removeCallbacks(look)
        handler.postDelayed(look, (atMs - clock.uptimeMillis()).coerceAtLeast(0))
    }

    /**
     * The title [write] while sound plays: the same song as the title waiting goes on counting;
     * another passes the one before on if it stayed until this one came into the stream, and
     * otherwise drops it. A title is not judged by the position as it arrives, since the titles
     * delivered after it may have come into the stream before that position.
     */
    private suspend fun title(write: Title, session: Long?): Long? {
        val report = write.report
        // A title reported again as sound starts may have come in before the sound now.
        val fromUs = maxOf(write.timeUs, soundFromUs)
        val last = title
        if (last != null && last.song == write.song) {
            if (last.fromUs == null) last.fromUs = fromUs
            lookLater(last, report)
            return session
        }
        val next =
            if (last != null && last.stayedBy(fromUs) >= TITLE_HOLDS_US) passOn(last, session)
            else session
        val playedUs =
            if (report.positionUs == C.TIME_UNSET || fromUs == C.TIME_UNSET) 0
            else (report.positionUs - fromUs).coerceAtLeast(0)
        val pending = Pending(write.song, report.at.minusMillis(Util.usToMs(playedUs)), fromUs)
        title = pending
        lookLater(pending, report)
        return next
    }

    /** Passes the title on if it has stayed by [report], or looks again later. */
    private suspend fun passOnIfStayed(session: Long?, report: Report): Long? {
        val title = title ?: return session
        if (title.stayedBy(report.positionUs) >= TITLE_HOLDS_US) return passOn(title, session)
        lookLater(title, report)
        return session
    }

    /**
     * Looks again once [title] may have stayed, while the sound counts for it: when the stream time
     * it lacked at [report] has passed since, and not within a second of it, since the player's
     * position moves only as Media3's playback loop runs, at most a second apart.
     */
    private fun lookLater(title: Pending, report: Report) {
        if (title.fromUs == null) return handler.removeCallbacks(check)
        val leftMs = (TITLE_HOLDS_US - title.stayedBy(report.positionUs) + 999) / 1000
        lookAt(report.uptimeMs + leftMs.coerceAtLeast(LONGEST_LOOP_WAIT_US / 1000), check)
    }

    /** Saves [title] as a track; returns the session to use next. */
    private suspend fun passOn(title: Pending, session: Long?): Long? {
        this.title = null
        return session?.let { history.addTrack(it, title.playedAt, title.song) }
    }
}

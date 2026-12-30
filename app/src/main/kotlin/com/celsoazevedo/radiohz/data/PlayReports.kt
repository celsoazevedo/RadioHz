package com.celsoazevedo.radiohz.data

import androidx.room.withTransaction
import com.celsoazevedo.radiohz.data.api.OfflineException
import com.celsoazevedo.radiohz.data.api.RadioBrowserApi
import com.celsoazevedo.radiohz.data.api.RefusedRequestException
import com.celsoazevedo.radiohz.data.api.failureOf
import com.celsoazevedo.radiohz.data.db.PlayReportEntity
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.db.RefreshTimeEntity
import java.io.IOException
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The time from one turn of the play reports to the next batch (docs/data.md, numbers). */
internal val PLAY_REPORTS_WAIT: Duration = Duration.ofDays(1)

/** The name of the list for the refresh gate, and of its last turn's time in `refresh_times`. */
private const val PLAY_REPORTS_NAME = "play_reports"

/**
 * The play reports (docs/data.md, play reports): the list of the stations of radio-browser's to
 * report, without when or how often each was played, and sending it, one station at a time, at most
 * one batch in [PLAY_REPORTS_WAIT] and no station sooner than that after it was put on the list. No
 * station has a time of its own for that: it is put on the list to wait, a turn makes every station
 * that waits ready and is the one time kept, and a batch sends the ready ones once
 * [PLAY_REPORTS_WAIT] has passed since the turn, then makes the next. A station that is ready and
 * played again waits too, for the batch after. A batch that fails backs off by [gate], as a list's
 * refresh does, and [gate] runs one at a time.
 *
 * @param on The switch, at once and on each change: off, nothing is put on the list or sent.
 * @param isOnline Whether the phone is online now, asked before a station leaves the list, so that
 *   none is lost for want of a network.
 */
internal class PlayReports(
    private val database: RadioHzDatabase,
    private val api: RadioBrowserApi,
    private val gate: RefreshGate,
    private val on: Flow<Boolean>,
    private val isOnline: () -> Boolean,
    private val now: () -> Instant,
) {
    private val dao = database.playReportDao()
    private val references = database.referenceDao()

    /**
     * Held while the switch is read and the list changed by it, so that nothing is put on the list,
     * taken off it to be sent or made ready once switching off has emptied it.
     */
    private val mutex = Mutex()

    /**
     * Empties the list each time the switch goes off, and at once if it is off, until cancelled.
     */
    suspend fun clearWhileOff() =
        on.distinctUntilChanged()
            .onEach { if (!it) mutex.withLock { database.clearPlayReports() } }
            .readAgainAfterStorageFailures()
            .collect()

    /**
     * Puts the station [stationId], one of radio-browser's, on the list to wait, unless it waits
     * already. One that is ready is then on it twice.
     */
    suspend fun add(stationId: String) = mutex.withLock {
        if (!on.first()) return@withLock
        dao.add(PlayReportEntity(stationId))
        // In counts only: which stations were played stays out of these lines.
        if (DebugLog.on.value) {
            val (ready, waiting) = dao.reports().partition { it.ready }
            DebugLog.add(
                "radio-browser: play reports listed, ${waiting.size} waiting, ${ready.size} ready",
            )
        }
    }

    /**
     * Sends the ready stations and makes the next turn, or only the turn when none is ready, if
     * [PLAY_REPORTS_WAIT] has passed since the last one or there was none, the switch is on, the
     * phone is online and no failure is backed off. A turn ahead of the clock is not waited for
     * (docs/data.md, times).
     */
    suspend fun sendIfDue() {
        gate.run(PLAY_REPORTS_NAME, Trigger.Automatic, isFresh = { !isDue() }) { send() }
    }

    private suspend fun isDue(): Boolean {
        if (!on.first() || !isOnline() || dao.reports().isEmpty()) return false
        val turn = references.refreshTime(PLAY_REPORTS_NAME)
        return turn == null || !within(turn, now(), PLAY_REPORTS_WAIT)
    }

    /**
     * Sends the ready stations, one request at a time, each taken off the list first, so that none
     * is ever sent twice: a report that failed may have been counted all the same. A failure ends
     * the batch with no turn, so that the stations not yet tried stay ready for a later one, and
     * those that wait go on waiting. So does a list emptied meanwhile.
     */
    private suspend fun send() {
        val ready = dao.reports().filter { it.ready }.map { it.stationId }
        var sent = 0
        try {
            for (station in ready) {
                if (!isOnline()) throw OfflineException()
                if (!take(station)) {
                    DebugLog.add(
                        "radio-browser: play reports ended early, " +
                            "$sent of ${ready.size} sent: the list was emptied",
                    )
                    return
                }
                if (report(station)) sent++
            }
        } catch (e: IOException) {
            DebugLog.add(
                "radio-browser: play reports ended early, " +
                    "$sent of ${ready.size} sent: ${failureOf(e)}",
            )
            throw e
        }
        if (ready.isNotEmpty()) {
            DebugLog.add("radio-browser: play reports sent, $sent of ${ready.size}")
        }
        makeTurn()
    }

    /**
     * Takes [station] off the list if the switch is still on and it is ready, and returns whether
     * it was: one put on the list again after it was emptied waits, and is not this batch's.
     */
    private suspend fun take(station: String): Boolean = mutex.withLock {
        on.first() && dao.deleteReady(station) > 0
    }

    /**
     * Reports [station], and returns whether the server took it. One that refuses the report has
     * answered it, as for a station that has left the directory, unless it asks for fewer requests
     * (429), which is a failure.
     */
    private suspend fun report(station: String): Boolean =
        try {
            api.reportPlay(station)
            true
        } catch (e: RefusedRequestException) {
            if (e.code == TOO_MANY_REQUESTS) throw e
            false
        }

    /** Makes every station that waits ready, with the time they were. */
    private suspend fun makeTurn() = mutex.withLock {
        if (!on.first()) return@withLock
        val made = database.withTransaction {
            references.setRefreshTime(RefreshTimeEntity(PLAY_REPORTS_NAME, now()))
            dao.makeReady()
        }
        if (made > 0) {
            val stations = counted(made, "station", "stations")
            DebugLog.add("radio-browser: play reports made ready, $stations")
        }
    }

    private companion object {
        /** The status of a server that asks for fewer requests. */
        const val TOO_MANY_REQUESTS = 429
    }
}

/**
 * Empties the list of the stations to report, with its time: the switch going off, and Delete
 * history (docs/data.md, history).
 */
internal suspend fun RadioHzDatabase.clearPlayReports() = withTransaction {
    playReportDao().deleteAll()
    referenceDao().deleteRefreshTime(PLAY_REPORTS_NAME)
}

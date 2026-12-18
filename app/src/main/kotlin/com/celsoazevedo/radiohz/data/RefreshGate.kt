package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.api.OfflineException
import com.celsoazevedo.radiohz.data.db.ReferenceDao
import com.celsoazevedo.radiohz.data.db.RefreshFailureEntity
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The first wait after a failed automatic refresh (docs/data.md, numbers). */
internal val FIRST_BACK_OFF: Duration = Duration.ofMinutes(1)

/**
 * The longest wait after failed automatic refreshes, unless a name has its own ([KeptBackOffs]).
 */
internal val LONGEST_BACK_OFF: Duration = Duration.ofHours(1)

/** The shortest time between two of the user's retries of one list. */
internal val RETRY_INTERVAL: Duration = Duration.ofSeconds(30)

/** Why a refresh runs. */
internal enum class Trigger {
    /** Opening something that is not fresh: subject to the back-off. */
    Automatic,

    /** The user's Retry: never backed off, at most once every [RETRY_INTERVAL]. */
    Retry,
}

/** What a refresh did. */
internal enum class Outcome {
    /** It was fresh already, so nothing was fetched. */
    Fresh,
    Fetched,

    /** It ran and failed, or was not allowed to run (backing off, or a retry too soon). */
    Failed,
}

/** The state of the last refresh of one thing, which list states show. */
internal enum class RefreshStatus {
    Idle,
    Running,
    Failed,
}

/**
 * The names whose back-off outlives the process: each backs off up to its own [longest] back-off,
 * and its failures are kept in the database ([dao]), so that a new process waits out a back-off
 * that runs (docs/data.md, refreshing).
 */
internal class KeptBackOffs(val dao: ReferenceDao, val longest: Map<String, Duration>)

/**
 * Decides when each refreshed thing (a cached list, the languages) may be fetched, and remembers
 * how its last refresh went (docs/data.md, refreshing). It is kept in memory, per name, and starts
 * again from nothing with each process, except the failures of the names in [kept].
 * - An automatic refresh of something already fresh fetches nothing. After it fails, automatic
 *   refreshes wait [FIRST_BACK_OFF], doubling with each failure up to [LONGEST_BACK_OFF], or the
 *   name's own longest in [kept]. Being offline is not a failure of the server and starts no
 *   back-off.
 * - A retry is never backed off, but runs at most once every [RETRY_INTERVAL].
 * - Refreshes of one name run one at a time.
 */
internal class RefreshGate(private val kept: KeptBackOffs? = null, private val now: () -> Instant) {
    /** @param dao Where the failures are kept, for a name in [kept]; null for the others. */
    private class Entry(val longest: Duration, val dao: ReferenceDao?) {
        val mutex = Mutex()
        val status = MutableStateFlow(RefreshStatus.Idle)
        var failures = 0

        /** When the last automatic refresh failed, while the back-off it started may run. */
        var failedAt: Instant? = null
        var lastRetry: Instant? = null

        /**
         * Whether [failures] and [failedAt] hold the kept ones, or newer; always for the others.
         */
        var loaded = dao == null
    }

    private val entries = ConcurrentHashMap<String, Entry>()

    private fun entry(name: String) =
        entries.computeIfAbsent(name) {
            val longest = kept?.longest?.get(name)
            if (longest == null) Entry(LONGEST_BACK_OFF, null) else Entry(longest, kept.dao)
        }

    fun status(name: String): StateFlow<RefreshStatus> = entry(name).status

    /**
     * Whether an automatic refresh of [name] would wait for its back-off now: within the back-off
     * from the last failure. A failure dated ahead of the clock, as after the clock was set back,
     * is not within it (docs/data.md, times).
     */
    suspend fun isBackingOff(name: String): Boolean {
        val entry = entry(name)
        load(name, entry)
        return synchronized(entry) {
            val failed = entry.failedAt
            failed != null && within(failed, now(), backOff(entry))
        }
    }

    /**
     * Whether the user's retry of [name] may run now, at most once every [RETRY_INTERVAL]; if so,
     * the retry is counted from now. A retry dated ahead of the clock, as after the clock was set
     * back, holds back none (docs/data.md, times).
     */
    fun tryRetry(name: String): Boolean {
        val entry = entry(name)
        return synchronized(entry) {
            val now = now()
            val last = entry.lastRetry
            (last == null || !within(last, now, RETRY_INTERVAL)).also {
                if (it) entry.lastRetry = now
            }
        }
    }

    /** Runs [block] in turn with every refresh of [name]. */
    suspend fun <T> exclusive(name: String, block: suspend () -> T): T =
        entry(name).mutex.withLock { block() }

    /**
     * Runs [fetch] for [name] if [trigger] allows it now. [isFresh] is asked inside the lock, so a
     * refresh that another caller has just finished is not repeated. A failure of [fetch] other
     * than an [IOException] is not caught; one of the device's storage ([isStorageFailure]) backs
     * off as an [IOException] does before it goes on.
     */
    suspend fun run(
        name: String,
        trigger: Trigger,
        isFresh: suspend () -> Boolean,
        fetch: suspend () -> Unit,
    ): Outcome {
        val entry = entry(name)
        return entry.mutex.withLock {
            val allowed =
                when (trigger) {
                    Trigger.Automatic -> {
                        if (isFresh()) return@withLock Outcome.Fresh
                        !isBackingOff(name)
                    }
                    Trigger.Retry -> tryRetry(name)
                }
            if (!allowed) return@withLock Outcome.Failed
            val before = entry.status.value
            entry.status.value = RefreshStatus.Running
            try {
                fetch()
                synchronized(entry) {
                    entry.failures = 0
                    entry.failedAt = null
                    entry.loaded = true
                }
                keep(name, entry, null)
                entry.status.value = RefreshStatus.Idle
                Outcome.Fetched
            } catch (e: Throwable) {
                if (!isStorageFailure(e)) {
                    // Cancelled or broken: not a failure of the server, so the status goes back.
                    entry.status.value = before
                    throw e
                }
                // The network, the server or the device's storage failed the refresh, as a damaged
                // or full database does: it backs off, unless the phone was offline. A failure of
                // the storage that is not an I/O error goes on to fail.
                val failure =
                    if (trigger == Trigger.Automatic && e !is OfflineException) {
                        synchronized(entry) {
                            val at = now()
                            entry.failures++
                            entry.failedAt = at
                            entry.loaded = true
                            RefreshFailureEntity(name, entry.failures, at)
                        }
                    } else {
                        null
                    }
                entry.status.value = RefreshStatus.Failed
                if (failure != null) keep(name, entry, failure)
                if (e !is IOException) throw e
                Outcome.Failed
            }
        }
    }

    /**
     * Ends the back-off of [name], in memory and where it is kept, as when its list is deleted
     * because its source was switched off. It waits for a refresh of [name] that runs.
     */
    suspend fun endBackOff(name: String) {
        val entry = entry(name)
        entry.mutex.withLock {
            synchronized(entry) {
                entry.failures = 0
                entry.failedAt = null
                entry.loaded = true
            }
            keep(name, entry, null)
        }
    }

    /**
     * Reads the failures kept of [name], the first time they are needed in this process. Failures
     * recorded in this process meanwhile are newer, and stay. Storage that fails the read fails the
     * automatic refresh before it runs, as storage that fails its freshness check does, and the
     * next one reads again.
     */
    private suspend fun load(name: String, entry: Entry) {
        val dao = entry.dao ?: return
        if (synchronized(entry) { entry.loaded }) return
        val kept = dao.refreshFailure(name)
        synchronized(entry) {
            if (entry.loaded) return
            entry.failures = kept?.failures ?: 0
            entry.failedAt = kept?.failedAt
            entry.loaded = true
        }
    }

    /**
     * Keeps [failure] as the failures of [name] for the next process, or deletes them when it is
     * null, when [name]'s are kept. Storage that fails this leaves them in memory alone, rather
     * than fail the refresh: the back-off holds in this process all the same.
     */
    private suspend fun keep(name: String, entry: Entry, failure: RefreshFailureEntity?) {
        val dao = entry.dao ?: return
        try {
            if (failure == null) dao.deleteRefreshFailure(name) else dao.setRefreshFailure(failure)
        } catch (e: Exception) {
            if (!isStorageFailure(e)) throw e
            logStorageFailure(e)
        }
    }

    private fun backOff(entry: Entry): Duration {
        val doublings = (entry.failures - 1).coerceIn(0, LONGEST_DOUBLINGS)
        return FIRST_BACK_OFF.multipliedBy(1L shl doublings).coerceAtMost(entry.longest)
    }

    private companion object {
        /**
         * Enough doublings of a minute to pass a day, the longest back-off of any name, kept small
         * so the shift cannot overflow.
         */
        const val LONGEST_DOUBLINGS = 11
    }
}

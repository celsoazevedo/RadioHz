package com.celsoazevedo.radiohz.data

import android.database.SQLException
import androidx.room.withTransaction
import com.celsoazevedo.radiohz.data.api.BadResponseException
import com.celsoazevedo.radiohz.data.api.IcecastList
import com.celsoazevedo.radiohz.data.api.failureOf
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.db.ReferenceDao
import com.celsoazevedo.radiohz.data.db.RefreshTimeEntity
import com.celsoazevedo.radiohz.data.model.IcecastStatus
import com.celsoazevedo.radiohz.data.model.IcecastUpdate
import com.celsoazevedo.radiohz.data.model.Settings
import java.io.IOException
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** How long the list is kept before it is downloaded again, for each choice of Update the list. */
internal val IcecastUpdate.interval: Duration
    get() =
        when (this) {
            IcecastUpdate.EveryWeek -> Duration.ofDays(7)
            IcecastUpdate.EveryTwoWeeks -> Duration.ofDays(14)
            IcecastUpdate.EveryMonth -> Duration.ofDays(30)
        }

/**
 * The longest wait after failed automatic updates of the Icecast directory's list (docs/data.md,
 * numbers): a day, as the list is large and its server run by volunteers.
 */
internal val LONGEST_ICECAST_BACK_OFF: Duration = Duration.ofDays(1)

/**
 * The Icecast directory's list in the database (docs/data.md, the Icecast directory), and the only
 * code that writes it. An update downloads the whole list, then replaces the stored one in one
 * transaction and refreshes the Icecast copies the list still has; it runs in [scope], so that it
 * finishes when what started it has gone, and one runs at a time. Automatic updates are backed off
 * after a failure, and the user's Update is their Retry, by [gate], as a list's refreshes are; its
 * back-off is longer, and kept across processes ([keptBackOffs]).
 *
 * @param settings The settings: the switch, the interval and Only on Wi-Fi.
 * @param online Whether the phone is online, at once and on each change.
 * @param unmetered Whether the phone's network is not metered, at once and on each change, while
 *   collected.
 */
internal class RoomIcecastRepository(
    private val database: RadioHzDatabase,
    private val list: IcecastList,
    private val gate: RefreshGate,
    private val settings: Flow<Settings>,
    private val online: Flow<Boolean>,
    private val unmetered: Flow<Boolean>,
    private val scope: CoroutineScope,
    private val now: () -> Instant,
) : IcecastRepository {
    private val dao = database.icecastDao()
    private val references = database.referenceDao()

    /** The update running or last run; a new one starts only once it has ended. */
    private var update: Deferred<Outcome>? = null

    /**
     * When the database cannot say when the list was stored, as with damage found, it has not been.
     */
    override val status: Flow<IcecastStatus> =
        combine(references.refreshTimeFlow(REFRESH_NAME), gate.status(REFRESH_NAME)) { at, run ->
                IcecastStatus(updatedAt = at, updating = run == RefreshStatus.Running)
            }
            .distinctUntilChanged()
            .catch {
                if (!isStorageFailure(it)) throw it
                emit(IcecastStatus())
            }

    @OptIn(ExperimentalCoroutinesApi::class)
    override suspend fun keepUpdated() {
        settings
            .map { Choice(it.icecastDirectory, it.icecastUpdate.interval, it.icecastWifiOnly) }
            .distinctUntilChanged()
            .flatMapLatest { choice ->
                when {
                    !choice.on -> flowOf(choice to false)
                    choice.wifiOnly ->
                        combine(online, unmetered) { online, unmetered ->
                            choice to (online && unmetered)
                        }
                    else -> online.map { choice to it }
                }
            }
            .distinctUntilChanged()
            .collectLatest { (choice, usable) ->
                try {
                    when {
                        !choice.on -> switchedOff()
                        usable -> update(Trigger.Automatic, choice.interval).await()
                        choice.wifiOnly -> DebugLog.add("icecast: waiting for Wi-Fi")
                        else -> DebugLog.add("icecast: waiting for a network")
                    }
                } catch (e: SQLException) {
                    if (!isStorageFailure(e)) throw e
                    // The database failed this try, as storage can (docs/data.md, damage to each
                    // store): the list stays as it was, and the next change tries again.
                }
            }
    }

    override suspend fun updateNow(): Boolean {
        val choice = settings.first()
        if (!choice.icecastDirectory) return false
        return update(Trigger.Retry, choice.icecastUpdate.interval).await() == Outcome.Fetched
    }

    /**
     * The update to wait for: the one running, or a new one by [trigger], which an automatic update
     * skips while the list stored is younger than [interval]. A time ahead of the clock is not
     * within it (docs/data.md, times).
     */
    private fun update(trigger: Trigger, interval: Duration): Deferred<Outcome> =
        synchronized(this) {
            update?.takeIf { it.isActive }
                ?: scope
                    .async {
                        gate
                            .run(
                                REFRESH_NAME,
                                trigger,
                                isFresh = {
                                    val at = references.refreshTime(REFRESH_NAME)
                                    at != null && within(at, now(), interval)
                                },
                            ) {
                                store()
                            }
                            .also { DebugLog.add("icecast: update ended, $trigger: $it") }
                    }
                    .also { update = it }
        }

    /**
     * Downloads the list and replaces the stored one with it, in one transaction, giving each
     * Icecast copy whose stream address it still has the entry's name, format and bitrate. A list
     * with no entry is a failure, so that it never replaces the stored one.
     */
    private suspend fun store() {
        val entries =
            try {
                list.entries()
            } catch (e: IOException) {
                DebugLog.add("icecast: download failed: ${failureOf(e)}")
                throw e
            }
        DebugLog.add("icecast: list downloaded, ${counted(entries.size, "entry", "entries")}")
        if (entries.isEmpty()) throw BadResponseException("No entries")
        database.withTransaction {
            dao.deleteEntries()
            dao.insertEntries(entries)
            dao.refreshCopies()
            references.setRefreshTime(RefreshTimeEntity(REFRESH_NAME, now()))
        }
    }

    /** Ends an update that runs, deletes the list and ends its back-off, when the switch is off. */
    private suspend fun switchedOff() {
        synchronized(this) { update }?.cancelAndJoin()
        deleteList()
        gate.endBackOff(REFRESH_NAME)
    }

    /**
     * Deletes the list, its text index and when it was stored, for the switch going off and for
     * Clear cache (docs/data.md, clear cache); with the switch on, the next check downloads it
     * again. An update that runs is left to finish. Nothing is written when there is nothing to
     * delete.
     */
    suspend fun deleteList() {
        if (!dao.hasEntries() && references.refreshTime(REFRESH_NAME) == null) return
        database.withTransaction {
            dao.deleteEntries()
            references.deleteRefreshTime(REFRESH_NAME)
        }
    }

    /** What the settings ask of the list. */
    private data class Choice(val on: Boolean, val interval: Duration, val wifiOnly: Boolean)

    companion object {
        /** The list's name for the refresh gate, in `refresh_times` and in `refresh_failures`. */
        const val REFRESH_NAME = "icecast"

        /**
         * The list's back-off for the refresh gate: up to [LONGEST_ICECAST_BACK_OFF], its failures
         * kept in [dao], so that a new process waits out a back-off that runs.
         */
        internal fun keptBackOffs(dao: ReferenceDao) =
            KeptBackOffs(dao, mapOf(REFRESH_NAME to LONGEST_ICECAST_BACK_OFF))
    }
}

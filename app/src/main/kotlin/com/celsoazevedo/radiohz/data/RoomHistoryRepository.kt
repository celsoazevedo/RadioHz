package com.celsoazevedo.radiohz.data

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.map
import androidx.room.withTransaction
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.db.SessionEntity
import com.celsoazevedo.radiohz.data.db.SessionRow
import com.celsoazevedo.radiohz.data.db.TrackEntity
import com.celsoazevedo.radiohz.data.db.TrackRow
import com.celsoazevedo.radiohz.data.model.Session
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.data.model.Track
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Returning to a station within this time continues its last session (docs/data.md, history). */
internal val CONTINUATION_WINDOW: Duration = Duration.ofMinutes(5)

/**
 * Whether sound that starts at [at] on the station of a session that ended at [endedAt] goes on
 * with that session (docs/data.md, history). The one rule for it: History shows an ended session as
 * in progress by it too (docs/features/history.md, the session in progress).
 */
internal fun continuesSession(endedAt: Instant, at: Instant): Boolean =
    within(endedAt, at, CONTINUATION_WINDOW, inclusive = true)

/** Sessions shorter than this are dropped. */
internal val SHORTEST_SESSION: Duration = Duration.ofSeconds(30)

/**
 * Whether a session that started at [startedAt] and ended at [endedAt] is kept, not dropped as too
 * short (docs/data.md, history). The one rule for a listen that counts: the play of a station is
 * reported by it too (docs/data.md, play reports). An end before the start, as after the clock was
 * set back, is not short.
 */
internal fun sessionIsKept(startedAt: Instant, endedAt: Instant): Boolean =
    !within(startedAt, endedAt, SHORTEST_SESSION)

/** Rows read from the database per page of a long list. */
internal const val ROWS_PER_PAGE = 50

/**
 * The most IDs one delete names: under the 999 variables SQLite allows a statement on Android 10
 * (SQLITE_MAX_VARIABLE_NUMBER before SQLite 3.32).
 */
internal const val IDS_PER_STATEMENT = 900

/**
 * Paging that reads one page of [size] rows at a time, the first page included, with placeholders:
 * every row of the list has its place, loaded or not. Each change to the rows makes Room read the
 * list again from where the user is, a row number counted from the top of the whole list; only with
 * placeholders does the screen count rows the same way, so the user keeps their place.
 *
 * When the screen asks for a row more than three pages beyond the rows read, as when it restores a
 * place far down, Paging reads the list again at that row (a jump), which Room's paging source
 * supports with placeholders: one count and the pages there, not every page on the way. Three pages
 * is more than any screen shows, and Paging reads a page ahead of the user, so scrolling never
 * jumps.
 */
internal fun onePageAtATime(size: Int) =
    PagingConfig(
        pageSize = size,
        initialLoadSize = size,
        enablePlaceholders = true,
        jumpThreshold = 3 * size,
    )

/**
 * History in the database, with the rules of docs/data.md (history). Creating it starts, in
 * [scope], the start-up work of ending the sessions a killed app left in progress; every write
 * waits for that first, so a session the player starts in this process is never mistaken for one
 * left over.
 *
 * @param deleteSearches Deletes the stored searches ([StationLists.deleteSearches]), which
 *   [clearSessions] does with the sessions; tests of history alone leave it out.
 * @param stationInUse The station in use ([DataGraph.stationInUse]): the one the player has loaded
 *   or, from before its row is read, one chosen. A write for a session that no longer exists starts
 *   a new session on it.
 */
internal class RoomHistoryRepository(
    private val database: RadioHzDatabase,
    scope: CoroutineScope,
    private val deleteSearches: suspend () -> Unit = {},
    private val stationInUse: () -> String?,
) : HistoryRepository {
    private val dao = database.historyDao()

    private val leftoversEnded = scope.launch { endSessionsInProgress() }

    /**
     * Returns once the start-up work has ended. For tests only, which write sessions themselves and
     * would otherwise have the work end the ones in progress (docs/testing.md).
     */
    internal suspend fun awaitStartUpWork() = leftoversEnded.join()

    override fun sessions(): Flow<PagingData<Session>> =
        paged({ dao.sessions() }, SessionRow::toModel)

    override fun session(id: Long): Flow<Session?> = dao.session(id).map { it?.toModel() }

    override fun sessionTracks(sessionId: Long): Flow<PagingData<Track>> =
        paged({ dao.sessionTracks(sessionId) }, TrackRow::toModel)

    override fun tracks(stationId: String?): Flow<PagingData<Track>> =
        paged(
            { if (stationId == null) dao.tracks() else dao.stationTracks(stationId) },
            TrackRow::toModel,
        )

    override suspend fun clearSessions() {
        leftoversEnded.join()
        database.withTransaction {
            dao.deleteEndedSessions()
            database.favouriteDao().keepPlayedAtOfSessionsLeft()
            database.clearPlayReports()
        }
        deleteSearches()
    }

    override suspend fun clearTracks() = database.withTransaction {
        dao.deleteTracks()
        deleteUnusedStations()
    }

    override suspend fun endedSessionIds(): List<Long> {
        leftoversEnded.join()
        return dao.endedSessionIds()
    }

    override suspend fun trackIds(stationId: String?): List<Long> =
        if (stationId == null) dao.trackIds() else dao.stationTrackIds(stationId)

    override suspend fun deleteSessions(ids: Collection<Long>) {
        leftoversEnded.join()
        database.withTransaction {
            val stations =
                ids.chunked(IDS_PER_STATEMENT).flatMap { dao.endedSessionStations(it) }.distinct()
            ids.chunked(IDS_PER_STATEMENT).forEach { dao.deleteEndedSessions(it) }
            stations.chunked(IDS_PER_STATEMENT).forEach {
                database.favouriteDao().keepPlayedAtOfSessionsLeft(it)
            }
            deleteUnusedStations()
        }
    }

    override suspend fun deleteTracks(ids: Collection<Long>) = database.withTransaction {
        ids.chunked(IDS_PER_STATEMENT).forEach { dao.deleteTracks(it) }
        deleteUnusedStations()
    }

    override suspend fun deleteOlderThan(cutoff: Instant) {
        leftoversEnded.join()
        // The tracks first, so that deleting their sessions has none of them to unlink.
        database.withTransaction {
            dao.deleteTracksBefore(cutoff)
            dao.deleteSessionsEndedBefore(cutoff)
            database.favouriteDao().keepPlayedAtOfSessionsLeft(cutoff)
        }
    }

    override suspend fun startSession(stationId: String, at: Instant): StartedSession {
        leftoversEnded.join()
        return database.withTransaction {
            val last = dao.lastSession(stationId)
            val started =
                if (last != null && continuesSession(last.endedAt ?: last.lastHeardAt, at)) {
                    dao.continueSession(last.id, at)
                    StartedSession(last.id, isNew = false)
                } else {
                    StartedSession(newSession(stationId, at), isNew = true)
                }
            database.favouriteDao().setPlayedAt(stationId, at)
            started
        }
    }

    override suspend fun heard(sessionId: Long, at: Instant): Long {
        leftoversEnded.join()
        return database.withTransaction {
            if (dao.sessionEntity(sessionId) == null) {
                return@withTransaction stationInUse()?.let { newSession(it, at) } ?: sessionId
            }
            dao.setLastHeard(sessionId, at)
            sessionId
        }
    }

    override suspend fun endSession(sessionId: Long, at: Instant) {
        leftoversEnded.join()
        database.withTransaction {
            val session = dao.sessionEntity(sessionId) ?: return@withTransaction
            when {
                // The clock went back since it started: its last-heard time is the end it has.
                at < session.startedAt -> dao.endSession(sessionId, session.lastHeardAt)
                !sessionIsKept(session.startedAt, at) -> dao.deleteSession(sessionId)
                else -> dao.endSession(sessionId, at)
            }
        }
    }

    override suspend fun addTrack(sessionId: Long, at: Instant, song: Song): Long {
        leftoversEnded.join()
        return database.withTransaction {
            val session = dao.sessionEntity(sessionId)
            val stationId = session?.stationId ?: stationInUse() ?: return@withTransaction sessionId
            val id = session?.id ?: newSession(stationId, at)
            // Checked, cleared of the station's own parts and split here too, for the station whose
            // track it is, so text from a stream never reaches the database as sent.
            val station = database.stationDao().stationEntity(stationId)
            val checked =
                songOf(song.text, station?.name.orEmpty(), station?.homepage.orEmpty())
                    ?: return@withTransaction id
            dao.markSentSongInfo(id)
            if (dao.lastTrack(stationId)?.text == checked.text) return@withTransaction id
            dao.insertTrack(
                TrackEntity(0, stationId, id, at, checked.text, checked.artist, checked.title),
            )
            id
        }
    }

    /**
     * Ends every session in progress at its last-heard time, or drops it if that makes it shorter
     * than [SHORTEST_SESSION]: at start-up, for sessions a killed app left, and after an import.
     */
    suspend fun endSessionsInProgress() = database.withTransaction {
        dao.deleteShortSessionsInProgress(SHORTEST_SESSION.toMillis())
        dao.endSessionsInProgressAtLastHeard()
    }

    /**
     * Deletes the stations nothing refers to any more, but the station in use (docs/data.md, the
     * station copy).
     */
    private suspend fun deleteUnusedStations() =
        database.stationDao().deleteUnusedStations(stationInUse())

    private suspend fun newSession(stationId: String, at: Instant): Long =
        dao.insertSession(SessionEntity(0, stationId, at, null, at, sentSongInfo = false))

    private fun <Row : Any, Item : Any> paged(
        source: () -> PagingSource<Int, Row>,
        toModel: (Row) -> Item,
    ): Flow<PagingData<Item>> =
        Pager(onePageAtATime(ROWS_PER_PAGE), null, source).flow.map { page -> page.map(toModel) }
}

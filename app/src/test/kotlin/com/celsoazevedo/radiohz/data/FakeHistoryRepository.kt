package com.celsoazevedo.radiohz.data

import androidx.paging.PagingData
import com.celsoazevedo.radiohz.data.model.Favourite
import com.celsoazevedo.radiohz.data.model.Session
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.Track
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.gate
import com.celsoazevedo.radiohz.testing.pagedList
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Listening sessions and tracks, in memory, with the history rules of docs/data.md applied to the
 * player's writes: continuing within 5 minutes, dropping sessions under 30 seconds, ignoring blank
 * and repeated songs, never counting a negative gap as inside a window, and starting a new session
 * for a write whose session no longer exists. Sessions are of stations stored in [stations];
 * [startSession] sets a favourite's last-played time in [favourites], and deleting sessions brings
 * it in step with the sessions left.
 *
 * A test fills it with [put], or drives it through the player's writes with times it chooses, and
 * shows Loading or Error through [reads].
 */
class FakeHistoryRepository(
    private val stations: FakeStationRepository = FakeStationRepository(),
    private val favourites: FakeFavouriteRepository? = null,
) : HistoryRepository {
    private data class SessionRow(
        val id: Long,
        val station: Station,
        val startedAt: Instant,
        val endedAt: Instant?,
        val lastHeardAt: Instant,
        val sentSongInfo: Boolean,
    )

    private data class TrackRow(
        val id: Long,
        val station: Station,
        val sessionId: Long?,
        val playedAt: Instant,
        val song: Song,
    )

    private data class Rows(
        val sessions: List<SessionRow> = emptyList(),
        val tracks: List<TrackRow> = emptyList(),
    )

    private val rows = MutableStateFlow(Rows())
    private val lock = Any()
    private var nextSessionId = 1L
    private var nextTrackId = 1L

    /**
     * The station of every session there has been, so that a write for a session that no longer
     * exists starts its new session on the same station.
     */
    private val stationOfSession = mutableMapOf<Long, Station>()

    /** How reads answer: [Reads.Hang] for Loading, [Reads.Fail] for Error. */
    val reads = MutableStateFlow(Reads.Answer)

    /**
     * Adds [session] with its songs, [tracks], newest first or in any order; its song count must
     * match. Its station is stored, and its tracks read back with that station's name. Tracks of a
     * session that Clear listening history deleted are added by putting the session, then calling
     * [clearSessions].
     */
    fun put(session: Session, tracks: List<Track> = emptyList()) {
        require(session.songCount == tracks.size) {
            "Session ${session.id} counts ${session.songCount} songs but was given ${tracks.size}"
        }
        stations.put(session.station)
        synchronized(lock) {
            stationOfSession[session.id] = session.station
            nextSessionId = maxOf(nextSessionId, session.id + 1)
            nextTrackId = maxOf(nextTrackId, (tracks.maxOfOrNull { it.id } ?: 0) + 1)
            val row =
                SessionRow(
                    session.id,
                    session.station,
                    session.startedAt,
                    session.endedAt,
                    session.endedAt ?: session.startedAt,
                    session.sentSongInfo,
                )
            val trackRows = tracks.map {
                TrackRow(it.id, session.station, session.id, it.playedAt, it.song)
            }
            rows.value =
                rows.value.let {
                    it.copy(sessions = it.sessions + row, tracks = it.tracks + trackRows)
                }
        }
    }

    /** The IDs of the stations a session or track refers to, for the other fakes. */
    val stationIds: Set<String>
        get() =
            rows.value.let { rows ->
                (rows.sessions.map { it.station.id } + rows.tracks.map { it.station.id }).toSet()
            }

    override fun sessions(): Flow<PagingData<Session>> =
        pagedList(
            rows.map { rows ->
                rows.sessions
                    .sortedWith(
                        compareByDescending<SessionRow> { it.startedAt }.thenByDescending { it.id },
                    )
                    .map { rows.toSession(it) }
            },
            reads,
        )

    override fun session(id: Long): Flow<Session?> =
        reads.gate(
            rows
                .map { rows -> rows.sessions.find { it.id == id }?.let { rows.toSession(it) } }
                .distinctUntilChanged(),
        )

    override fun sessionTracks(sessionId: Long): Flow<PagingData<Track>> =
        pagedList(
            rows.map { rows -> rows.tracks.filter { it.sessionId == sessionId }.toTracks() },
            reads,
        )

    override fun tracks(stationId: String?): Flow<PagingData<Track>> =
        pagedList(
            rows.map { rows ->
                rows.tracks.filter { stationId == null || it.station.id == stationId }.toTracks()
            },
            reads,
        )

    override suspend fun clearSessions() {
        synchronized(lock) {
            val kept = rows.value.sessions.filter { it.endedAt == null }
            val keptIds = kept.map { it.id }.toSet()
            rows.value =
                Rows(
                    sessions = kept,
                    tracks =
                        rows.value.tracks.map {
                            if (it.sessionId in keptIds) it else it.copy(sessionId = null)
                        },
                )
        }
        followSessionsLeft { true }
    }

    override suspend fun clearTracks() {
        synchronized(lock) { rows.value = rows.value.copy(tracks = emptyList()) }
    }

    override suspend fun endedSessionIds(): List<Long> =
        rows.value.sessions.filter { it.endedAt != null }.map { it.id }

    override suspend fun trackIds(stationId: String?): List<Long> =
        rows.value.tracks.filter { stationId == null || it.station.id == stationId }.map { it.id }

    override suspend fun deleteSessions(ids: Collection<Long>) {
        val stationsOfGone =
            synchronized(lock) {
                val gone = rows.value.sessions.filter { it.endedAt != null && it.id in ids }
                val goneIds = gone.map { it.id }.toSet()
                rows.value =
                    Rows(
                        sessions = rows.value.sessions - gone.toSet(),
                        tracks =
                            rows.value.tracks.map {
                                if (it.sessionId in goneIds) it.copy(sessionId = null) else it
                            },
                    )
                gone.map { it.station.id }.toSet()
            }
        followSessionsLeft { it.station.id in stationsOfGone }
    }

    override suspend fun deleteTracks(ids: Collection<Long>) {
        synchronized(lock) {
            val gone = ids.toSet()
            rows.value = rows.value.copy(tracks = rows.value.tracks.filter { it.id !in gone })
        }
    }

    override suspend fun deleteOlderThan(cutoff: Instant) {
        synchronized(lock) {
            val gone =
                rows.value.sessions.filter { it.endedAt != null && it.endedAt < cutoff }.toSet()
            rows.value =
                Rows(
                    sessions = rows.value.sessions - gone,
                    tracks = rows.value.tracks.filter { it.playedAt >= cutoff },
                )
        }
        followSessionsLeft { it.playedAt?.let { played -> played < cutoff } == true }
    }

    /**
     * Gives each favourite [affected] picks the start of its station's latest session left, never
     * later than the time it had, or none (HistoryRepository.clearSessions).
     */
    private fun followSessionsLeft(affected: (Favourite) -> Boolean) {
        val favourites = favourites ?: return
        val sessions = rows.value.sessions
        favourites.current.filter(affected).forEach { favourite ->
            val station = favourite.station.id
            val latest = sessions.filter { it.station.id == station }.maxOfOrNull { it.startedAt }
            val played = favourite.playedAt
            favourites.markPlayed(
                favourite.station.id,
                if (played == null || latest == null) null else minOf(played, latest),
            )
        }
    }

    override suspend fun startSession(stationId: String, at: Instant): StartedSession {
        val station =
            checkNotNull(stations.storedOrNull(stationId)) {
                "Station $stationId is not stored: put it in FakeStationRepository first"
            }
        val started =
            synchronized(lock) {
                val last =
                    rows.value.sessions
                        .filter { it.station.id == stationId }
                        .maxWithOrNull(compareBy<SessionRow> { it.startedAt }.thenBy { it.id })
                if (
                    last != null &&
                        within(last.endedAt ?: last.lastHeardAt, at, CONTINUATION_WINDOW, true)
                ) {
                    replace(last.copy(endedAt = null, lastHeardAt = at))
                    StartedSession(last.id, isNew = false)
                } else {
                    StartedSession(newSession(station, at), isNew = true)
                }
            }
        favourites?.markPlayed(stationId, at)
        return started
    }

    override suspend fun heard(sessionId: Long, at: Instant): Long =
        synchronized(lock) {
            val id = existingOrNew(sessionId, at)
            val session = rows.value.sessions.first { it.id == id }
            // The last-heard time never moves back.
            replace(session.copy(lastHeardAt = maxOf(session.lastHeardAt, at)))
            id
        }

    override suspend fun endSession(sessionId: Long, at: Instant) {
        synchronized(lock) {
            val session = rows.value.sessions.find { it.id == sessionId } ?: return
            if (at < session.startedAt) {
                replace(session.copy(endedAt = session.lastHeardAt))
            } else if (within(session.startedAt, at, SHORTEST_SESSION, false)) {
                rows.value =
                    Rows(
                        sessions = rows.value.sessions - session,
                        tracks =
                            rows.value.tracks.map {
                                if (it.sessionId == sessionId) it.copy(sessionId = null) else it
                            },
                    )
            } else {
                replace(session.copy(endedAt = at, lastHeardAt = at))
            }
        }
    }

    override suspend fun addTrack(sessionId: Long, at: Instant, song: Song): Long =
        synchronized(lock) {
            val id = existingOrNew(sessionId, at)
            if (song.text.isBlank()) return id
            val session = rows.value.sessions.first { it.id == id }
            replace(session.copy(sentSongInfo = true))
            val last =
                rows.value.tracks
                    .filter { it.station.id == session.station.id }
                    .maxWithOrNull(compareBy<TrackRow> { it.playedAt }.thenBy { it.id })
            if (last?.song?.text == song.text) return id
            val track = TrackRow(nextTrackId++, session.station, id, at, song)
            rows.value = rows.value.copy(tracks = rows.value.tracks + track)
            id
        }

    /** [sessionId] if it still exists, otherwise a new session on its station. Holds [lock]. */
    private fun existingOrNew(sessionId: Long, at: Instant): Long {
        if (rows.value.sessions.any { it.id == sessionId }) return sessionId
        val station =
            checkNotNull(stationOfSession[sessionId]) { "No session $sessionId was ever started" }
        return newSession(station, at)
    }

    /** Starts a session in progress on [station] at [at]. Holds [lock]. */
    private fun newSession(station: Station, at: Instant): Long {
        val id = nextSessionId++
        stationOfSession[id] = station
        val row =
            SessionRow(
                id,
                station,
                startedAt = at,
                endedAt = null,
                lastHeardAt = at,
                sentSongInfo = false,
            )
        rows.value = rows.value.copy(sessions = rows.value.sessions + row)
        return id
    }

    /** Replaces the session with [session]'s ID by [session]. Holds [lock]. */
    private fun replace(session: SessionRow) {
        rows.value =
            rows.value.copy(
                sessions = rows.value.sessions.map { if (it.id == session.id) session else it },
            )
    }

    private fun Rows.toSession(row: SessionRow) =
        Session(
            id = row.id,
            station = row.station,
            startedAt = row.startedAt,
            endedAt = row.endedAt,
            songCount = tracks.count { it.sessionId == row.id },
            sentSongInfo = row.sentSongInfo,
        )

    private fun List<TrackRow>.toTracks() =
        sortedWith(compareByDescending<TrackRow> { it.playedAt }.thenByDescending { it.id }).map {
            Track(it.id, it.playedAt, it.song, it.station.name)
        }
}

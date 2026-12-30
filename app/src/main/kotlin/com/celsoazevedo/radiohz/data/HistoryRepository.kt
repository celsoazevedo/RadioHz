package com.celsoazevedo.radiohz.data

import androidx.paging.PagingData
import com.celsoazevedo.radiohz.data.model.Session
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.data.model.Track
import java.time.Instant
import kotlinx.coroutines.flow.Flow

/**
 * Listening sessions and tracks. The screens read; the player writes, and the rules of docs/data.md
 * (history) are applied here, so the player only reports what happened. The player's writes never
 * fail because the user cleared or imported history meanwhile. A session left in progress by a
 * killed app is ended at its last-heard time when the app next starts.
 */
interface HistoryRepository {
    /** Sessions, newest first, a page at a time. */
    fun sessions(): Flow<PagingData<Session>>

    /** The session with [id], for the session detail; null once it no longer exists. */
    fun session(id: Long): Flow<Session?>

    /** The songs of the session with [sessionId], newest first, a page at a time. */
    fun sessionTracks(sessionId: Long): Flow<PagingData<Track>>

    /** Every song heard, newest first, or only those heard on [stationId]; a page at a time. */
    fun tracks(stationId: String?): Flow<PagingData<Track>>

    /**
     * Deletes every session except the one in progress. Tracks are kept. Each favourite's
     * last-played time follows the sessions left, as with every delete of sessions: the start of
     * its station's latest session left, never later than it was, or none (docs/data.md, history).
     * The searches stored as lists go too, and the stations to report as played (docs/data.md, play
     * reports).
     */
    suspend fun clearSessions()

    /**
     * Deletes every track, then the stations nothing else refers to, but the station in use
     * (docs/data.md, the station copy). Sessions are kept.
     */
    suspend fun clearTracks()

    /** The IDs of every session but the one in progress: those [deleteSessions] can delete. */
    suspend fun endedSessionIds(): List<Long>

    /** The IDs of every track, or of those heard on [stationId], as [tracks] lists them. */
    suspend fun trackIds(stationId: String?): List<Long>

    /**
     * Deletes the sessions with [ids], however many, but never the one in progress, then the
     * stations nothing else refers to, as [clearTracks] does. Their tracks are kept, and the
     * favourites' last-played times follow, as with [clearSessions]. An ID that no longer exists is
     * passed over.
     */
    suspend fun deleteSessions(ids: Collection<Long>)

    /**
     * Deletes the tracks with [ids], however many, then the stations nothing else refers to, as
     * [clearTracks] does. An ID that no longer exists is passed over.
     */
    suspend fun deleteTracks(ids: Collection<Long>)

    /**
     * Keep history (docs/data.md, retention): deletes the sessions that ended before [cutoff],
     * never the one in progress, and the tracks heard before it. The favourites last played before
     * it follow the sessions left, as with [clearSessions].
     */
    suspend fun deleteOlderThan(cutoff: Instant)

    /**
     * Called by the player when sound starts on [stationId]. Continues the station's last session
     * if it ended from 0 to 5 minutes before [at], otherwise starts a new one, and marks it in
     * progress. Also sets the station's last-played time if it is a favourite. Returns the session
     * and whether it is new or continued.
     */
    suspend fun startSession(stationId: String, at: Instant): StartedSession

    /**
     * Called by the player about once a minute while sound plays, and records [at] as the session's
     * last-heard time, unless the one recorded is later. Returns the ID of the session the sound
     * belongs to from now on: [sessionId], or, when that one no longer exists because an import
     * replaced history, a new session's on the station the player has loaded
     * ([DataGraph.stationInUse]). A new session started here sends no play report.
     */
    suspend fun heard(sessionId: Long, at: Instant): Long

    /**
     * Called by the player when sound stops. Ends the session at [at]; drops it if it lasted from 0
     * up to 30 seconds, and ends it at its last-heard time if [at] is before its start. Does
     * nothing when the session no longer exists.
     */
    suspend fun endSession(sessionId: Long, at: Instant)

    /**
     * Called by the player when a title has stayed for 60 seconds of the stream's sound, with [at]
     * the time its sound played. Song information that is not blank marks the session as one whose
     * station sent some. The track is ignored when blank or when its text repeats the station's
     * last stored track. Returns the session ID to use from now on, as [heard] does; a new session
     * started here starts at [at].
     */
    suspend fun addTrack(sessionId: Long, at: Instant, song: Song): Long
}

/** The session that sound now belongs to; [isNew] is false when an earlier one continues. */
data class StartedSession(val id: Long, val isNew: Boolean)

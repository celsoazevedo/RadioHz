package com.celsoazevedo.radiohz.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/**
 * Whole-table reads and writes for backup export and import. Export reads each table in pages
 * ordered by key, so it never holds a whole table in memory; import writes rows in batches, since a
 * database call for each of 100,000 rows costs a phone far more than the rows themselves.
 */
@Dao
interface BackupDao {
    /**
     * The stations to back up, after [after] by ID: every station the user added, with [own]; and
     * those the favourites refer to, with [favourites], the sessions, with [history], and the
     * tracks, with [tracks].
     */
    @Query(STATIONS_TO_BACK_UP)
    suspend fun stations(
        after: String,
        limit: Int,
        own: Boolean,
        favourites: Boolean,
        history: Boolean,
        tracks: Boolean,
    ): List<StationEntity>

    /** How many stations a backup of the same choices as [stations] holds. */
    @Query(STATIONS_COUNT)
    suspend fun stationCount(
        own: Boolean,
        favourites: Boolean,
        history: Boolean,
        tracks: Boolean,
    ): Long

    /** How many records of each type with a count the phone has. */
    @Query(COUNTS) suspend fun counts(): BackupCounts

    /** The favourites after [position] and [stationId], in "Your order". */
    @Query(FAVOURITES_TO_BACK_UP)
    suspend fun favourites(position: Int, stationId: String, limit: Int): List<FavouriteEntity>

    @Query("SELECT * FROM sessions WHERE id > :after ORDER BY id LIMIT :limit")
    suspend fun sessions(after: Long, limit: Int): List<SessionEntity>

    @Query("SELECT * FROM tracks WHERE id > :after ORDER BY id LIMIT :limit")
    suspend fun tracks(after: Long, limit: Int): List<TrackEntity>

    @Query("DELETE FROM favourites") suspend fun deleteFavourites()

    /**
     * Adds each of [stations] whose ID no row has; an existing row is left as it is. Gives each new
     * row's rowid, or -1 where a row had the ID, in the order of [stations].
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertStations(stations: List<StationEntity>): List<Long>

    /** Adds favourites; a second one for the same station is skipped. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertFavourites(favourites: List<FavouriteEntity>)

    /** Adds sessions, giving each new ID in the order of [sessions]. */
    @Insert suspend fun insertSessions(sessions: List<SessionEntity>): List<Long>

    @Insert suspend fun insertTracks(tracks: List<TrackEntity>)

    companion object {
        const val FAVOURITES_TO_BACK_UP =
            "SELECT * FROM favourites WHERE (position, station_id) > (:position, :stationId) " +
                "ORDER BY position, station_id LIMIT :limit"

        /**
         * A station a backup holds: one the user added, with `:own`, or one a favourite, a session
         * or a track names, with `:favourites`, `:history` or `:tracks`.
         */
        private const val BACKED_UP =
            "((:own AND source = '${StoredSource.OWN}') " +
                "OR (:favourites AND " +
                "EXISTS (SELECT 1 FROM favourites WHERE station_id = stations.id)) " +
                "OR (:history AND EXISTS (SELECT 1 FROM sessions WHERE station_id = stations.id)) " +
                "OR (:tracks AND EXISTS (SELECT 1 FROM tracks WHERE station_id = stations.id)))"

        const val STATIONS_TO_BACK_UP =
            "SELECT * FROM stations WHERE id > :after AND $BACKED_UP ORDER BY id LIMIT :limit"

        const val STATIONS_COUNT = "SELECT COUNT(*) FROM stations WHERE $BACKED_UP"

        const val COUNTS =
            "SELECT (SELECT COUNT(*) FROM stations WHERE source = '${StoredSource.OWN}') " +
                "AS own_stations, (SELECT COUNT(*) FROM favourites) AS favourites, " +
                "(SELECT COUNT(*) FROM sessions) AS sessions, " +
                "(SELECT COUNT(*) FROM tracks) AS tracks"
    }
}

/**
 * How many records of each type with a count the phone has: the stations the user added
 * ([ownStations]), the [favourites], the [sessions] and the [tracks].
 */
data class BackupCounts(
    @ColumnInfo(name = "own_stations") val ownStations: Int,
    val favourites: Int,
    val sessions: Int,
    val tracks: Int,
)

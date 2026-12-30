package com.celsoazevedo.radiohz.data.image

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Query
import androidx.room.Upsert
import com.celsoazevedo.radiohz.data.db.StationDao
import java.time.Instant
import kotlinx.coroutines.flow.Flow

/**
 * The logo store's records. A favourite's logo is one whose address is the `favicon` of a station
 * that has a favourite, as shown, with the user's edit of it; the eviction and clearing queries
 * leave those out. The SQL of each query that is not a look-up by key is a constant, so the
 * query-plan test runs exactly what runs here.
 */
@Dao
interface LogoDao {
    @Query("SELECT * FROM logos WHERE url = :url") suspend fun get(url: String): LogoEntity?

    @Upsert suspend fun upsert(logo: LogoEntity)

    @Query("UPDATE logos SET used_at = :usedAt WHERE url = :url")
    suspend fun touch(url: String, usedAt: Instant)

    /** Notes when the last download of the logo at [url] failed, null for not since it came. */
    @Query("UPDATE logos SET failed_at = :failedAt WHERE url = :url")
    suspend fun setFailedAt(url: String, failedAt: Instant?)

    @Delete suspend fun delete(logos: List<LogoEntity>)

    /** The bytes of every stored logo, favourites' included. */
    @Query(USED_BYTES) fun usedBytes(): Flow<Long>

    /** The bytes of every stored logo, favourites' included, read once. */
    @Query(USED_BYTES) suspend fun totalBytes(): Long

    /** Every record with a stored file. */
    @Query(STORED) suspend fun stored(): List<LogoEntity>

    /** The first [limit] stored logos that the size limit may remove, least recently used first. */
    @Query(EVICTABLE) suspend fun evictable(limit: Int): List<LogoEntity>

    @Query(EVICTABLE_BYTES) suspend fun evictableBytes(): Long

    /** What Clear cache removes: every record except favourites' stored logos. */
    @Query(CLEARABLE) suspend fun clearable(): List<LogoEntity>

    /**
     * Removes failure records from before [before], past the retry wait, and from after [now],
     * ahead of the clock, which count as past it too: they mean nothing.
     */
    @Query(DELETE_PAST_FAILURES) suspend fun deletePastFailures(before: Instant, now: Instant)

    companion object {
        /** The addresses of favourites' logos as shown, the user's where they edited it. */
        private const val FAVOURITE_LOGOS =
            "SELECT ${StationDao.SHOWN_FAVICON} FROM favourites f " +
                "JOIN stations s ON s.id = f.station_id ${StationDao.EDITS}"

        const val USED_BYTES = "SELECT COALESCE(SUM(bytes), 0) FROM logos"

        const val STORED = "SELECT * FROM logos WHERE bytes > 0"

        const val EVICTABLE =
            "SELECT * FROM logos WHERE bytes > 0 AND url NOT IN ($FAVOURITE_LOGOS) " +
                "ORDER BY used_at LIMIT :limit"

        const val EVICTABLE_BYTES =
            "SELECT COALESCE(SUM(bytes), 0) FROM logos WHERE url NOT IN ($FAVOURITE_LOGOS)"

        const val CLEARABLE = "SELECT * FROM logos WHERE bytes = 0 OR url NOT IN ($FAVOURITE_LOGOS)"

        const val DELETE_PAST_FAILURES =
            "DELETE FROM logos WHERE bytes = 0 AND (failed_at < :before OR failed_at > :now)"
    }
}

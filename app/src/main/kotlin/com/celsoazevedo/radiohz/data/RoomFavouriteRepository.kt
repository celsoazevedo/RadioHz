package com.celsoazevedo.radiohz.data

import androidx.room.withTransaction
import com.celsoazevedo.radiohz.data.api.MAX_IDS_PER_REQUEST
import com.celsoazevedo.radiohz.data.api.RadioBrowserApi
import com.celsoazevedo.radiohz.data.api.failureOf
import com.celsoazevedo.radiohz.data.db.FavouriteEntity
import com.celsoazevedo.radiohz.data.db.FavouriteRow
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.db.RefreshTimeEntity
import com.celsoazevedo.radiohz.data.db.StationEntity
import com.celsoazevedo.radiohz.data.model.Favourite
import com.celsoazevedo.radiohz.data.model.FavouritesSort
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** The shortest time between two favourites re-checks (docs/data.md, numbers). */
internal val RECHECK_INTERVAL: Duration = Duration.ofDays(1)

/**
 * The favourites in the database. "Your order" is kept dense: positions run from 0 without gaps, so
 * a favourite's position is its index in that order.
 */
internal class RoomFavouriteRepository(
    private val database: RadioHzDatabase,
    private val api: RadioBrowserApi,
    private val stationInUse: () -> String? = { null },
    private val now: () -> Instant,
) : FavouriteRepository {
    private val dao = database.favouriteDao()

    /**
     * The rows of the stations of the favourites removed in this process, as their sources have
     * them, by ID. The favourite [remove] returns shows its station with the user's edit, which
     * Undo must never write into the station's own row ([restore]).
     */
    private val removedRows = ConcurrentHashMap<String, StationEntity>()

    override fun favourites(sort: FavouritesSort): Flow<List<Favourite>> =
        rows(sort).map { rows -> rows.map(FavouriteRow::toModel) }

    override val ids: Flow<Set<String>> = dao.ids().map { it.toSet() }

    override suspend fun any(): Boolean = dao.any()

    /** An Icecast entry a search shows is copied into the stations first (docs/data.md). */
    override suspend fun add(stationId: String) = database.withTransaction {
        database.stationDao().copyIcecastEntry(stationId)
        dao.add(stationId, now())
    }

    override suspend fun remove(stationId: String): Favourite? = database.withTransaction {
        val removed = dao.favourite(stationId) ?: return@withTransaction null
        val stations = database.stationDao()
        stations.stationEntity(stationId)?.let { removedRows[stationId] = it }
        dao.delete(stationId)
        dao.shift(from = removed.position + 1, by = -1)
        stations.deleteIfUnused(stationId, spare = stationInUse())
        removed.toModel()
    }

    override suspend fun restore(favourite: Favourite) = database.withTransaction {
        val id = favourite.station.id
        // Removing it deleted the station's row if nothing else needed it, and Clear cache may
        // have since, once the user's edit of it, which spares it, was gone too: the row goes back
        // as its source had it.
        val row = removedRows.remove(id) ?: favourite.station.toEntity()
        database.stationDao().insertIfAbsent(row)
        if (dao.favourite(id) != null) return@withTransaction
        val position = favourite.position.coerceIn(0, dao.count())
        dao.shift(from = position, by = 1)
        dao.insert(FavouriteEntity(id, position, favourite.addedAt, favourite.playedAt))
    }

    override suspend fun move(stationId: String, toIndex: Int, sort: FavouritesSort) =
        database.withTransaction {
            val shown = idsIn(sort)
            val from = shown.indexOf(stationId)
            if (from < 0) return@withTransaction
            val to = toIndex.coerceIn(0, shown.lastIndex)
            val order = shown.toMutableList().apply { add(to, removeAt(from)) }
            // In "Your order" only the places between the two indexes change.
            val changed =
                if (sort == FavouritesSort.YourOrder) minOf(from, to)..maxOf(from, to)
                else order.indices
            for (index in changed) dao.setPosition(order[index], index)
        }

    /**
     * Updates the stored station of every favourite that is radio-browser's from radio-browser,
     * [MAX_IDS_PER_REQUEST] at a time, at most once every [RECHECK_INTERVAL] (docs/data.md,
     * favourites re-check). A saved station's ID is never sent. A favourite missing from the reply
     * has left the directory; it is kept as it is, and still plays. When a request fails the rest
     * wait for the next time the app is opened.
     */
    suspend fun recheck() {
        val references = database.referenceDao()
        val last = references.refreshTime(RECHECK_NAME)
        if (last != null && within(last, now(), RECHECK_INTERVAL)) return
        val ids = dao.radioBrowserIdsInYourOrder()
        // In counts only: which stations the user likes stays out of the log.
        var found = 0
        try {
            for (batch in ids.chunked(MAX_IDS_PER_REQUEST)) {
                val stations = api.stationsById(batch)
                database.storeFromRadioBrowser(stations)
                found += stations.size
            }
        } catch (e: IOException) {
            DebugLog.add("radio-browser: favourites re-check failed: ${failureOf(e)}")
            return
        }
        DebugLog.add("radio-browser: favourites re-checked, $found of ${ids.size} found")
        references.setRefreshTime(RefreshTimeEntity(RECHECK_NAME, now()))
    }

    private fun rows(sort: FavouritesSort): Flow<List<FavouriteRow>> =
        when (sort) {
            FavouritesSort.YourOrder -> dao.inYourOrder()
            FavouritesSort.Name -> dao.byName()
            FavouritesSort.RecentlyPlayed -> dao.recentlyPlayed()
            FavouritesSort.RecentlyAdded -> dao.recentlyAdded()
        }

    private suspend fun idsIn(sort: FavouritesSort): List<String> =
        when (sort) {
            FavouritesSort.YourOrder -> dao.idsInYourOrder()
            FavouritesSort.Name -> dao.idsByName()
            FavouritesSort.RecentlyPlayed -> dao.idsRecentlyPlayed()
            FavouritesSort.RecentlyAdded -> dao.idsRecentlyAdded()
        }

    private companion object {
        /** The `refresh_times` row that holds when favourites were last re-checked. */
        const val RECHECK_NAME = "favourites"
    }
}

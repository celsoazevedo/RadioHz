package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.model.Favourite
import com.celsoazevedo.radiohz.data.model.FavouritesSort
import kotlinx.coroutines.flow.Flow

/**
 * The user's favourites. They are re-checked against radio-browser at most once a day when the app
 * opens (docs/data.md); that runs inside the repository.
 */
interface FavouriteRepository {
    /**
     * The favourites in [sort], as one list: not paged, so reorder mode can move rows in memory
     * (5,000 favourites are a few megabytes).
     */
    fun favourites(sort: FavouritesSort): Flow<List<Favourite>>

    /** The IDs of every favourite station: the hearts, and the count on the Favourites page. */
    val ids: Flow<Set<String>>

    /**
     * Whether there is at least one favourite now, which the Automatic start page follows as the
     * app opens: one quick question, however many favourites there are, and nothing kept watching.
     */
    suspend fun any(): Boolean

    /**
     * Adds the stored station with [stationId] at the end of "Your order". An Icecast directory
     * entry, as a search shows it, is first copied into the stations as an Icecast station.
     */
    suspend fun add(stationId: String)

    /**
     * Removes [stationId] from favourites, with its station's row when nothing else refers to it
     * and it is not the station in use (docs/data.md, the station copy), and returns what was
     * removed, for Undo, which writes the row back; null if none.
     */
    suspend fun remove(stationId: String): Favourite?

    /**
     * Puts a removed favourite back at its old place, with its old times (Undo). If Clear cache
     * deleted the station's row meanwhile, the row is written back from [Favourite.station] first,
     * as its source had it: never with the user's edit of it, which [Favourite.station] shows
     * (docs/data.md, station edits).
     */
    suspend fun restore(favourite: Favourite)

    /**
     * Moves [stationId] to [toIndex] in the list as shown under [sort]. Under any sort other than
     * "Your order", "Your order" first becomes the order shown; the result is saved as "Your
     * order".
     */
    suspend fun move(stationId: String, toIndex: Int, sort: FavouritesSort)
}

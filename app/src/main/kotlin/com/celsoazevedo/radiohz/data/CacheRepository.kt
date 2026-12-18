package com.celsoazevedo.radiohz.data

import kotlinx.coroutines.flow.Flow

/** Settings › Clear cache (docs/data.md, clear cache): the one cache entry point screens get. */
interface CacheRepository {
    /** The space used: the bytes of the stored logos. Cached list rows are not counted. */
    val usedBytes: Flow<Long>

    /**
     * Deletes cached lists, search results, the languages, the countries with stations and logos,
     * except favourites' logos, then the stations nothing refers to any more. Each list is fetched
     * again when next read, at once if it is read now; each logo is fetched again when next shown,
     * at once if it shows now. Never deletes a station that a favourite, session, track or
     * recording still needs, or the station in use ([DataGraph.stationInUse]). Also forgets the
     * server names found, so that the next request looks them up again, and deletes the Icecast
     * directory's list, which is downloaded again by its own rules while its switch is on.
     */
    suspend fun clear()
}

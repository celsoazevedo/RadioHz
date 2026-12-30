package com.celsoazevedo.radiohz.data

import androidx.paging.PagingData
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.RadioBrowserDetails
import com.celsoazevedo.radiohz.data.model.Station
import kotlinx.coroutines.flow.Flow

/**
 * Station lists and single stations. Screens read from the database only; radio-browser only
 * updates it, under the rules and numbers in docs/data.md.
 */
interface StationRepository {
    /**
     * The full list for [list], a page at a time, from the database. Collecting it opens the list:
     * a list older than 24 hours is refreshed in the background, and scrolling past the saved rows
     * fetches the next page. The remote mediator's load states give the list's state: a refresh
     * that is loading with no rows is [ListState.Loading]; a finished list with no rows is
     * [ListState.Empty]; rows are [ListState.Showing], with `refreshFailed` while the mediator's
     * refresh is in error, or else `nextPageFailed` while its next page, or the source's, is; an
     * error with no rows is [ListState.Error]. Retry is the paged items' own retry, at most once
     * every 30 seconds per list. A list deleted while it is collected, as by Clear cache, is opened
     * again as new. A read the database fails is an error, never a failure of the flow
     * (docs/data.md, damage to each store).
     */
    fun stations(list: ListKey): Flow<PagingData<Station>>

    /**
     * The first stations of [list], up to the home section length (8), for a home section.
     * Collecting it opens the list, as [stations] does. A read the database fails is
     * [ListState.Error], and the flow ends there.
     */
    fun section(list: ListKey): Flow<ListState<List<Station>>>

    /**
     * Keeps [list], a home section, fresh while its page is shown, until cancelled: its page calls
     * this each time it shows, and the list is checked at once and again each time the phone comes
     * back online, never while it is offline. A check fetches the list in the background when its
     * saved copy is missing or no longer fresh, under the back-off (docs/data.md, refreshing).
     */
    suspend fun keepFresh(list: ListKey)

    /** Fetches [list] again for the Retry of a home section, at most once every 30 seconds. */
    suspend fun retry(list: ListKey)

    /**
     * Copies the Icecast directory's entry with the station ID [stationId], as a search shows it,
     * into the stations as an Icecast station, unless the phone has a station with that ID already,
     * before it is played or added to the favourites (docs/data.md, the Icecast directory). Does
     * nothing for any other ID.
     */
    suspend fun copyIcecastEntry(stationId: String)

    /** The stored station with [id], or null if the app does not know it. Never fetches. */
    fun station(id: String): Flow<Station?>

    /**
     * Has a play of [stationId] reported to radio-browser: puts it on the list of stations to
     * report, once however often it is played, which is sent together at most once a day, unless
     * the user switched play reports off (docs/data.md, play reports). Nothing is reported of a
     * saved station or one the phone does not have. Returns at once; the list is written in the
     * background.
     */
    fun reportPlay(stationId: String)

    /**
     * Fetches the station with [stationId] once and updates the stored copy, after a failed play.
     */
    suspend fun refreshStation(stationId: String)

    /**
     * The fields the app does not store of the station with [stationId], fetched from radio-browser
     * each time it is called, for the station's details page, and never stored. Null for a saved
     * station or one the phone does not have, about which nothing is sent, and when the request
     * fails, the phone is offline or the directory no longer has the station.
     */
    suspend fun radioBrowserDetails(stationId: String): RadioBrowserDetails?
}

package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.model.Favourite
import com.celsoazevedo.radiohz.data.model.FavouritesSort
import com.celsoazevedo.radiohz.testing.ReadFailure
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.gate
import java.text.Collator
import java.time.Instant
import java.util.Locale
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/**
 * The favourites, in memory, with the four sorts, reorder, and remove and restore for Undo. They
 * are stations from [stations], which [add] needs and [restore] writes back. A test fills them with
 * [put], sets [now] for the time [add] records, and shows Loading or Error through [reads].
 *
 * Where the interface says nothing, the fake chooses: adding a favourite again changes nothing,
 * adding a station that is not stored fails the test, and ties in a sort keep "Your order".
 */
class FakeFavouriteRepository(
    private val stations: FakeStationRepository = FakeStationRepository(),
) : FavouriteRepository {
    /** In "Your order"; each favourite's position is its index. */
    private val ordered = MutableStateFlow<List<Favourite>>(emptyList())

    /** How reads answer: [Reads.Hang] for Loading, [Reads.Fail] for Error. */
    val reads = MutableStateFlow(Reads.Answer)

    /** The time [add] records as the time added. */
    var now: Instant = SampleData.NOW

    /**
     * Replaces the favourites with [favourites], in "Your order" whatever their positions say, and
     * stores their stations. Their times are kept.
     */
    fun put(favourites: List<Favourite>) {
        stations.put(*favourites.map { it.station }.toTypedArray())
        ordered.value = favourites.renumbered()
    }

    /**
     * Sets the last-played time of [stationId], or none, if it is a favourite (HistoryRepository
     * does).
     */
    fun markPlayed(stationId: String, at: Instant?) {
        ordered.update { list ->
            list.map { if (it.station.id == stationId) it.copy(playedAt = at) else it }
        }
    }

    /** Every favourite, in "Your order", for the other fakes. */
    val current: List<Favourite>
        get() = ordered.value

    override fun favourites(sort: FavouritesSort): Flow<List<Favourite>> =
        reads.gate(ordered.map { it.sortedBy(sort) })

    override val ids: Flow<Set<String>> =
        reads.gate(ordered.map { list -> list.map { it.station.id }.toSet() })

    override suspend fun any(): Boolean {
        if (reads.first { it != Reads.Hang } == Reads.Fail) throw ReadFailure()
        return ordered.value.isNotEmpty()
    }

    override suspend fun add(stationId: String) {
        stations.copyIcecastEntry(stationId)
        val station =
            checkNotNull(stations.storedOrNull(stationId)) {
                "Station $stationId is not stored: put it in FakeStationRepository first"
            }
        ordered.update { list ->
            if (list.any { it.station.id == stationId }) list
            else list + Favourite(station, list.size, addedAt = now, playedAt = null)
        }
    }

    override suspend fun remove(stationId: String): Favourite? {
        val removed = ordered.value.find { it.station.id == stationId } ?: return null
        ordered.update { list -> list.filter { it.station.id != stationId }.renumbered() }
        return removed
    }

    override suspend fun restore(favourite: Favourite) {
        stations.put(favourite.station)
        ordered.update { list ->
            val others = list.filter { it.station.id != favourite.station.id }
            val at = favourite.position.coerceIn(0, others.size)
            (others.take(at) + favourite + others.drop(at)).renumbered()
        }
    }

    override suspend fun move(stationId: String, toIndex: Int, sort: FavouritesSort) {
        ordered.update { list ->
            val shown = list.sortedBy(sort).toMutableList()
            val from = shown.indexOfFirst { it.station.id == stationId }
            if (from < 0) return@update list
            val moved = shown.removeAt(from)
            shown.add(toIndex.coerceIn(0, shown.size), moved)
            shown.renumbered()
        }
    }

    private fun List<Favourite>.renumbered() = mapIndexed { index, it -> it.copy(position = index) }

    private fun List<Favourite>.sortedBy(sort: FavouritesSort): List<Favourite> =
        when (sort) {
            FavouritesSort.YourOrder -> this
            FavouritesSort.Name -> sortedWith(compareBy(NAMES) { it.station.name })
            // Played ones newest first, then those never played.
            FavouritesSort.RecentlyPlayed ->
                sortedWith(compareBy(nullsLast(reverseOrder())) { it.playedAt })
            FavouritesSort.RecentlyAdded -> sortedByDescending { it.addedAt }
        }

    private companion object {
        /**
         * Names compare as people read them, ignoring case, as the database's UNICODE collation.
         */
        val NAMES: Collator =
            Collator.getInstance(Locale.ROOT).apply { strength = Collator.SECONDARY }
    }
}

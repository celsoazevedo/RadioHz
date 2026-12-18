package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.image.FakeLogoStore
import com.celsoazevedo.radiohz.data.model.IcecastStatus
import kotlinx.coroutines.flow.Flow

/**
 * Clear cache, over the other fakes: [clear] deletes every list in [stations], then every stored
 * station whose ID is not in [needed], and clears [logos]. [needed] gives the stations a favourite,
 * session, track or recording refers to, and the station in use; TestAppGraph wires it to its
 * fakes. The space used is the logo store's. It also deletes the list of [icecast], when given.
 */
class FakeCacheRepository(
    private val stations: FakeStationRepository = FakeStationRepository(),
    private val logos: FakeLogoStore = FakeLogoStore(),
    private val icecast: FakeIcecastRepository? = null,
    private val needed: () -> Set<String> = { emptySet() },
) : CacheRepository {
    /** How many times [clear] was called. */
    var clears = 0
        private set

    override val usedBytes: Flow<Long> = logos.usedBytes

    override suspend fun clear() {
        clears++
        stations.clearLists()
        val kept = needed()
        stations.storedIds.filter { it !in kept }.forEach(stations::remove)
        logos.clear()
        icecast?.status?.value = IcecastStatus()
    }
}

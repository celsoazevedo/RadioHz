package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.api.ServerList
import com.celsoazevedo.radiohz.data.image.LogoStore
import kotlinx.coroutines.flow.Flow

/**
 * Clear cache (docs/data.md, clear cache): cached lists, the languages and the countries with
 * stations, the server names found, the Icecast directory's list and the logo store. [icecast] and
 * [logos] are read when used, since each is built by its own part of the graph.
 */
internal class RoomCacheRepository(
    private val lists: StationLists,
    private val references: RoomReferenceRepository,
    private val servers: ServerList,
    private val icecast: () -> RoomIcecastRepository,
    private val logos: () -> LogoStore,
) : CacheRepository {
    override val usedBytes: Flow<Long>
        get() = logos().usedBytes

    override suspend fun clear() {
        lists.deleteAll()
        references.deleteLists()
        servers.forget()
        icecast().deleteList()
        logos().clear()
    }
}

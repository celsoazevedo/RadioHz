package com.celsoazevedo.radiohz.data

import android.database.sqlite.SQLiteDatabaseCorruptException
import android.graphics.ImageDecoder
import com.celsoazevedo.radiohz.data.image.OWN_LOGO_PREFIX
import com.celsoazevedo.radiohz.data.image.isOwnLogo
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.data.validation.TextCap
import com.celsoazevedo.radiohz.data.validation.cleanText
import com.celsoazevedo.radiohz.data.validation.webAddressOrNull
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

/**
 * The stations the user added, in memory, kept among [stored]'s stations as the real ones are among
 * the database's, and added to [favourites]. A test sets [inUse] for the station the player has
 * loaded, and [logoFails] for an image that cannot be used; [logosKept] counts the images kept.
 */
class FakeOwnStationRepository(
    private val stored: FakeStationRepository = FakeStationRepository(),
    private val favourites: FakeFavouriteRepository = FakeFavouriteRepository(stored),
) : OwnStationRepository {
    /** The station the player has loaded, which [delete] refuses. */
    var inUse: String? = null

    /** Whether [keepLogo] fails, as with an image Android cannot decode. */
    var logoFails = false

    /** How many images [keepLogo] has kept. */
    var logosKept = 0
        private set

    /** Whether the stations cannot be read, as in a damaged database. */
    @Volatile var unreadable = false

    override val stations: Flow<List<Station>> =
        stored.stored
            .onStart { if (unreadable) throw SQLiteDatabaseCorruptException() }
            .map { all ->
                all.filter { it.source == StationSource.Own }.sortedBy { it.name.lowercase() }
            }

    override suspend fun sameAddress(streamAddress: String, except: String?): List<Station> {
        val address = address(streamAddress)
        if (address.isEmpty()) return emptyList()
        return (stations.first() + favourites.current.map { it.station })
            .distinctBy { it.id }
            .filter { it.id != except && (it.url == address || it.urlResolved == address) }
            .sortedBy { it.name.lowercase() }
    }

    override suspend fun add(
        name: String,
        streamAddress: String,
        logo: String,
        website: String,
    ): String {
        val id = UUID.randomUUID().toString()
        stored.put(station(id, name, streamAddress, logo, website))
        favourites.add(id)
        return id
    }

    override suspend fun update(
        id: String,
        name: String,
        streamAddress: String,
        logo: String,
        website: String,
    ) {
        if (stored.storedOrNull(id)?.source != StationSource.Own) return
        stored.put(station(id, name, streamAddress, logo, website))
    }

    override suspend fun delete(id: String): Boolean {
        if (inUse == id) return false
        if (stored.storedOrNull(id)?.source != StationSource.Own) return true
        favourites.remove(id)
        stored.remove(id)
        return true
    }

    override suspend fun keepLogo(image: ImageDecoder.Source): String {
        if (logoFails) throw IOException("Not an image")
        logosKept++
        return OWN_LOGO_PREFIX + logosKept.toString().padStart(64, '0')
    }

    private fun station(
        id: String,
        name: String,
        streamAddress: String,
        logo: String,
        website: String,
    ) =
        Station(
            id = id,
            name = cleanText(name, TextCap.StationName),
            url = address(streamAddress),
            urlResolved = "",
            homepage = address(website),
            favicon = if (isOwnLogo(logo)) logo else address(logo),
            tags = "",
            countryCode = "",
            state = "",
            codec = "",
            bitrate = 0,
            hls = false,
            source = StationSource.Own,
        )

    private fun address(raw: String) = webAddressOrNull(raw)?.toString().orEmpty()
}

package com.celsoazevedo.radiohz.data

import android.graphics.ImageDecoder
import androidx.room.withTransaction
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.db.StationEntity
import com.celsoazevedo.radiohz.data.db.StoredSource
import com.celsoazevedo.radiohz.data.image.OwnLogos
import com.celsoazevedo.radiohz.data.image.isOwnLogo
import com.celsoazevedo.radiohz.data.image.ownLogo
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.validation.TextCap
import com.celsoazevedo.radiohz.data.validation.cleanText
import com.celsoazevedo.radiohz.data.validation.webAddress
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * The stations the user added, in the database, with their logos from the phone in [ownLogos].
 * [stationInUse] is the station the player has loaded (DataGraph.stationInUse), which is not
 * deleted under it.
 */
internal class RoomOwnStationRepository(
    private val database: RadioHzDatabase,
    private val ownLogos: OwnLogos,
    private val now: () -> Instant,
    private val stationInUse: () -> String?,
) : OwnStationRepository {
    private val stationDao = database.stationDao()

    override val stations: Flow<List<Station>> =
        stationDao.ownStations().map { rows -> rows.map(StationEntity::toModel) }

    override suspend fun sameAddress(streamAddress: String, except: String?): List<Station> {
        val address = webAddress(streamAddress)
        if (address.isEmpty()) return emptyList()
        return stationDao.ownOrFavouriteAt(address, except).map(StationEntity::toModel)
    }

    override suspend fun add(
        name: String,
        streamAddress: String,
        logo: String,
        website: String,
    ): String {
        val station = entity(UUID.randomUUID().toString(), name, streamAddress, logo, website)
        database.withTransaction {
            stationDao.upsert(listOf(station))
            database.favouriteDao().add(station.id, now())
        }
        return station.id
    }

    override suspend fun update(
        id: String,
        name: String,
        streamAddress: String,
        logo: String,
        website: String,
    ) = database.withTransaction {
        // Only a station the user added is changed here.
        val stored = stationDao.stationEntity(id)
        if (stored?.source == StoredSource.OWN) {
            stationDao.upsert(listOf(entity(id, name, streamAddress, logo, website)))
        }
    }

    override suspend fun delete(id: String): Boolean = database.withTransaction {
        if (stationInUse() == id) return@withTransaction false
        val stored = stationDao.stationEntity(id)
        if (stored?.source != StoredSource.OWN) return@withTransaction true
        val favourites = database.favouriteDao()
        favourites.favourite(id)?.let {
            favourites.delete(id)
            favourites.shift(from = it.position + 1, by = -1)
        }
        val history = database.historyDao()
        history.deleteStationTracks(id)
        history.deleteStationSessions(id)
        val recordings = database.recordingDao()
        recordings.deleteStationRecordings(id)
        recordings.deleteConversion(id)
        database.alarmDao().deleteStationAlarms(id)
        stationDao.deleteOwn(id)
        true
    }

    override suspend fun keepLogo(image: ImageDecoder.Source): String =
        ownLogos.store(withContext(Dispatchers.IO) { ownLogo(image) })

    /** A station the user added, its text and addresses checked as any station's are. */
    private fun entity(
        id: String,
        name: String,
        streamAddress: String,
        logo: String,
        website: String,
    ) =
        StationEntity(
            id = id,
            name = cleanText(name, TextCap.StationName),
            url = webAddress(streamAddress),
            urlResolved = "",
            homepage = webAddress(website),
            favicon = if (isOwnLogo(logo)) logo else webAddress(logo),
            tags = "",
            countryCode = "",
            state = "",
            codec = "",
            bitrate = 0,
            hls = false,
            source = StoredSource.OWN,
        )
}

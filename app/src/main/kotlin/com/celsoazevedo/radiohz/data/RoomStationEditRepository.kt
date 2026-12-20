package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.model.EditedStation
import com.celsoazevedo.radiohz.data.model.StationEdit
import kotlinx.coroutines.flow.Flow

/** The user's edits of stations, in the database (docs/data.md, station edits). */
internal class RoomStationEditRepository(private val database: RadioHzDatabase) :
    StationEditRepository {
    override fun station(stationId: String): Flow<EditedStation?> = TODO()

    override suspend fun save(stationId: String, name: String, logo: String, website: String) {
        TODO()
    }

    override suspend fun reset(stationId: String): StationEdit? = TODO()

    override suspend fun restore(edit: StationEdit) {
        TODO()
    }
}

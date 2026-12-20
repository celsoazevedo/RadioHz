package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.model.Station

class FakeStationEditRepositoryTest : StationEditRepositoryContract() {
    private val stations = FakeStationRepository()

    override val repository: StationEditRepository = FakeStationEditRepository(stations)

    override suspend fun givenStored(vararg stations: Station) = this.stations.put(*stations)
}

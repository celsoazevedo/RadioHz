package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.testing.SampleData
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class FakeRecordingIndexTest : RecordingIndexContract() {
    private val stations = FakeStationRepository()
    private val fake = FakeRecordingIndex(stations)

    override val index: RecordingIndex = fake

    override suspend fun givenStored(vararg stations: Station) = this.stations.put(*stations)

    @Test
    fun putGivesTheRecordingsNewestFirstAndStoresTheirStations() = runTest {
        fake.put(*SampleData.recordings.reversed().toTypedArray())

        assertEquals(SampleData.recordings, fake.recordings.first())
        assertEquals(SampleData.longName, stations.station(SampleData.longName.id).first())
    }

    @Test
    fun keepsTheFileNameTheRecorderLastGave() = runTest {
        stations.put(SampleData.harbourJazz)
        val id =
            fake.add(
                SampleData.harbourJazz.id,
                SampleData.NOW,
                RecordingFormat.Mp3,
                RecordingPlace.Phone,
                "external_primary",
                "content://media/1",
                "a.mp3",
            )

        fake.update(id, 1.minutes, 1, "content://media/1", "a (1).mp3", inProgress = false)

        assertEquals("a (1).mp3", fake.fileName(id))
    }
}

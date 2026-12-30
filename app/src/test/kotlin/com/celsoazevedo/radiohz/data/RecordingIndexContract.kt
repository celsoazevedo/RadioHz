package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.data.model.SourceFormat
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.StationConversion
import com.celsoazevedo.radiohz.testing.SampleData
import java.time.Duration as JavaDuration
import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * What the Recordings screen and the recorder rely on from the recordings index
 * ([RecordingRepository] and [RecordingIndex]): their KDoc and docs/playback.md, index. Written
 * once, run against the fake and the real index (docs/testing.md, contract tests). Each test starts
 * from no recordings.
 */
abstract class RecordingIndexContract {
    protected abstract val index: RecordingIndex

    /** Stores [stations] as rows the app knows. */
    protected abstract suspend fun givenStored(vararg stations: Station)

    private val station = SampleData.harbourJazz
    private val earlier = SampleData.NOW
    private val later = SampleData.NOW.plus(JavaDuration.ofHours(1))

    @Test
    fun startsWithNoRecordings() = runTest {
        assertEquals(emptyList<Recording>(), index.recordings.first())
    }

    @Test
    fun aNewRecordingIsInProgressWithNothingWrittenYet() = runTest {
        givenStored(station)

        val id =
            index.add(
                station.id,
                earlier,
                RecordingFormat.Aac,
                RecordingPlace.SdCard,
                SD_CARD,
                URI_1,
                "20261206-1830_Harbour_Jazz.aac",
            )

        assertEquals(
            listOf(
                Recording(
                    id,
                    station,
                    earlier,
                    Duration.ZERO,
                    0,
                    RecordingFormat.Aac,
                    URI_1,
                    "20261206-1830_Harbour_Jazz.aac",
                    inProgress = true,
                    place = RecordingPlace.SdCard,
                    volume = SD_CARD,
                ),
            ),
            index.recordings.first { it.isNotEmpty() },
        )
    }

    @Test
    fun updatesShowWhileRecordingAndWhenItEnds() = runTest {
        givenStored(station)
        val id = phoneRecording(station, earlier, URI_1, "a.mp3")

        index.update(id, 1.minutes, 960_000, URI_1, "a.mp3", inProgress = true)
        assertEquals(
            1.minutes,
            index.recordings.first { it.single().duration > Duration.ZERO }.single().duration,
        )

        index.update(id, 2.minutes, 1_920_000, URI_2, "a (1).mp3", inProgress = false)
        val ended = index.recordings.first { !it.single().inProgress }.single()
        assertEquals(2.minutes, ended.duration)
        assertEquals(1_920_000L, ended.sizeBytes)
        // A file renamed as it is published, in a chosen folder, has a new address.
        assertEquals(URI_2, ended.uri)
    }

    @Test
    fun recordingsAreNewestFirstIncludingTheOneInProgress() = runTest {
        givenStored(station, SampleData.meadowTalk)
        val saved = phoneRecording(station, earlier, URI_1, "a.mp3")
        index.update(saved, 1.minutes, 960_000, URI_1, "a.mp3", inProgress = false)
        val inProgress = phoneRecording(SampleData.meadowTalk, later, URI_2, "b.aac")

        assertEquals(
            listOf(inProgress, saved),
            index.recordings.first { it.size == 2 }.map { it.id },
        )
    }

    @Test
    fun removeDropsOnlyThatRow() = runTest {
        givenStored(station)
        val first = phoneRecording(station, earlier, URI_1, "a.mp3")
        val second = phoneRecording(station, later, URI_2, "b.mp3")

        index.remove(first)

        assertEquals(listOf(second), index.recordings.first { it.size == 1 }.map { it.id })
    }

    @Test
    fun aConvertedRecordingKeepsTheFormatItWasConvertedFrom() = runTest {
        givenStored(station)
        val copy = phoneRecording(station, earlier, URI_1, "a.mp3")
        val converted =
            index.add(
                station.id,
                later,
                RecordingFormat.Opus,
                RecordingPlace.Phone,
                "external_primary",
                URI_2,
                "b.opus",
                convertedFrom = SourceFormat.AacPlus,
            )

        val recordings = index.recordings.first { it.size == 2 }.associateBy { it.id }

        assertEquals(null, recordings.getValue(copy).convertedFrom)
        assertEquals(SourceFormat.AacPlus, recordings.getValue(converted).convertedFrom)
    }

    @Test
    fun startsWithNoConversions() = runTest {
        assertEquals(emptyList<StationConversion>(), index.conversions())
    }

    /** One record per station, each save in place of the last, every station's read at once. */
    @Test
    fun aConversionIsKeptPerStationInPlaceOfTheLast() = runTest {
        val first = StationConversion(station.id, changedAt = earlier, changeMessages = 1)
        val other = StationConversion(SampleData.meadowTalk.id, conversionMessages = 1)
        index.saveConversion(first)
        index.saveConversion(other)

        index.saveConversion(first.copy(changedAt = later, changeMessages = 2))

        assertEquals(
            setOf(first.copy(changedAt = later, changeMessages = 2), other),
            index.conversions().toSet(),
        )
        assertEquals(2, index.conversions().size)
    }

    @Test
    fun clearingTheConversionsForgetsEveryStations() = runTest {
        index.saveConversion(StationConversion(station.id, changedAt = earlier, changeMessages = 1))
        index.saveConversion(StationConversion(SampleData.meadowTalk.id, conversionMessages = 1))

        index.clearConversions()

        assertEquals(emptyList<StationConversion>(), index.conversions())
    }

    /** Adds a recording of [station] in progress on the phone, started [at]. */
    private suspend fun phoneRecording(station: Station, at: Instant, uri: String, name: String) =
        index.add(
            station.id,
            at,
            RecordingFormat.Mp3,
            RecordingPlace.Phone,
            "external_primary",
            uri,
            name,
        )

    private companion object {
        const val URI_1 = "content://media/external/audio/media/1"
        const val URI_2 = "content://media/external/audio/media/2"
        const val SD_CARD = "1a2b-3c4d"
    }
}

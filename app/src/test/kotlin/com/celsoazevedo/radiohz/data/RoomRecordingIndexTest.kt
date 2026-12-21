package com.celsoazevedo.radiohz.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.data.model.SourceFormat
import com.celsoazevedo.radiohz.data.model.StationConversion
import java.time.Instant
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** docs/playback.md, index: the rows of the recordings the app made. */
@RunWith(AndroidJUnit4::class)
class RoomRecordingIndexTest {
    private val database = inMemoryDatabase()
    private val index = RoomRecordingIndex(database)
    private val start = Instant.parse("2026-12-06T21:14:00Z")

    @After fun close() = database.close()

    @Test
    fun theRecorderAddsUpdatesAndRemovesRows() = runTest {
        database.stationDao().upsert(listOf(stationRow(1)))
        val id =
            index.add(
                testStationId(1),
                start,
                RecordingFormat.Aac,
                RecordingPlace.Folder,
                "1a2b-3c4d",
                URI,
                "20261206-2114_Station_1.aac",
            )

        index.update(
            id,
            1234.milliseconds,
            5000,
            RENAMED,
            "20261206-2114_Station_1 (1).aac",
            inProgress = false,
        )

        assertEquals(
            listOf(
                Recording(
                    id,
                    stationRow(1).toModel(),
                    start,
                    1234.milliseconds,
                    5000,
                    RecordingFormat.Aac,
                    RENAMED,
                    "20261206-2114_Station_1 (1).aac",
                    false,
                    RecordingPlace.Folder,
                    "1a2b-3c4d",
                ),
            ),
            index.recordings.first(),
        )
        val row =
            database.openHelper.readableDatabase
                .query("SELECT format, file_name, place FROM recordings")
                .use {
                    it.moveToFirst()
                    listOf(it.getString(0), it.getString(1), it.getString(2))
                }
        assertEquals(listOf("aac", "20261206-2114_Station_1 (1).aac", "folder"), row)

        index.remove(id)
        assertEquals(emptyList<Recording>(), index.recordings.first())
    }

    @Test
    fun theFormatIsStoredAsMp3OrAac() = runTest {
        database.stationDao().upsert(listOf(stationRow(1)))
        index.add(
            testStationId(1),
            start,
            RecordingFormat.Mp3,
            RecordingPlace.Phone,
            "external_primary",
            URI,
            "a.mp3",
        )

        assertEquals(RecordingFormat.Mp3, index.recordings.first().single().format)
        assertEquals(0.seconds, index.recordings.first().single().duration)
    }

    /**
     * The format a recording was converted from is stored as text, never as a name in the code, and
     * a value the app does not know reads as none.
     */
    @Test
    fun theFormatConvertedFromIsStoredAsText() = runTest {
        database.stationDao().upsert(listOf(stationRow(1)))
        for (format in SourceFormat.entries) {
            index.add(
                testStationId(1),
                start,
                RecordingFormat.Opus,
                RecordingPlace.Phone,
                "external_primary",
                URI,
                "a.opus",
                convertedFrom = format,
            )
        }
        val stored =
            database.openHelper.readableDatabase
                .query("SELECT converted_from FROM recordings ORDER BY id")
                .use { buildList { while (it.moveToNext()) add(it.getString(0)) } }

        assertEquals(listOf("mp3", "aac", "aac_plus", "vorbis", "opus", "flac", "other"), stored)
        assertEquals(
            SourceFormat.entries,
            index.recordings.first().sortedBy { it.id }.map { it.convertedFrom },
        )

        database.openHelper.writableDatabase.execSQL(
            "UPDATE recordings SET converted_from = 'alac'",
        )

        assertEquals(
            List(SourceFormat.entries.size) { null },
            index.recordings.first().map { it.convertedFrom },
        )
    }

    /**
     * What is learned of a station's recordings is kept by its ID alone: for a station with no row,
     * and when the sweep that Clear cache and pruning run deletes the station's row.
     */
    @Test
    fun aConversionIsKeptWithoutItsStationsRow() = runTest {
        database.stationDao().upsert(listOf(stationRow(1)))
        val swept = StationConversion(testStationId(1), changesFormat = true, changeMessages = 2)
        val never = StationConversion(testStationId(2), conversionMessages = 1)
        index.saveConversion(swept)
        index.saveConversion(never)

        database.stationDao().deleteUnusedStations(null, null)

        assertEquals(null, database.stationDao().stationEntity(testStationId(1)))
        assertEquals(setOf(swept, never), index.conversions().toSet())
    }

    /**
     * docs/data.md, the station copy: removing a recording's row deletes its station's row with it
     * when nothing else refers to it, but never the station in use, nor one another recording
     * refers to, nor what was learned of its recordings.
     */
    @Test
    fun removingARecordingDeletesItsStationWhenNothingElseNeedsIt() = runTest {
        var inUse: String? = null
        val index = RoomRecordingIndex(database, stationInUse = { inUse })
        database.stationDao().upsert((1..3).map { stationRow(it) })
        val learned = StationConversion(testStationId(1), changesFormat = true)
        index.saveConversion(learned)
        val ids = listOf(1, 2, 2, 3).map { index.add(testStationId(it)) }
        inUse = testStationId(3)

        ids.dropLast(2).forEach { index.remove(it) }
        index.remove(ids.last())

        assertEquals(null, database.stationDao().stationEntity(testStationId(1)))
        for (kept in 2..3) {
            assertEquals(stationRow(kept), database.stationDao().stationEntity(testStationId(kept)))
        }
        assertEquals(listOf(learned), index.conversions())
    }

    private suspend fun RecordingIndex.add(stationId: String): Long =
        add(
            stationId,
            start,
            RecordingFormat.Aac,
            RecordingPlace.Phone,
            "external_primary",
            URI,
            "a.aac",
        )

    private companion object {
        const val URI = "content://media/external/audio/media/7"
        const val RENAMED =
            "content://com.android.externalstorage.documents/tree/1A2B-3C4D%3ARec/document/" +
                "1A2B-3C4D%3ARec%2Fa.aac"
    }
}

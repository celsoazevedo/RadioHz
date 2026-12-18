package com.celsoazevedo.radiohz.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.model.RecordingPlace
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

    private companion object {
        const val URI = "content://media/external/audio/media/7"
        const val RENAMED =
            "content://com.android.externalstorage.documents/tree/1A2B-3C4D%3ARec/document/" +
                "1A2B-3C4D%3ARec%2Fa.aac"
    }
}

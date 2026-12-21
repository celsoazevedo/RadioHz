package com.celsoazevedo.radiohz.data

import androidx.room.withTransaction
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.db.RecordingEntity
import com.celsoazevedo.radiohz.data.db.RecordingRow
import com.celsoazevedo.radiohz.data.db.StationConversionEntity
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.data.model.SourceFormat
import com.celsoazevedo.radiohz.data.model.StationConversion
import com.celsoazevedo.radiohz.data.validation.RecordingFileName
import com.celsoazevedo.radiohz.data.validation.recordingFileName
import java.io.File
import java.time.Instant
import kotlin.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * The recordings index in the database; the recorder writes it, screens read it. [stationInUse] is
 * the station in use ([DataGraph.stationInUse]), whose row is never deleted with a recording's.
 * [replacedNote] is the note, in the no-backup folder, that the index was replaced with the
 * database since the recorder last looked for the recordings it does not list; without one, as in
 * tests of other things, it never was.
 */
internal class RoomRecordingIndex(
    private val database: RadioHzDatabase,
    private val stationInUse: () -> String? = { null },
    private val alarmStation: () -> String? = { null },
    private val replacedNote: (() -> File)? = null,
) : RecordingIndex {
    private val dao = database.recordingDao()

    override val recordings: Flow<List<Recording>> =
        dao.recordings().map { rows -> rows.map(RecordingRow::toModel) }

    override suspend fun add(
        stationId: String,
        startedAt: Instant,
        format: RecordingFormat,
        place: RecordingPlace,
        volume: String,
        uri: String,
        fileName: String,
        convertedFrom: SourceFormat?,
    ): Long =
        dao.insert(
            RecordingEntity(
                id = 0,
                stationId = stationId,
                startedAt = startedAt,
                durationMs = 0,
                sizeBytes = 0,
                format = storedFormat(format),
                uri = uri,
                fileName = fileName,
                inProgress = true,
                place = storedPlace(place),
                volume = volume,
                convertedFrom = convertedFrom?.let(::storedSourceFormat),
            ),
        )

    override suspend fun update(
        id: Long,
        duration: Duration,
        sizeBytes: Long,
        uri: String,
        fileName: String,
        inProgress: Boolean,
    ) = dao.update(id, duration.inWholeMilliseconds, sizeBytes, uri, fileName, inProgress)

    override suspend fun remove(id: Long) = database.withTransaction {
        val stationId = dao.stationId(id) ?: return@withTransaction
        dao.delete(id)
        database
            .stationDao()
            .deleteIfUnused(stationId, spare = stationInUse(), alarm = alarmStation())
    }

    override suspend fun replaced(): Boolean =
        withContext(Dispatchers.IO) { replacedNote?.invoke()?.exists() == true }

    override suspend fun lookedFor() {
        withContext(Dispatchers.IO) { replacedNote?.invoke()?.delete() }
    }

    override suspend fun stationOf(file: RecordingFileName): String? =
        dao.stationNames()
            .firstOrNull { recordingFileName(file.startedAt, it.name, file.extension) == file.name }
            ?.id

    override suspend fun conversions(): List<StationConversion> =
        dao.conversions().map(StationConversionEntity::toModel)

    override suspend fun saveConversion(conversion: StationConversion) =
        dao.upsertConversion(conversion.toEntity())
}

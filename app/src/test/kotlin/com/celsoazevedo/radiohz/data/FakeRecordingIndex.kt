package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.data.model.SourceFormat
import com.celsoazevedo.radiohz.data.model.StationConversion
import com.celsoazevedo.radiohz.data.validation.RecordingFileName
import com.celsoazevedo.radiohz.data.validation.recordingFileName
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.gate
import java.time.Instant
import kotlin.time.Duration
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/**
 * The recordings index, in memory, with the recorder's writes. Screens get it as the read-only
 * [RecordingRepository] (TestAppGraph does so); recorder tests use the writes. Recordings are of
 * stations stored in [stations]. A test fills it with [put] and shows Loading or Error through
 * [reads].
 */
class FakeRecordingIndex(private val stations: FakeStationRepository = FakeStationRepository()) :
    RecordingIndex {
    private val rows = MutableStateFlow<List<Recording>>(emptyList())
    private var nextId = 1L

    /** How reads answer: [Reads.Hang] for Loading, [Reads.Fail] for Error. */
    val reads = MutableStateFlow(Reads.Answer)

    /** Adds [recordings] and stores their stations. */
    fun put(vararg recordings: Recording) {
        stations.put(*recordings.map { it.station }.toTypedArray())
        synchronized(this) {
            nextId = maxOf(nextId, (recordings.maxOfOrNull { it.id } ?: 0) + 1)
            rows.update { it + recordings }
        }
    }

    /** Every recording now, newest first, for the other fakes. */
    val current: List<Recording>
        get() = rows.value.newestFirst()

    /** The file name stored for the recording with [id], or null. */
    fun fileName(id: Long): String? = rows.value.find { it.id == id }?.fileName

    override val recordings: Flow<List<Recording>> = reads.gate(rows.map { it.newestFirst() })

    override suspend fun add(
        stationId: String,
        startedAt: Instant,
        format: RecordingFormat,
        place: RecordingPlace,
        volume: String,
        uri: String,
        fileName: String,
        convertedFrom: SourceFormat?,
    ): Long {
        val station =
            checkNotNull(stations.storedOrNull(stationId)) {
                "Station $stationId is not stored: put it in FakeStationRepository first"
            }
        val id = synchronized(this) { nextId++ }
        rows.update {
            it +
                Recording(
                    id,
                    station,
                    startedAt,
                    Duration.ZERO,
                    0,
                    format,
                    uri,
                    fileName,
                    inProgress = true,
                    place = place,
                    volume = volume,
                    convertedFrom = convertedFrom,
                )
        }
        return id
    }

    override suspend fun update(
        id: Long,
        duration: Duration,
        sizeBytes: Long,
        uri: String,
        fileName: String,
        inProgress: Boolean,
    ) {
        if (rows.value.none { it.id == id }) return
        rows.update { list ->
            list.map {
                if (it.id == id)
                    it.copy(
                        duration = duration,
                        sizeBytes = sizeBytes,
                        uri = uri,
                        fileName = fileName,
                        inProgress = inProgress,
                    )
                else it
            }
        }
    }

    override suspend fun remove(id: Long) {
        rows.update { list -> list.filter { it.id != id } }
    }

    /** Whether the index was replaced with the database, until the recorder has looked. */
    @Volatile var replaced = false

    override suspend fun replaced(): Boolean = replaced

    override suspend fun lookedFor() {
        replaced = false
    }

    override suspend fun stationOf(file: RecordingFileName): String? =
        stations.stored
            .first()
            .firstOrNull { recordingFileName(file.startedAt, it.name, file.extension) == file.name }
            ?.id

    /** What the recorder has learned of each station's recordings, by station ID. */
    val stationConversions = MutableStateFlow<Map<String, StationConversion>>(emptyMap())

    override suspend fun conversions(): List<StationConversion> =
        stationConversions.value.values.toList()

    override suspend fun saveConversion(conversion: StationConversion) = stationConversions.update {
        it + (conversion.stationId to conversion)
    }

    private fun List<Recording>.newestFirst() =
        sortedWith(compareByDescending<Recording> { it.startedAt }.thenByDescending { it.id })
}

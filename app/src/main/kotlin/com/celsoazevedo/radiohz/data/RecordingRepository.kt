package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.data.model.SourceFormat
import com.celsoazevedo.radiohz.data.model.StationConversion
import com.celsoazevedo.radiohz.data.validation.RecordingFileName
import java.time.Instant
import kotlin.time.Duration
import kotlinx.coroutines.flow.Flow

/**
 * The recordings index as screens read it: the rows of the recordings the app made. The files
 * belong to the recorder (playback.recording); screens delete through the player.
 */
interface RecordingRepository {
    /** Every recording, newest first, including the one in progress. */
    val recordings: Flow<List<Recording>>
}

/** The recordings index with the writes that only the recorder makes. */
interface RecordingIndex : RecordingRepository {
    /**
     * Adds the recording in progress, once its file exists, saved in [place] on the storage
     * [volume] (docs/data.md, schema), converted from [convertedFrom], or null for a copy. Returns
     * its ID.
     */
    suspend fun add(
        stationId: String,
        startedAt: Instant,
        format: RecordingFormat,
        place: RecordingPlace,
        volume: String,
        uri: String,
        fileName: String,
        convertedFrom: SourceFormat? = null,
    ): Long

    /**
     * Updates the row while recording and when it ends. [uri] and [fileName] are the address and
     * the name the file has, read back after publishing, which may change both; [inProgress] is
     * false once the file is published.
     */
    suspend fun update(
        id: Long,
        duration: Duration,
        sizeBytes: Long,
        uri: String,
        fileName: String,
        inProgress: Boolean,
    )

    /**
     * Removes the row, and its station's row when nothing else refers to it and it is not the
     * station in use (docs/data.md, the station copy). The file is the recorder's to delete.
     */
    suspend fun remove(id: Long)

    /**
     * Whether the index was replaced with the database (docs/data.md, a damaged database) since the
     * recorder last looked for the recordings the app made that it does not list ([lookedFor]).
     */
    suspend fun replaced(): Boolean

    /** The recorder has looked for the recordings the index does not list. */
    suspend fun lookedFor()

    /** The ID of a stored station whose name gives the recording [file] its name, or null. */
    suspend fun stationOf(file: RecordingFileName): String?

    /** What the recorder has learned of each station's recordings (docs/data.md, schema). */
    suspend fun conversions(): List<StationConversion>

    /** Keeps [conversion] for its station, in place of what was kept for it. */
    suspend fun saveConversion(conversion: StationConversion)

    /** Forgets what the recorder has learned of every station's recordings. */
    suspend fun clearConversions()
}

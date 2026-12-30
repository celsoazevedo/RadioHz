package com.celsoazevedo.radiohz.data.model

import java.time.Instant
import kotlin.time.Duration

/**
 * A recording the app made, from the recordings index. The one in progress has [inProgress] set;
 * its [duration] and [sizeBytes] are as last written, and the player's state has the live values.
 */
data class Recording(
    val id: Long,
    val station: Station,
    val startedAt: Instant,
    /** Exact, from the frame count. */
    val duration: Duration,
    val sizeBytes: Long,
    val format: RecordingFormat,
    /**
     * The file's address, used to play, share and open it: its media store address
     * (`content://media/...`), or in a chosen folder its document address in the storage's
     * documents provider (`content://com.android.externalstorage.documents/tree/...`).
     */
    val uri: String,
    /** The name Android gave the file, read back after publishing. */
    val fileName: String,
    val inProgress: Boolean,
    /** Where it was saved. */
    val place: RecordingPlace,
    /**
     * The storage volume the file is on, by the media store's name for it: `external_primary` for
     * the phone's own, otherwise the volume's ID in lower case, such as `1a2b-3c4d`.
     */
    val volume: String,
    /**
     * The station's format a converted recording was converted from, or null for a copy and for a
     * recording made before the app kept it (docs/playback.md, conversion).
     */
    val convertedFrom: SourceFormat? = null,
)

/**
 * The format of the station's audio a recording was converted from, by the names the app gives
 * formats; [Other] for one it has no name for, as PCM or AMR.
 */
enum class SourceFormat {
    Mp3,
    Aac,
    /** HE-AAC v1 or v2, where the stream says it is. */
    AacPlus,
    Vorbis,
    Opus,
    Flac,
    Other,
}

/**
 * What the recorder has learned of the station [stationId]'s recordings, kept by its ID alone, also
 * once the station's row has gone (docs/data.md, schema).
 */
data class StationConversion(
    val stationId: String,
    /**
     * When the station was last heard, while it was recorded, to change its audio format within one
     * connection, to within a day, or null for never: for 90 days after it, its recordings are
     * converted from the start (docs/playback.md, conversion).
     */
    val changedAt: Instant? = null,
    /**
     * How many times the user was told that its recordings are converted because it changes its
     * format: twice at most.
     */
    val changeMessages: Int = 0,
    /**
     * How many times the user was told that its recordings are converted because a copy cannot hold
     * its format: once at most.
     */
    val conversionMessages: Int = 0,
)

/** The file format of a recording, with the MIME type the file is saved and shared with. */
enum class RecordingFormat(val mimeType: String) {
    Mp3("audio/mpeg"),
    Aac("audio/aac"),
    /** Opus in Ogg, in a `.opus` file. */
    Opus("audio/ogg"),
    /** Vorbis in Ogg, in a `.ogg` file. */
    Vorbis("audio/ogg"),
    /** Native FLAC. */
    Flac("audio/flac"),
}

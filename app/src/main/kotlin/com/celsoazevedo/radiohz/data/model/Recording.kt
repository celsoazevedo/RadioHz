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

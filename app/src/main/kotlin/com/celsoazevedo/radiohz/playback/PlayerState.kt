package com.celsoazevedo.radiohz.playback

import android.provider.MediaStore
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.playback.recording.RECORDINGS_FOLDER
import kotlin.time.Duration

/**
 * What the player is doing, in the values that change rarely: what is loaded, its status, the song,
 * the record button, the stream's format and whether and how the sleep timer is set. The values
 * that tick are in [PlayerProgress]. When nothing is loaded, [item] is null and the other fields
 * keep their defaults.
 */
data class PlayerState(
    val item: PlayerItem? = null,
    val status: PlayerStatus = PlayerStatus.Paused,
    /** Stations only; a saved recording shows no song line. */
    val song: SongState = SongState.NotKnownYet,
    /**
     * Stations only, and only while Song artwork is on and, with its Only on Wi-Fi, the phone's
     * network is not metered: the address of the picture the station sends for the song on air, as
     * text from the network that passed the checks on it; null when it sends none
     * (docs/playback.md, song artwork). The logo store's image loader shows it
     * ([com.celsoazevedo.radiohz.data.image.SongArtwork]).
     */
    val songArtwork: String? = null,
    /** Stations only; a saved recording shows no Record button. */
    val recording: RecordingState = RecordingState.NotKnownYet,
    /**
     * Stations only: the format of the stream, once the player has read it; null before then, and
     * for a saved recording. It is kept through pauses and reconnects, and goes when another item
     * is loaded.
     */
    val streamFormat: StreamFormat? = null,
    /** Whether the sleep timer is set; the time left is [PlayerProgress.sleepTimerLeft]. */
    val sleepTimerSet: Boolean = false,
    /**
     * Whether the sleep timer counts through pauses, calls and the error state, as one set at a
     * time does; false while it is off.
     */
    val sleepTimerCountsThroughPauses: Boolean = false,
    /** What the Cast device is sent while a station is cast; null otherwise, and until known. */
    val castSent: CastSent? = null,
) {
    /**
     * Whether playing [stationId] would end the recording in progress, so the screen must ask first
     * (docs/playback.md, ending a recording). Playing the station being recorded does not end it.
     * Pass null for playing a saved recording or Exit, which always end it. Pause never asks,
     * whatever it does to the recording.
     */
    fun wouldEndRecording(stationId: String?): Boolean =
        recording == RecordingState.InProgress &&
            (stationId == null || (item as? PlayerItem.LiveStation)?.station?.id != stationId)
}

/**
 * The player's values that tick (docs/playback.md, the player interface), while something collects
 * them. [position] changes four times a second while a saved recording plays; [recorded],
 * [recordedBytes] and [sleepTimerLeft] once a second; while paused, only the time left on a sleep
 * timer set at a time.
 */
data class PlayerProgress(
    /** How far into a saved recording playback is; zero for a station. */
    val position: Duration = Duration.ZERO,
    /** Audio recorded so far, not clock time; zero when not recording. */
    val recorded: Duration = Duration.ZERO,
    /** The size of the recording in progress; zero when not recording. */
    val recordedBytes: Long = 0,
    /** Time left on the sleep timer; zero when it is off. */
    val sleepTimerLeft: Duration = Duration.ZERO,
)

/** The one thing the player has loaded. */
sealed interface PlayerItem {
    data class LiveStation(val station: Station) : PlayerItem

    /** A saved recording; its length is [Recording.duration]. */
    data class SavedRecording(val recording: Recording) : PlayerItem
}

/** The station of what is loaded: the live station, or the station a recording was made from. */
val PlayerItem.station: Station
    get() =
        when (this) {
            is PlayerItem.LiveStation -> station
            is PlayerItem.SavedRecording -> recording.station
        }

/** The player's states (docs/features/player.md, states). */
enum class PlayerStatus {
    /** Loading: the stream is connecting. */
    Connecting,
    Playing,
    Paused,

    /** The phone has no network; the player reconnects when it returns. Not an error. */
    WaitingForNetwork,

    /**
     * The connection dropped while the phone has a network, and what was buffered has played; the
     * player is retrying.
     */
    Reconnecting,

    /**
     * No sound for Keep trying for while the phone has a network: a message and Retry, which is
     * play.
     */
    Error,
}

/** The song line of a station. */
sealed interface SongState {
    /** No song information has arrived yet on this connection: the line shows nothing. */
    data object NotKnownYet : SongState

    /** The station sends no song information: "No song info". */
    data object None : SongState

    data class Known(val song: Song) : SongState
}

/**
 * A live stream's format, as the player reads it from the stream (docs/playback.md, the player
 * interface): its [codec], null for a format the app has no label for, and its [bitrate], in bits
 * per second: the one the stream declares, or where neither it nor radio-browser gives one, the one
 * measured from its frames; 0 when there is none.
 */
data class StreamFormat(val codec: StreamCodec?, val bitrate: Int)

/** The formats the app names (docs/features/player.md, what it shows). */
enum class StreamCodec {
    Mp3,

    /**
     * AAC that says it is AAC-LC, as HE-AAC (AAC+) also does where it signals its extra layer only
     * inside the audio, which the decoder finds: the stream does not say which of the two it is.
     */
    Aac,

    /** HE-AAC v1 or v2 (AAC+), which the stream says it is. */
    AacPlus,
    Vorbis,
    Opus,
    Flac,
}

/** The record button (docs/playback.md, recording). */
enum class RecordingState {
    /** The player does not know the stream's format yet: Record is disabled, without a reason. */
    NotKnownYet,

    /** Not recording; Record can start. */
    Available,

    /** Recording; the time and size are in [PlayerProgress]. */
    InProgress,

    /** This stream's format cannot be recorded: Record is disabled, with this reason. */
    UnsupportedFormat,
}

/**
 * Messages the player sends to the screens about things they did not ask for: a recording ended or
 * kept from starting, a recording saved elsewhere than the place chosen, and settings reset. There
 * is no separate notification.
 */
enum class PlayerMessage {
    /** Recording stopped and the file was kept because free space fell under 100 MB. */
    LowSpace,

    /** Recording could not start: free space was under 100 MB, or the file could not be made. */
    RecordingNotStarted,

    /** The recording's file was deleted by another app before it was finished; its row is gone. */
    RecordingLost,

    /**
     * Recording stopped and the file was kept because the stream's format changed to one that can
     * be neither converted nor copied, or because the file could not be written, or not fast
     * enough, as when its storage was taken out.
     */
    RecordingInterrupted,

    /**
     * Recording stopped and the file was kept because it reached Settings' Recording limit: 6, 12,
     * 24 or 48 hours, each a message of its own, so that each is a whole sentence to translate.
     */
    StoppedAfter6Hours,
    StoppedAfter12Hours,
    StoppedAfter24Hours,
    StoppedAfter48Hours,

    /** The SD card chosen was not there at Record: the recording is saved on the phone instead. */
    SdCardNotAvailable,

    /**
     * The USB drive chosen was not there at Record: the recording is saved on the phone instead.
     */
    UsbDriveNotAvailable,

    /**
     * The folder chosen could not be reached at Record: the recording is saved on the phone
     * instead.
     */
    FolderNotAvailable,

    /**
     * The station changed its audio format, so its recordings are converted: this one from the
     * change and, where that came within one connection, those of the next 90 days from the start;
     * told twice at most for each station (docs/playback.md, pause, reconnects and format changes).
     */
    FormatChangesConverted,

    /**
     * A copy cannot hold the station's audio format, so its recordings are converted to Opus, AAC
     * or FLAC, the converted format named, each a message of its own; told once for each station,
     * and never while Settings says Always convert (docs/playback.md, conversion).
     */
    ConvertedToOpus,
    ConvertedToAac,
    ConvertedToFlac,

    /**
     * The settings were found damaged, as a device transfer can leave them, and replaced by the
     * defaults (docs/data.md, damage to each store). The settings store sends it, not the player;
     * it is kept and shown with the player's messages.
     */
    SettingsReset,

    /** The Cast device chosen could not be connected; the station is paused on the phone. */
    CastingFailed,

    /** The connection to the Cast device was lost for good; the station is paused on the phone. */
    CastingLost,

    /**
     * The Cast device could not reach the phone, which Play through this device needs: casting
     * ended, and the station plays on the phone.
     */
    CastingPlaysHere,

    /**
     * The Cast device could not play the station by itself, so it plays through the phone, on a
     * network that is not metered (docs/playback.md, a device that cannot play a station).
     */
    CastingThroughPhone,

    /** The same on a metered network, as mobile data is. */
    CastingThroughPhoneMetered,
}

/**
 * Where recordings are saved, as Recordings and Settings show it (docs/playback.md, where files
 * go).
 */
data class RecordingStorage(
    /** The place chosen in Settings. */
    val place: RecordingPlace = RecordingPlace.Phone,
    /** The chosen folder's name while [place] is a folder; null otherwise. */
    val folderName: String? = null,
    /** Whether [place] can be reached now; while it cannot, recordings go to the phone. */
    val available: Boolean = true,
    /** The free space where [place] is, in bytes; null while it cannot be reached or read. */
    val freeBytes: Long? = null,
    /**
     * The storage volumes that can be reached now, by the media store's names for them, as each
     * recording names its own ([Recording.volume]).
     */
    val volumes: Set<String> = setOf(PHONE_VOLUME),
    /** Whether an SD card the media store saves to is there now, so that Settings offers it. */
    val sdCard: Boolean = false,
    /** Whether a USB drive the media store saves to is there now, so that Settings offers it. */
    val usbDrive: Boolean = false,
    /**
     * The folder's document ID in the storage's documents provider, which opens it in the file
     * manager, such as `primary:Music/RadioHz`; null while it is not known.
     */
    val folderDocument: String? = "primary:$RECORDINGS_FOLDER",
)

/** The media store's name for the phone's own storage volume. */
const val PHONE_VOLUME = MediaStore.VOLUME_EXTERNAL_PRIMARY

/** What a Cast device is sent of the station, which the Cast sheet's options show. */
sealed interface CastSent {
    /** Nothing: the device fetches the station itself. */
    data object FromStation : CastSent

    /** The station's own audio, through this device, in [format]. */
    data class AsItIs(val format: RecordingFormat) : CastSent

    /** The station converted by this device to [format], at [kbps]; 0 for FLAC. */
    data class Converted(val format: RecordingFormat, val kbps: Int) : CastSent

    /** The station uncompressed by this device: for one that plays no AAC. */
    data object Uncompressed : CastSent
}

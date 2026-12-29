package com.celsoazevedo.radiohz.playback.cast

import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.validation.TextCap
import com.celsoazevedo.radiohz.data.validation.cleanText
import com.celsoazevedo.radiohz.data.validation.cutToLength
import com.celsoazevedo.radiohz.playback.StreamAddress
import java.net.InetAddress
import kotlinx.coroutines.flow.StateFlow
import okhttp3.HttpUrl

/** How the app speaks to a device. */
enum class CastKind {
    Chromecast,

    /** A UPnP media renderer, as televisions, receivers and speakers of many makes are. */
    Dlna,
}

/**
 * A device on the network to play on: its lasting ID, its owner's name for it, its model, and
 * whether it has a screen, as a television has and a speaker has not, null when it does not say.
 */
data class CastDevice(
    val id: String,
    val name: String,
    val model: String?,
    val kind: CastKind = CastKind.Chromecast,
    val hasScreen: Boolean? = null,
)

/**
 * A name or model as a device on the network gives it, to be shown, or null when there is none:
 * cleaned as every untrusted text is, and short.
 */
internal fun castDeviceText(raw: String?): String? =
    cutToLength(cleanText(raw, TextCap.StationName), LONGEST_DEVICE_TEXT).ifEmpty { null }

private const val LONGEST_DEVICE_TEXT = 60

/** So many devices of one kind are listed at most: anyone can announce any number of them. */
internal const val MOST_CAST_DEVICES = 64

/** The content type a Cast device is given for an HLS stream. */
internal const val HLS_CONTENT_TYPE = "application/x-mpegURL"

/** What a Cast device is asked to play: a live stream, which it fetches itself. */
data class CastMedia(
    val url: String,
    val contentType: String,
    val title: String,
    val imageUrl: String?,
    /** What an HLS stream's segments are, where known: a device assumes MPEG-TS otherwise. */
    val hlsSegments: HlsSegments? = null,
    /** The line under the title, where the device shows one. */
    val subtitle: String? = null,
) {
    /**
     * Whether a Chromecast must be told that this is audio, with a music track's details: Google's
     * player takes HLS for video, and shows a black picture without the station's name and logo.
     */
    val audioToldApart: Boolean
        get() = contentType == HLS_CONTENT_TYPE
}

/** The containers of HLS segments a Cast device is told of. */
enum class HlsSegments {
    Aac,
    Mp3,
    MpegTs,
    Fmp4,
}

/** The connection to the device chosen. */
enum class CastLink {
    Connecting,
    Connected,

    /** The connection was lost, and is tried again; the device may still be playing. */
    Reconnecting,
}

/** What the device does with the stream last given to it. */
enum class CastPlayback {
    /** Nothing was given to it, or what was given was stopped, here or on the device. */
    Idle,

    /** The stream is connecting or buffering. */
    Loading,
    Playing,
    Paused,

    /** The stream ended by itself, which for a live stream means it dropped. */
    Ended,

    /** The device could not play the stream. */
    Failed,
}

/** Why casting last ended without being asked to. */
enum class CastFailure {
    CouldNotConnect,
    ConnectionLost,

    /** This phone cannot cast: no Google Play services, in the build that needs them. */
    NotAvailable,
}

/** Casting as it is now: [device] is null while the phone itself plays. */
data class CastState(
    val device: CastDevice? = null,
    val link: CastLink = CastLink.Connecting,
    val playback: CastPlayback = CastPlayback.Idle,
    /** The device's volume, from 0 to 1; null when not known, or when it cannot be changed. */
    val volume: Float? = null,
    val failure: CastFailure? = null,
    /** Android's ID for the route, which ties the media session to it; Google's library only. */
    val routingControllerId: String? = null,
    /** Where [device] is on the network, once known: the relay is given to it there. */
    val address: InetAddress? = null,
    /**
     * Whether [device] proved to be a genuine Cast device; false when it gave no proof. Null until
     * known, and always with Google's library, which checks by itself.
     */
    val verified: Boolean? = null,
    /**
     * Casting ended because the user moved the sound to this phone, in Android's output menu: the
     * station plays on here. Google's library only.
     */
    val movedHere: Boolean = false,
    /**
     * Whether [device] lists the formats it plays, and among them uncompressed audio but not AAC:
     * through the phone, it is sent the first where it would be sent the second. DLNA only.
     */
    val listsPcmNotAac: Boolean = false,
)

/**
 * Playing on a Cast device instead of the phone. For Chromecasts there are two: the app's own
 * client of the Cast protocol (src/foss) and Google's Cast library (src/play), one in each build
 * flavour, both made by `createCastOutput`. DLNA devices have one, the same in both
 * ([com.celsoazevedo.radiohz.playback.cast.dlna.DlnaOutput]), and [CombinedCastOutput] makes one of
 * the two kinds. Called on the main thread; commands return at once and show in [state].
 *
 * What was asked last holds, whatever happens to the connection: a command given while it is being
 * made, is lost, or is lost without that having been noticed yet, reaches the device once it is
 * back, unless a later one replaced it. A status of an earlier stream never shows as the last
 * one's.
 */
interface CastOutput {
    /** The devices found while [search] is on, in no order. */
    val devices: StateFlow<List<CastDevice>>
    val state: StateFlow<CastState>

    /** Starts or stops looking for devices. */
    fun search(on: Boolean)

    /** Connects to [device], leaving any other. */
    fun choose(device: CastDevice)

    /** Stops what the device plays and disconnects from it. */
    fun leave()

    /** Plays [media], once connected if it is not yet, in place of what the device plays. */
    fun load(media: CastMedia)

    /** Pauses what was loaded; one still loading is stopped instead, so that it never sounds. */
    fun pause()

    /** Stops what was loaded, or is loading, and stays connected. */
    fun stopMedia()

    fun setVolume(level: Float)
}

/** The steps of the device's volume, for the phone's volume buttons. */
const val CAST_VOLUME_STEPS = 20

/**
 * What a Cast device is given to play [station] from the address [stream] resolved to, with
 * [details] of the station under its name.
 */
internal fun castMediaOf(
    station: Station,
    stream: StreamAddress,
    details: String?,
    logo: HttpUrl?,
    segments: HlsSegments?,
) =
    CastMedia(
        url = stream.url.toString(),
        contentType = castContentType(stream, station.codec),
        title = station.name,
        imageUrl = logo?.toString(),
        hlsSegments = segments,
        subtitle = details,
    )

/**
 * What a Cast device is given to play [station] from the relay's address [url], which serves
 * [output], with [details] of the station under its name. Its [picture] is the relay's too, never
 * the logo's own address: the device would fetch that by itself, past a VPN of the phone's.
 */
internal fun castRelayOf(
    station: Station,
    url: String,
    output: RelayOutput,
    details: String?,
    picture: String?,
) = CastMedia(url, output.mimeType, station.name, imageUrl = picture, subtitle = details)

/** The content type of [stream], from the [codec] radio-browser lists for its station. */
internal fun castContentType(stream: StreamAddress, codec: String): String {
    val listed = codec.uppercase()
    val path = stream.url.encodedPath.lowercase()
    return when {
        stream.hls -> HLS_CONTENT_TYPE
        listed.startsWith("AAC") || path.endsWith(".aac") -> "audio/aac"
        listed in setOf("OGG", "VORBIS", "OPUS") -> "audio/ogg"
        path.endsWith(".ogg") || path.endsWith(".opus") -> "audio/ogg"
        listed == "FLAC" || path.endsWith(".flac") -> "audio/flac"
        else -> "audio/mpeg"
    }
}

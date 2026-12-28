package com.celsoazevedo.radiohz.playback.cast

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.MediaSource
import com.celsoazevedo.radiohz.data.model.CastFormat
import com.celsoazevedo.radiohz.data.model.ConvertedFormat
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.playback.recording.PcmForm
import java.net.InetAddress
import kotlinx.coroutines.flow.StateFlow

/**
 * Sends the station the phone plays on to a Cast device: for one the device cannot play itself, or
 * one the phone records; and a saved recording, always. The player reads the station as always,
 * with its sound off; the relay takes each frame it reads, as it is or converted with the phone's
 * encoder, and serves that as one endless stream, on the network the phone shares with the device.
 */
@OptIn(UnstableApi::class)
internal interface CastRelay {
    /**
     * A station's or a saved recording's media [source], wrapped so that the relay sees every
     * encoded frame the player reads from it. While the relay is stopped, the frames pass by
     * unread.
     */
    fun capture(source: MediaSource): MediaSource

    /**
     * Starts serving what the player reads from now on, and returns the address to give the Cast
     * device at [device]; null when the phone has no address on that device's network, or no AAC
     * encoder. Starting again ends the stream before and gives another address.
     *
     * The stream is what [sound] asks for, or AAC where that cannot be sent or is among [refused],
     * what the device did not play; or, where AAC is among them too, uncompressed audio laid out as
     * [pcm], the form the device's kind takes ([pcmFormOf]).
     *
     * With [anew], it takes only what the player reads of a source opened after this, as a saved
     * recording is for its new stream: the player may still read the one before for a moment.
     */
    suspend fun start(
        device: InetAddress,
        sound: CastSound,
        refused: Set<RelayOutput> = emptySet(),
        pcm: PcmForm = PcmForm.Wav,
        anew: Boolean = false,
    ): String?

    /**
     * What the stream started is, which holds until the next start: known once the player has read
     * the station's format, which it depends on, as it begins to buffer. Null until then, while
     * stopped, and once the stream has ended by itself.
     */
    val output: StateFlow<RelayOutput?>

    /**
     * How the stream started ended by itself; null while it has not, and again from the next start
     * or stop.
     */
    val ended: StateFlow<RelayEnd?>

    /**
     * Whether the device reached the phone: it asked for the stream started, or for its head alone
     * (HEAD), as DLNA devices do to look at it. One that never does is kept from the phone, which a
     * VPN on the phone can do. False again from the next start or stop.
     */
    val reached: StateFlow<Boolean>

    /**
     * Whether the device asked to be sent the stream started (GET): what is sent begins then, which
     * a saved recording waits for. Its head alone, which may come long before, does not count.
     * False again from the next start or stop.
     */
    val fetched: StateFlow<Boolean>

    /**
     * Serves [jpeg] as the picture of the station, beside the stream, and returns the address to
     * give the device; null while stopped. The one before is no longer served.
     */
    fun picture(jpeg: ByteArray): String?

    /**
     * Ends the stream once what the player has read is sent, as at the end of a saved recording:
     * each connection is given what is left, and then the end of the stream, so that the device
     * plays to the end. It goes on listening until [stop]; does nothing when stopped.
     */
    fun finish()

    /** Ends the stream and stops listening; does nothing when stopped. */
    fun stop()
}

/**
 * The user's choice of what to send: the [format], and the bitrates, in kbit/s, of AAC, which any
 * format may fall back to, and of Opus.
 */
data class CastSound(
    val format: CastFormat = CastFormat.Automatic,
    val aacKbps: Int = ConvertedFormat.Aac.castDefaultBitrate,
    val opusKbps: Int = ConvertedFormat.Opus.castDefaultBitrate,
) {
    /** The bitrate [target] is converted at; 0 for FLAC, which has none. */
    fun bitrateOf(target: ConvertedFormat): Int =
        when (target) {
            ConvertedFormat.Aac -> aacKbps
            ConvertedFormat.Opus -> opusKbps
            ConvertedFormat.Flac -> 0
        }
}

/** What [settings] choose to send. */
fun castSoundOf(settings: Settings): CastSound =
    CastSound(settings.castFormat, settings.castAacBitrate, settings.castOpusBitrate)

/**
 * The end by itself of a stream of the relay's: [why], and what it [sent]. No two are equal, so
 * that a flow never passes over one that comes soon after another.
 */
internal class RelayEnd(val why: Why, val sent: RelayOutput?) {
    enum class Why {
        /** The station, sent as it is, changed its format, which a stream of it cannot follow. */
        FormatChanged,

        /** The phone could not make [sent] of what it read. */
        ConversionFailed,
    }
}

/** A stream of the relay's. */
internal sealed interface RelayOutput {
    /** Its content type. */
    val mimeType: String

    /** Whether the station was converted to it. */
    val converted: Boolean

    /** The station in [format], [converted] to it or as it is. */
    data class Encoded(val format: RecordingFormat, override val converted: Boolean) : RelayOutput {
        override val mimeType
            get() = format.mimeType
    }

    /**
     * The station uncompressed, 16-bit stereo at [sampleRate], laid out as [form]: what a device
     * that does not play AAC is sent. The DLNA guidelines make it the one format a home device must
     * play, and Google Cast plays it as WAV.
     */
    data class Pcm(val form: PcmForm, val sampleRate: Int) : RelayOutput {
        override val converted
            get() = true

        override val mimeType
            get() =
                when (form) {
                    PcmForm.Wav -> "audio/wav"
                    PcmForm.L16 -> "audio/L16;rate=$sampleRate;channels=2"
                }
    }

    companion object {
        /** What nearly every device plays: AAC-LC in ADTS, from the phone's encoder. */
        val Safe = Encoded(RecordingFormat.Aac, converted = true)
    }
}

/** What is sent as the debug log writes it: "Aac (converted)", "Mp3 (kept)", or "Wav" and "L16". */
internal fun RelayOutput.forLog(): String =
    when (this) {
        is RelayOutput.Encoded -> "$format (${if (converted) "converted" else "kept"})"
        is RelayOutput.Pcm -> form.toString()
    }

/** How uncompressed audio is laid out for a device of [kind]: L16 for DLNA, WAV for Google Cast. */
internal fun pcmFormOf(kind: CastKind?): PcmForm =
    if (kind == CastKind.Dlna) PcmForm.L16 else PcmForm.Wav

/**
 * The rate uncompressed audio of a station of [sampleRate], as the player reads it, is sent at:
 * 44.1 kHz for a rate that divides it, as 22.05 kHz, the core rate of HE-AAC that Android's decoder
 * gives at 44.1 kHz; otherwise 48 kHz. Only these two are DLNA's (its LPCM profile), and any other
 * is resampled to them.
 */
internal fun pcmRate(sampleRate: Int): Int =
    if (sampleRate > 0 && PCM_44K % sampleRate == 0) PCM_44K else PCM_48K

private const val PCM_44K = 44_100
private const val PCM_48K = 48_000

package com.celsoazevedo.radiohz.playback

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.amr.AmrExtractor
import androidx.media3.extractor.flac.FlacExtractor
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.mp3.Mp3Extractor
import androidx.media3.extractor.mp4.FragmentedMp4Extractor
import androidx.media3.extractor.mp4.Mp4Extractor
import androidx.media3.extractor.ogg.OggExtractor
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.extractor.ts.Ac3Extractor
import androidx.media3.extractor.ts.Ac4Extractor
import androidx.media3.extractor.ts.AdtsExtractor
import androidx.media3.extractor.ts.TsExtractor
import androidx.media3.extractor.wav.WavExtractor
import com.celsoazevedo.radiohz.data.fetch
import com.celsoazevedo.radiohz.data.validation.webAddressOrNull
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * Whether a stream address plays, tried when the user saves a station they add
 * (docs/features/settings-and-menu.md, adding a station).
 */
fun interface StreamCheck {
    /**
     * Whether [address] gives sound within [STREAM_CHECK_TIME]: a usable web address that leads,
     * through playlists as the player follows them, to a stream whose first bytes Media3 reads as
     * audio, or to an HLS playlist. Never throws; false for anything else.
     */
    suspend fun plays(address: String): Boolean
}

/** How long the check of a stream address may take before it counts as not playing. */
val STREAM_CHECK_TIME: Duration = 8.seconds

/**
 * The most of a stream the check reads, in bytes: enough for each of Media3's readers to find a
 * stream's first frames after a tag of a usual size.
 */
internal const val MAX_STREAM_CHECK_BYTES = 256L * 1024

/**
 * The check of a stream address through [client], the stream client, with the player's own playlist
 * handling ([resolver]), so that it tries the address as the player will play it. A stream is read
 * until one of Media3's audio readers recognizes it, without decoding it, so nothing is heard and
 * the player is left alone.
 */
internal class HttpStreamCheck(
    private val client: OkHttpClient,
    private val resolver: StreamResolver = StreamResolver(client),
) : StreamCheck {
    override suspend fun plays(address: String): Boolean {
        val url = webAddressOrNull(address) ?: return false
        return withTimeoutOrNull(STREAM_CHECK_TIME) {
            try {
                val stream = resolver.resolve(url, hls = false, byType = true)
                read(stream.url) { bytes ->
                    if (stream.hls) HLS_HEADER in bytes.decodeToString() else isAudio(bytes)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // An I/O error, or a mistake of a reader, which must not end the app.
                false
            }
        } ?: false
    }

    /**
     * Reads [url] until [recognized] says yes of what has arrived, at most
     * [MAX_STREAM_CHECK_BYTES]; false when it never does, or the server answers with an error. A
     * failure of the call or of the reading is thrown. Cancellable.
     */
    private suspend fun read(url: HttpUrl, recognized: (ByteArray) -> Boolean): Boolean =
        client.fetch(Request.Builder().url(url).build()) { heard(it, recognized) }

    private fun heard(response: Response, recognized: (ByteArray) -> Boolean): Boolean {
        if (!response.isSuccessful) return false
        // Read no further than the cap, by the length of each read.
        val source = response.body.source()
        var bytes = ByteArray(0)
        val chunk = ByteArray(CHUNK_BYTES)
        while (bytes.size < MAX_STREAM_CHECK_BYTES) {
            val wanted = minOf(CHUNK_BYTES.toLong(), MAX_STREAM_CHECK_BYTES - bytes.size).toInt()
            val read = source.read(chunk, 0, wanted)
            if (read < 0) return recognized(bytes)
            bytes += chunk.copyOf(read)
            if (recognized(bytes)) return true
        }
        return false
    }
}

/** What an HLS playlist starts with. */
private const val HLS_HEADER = "#EXTM3U"

/** How much of a stream arrives between two tries at recognizing it. */
private const val CHUNK_BYTES = 16 * 1024

/**
 * Whether one of Media3's readers of audio recognizes [bytes], the start of a stream, as its own:
 * MP3, AAC in ADTS, AC-3, AC-4, Ogg (Opus, Vorbis, FLAC), FLAC, WAV, AMR, MPEG-TS, Matroska and
 * WebM, and MP4. Media3's readers of pictures are left out, so an image is not taken for a stream.
 */
@OptIn(UnstableApi::class)
internal fun isAudio(bytes: ByteArray): Boolean =
    audioExtractors().any { extractor ->
        try {
            // The constructor that takes the bytes refuses an empty array.
            val input = ByteArrayDataSource { bytes }.apply { open(DataSpec(Uri.EMPTY)) }
            extractor.sniff(DefaultExtractorInput(input, 0, bytes.size.toLong()))
        } catch (_: IOException) {
            // Too few bytes yet for this reader to tell, or not its kind.
            false
        } finally {
            extractor.release()
        }
    }

@OptIn(UnstableApi::class)
private fun audioExtractors(): List<Extractor> =
    listOf(
        Mp3Extractor(),
        AdtsExtractor(),
        Ac3Extractor(),
        Ac4Extractor(),
        OggExtractor(),
        FlacExtractor(),
        WavExtractor(),
        AmrExtractor(),
        TsExtractor(SubtitleParser.Factory.UNSUPPORTED),
        MatroskaExtractor(SubtitleParser.Factory.UNSUPPORTED),
        FragmentedMp4Extractor(SubtitleParser.Factory.UNSUPPORTED),
        Mp4Extractor(SubtitleParser.Factory.UNSUPPORTED),
    )

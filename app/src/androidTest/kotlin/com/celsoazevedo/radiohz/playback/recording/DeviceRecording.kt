package com.celsoazevedo.radiohz.playback.recording

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.test.platform.app.InstrumentationRegistry
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import java.io.IOException
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer

/** The bytes of a tone fixture, which the test APK carries as assets. */
internal fun asset(name: String): ByteArray =
    InstrumentationRegistry.getInstrumentation().context.assets.open(name).use { it.readBytes() }

/**
 * A local server for the emulator tests: every tone fixture by its path, served [times] times over
 * in one response for a single MP3 or AAC file and for Ogg Opus, Ogg Vorbis and Ogg FLAC, which one
 * after another make a chained stream, and as it is for HLS and native FLAC. Fixtures named with a
 * `+` between them are served as one stream, one after the other. A stream that a test has [made]
 * itself is served as it is, by its path.
 */
internal class FixtureServer(
    private val times: Int = 1,
    private val made: Map<String, ByteArray> = emptyMap(),
) : AutoCloseable {
    private val server = MockWebServer()

    init {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.url.encodedPath.removePrefix("/")
                    val bytes =
                        try {
                            made[path] ?: path.split('+').map(::asset).reduce(ByteArray::plus)
                        } catch (_: IOException) {
                            return MockResponse.Builder().code(404).build()
                        }
                    val single =
                        path !in made &&
                            '/' !in path &&
                            (path.endsWith(".mp3") || path.endsWith(".aac") || isOgg(path))
                    val body =
                        if (single) ByteArray(bytes.size * times) { bytes[it % bytes.size] }
                        else bytes
                    return MockResponse.Builder()
                        .addHeader("Content-Type", contentType(path))
                        .body(Buffer().write(body))
                        .build()
                }
            }
        server.start()
    }

    fun url(path: String): String = server.url(path).toString()

    override fun close() = server.close()

    private fun contentType(path: String) =
        when (path.substringAfterLast('.')) {
            "mp3" -> "audio/mpeg"
            "aac" -> "audio/aac"
            "ogg",
            "oga" -> "audio/ogg"
            "flac" -> "audio/flac"
            "wav" -> "audio/wav"
            "m3u8" -> "application/vnd.apple.mpegurl"
            "ts" -> "video/mp2t"
            else -> "audio/mp4"
        }
}

private fun isOgg(path: String) = path.endsWith(".ogg") || path.endsWith(".oga")

/** The format a recording of the tone fixture at [path] is saved in. */
internal fun formatOf(path: String): RecordingFormat =
    when {
        path.contains("flac") -> RecordingFormat.Flac
        path.contains("opus") -> RecordingFormat.Opus
        path.contains("vorbis") -> RecordingFormat.Vorbis
        path.contains("mp3") -> RecordingFormat.Mp3
        else -> RecordingFormat.Aac
    }

/** The file name's extension for [format]. */
internal fun extensionOf(format: RecordingFormat): String =
    when (format) {
        RecordingFormat.Mp3 -> "mp3"
        RecordingFormat.Aac -> "aac"
        RecordingFormat.Opus -> "opus"
        RecordingFormat.Vorbis -> "ogg"
        RecordingFormat.Flac -> "flac"
    }

/**
 * What Android's own decoder made of a file: the frames read and the sample rate the extractor gave
 * them, and the duration, sample rate, channels and bytes of the sound that came out.
 */
internal class Decoded(
    val frames: Int,
    val frameRate: Int,
    val durationUs: Long,
    val sampleRate: Int,
    val channels: Int,
    val bytes: Long,
)

/**
 * Decodes the file at [uri] with Android's MediaExtractor and MediaCodec, as other apps on the
 * phone would play it, and returns how many frames went in and how long the sound that came out
 * lasts.
 */
internal fun decode(context: Context, uri: Uri): Decoded {
    val extractor = MediaExtractor()
    extractor.setDataSource(context, uri, null)
    val format = extractor.getTrackFormat(0)
    extractor.selectTrack(0)
    val codec = MediaCodec.createDecoderByType(checkNotNull(format.getString(MediaFormat.KEY_MIME)))
    codec.configure(format, null, null, 0)
    codec.start()
    val frameRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
    var sampleRate = frameRate
    var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
    var frames = 0
    var pcmFrames = 0L
    var bytes = 0L
    var inputDone = false
    val info = MediaCodec.BufferInfo()
    try {
        while (true) {
            if (!inputDone) {
                val index = codec.dequeueInputBuffer(10_000)
                if (index >= 0) {
                    val size =
                        extractor.readSampleData(checkNotNull(codec.getInputBuffer(index)), 0)
                    if (size < 0) {
                        codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                        frames++
                        extractor.advance()
                    }
                }
            }
            val index = codec.dequeueOutputBuffer(info, 10_000)
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                sampleRate = codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                channels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else if (index >= 0) {
                // 16-bit PCM, Android's default output.
                pcmFrames += info.size / (2 * channels)
                bytes += info.size
                codec.releaseOutputBuffer(index, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        }
    } finally {
        codec.release()
        extractor.release()
    }
    val durationUs = pcmFrames * 1_000_000 / sampleRate
    return Decoded(frames, frameRate, durationUs, sampleRate, channels, bytes)
}

/** Reads [column] of the media store entry at [uri], pending or not; null if there is none. */
@Suppress("DEPRECATION")
internal fun mediaStoreColumn(context: Context, uri: Uri, column: String): String? {
    val resolver = context.contentResolver
    val cursor =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val args =
                Bundle().apply {
                    putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
                }
            resolver.query(uri, arrayOf(column), args, null)
        } else {
            resolver.query(MediaStore.setIncludePending(uri), arrayOf(column), null, null, null)
        }
    return cursor?.use { if (it.moveToFirst()) it.getString(0) else null }
}

/** Runs [command] in the device's shell, as a file manager or another app would act. */
internal fun shell(command: String): String {
    val output =
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
    return ParcelFileDescriptor.AutoCloseInputStream(output).use {
        it.readBytes().decodeToString().trim()
    }
}

/**
 * A scope for a recorder's background work, as the playback graph gives it one. The test stops it
 * with [stopAndJoin] before it ends.
 */
internal fun recorderScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/** Cancels the work in this scope and returns once it has all ended. */
internal fun CoroutineScope.stopAndJoin() {
    val job = coroutineContext.job
    runBlocking { job.cancelAndJoin() }
}

/** Runs [block] on the main thread and returns what it returns. */
internal fun <T> onMain(block: () -> T): T {
    var result: Result<T>? = null
    InstrumentationRegistry.getInstrumentation().runOnMainSync { result = runCatching(block) }
    return checkNotNull(result).getOrThrow()
}

/** Waits up to [timeoutMs] for [condition], checked on the calling thread. */
internal fun waitFor(timeoutMs: Long = 30_000, condition: () -> Boolean) {
    val end = System.currentTimeMillis() + timeoutMs
    while (!condition()) {
        if (System.currentTimeMillis() > end) throw TimeoutException("Condition not met")
        Thread.sleep(50)
    }
}

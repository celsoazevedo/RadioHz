package com.celsoazevedo.radiohz.playback

import com.celsoazevedo.radiohz.playback.recording.adtsFrames
import com.celsoazevedo.radiohz.playback.recording.mp3Frames
import com.celsoazevedo.radiohz.playback.recording.oggPages
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.zip.GZIPOutputStream
import kotlin.random.Random
import mockwebserver3.MockResponseBody
import okio.Buffer
import okio.BufferedSink

// What a hostile or broken server sends in place of a stream (docs/quality.md, untrusted data),
// made from the tone fixtures in the tests, for the Hostile*Test classes.

/** [size] bytes of noise, the same for the same [seed]. */
internal fun noise(size: Int, seed: Int = 1): ByteArray = Random(seed).nextBytes(size)

/** A web page, as a server sends in place of a stream that has moved. */
internal val webPage: ByteArray =
    ("<!doctype html><html><head><title>Radio</title></head><body>" +
            "<p>This stream has moved.</p>".repeat(200) +
            "</body></html>")
        .toByteArray()

/** [size] zero bytes, gzipped: about a thousandth of the size, as a gzip bomb sends it. */
internal fun gzipBomb(size: Int): ByteArray {
    val out = Buffer()
    GZIPOutputStream(out.outputStream()).use { gzip ->
        val zeros = ByteArray(64 * 1024)
        repeat(size / zeros.size) { gzip.write(zeros) }
    }
    return out.readByteArray()
}

/** The frames of an MP3 stream, [mp3], with one in [every] cut to half its length. */
internal fun truncatedMp3Frames(mp3: ByteArray, every: Int): ByteArray =
    mp3Frames(mp3)
        .mapIndexed { i, frame ->
            if (i % every == every - 1) frame.bytes.copyOf(frame.bytes.size / 2) else frame.bytes
        }
        .reduce(ByteArray::plus)

/** The frames of an MP3 stream, [mp3], all in channel [mode] (0 stereo, 3 mono). */
internal fun mp3InChannelMode(mp3: ByteArray, mode: Int): ByteArray =
    mp3Frames(mp3)
        .map { frame ->
            frame.bytes.copyOf().also {
                it[3] = ((it[3].toInt() and 0x3F) or (mode shl 6)).toByte()
            }
        }
        .reduce(ByteArray::plus)

/**
 * An ADTS stream, [adts], with damaged headers: every fifth frame names no sampling rate, every
 * seventh says it is only its header long, every eleventh names no channels, and every thirteenth
 * says it is as long as a header allows.
 */
internal fun damagedAdtsHeaders(adts: ByteArray): ByteArray =
    adtsFrames(adts)
        .mapIndexed { i, frame ->
            val bytes = frame.bytes.copyOf()
            fun length(length: Int) {
                bytes[3] = ((bytes[3].toInt() and 0xFC) or (length shr 11)).toByte()
                bytes[4] = (length shr 3).toByte()
                bytes[5] = ((bytes[5].toInt() and 0x1F) or ((length and 7) shl 5)).toByte()
            }
            when {
                i % 5 == 4 -> bytes[2] = (bytes[2].toInt() or 0x3C).toByte()
                i % 7 == 6 -> length(7)
                i % 11 == 10 -> {
                    bytes[2] = (bytes[2].toInt() and 0xFE).toByte()
                    bytes[3] = (bytes[3].toInt() and 0x3F).toByte()
                }
                i % 13 == 12 -> length(8191)
            }
            bytes
        }
        .reduce(ByteArray::plus)

/** An Ogg stream, [ogg], with one byte of every page's body after the first two changed. */
internal fun badOggCrcs(ogg: ByteArray): ByteArray =
    oggPages(ogg)
        .mapIndexed { i, page ->
            val bytes = page.bytes.copyOf()
            if (i >= 2 && page.body.isNotEmpty()) {
                val at = bytes.size - page.body.size / 2 - 1
                bytes[at] = (bytes[at].toInt() xor 0x5A).toByte()
            }
            bytes
        }
        .reduce(ByteArray::plus)

/** The pages of an Ogg stream, [ogg], without its first: an Opus stream without its OpusHead. */
internal fun withoutFirstPage(ogg: ByteArray): ByteArray =
    oggPages(ogg).drop(1).map { it.bytes }.reduce(ByteArray::plus)

/** The pages of an Ogg stream, [ogg], with its first two, the headers, repeated after them. */
internal fun withHeadersRepeated(ogg: ByteArray): ByteArray {
    val pages = oggPages(ogg).map { it.bytes }
    return (pages.take(2) + pages.take(2) + pages.drop(2)).reduce(ByteArray::plus)
}

/**
 * A native FLAC stream, [flac], with one byte changed in every third kilobyte after its metadata:
 * damaged frames, and frame headers that no longer check.
 */
internal fun damagedFlac(flac: ByteArray): ByteArray =
    flac.copyOf().also { bytes ->
        for (at in 8 * 1024 until bytes.size step 3 * 1024) {
            bytes[at] = (bytes[at].toInt() xor 0xA5).toByte()
        }
    }

/**
 * A body that sends [chunk] again and again until the client hangs up, which [hungUp] tells, or
 * until it has sent [limit] bytes; [sent] counts what it has sent.
 */
internal class EndlessBody(
    private val chunk: ByteArray,
    private val limit: Long = Long.MAX_VALUE,
) : MockResponseBody {
    val hungUp = CountDownLatch(1)

    @Volatile
    var sent = 0L
        private set

    override val contentLength = -1L

    override fun writeTo(sink: BufferedSink) {
        try {
            while (sent < limit) {
                sink.write(chunk)
                sink.flush()
                sent += chunk.size
            }
        } catch (_: IOException) {
            hungUp.countDown()
        }
    }
}

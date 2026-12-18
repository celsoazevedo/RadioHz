package com.celsoazevedo.radiohz.playback

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.sin

/**
 * A tone of [seconds] seconds, AAC-LC at 44.1 kHz in stereo, encoded by the phone's own encoder and
 * framed as ADTS, as stations send it and as the recorder saves it. The emulator tests make it here
 * because the tone fixtures live with the JVM tests.
 */
internal fun adtsTone(seconds: Int): ByteArray {
    val format =
        MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 96_000)
        }
    val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
    encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
    encoder.start()
    val out = ByteArrayOutputStream()
    val totalFrames = seconds * RATE
    var written = 0
    var inputDone = false
    val info = MediaCodec.BufferInfo()
    while (true) {
        if (!inputDone) {
            val index = encoder.dequeueInputBuffer(10_000)
            if (index >= 0) {
                val buffer = checkNotNull(encoder.getInputBuffer(index))
                val frames = minOf(buffer.remaining() / 4, totalFrames - written, 1024)
                repeat(frames) { i ->
                    val sample =
                        (8_000 * sin(2 * PI * 440 * (written + i) / RATE)).toInt().toShort()
                    buffer
                        .put((sample.toInt() and 0xff).toByte())
                        .put((sample.toInt() shr 8).toByte())
                    buffer
                        .put((sample.toInt() and 0xff).toByte())
                        .put((sample.toInt() shr 8).toByte())
                }
                written += frames
                inputDone = written == totalFrames
                val flags = if (inputDone) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0
                encoder.queueInputBuffer(index, 0, frames * 4, written * 1_000_000L / RATE, flags)
            }
        }
        val index = encoder.dequeueOutputBuffer(info, 10_000)
        if (index < 0) continue
        val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
        if (!config && info.size > 0) {
            val frame = ByteArray(info.size)
            checkNotNull(encoder.getOutputBuffer(index)).get(frame)
            out.write(adtsHeader(frame.size))
            out.write(frame)
        }
        encoder.releaseOutputBuffer(index, false)
        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
    }
    encoder.release()
    return out.toByteArray()
}

/** An ADTS header for one AAC-LC frame of [size] bytes at 44.1 kHz in stereo, without CRC. */
private fun adtsHeader(size: Int): ByteArray {
    val length = size + 7
    val profile = 1 // AAC-LC, object type 2, minus 1
    val rateIndex = 4 // 44.1 kHz
    val channels = 2
    return byteArrayOf(
        0xff.toByte(),
        0xf1.toByte(),
        ((profile shl 6) or (rateIndex shl 2) or (channels shr 2)).toByte(),
        (((channels and 3) shl 6) or (length shr 11)).toByte(),
        ((length shr 3) and 0xff).toByte(),
        (((length and 7) shl 5) or 0x1f).toByte(),
        0xfc.toByte(),
    )
}

private const val RATE = 44_100

/**
 * A tiny HTTP server on the loopback address for the emulator tests, which have no MockWebServer:
 * every request gets [body] as [contentType], its length stated, so that its end is the stream's
 * end and is not opened again underneath as a live stream's would be (docs/playback.md, live
 * behaviour). When the request asks for ICY metadata, the body carries a block every [ICY_INTERVAL]
 * bytes, the first holding `StreamTitle='[title]';`.
 */
internal class ToneServer(
    private val body: ByteArray,
    private val contentType: String,
    private val title: String,
) : AutoCloseable {
    private val socket = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))

    /** How many requests have been answered. */
    @Volatile
    var requests = 0
        private set

    val url: String = "http://127.0.0.1:${socket.localPort}/live.aac"

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { answer(client) }
            }
        }
    }

    /**
     * Reads the whole request before it answers: closing a socket with bytes of the request still
     * unread resets the connection, and the player, still reading the answer, fails.
     */
    private fun answer(client: Socket) = client.use {
        val headers = generateSequence { readLine(it) }.takeWhile(String::isNotEmpty).toList()
        val icy = headers.any { line -> line.equals("Icy-MetaData: 1", ignoreCase = true) }
        requests++
        val output = it.getOutputStream()
        val answer = if (icy) withIcy(body) else body
        val head =
            "HTTP/1.1 200 OK\r\nContent-Type: $contentType\r\nConnection: close\r\n" +
                "Content-Length: ${answer.size}\r\n" +
                (if (icy) "icy-metaint: $ICY_INTERVAL\r\n" else "") +
                "\r\n"
        output.write(head.toByteArray())
        runCatching { output.write(answer) }
    }

    private fun withIcy(audio: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        var start = 0
        var first = true
        while (start + ICY_INTERVAL <= audio.size) {
            out.write(audio, start, ICY_INTERVAL)
            val metadata = if (first) "StreamTitle='$title';".toByteArray() else ByteArray(0)
            val blocks = (metadata.size + 15) / 16
            out.write(blocks)
            out.write(metadata.copyOf(blocks * 16))
            first = false
            start += ICY_INTERVAL
        }
        out.write(audio, start, audio.size - start)
        return out.toByteArray()
    }

    private fun readLine(client: Socket): String {
        val input = client.getInputStream()
        val line = StringBuilder()
        while (true) {
            val c = input.read()
            if (c == -1 || c == '\n'.code) break
            if (c != '\r'.code) line.append(c.toChar())
        }
        return line.toString()
    }

    override fun close() = socket.close()

    private companion object {
        const val ICY_INTERVAL = 4_000
    }
}

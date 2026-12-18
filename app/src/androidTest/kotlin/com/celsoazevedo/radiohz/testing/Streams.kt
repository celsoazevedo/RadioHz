package com.celsoazevedo.radiohz.testing

import androidx.test.platform.app.InstrumentationRegistry
import mockwebserver3.MockResponse
import mockwebserver3.MockResponseBody
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okio.BufferedSink

/** The bytes of a tone fixture in app/src/test/resources/recording, from the test APK's assets. */
fun fixture(name: String): ByteArray =
    InstrumentationRegistry.getInstrumentation().context.assets.open(name).use { it.readBytes() }

/**
 * The ICY metadata interval: a prime, so blocks fall anywhere within frames, as in the JVM tests.
 */
const val ICY_INTERVAL = 997

/**
 * A live stream's answer to [request]: [audio], which must hold whole frames, sent again and again
 * at [bytesPerSecond] after a first burst of two seconds, as a station sends it, with no length,
 * until the player goes or [endAfter] bytes have been sent (the stream ends and the socket closes).
 * When the request asks for ICY metadata, as Media3 does, a block follows every [ICY_INTERVAL]
 * bytes: `StreamTitle='<title>';` and, with [streamUrl], `StreamUrl='<streamUrl>';` whenever
 * [title] gives something new, empty blocks otherwise.
 */
fun liveStream(
    request: RecordedRequest,
    audio: ByteArray,
    bytesPerSecond: Int,
    contentType: String = "audio/aac",
    title: () -> String? = { null },
    streamUrl: String? = null,
    endAfter: Long = Long.MAX_VALUE,
): MockResponse {
    val icy = request.headers["Icy-MetaData"] == "1"
    val body = LiveBody(audio, bytesPerSecond, endAfter, if (icy) title else null, streamUrl)
    return MockResponse.Builder()
        .addHeader("Content-Type", contentType)
        .apply { if (icy) addHeader("icy-metaint", ICY_INTERVAL.toString()) }
        .body(body)
        .removeHeader("Content-Length")
        .onResponseEnd(SocketEffect.CloseSocket())
        .build()
}

private class LiveBody(
    private val audio: ByteArray,
    private val bytesPerSecond: Int,
    private val endAfter: Long,
    private val title: (() -> String?)?,
    private val streamUrl: String?,
) : MockResponseBody {
    override val contentLength = -1L

    /** Writes until [endAfter], or until the player closes the connection and a write throws. */
    override fun writeTo(sink: BufferedSink) {
        val start = System.nanoTime()
        val burst = 2L * bytesPerSecond
        var sent = 0L
        var position = 0
        var sinceBlock = 0
        var lastTitle: String? = null
        while (sent < endAfter) {
            val room = if (title != null) ICY_INTERVAL - sinceBlock else Int.MAX_VALUE
            val count =
                minOf(1024, audio.size - position, room).toLong().coerceAtMost(endAfter - sent)
            sink.write(audio, position, count.toInt())
            position = (position + count.toInt()) % audio.size
            sent += count
            sinceBlock += count.toInt()
            if (title != null && sinceBlock == ICY_INTERVAL) {
                val now = title.invoke()
                val text =
                    if (now != null && now != lastTitle) {
                        "StreamTitle='$now';" + (streamUrl?.let { "StreamUrl='$it';" } ?: "")
                    } else {
                        ""
                    }
                lastTitle = now ?: lastTitle
                val bytes = text.toByteArray()
                val blocks = (bytes.size + 15) / 16
                sink.writeByte(blocks)
                sink.write(bytes.copyOf(blocks * 16))
                sinceBlock = 0
            }
            sink.flush()
            val due = start + (sent - burst).coerceAtLeast(0) * 1_000_000_000 / bytesPerSecond
            val wait = due - System.nanoTime()
            if (wait > 0) Thread.sleep(wait / 1_000_000, (wait % 1_000_000).toInt())
        }
    }
}

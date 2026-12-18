package com.celsoazevedo.radiohz.playback

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer

/**
 * A local server for the player's tests: each path answers as the test says, and every request is
 * kept. A path with no answer gets 404.
 */
internal class StreamServer : AutoCloseable {
    private val server = MockWebServer()
    private val answers = ConcurrentHashMap<String, (Int) -> MockResponse>()
    private val received = CopyOnWriteArrayList<RecordedRequest>()

    init {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    received += request
                    val path = request.url.encodedPath
                    val answer = answers[path] ?: return MockResponse.Builder().code(404).build()
                    return answer(received.count { it.url.encodedPath == path })
                }
            }
        server.start()
    }

    /** Every request, in order. */
    val requests: List<RecordedRequest>
        get() = received.toList()

    /** How many requests [path] has had. */
    fun requestsTo(path: String): Int = received.count { it.url.encodedPath == path }

    fun url(path: String): String = server.url(path).toString()

    /** Answers [path] with [answer] for its nth request, counting from 1. */
    fun answer(path: String, answer: (Int) -> MockResponse) {
        answers[path] = answer
    }

    /** Answers [path] with [response] every time. */
    fun answer(path: String, response: MockResponse) = answer(path) { response }

    override fun close() = server.close()
}

/** The bytes of a tone fixture in `app/src/test/resources/recording/`. */
internal fun fixture(name: String): ByteArray =
    checkNotNull(StreamServer::class.java.classLoader?.getResourceAsStream("recording/$name")) {
            "No fixture $name"
        }
        .use { it.readBytes() }

/** [bytes] repeated [times] times: a longer stream of the same frames. */
internal fun repeated(bytes: ByteArray, times: Int): ByteArray =
    Buffer().apply { repeat(times) { write(bytes) } }.readByteArray()

/** A stream answer: [audio] as [contentType], with any [headers] as name and value. */
internal fun audio(
    audio: ByteArray,
    contentType: String = "audio/aac",
    vararg headers: Pair<String, String>,
): MockResponse =
    MockResponse.Builder()
        .addHeader("Content-Type", contentType)
        .apply { headers.forEach { (name, value) -> addHeader(name, value) } }
        .body(Buffer().write(audio))
        .build()

/** A playlist answer: [text] as [contentType]. */
internal fun text(text: String, contentType: String = "audio/x-scpls"): MockResponse =
    MockResponse.Builder().addHeader("Content-Type", contentType).body(text).build()

/** The ICY metadata interval of [withIcy]: a prime, so blocks fall anywhere within frames. */
internal const val ICY_INTERVAL = 997

/**
 * [audio] with an ICY metadata block after every [ICY_INTERVAL] bytes, as SHOUTcast and Icecast
 * send when asked with `Icy-MetaData: 1`. Block n holds `StreamTitle='titles[n]';`, or is empty (no
 * change) once [titles] is used up or where it holds null. Serve it with the header `icy-metaint`
 * set to [ICY_INTERVAL].
 */
internal fun withIcy(audio: ByteArray, titles: List<String?>): ByteArray =
    withIcyBlocks(audio, titles.map { title -> title?.let { "StreamTitle='$it';".toByteArray() } })

/**
 * [audio] with ICY metadata blocks as [withIcy] sends them, block n holding [blocks] n as it is,
 * after every [interval] bytes.
 */
internal fun withIcyBlocks(
    audio: ByteArray,
    blocks: List<ByteArray?>,
    interval: Int = ICY_INTERVAL,
): ByteArray {
    val out = Buffer()
    var block = 0
    var start = 0
    while (start < audio.size) {
        val end = minOf(start + interval, audio.size)
        out.write(audio, start, end - start)
        if (end - start < interval) break
        val metadata = blocks.getOrNull(block++) ?: ByteArray(0)
        val units = (metadata.size + 15) / 16
        out.writeByte(units)
        out.write(metadata.copyOf(units * 16))
        start = end
    }
    return out.readByteArray()
}

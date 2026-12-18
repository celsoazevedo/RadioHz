package com.celsoazevedo.radiohz.testing

import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import javax.net.ssl.SSLSocketFactory
import kotlin.concurrent.thread
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest

/**
 * A local server on 127.0.0.1, over HTTPS when given [https]: each path answers as the test says,
 * and every request is kept. A path with no answer of its own takes the answer of the longest
 * prefix given with [answerPrefix]; with neither, it gets 404. It mirrors the JVM tests'
 * StreamServer, which emulator tests cannot compile against.
 */
class LocalServer(https: SSLSocketFactory? = null) : AutoCloseable {
    private val server = MockWebServer()
    private val answers = ConcurrentHashMap<String, (RecordedRequest) -> MockResponse>()
    private val prefixAnswers = ConcurrentHashMap<String, (RecordedRequest) -> MockResponse>()
    private val received = CopyOnWriteArrayList<RecordedRequest>()
    private val scheme = if (https != null) "https" else "http"

    init {
        https?.let(server::useHttps)
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    received += request
                    val path = request.url.encodedPath
                    val answer =
                        answers[path]
                            ?: prefixAnswers.entries
                                .filter { path.startsWith(it.key) }
                                .maxByOrNull { it.key.length }
                                ?.value
                    return answer?.invoke(request) ?: MockResponse.Builder().code(404).build()
                }
            }
        // Started off the calling thread, which may be the main thread: binding is not network
        // use, but Android counts any socket work there as such.
        thread { server.start(LOOPBACK, 0) }.join()
    }

    val port: Int
        get() = server.port

    /** Every request, in order. */
    val requests: List<RecordedRequest>
        get() = received.toList()

    /** How many requests [path] has had. */
    fun requestsTo(path: String): Int = received.count { it.url.encodedPath == path }

    /** The address of [path] on this server, by its numeric address. */
    fun url(path: String): String = "$scheme://127.0.0.1:$port$path"

    /** Answers [path] with what [answer] makes of each request. */
    fun answer(path: String, answer: (RecordedRequest) -> MockResponse) {
        answers[path] = answer
    }

    /** Answers [path] with [response] every time. */
    fun answer(path: String, response: MockResponse) = answer(path) { response }

    /** Answers every path that starts with [prefix] and has no answer of its own. */
    fun answerPrefix(prefix: String, answer: (RecordedRequest) -> MockResponse) {
        prefixAnswers[prefix] = answer
    }

    override fun close() = server.close()

    companion object {
        val LOOPBACK: InetAddress = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
    }
}

package com.celsoazevedo.radiohz.playback.cast

import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * A Cast device on this computer, without TLS, which the client is given as an open socket: it
 * answers as Google's Default Media Receiver does, and [say] has it speak by itself. It proves
 * itself with the tests' own certificates.
 */
internal class FakeCastDevice : AutoCloseable {
    private val server = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
    val address: InetAddress = server.inetAddress
    val port = server.localPort

    /** What the client sent, as "type" or for a stream "LOAD url", in order; no heartbeats. */
    val heard = CopyOnWriteArrayList<String>()

    @Volatile var session: String? = null
    @Volatile var app = DEFAULT_RECEIVER
    @Volatile var media = 0
    @Volatile var url: String? = null
    @Volatile var playing = "PLAYING"
    @Volatile var volume = "0.5"

    /** The request numbers of the last LOAD and LAUNCH, to answer them late. */
    @Volatile var lastLoad = 0
    @Volatile var lastLaunch = 0

    /** What the last LOAD said of its stream. */
    @Volatile var asset: JsonObject? = null

    /** Whether the device answers a stream, starts its player, and can be reached at all. */
    @Volatile var answersLoad = true
    @Volatile var launches = true
    @Volatile var failsLoad = false
    @Volatile var failsPause = false
    @Volatile var reachable = true

    /** What the device answers to a challenge to prove itself; null for not a word. */
    @Volatile var proves: (ByteArray) -> ByteArray? = { TestCastCertificates.proof(it) }

    @Volatile private var client: Link? = null
    private var sessions = 0
    private val pongs = AtomicInteger()

    private class Link(val socket: Socket) {
        @Volatile var silent = false
    }

    private val accepting =
        thread(isDaemon = true) {
            try {
                while (true) serve(Link(server.accept()))
            } catch (_: IOException) {
                // Closed.
            }
        }

    fun connect(): CastConnection {
        if (!reachable) throw IOException("No route to host")
        return CastConnection(
            Socket(address, port).apply { soTimeout = SILENT_MS },
            CastAuthentication(
                TestCastCertificates.connection,
                listOf(TestCastCertificates.root),
            ),
        )
    }

    /** Drops the connection, as a device that restarts. */
    fun hangUp() {
        client?.socket?.close()
    }

    /**
     * Loses all that either side sends on this connection from now on, and says nothing of it, as
     * Wi-Fi that goes away; a new connection works.
     */
    fun loseConnection() {
        client?.silent = true
    }

    override fun close() {
        server.close()
        hangUp()
        accepting.join(5_000)
    }

    suspend fun untilHeard(what: String, times: Int = 1) =
        withTimeout(10.seconds) { while (heard.count { it == what } < times) delay(5) }

    /** Returns once the client has taken in all that the device said before. */
    suspend fun untilTakenIn() {
        val before = pongs.get()
        say(NS_HEARTBEAT, """{"type":"PING"}""")
        withTimeout(10.seconds) { while (pongs.get() == before) delay(5) }
    }

    private fun serve(link: Link) {
        client = link
        thread(isDaemon = true) {
            try {
                while (true) {
                    val message = link.socket.getInputStream().readCastMessage()
                    if (!link.silent) answer(message, link)
                }
            } catch (_: IOException) {
                // The client or the test hung up.
            }
        }
    }

    private fun answer(message: CastMessage, link: Link) {
        if (message.namespace == NS_AUTHENTICATION) {
            // Over the connection it came by: a proof is of that one only.
            proves(message.binary!!)?.let { send(proofMessage(it), link) }
            heard += "CHALLENGE"
            return
        }
        val body = Json.parseToJsonElement(message.text).jsonObject
        val type = body.getValue("type").jsonPrimitive.content
        val request = body["requestId"]?.jsonPrimitive?.content?.toInt() ?: 0
        if (type == "PING") return say(NS_HEARTBEAT, """{"type":"PONG"}""")
        if (type == "PONG") {
            pongs.incrementAndGet()
            return
        }
        (body["media"] as? JsonObject)?.let { asset = it }
        val url = (body["media"] as? JsonObject)?.get("contentId")?.jsonPrimitive?.content
        when (message.namespace) {
            NS_RECEIVER ->
                when (type) {
                    "LAUNCH" -> {
                        lastLaunch = request
                        if (launches) launch(request)
                    }
                    "STOP" -> {
                        session = null
                        this.url = null
                        status(request)
                    }
                    "SET_VOLUME" -> {
                        volume = body.getValue("volume").jsonObject.getValue("level").toString()
                        status(request)
                    }
                    else -> status(request)
                }
            NS_MEDIA -> onMedia(type, request, url)
        }
        // Last, so that what a test waits for here has also been answered.
        heard += listOfNotNull(type, url).joinToString(" ")
    }

    /** Starts the player, and says so as the answer to [request]. */
    fun launch(request: Int) {
        session = "session-${++sessions}"
        status(request)
    }

    private fun onMedia(type: String, request: Int, stream: String?) {
        when (type) {
            "LOAD" -> {
                lastLoad = request
                if (!answersLoad) return
                if (failsLoad) {
                    return say(NS_MEDIA, """{"type":"LOAD_FAILED","requestId":$request}""")
                }
                take(stream)
                mediaStatus(playing, request = request)
            }
            "PAUSE" -> {
                if (failsPause) {
                    return say(NS_MEDIA, """{"type":"INVALID_REQUEST","requestId":$request}""")
                }
                playing = "PAUSED"
                mediaStatus(playing, request = request)
            }
            "STOP" -> {
                mediaStatus("IDLE", idle = "CANCELLED", request = request)
                url = null
            }
            "GET_STATUS" ->
                if (url == null) {
                    say(NS_MEDIA, """{"type":"MEDIA_STATUS","requestId":$request,"status":[]}""")
                } else {
                    mediaStatus(playing, request = request)
                }
        }
    }

    /** Plays [stream] as its next, without a word. */
    fun take(stream: String?) {
        media++
        url = stream
        playing = "PLAYING"
    }

    /** The device's status: its volume and its player, if any. */
    fun status(
        request: Int = 0,
        volume: String = """"level":${this.volume},"controlType":"attenuation"""",
    ) {
        val player = session?.let {
            """{"appId":"$app","sessionId":"$it","transportId":"player",
                    "displayName":"Default Media Receiver"}"""
        }
        say(
            NS_RECEIVER,
            """{"type":"RECEIVER_STATUS","requestId":$request,
                "status":{"volume":{$volume},"applications":[${player.orEmpty()}]}}""",
        )
    }

    /** The player's status, of the stream it has or of [id]. */
    fun mediaStatus(state: String, idle: String? = null, request: Int = 0, id: Int = media) {
        val reason = idle?.let { ""","idleReason":"$it"""" }.orEmpty()
        say(
            NS_MEDIA,
            """{"type":"MEDIA_STATUS","requestId":$request,"status":[{"mediaSessionId":$id,
                "playerState":"$state"$reason,"media":{"contentId":"$url"}}]}""",
        )
    }

    /** The player closes its connection to the client, and stays. */
    fun closePlayerConnection() = say(NS_CONNECTION, """{"type":"CLOSE"}""", from = "player")

    fun say(
        namespace: String,
        text: String,
        from: String = if (namespace == NS_MEDIA) "player" else RECEIVER,
    ) {
        send(CastMessage(from, "*", namespace, text))
    }

    /** Gives [proof] as the answer to the challenge of the present connection. */
    fun prove(proof: ByteArray) = send(proofMessage(proof))

    private fun proofMessage(proof: ByteArray) =
        CastMessage(RECEIVER, "*", NS_AUTHENTICATION, text = "", binary = proof)

    private fun send(message: CastMessage, link: Link? = client) {
        if (link == null || link.silent) return
        synchronized(this) { link.socket.getOutputStream().writeCastMessage(message) }
    }

    private companion object {
        /** Longer than some heartbeats of the tests' timing, as in the app. */
        const val SILENT_MS = 400
    }
}

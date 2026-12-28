package com.celsoazevedo.radiohz.playback.cast

import com.celsoazevedo.radiohz.data.DebugLog
import com.celsoazevedo.radiohz.data.counted
import com.celsoazevedo.radiohz.playback.cast.dlna.dlnaProfileOf
import java.io.Closeable
import java.io.IOException
import java.net.Inet6Address
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.concurrent.thread
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * A small HTTP server for the device cast to, on the phone's [address] and a free port: it serves
 * [stream] and the station's [picture], and nothing else, from the moment it is made until [close].
 *
 * It is the one place where the app listens on a network, and it is safe there because:
 * - it listens only while a station is cast through the phone, and only on the address of the
 *   network the device is on: not on mobile data, a VPN or any other network of the phone's;
 * - a connection from outside that network is closed at once ([admits]);
 * - the stream's path is a random token of 128 bits, new each time, told to the device alone, and
 *   compared in the same time whatever is asked, and so is the picture's; every other path gets the
 *   same answer;
 * - it only ever sends the sound of the station playing and its logo. Of a request it uses the
 *   method, the path and whether it has DLNA's two headers, repeats none of it, and logs none of
 *   it;
 * - a request may be [MAX_REQUEST_BYTES] long and take [Limits.request]; at most [MAX_ASKING]
 *   connections may be asking and [MAX_PLAYING] playing at once, and each is held to a fixed amount
 *   of memory.
 *
 * What someone on the same network could do at worst: find the open port, and learn that the phone
 * serves something over HTTP there; keep opening connections, and so use some of the phone's
 * battery and keep the device from connecting for as long as they do; and, where they can read
 * others' traffic on that network, see the tokens and the logo, listen to the station, and take the
 * place of the device, which then stops. It is plain HTTP since no device would accept a
 * certificate the phone made itself. They cannot reach anything else in the app or on the phone,
 * choose or change what plays, or learn a station's address.
 *
 * Devices differ in how they fetch a stream: a Cast device asks once, and again if it lost the
 * connection. DLNA renderers may ask with HEAD first, speak HTTP/1.0, open one connection to look
 * at the stream and another to play it, before they close the first, and want DLNA's headers. So
 * two connections may play at once. A third ends the oldest; and a newer one ends one that has
 * taken nothing for [Limits.stalled], such as one the device lost.
 */
internal class RelayServer(
    address: InetAddress,
    private val stream: RelayStream,
    private val limits: Limits = Limits(),
    /** The address in [url], where the device reaches [address] by another (PhoneAddress.given). */
    given: InetAddress = address,
    /**
     * Told each time the stream is asked for, by anyone the server [admits], on any thread, and
     * whether to be sent it: a HEAD asks for its head alone.
     */
    private val onAsked: (sent: Boolean) -> Unit = {},
    private val admits: (InetAddress) -> Boolean,
) : Closeable {
    /** How long a connection may take; tests shorten them. */
    class Limits(
        /** To send its whole request. */
        val request: Duration = 5.seconds,
        /** To take what was sent, once a newer connection plays. */
        val stalled: Duration = 10.seconds,
    )

    private inner class Connection(val socket: Socket) {
        val reader = stream.Reader()

        /** When the write under way began. */
        @Volatile private var writingSince: TimeMark? = null

        val stalled
            get() = writingSince?.let { it.elapsedNow() > limits.stalled } == true

        fun write(bytes: ByteArray) {
            writingSince = TimeSource.Monotonic.markNow()
            socket.getOutputStream().write(bytes)
            writingSince = null
        }

        fun end() {
            reader.close()
            try {
                socket.close()
            } catch (_: IOException) {
                // Nothing is left to do with it.
            }
        }
    }

    private val listening = ServerSocket(ANY_FREE_PORT, MAX_ASKING, address)

    private val path = "/" + token()

    private class Picture(val path: String, val jpeg: ByteArray)

    @Volatile private var picture: Picture? = null

    private val origin =
        given.hostAddress.orEmpty().substringBefore('%').let { host ->
            val name = if (given is Inet6Address) "[$host]" else host
            "http://$name:${listening.localPort}"
        }

    /** The stream's address. */
    val url = origin + path

    /** Serves [jpeg] as the station's picture, in place of any before, and returns its address. */
    fun picture(jpeg: ByteArray): String {
        val new = Picture("/" + token(), jpeg)
        picture = new
        return origin + new.path
    }

    // The open connections, oldest first; under the lock on this.
    private val asking = ArrayDeque<Connection>()
    private val playing = ArrayDeque<Connection>()
    private var closed = false

    init {
        relayThread("listen", ::listen)
    }

    /** Stops listening and ends every connection. Quick, and may be called on any thread. */
    @Synchronized
    override fun close() {
        closed = true
        try {
            listening.close()
        } catch (_: IOException) {
            // Nothing is left to do with it.
        }
        (asking + playing).forEach { it.end() }
        stream.close()
    }

    private fun listen() {
        while (!listening.isClosed) {
            try {
                val connection = Connection(listening.accept())
                if (admits(connection.socket.inetAddress) && admit(connection)) {
                    relayThread("connection") { serve(connection) }
                } else {
                    connection.end()
                }
            } catch (_: IOException) {
                // Closed; or a connection failed as it was accepted, or the phone is out of
                // sockets, which passes.
                if (!listening.isClosed) Thread.sleep(ACCEPT_AGAIN_MS)
            }
        }
    }

    /**
     * Lets [connection] ask, in place of the one that has been asking for longest when there are
     * too many: a device asks as soon as it connects, and one that only holds a place does not.
     */
    @Synchronized
    private fun admit(connection: Connection): Boolean {
        if (closed) return false
        if (asking.size == MAX_ASKING) asking.removeFirst().end()
        return asking.add(connection)
    }

    private fun serve(connection: Connection) {
        try {
            val request = readRequest(connection.socket) ?: return
            val asksPicture = picture?.takeIf { request.asks(it.path) }
            when {
                !request.asks(path) && asksPicture == null ->
                    connection.write(answer("404 Not Found"))
                request.method != "GET" && request.method != "HEAD" ->
                    connection.write(answer("405 Method Not Allowed", "Allow: GET, HEAD"))
                asksPicture != null -> {
                    connection.write(pictureAnswer(request, asksPicture.jpeg.size))
                    if (request.method == "GET") connection.write(asksPicture.jpeg)
                }
                request.method == "HEAD" -> {
                    onAsked(false)
                    connection.write(streamAnswer(request))
                }
                play(connection) -> {
                    onAsked(true)
                    connection.write(streamAnswer(request))
                    var first = true
                    while (true) {
                        connection.write(connection.reader.read() ?: break)
                        if (first) DebugLog.add("relay: the first sound sent")
                        first = false
                        endStalledBefore(connection)
                    }
                }
            }
        } catch (_: IOException) {
            // The device went, or the connection was ended here.
        } finally {
            leave(connection)
        }
    }

    /** Gives [connection] the stream; false if the server was closed meanwhile. */
    @Synchronized
    private fun play(connection: Connection): Boolean {
        if (closed || !asking.remove(connection)) return false
        if (playing.size == MAX_PLAYING) playing.removeFirst().end()
        playing.add(connection)
        DebugLog.add("relay: playing to ${counted(playing.size, "connection", "connections")}")
        return true
    }

    @Synchronized
    private fun endStalledBefore(connection: Connection) {
        val stalled = playing.takeWhile { it !== connection }.filter { it.stalled }
        stalled.forEach { it.end() }
        playing.removeAll(stalled)
    }

    @Synchronized
    private fun leave(connection: Connection) {
        connection.end()
        asking.remove(connection)
        if (playing.remove(connection)) DebugLog.add("relay: a connection ended")
    }

    /** What is used of a request. */
    private class Request(
        val method: String,
        val path: String,
        val asksTransferMode: Boolean,
        val asksContentFeatures: Boolean,
    ) {
        /** Whether it is for [secret], compared in the same time whatever is asked. */
        fun asks(secret: String) = MessageDigest.isEqual(path.toByteArray(), secret.toByteArray())
    }

    /**
     * Reads a request's line and headers from [socket]; null for one too long, too slow or cut
     * short, which gets no answer. A `Range` is not used: a device may ask for the stream from byte
     * 0, and is given it whole, as HTTP allows.
     */
    private fun readRequest(socket: Socket): Request? {
        socket.sendBufferSize = SEND_BUFFER_BYTES
        val until = TimeSource.Monotonic.markNow() + limits.request
        val input = socket.getInputStream()
        val bytes = ByteArray(MAX_REQUEST_BYTES)
        var size = 0
        while (true) {
            // At least 1: 0 would wait for ever.
            val left = -until.elapsedNow()
            if (left < 1.milliseconds || size == bytes.size) return null
            socket.soTimeout = left.inWholeMilliseconds.toInt()
            val read = input.read(bytes, size, bytes.size - size)
            if (read < 0) return null
            val from = maxOf(0, size - BLANK_LINE.length + 1)
            size += read
            if (BLANK_LINE in String(bytes, from, size - from, Charsets.ISO_8859_1)) break
        }
        val lines = String(bytes, 0, size, Charsets.ISO_8859_1).split("\r\n")
        // The method, the path and the version.
        val words = lines[0].split(' ')
        fun has(header: String) = lines.any { it.startsWith("$header:", ignoreCase = true) }
        return Request(
            method = words[0],
            path = words.getOrElse(1) { "" },
            asksTransferMode = has(TRANSFER_MODE),
            asksContentFeatures = has("get$CONTENT_FEATURES"),
        )
    }

    /**
     * The head of the stream: without a length, since it does not end; not to be kept by any cache;
     * and open to the web page that Cast devices play media in, which is of another origin.
     */
    private fun streamAnswer(request: Request): ByteArray {
        val headers =
            mutableListOf(
                "Content-Type: ${stream.output.mimeType}",
                "Cache-Control: no-store",
                "Accept-Ranges: none",
                "Access-Control-Allow-Origin: *",
            )
        if (request.asksTransferMode) headers += "$TRANSFER_MODE: Streaming"
        if (request.asksContentFeatures) {
            headers += "$CONTENT_FEATURES: ${features(stream.output)}"
        }
        return answer("200 OK", *headers.toTypedArray())
    }

    /** The head of a picture of [size] bytes, with the stream's rules for caches and web pages. */
    private fun pictureAnswer(request: Request, size: Int): ByteArray {
        val headers =
            mutableListOf(
                "Content-Type: image/jpeg",
                "Content-Length: $size",
                "Cache-Control: no-store",
                "Access-Control-Allow-Origin: *",
            )
        if (request.asksTransferMode) headers += "$TRANSFER_MODE: Interactive"
        return answer("200 OK", *headers.toTypedArray())
    }
}

/** Runs [work] on a thread of the relay's own, which never keeps the process alive. */
internal fun relayThread(name: String, work: () -> Unit): Thread =
    thread(name = "$RELAY_THREADS-$name", isDaemon = true, block = work)

internal const val RELAY_THREADS = "cast-relay"

private fun token(): String =
    ByteArray(TOKEN_BYTES)
        .also { SecureRandom().nextBytes(it) }
        .joinToString("") {
            (it.toInt() and 0xFF).toString(16).padStart(2, '0')
        }

/** The head of an answer, after which the connection closes. */
private fun answer(status: String, vararg headers: String): ByteArray =
    (listOf("HTTP/1.1 $status") + headers + "Connection: close")
        .joinToString("\r\n", postfix = BLANK_LINE)
        .toByteArray()

/** A request's line and headers together. A Cast device's are under 1 KB. */
internal const val MAX_REQUEST_BYTES = 8 * 1024

internal const val MAX_ASKING = 4
internal const val MAX_PLAYING = 2

/**
 * What the phone's network stack holds of the stream for a connection, under 3 seconds of it: left
 * to itself it may hold megabytes for a device that reads slowly.
 */
private const val SEND_BUFFER_BYTES = 64 * 1024

/**
 * DLNA's headers: how the stream is sent, and its features, which a renderer asks for with `get` in
 * front of the name.
 */
private const val TRANSFER_MODE = "transferMode.dlna.org"
private const val CONTENT_FEATURES = "contentFeatures.dlna.org"

/**
 * DLNA's profile (`DLNA.ORG_PN`) of [output] where it has one ([dlnaProfileOf]): that of AAC in
 * ADTS goes with another content type, and is not named. Then no seeking (`OP`), whether it is
 * converted from another format (`CI`), and sent as a stream, by DLNA 1.5 (the bits of `FLAGS`,
 * whose last 24 digits are reserved).
 */
private fun features(output: RelayOutput) =
    dlnaProfileOf(output.mimeType).let { if (it == null) "" else "DLNA.ORG_PN=$it;" } +
        "DLNA.ORG_OP=00;DLNA.ORG_CI=${if (output.converted) 1 else 0};" +
        "DLNA.ORG_FLAGS=01100000000000000000000000000000"

private const val ACCEPT_AGAIN_MS = 100L
private const val TOKEN_BYTES = 16
private const val ANY_FREE_PORT = 0
private const val BLANK_LINE = "\r\n\r\n"

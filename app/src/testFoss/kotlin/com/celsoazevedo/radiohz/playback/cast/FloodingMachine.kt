package com.celsoazevedo.radiohz.playback.cast

import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * A machine on this computer that passes for a Cast device, asks for answers as fast as it can, and
 * never reads one.
 */
internal class FloodingMachine : AutoCloseable {
    private val server = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
    private val open = CopyOnWriteArrayList<Socket>()

    /** How many connections the client has ended. */
    @Volatile
    var hungUpOn = 0
        private set

    /**
     * The most questions that a client held at once: those it had read, but for those whose answer
     * it had written, on one connection.
     */
    @Volatile
    var mostHeld = 0
        private set

    // The answer goes to whom the question is from, so these fill the way back soon.
    private val question =
        CastMessage(
            source = "x".repeat(5_000),
            destination = "*",
            namespace = NS_HEARTBEAT,
            text = """{"type":"PING","padding":"${"x".repeat(50_000)}"}""",
        )

    init {
        thread(isDaemon = true) {
            try {
                while (true) flood(server.accept())
            } catch (_: IOException) {
                // Closed.
            }
        }
    }

    private fun flood(socket: Socket) {
        open += socket
        thread(isDaemon = true) {
            try {
                while (true) socket.getOutputStream().writeCastMessage(question)
            } catch (_: IOException) {
                // The client or the test hung up.
                hungUpOn++
            }
        }
    }

    fun connect() =
        CastConnection(
            CountedSocket().apply { soTimeout = SILENT_MS },
            CastAuthentication(TestCastCertificates.connection, listOf(TestCastCertificates.root)),
        )

    /** The client's end of a connection, which counts what it reads and writes. */
    private inner class CountedSocket : Socket(server.inetAddress, server.localPort) {
        private val questionBytes = 4 + question.encoded().size
        private var readBytes = 0L
        private val answered = AtomicInteger()

        override fun getInputStream(): InputStream =
            object : FilterInputStream(super.getInputStream()) {
                override fun read(bytes: ByteArray, from: Int, length: Int): Int =
                    super.read(bytes, from, length).also {
                        readBytes += it
                        val held = (readBytes / questionBytes).toInt() - answered.get()
                        mostHeld = maxOf(mostHeld, held)
                    }
            }

        override fun getOutputStream(): OutputStream =
            object : FilterOutputStream(super.getOutputStream()) {
                override fun write(bytes: ByteArray, from: Int, length: Int) {
                    out.write(bytes, from, length)
                    // The answers alone are as long as the name of who asks.
                    if (length > question.source.length) answered.incrementAndGet()
                }
            }
    }

    override fun close() {
        server.close()
        open.forEach { it.close() }
    }
}

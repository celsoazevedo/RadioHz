package com.celsoazevedo.radiohz.playback.cast

import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * A machine on this computer that passes for a Cast device, asks for answers as fast as it can, and
 * never reads one.
 */
internal class FloodingMachine : AutoCloseable {
    private val server = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
    private val open = CopyOnWriteArrayList<Socket>()

    /** How many bytes it has got rid of. */
    @Volatile
    var sent = 0L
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
                while (true) {
                    socket.getOutputStream().writeCastMessage(question)
                    sent += question.text.length
                }
            } catch (_: IOException) {
                // The client or the test hung up.
            }
        }
    }

    fun connect() =
        CastConnection(
            Socket(server.inetAddress, server.localPort).apply { soTimeout = 400 },
            CastAuthentication(TestCastCertificates.connection, listOf(TestCastCertificates.root)),
        )

    override fun close() {
        server.close()
        open.forEach { it.close() }
    }
}

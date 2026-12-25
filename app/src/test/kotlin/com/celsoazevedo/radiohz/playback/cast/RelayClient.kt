package com.celsoazevedo.radiohz.playback.cast

import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.nio.ByteBuffer
import org.junit.Assert.fail

/** A device's connection to the relay at [url], over a plain socket, for its tests. */
internal class RelayClient(url: String, receiveBufferBytes: Int? = null) : AutoCloseable {
    val path: String = URI(url).path
    private val socket =
        Socket().apply {
            receiveBufferBytes?.let { receiveBufferSize = it }
            connect(InetSocketAddress(InetAddress.getByName(URI(url).host), URI(url).port))
            soTimeout = GUARD_MS
        }
    private val input = DataInputStream(socket.getInputStream().buffered())

    fun send(text: String) = socket.getOutputStream().write(text.toByteArray())

    /** Asks for the stream with [method] and [headers], and returns the answer's head. */
    fun ask(
        method: String = "GET",
        path: String = this.path,
        version: String = "HTTP/1.1",
        headers: List<String> = emptyList(),
    ): List<String> {
        send(
            (listOf("$method $path $version") + headers).joinToString("\r\n", postfix = "\r\n\r\n"),
        )
        return head()
    }

    /** The lines of the answer's head. */
    fun head(): List<String> = generateSequence {
        input.readLatin1Line()
    }
        .takeWhile { it.isNotEmpty() }
        .toList()

    fun read(bytes: Int): ByteArray = ByteArray(bytes).also { input.readFully(it) }

    /** The payload of the next ADTS frame, whatever its header names. */
    fun frame(): ByteArray {
        val header = read(7)
        val length =
            ((header[3].toInt() and 3) shl 11) or
                ((header[4].toInt() and 0xFF) shl 3) or
                ((header[5].toInt() and 0xFF) shr 5)
        return read(length - 7)
    }

    /** Whether the connection ends with nothing more to read. */
    fun ended(): Boolean =
        try {
            input.read() == -1
        } catch (e: SocketTimeoutException) {
            throw e
        } catch (_: IOException) {
            // Reset, as when the server closes with something unread.
            true
        }

    /** Whether the connection has ended, skipping what was sent before, without waiting for it. */
    fun hasEnded(): Boolean {
        socket.soTimeout = 20
        try {
            val skipped = ByteArray(4_096)
            while (true) if (input.read(skipped) == -1) return true
        } catch (_: SocketTimeoutException) {
            return false
        } catch (_: IOException) {
            return true
        } finally {
            socket.soTimeout = GUARD_MS
        }
    }

    override fun close() = socket.close()

    private fun DataInputStream.readLatin1Line(): String {
        val line = StringBuilder()
        while (true) {
            val byte = read()
            if (byte < 0) throw EOFException("The connection ended in the head: $line")
            if (byte == '\n'.code) return line.toString().removeSuffix("\r")
            line.append(byte.toChar())
        }
    }
}

/** A piece of sound that says which it is. */
internal fun number(number: Int): ByteArray = ByteBuffer.allocate(4).putInt(number).array()

internal fun numbers(bytes: ByteArray): List<Int> =
    ByteBuffer.wrap(bytes).asIntBuffer().let { ints -> List(ints.remaining()) { ints.get() } }

/** Returns once this thread waits for another. */
internal fun Thread.runsUntilItWaits() =
    waitUntil("$name waits") {
        state == Thread.State.WAITING || state == Thread.State.TIMED_WAITING
    }

/** Waits until [condition] holds, and fails if it does not in [GUARD_MS]. */
internal fun waitUntil(what: String, condition: () -> Boolean) {
    val end = System.nanoTime() + GUARD_MS * 1_000_000L
    while (!condition()) {
        if (System.nanoTime() > end) fail("Not in time: $what")
        Thread.sleep(5)
    }
}

/** Waits until none of the relay's threads runs. */
internal fun assertNoRelayThreadsLeft() =
    waitUntil("the relay's threads end") {
        Thread.getAllStackTraces().keys.none { it.name.startsWith(RELAY_THREADS) }
    }

/** Long for a loopback connection on a busy machine; it only ends a test that would hang. */
private const val GUARD_MS = 30_000

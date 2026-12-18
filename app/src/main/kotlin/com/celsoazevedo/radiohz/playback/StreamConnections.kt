package com.celsoazevedo.radiohz.playback

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.extractor.metadata.icy.IcyHeaders
import com.celsoazevedo.radiohz.data.AddressRefusedException
import com.celsoazevedo.radiohz.data.validation.TooLargeException
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import okhttp3.Call
import okhttp3.OkHttpClient

/**
 * The connections of a station's progressive stream as the player steers them (docs/playback.md,
 * live behaviour), through [client], the stream client: whether one that drops is opened again
 * underneath, without stopping the player ([underneath]), and the request to open each again at
 * once ([openAgainNow]). The player sets it on the main thread and asks it to open again off that
 * thread; Media3's loading thread reads it and waits on it. The waits and the time they count on
 * ([await], [nanoTime]) are open so that a test can give its own, as they run in real time.
 */
internal open class StreamConnections(val client: OkHttpClient) {
    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private val calls = mutableSetOf<Call>()

    /**
     * How many times [openAgainNow] has been called: each open connection compares it with its own.
     */
    @Volatile
    var generation = 0L
        private set

    /**
     * Whether a dropped connection is opened again underneath while the player plays on. Off, the
     * drop reaches the player at once, as when it has stopped keeping the phone awake for its
     * tries.
     */
    @Volatile var underneath = true

    fun newCall(request: okhttp3.Request): Call = client.newCall(request)

    /**
     * Ends each open connection, which then opens again at once, and cuts short a wait between
     * tries: the phone's default network changed, and a new connection goes over the new one. The
     * connections the client keeps idle, over the old network, are closed too.
     */
    fun openAgainNow() {
        client.connectionPool.evictAll()
        lock.withLock {
            generation++
            calls.forEach(Call::cancel)
            changed.signalAll()
        }
    }

    fun register(call: Call) = lock.withLock { calls += call }

    fun unregister(call: Call) = lock.withLock { calls -= call }

    /** Now, on the time a connection's age counts on: [System.nanoTime]. */
    open fun nanoTime(): Long = System.nanoTime()

    /**
     * Waits [millis], or until [openAgainNow] is called, if the [generation] is still [since]. An
     * interrupt, as Media3 sends to end a load, ends it with [InterruptedIOException].
     */
    open fun await(millis: Long, since: Long) {
        lock.withLock {
            var leftNanos = TimeUnit.MILLISECONDS.toNanos(millis)
            while (generation == since && leftNanos > 0) {
                try {
                    leftNanos = changed.awaitNanos(leftNanos)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw InterruptedIOException()
                }
            }
        }
    }
}

/** The new connection to a station brings another content type than the first: a new format. */
internal class StreamChangedException : IOException("The stream's content type changed")

/** The interval of a stream's ICY metadata blocks, from its response [headers]; 0 for none. */
@OptIn(UnstableApi::class)
internal fun icyInterval(headers: Map<String, List<String>>): Int =
    IcyHeaders.parse(headers)?.metadataInterval?.takeIf { it > 0 } ?: 0

/**
 * A station's progressive stream that outlives its connection (docs/playback.md, live behaviour).
 * When the connection [connect] opens through the call factory it is given fails or ends, this
 * source opens the same address again underneath, at once and then after waits that double from 1
 * second to 30 seconds, and goes on reading from the new connection, so that Media3's extractor
 * reads one stream, finds the next frame header after the join, and plays on from what it has
 * buffered. Its timeline goes on; nothing Media3 holds is discarded. It also opens again at once
 * when [connections] asks. A connection that drops again within [LONGEST_WAIT_MS] of opening, as
 * from a server that answers and closes, is opened again only after the next wait in turn, so that
 * such a server is asked at most every 30 seconds; one that lasted longer is opened again at once.
 *
 * Only a live stream, whose length is not known, is opened again, and only while
 * [StreamConnections.underneath] is on. A failure that another try cannot mend, a stream too large
 * or an address refused, reaches Media3 as it is, as does an interrupt, Media3's end of the load. A
 * new connection whose content type differs from the first's ends the load with
 * [StreamChangedException], so that the player connects again and Media3 reads the new format.
 *
 * Media3 reads ICY metadata from this source by the interval the first connection's headers gave,
 * counting bytes from the start, and each new connection starts its own count, perhaps with another
 * interval. So this source takes each connection's blocks out and puts them back by the first's
 * interval: at each place Media3 expects a block, the last block of song information read since the
 * one before, or an empty block. Until a connection is replaced the two counts agree, and each
 * block passes at its own place.
 */
@OptIn(UnstableApi::class)
internal class ReconnectingDataSource(
    private val connections: StreamConnections,
    private val connect: (Call.Factory) -> DataSource,
) : DataSource {
    private val listeners = mutableListOf<TransferListener>()

    /** The call of the connection being opened or read; Media3's loading thread alone sets it. */
    private var call: Call? = null
    private val calls = Call.Factory { request -> connections.newCall(request).also { call = it } }

    private var upstream: DataSource? = null
    private var dataSpec: DataSpec? = null
    private var headers = emptyMap<String, List<String>>()
    private var uri: Uri? = null
    private var contentType: String? = null
    private var live = false

    /** [StreamConnections.generation] as the connection being read was opened. */
    private var generation = 0L

    /** When the connection being read was opened, on [System.nanoTime]. */
    private var openedAtNanos = 0L

    /** The wait before the next try after a connection that drops soon after it opened. */
    private var nextWaitMs = 0L

    // Where Media3 expects ICY blocks: every [interval] bytes of audio, as the first connection's.
    private var interval = 0
    private var untilBlock = 0

    // Where the connection being read sends them.
    private var connectionInterval = 0
    private var connectionUntilBlock = 0

    /** The last block of song information read, its length byte first, not yet passed on. */
    private var block: ByteArray? = null

    /** The block being passed on to Media3, and how much of it has been. */
    private var passing: ByteArray? = null
    private var passed = 0

    override fun addTransferListener(transferListener: TransferListener) {
        listeners += transferListener
    }

    override fun open(dataSpec: DataSpec): Long {
        this.dataSpec = dataSpec
        nextWaitMs = 0
        val length = openConnection(dataSpec)
        live = length == C.LENGTH_UNSET.toLong()
        headers = checkNotNull(upstream).responseHeaders
        contentType = contentTypeOf(headers)
        interval = icyInterval(headers)
        untilBlock = interval
        block = null
        passing = null
        return length
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        while (true) {
            passing?.let {
                return passOn(it, buffer, offset, length)
            }
            // A block the connection sends at the same place is read first, to pass on there.
            if (
                interval > 0 &&
                    untilBlock == 0 &&
                    (connectionInterval == 0 || connectionUntilBlock != 0)
            ) {
                passing = block ?: EMPTY_BLOCK
                passed = 0
                block = null
                untilBlock = interval
                continue
            }
            val wanted = if (interval > 0) minOf(length, untilBlock) else length
            val read =
                try {
                    readConnection(buffer, offset, wanted)
                } catch (e: IOException) {
                    openAgainAfter(e)
                    continue
                }
            when {
                read == C.RESULT_END_OF_INPUT ->
                    if (live && connections.underneath) openAgainAfter(null) else return read
                read > 0 -> {
                    if (interval > 0) untilBlock -= read
                    return read
                }
            }
        }
    }

    override fun getUri(): Uri? = uri

    override fun getResponseHeaders(): Map<String, List<String>> = headers

    override fun close() {
        call?.let(connections::unregister)
        call = null
        val source = upstream
        upstream = null
        source?.close()
    }

    /** Opens a connection to [dataSpec] in place of the one before. */
    private fun openConnection(dataSpec: DataSpec): Long {
        val since = connections.generation
        val source = connect(calls)
        listeners.forEach(source::addTransferListener)
        upstream = source
        val length = source.open(dataSpec)
        openedAtNanos = connections.nanoTime()
        call?.let(connections::register)
        generation = since
        uri = source.uri
        connectionInterval = icyInterval(source.responseHeaders)
        connectionUntilBlock = connectionInterval
        return length
    }

    /**
     * Reads at most [length] bytes of audio from the connection; 0 when it read a block of song
     * information instead. A connection opened before [StreamConnections.openAgainNow] is replaced
     * first.
     */
    private fun readConnection(buffer: ByteArray, offset: Int, length: Int): Int {
        if (live && connections.generation != generation) throw NetworkChangedException()
        val source = checkNotNull(upstream)
        if (connectionInterval > 0 && connectionUntilBlock == 0) {
            val size = (readFully(source, 1)[0].toInt() and 0xff) * 16
            val data = readFully(source, size)
            if (size > 0) block = byteArrayOf((size / 16).toByte()) + data
            connectionUntilBlock = connectionInterval
            return 0
        }
        val wanted = if (connectionInterval > 0) minOf(length, connectionUntilBlock) else length
        val read = source.read(buffer, offset, wanted)
        if (read > 0 && connectionInterval > 0) connectionUntilBlock -= read
        return read
    }

    /**
     * The connection failed with [error], or ended with null: opens it again, at once and then
     * after the waits, until one opens or the load ends. Without [StreamConnections.underneath],
     * the failure goes on to Media3, as do one another try cannot mend and an interrupt.
     */
    private fun openAgainAfter(error: IOException?) {
        if (!live || !connections.underneath || error != null && isFinal(error)) {
            throw error ?: EOFException()
        }
        val dataSpec = checkNotNull(dataSpec)
        val lasted =
            connections.nanoTime() - openedAtNanos >= TimeUnit.MILLISECONDS.toNanos(LONGEST_WAIT_MS)
        // Ended for a change of network, however it surfaced: by the check before a read, or as
        // the failure of a read that the end of its call cut short.
        val networkChanged = connections.generation != generation
        var waitMs = if (lasted || networkChanged) 0L else nextWaitMs
        while (true) {
            close()
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
            if (waitMs > 0) connections.await(waitMs, connections.generation)
            if (!connections.underneath) throw error ?: EOFException()
            try {
                openConnection(dataSpec)
            } catch (e: IOException) {
                if (isFinal(e)) throw e
                waitMs = if (waitMs == 0L) FIRST_WAIT_MS else waitAfterMs(waitMs)
                continue
            }
            if (contentTypeOf(checkNotNull(upstream).responseHeaders) != contentType) {
                throw StreamChangedException()
            }
            nextWaitMs = if (waitMs == 0L) FIRST_WAIT_MS else waitAfterMs(waitMs)
            return
        }
    }

    private fun passOn(block: ByteArray, buffer: ByteArray, offset: Int, length: Int): Int {
        val count = minOf(length, block.size - passed)
        block.copyInto(buffer, offset, passed, passed + count)
        passed += count
        if (passed == block.size) passing = null
        return count
    }

    private fun readFully(source: DataSource, size: Int): ByteArray {
        val bytes = ByteArray(size)
        var done = 0
        while (done < size) {
            val read = source.read(bytes, done, size - done)
            if (read == C.RESULT_END_OF_INPUT) throw EOFException()
            done += read
        }
        return bytes
    }

    /** The phone's default network changed since the connection opened. */
    private class NetworkChangedException : IOException("The default network changed")

    private companion object {
        val EMPTY_BLOCK = byteArrayOf(0)

        /**
         * Whether another try cannot mend [error]: a stream too large or an address refused, or
         * Media3 ending the load, which interrupts its thread. A time-out is not such an interrupt.
         */
        fun isFinal(error: IOException): Boolean =
            Thread.currentThread().isInterrupted ||
                generateSequence<Throwable>(error) { it.cause }
                    .any {
                        it is TooLargeException ||
                            it is AddressRefusedException ||
                            it is StreamChangedException ||
                            it is InterruptedIOException && it !is SocketTimeoutException
                    }

        /** The MIME type of a response's content type, without parameters or case. */
        fun contentTypeOf(headers: Map<String, List<String>>): String? =
            headers.entries
                .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
                ?.value
                ?.firstOrNull()
                ?.substringBefore(';')
                ?.trim()
                ?.lowercase()
    }
}

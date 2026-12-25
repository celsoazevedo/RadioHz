package com.celsoazevedo.radiohz.playback.cast

import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * The newest converted sound the relay holds, [KEPT_US] of it, in pieces that can each be played
 * from their start, for the connections that play it ([Reader]). The converter adds to it and never
 * waits for a connection; a connection waits for the converter.
 *
 * It is also the backlog of a connection that reads slowly or not at all for a while, as on poor
 * Wi-Fi: what that has not taken waits here, and goes out as fast as it is taken once the network
 * is back. The device then plays on from where it stalled, that much further behind the station,
 * which is its cushion against the next stall. Only what no longer fits is lost, the oldest first.
 */
internal class RelayStream {
    private class Piece(val bytes: ByteArray, val durationUs: Long)

    private val lock = ReentrantLock()
    private val changed = lock.newCondition()

    private val pieces = ArrayDeque<Piece>()

    /** How many pieces were dropped: the number of the oldest held, counting from 0. */
    private var dropped = 0L
    private var heldUs = 0L
    private var heldBytes = 0
    private var closed = false

    /** Adds [bytes], one or more whole frames, which last [durationUs]. */
    fun add(bytes: ByteArray, durationUs: Long): Unit = lock.withLock {
        if (closed) return
        pieces.addLast(Piece(bytes, durationUs))
        heldUs += durationUs
        heldBytes += bytes.size
        while (heldUs > KEPT_US || heldBytes > KEPT_BYTES) {
            val oldest = pieces.removeFirst()
            heldUs -= oldest.durationUs
            heldBytes -= oldest.bytes.size
            dropped++
        }
        changed.signalAll()
    }

    /** Ends all reading, and drops what is held. */
    fun close() = lock.withLock {
        closed = true
        pieces.clear()
        changed.signalAll()
    }

    /** One connection's place in the stream. */
    inner class Reader {
        /** The number of the piece to take next; null before the first. */
        private var next: Long? = null
        private var ended = false

        /**
         * The pieces that follow, [WRITE_BYTES] or so at once, waiting until there are any; null
         * once the reading has ended. The first are the newest [START_US] of sound, once there are
         * [CUSHION_US].
         */
        fun read(): ByteArray? = lock.withLock {
            while (!ended && !closed && nothingYet()) changed.await()
            if (ended || closed) return null
            var at = next?.coerceAtLeast(dropped) ?: start()
            val taken = mutableListOf<ByteArray>()
            var size = 0
            while (at < dropped + pieces.size && size < WRITE_BYTES) {
                val bytes = pieces[(at - dropped).toInt()].bytes
                taken += bytes
                size += bytes.size
                at++
            }
            next = at
            val all = ByteArray(size)
            var to = 0
            for (bytes in taken) {
                bytes.copyInto(all, to)
                to += bytes.size
            }
            all
        }

        /** Ends this reading: one that waits returns at once. */
        fun close() = lock.withLock {
            ended = true
            changed.signalAll()
        }

        private fun nothingYet(): Boolean {
            val at = next ?: return heldUs < CUSHION_US
            return at == dropped + pieces.size
        }

        /** The number of the oldest piece of the newest [START_US]. */
        private fun start(): Long {
            var us = 0L
            var at = pieces.size
            while (at > 0) {
                us += pieces[at - 1].durationUs
                if (us > START_US) break
                at--
            }
            return dropped + at
        }
    }
}

/**
 * The sound a connection waits for before it is given any: a device may start to play with a second
 * of it, and from then on the sound comes no faster than it plays, so what it gets at first is all
 * it has for when the network or the station falters.
 */
internal const val CUSHION_US = 3_000_000L

/**
 * The most sound a connection begins with, where the player has read that much: at once, with a
 * station that sends a burst, or by the time a device connects again. More is a better cushion, and
 * repeats more to a device that connects again.
 */
internal const val START_US = 10_000_000L

/**
 * The most sound held, for as long as a connection may stall and lose nothing. It is also more than
 * the 50 seconds Media3 may read at once as it starts to offload (docs/playback.md, capture).
 */
internal const val KEPT_US = 60_000_000L

/** The most bytes held: [KEPT_US] at 192 kbit/s, the relay's highest bitrate, take 1.46 MB. */
internal const val KEPT_BYTES = 3 * 1024 * 1024 / 2

private const val WRITE_BYTES = 16 * 1024

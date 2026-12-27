package com.celsoazevedo.radiohz.playback.cast

import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.playback.recording.FlacWriter
import com.celsoazevedo.radiohz.playback.recording.FrameWriter
import com.celsoazevedo.radiohz.playback.recording.flacFrames
import java.io.ByteArrayOutputStream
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
    /** What the sound is, set before a device is given the stream's address. */
    @Volatile var output: RelayOutput = RelayOutput.Safe

    /**
     * The header of a format that has one, set before the first piece: each connection is given it
     * before the sound, wherever in the stream it begins.
     */
    @Volatile var header: ByteArray? = null

    private class Piece(val bytes: ByteArray, val durationUs: Long)

    private val lock = ReentrantLock()
    private val changed = lock.newCondition()

    private val pieces = ArrayDeque<Piece>()

    /** How many pieces were dropped: the number of the oldest held, counting from 0. */
    private var dropped = 0L
    private var heldUs = 0L
    private var heldBytes = 0
    private var closed = false

    /** Whether nothing more comes: what is held is the rest of the stream. */
    private var finished = false

    /** Adds [bytes], one or more whole frames, which last [durationUs]. */
    fun add(bytes: ByteArray, durationUs: Long): Unit = lock.withLock {
        if (closed || finished) return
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

    /**
     * Takes nothing more: each connection is given what is held, without waiting for the cushion,
     * and then its reading ends, as at the end of a saved recording.
     */
    fun finish() = lock.withLock {
        finished = true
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

        /** Whether the format's header was given. */
        private var begun = false
        private var flac: FrameWriter? = null

        /**
         * The pieces that follow, [WRITE_BYTES] or so at once, waiting until there are any; null
         * once the reading has ended, or the stream has [finish]ed and all of it was taken. The
         * first are the newest [START_US] of sound, once there are [CUSHION_US]. The format's
         * header, where it has one, comes before the first.
         */
        fun read(): ByteArray? {
            val sound = take() ?: return null
            val header = header ?: return sound
            if ((output as? RelayOutput.Encoded)?.format == RecordingFormat.Flac) {
                return numbered(sound, header)
            }
            if (begun) return sound
            begun = true
            return header + sound
        }

        /**
         * The FLAC frames in [sound] numbered from this connection's own start: each says how much
         * came before it, and a player that finds a long time missing may wait or stop there.
         */
        private fun numbered(sound: ByteArray, header: ByteArray): ByteArray {
            val writer = flac ?: checkNotNull(FlacWriter.forConfig(header)).also { flac = it }
            val numbered = ByteArrayOutputStream(header.size + sound.size)
            for (frame in flacFrames(sound)) writer.write(frame, numbered)
            return numbered.toByteArray()
        }

        private fun take(): ByteArray? = lock.withLock {
            while (!ended && !closed && !finished && nothingYet()) changed.await()
            if (ended || closed) return null
            var at = next?.coerceAtLeast(dropped) ?: start()
            if (finished && at == dropped + pieces.size) return null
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
 * The sound a connection waits for before it is given any, which every second here holds the
 * station back on the device: a device may start to play with a second of it. From then on the
 * sound comes no faster than it plays, so what it gets at first, and what comes in while it starts
 * its player, is all it has for when the network or the station falters.
 */
internal const val CUSHION_US = 1_500_000L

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

/**
 * The most bytes held: [KEPT_US] of FLAC at about 1,100 kbit/s. AAC at 192 kbit/s takes 1.5 MB of
 * it; uncompressed audio, at 1,536 kbit/s from 48 kHz, fills it with 43 seconds.
 */
internal const val KEPT_BYTES = 8 * 1024 * 1024

private const val WRITE_BYTES = 16 * 1024

package com.celsoazevedo.radiohz.playback.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The sound the relay holds, and where a connection's reading starts and goes on. */
class RelayStreamTest {
    private val stream = RelayStream()

    /** Adds pieces of a tenth of a second, each holding its number in 4 bytes. */
    private fun add(numbers: IntRange) {
        for (number in numbers) stream.add(number(number), TENTH_US)
    }

    /** The numbers of the pieces in the next read. */
    private fun RelayStream.Reader.numbers(): List<Int> = numbers(checkNotNull(read()))

    @Test
    fun aConnectionBeginsWithTheNewestTenSeconds() {
        add(1..450)
        assertEquals((351..450).toList(), stream.Reader().numbers())
    }

    /** The first read gives all there is once there are three seconds, not sooner. */
    @Test
    fun aConnectionWaitsForThreeSeconds() {
        add(1..29)
        val reader = stream.Reader()
        var first: List<Int>? = null
        val waiting = relayThread("test") { first = reader.numbers() }
        waiting.runsUntilItWaits()
        assertNull(first)

        add(30..30)
        waiting.join()
        assertEquals((1..30).toList(), first)

        // From then on, each piece as it comes.
        add(31..31)
        assertEquals(listOf(31), reader.numbers())
    }

    /** Two connections each get everything. */
    @Test
    fun readersDoNotTakeFromEachOther() {
        add(1..30)
        val first = stream.Reader()
        assertEquals((1..30).toList(), first.numbers())
        val second = stream.Reader()
        add(31..32)
        assertEquals((1..32).toList(), second.numbers())
        assertEquals(listOf(31, 32), first.numbers())
    }

    /** A device that stops reading for up to a minute loses nothing, and gets nothing twice. */
    @Test
    fun aReaderThatStallsForAMinuteLosesNothing() {
        add(1..30)
        val reader = stream.Reader()
        reader.numbers()
        add(31..630)
        assertEquals((31..630).toList(), reader.numbers())
        add(631..632)
        assertEquals(listOf(631, 632), reader.numbers())
    }

    /** Longer than that, only the oldest sound is lost: it goes on with the newest minute. */
    @Test
    fun aReaderThatStallsForLongerLosesTheOldestOnly() {
        add(1..30)
        val reader = stream.Reader()
        reader.numbers()
        add(31..700)
        assertEquals((101..700).toList(), reader.numbers())
    }

    /** At a bitrate above the relay's, the bytes held have a limit too. */
    @Test
    fun theBytesHeldAreBounded() {
        repeat(30) { stream.add(ByteArray(PIECE_BYTES), TENTH_US) }
        val reader = stream.Reader()
        // Two pieces at a time.
        repeat(15) { reader.read() }
        repeat(500) { stream.add(ByteArray(PIECE_BYTES), TENTH_US) }
        stream.add(number(1), TENTH_US)

        var bytes = 0
        while (true) {
            val read = checkNotNull(reader.read())
            // One read copies little of what there is.
            assertTrue("${read.size}", read.size <= 2 * PIECE_BYTES)
            bytes += read.size
            if (read.size % PIECE_BYTES != 0) break
        }
        assertTrue("$bytes", bytes in KEPT_BYTES - PIECE_BYTES..KEPT_BYTES)
    }

    @Test
    fun closingEndsAReaderThatWaits() {
        for (close in listOf<(RelayStream.Reader) -> Unit>({ it.close() }, { stream.close() })) {
            val reader = stream.Reader()
            var ended = false
            val waiting = relayThread("test") { ended = reader.read() == null }
            waiting.runsUntilItWaits()
            close(reader)
            waiting.join()
            assertTrue(ended)
        }
        add(1..30)
        assertNull(stream.Reader().read())
    }

    private companion object {
        const val TENTH_US = 100_000L
        const val PIECE_BYTES = 12_000
    }
}

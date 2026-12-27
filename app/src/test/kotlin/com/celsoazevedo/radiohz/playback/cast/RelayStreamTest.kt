package com.celsoazevedo.radiohz.playback.cast

import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.playback.fixture
import com.celsoazevedo.radiohz.playback.recording.flacFrames
import com.celsoazevedo.radiohz.playback.recording.flacFramesStart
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

    /** The first read gives all there is once there are 1.5 seconds, not sooner. */
    @Test
    fun aConnectionWaitsForOneAndAHalfSeconds() {
        add(1..14)
        val reader = stream.Reader()
        var first: List<Int>? = null
        val waiting = relayThread("test") { first = reader.numbers() }
        waiting.runsUntilItWaits()
        assertNull(first)

        add(15..15)
        waiting.join()
        assertEquals((1..15).toList(), first)

        // From then on, each piece as it comes.
        add(16..16)
        assertEquals(listOf(16), reader.numbers())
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
        repeat(KEPT_BYTES / PIECE_BYTES + 1) { stream.add(ByteArray(PIECE_BYTES), 1_000) }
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

    /** A format's header comes first for each connection, wherever in the stream it begins. */
    @Test
    fun everyConnectionBeginsWithTheHeader() {
        stream.output = RelayOutput.Encoded(RecordingFormat.Opus, converted = true)
        stream.header = number(-1)
        add(1..30)
        val first = stream.Reader()
        assertEquals(listOf(-1) + (1..30), first.numbers())
        add(31..450)
        assertEquals((31..450).toList(), first.numbers())
        assertEquals(listOf(-1) + (351..450), stream.Reader().numbers())
    }

    /**
     * FLAC's frames say how much came before them: a connection that begins late, or loses some,
     * gets them counted from its own start.
     */
    @Test
    fun flacIsCountedFromEachConnectionsStart() {
        val source = fixture("flac.flac")
        val frames = flacFrames(source, flacFramesStart(source))
        stream.output = RelayOutput.Encoded(RecordingFormat.Flac, converted = false)
        stream.header = source.copyOf(42).also { it[4] = 0x80.toByte() }
        // A second and a half each, two frames at a time, of which the newest 10 seconds are 6.
        for (pair in frames.take(20).chunked(2)) {
            stream.add(pair[0].bytes + pair[1].bytes, 1_500_000)
        }

        val reader = stream.Reader()
        val begun = checkNotNull(reader.read())
        val sent = flacFrames(begun, flacFramesStart(begun))
        assertEquals(
            frames.subList(8, 20).map { it.withoutNumber.toList() },
            sent.map { it.withoutNumber.toList() },
        )
        assertEquals(List(12) { it * 1024L }, sent.map { it.number })
        assertTrue(sent.all { it.crc16Checks })

        stream.add(frames[20].bytes, 1_500_000)
        val next = flacFrames(checkNotNull(reader.read()), 0)
        assertEquals(listOf(12 * 1024L), next.map { it.number })
    }

    /**
     * Finished, as at the end of a saved recording: a connection is given what is held, without
     * waiting for the cushion, and then its reading ends; nothing added after is taken.
     */
    @Test
    fun aFinishedStreamGivesWhatIsLeftAndThenEnds() {
        add(1..14)
        val reader = stream.Reader()
        var first: List<Int>? = null
        val waiting = relayThread("test") { first = reader.numbers() }
        waiting.runsUntilItWaits()
        stream.finish()
        waiting.join()
        assertEquals((1..14).toList(), first)
        add(15..15)
        assertNull(reader.read())

        // One that comes after gets the newest sound held, and then the end.
        val late = stream.Reader()
        assertEquals((1..14).toList(), late.numbers())
        assertNull(late.read())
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

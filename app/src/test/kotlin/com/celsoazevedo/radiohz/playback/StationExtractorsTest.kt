package com.celsoazevedo.radiohz.playback

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.playback.recording.OggPage
import com.celsoazevedo.radiohz.playback.recording.flacFrameHeader
import com.celsoazevedo.radiohz.playback.recording.mp3Frames
import com.celsoazevedo.radiohz.playback.recording.oggPackets
import com.celsoazevedo.radiohz.playback.recording.oggPages
import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, formats: what a station's extractors make of a progressive stream, against what
 * Media3's own do. An unchanged stream, whole or broken, gives the same formats, times and bytes,
 * but for what FLAC says of one song alone. MP3 whose sample rate changes, and chained Ogg whose
 * streams change, give a new format there, the times going on. (ADTS is in `AdtsFormatChangeTest`.)
 */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class StationExtractorsTest {
    private val stereo = fixture("mp3-44k.mp3")
    private val mono = fixture("mp3-22k.mp3")

    /** Each stream reaches the player exactly as Media3's own extractor gives it. */
    @Test
    fun unchangedStreamsAreAsMedia3GivesThem() {
        val streams =
            listOf(
                Triple("MP3", "audio/mpeg", repeated(stereo, 3)),
                Triple("MPEG-2 MP3", "audio/mpeg", mono),
                Triple("Joined part-way", "audio/mpeg", stereo.copyOfRange(1_000, stereo.size)),
                Triple("Layer II", "audio/mpeg", fixture("mp2-44k.mp2")),
                Triple("With an ID3 tag", "audio/mpeg", id3Tag() + stereo),
                Triple("Cut frames", "audio/mpeg", truncatedMp3Frames(repeated(stereo, 2), 10)),
                Triple("Noise in it", "audio/mpeg", stereo + noise(8 * 1024) + stereo),
                Triple(
                    "Stereo, mono, stereo",
                    "audio/mpeg",
                    stereo + mp3InChannelMode(stereo, mode = 3) + stereo,
                ),
                Triple("AAC", "audio/aac", fixture("lc.aac")),
                Triple("Opus", "audio/ogg", fixture("opus.ogg")),
                Triple("Headers again", "audio/ogg", withHeadersRepeated(fixture("opus.ogg"))),
                Triple("Vorbis", "audio/ogg", fixture("vorbis.ogg")),
                Triple("FLAC in Ogg", "audio/ogg", fixture("flac.oga")),
                Triple("Opus, bad CRCs", "audio/ogg", badOggCrcs(fixture("opus.ogg"))),
                Triple("Vorbis, bad CRCs", "audio/ogg", badOggCrcs(fixture("vorbis.ogg"))),
                Triple("Vorbis, a page lost", "audio/ogg", withoutPage(fixture("vorbis.ogg"), 3)),
                Triple("FLAC", "audio/flac", fixture("flac.flac")),
            )
        for ((name, type, stream) in streams) for (most in listOf(Int.MAX_VALUE, 1_000, 7)) {
            val media3 = read(DefaultExtractorsFactory(), stream, type, most)
            val station = read(StationExtractors(), stream, type, most)

            assertTrue(name, media3.samples.isNotEmpty())
            assertEquals(name, media3.seekable, station.seekable)
            assertEquals(
                "$name, reads of $most",
                if (name == "FLAC in Ogg") media3.formats.map(::withoutSongFields)
                else media3.formats,
                station.formats,
            )
            assertEquals("$name, reads of $most", media3.samples, station.samples)
        }
    }

    /**
     * MP3 that goes down to 22.05 kHz and back up, after a first part so long that Media3's clock,
     * which times every sample at the new rate, would jump by seconds each way: a new format at
     * each change, each frame timed on from the one before. Media3 loses the first frame of each
     * new rate as it finds the rate, and nothing else is lost.
     */
    @Test
    fun mp3ThatChangesItsRateGetsANewFormatAndItsTimesGoOn() {
        val long = repeated(stereo, 10)

        val read = read(StationExtractors(), long + mono + stereo, "audio/mpeg")

        assertEquals(
            listOf(44_100 to 2, 22_050 to 1, 44_100 to 2),
            read.formats.map { it.sampleRate to it.channelCount },
        )
        assertEquals(List(3) { MimeTypes.AUDIO_MPEG }, read.formats.map { it.sampleMimeType })
        val expected =
            mp3Frames(long).map { it to 0 } +
                mp3Frames(mono).drop(1).map { it to 1 } +
                mp3Frames(stereo).drop(1).map { it to 2 }
        assertEquals(expected.size, read.samples.size)
        expected.forEachIndexed { i, (frame, format) ->
            assertArrayEquals("Frame $i", frame.bytes, read.samples[i].bytes)
            assertEquals("Frame $i", format, read.samples[i].format)
        }
        read.assertTimesGoOn(expected.map { (frame, _) -> frame.samples to frame.sampleRate })
    }

    /** The other way round: up, and back down, found however the reads cut the stream. */
    @Test
    fun mp3ThatGoesUpAndBackDownIsFoundWhereverAReadEnds() {
        val whole = read(StationExtractors(), mono + stereo + mono, "audio/mpeg")
        assertEquals(listOf(22_050, 44_100, 22_050), whole.formats.map { it.sampleRate })
        val frames = mp3Frames(mono) + mp3Frames(stereo).drop(1) + mp3Frames(mono).drop(1)
        assertEquals(frames.size, whole.samples.size)
        whole.assertTimesGoOn(frames.map { it.samples to it.sampleRate })

        for (most in 1..20) {
            val cut = read(StationExtractors(), mono + stereo + mono, "audio/mpeg", most)
            assertEquals("Reads of $most", whole.formats, cut.formats)
            assertEquals("Reads of $most", whole.samples, cut.samples)
        }
    }

    /**
     * MP3 loaded again from the start at another rate, as when the output fails during an advert:
     * the first frame has its own format, its times from the start.
     */
    @Test
    fun mp3LoadedAgainAtAnotherRateHasItsOwnFormat() {
        val extractor = sniffed(StationExtractors(), stereo, "audio/mpeg")
        val read = Read()
        extractor.init(read)
        readAll(extractor, stereo)
        val before = read.samples.size

        extractor.seek(0, 0)
        readAll(extractor, mono)

        assertEquals(listOf(44_100, 22_050), read.formats.map { it.sampleRate })
        val after = read.samples.drop(before)
        assertEquals(1, after.first().format)
        assertEquals(0L, after.first().timeUs)
        assertEquals(576 * 1_000_000L / 22_050, after[1].timeUs)
    }

    /**
     * Songs one after the other in Ogg, each a stream with its own headers, two with the same setup
     * and then one with another: one format for the first two, a new one for the third, with its
     * own headers, and every audio packet, timed on from the one before.
     */
    @Test
    fun chainedOggGetsANewFormatOnlyWhereTheSetupChanges() {
        for ((name, headers) in CHAINS) {
            val streams = streamsOf(fixture(name))
            assertEquals(3, streams.size)

            val read = read(StationExtractors(), fixture(name), "audio/ogg")

            val alone = streams.map { read(DefaultExtractorsFactory(), it, "audio/ogg") }
            assertEquals(name, 2, read.formats.size)
            for ((format, own) in read.formats.zip(listOf(alone[0], alone[2]))) {
                val expected = withoutSongFields(own.formats.single())
                assertTrue(name, format.initializationDataEquals(expected))
                assertEquals(name, own.formats.single().sampleRate, format.sampleRate)
                assertEquals(name, own.formats.single().channelCount, format.channelCount)
            }
            // The bytes of each stream are those Media3 gives of it alone.
            assertEquals(
                name,
                alone.flatMapIndexed { i, one ->
                    one.samples.map { it.bytes.toList() to if (i == 2) 1 else 0 }
                },
                read.samples.map { it.bytes.toList() to it.format },
            )
            val packets = streams.map { oggPackets(oggPages(it)).drop(headers).size }
            assertEquals(name, packets.sum(), read.samples.size)
            // Within each stream the times are Media3's, from where the stream before ended.
            var start = 0
            var startUs = 0L
            for (one in alone) {
                val times = read.samples.subList(start, start + one.samples.size)
                assertEquals(
                    name,
                    one.samples.map { it.timeUs + startUs },
                    times.map { it.timeUs },
                )
                start += one.samples.size
                startUs = read.samples.getOrNull(start)?.timeUs ?: break
                val gap = startUs - times.last().timeUs
                // The last FLAC frame says how short it is; the others last as those before did.
                val last = one.samples.last().bytes
                val lasts =
                    flacFrameHeader(last, last.size)?.let {
                        listOf(it.blockSize * 1_000_000L / one.formats.single().sampleRate)
                    } ?: one.samples.zipWithNext { a, b -> b.timeUs - a.timeUs }
                assertTrue("$name: $gap", lasts.any { gap in it - 1..it + 1 })
            }
        }
    }

    /** The same however the reads cut the stream, and where the server gives its length. */
    @Test
    fun chainedOggIsReadTheSameWhereverAReadEnds() {
        for ((name, _) in CHAINS) {
            val whole = read(StationExtractors(), fixture(name), "audio/ogg")
            for (most in listOf(1, 26, 27, 28, 1_000)) {
                val cut = read(StationExtractors(), fixture(name), "audio/ogg", most)
                assertEquals("$name, reads of $most", whole.samples, cut.samples)
            }
            val sized = read(StationExtractors(), fixture(name), "audio/ogg", sized = true)
            assertEquals(name, whole.samples, sized.samples)
            assertEquals(name, whole.formats, sized.formats)
        }
    }

    /** Ogg streams of other codecs one after the other: each is read by its own codec's headers. */
    @Test
    fun aChainOfOtherCodecsGivesEachItsFormat() {
        val parts = listOf("opus.ogg", "vorbis.ogg", "flac.oga").map(::fixture)

        val read = read(StationExtractors(), parts.reduce(ByteArray::plus), "audio/ogg")

        assertEquals(
            listOf(MimeTypes.AUDIO_OPUS, MimeTypes.AUDIO_VORBIS, MimeTypes.AUDIO_FLAC),
            read.formats.map { it.sampleMimeType },
        )
        assertEquals(
            parts.flatMap { part ->
                read(DefaultExtractorsFactory(), part, "audio/ogg").samples.map {
                    it.bytes.toList()
                }
            },
            read.samples.map { it.bytes.toList() },
        )
        assertEquals(read.samples.map { it.timeUs }.sorted(), read.samples.map { it.timeUs })
    }

    /**
     * A stream cut in the middle of a packet, as where a server changes source, whose last page
     * says the packet goes on: the packet is dropped, and the next stream is read from its headers.
     */
    @Test
    fun aStreamCutInTheMiddleOfAPacketEndsThere() {
        val (first, _, third) = streamsOf(fixture("vorbis-chained.ogg"))
        val pages = oggPages(first)
        val cut = pages.dropLast(1).map { it.bytes }.reduce(ByteArray::plus) + goingOn(pages.last())

        val read = read(StationExtractors(), cut + third, "audio/ogg")

        assertEquals(listOf(44_100, 48_000), read.formats.map { it.sampleRate })
        assertEquals(
            read(DefaultExtractorsFactory(), third, "audio/ogg").samples.map { it.bytes.toList() },
            read.samples.filter { it.format == 1 }.map { it.bytes.toList() },
        )
    }

    /**
     * An Opus stream cut in the middle of a page, by its server or where its connection drops and
     * is opened again underneath, and then sent from its start: the rest of the page cut short may
     * hide the page of the new stream's OpusHead, so that no new stream is seen. Wherever the cut
     * is, no header is handed on as audio, which Android's decoder fails on, and the audio is all
     * that Media3 gives, each packet timed on from the one before.
     */
    @Test
    fun opusHeadersAfterACutPageAreNoAudio() {
        val opus = fixture("opus.ogg")
        var hidden = 0
        for (cut in 6_000 until opus.size step 11) {
            val stream = opus.copyOf(cut) + opus
            val media3 = read(DefaultExtractorsFactory(), stream, "audio/ogg").samples
            // Media3 gives each header as audio that lasts 960 ms.
            var headers = 0
            val audio = media3.mapNotNull {
                val start = it.bytes.decodeToString(0, minOf(8, it.bytes.size))
                if (start in OPUS_HEADERS) null.also { headers++ }
                else Sample(it.bytes, it.timeUs - headers * 960_000L, it.flags, it.format)
            }
            if (headers == 1) hidden++

            val read = read(StationExtractors(), stream, "audio/ogg")

            assertEquals("Cut at $cut", 1, read.formats.size)
            assertEquals("Cut at $cut", audio, read.samples)
        }
        assertTrue("Cuts that hide one header alone", hidden > 0)
    }

    /**
     * STREAMINFO's length, frame sizes and MD5 signature are a song's own: no new format, and the
     * player's decoder, set up once for every song, is told none of them.
     */
    @Test
    fun aFlacStreamThatNamesItsLengthIsTheSameStream() {
        val (first, second) = streamsOf(fixture("flac-chained.oga"))
        // The first packet: 9 bytes, "fLaC", a block header, then STREAMINFO, whose block sizes
        // take 4 bytes; the frame sizes are the 6 after, the length ends at 18, then the MD5.
        fun named(song: ByteArray, bytes: Int) =
            song.copyOf().also {
                val streamInfo = 28 + 9 + 4 + 4
                it.fill(bytes.toByte(), streamInfo + 4, streamInfo + 10)
                it.fill(bytes.toByte(), streamInfo + 14, streamInfo + 34)
            }

        val read = read(StationExtractors(), named(first, 0x11) + named(second, 0x22), "audio/ogg")

        assertEquals(read(StationExtractors(), first, "audio/ogg").formats, read.formats)
        assertEquals(oggPackets(oggPages(first + second)).size - 4, read.samples.size)
    }

    /**
     * 24-bit FLAC in blocks of 16,384 samples: the format names a largest frame that every frame
     * fits in, whatever the song's header says of its own, as Android's decoder is otherwise given
     * buffers of 32,768 bytes, which these do not fit in.
     */
    @Test
    fun theLargestFlacFrameIsNamedFromTheSetup() {
        val read = read(StationExtractors(), fixture("flac-big.oga"), "audio/ogg")

        // A header and footer of 18 bytes; for each channel, a byte and 16,384 samples of 25 bits.
        assertEquals(18 + 2 * (1 + 51_200), read.formats.single().maxInputSize)
        val largest = read.samples.maxOf { it.bytes.size }
        assertTrue("$largest", largest in 32_769..read.formats.single().maxInputSize)
    }

    /**
     * A FLAC stream whose first packet, 51 bytes, is cut short, once Media3 knows it as one: what
     * Media3 makes of it, the configuration it leaves as it is.
     */
    @Test
    fun aShortFlacHeaderIsAsMedia3GivesIt() {
        val pages = oggPages(fixture("flac.oga")).map { it.bytes }
        val rest = pages.drop(1).reduce(ByteArray::plus)
        for (size in 28..50) {
            // A page's header, 27 bytes, and the one lacing value, the packet's size.
            val first = pages[0].copyOf(28 + size).also { it[27] = size.toByte() }
            val outcomes =
                listOf(DefaultExtractorsFactory(), StationExtractors()).map { factory ->
                    runCatching { read(factory, first + rest, "audio/ogg") }
                        .fold({ it.formats to it.samples }, { it.javaClass })
                }
            assertEquals("$size bytes", outcomes[0], outcomes[1])
        }
    }

    /** A page that says it begins a stream and starts with no header Media3 knows begins none. */
    @Test
    fun aPageOfAudioMarkedAsAFirstPageIsRead() {
        val pages = oggPages(fixture("opus.ogg"))
        val marked =
            pages
                .mapIndexed { i, page ->
                    if (i < 2) page.bytes
                    else page.bytes.copyOf().also { it[5] = (it[5].toInt() or 2).toByte() }
                }
                .reduce(ByteArray::plus)

        assertEquals(
            read(DefaultExtractorsFactory(), fixture("opus.ogg"), "audio/ogg").samples,
            read(StationExtractors(), marked, "audio/ogg").samples,
        )
    }

    /**
     * Loaded again from the start, a station's stream begins with the headers of the song playing
     * then, here of another setup and another length: it is read by them.
     */
    @Test
    fun chainedOggLoadedAgainIsReadByTheHeadersItBeginsWith() {
        val (first, _, third) = streamsOf(fixture("flac-chained.oga"))
        val extractor = sniffed(StationExtractors(), first, "audio/ogg")
        val read = Read()
        extractor.init(read)
        readAll(extractor, first)
        val before = read.samples.size

        extractor.seek(0, 0)
        readAll(extractor, third)

        assertEquals(listOf(44_100, 48_000), read.formats.map { it.sampleRate })
        assertEquals(
            read(DefaultExtractorsFactory(), third, "audio/ogg").samples.map { it.timeUs },
            read.samples.drop(before).map { it.timeUs },
        )
    }

    /** Reads all of [data] by the first of [factory]'s extractors that knows it. */
    private fun read(
        factory: ExtractorsFactory,
        data: ByteArray,
        type: String,
        most: Int = Int.MAX_VALUE,
        sized: Boolean = false,
    ): Read =
        Read().also {
            val extractor = sniffed(factory, data, type)
            extractor.init(it)
            readAll(extractor, data, most, sized)
        }

    /** As Media3's `BundledExtractorsAdapter` picks an extractor by the response's type. */
    private fun sniffed(factory: ExtractorsFactory, data: ByteArray, type: String): Extractor =
        factory
            .createExtractors(
                Uri.parse("http://a.example/live"),
                mapOf(CONTENT_TYPE to listOf(type)),
            )
            .first { it.sniff(input(data)) }

    private fun readAll(
        extractor: Extractor,
        data: ByteArray,
        most: Int = Int.MAX_VALUE,
        sized: Boolean = false,
    ) {
        val seekTo = PositionHolder()
        var input = input(data, most, sized)
        while (true) {
            when (extractor.read(input, seekTo)) {
                Extractor.RESULT_END_OF_INPUT -> return
                Extractor.RESULT_SEEK -> input = input(data, most, sized, seekTo.position.toInt())
            }
        }
    }

    /**
     * [data] from [from], as a connection gives it, at most [most] bytes at a time, its length
     * known where it is [sized].
     */
    private fun input(
        data: ByteArray,
        most: Int = Int.MAX_VALUE,
        sized: Boolean = false,
        from: Int = 0,
    ): DefaultExtractorInput {
        var at = from
        val reader = DataReader { buffer, offset, length ->
            val count = minOf(length, most, data.size - at)
            if (count == 0 && length > 0) return@DataReader C.RESULT_END_OF_INPUT
            data.copyInto(buffer, offset, at, at + count)
            at += count
            count
        }
        val length = if (sized) data.size.toLong() else C.LENGTH_UNSET.toLong()
        return DefaultExtractorInput(reader, from.toLong(), length)
    }

    /** A sample: its bytes, its time, and which of the formats given was in use. */
    private class Sample(val bytes: ByteArray, val timeUs: Long, val flags: Int, val format: Int) {
        override fun equals(other: Any?) =
            other is Sample &&
                bytes.contentEquals(other.bytes) &&
                timeUs == other.timeUs &&
                flags == other.flags &&
                format == other.format

        override fun hashCode() = bytes.contentHashCode()

        override fun toString() = "${bytes.size} bytes at $timeUs, format $format"
    }

    /** What an extractor writes to its audio track. */
    private class Read : ExtractorOutput {
        val formats = mutableListOf<Format>()
        val samples = mutableListOf<Sample>()

        /** Whether the stream can be sought, once told: until then the player does not play. */
        var seekable: Boolean? = null

        /** Each of the frames, given as its samples and rate, starts where the one before ends. */
        fun assertTimesGoOn(frames: List<Pair<Int, Int>>) {
            var timeUs = 0.0
            frames.forEachIndexed { i, (count, rate) ->
                // Rounded down once at each frame, and once more at each change.
                assertEquals("Frame $i", timeUs, samples[i].timeUs.toDouble(), 3.0)
                timeUs += count * 1_000_000.0 / rate
            }
        }

        override fun track(id: Int, type: Int): TrackOutput =
            object : TrackOutput {
                private var data = ByteArray(0)

                override fun format(format: Format) {
                    if (type == C.TRACK_TYPE_AUDIO) formats += format
                }

                override fun sampleData(
                    input: DataReader,
                    length: Int,
                    allowEndOfInput: Boolean,
                    sampleDataPart: Int,
                ): Int {
                    val bytes = ByteArray(length)
                    val count = input.read(bytes, 0, length)
                    if (count > 0) data += bytes.copyOf(count)
                    return count
                }

                override fun sampleData(input: ParsableByteArray, length: Int, part: Int) {
                    data += ByteArray(length).also { input.readBytes(it, 0, length) }
                }

                override fun sampleMetadata(
                    timeUs: Long,
                    flags: Int,
                    size: Int,
                    offset: Int,
                    cryptoData: TrackOutput.CryptoData?,
                ) {
                    val end = data.size - offset
                    if (type == C.TRACK_TYPE_AUDIO) {
                        val bytes = data.copyOfRange(end - size, end)
                        samples += Sample(bytes, timeUs, flags, formats.lastIndex)
                    }
                    data = data.copyOfRange(end, data.size)
                }
            }

        override fun endTracks() = Unit

        override fun seekMap(seekMap: SeekMap) {
            seekable = seekMap.isSeekable
        }
    }

    private companion object {
        const val CONTENT_TYPE = "Content-Type"

        val OPUS_HEADERS = setOf("OpusHead", "OpusTags")

        /** Each chained fixture and how many header packets each of its streams starts with. */
        val CHAINS =
            listOf("opus-chained.ogg" to 2, "vorbis-chained.ogg" to 3, "flac-chained.oga" to 2)
    }
}

/**
 * Media3's [format], but where it is FLAC with 0 in its STREAMINFO's frame sizes, length and MD5
 * signature, which are one song's alone, and the largest frame its setup, 16-bit, allows.
 */
@OptIn(UnstableApi::class)
private fun withoutSongFields(format: Format): Format {
    if (format.sampleMimeType != MimeTypes.AUDIO_FLAC) return format
    val config = format.initializationData.single().copyOf()
    // STREAMINFO starts at 8. The length is the 36 bits that end where the MD5 signature starts.
    config.fill(0, 12, 18)
    config[21] = (config[21].toInt() and 0xF0).toByte()
    config.fill(0, 22, 42)
    val blockSize = ByteBuffer.wrap(config).getShort(10).toInt()
    return format
        .buildUpon()
        .setInitializationData(listOf(config))
        .setMaxInputSize(18 + format.channelCount * (1 + (blockSize * 17 + 7) / 8))
        .build()
}

/** The logical streams of a chained Ogg stream, [ogg], one after the other. */
internal fun streamsOf(ogg: ByteArray): List<ByteArray> {
    val pages = oggPages(ogg)
    return pages
        .map { it.serial }
        .distinct()
        .map { serial ->
            pages.filter { it.serial == serial }.map { it.bytes }.reduce(ByteArray::plus)
        }
}

private fun withoutPage(ogg: ByteArray, index: Int): ByteArray =
    oggPages(ogg).filterIndexed { i, _ -> i != index }.map { it.bytes }.reduce(ByteArray::plus)

/** [page] as if its last packet, cut to whole lacing values of 255, went on into the next. */
private fun goingOn(page: OggPage): ByteArray =
    page.bytes.copyOf(27).also { it[26] = (page.lacing.size + 1).toByte() } +
        page.lacing.map { it.toByte() }.toByteArray() +
        byteArrayOf(-1) +
        page.body +
        ByteArray(255)

/** An ID3v2.4 tag that holds nothing but padding. */
private fun id3Tag(): ByteArray =
    byteArrayOf(0x49, 0x44, 0x33, 4, 0, 0, 0, 0, 1, 0) + ByteArray(128)

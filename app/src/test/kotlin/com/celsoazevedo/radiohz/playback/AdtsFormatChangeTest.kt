package com.celsoazevedo.radiohz.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.extractor.AacUtil
import androidx.media3.extractor.DiscardingTrackOutput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ForwardingExtractorInput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.test.utils.FakeExtractorInput
import androidx.media3.test.utils.FakeExtractorOutput
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.playback.recording.Capture
import com.celsoazevedo.radiohz.playback.recording.CapturingMediaSource
import com.celsoazevedo.radiohz.playback.recording.FakeRecorder
import com.celsoazevedo.radiohz.playback.recording.Recorder
import com.celsoazevedo.radiohz.playback.recording.adtsFrames
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, formats: an ADTS stream whose sampling frequency or channels change within one
 * connection, as when an advert is spliced in, reaches the audio renderer with a new format at the
 * first frame of the new one, timed on at its own rate; a damaged header is no change. A stream
 * loaded again from the start is read as a new one.
 */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class AdtsFormatChangeTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    /** What the renderer read in the first connection: each format, and each frame and its time. */
    private val formats = CopyOnWriteArrayList<Format>()
    private val frames = CopyOnWriteArrayList<Pair<Long, ByteArray>>()

    private val rig = PlayerRig { context, clock, index, _, _ ->
        object : Recorder by FakeRecorder(context, clock, index) {
            override fun capture(source: MediaSource): MediaSource =
                CapturingMediaSource(source, FirstConnection())
        }
    }

    @After fun tearDown() = rig.close()

    @Test
    fun aChangeOfRateAndChannelsGivesTheRendererANewFormat() {
        // 44.1 kHz stereo, then 48 kHz mono.
        val stereo = adtsFrames(fixture("lc.aac"))
        val all = adtsFrames(fixture("aac-change.aac"))
        val mono = all.drop(stereo.size)
        rig.server.answer("/live.aac", audio(fixture("aac-change.aac")))

        rig.player.playStation(rig.station("/live.aac").id)
        rig.runUntil { frames.size >= all.size || rig.exo.playerError != null }

        assertNull(rig.exo.playerError)
        assertEquals(listOf(44_100, 48_000), formats.map { it.sampleRate })
        assertEquals(listOf(2, 1), formats.map { it.channelCount })
        assertArrayEquals(
            AacUtil.buildAudioSpecificConfig(2, 3, 1),
            formats[1].initializationData.single(),
        )
        val read = frames.take(all.size)
        read.forEachIndexed { i, (_, bytes) ->
            assertArrayEquals("Frame $i", all[i].payload, bytes)
        }
        // Media3 times each frame by the first one's rate; the new one's frames are shorter.
        val times =
            stereo.indices.map { it * STEREO_US } +
                mono.indices.map { stereo.size * STEREO_US + it * MONO_US }
        assertEquals(times, read.map { it.first })
    }

    /**
     * The change is found however the extractor's reads cut the stream, a header cut across two
     * reads included, with and without CRCs: read 1 to 20 bytes at a time, the frames of the new
     * format have its format and its times from the first.
     */
    @Test
    fun theChangeIsFoundWhereverAReadEnds() {
        val all = adtsFrames(fixture("aac-change.aac"))
        val stereo = adtsFrames(fixture("lc.aac")).size
        val withCrcs = all.map { withCrc(it.bytes) }.reduce(ByteArray::plus)
        for (stream in listOf(fixture("aac-change.aac"), withCrcs)) for (most in 1..20) {
            val extractor = ChangingAdtsExtractor()
            val output = FakeExtractorOutput()
            extractor.init(output)
            val data = FakeExtractorInput.Builder().setData(stream).build()
            val input =
                object : ForwardingExtractorInput(data) {
                    override fun read(buffer: ByteArray, offset: Int, length: Int) =
                        super.read(buffer, offset, minOf(length, most))
                }
            while (extractor.read(input, PositionHolder()) != Extractor.RESULT_END_OF_INPUT) {
                continue
            }

            val track = output.trackOutputs[0]
            val format = checkNotNull(track.lastFormat)
            assertEquals("Reads of $most", 48_000 to 1, format.sampleRate to format.channelCount)
            assertEquals(all.size, track.sampleCount)
            val times =
                all.indices.map {
                    if (it < stereo) it * STEREO_US
                    else stereo * STEREO_US + (it - stereo) * MONO_US
                }
            assertEquals("Reads of $most", times, track.sampleTimesUs)
        }
    }

    /** Headers that are damaged, rather than changed, give no new format. */
    @Test
    fun damagedHeadersGiveNoNewFormat() {
        rig.server.answer("/live.aac", audio(damagedAdtsHeaders(repeated(fixture("lc.aac"), 2))))

        rig.player.playStation(rig.station("/live.aac").id)
        rig.runUntilStopped()

        assertEquals(1, formats.size)
    }

    /**
     * A load again from the start (`ProgressiveMediaPeriod.seekToUs` on a stream that cannot seek)
     * after the stream changed to 48 kHz mono, which brings 44.1 kHz stereo: every frame read again
     * has the format of its own header, the first included, timed from the start at its rate.
     */
    @Test
    fun theFirstFrameAfterALoadAgainHasTheFormatOfItsOwnHeader() {
        val extractor = ChangingAdtsExtractor()
        val samples = Samples()
        extractor.init(samples)
        readAll(extractor, fixture("aac-change.aac"))
        val before = samples.formats.size
        extractor.seek(0, 0)
        readAll(extractor, fixture("lc.aac"))

        val after = samples.formats.drop(before)
        assertEquals(adtsFrames(fixture("lc.aac")).size, after.size)
        assertEquals(listOf(44_100 to 2), after.distinct())
        assertEquals(after.indices.map { it * STEREO_US }, samples.timesUs.drop(before))
    }

    /**
     * A load again from the start while the stream is in its second format: Media3's own reader,
     * kept, would find no frame until the first rate came back.
     */
    @Test
    fun aLoadAgainDuringTheSecondFormatPlays() {
        val extractor = ChangingAdtsExtractor()
        val samples = Samples()
        extractor.init(samples)
        val stereo = fixture("lc.aac")
        val changing = fixture("aac-change.aac")
        val mono = changing.copyOfRange(stereo.size, changing.size)
        readAll(extractor, changing)
        val before = samples.formats.size
        extractor.seek(0, 0)
        readAll(extractor, mono)

        val after = samples.formats.drop(before)
        assertEquals(adtsFrames(mono).size, after.size)
        assertEquals(listOf(48_000 to 1), after.distinct())
    }

    /**
     * A change right after whole ID3 tags between frames, as Media3's reader skips them, is taken
     * at once: one empty tag, one with contents, and two in a row, read whole and 1 to 20 bytes at
     * a time, so that a tag or the header after it is cut across reads.
     */
    @Test
    fun aChangeRightAfterId3TagsIsTakenAtOnce() {
        val stereo = fixture("lc.aac")
        val changing = fixture("aac-change.aac")
        val mono = changing.copyOfRange(stereo.size, changing.size)
        val first = adtsFrames(stereo).size
        for (tags in listOf(id3(), id3(contents = 300), id3(contents = 20) + id3())) {
            for (most in listOf(Int.MAX_VALUE) + (1..20)) {
                val samples = Samples()
                val extractor = ChangingAdtsExtractor().apply { init(samples) }
                readAll(extractor, stereo + tags + mono, most)

                assertEquals("Reads of $most", 44_100 to 2, samples.formats[first - 1])
                assertEquals("Reads of $most", 48_000 to 1, samples.formats[first])
                assertEquals(first + adtsFrames(mono).size, samples.formats.size)
            }
        }
    }

    /**
     * A known limit (docs/playback.md, formats): a change after more than whole ID3 tags, here a
     * byte after the tag, or a tag's footer, which Media3's reader does not count in the tag, is
     * taken at the next frame, so the first frame of the new format keeps the old one.
     */
    @Test
    fun aChangeAfterMoreThanAnId3TagIsTakenAtTheNextFrame() {
        val stereo = fixture("lc.aac")
        val changing = fixture("aac-change.aac")
        val mono = changing.copyOfRange(stereo.size, changing.size)
        val first = adtsFrames(stereo).size
        for (gap in listOf(id3() + byteArrayOf(0), id3(contents = 20, footer = true))) {
            val samples = Samples()
            val extractor = ChangingAdtsExtractor().apply { init(samples) }
            readAll(extractor, stereo + gap + mono)

            assertEquals(44_100 to 2, samples.formats[first])
            assertEquals(48_000 to 1, samples.formats[first + 1])
            assertEquals(first + adtsFrames(mono).size, samples.formats.size)
        }
    }

    /**
     * A known limit (docs/playback.md, formats): a change right after a frame whose length is
     * wrong, here a byte short, is taken at the next frame.
     */
    @Test
    fun aChangeRightAfterAFrameOfTheWrongLengthIsTakenAtTheNextFrame() {
        val stereo = adtsFrames(fixture("lc.aac")).map { it.bytes.copyOf() }
        val all = fixture("aac-change.aac")
        val mono = all.copyOfRange(stereo.sumOf { it.size }, all.size)
        stereo.last().let { it.setLength(it.size - 1) }
        val samples = Samples()
        val extractor = ChangingAdtsExtractor().apply { init(samples) }
        readAll(extractor, stereo.reduce(ByteArray::plus) + mono)

        assertEquals(44_100 to 2, samples.formats[stereo.size])
        assertEquals(48_000 to 1, samples.formats[stereo.size + 1])
        assertEquals(stereo.size + adtsFrames(mono).size, samples.formats.size)
    }

    /**
     * A known limit (docs/playback.md, formats): one header damaged, in place, into another valid
     * rate, here 44.1 kHz into 48 kHz, gives a change and a change back, a frame apart.
     */
    @Test
    fun oneHeaderDamagedInPlaceIntoAnotherValidRateIsTakenForAChange() {
        val extractor = ChangingAdtsExtractor()
        val samples = Samples()
        extractor.init(samples)
        val frames = adtsFrames(fixture("lc.aac")).map { it.bytes.copyOf() }
        // Sampling frequency index 4 (44.1 kHz) to 3 (48 kHz): bits 2 to 5 of byte 2.
        frames[20][2] = ((frames[20][2].toInt() and 0xC3) or (3 shl 2)).toByte()
        readAll(extractor, frames.reduce(ByteArray::plus))

        assertEquals(44_100 to 2, samples.formats[19])
        assertEquals(48_000 to 2, samples.formats[20])
        assertEquals(44_100 to 2, samples.formats[21])
    }

    /** Reads all of [data] with [extractor], at most [most] bytes at a time. */
    private fun readAll(extractor: Extractor, data: ByteArray, most: Int = Int.MAX_VALUE) {
        val whole = FakeExtractorInput.Builder().setData(data).build()
        val input =
            object : ForwardingExtractorInput(whole) {
                override fun read(buffer: ByteArray, offset: Int, length: Int) =
                    super.read(buffer, offset, minOf(length, most))
            }
        while (extractor.read(input, PositionHolder()) != Extractor.RESULT_END_OF_INPUT) continue
    }

    /** Each audio sample's (rate, channels), as the format given before it says, and its time. */
    private class Samples : ExtractorOutput {
        private var format: Format? = null
        val formats = mutableListOf<Pair<Int, Int>>()
        val timesUs = mutableListOf<Long>()

        override fun track(id: Int, type: Int): TrackOutput =
            if (type != C.TRACK_TYPE_AUDIO) {
                DiscardingTrackOutput()
            } else {
                object : TrackOutput {
                    override fun format(format: Format) {
                        this@Samples.format = format
                    }

                    override fun sampleData(
                        input: DataReader,
                        length: Int,
                        allowEndOfInput: Boolean,
                        sampleDataPart: Int,
                    ): Int = throw UnsupportedOperationException()

                    override fun sampleData(data: ParsableByteArray, length: Int, part: Int) {
                        data.skipBytes(length)
                    }

                    override fun sampleMetadata(
                        timeUs: Long,
                        flags: Int,
                        size: Int,
                        offset: Int,
                        cryptoData: TrackOutput.CryptoData?,
                    ) {
                        val format = checkNotNull(format)
                        formats += format.sampleRate to format.channelCount
                        timesUs += timeUs
                    }
                }
            }

        override fun endTracks() = Unit

        override fun seekMap(seekMap: SeekMap) = Unit
    }

    /** Keeps what the renderer reads in the first connection the player makes. */
    private inner class FirstConnection : Capture {
        private var first: Any? = null

        override fun periodCreated(period: Any) {
            if (first == null) first = period
        }

        override fun periodReleased(period: Any) = Unit

        override fun format(period: Any, format: Format) {
            if (period === first) formats += format
        }

        override fun frame(period: Any, timeUs: Long, buffer: ByteBuffer, from: Int, to: Int) {
            if (period !== first) return
            val bytes = ByteArray(to - from)
            buffer.duplicate().apply { position(from) }.get(bytes)
            frames += timeUs to bytes
        }

        override fun reset(period: Any, positionUs: Long) = Unit

        override fun restart(period: Any) = Unit
    }
}

/**
 * An ADTS [frame] without a CRC, with one: protection absent cleared, the length 2 bytes more, and
 * 2 bytes after the header, which Media3 skips without checking.
 */
private fun withCrc(frame: ByteArray): ByteArray {
    val header = frame.copyOf(7)
    header[1] = (header[1].toInt() and 0xFE).toByte()
    header.setLength(frame.size + 2)
    return header + byteArrayOf(0x12, 0x34) + frame.copyOfRange(7, frame.size)
}

/** Sets the frame length in the ADTS header at the start of this array to [length]. */
private fun ByteArray.setLength(length: Int) {
    this[3] = ((this[3].toInt() and 0xFC) or (length shr 11)).toByte()
    this[4] = (length shr 3).toByte()
    this[5] = ((this[5].toInt() and 0x1F) or ((length and 7) shl 5)).toByte()
}

/**
 * An ID3v2.4 tag: "ID3", version 4.0, its flags, the size of [contents] bytes after its header as
 * four bytes of seven bits, the contents, and, with a [footer], the footer its flags name.
 */
private fun id3(contents: Int = 0, footer: Boolean = false): ByteArray {
    val flags = if (footer) 0x10 else 0
    val size = (3 downTo 0).map { (contents shr (7 * it)) and 0x7F }
    val header = byteArrayOf(0x49, 0x44, 0x33, 4, 0, flags.toByte()) + size.map { it.toByte() }
    val end =
        if (footer) byteArrayOf(0x33, 0x44, 0x49, 4, 0, flags.toByte()) + size.map { it.toByte() }
        else byteArrayOf()
    return header + ByteArray(contents) { 0x20 } + end
}

/** A frame's length at 44.1 kHz and at 48 kHz, as Media3 counts it. */
private const val STEREO_US = 1_000_000L * 1024 / 44_100
private const val MONO_US = 1_000_000L * 1024 / 48_000

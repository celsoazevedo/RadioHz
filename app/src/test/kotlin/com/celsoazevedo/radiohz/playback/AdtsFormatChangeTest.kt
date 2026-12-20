package com.celsoazevedo.radiohz.playback

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.extractor.AacUtil
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ForwardingExtractorInput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.ts.AdtsExtractor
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
 * first frame of the new one, timed on at its own rate; a damaged header is no change.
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
            val extractor = ChangingAdtsExtractor(AdtsExtractor())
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
    val length = frame.size + 2
    header[1] = (header[1].toInt() and 0xFE).toByte()
    header[3] = ((header[3].toInt() and 0xFC) or (length shr 11)).toByte()
    header[4] = (length shr 3).toByte()
    header[5] = ((header[5].toInt() and 0x1F) or ((length and 7) shl 5)).toByte()
    return header + byteArrayOf(0x12, 0x34) + frame.copyOfRange(7, frame.size)
}

/** A frame's length at 44.1 kHz and at 48 kHz, as Media3 counts it. */
private const val STEREO_US = 1_000_000L * 1024 / 44_100
private const val MONO_US = 1_000_000L * 1024 / 48_000

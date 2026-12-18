package com.celsoazevedo.radiohz.playback

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.ParserException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.playback.recording.Capture
import com.celsoazevedo.radiohz.playback.recording.CapturingMediaSource
import com.celsoazevedo.radiohz.playback.recording.FakeRecorder
import com.celsoazevedo.radiohz.playback.recording.Recorder
import com.celsoazevedo.radiohz.playback.recording.oggPackets
import com.celsoazevedo.radiohz.playback.recording.oggPages
import com.celsoazevedo.radiohz.playback.recording.opusSamples
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, formats: a chained Ogg Opus stream, a new logical stream with its own headers
 * at each song, reaches the audio renderer as one stream of audio packets, timed on from the stream
 * before, with a new format where the identification header changes.
 */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class ChainedOggOpusTest {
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

    /** The fixture: three streams, two stereo with the same identification header, then mono. */
    private val chained = fixture("opus-chained.ogg")
    private val pages = oggPages(chained)
    private val packets = oggPackets(pages).map { it.bytes }
    private val heads = packets.filter { it.startsWith("OpusHead") }
    private val audio = packets.filter { !it.startsWith("OpusHead") && !it.startsWith("OpusTags") }

    @After fun tearDown() = rig.close()

    @Test
    fun aChainedStreamReachesTheRendererAsOneStreamOfAudio() {
        assertEquals("Three streams", 3, heads.size)
        rig.server.answer("/live.ogg", audio(chained, "audio/ogg"))

        rig.player.playStation(rig.station("/live.ogg").id)
        rig.runUntil { frames.size >= audio.size || rig.exo.playerError != null }

        assertNull(rig.exo.playerError)
        val read = frames.take(audio.size)
        val headers = read.count { (_, bytes) -> bytes.startsWith("Opus") }
        assertEquals("Headers handed to the renderer as audio", 0, headers)
        read.forEachIndexed { i, (_, bytes) -> assertArrayEquals("Packet $i", audio[i], bytes) }
        // Media3 times each packet by the samples before it, from the start of the stream.
        val times = audio.runningFold(0L) { samples, packet -> samples + opusSamples(packet) }
        assertEquals(
            "Each packet follows the one before, across each join",
            times.take(audio.size).map { it * 1_000_000 / 48_000 },
            read.map { it.first },
        )
        assertEquals("Stereo, then mono", listOf(2, 1), formats.map { it.channelCount })
        assertArrayEquals(heads[0], formats[0].initializationData[0])
        assertArrayEquals(heads[2], formats[1].initializationData[0])
    }

    /** Untrusted data: an identification header too short to read fails the connection. */
    @Test
    fun aShortIdentificationHeaderFailsTheConnection() {
        // The second stream's first page, which holds its identification header alone.
        val second = pages.indexOfFirst { it.serial != pages[0].serial }
        val page = pages[second].bytes
        val short = page.copyOf(27) + byteArrayOf(12) + page.copyOfRange(28, 28 + 12)
        short[26] = 1
        val stream =
            pages.take(second).flatMap { it.bytes.toList() } +
                short.toList() +
                pages.drop(second + 1).flatMap { it.bytes.toList() }
        rig.server.answer("/live.ogg", audio(stream.toByteArray(), "audio/ogg"))

        rig.player.playStation(rig.station("/live.ogg").id)
        rig.runUntilStopped()

        val causes = generateSequence(rig.exo.playerError as Throwable?) { it.cause }.toList()
        assertTrue("$causes", causes.any { it is ParserException })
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

private fun ByteArray.startsWith(magic: String): Boolean =
    size >= magic.length && copyOf(magic.length).contentEquals(magic.toByteArray())

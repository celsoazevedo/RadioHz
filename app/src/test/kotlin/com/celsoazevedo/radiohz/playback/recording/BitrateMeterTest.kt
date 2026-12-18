package com.celsoazevedo.radiohz.playback.recording

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import com.celsoazevedo.radiohz.playback.fixture
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * docs/playback.md, the player interface: the bitrate measured from a stream's frames, as the
 * capture point gives them, for a stream that declares none. The frames are those of the tone
 * fixtures, as Media3 gives them: MP3 frames whole, AAC frames without their ADTS headers.
 */
@OptIn(UnstableApi::class)
class BitrateMeterTest {
    private val meter = BitrateMeter()

    private val mp3 = format(MimeTypes.AUDIO_MPEG, 44_100)
    private val aac = format(MimeTypes.AUDIO_AAC, 44_100)

    /** Plays [sizes] as frames of [samples] samples at [sampleRate] from [startUs]. */
    private fun play(sizes: List<Int>, samples: Int, sampleRate: Int, startUs: Long = 0) =
        sizes.forEachIndexed { i, size ->
            meter.frame(startUs + i * samples * 1_000_000L / sampleRate, size)
        }

    /** The bitrate measured from the fixture [name], played over and over, as Media3 reads it. */
    private fun measure(name: String): Int {
        val source = fixture(name)
        if (name.endsWith(".mp3")) {
            val frames = mp3Frames(source)
            meter.format(format(MimeTypes.AUDIO_MPEG, frames[0].sampleRate))
            val sizes = List(REPEATS) { frames.map { it.bytes.size } }.flatten()
            play(sizes, frames[0].samples, frames[0].sampleRate)
        } else {
            val frames = adtsFrames(source)
            val rate = ADTS_RATES[frames[0].samplingIndex]
            meter.format(format(MimeTypes.AUDIO_AAC, rate))
            val sizes = List(REPEATS) { frames.map { it.payload.size } }.flatten()
            play(sizes, AAC_SAMPLES, rate)
        }
        return meter.bitrate.value
    }

    @Test fun mp3At128() = assertEquals(128_000, measure("mp3-44k.mp3"))

    @Test fun mpeg2Mp3At32() = assertEquals(32_000, measure("mp3-22k.mp3"))

    /**
     * AAC-LC at 96 kbit/s: its frames without the headers, the encoder's quiet start among them
     * each time the file starts again, read 90.7 kbit/s, 5.6% under.
     */
    @Test fun aacAt96() = assertEquals(96_000, measure("lc.aac"))

    /** AAC-LC at 64 kbit/s: 61.7 kbit/s, 3.6% under. */
    @Test fun aacAt64() = assertEquals(64_000, measure("lc64.aac"))

    /** HE-AAC at 48 kbit/s, its frames timed at the core rate, 22,050 Hz: 47.6 kbit/s. */
    @Test fun heAacAt48() = assertEquals(48_000, measure("he.aac"))

    /** HE-AAC v2 at 32 kbit/s: 31.8 kbit/s. */
    @Test fun heAacV2At32() = assertEquals(32_000, measure("hev2.aac"))

    /**
     * AAC at 128 kbit/s at 48 kHz from an encoder that counts the 7-byte ADTS headers in its
     * bitrate: 341 bytes a frame with the header, 334 without, 125.3 kbit/s, 2.1% under.
     */
    @Test
    fun aacAt128WithTheHeadersCounted() {
        meter.format(format(MimeTypes.AUDIO_AAC, 48_000))
        play(List(500) { 334 }, AAC_SAMPLES, 48_000)
        assertEquals(128_000, meter.bitrate.value)
    }

    /** A variable bitrate: frames of 300, 640 and 470 bytes, 470 on average, 143.9 kbit/s. */
    @Test
    fun aVariableBitrateThatIsNotACommonOne() {
        meter.format(mp3)
        play(List(400) { listOf(300, 640, 470)[it % 3] }, MP3_SAMPLES, 44_100)
        assertEquals(144_000, meter.bitrate.value)
    }

    /** 235 bytes a frame of MP3 at 44.1 kHz: 72.0 kbit/s, 10% from 80 and 12.5% from 64. */
    @Test
    fun anOddBitrate() {
        meter.format(mp3)
        play(List(400) { 235 }, MP3_SAMPLES, 44_100)
        assertEquals(72_000, meter.bitrate.value)
    }

    @Test
    fun rounding() {
        assertEquals("Exact", 128_000, roundedBitrate(128_000))
        assertEquals("6% under a common bitrate", 96_000, roundedBitrate(90_240))
        assertEquals("6% over a common bitrate", 96_000, roundedBitrate(101_760))
        assertEquals("Just past 6%, to the whole kbit/s", 90_000, roundedBitrate(90_200))
        assertEquals("Between 112 and 128, near neither", 120_000, roundedBitrate(120_000))
        assertEquals("Half a kbit/s rounds up", 89_000, roundedBitrate(88_500))
        assertEquals("Above the highest common bitrate", 853_000, roundedBitrate(852_700))
        assertEquals("Low", 8_000, roundedBitrate(7_800))
    }

    /** Nothing is measured until the frames span 10 seconds. */
    @Test
    fun nothingBeforeTenSeconds() {
        meter.format(mp3)
        // 382 frames of 1,152 samples span 381 frames from the first's start: 9.95 seconds.
        play(List(382) { 418 }, MP3_SAMPLES, 44_100)
        assertEquals(0, meter.bitrate.value)
        play(List(2) { 418 }, MP3_SAMPLES, 44_100, startUs = 382 * MP3_US)
        assertEquals(128_000, meter.bitrate.value)
    }

    /** Each connection's times start again, so its frames are counted alone. */
    @Test
    fun aNewConnectionCountsAgain() {
        meter.format(mp3)
        play(List(300) { 418 }, MP3_SAMPLES, 44_100)
        meter.newConnection()
        meter.format(mp3)
        // A live HLS stream's times go on from where its playlist is, a minute later.
        play(List(300) { 418 }, MP3_SAMPLES, 44_100, startUs = 60_000_000)
        assertEquals("Two connections of under 10 seconds", 0, meter.bitrate.value)
        play(List(100) { 418 }, MP3_SAMPLES, 44_100, startUs = 60_000_000 + 300 * MP3_US)
        assertEquals(128_000, meter.bitrate.value)
    }

    /**
     * Frames read again after a reset come no later than the one before: the count starts again.
     */
    @Test
    fun framesReadAgainAreNotCountedTwice() {
        meter.format(mp3)
        play(List(300) { 418 }, MP3_SAMPLES, 44_100)
        // Reset to frame 100; read again, the frames would count twice in the same time.
        play(List(300) { 418 }, MP3_SAMPLES, 44_100, startUs = 100 * MP3_US)
        assertEquals("Under 10 seconds since the reset", 0, meter.bitrate.value)
        play(List(200) { 418 }, MP3_SAMPLES, 44_100, startUs = 400 * MP3_US)
        assertEquals(128_000, meter.bitrate.value)
    }

    /**
     * The figure is measured once: the frames after it, the same format at a reconnect included, do
     * not change it. Another format is measured again, and another stream drops it.
     */
    @Test
    fun measuredOnceForEachFormat() {
        meter.format(mp3)
        play(List(400) { 418 }, MP3_SAMPLES, 44_100)
        play(List(400) { 235 }, MP3_SAMPLES, 44_100, startUs = 400 * MP3_US)
        assertEquals("Changed by later frames", 128_000, meter.bitrate.value)

        meter.newConnection()
        meter.format(format(MimeTypes.AUDIO_MPEG, 44_100))
        play(List(400) { 235 }, MP3_SAMPLES, 44_100)
        assertEquals("Changed by a reconnect", 128_000, meter.bitrate.value)

        meter.newConnection()
        meter.format(aac)
        assertEquals("Kept for another format", 0, meter.bitrate.value)
        play(List(500) { 174 }, AAC_SAMPLES, 44_100)
        assertEquals(60_000, meter.bitrate.value)

        meter.newStream()
        assertEquals("Kept for another stream", 0, meter.bitrate.value)
        play(List(500) { 174 }, AAC_SAMPLES, 44_100)
        assertEquals("Measured before the format is known", 0, meter.bitrate.value)
    }

    private companion object {
        /** How many times a fixture of 2 or 3 seconds plays: for over 10 seconds. */
        const val REPEATS = 6

        const val MP3_SAMPLES = 1152
        const val AAC_SAMPLES = 1024
        const val MP3_US = MP3_SAMPLES * 1_000_000L / 44_100

        /** The sample rates of ADTS's sampling index. */
        val ADTS_RATES = intArrayOf(96_000, 88_200, 64_000, 48_000, 44_100, 32_000, 24_000, 22_050)

        fun format(mimeType: String, sampleRate: Int): Format =
            Format.Builder()
                .setSampleMimeType(mimeType)
                .setSampleRate(sampleRate)
                .setChannelCount(2)
                .build()
    }
}

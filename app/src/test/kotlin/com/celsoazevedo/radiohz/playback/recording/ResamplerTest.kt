package com.celsoazevedo.radiohz.playback.recording

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The sample-rate converter used to record a station at a rate its encoder takes: a flat passband,
 * images and aliases at least 60 dB down, the output in time with the input and of the length the
 * ratio gives, and channels kept apart.
 */
class ResamplerTest {
    @Test
    fun tonesPassFlatFrom20HzTo20kHz() {
        for (frequency in listOf(20.0, 100.0, 1_000.0, 5_000.0, 10_000.0, 15_000.0, 18_000.0)) {
            val fit = convert(44_100, frequency)
            assertEquals("Gain at $frequency Hz", 0.0, fit.gainDb, 0.5)
        }
        assertEquals("Gain at 20 kHz", 0.0, convert(44_100, 20_000.0).gainDb, 0.1)
    }

    @Test
    fun imagesAreAtLeast60DbDown() {
        for (frequency in listOf(1_000.0, 10_000.0, 15_000.0, 18_000.0, 20_000.0)) {
            val fit = convert(44_100, frequency)
            assertTrue("Rest at $frequency Hz: ${fit.restDb} dB", fit.restDb < -60)
        }
    }

    @Test
    fun convertingDownRemovesWhatWouldAlias() {
        assertEquals("Gain at 10 kHz", 0.0, convert(96_000, 10_000.0).gainDb, 0.5)

        // 30 kHz would alias to 18 kHz at 48 kHz: everything in the output is the alias.
        val output = convertChunked(Resampler(96_000, 48_000, 1), sine(96_000, 30_000.0, 192_000))
        val levelDb = 20 * log10(rms(output, 12_000, 84_000) / (AMPLITUDE / sqrt(2.0)))
        assertTrue("Alias of 30 kHz: $levelDb dB", levelDb < -60)
    }

    @Test
    fun theOutputIsInTimeWithTheInput() {
        for ((input, frequency) in
            listOf(44_100 to 1_000.0, 44_100 to 10_000.0, 22_050 to 3_000.0, 96_000 to 7_000.0)) {
            val fit = convert(input, frequency)
            // From the phase difference to time, in samples at the output rate.
            val samples = (fit.phase - PHASE) / (2 * PI * frequency / 48_000)
            assertEquals("Delay from $input Hz at $frequency Hz", 0.0, samples, 0.01)
        }
    }

    @Test
    fun theLengthIsTheInputTimesTheRatioRoundedHalfUp() {
        val ratios = listOf(44_100 to 48_000, 96_000 to 48_000, 8_000 to 48_000, 44_056 to 48_000)
        for ((input, output) in ratios) {
            for (frames in listOf(0, 1, 2, 3, 147, 1_000, 44_101)) {
                val samples =
                    convertChunked(Resampler(input, output, 1), sine(input, 440.0, frames))
                assertEquals(
                    "$frames frames from $input to $output Hz",
                    (frames.toLong() * output * 2 + input) / (2L * input),
                    samples.size.toLong(),
                )
            }
        }
        // 3 frames from 96 to 48 kHz are 1.5 frames, rounded up.
        assertEquals(2, convertChunked(Resampler(96_000, 48_000, 1), FloatArray(3)).size)
        // 7 frames from 44.1 to 48 kHz are 7.62 frames.
        assertEquals(8, convertChunked(Resampler(44_100, 48_000, 1), FloatArray(7)).size)
    }

    @Test
    fun chunksGiveTheSameSamplesAsOneCall() {
        val input = sine(44_100, 1_000.0, 20_000)
        val resampler = Resampler(44_100, 48_000, 1)
        val whole = resampler.process(input, input.size) + resampler.finish()

        assertArrayEquals(whole, convertChunked(Resampler(44_100, 48_000, 1), input), 0f)
    }

    @Test
    fun stereoChannelsAreIndependentAndMatchMono() {
        val left = sine(44_100, 1_000.0, 44_100)
        val right = sine(44_100, 5_000.0, 44_100)
        val stereo = FloatArray(left.size * 2)
        for (i in left.indices) stereo[2 * i] = left[i]

        val leftOnly = convertChunked(Resampler(44_100, 48_000, 2), stereo, channels = 2)
        val silence = FloatArray(leftOnly.size / 2) { leftOnly[2 * it + 1] }
        assertTrue("A tone in the left only", silence.maxOf { abs(it) } < AMPLITUDE * 1e-5)

        for (i in right.indices) stereo[2 * i + 1] = right[i]
        val both = convertChunked(Resampler(44_100, 48_000, 2), stereo, channels = 2)
        val leftMono = convertChunked(Resampler(44_100, 48_000, 1), left)
        val rightMono = convertChunked(Resampler(44_100, 48_000, 1), right)
        assertArrayEquals(leftMono, FloatArray(both.size / 2) { both[2 * it] }, 0f)
        assertArrayEquals(rightMono, FloatArray(both.size / 2) { both[2 * it + 1] }, 0f)
    }

    @Test
    fun otherRatesConvertTo48kHz() {
        // 44,056 Hz gives a ratio of 6,000 / 5,507, too many phases for a row each: its taps are
        // interpolated. 48 kHz to itself still works.
        for (input in listOf(8_000, 11_025, 16_000, 22_050, 32_000, 88_200, 44_056, 48_000)) {
            val fit = convert(input, 1_000.0)
            assertEquals("Gain from $input Hz", 0.0, fit.gainDb, 0.5)
            assertTrue("Rest from $input Hz: ${fit.restDb} dB", fit.restDb < -60)
        }
        for (frequency in listOf(15_000.0, 20_000.0)) {
            val fit = convert(44_056, frequency)
            assertEquals("Gain from 44,056 Hz at $frequency Hz", 0.0, fit.gainDb, 0.5)
            assertTrue("Rest at $frequency Hz: ${fit.restDb} dB", fit.restDb < -60)
        }
    }

    @Test
    fun convertingDownToAnOddRateWorks() {
        val fit = convert(48_000, 1_000.0, outputRate = 44_100)
        assertEquals(0.0, fit.gainDb, 0.5)
        assertTrue("Rest: ${fit.restDb} dB", fit.restDb < -60)
    }

    /**
     * Converts 2 seconds of a sine at [frequency] and fits a sine to the middle 1.5 seconds of the
     * output.
     */
    private fun convert(inputRate: Int, frequency: Double, outputRate: Int = 48_000): Fit {
        val output =
            convertChunked(
                Resampler(inputRate, outputRate, 1),
                sine(inputRate, frequency, inputRate * 2),
            )
        assertEquals(outputRate * 2, output.size)
        return fit(output, outputRate, frequency, outputRate / 4, outputRate * 7 / 4)
    }

    /** Feeds [input] in chunks of uneven sizes, 0 and 1 frame among them, then finishes. */
    private fun convertChunked(
        resampler: Resampler,
        input: FloatArray,
        channels: Int = 1,
    ): FloatArray {
        val chunk = FloatArray(4_096 * channels)
        val outputs = mutableListOf<FloatArray>()
        val total = input.size / channels
        var at = 0
        var next = 0
        while (at < total) {
            val frames = minOf(CHUNKS[next++ % CHUNKS.size], total - at)
            input.copyInto(chunk, 0, at * channels, (at + frames) * channels)
            outputs += resampler.process(chunk, frames)
            at += frames
        }
        outputs += resampler.finish()
        return outputs.reduce(FloatArray::plus)
    }

    private fun sine(rate: Int, frequency: Double, frames: Int): FloatArray =
        FloatArray(frames) { (AMPLITUDE * sin(2 * PI * frequency * it / rate + PHASE)).toFloat() }

    private class Fit(val gainDb: Double, val phase: Double, val restDb: Double)

    /**
     * The least-squares fit of a sine at [frequency] to [samples] from [from] to [to]: its gain
     * against [AMPLITUDE], its phase, and the level of everything else against it.
     */
    private fun fit(samples: FloatArray, rate: Int, frequency: Double, from: Int, to: Int): Fit {
        val step = 2 * PI * frequency / rate
        var ss = 0.0
        var cc = 0.0
        var sc = 0.0
        var ys = 0.0
        var yc = 0.0
        for (n in from until to) {
            val s = sin(step * n)
            val c = cos(step * n)
            ss += s * s
            cc += c * c
            sc += s * c
            ys += samples[n] * s
            yc += samples[n] * c
        }
        val determinant = ss * cc - sc * sc
        val a = (ys * cc - yc * sc) / determinant
        val b = (yc * ss - ys * sc) / determinant
        var rest = 0.0
        for (n in from until to) {
            val error = samples[n] - a * sin(step * n) - b * cos(step * n)
            rest += error * error
        }
        val amplitude = hypot(a, b)
        return Fit(
            gainDb = 20 * log10(amplitude / AMPLITUDE),
            phase = atan2(b, a),
            restDb = 20 * log10(sqrt(rest / (to - from)) / (amplitude / sqrt(2.0))),
        )
    }

    private fun rms(samples: FloatArray, from: Int, to: Int): Double =
        sqrt((from until to).sumOf { samples[it].toDouble() * samples[it] } / (to - from))

    private companion object {
        const val AMPLITUDE = 0.5
        const val PHASE = 0.3
        val CHUNKS = intArrayOf(0, 1, 4_096, 7, 333, 1_024, 0, 1, 2_000)
    }
}

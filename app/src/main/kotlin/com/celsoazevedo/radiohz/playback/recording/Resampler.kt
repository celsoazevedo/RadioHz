package com.celsoazevedo.radiohz.playback.recording

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The taps on each side of an output sample's time, counted at the lower of the two rates: 64, so
 * 128 taps per output sample when converting up.
 */
private const val HALF_TAPS = 64

/**
 * The filter's cutoff, as a fraction of the lower rate: midway between the end of the passband at
 * 0.45 (19.8 kHz at 44.1 kHz) and the start of the stopband at 0.5, that rate's Nyquist frequency.
 */
private const val CUTOFF = 0.475

/** The Kaiser window's beta: about 100 dB down in the stopband with [HALF_TAPS]. */
private const val BETA = 10.0

/** The most rows of taps between two input samples, when converting up. */
private const val MAX_PHASES = 1_024

/**
 * Converts interleaved float samples from [inputRate] to [outputRate], for an encoder that does not
 * take the station's rate: Android's Opus encoder takes only 48 kHz.
 *
 * Output frame n lies at input time n * M / L, where L / M is outputRate / inputRate in lowest
 * terms. Each output sample is the sum of the input samples around that time, weighted by a sinc
 * low-pass filter in a Kaiser window, centred on it: so the filter adds no delay, and the output
 * stays in time with the input. The cutoff is set by the lower rate, so the filter removes the
 * images when converting up and what would alias when converting down. Input before the start and
 * after the end counts as silence.
 *
 * The taps are kept in a table of rows, one for each phase, the fraction of an input sample at
 * which an output frame lies. When L is at most 1,024 (scaled down by outputRate / inputRate when
 * converting down), which holds for every standard rate, there is a row for each of the L phases
 * and each output uses its exact row. Otherwise rows are kept at 1,024 even steps between two input
 * samples, and an output between two rows is interpolated linearly between their two sums. Either
 * way the table holds at most about 140,000 taps for a ratio up to 48 to 1, as fewer rows are kept
 * when converting down, where each row is longer.
 *
 * Once [finish] is called the stream has ended, and the output has round(input frames * L / M)
 * frames in all, rounding half up. No more input may follow.
 *
 * Not thread-safe.
 */
internal class Resampler(inputRate: Int, outputRate: Int, private val channels: Int) {
    private val up: Int
    private val down: Int

    /** How far an output's taps reach on each side of its time, in input frames. */
    private val half: Int
    private val taps: Int
    private val phases: Int

    /** Row after row of [taps] taps, one row for each phase from 0 to [phases], both included. */
    private val table: FloatArray

    init {
        require(inputRate > 0 && outputRate > 0 && channels > 0)
        val common = gcd(inputRate, outputRate)
        up = outputRate / common
        down = inputRate / common
        // The lower rate as a fraction of the input rate: the filter is that much narrower, and
        // so that much longer, counted in input samples.
        val lower = minOf(1.0, outputRate.toDouble() / inputRate)
        half = ceil(HALF_TAPS / lower).toInt()
        taps = 2 * half
        val maxPhases = ceil(MAX_PHASES * lower).toInt()
        phases = if (up <= maxPhases) up else maxPhases
        table = FloatArray((phases + 1) * taps)
        val cutoff = CUTOFF * lower
        val window = besselI0(BETA)
        for (row in 0..phases) {
            val start = row * taps
            var sum = 0.0
            for (i in 0 until taps) {
                // From this tap's input sample to the output's time, in input samples.
                val distance = row.toDouble() / phases + half - 1 - i
                val x = distance / half
                val kaiser = if (abs(x) >= 1) 0.0 else besselI0(BETA * sqrt(1 - x * x)) / window
                val sinc =
                    if (distance == 0.0) 2 * cutoff
                    else sin(2 * PI * cutoff * distance) / (PI * distance)
                val tap = sinc * kaiser
                table[start + i] = tap.toFloat()
                sum += tap
            }
            // Each row adds up to exactly 1, so a constant passes unchanged at every phase.
            for (i in start until start + taps) table[i] = (table[i] / sum).toFloat()
        }
    }

    /** Input frames kept, interleaved: the taps of the next output and every frame after. */
    private var history = FloatArray((taps + 4_096) * channels)

    /** The frames in [history]: at first, the silence before the start. */
    private var size = half - 1

    /** The frame in [history] of the next output's first tap. */
    private var first = 0

    /** How far the next output lies past an input frame, in steps of 1 / L of a frame. */
    private var phase = 0

    private var inputFrames = 0L
    private var outputFrames = 0L

    /**
     * Resamples [frames] frames of interleaved samples at the start of [input]; returns the output
     * frames ready so far, interleaved, sized exactly.
     */
    fun process(input: FloatArray, frames: Int): FloatArray {
        require(frames >= 0 && frames * channels <= input.size)
        makeRoom(frames)
        System.arraycopy(input, 0, history, size * channels, frames * channels)
        size += frames
        inputFrames += frames
        return resample(ready())
    }

    /** The input has ended: returns the rest of the output. */
    fun finish(): FloatArray {
        val total = (inputFrames * up * 2 + down) / (2L * down)
        val rest = (total - outputFrames).toInt()
        if (rest <= 0) return FloatArray(0)
        // Input frames from the next output's time to the last output's.
        val ahead = ((total - 1) * down / up - outputFrames * down / up).toInt()
        makeRoom(ahead + taps)
        val needed = first + ahead + taps
        if (needed > size) {
            history.fill(0f, size * channels, needed * channels)
            size = needed
        }
        return resample(rest)
    }

    /** How many outputs have every tap in [history]. */
    private fun ready(): Int {
        var count = 0
        var at = first
        var next = phase
        while (at + taps <= size) {
            count++
            next += down
            at += next / up
            next %= up
        }
        return count
    }

    /** Makes the next [count] outputs, which must be ready. */
    private fun resample(count: Int): FloatArray {
        val output = FloatArray(count * channels)
        var out = 0
        repeat(count) {
            // The row at or before this phase, and how far the phase is towards the next row.
            val scaled = phase.toLong() * phases
            val row = (scaled / up).toInt() * taps
            val weight = (scaled % up).toFloat() / up
            for (channel in 0 until channels) {
                var sample = sum(row, channel)
                if (weight > 0f) sample += weight * (sum(row + taps, channel) - sample)
                output[out++] = sample
            }
            phase += down
            first += phase / up
            phase %= up
        }
        outputFrames += count
        return output
    }

    /** The next output's sample in [channel], with the taps of the row starting at [row]. */
    private fun sum(row: Int, channel: Int): Float {
        var sum = 0f
        var at = first * channels + channel
        for (i in row until row + taps) {
            sum += table[i] * history[at]
            at += channels
        }
        return sum
    }

    /** Drops the frames before [first] and makes room for [frames] more after [size]. */
    private fun makeRoom(frames: Int) {
        if (first > 0) {
            System.arraycopy(history, first * channels, history, 0, (size - first) * channels)
            size -= first
            first = 0
        }
        val needed = (size + frames) * channels
        if (needed > history.size) history = history.copyOf(maxOf(needed, history.size * 2))
    }
}

private tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)

/** The modified Bessel function of the first kind, order 0, from its power series. */
private fun besselI0(x: Double): Double {
    val quarter = x * x / 4
    var term = 1.0
    var sum = 1.0
    var k = 1
    while (term > sum * 1e-12) {
        term *= quarter / (k.toDouble() * k)
        sum += term
        k++
    }
    return sum
}

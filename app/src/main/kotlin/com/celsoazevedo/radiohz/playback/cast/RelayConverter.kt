package com.celsoazevedo.radiohz.playback.cast

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import com.celsoazevedo.radiohz.data.DebugLog
import com.celsoazevedo.radiohz.data.model.ConvertedFormat
import com.celsoazevedo.radiohz.playback.recording.Conversion
import com.celsoazevedo.radiohz.playback.recording.Converter
import com.celsoazevedo.radiohz.playback.recording.StreamWriter
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Writes the station's frames as the relay sends them, on a thread of its own, and puts them in
 * [stream]: through one of the recorder's writers, a conversion ([Converter]) or a copy, one from
 * [writerFor] for as long as it works, so that a new connection to the station goes on in the same
 * stream, and with a conversion a new format too. One that fails is dropped and another made at the
 * next frame; after [MAX_FAILURES] with no sound in between, as for a format the phone cannot
 * decode, [onFailed] is called on this thread. It is called at the first failure of a format with a
 * header: a new writer would start with another, in the middle of the stream. Once [finish]ed, it
 * writes the rest and ends the stream.
 */
@OptIn(UnstableApi::class)
internal class RelayConverter(
    private val stream: RelayStream,
    private val writerFor: (Format) -> StreamWriter,
    private val onFailed: () -> Unit,
) {
    private class Frame(val bytes: ByteArray, val format: Format)

    private val frames = ConcurrentLinkedQueue<Frame>()
    private val queuedBytes = AtomicLong()
    private val closed = CountDownLatch(1)

    /** Whether the frames end with those queued: the stream ends once they are written. */
    @Volatile private var finishing = false

    // The converter's thread only.
    private var writer: StreamWriter? = null
    private var failures = 0

    /** How long the sound written lasts that is not in [stream] yet. */
    private var pendingUs = 0L
    private val converted = ByteArrayOutputStream()

    init {
        relayThread("convert") {
            try {
                // Woken for every frame, it would run 40 times a second and more.
                while (!closed.await(CONVERT_EVERY_MS, TimeUnit.MILLISECONDS)) {
                    // Read first, so that every frame queued before the end was asked is written.
                    val last = finishing
                    convertQueued()
                    if (last) {
                        writeRest()
                        break
                    }
                }
            } finally {
                writer?.release()
            }
        }
    }

    /**
     * Queues a frame of the station's, and returns at once. A phone that converts slower than the
     * station plays loses the oldest frames queued.
     */
    fun add(frame: ByteArray, format: Format) {
        frames.add(Frame(frame, format))
        queuedBytes.addAndGet(frame.size.toLong())
        while (queuedBytes.get() > MAX_QUEUED_BYTES) take() ?: break
    }

    /**
     * Writes the frames queued, and what the writer holds back, as at the end of a saved recording,
     * and then ends the stream: each connection is given the rest, and then the end.
     */
    fun finish() {
        finishing = true
    }

    /** Ends the work: at once, but for the frame being converted. */
    fun close() = closed.countDown()

    private fun take(): Frame? =
        frames.poll()?.also { queuedBytes.addAndGet(-it.bytes.size.toLong()) }

    private fun convertQueued() {
        while (closed.count > 0) convert(take() ?: return)
    }

    private fun convert(frame: Frame) {
        converted.reset()
        try {
            val writer = writer ?: writerFor(frame.format).also { writer = it }
            writer.source(frame.format)
            val before = writer.durationUs
            writer.write(frame.bytes, converted)
            pendingUs += writer.durationUs - before
            // Ogg's pages, which hold many frames.
            if (pendingUs >= FLUSH_US) writer.flush(converted)
            // All of it is written with the first frame.
            if (stream.header == null && writer.headerBytes > 0) {
                val bytes = converted.toByteArray()
                stream.header = bytes.copyOf(writer.headerBytes)
                converted.reset()
                converted.write(bytes, writer.headerBytes, bytes.size - writer.headerBytes)
            }
        } catch (e: Exception) {
            // A codec that failed or stalled, or a frame it refused.
            DebugLog.add("relay: conversion failed: ${e.javaClass.simpleName}")
            writer?.release()
            writer = null
            if (++failures == MAX_FAILURES || stream.header != null) onFailed()
            return
        }
        if (converted.size() == 0) return
        failures = 0
        stream.add(converted.toByteArray(), pendingUs)
        pendingUs = 0
    }

    /** Writes what the writer holds back, and what its codecs hold, then ends [stream]. */
    private fun writeRest() {
        converted.reset()
        writer?.let { writer ->
            try {
                val before = writer.durationUs
                writer.finish(converted)
                pendingUs += writer.durationUs - before
            } catch (e: Exception) {
                // What it held is lost; what was written before goes out.
                DebugLog.add("relay: the end failed: ${e.javaClass.simpleName}")
                converted.reset()
            }
        }
        if (converted.size() > 0) stream.add(converted.toByteArray(), pendingUs)
        pendingUs = 0
        stream.finish()
    }
}

/**
 * The recorder's conversion of [format] as [conversion] asks: AAC at no more than the most it
 * allows for the station ([aacBitrateKbps]).
 */
@OptIn(UnstableApi::class)
internal fun relayWriter(format: Format, conversion: Conversion): StreamWriter =
    Converter(
        format,
        if (conversion is Conversion.Encoded && conversion.format == ConvertedFormat.Aac) {
            val kbps = conversion.bitrateKbps
            conversion.copy(
                bitrateKbps = aacBitrateKbps(kbps, format.sampleRate, format.channelCount),
            )
        } else {
            conversion
        },
    )

/**
 * The bitrate of the relay's AAC for a station of [sampleRate] and [channels], in kbit/s: [wanted],
 * or for a low rate or one channel the most AAC allows if that is less, 6 bits a sample of each
 * channel (ISO/IEC 14496-3: 6,144 bits a frame of 1,024 samples).
 */
internal fun aacBitrateKbps(wanted: Int, sampleRate: Int, channels: Int): Int =
    if (sampleRate <= 0 || channels <= 0) wanted
    else minOf(wanted, 6 * sampleRate * minOf(channels, 2) / 1000)

/** How much sound Ogg's pages hold: little, so that a connection can begin where it should. */
private const val FLUSH_US = 200_000L

/** How often what the player has read is converted: well under the cushion the device has. */
private const val CONVERT_EVERY_MS = 250L

/** The most queued, as for the recorder (`QUEUE_BYTES`): minutes of audio at radio bitrates. */
internal const val MAX_QUEUED_BYTES = 4L * 1024 * 1024

internal const val MAX_FAILURES = 3

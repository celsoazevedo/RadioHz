package com.celsoazevedo.radiohz.playback.cast

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import com.celsoazevedo.radiohz.data.model.ConvertedFormat
import com.celsoazevedo.radiohz.playback.recording.AdtsHeader
import com.celsoazevedo.radiohz.playback.recording.ConvertingWriter
import com.celsoazevedo.radiohz.playback.recording.FrameWriter
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Converts the station's frames to AAC in ADTS, on a thread of its own, and puts them in [stream]:
 * through the recorder's conversion ([ConvertingWriter]), one from [writerFor] for as long as it
 * works, so that a new format or connection of the station goes on in the same stream. One that
 * fails is dropped and another made at the next frame; after [MAX_FAILURES] with no sound in
 * between, as for a format the phone cannot decode, [onFailed] is called on this thread.
 */
@OptIn(UnstableApi::class)
internal class RelayConverter(
    private val stream: RelayStream,
    private val writerFor: (Format) -> FrameWriter,
    private val onFailed: () -> Unit,
) {
    private class Frame(val bytes: ByteArray, val format: Format)

    private val frames = ConcurrentLinkedQueue<Frame>()
    private val queuedBytes = AtomicLong()
    private val closed = CountDownLatch(1)

    // The converter's thread only.
    private var writer: FrameWriter? = null
    private var failures = 0
    private val converted = ByteArrayOutputStream()

    init {
        relayThread("convert") {
            try {
                // Woken for every frame, it would run 40 times a second and more.
                while (!closed.await(CONVERT_EVERY_MS, TimeUnit.MILLISECONDS)) convertQueued()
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
            writer.write(frame.bytes, converted)
        } catch (e: Exception) {
            // A codec that failed or stalled, or a frame it refused.
            CastLog.add("relay: conversion failed: ${e.javaClass.simpleName}")
            writer?.release()
            writer = null
            if (++failures == MAX_FAILURES) onFailed()
            return
        }
        if (converted.size() == 0) return
        failures = 0
        val bytes = converted.toByteArray()
        stream.add(bytes, adtsDurationUs(bytes))
    }
}

/** The recorder's conversion of [format] to AAC, by the phone's encoder [encoder]. */
@OptIn(UnstableApi::class)
internal fun relayWriter(format: Format, encoder: String): FrameWriter =
    ConvertingWriter(
        format,
        ConvertedFormat.Aac,
        encoder,
        relayBitrateKbps(format.sampleRate, format.channelCount),
    )

/**
 * The bitrate of the relay's AAC for a station of [sampleRate] and [channels], in kbit/s:
 * [BITRATE_KBPS], or for a low rate or one channel the most AAC allows if that is less, 6 bits a
 * sample of each channel (ISO/IEC 14496-3: 6,144 bits a frame of 1,024 samples).
 */
internal fun relayBitrateKbps(sampleRate: Int, channels: Int): Int =
    if (sampleRate <= 0 || channels <= 0) BITRATE_KBPS
    else minOf(BITRATE_KBPS, 6 * sampleRate * minOf(channels, 2) / 1000)

/** How long the sound in [bytes], whole ADTS frames, lasts. */
private fun adtsDurationUs(bytes: ByteArray): Long {
    var us = 0L
    var at = 0
    while (at < bytes.size) {
        val header = AdtsHeader { bytes[at + it].toInt() and 0xFF }
        us += AAC_FRAME_SAMPLES * 1_000_000L / checkNotNull(header.sampleRate)
        at += header.frameLength
    }
    return us
}

private const val AAC_FRAME_SAMPLES = 1024

/**
 * The highest bitrate the app records AAC at: the station was compressed once already, and a second
 * compression at this rate cannot be told from it by ear, while Wi-Fi carries many times as much.
 */
private const val BITRATE_KBPS = 192

/** How often what the player has read is converted: well under the cushion the device has. */
private const val CONVERT_EVERY_MS = 250L

/** The most queued, as for the recorder (`QUEUE_BYTES`): minutes of audio at radio bitrates. */
internal const val MAX_QUEUED_BYTES = 4L * 1024 * 1024

internal const val MAX_FAILURES = 3

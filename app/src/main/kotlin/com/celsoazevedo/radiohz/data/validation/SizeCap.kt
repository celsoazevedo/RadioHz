package com.celsoazevedo.radiohz.data.validation

import java.io.IOException
import kotlin.math.min
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.Source
import okio.buffer

/** Thrown when untrusted input is longer than its cap. */
class TooLargeException(maxBytes: Long) : IOException("Longer than $maxBytes bytes")

/**
 * Reads at most [maxBytes] from this source, and fails with [TooLargeException] as soon as there is
 * more, while reading, so an endless or oversized input never fills memory. A missing or false
 * Content-Length makes no difference. Use it for every untrusted response body and imported file,
 * for example `response.body.source().capped(MAX_RESPONSE_BYTES).readByteArray()`, or
 * `.inputStream()` for a streaming parser.
 */
fun Source.capped(maxBytes: Long): BufferedSource =
    object : ForwardingSource(this) {
            private var total = 0L

            override fun read(sink: Buffer, byteCount: Long): Long {
                // Asks for one byte more than the cap allows, to tell "exactly at the cap" from
                // "over it".
                val read = super.read(sink, min(byteCount, maxBytes - total + 1))
                if (read > 0) total += read
                if (total > maxBytes) throw TooLargeException(maxBytes)
                return read
            }
        }
        .buffer()

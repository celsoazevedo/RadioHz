package com.celsoazevedo.radiohz.playback.cast

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** The largest message read or written: what Cast devices themselves allow, 64 KB. */
internal const val MAX_CAST_MESSAGE_BYTES = 64 * 1024

/**
 * One message of the Cast protocol, version 2, from [source] to [destination] in [namespace]: JSON
 * [text], or [binary], which only device authentication uses. On the wire it is a protobuf
 * `CastMessage` after its length, 4 bytes, big-endian. Seven fields in all, so it is written and
 * read here rather than with a protobuf library:
 *
 * 1 protocol_version (varint), 2 source_id, 3 destination_id, 4 namespace (strings), 5 payload_type
 * (varint, 0 for text, 1 for binary), 6 payload_utf8 (string), 7 payload_binary (bytes). Fields it
 * does not know are skipped.
 */
internal class CastMessage(
    val source: String,
    val destination: String,
    val namespace: String,
    val text: String,
    val binary: ByteArray? = null,
) {
    fun encoded(): ByteArray {
        val out = ByteArrayOutputStream()
        out.protoNumber(1, 0)
        out.protoBytes(2, source.encodeToByteArray())
        out.protoBytes(3, destination.encodeToByteArray())
        out.protoBytes(4, namespace.encodeToByteArray())
        out.protoNumber(5, if (binary == null) 0 else 1)
        if (binary == null) out.protoBytes(6, text.encodeToByteArray())
        else out.protoBytes(7, binary)
        return out.toByteArray()
    }

    companion object {
        /** Throws [IOException] for bytes that are not a message. */
        fun decode(bytes: ByteArray): CastMessage {
            val texts = arrayOfNulls<String>(FIELDS)
            var binary: ByteArray? = null
            readProto(bytes) { field, _, value ->
                when {
                    value == null -> Unit
                    field in 2..6 -> texts[field] = value.decodeToString()
                    field == 7 -> binary = value
                }
            }
            return CastMessage(
                texts[2].orEmpty(),
                texts[3].orEmpty(),
                texts[4].orEmpty(),
                texts[6].orEmpty(),
                binary,
            )
        }

        private const val FIELDS = 7
    }
}

private const val VARINT = 0
private const val FIXED_64 = 1
private const val BYTES = 2
private const val FIXED_32 = 5

/**
 * Reads the fields of a protobuf message in order: [onField] is given each one's number, and its
 * value as a number or as bytes, the other being 0 or null. No field is longer than what is left of
 * [bytes], whatever it says. Throws [IOException] for bytes that are not such a message.
 */
internal fun readProto(
    bytes: ByteArray,
    onField: (field: Int, number: Long, value: ByteArray?) -> Unit,
) {
    val reader = Reader(bytes)
    while (reader.more()) {
        val key = reader.varint()
        val field = (key ushr 3).toInt()
        when ((key and 7).toInt()) {
            VARINT -> onField(field, reader.varint(), null)
            FIXED_64 -> reader.skip(8)
            FIXED_32 -> reader.skip(4)
            BYTES -> onField(field, 0, reader.bytes())
            else -> throw IOException("Not a Cast message")
        }
    }
}

private class Reader(private val bytes: ByteArray) {
    private var at = 0

    fun more() = at < bytes.size

    fun varint(): Long {
        var value = 0L
        var shift = 0
        while (shift < 64) {
            if (at >= bytes.size) throw IOException("Cast message cut short")
            val next = bytes[at++].toInt()
            value = value or ((next and 0x7F).toLong() shl shift)
            if (next and 0x80 == 0) return value
            shift += 7
        }
        throw IOException("Not a Cast message")
    }

    fun bytes(): ByteArray {
        val length = varint()
        if (length < 0 || length > bytes.size - at) throw IOException("Cast message cut short")
        return bytes.copyOfRange(at, at + length.toInt()).also { at += length.toInt() }
    }

    fun skip(count: Int) {
        if (count > bytes.size - at) throw IOException("Cast message cut short")
        at += count
    }
}

private fun ByteArrayOutputStream.varint(value: Int) {
    var left = value
    while (left > 0x7F) {
        write(left and 0x7F or 0x80)
        left = left ushr 7
    }
    write(left)
}

internal fun ByteArrayOutputStream.protoNumber(field: Int, value: Int) {
    varint(field shl 3 or VARINT)
    varint(value)
}

internal fun ByteArrayOutputStream.protoBytes(field: Int, value: ByteArray) {
    varint(field shl 3 or BYTES)
    varint(value.size)
    write(value)
}

/** Writes [message] with its length before it, in one write. */
internal fun OutputStream.writeCastMessage(message: CastMessage) {
    val bytes = message.encoded()
    if (bytes.size > MAX_CAST_MESSAGE_BYTES) throw IOException("Cast message too long")
    val framed = ByteArray(4 + bytes.size)
    for (i in 0..3) framed[i] = (bytes.size ushr (24 - 8 * i)).toByte()
    bytes.copyInto(framed, 4)
    write(framed)
    flush()
}

/** Reads the next message, blocking. Throws [IOException] when the connection ends. */
internal fun InputStream.readCastMessage(): CastMessage {
    val data = DataInputStream(this)
    val length = data.readInt()
    if (length !in 0..MAX_CAST_MESSAGE_BYTES) throw IOException("Cast message of $length bytes")
    val bytes = ByteArray(length)
    try {
        data.readFully(bytes)
    } catch (e: EOFException) {
        throw IOException("Cast message cut short", e)
    }
    return CastMessage.decode(bytes)
}

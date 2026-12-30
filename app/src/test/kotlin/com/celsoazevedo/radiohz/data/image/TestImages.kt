package com.celsoazevedo.radiohz.data.image

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.Deflater

/**
 * Test images, made in code so that no real logo is in the repository. Each is filled with one
 * colour (ARGB), so a test can tell which frame was decoded, but for [logo], which has a mark. The
 * formats Android cannot write (GIF, BMP, ICO, animated WebP) are written byte by byte from their
 * specifications.
 *
 * The emulator tests keep a copy of this file (app/src/androidTest/.../data/image/TestImages.kt),
 * since the two test source sets share no code; change both together.
 */
object TestImages {
    const val RED = 0xFFFF0000.toInt()
    const val BLUE = 0xFF0000FF.toInt()

    fun png(width: Int, height: Int, colour: Int = RED): ByteArray =
        compress(width, height, colour, Bitmap.CompressFormat.PNG, 100)

    fun jpeg(width: Int, height: Int, colour: Int = RED): ByteArray =
        compress(width, height, colour, Bitmap.CompressFormat.JPEG, 90)

    /** Lossless: below API 30, quality 100 with the old constant means lossless. */
    @Suppress("DEPRECATION")
    fun webp(width: Int, height: Int, colour: Int = RED): ByteArray =
        compress(
            width,
            height,
            colour,
            if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSLESS
            else Bitmap.CompressFormat.WEBP,
            100,
        )

    /**
     * A logo as stations have them, [width] by [height] pixels: a [mark] across its middle, from a
     * twentieth of the width in from each side and half as high as the picture, on [background],
     * which may be transparent.
     */
    fun logo(
        width: Int,
        height: Int,
        background: Int,
        mark: Int,
        format: Bitmap.CompressFormat = Bitmap.CompressFormat.PNG,
        quality: Int = 100,
    ): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(background)
        val place = Rect(width / 20, height / 4, width - width / 20, height - height / 4)
        Canvas(bitmap).drawRect(place, Paint().apply { color = mark })
        return ByteArrayOutputStream().also { bitmap.compress(format, quality, it) }.toByteArray()
    }

    /** A GIF of one frame per colour in [frames], each shown for a tenth of a second. */
    fun gif(width: Int, height: Int, vararg frames: Int = intArrayOf(RED)): ByteArray =
        gif(width, height, width, height, frames)

    /**
     * A GIF whose header claims a [screenWidth] by [screenHeight] picture while its one frame is
     * [width] by [height]: a tiny file that claims enormous dimensions.
     */
    fun gifClaiming(screenWidth: Int, screenHeight: Int): ByteArray =
        gif(screenWidth, screenHeight, 1, 1, intArrayOf(RED))

    /** A 24-bit uncompressed BMP. */
    fun bmp(width: Int, height: Int, colour: Int = RED): ByteArray {
        val row = (width * 3 + 3) / 4 * 4
        return le(14 + 40 + row * height) {
            put('B'.code.toByte()).put('M'.code.toByte()).putInt(14 + 40 + row * height)
            putInt(0).putInt(14 + 40)
            putInt(40).putInt(width).putInt(height).putShort(1).putShort(24)
            putInt(0).putInt(row * height).putInt(2835).putInt(2835).putInt(0).putInt(0)
            repeat(height) {
                repeat(width) { put(blue(colour)).put(green(colour)).put(red(colour)) }
                repeat(row - width * 3) { put(0) }
            }
        }
    }

    /** An ICO holding one PNG, as most favicons made since 2007 do. */
    fun icoWithPng(size: Int, colour: Int = RED): ByteArray = ico(size, png(size, size, colour))

    /** An ICO holding one 32-bit bitmap with its transparency mask, the classic favicon. */
    fun icoWithBmp(size: Int, colour: Int = RED): ByteArray {
        val mask = (size + 31) / 32 * 4
        val dib =
            le(40 + size * size * 4 + mask * size) {
                putInt(40).putInt(size).putInt(size * 2).putShort(1).putShort(32)
                putInt(0).putInt(size * size * 4 + mask * size).putInt(0).putInt(0)
                putInt(0).putInt(0)
                repeat(size * size) {
                    put(blue(colour)).put(green(colour)).put(red(colour)).put(alpha(colour))
                }
                repeat(mask * size) { put(0) }
            }
        return ico(size, dib)
    }

    /** An animated WebP, one lossless frame per colour in [frames]. */
    fun animatedWebp(width: Int, height: Int, vararg frames: Int): ByteArray {
        val chunks = ByteArrayOutputStream()
        chunks.write(
            chunk("VP8X") {
                put(0x12) // Animation and alpha.
                put(0).put(0).put(0)
                put24(width - 1)
                put24(height - 1)
            },
        )
        chunks.write(chunk("ANIM") { putInt(0).putShort(0) })
        for (colour in frames) {
            val vp8l = vp8lChunk(webp(width, height, colour))
            chunks.write(
                chunk("ANMF", extra = vp8l) {
                    put24(0)
                    put24(0)
                    put24(width - 1)
                    put24(height - 1)
                    put24(100)
                    put(0)
                },
            )
        }
        val body = chunks.toByteArray()
        return le(12 + body.size) {
            put("RIFF".toByteArray()).putInt(4 + body.size).put("WEBP".toByteArray()).put(body)
        }
    }

    /**
     * The start of a PNG whose header claims [width] by [height] pixels, with no picture after it:
     * a few dozen bytes that ask for gigabytes once decoded.
     */
    fun pngClaiming(width: Int, height: Int): ByteArray {
        val header =
            ByteBuffer.allocate(13).putInt(width).putInt(height).put(8).put(6).put(0).put(0).put(0)
        // Android's PNG decoder reads up to the first picture chunk before it reports the size.
        val deflater =
            Deflater().apply {
                setInput(ByteArray(64))
                finish()
            }
        val picture = ByteArray(64).let { it.copyOf(deflater.deflate(it)) }
        deflater.end()
        return PNG_SIGNATURE +
            pngChunk("IHDR", header.array()) +
            pngChunk("IDAT", picture) +
            pngChunk("IEND", ByteArray(0))
    }

    /**
     * Whether [bytes] are a lossy WebP: a RIFF WebP whose picture is a "VP8 " chunk, not "VP8L".
     */
    fun isLossyWebp(bytes: ByteArray): Boolean {
        val chunks = riffChunks(bytes)
        return String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP" &&
            "VP8 " in chunks &&
            "VP8L" !in chunks
    }

    val SVG =
        """<svg xmlns="http://www.w3.org/2000/svg" width="64" height="64"><rect width="64" height="64" fill="red"/></svg>"""
            .toByteArray()

    val HTML = "<!DOCTYPE html><html><body><h1>Not found</h1></body></html>".toByteArray()

    private val PNG_SIGNATURE = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)

    private fun compress(
        width: Int,
        height: Int,
        colour: Int,
        format: Bitmap.CompressFormat,
        quality: Int,
    ): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(colour)
        return ByteArrayOutputStream().also { bitmap.compress(format, quality, it) }.toByteArray()
    }

    /** The VP8L chunk of a lossless WebP. */
    private fun vp8lChunk(webp: ByteArray): ByteArray = riffChunks(webp).getValue("VP8L")

    /** A RIFF file's top-level chunks by type, each whole: type, size, data and padding. */
    private fun riffChunks(riff: ByteArray): Map<String, ByteArray> {
        val buffer = ByteBuffer.wrap(riff).order(ByteOrder.LITTLE_ENDIAN)
        val chunks = mutableMapOf<String, ByteArray>()
        var at = 12
        while (at + 8 <= riff.size) {
            val size = buffer.getInt(at + 4)
            val end = minOf(riff.size, at + 8 + size + size % 2)
            chunks[String(riff, at, 4, Charsets.US_ASCII)] = riff.copyOfRange(at, end)
            at = end
        }
        return chunks
    }

    private fun ico(size: Int, image: ByteArray): ByteArray =
        le(6 + 16 + image.size) {
            putShort(0).putShort(1).putShort(1)
            put(if (size >= 256) 0 else size.toByte()).put(if (size >= 256) 0 else size.toByte())
            put(0).put(0).putShort(1).putShort(32).putInt(image.size).putInt(6 + 16)
            put(image)
        }

    /**
     * GIF89a with a 128-colour table, so that LZW codes are 8 bits wide: each pixel is one byte,
     * and a clear code every 100 pixels stops the code table from growing to 9 bits.
     */
    private fun gif(
        screenWidth: Int,
        screenHeight: Int,
        width: Int,
        height: Int,
        frames: IntArray,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("GIF89a".toByteArray())
        out.write(le(7) { putShort(screenWidth.toShort()).putShort(screenHeight.toShort()) })
        // Global colour table of 2^(6+1) entries; background colour 0; no aspect ratio.
        out.write(0xF6)
        out.write(0)
        out.write(0)
        val palette = ByteArray(128 * 3)
        frames.forEachIndexed { index, colour ->
            palette[index * 3] = red(colour)
            palette[index * 3 + 1] = green(colour)
            palette[index * 3 + 2] = blue(colour)
        }
        out.write(palette)
        if (frames.size > 1) {
            out.write(byteArrayOf(0x21, -1, 11) + "NETSCAPE2.0".toByteArray())
            out.write(byteArrayOf(3, 1, 0, 0, 0))
        }
        frames.indices.forEach { index ->
            // Graphic control: a tenth of a second per frame.
            out.write(byteArrayOf(0x21, -7, 4, 0, 10, 0, 0, 0))
            out.write(0x2C)
            out.write(le(8) { putInt(0).putShort(width.toShort()).putShort(height.toShort()) })
            out.write(0)
            out.write(7)
            val codes = ByteArrayOutputStream()
            repeat(width * height) { pixel ->
                if (pixel % 100 == 0) codes.write(128)
                codes.write(index)
            }
            codes.write(129)
            codes.toByteArray().toList().chunked(255).forEach { block ->
                out.write(block.size)
                out.write(block.toByteArray())
            }
            out.write(0)
        }
        out.write(0x3B)
        return out.toByteArray()
    }

    private fun pngChunk(type: String, data: ByteArray): ByteArray {
        val typed = type.toByteArray() + data
        val crc = CRC32().apply { update(typed) }.value.toInt()
        return ByteBuffer.allocate(4 + typed.size + 4)
            .putInt(data.size)
            .put(typed)
            .putInt(crc)
            .array()
    }

    /** A RIFF chunk: its type, its little-endian size, its data and a pad byte to an even size. */
    private fun chunk(
        type: String,
        extra: ByteArray = ByteArray(0),
        fill: ByteBuffer.() -> Unit,
    ): ByteArray {
        val head = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN).apply(fill)
        val data = head.array().copyOf(head.position()) + extra
        val padded = if (data.size % 2 == 1) data + 0 else data
        return le(8) { put(type.toByteArray()).putInt(data.size) } + padded
    }

    private fun le(size: Int, fill: ByteBuffer.() -> Unit): ByteArray =
        ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply(fill).let {
            it.array().copyOf(it.position())
        }

    private fun ByteBuffer.put24(value: Int) =
        put(value.toByte()).put((value shr 8).toByte()).put((value shr 16).toByte())

    private fun alpha(colour: Int) = (colour ushr 24).toByte()

    private fun red(colour: Int) = (colour shr 16).toByte()

    private fun green(colour: Int) = (colour shr 8).toByte()

    private fun blue(colour: Int) = colour.toByte()
}

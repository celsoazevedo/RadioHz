package com.celsoazevedo.radiohz.data.image

import android.content.Context
import android.graphics.BitmapFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.withinProcessorTime
import com.celsoazevedo.radiohz.testing.backgroundWorkScope
import com.celsoazevedo.radiohz.testing.stopAndJoin
import com.celsoazevedo.radiohz.testing.testHttpClientFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockResponseBody
import mockwebserver3.MockWebServer
import okio.BufferedSink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/**
 * Logos made to hurt (docs/data.md, logos; caps and time-outs): headers that claim enormous
 * pictures in every accepted format, pictures that inflate far beyond their file, truncated files,
 * an endless body and a redirect loop. Each fails or gives a small logo, quickly, and never in
 * another way.
 */
@RunWith(AndroidJUnit4::class)
class HostileLogosTest {
    @get:Rule val temporary = TemporaryFolder()

    // Headers that claim more than 4096 by 4096 pixels are refused before decoding.

    @Test
    fun aWebpWhoseCanvasClaimsAnEnormousPictureIsRefused() {
        assertThrows(LogoRefusedException::class.java) {
            shrinkLogo(webpClaiming(10_000, 10_000))
        }
        assertThrows(LogoRefusedException::class.java) { shrinkLogo(webpClaiming(4097, 4096)) }
    }

    @Test
    fun aJpegWhoseFrameClaimsAnEnormousPictureIsRefused() {
        assertThrows(LogoRefusedException::class.java) {
            shrinkLogo(jpegClaiming(20_000, 20_000))
        }
    }

    @Test
    fun aBmpWhoseHeaderClaimsAnEnormousPictureIsRefused() {
        assertThrows(LogoRefusedException::class.java) { shrinkLogo(bmpClaiming(50_000, 50_000)) }
    }

    @Test
    fun anIcoHoldingAPngThatClaimsAnEnormousPictureIsRefused() {
        assertThrows(LogoRefusedException::class.java) {
            shrinkLogo(ico(listOf(TestImages.pngClaiming(100_000, 100_000))))
        }
    }

    // At the limit, or with more data than the header claims, the cost stays bounded.

    /** A GIF on Android 16 builds the whole frame first: 64 MB at the limit, as documented. */
    @Test
    fun aGifClaimingExactly4096By4096PixelsIsKeptSmallOrFails() {
        assertSmallOrFails(TestImages.gifClaiming(4096, 4096))
    }

    @Test
    fun aWebpClaimingExactly4096By4096PixelsIsKeptSmallOrFails() {
        assertSmallOrFails(webpClaiming(4096, 4096))
    }

    /** A PNG of a few kilobytes that inflates to the whole 4096 by 4096 picture it claims. */
    @Test
    fun aPngThatInflatesToTheLargestPictureAllowedIsKeptAtTheLargestSide() {
        val png = pngInflatingTo(4096, 4096, extra = 0)

        assertTrue("${png.size} bytes", png.size < MAX_LOGO_BYTES)
        val webp = timed { shrinkLogo(png) }
        val bitmap = BitmapFactory.decodeByteArray(webp, 0, webp.size)
        assertEquals(MAX_LOGO_SIDE, bitmap.width)
        assertEquals(MAX_LOGO_SIDE, bitmap.height)
    }

    /** A PNG that claims one pixel and inflates to 256 MB: the decoder reads only what it needs. */
    @Test
    fun aSmallPngWhosePictureInflatesFarBeyondItIsCheap() {
        val png = pngInflatingTo(1, 1, extra = 256L * 1024 * 1024)

        assertTrue("${png.size} bytes", png.size < MAX_LOGO_BYTES)
        timed { assertSmallOrFails(png) }
    }

    /** Thousands of entries: the decoder looks at each header, which costs little. */
    @Test
    fun anIcoWithThousandsOfEntriesIsCheap() {
        timed { assertSmallOrFails(ico(List(4000) { TestImages.png(16, 16) })) }
    }

    // Truncated files fail.

    @Test
    fun truncatedGifWebpBmpAndIcoFail() {
        val whole =
            mapOf(
                "GIF" to TestImages.gif(200, 200),
                "WebP" to TestImages.webp(200, 200),
                "BMP" to TestImages.bmp(200, 200),
                "ICO" to TestImages.icoWithBmp(64),
            )
        for ((format, bytes) in whole) {
            for (cut in listOf(bytes.size / 2, 30)) {
                val failure = runCatching { shrinkLogo(bytes.copyOf(cut)) }.exceptionOrNull()
                assertTrue("$format cut at $cut: $failure", failure is IOException)
            }
        }
    }

    // The download.

    @Test
    fun anEndlessBodyFailsAtTheCapWhileItIsRead() = runTest {
        withStore { server, store, dao ->
            val ended = CountDownLatch(1)
            server.enqueue(MockResponse.Builder().body(EndlessBody(ended)).build())
            val address = server.url("/endless.png").toString()

            assertNull(store.logo(address))

            assertTrue(ended.await(10, TimeUnit.SECONDS))
            assertEquals(0L, dao.get(address)?.bytes)
            assertTrue(dao.get(address)?.failedAt != null)
        }
    }

    @Test
    fun aRedirectLoopFails() = runTest {
        withStore { server, store, dao ->
            val loop = server.url("/loop.png").toString()
            repeat(40) {
                server.enqueue(MockResponse.Builder().code(302).setHeader("Location", loop).build())
            }

            assertNull(store.logo(loop))

            assertTrue("${server.requestCount} requests", server.requestCount <= 21)
            assertTrue(dao.get(loop)?.failedAt != null)
        }
    }

    // Helpers.

    private suspend fun withStore(test: suspend (MockWebServer, FileLogoStore, LogoDao) -> Unit) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, RadioHzDatabase::class.java).build()
        val server = MockWebServer().apply { start() }
        val scope = backgroundWorkScope()
        val time = Instant.parse("2026-12-06T10:00:00Z")
        val store =
            FileLogoStore(
                context,
                database.logoDao(),
                testHttpClientFactory().logoClient(),
                folder = { File(temporary.root, "logos") },
                isOnline = { true },
                scope = scope,
                now = { time },
            )
        try {
            test(server, store, database.logoDao())
        } finally {
            scope.stopAndJoin()
            server.close()
            database.close()
        }
    }

    /** Either a logo of at most [MAX_LOGO_SIDE] pixels a side, or a failure the store records. */
    private fun assertSmallOrFails(download: ByteArray) {
        val webp =
            try {
                shrinkLogo(download)
            } catch (_: IOException) {
                return
            }
        val bitmap = BitmapFactory.decodeByteArray(webp, 0, webp.size)
        assertTrue(
            "${bitmap.width} by ${bitmap.height}",
            maxOf(bitmap.width, bitmap.height) <= MAX_LOGO_SIDE,
        )
    }

    /**
     * Runs [block], failing it at 10 seconds of processor time, as a decoder that loops or does far
     * more work than the picture needs would. The work is all inside the platform's decoder,
     * reading an array already in memory, so there is nothing outside it to count. The bound is
     * loose: a decode here takes well under a second.
     */
    private fun <T> timed(block: () -> T): T = withinProcessorTime(10.0, block)

    /**
     * An animated WebP whose canvas claims [width] by [height] and whose one frame is a lossless
     * picture of one pixel: Android reports the canvas as the picture's size.
     */
    private fun webpClaiming(width: Int, height: Int): ByteArray {
        val vp8l = riffChunk(TestImages.webp(1, 1), "VP8L")
        val vp8x =
            le(18) {
                put("VP8X".toByteArray()).putInt(10)
                put(0x02).put(0).put(0).put(0) // Animation.
                put24(width - 1)
                put24(height - 1)
            }
        val anim = le(14) { put("ANIM".toByteArray()).putInt(6).putInt(0).putShort(0) }
        val frame =
            le(24) {
                put("ANMF".toByteArray()).putInt(16 + vp8l.size)
                put24(0)
                put24(0)
                put24(0)
                put24(0)
                put24(100)
                put(0)
            } + vp8l
        val body = vp8x + anim + frame
        return le(12) {
            put("RIFF".toByteArray()).putInt(4 + body.size).put("WEBP".toByteArray())
        } + body
    }

    /** A JPEG of 8 by 8 pixels whose frame header (SOF) is changed to claim [width] by [height]. */
    private fun jpegClaiming(width: Int, height: Int): ByteArray {
        val jpeg = TestImages.jpeg(8, 8)
        val sof =
            (0 until jpeg.size - 1).first {
                jpeg[it] == 0xFF.toByte() && jpeg[it + 1] == 0xC0.toByte()
            }
        ByteBuffer.wrap(jpeg, sof + 5, 4).putShort(height.toShort()).putShort(width.toShort())
        return jpeg
    }

    /** The headers of a 24-bit BMP that claims [width] by [height] pixels, and no pixels. */
    private fun bmpClaiming(width: Int, height: Int): ByteArray =
        le(54) {
            put('B'.code.toByte()).put('M'.code.toByte()).putInt(54).putInt(0).putInt(54)
            putInt(40).putInt(width).putInt(height).putShort(1).putShort(24)
            putInt(0).putInt(0).putInt(2835).putInt(2835).putInt(0).putInt(0)
        }

    /** An ICO holding [images], each in its own entry. */
    private fun ico(images: List<ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(le(6) { putShort(0).putShort(1).putShort(images.size.toShort()) })
        var offset = 6 + 16 * images.size
        for (image in images) {
            out.write(
                le(16) {
                    put(0).put(0).put(0).put(0).putShort(1).putShort(32)
                    putInt(image.size).putInt(offset)
                },
            )
            offset += image.size
        }
        images.forEach(out::write)
        return out.toByteArray()
    }

    /**
     * A PNG of [width] by [height] transparent pixels whose picture data inflates to every row it
     * needs, then [extra] bytes more; zeros compress about a thousand to one.
     */
    private fun pngInflatingTo(width: Int, height: Int, extra: Long): ByteArray {
        val header =
            ByteBuffer.allocate(13).putInt(width).putInt(height).put(8).put(6).put(0).put(0).put(0)
        val compressed = ByteArrayOutputStream()
        DeflaterOutputStream(compressed, Deflater(Deflater.BEST_COMPRESSION)).use { out ->
            val zeros = ByteArray(1024 * 1024)
            var left = height.toLong() * (1 + width.toLong() * 4) + extra
            while (left > 0) {
                val n = minOf(left, zeros.size.toLong()).toInt()
                out.write(zeros, 0, n)
                left -= n
            }
        }
        return byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10) +
            pngChunk("IHDR", header.array()) +
            pngChunk("IDAT", compressed.toByteArray()) +
            pngChunk("IEND", ByteArray(0))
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

    /** The chunk of [type] in a RIFF file, whole: type, size, data and padding. */
    private fun riffChunk(riff: ByteArray, type: String): ByteArray {
        val buffer = ByteBuffer.wrap(riff).order(ByteOrder.LITTLE_ENDIAN)
        var at = 12
        while (at + 8 <= riff.size) {
            val size = buffer.getInt(at + 4)
            val end = minOf(riff.size, at + 8 + size + size % 2)
            if (String(riff, at, 4, Charsets.US_ASCII) == type) return riff.copyOfRange(at, end)
            at = end
        }
        error("No $type chunk")
    }

    private fun le(size: Int, fill: ByteBuffer.() -> Unit): ByteArray =
        ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply(fill).let {
            it.array().copyOf(it.position())
        }

    private fun ByteBuffer.put24(value: Int) =
        put(value.toByte()).put((value shr 8).toByte()).put((value shr 16).toByte())

    /** A PNG's start, then zeros for as long as the client reads; then counts [ended] down. */
    private class EndlessBody(private val ended: CountDownLatch) : MockResponseBody {
        override val contentLength = -1L

        override fun writeTo(sink: BufferedSink) {
            val zeros = ByteArray(64 * 1024)
            try {
                sink.write(TestImages.png(8, 8))
                while (true) {
                    sink.write(zeros)
                    sink.flush()
                }
            } catch (_: IOException) {
                ended.countDown()
            }
        }
    }
}

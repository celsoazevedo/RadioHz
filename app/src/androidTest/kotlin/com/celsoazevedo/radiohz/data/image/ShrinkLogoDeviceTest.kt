package com.celsoazevedo.radiohz.data.image

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Build
import android.os.Debug
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.image.TestImages.BLUE
import com.celsoazevedo.radiohz.data.image.TestImages.RED
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Checking and shrinking logos on a real Android 10 or 16 (docs/data.md, logos): which formats the
 * platform decodes, that it writes lossy WebP, and what the largest allowed logo costs in memory.
 * Robolectric runs one build of Android's image code for every API level, so only a device proves
 * these per version.
 */
@RunWith(AndroidJUnit4::class)
class ShrinkLogoDeviceTest {
    @Test
    fun pngJpegWebpGifBmpAndIcoAreKeptAsLossyWebp() {
        val formats =
            mapOf(
                "PNG" to TestImages.png(40, 30),
                "JPEG" to TestImages.jpeg(40, 30),
                "WebP" to TestImages.webp(40, 30),
                "GIF" to TestImages.gif(40, 30),
                "BMP" to TestImages.bmp(40, 30),
                "ICO with a PNG" to TestImages.icoWithPng(32),
                "ICO with a bitmap" to TestImages.icoWithBmp(32),
            )
        for ((format, download) in formats) {
            val stored = shrinkLogo(download)

            assertTrue("$format is stored as lossy WebP", TestImages.isLossyWebp(stored))
            val bitmap = decode(stored)
            assertEquals(format, if (format.startsWith("ICO")) 32 else 40, bitmap.width)
            assertTrue("$format keeps its colour", isRed(bitmap.getPixel(1, 1)))
            Log.i(TAG, "API ${Build.VERSION.SDK_INT}: $format decodes, ${stored.size} bytes")
        }
    }

    @Test
    fun animatedGifAndWebpGiveTheirFirstFrame() {
        for (animated in
            listOf(TestImages.gif(40, 30, RED, BLUE), TestImages.animatedWebp(40, 30, RED, BLUE))) {
            assertTrue(isRed(decode(shrinkLogo(animated)).getPixel(1, 1)))
        }
    }

    @Test
    fun theLongerSideIsScaledToTheLargestSideKept() {
        val bitmap = decode(shrinkLogo(TestImages.png(2048, 1200)))

        assertEquals(MAX_LOGO_SIDE, bitmap.width)
        assertEquals(750, bitmap.height)
    }

    @Test
    fun aHeaderClaimingMoreThan4096By4096PixelsIsRefusedBeforeDecoding() {
        assertThrows(LogoRefusedException::class.java) {
            shrinkLogo(TestImages.pngClaiming(100_000, 100_000))
        }
        assertThrows(LogoRefusedException::class.java) {
            shrinkLogo(TestImages.gifClaiming(65_535, 65_535))
        }
        assertThrows(LogoRefusedException::class.java) {
            shrinkLogo(TestImages.pngClaiming(4097, 4096))
        }
        val atLimit =
            assertThrows(IOException::class.java) {
                shrinkLogo(TestImages.pngClaiming(4096, 4096))
            }
        assertFalse(atLimit is LogoRefusedException)
    }

    @Test
    fun svgHtmlAndTruncatedImagesFail() {
        assertThrows(LogoRefusedException::class.java) { shrinkLogo(TestImages.SVG) }
        assertThrows(LogoRefusedException::class.java) { shrinkLogo(TestImages.HTML) }
        for (whole in listOf(TestImages.png(200, 200), TestImages.jpeg(200, 200))) {
            assertThrows(IOException::class.java) { shrinkLogo(whole.copyOf(whole.size / 2)) }
        }
    }

    /**
     * The native memory the largest allowed logos take while shrunk, sampled every 0.1 ms, and
     * logged. A whole 4096 by 4096 picture is 64 MB, so the bound of 32 MB fails a decoder that
     * keeps it, and leaves room for the logo kept, 6.25 MB at 1280 px, and its encoding. The most
     * measured with a logo kept at 1024 px, 4 MB, on an Android 16 emulator: PNG +6.2 MB, JPEG +6.0
     * MB, WebP +12.4 MB, and GIF +20.1 MB, which builds its whole 2048 by 2048 frame (16 MB) as
     * docs/data.md says; on an Android 10 emulator: PNG +9.0 MB, JPEG +9.4 MB, WebP +14.3 MB, and
     * GIF +9.2 MB.
     */
    @Test
    fun theLargestAllowedLogoIsDecodedWithoutItsFullSizeInMemory() {
        val largest =
            mapOf(
                "PNG 4096x4096" to compress(4096, Bitmap.CompressFormat.PNG),
                "JPEG 4096x4096" to compress(4096, Bitmap.CompressFormat.JPEG),
                "WebP 4096x4096" to TestImages.webp(4096, 4096),
                "GIF 2048x2048" to TestImages.gif(2048, 2048),
            )
        for ((name, download) in largest) {
            System.gc()
            val before = Debug.getNativeHeapAllocatedSize()
            val peak = AtomicLong(before)
            val running = AtomicBoolean(true)
            val sampler = thread {
                while (running.get()) {
                    peak.accumulateAndGet(Debug.getNativeHeapAllocatedSize(), ::maxOf)
                    Thread.sleep(0, 100_000)
                }
            }
            val stored = shrinkLogo(download)
            running.set(false)
            sampler.join()

            val megabytes = (peak.get() - before) / (1024.0 * 1024)
            Log.i(
                TAG,
                "API ${Build.VERSION.SDK_INT}: $name, ${download.size} bytes, peak +%.1f MB"
                    .format(megabytes),
            )
            assertEquals(MAX_LOGO_SIDE, decode(stored).width)
            assertTrue("$name took $megabytes MB", megabytes < 32)
        }
    }

    private fun compress(side: Int, format: Bitmap.CompressFormat): ByteArray {
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(RED)
        val bytes = ByteArrayOutputStream().also { bitmap.compress(format, 90, it) }.toByteArray()
        bitmap.recycle()
        return bytes
    }

    private fun decode(webp: ByteArray): Bitmap =
        checkNotNull(BitmapFactory.decodeByteArray(webp, 0, webp.size)) { "Not decodable" }

    private fun isRed(pixel: Int) =
        Color.red(pixel) > 200 && Color.green(pixel) < 60 && Color.blue(pixel) < 60

    private companion object {
        const val TAG = "ShrinkLogoDeviceTest"
    }
}

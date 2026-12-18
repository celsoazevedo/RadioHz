package com.celsoazevedo.radiohz.data.image

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Color.BLACK
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.image.TestImages.BLUE
import com.celsoazevedo.radiohz.data.image.TestImages.RED
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Checking and shrinking a download (docs/data.md, logos), on Android 10 and 16. Robolectric runs
 * Android's own image code here; the emulator tests repeat the format checks on real devices.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [29, 36])
class ShrinkLogoTest {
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
        }
    }

    @Test
    fun theWebpIsLossyAtQuality80() {
        val noise = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        val random = Random(1)
        for (x in 0 until 64) for (y in 0 until 64) noise.setPixel(x, y, random.nextInt() or BLACK)
        val png =
            ByteArrayOutputStream().also { noise.compress(Bitmap.CompressFormat.PNG, 100, it) }

        @Suppress("DEPRECATION")
        val lossy =
            if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY
            else Bitmap.CompressFormat.WEBP
        val expected = ByteArrayOutputStream().also { noise.compress(lossy, 80, it) }

        assertArrayEquals(expected.toByteArray(), shrinkLogo(png.toByteArray()))
    }

    @Test
    fun anAnimatedGifGivesItsFirstFrame() {
        val stored = shrinkLogo(TestImages.gif(40, 30, RED, BLUE))

        assertTrue(isRed(decode(stored).getPixel(1, 1)))
    }

    @Test
    fun anAnimatedWebpGivesItsFirstFrame() {
        val stored = shrinkLogo(TestImages.animatedWebp(40, 30, RED, BLUE))

        assertTrue(isRed(decode(stored).getPixel(1, 1)))
    }

    @Test
    fun theLongerSideIsScaledToTheLargestSideKept() {
        assertEquals(1024, MAX_LOGO_SIDE)
        assertSize(1024, 600, shrinkLogo(TestImages.png(2048, 1200)))
        assertSize(600, 1024, shrinkLogo(TestImages.jpeg(1200, 2048)))
        assertSize(1024, 2, shrinkLogo(TestImages.png(4096, 8)))
    }

    @Test
    fun aSmallerLogoIsNotEnlarged() {
        assertSize(100, 50, shrinkLogo(TestImages.png(100, 50)))
        assertSize(1000, 600, shrinkLogo(TestImages.png(1000, 600)))
        assertSize(MAX_LOGO_SIDE, MAX_LOGO_SIDE, shrinkLogo(TestImages.png(1024, 1024)))
    }

    @Test
    fun aHeaderClaimingMoreThan4096By4096PixelsIsRefusedBeforeDecoding() {
        // A few dozen bytes each, claiming far more pixels than the limit.
        assertThrows(LogoRefusedException::class.java) {
            shrinkLogo(TestImages.pngClaiming(100_000, 100_000))
        }
        assertThrows(LogoRefusedException::class.java) {
            shrinkLogo(TestImages.gifClaiming(65_535, 65_535))
        }
        assertThrows(LogoRefusedException::class.java) {
            shrinkLogo(TestImages.pngClaiming(4097, 4096))
        }
        // At the limit the header passes, and decoding then fails on the missing picture.
        val atLimit =
            assertThrows(IOException::class.java) {
                shrinkLogo(TestImages.pngClaiming(4096, 4096))
            }
        assertFalse(atLimit is LogoRefusedException)
    }

    @Test
    fun aLogoOf4096By4096PixelsIsKept() {
        assertSize(MAX_LOGO_SIDE, MAX_LOGO_SIDE, shrinkLogo(TestImages.png(4096, 4096)))
    }

    @Test
    fun svgIsRefused() {
        assertThrows(LogoRefusedException::class.java) { shrinkLogo(TestImages.SVG) }
    }

    @Test
    fun anHtmlPageIsRefused() {
        assertThrows(LogoRefusedException::class.java) { shrinkLogo(TestImages.HTML) }
    }

    @Test
    fun otherFormatsAreRefusedBeforeAnyDecoderSeesThem() {
        val tiff = byteArrayOf(0x49, 0x49, 0x2A, 0) + ByteArray(64)
        val cursor = byteArrayOf(0, 0, 2, 0) + TestImages.icoWithPng(16).copyOfRange(4, 100)
        for (download in listOf(tiff, cursor, ByteArray(0), byteArrayOf(0xFF.toByte()))) {
            assertThrows(LogoRefusedException::class.java) { shrinkLogo(download) }
        }
    }

    @Test
    fun aTruncatedImageFails() {
        for (whole in listOf(TestImages.png(200, 200), TestImages.jpeg(200, 200))) {
            assertThrows(IOException::class.java) { shrinkLogo(whole.copyOf(whole.size / 2)) }
        }
    }

    private fun decode(webp: ByteArray): Bitmap =
        checkNotNull(BitmapFactory.decodeByteArray(webp, 0, webp.size)) { "Not decodable" }

    private fun assertSize(width: Int, height: Int, webp: ByteArray) {
        val bitmap = decode(webp)
        assertEquals("width", width, bitmap.width)
        assertEquals("height", height, bitmap.height)
    }

    /** Red after lossy compression: near, not equal. */
    private fun isRed(pixel: Int) =
        Color.red(pixel) > 200 && Color.green(pixel) < 60 && Color.blue(pixel) < 60
}

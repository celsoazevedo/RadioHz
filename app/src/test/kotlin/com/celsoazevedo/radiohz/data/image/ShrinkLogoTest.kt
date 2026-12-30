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
import kotlin.math.abs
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
            assertEquals(format, if (format.startsWith("ICO")) 32 else 30, bitmap.width)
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
    fun theLongerSideIsScaledToTheLargestSideKeptAndTheLogoMadeSquare() {
        assertEquals(1280, MAX_LOGO_SIDE)
        assertSize(750, 750, shrinkLogo(TestImages.png(2048, 1200)))
        assertSize(750, 750, shrinkLogo(TestImages.jpeg(1200, 2048)))
        assertSize(3, 3, shrinkLogo(TestImages.png(4096, 8)))
    }

    /** Through the whole path a download takes, from a picture that lossy compression blurred. */
    @Test
    fun aWideLogoIsStoredWholeOnItsOwnColour() {
        val jpeg = TestImages.logo(400, 100, NAVY, YELLOW, Bitmap.CompressFormat.JPEG, 60)

        val stored = decode(shrinkLogo(jpeg))

        // The mark, 360 pixels wide, and the few pixels beside it that the compression coloured,
        // between two margins of 6% of the side.
        assertTrue("${stored.width} pixels", stored.width in 405..425)
        assertEquals(stored.width, stored.height)
        val middle = stored.height / 2
        assertTrue("Its own colour", isNear(NAVY, stored.getPixel(2, 2)))
        assertTrue("Its own colour", isNear(NAVY, stored.getPixel(stored.width - 3, middle)))
        assertTrue("The margin", isNear(NAVY, stored.getPixel(stored.width * 3 / 100, middle)))
        for (share in listOf(8, 50, 92)) {
            assertTrue("Whole", isNear(YELLOW, stored.getPixel(stored.width * share / 100, middle)))
        }
    }

    /** The margin is the background the logo was put on (docs/design-system.md, station logos). */
    @Test
    fun aWideLogoWithTransparencyIsStoredWholeOnTheBackgroundItIsPutOn() {
        val backgrounds = mapOf(NAVY to LOGO_LIGHT_BACKGROUND, Color.WHITE to LOGO_DARK_BACKGROUND)
        for ((mark, background) in backgrounds) {
            val webp = shrinkLogo(TestImages.logo(400, 100, Color.TRANSPARENT, mark))

            val stored = decode(webp)
            assertEquals(stored.width, stored.height)
            assertEquals(409f, stored.width.toFloat(), 6f)
            assertFalse("No transparency is stored", webpMayHaveAlpha(webp))
            val middle = stored.height / 2
            assertTrue(isNear(background, stored.getPixel(2, 2)))
            assertTrue(isNear(background, stored.getPixel(stored.width * 3 / 100, middle)))
            assertTrue(isNear(mark, stored.getPixel(stored.width / 2, middle)))
        }
    }

    @Test
    fun aSmallerLogoIsMadeSquareAndNotEnlarged() {
        assertSize(50, 50, shrinkLogo(TestImages.png(100, 50)))
        assertSize(600, 600, shrinkLogo(TestImages.png(1000, 600)))
        assertSize(MAX_LOGO_SIDE, MAX_LOGO_SIDE, shrinkLogo(TestImages.png(1280, 1280)))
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

    private companion object {
        val NAVY = Color.rgb(20, 40, 120)
        val YELLOW = Color.rgb(250, 230, 30)
    }

    private fun decode(webp: ByteArray): Bitmap =
        checkNotNull(BitmapFactory.decodeByteArray(webp, 0, webp.size)) { "Not decodable" }

    private fun assertSize(width: Int, height: Int, webp: ByteArray) {
        val bitmap = decode(webp)
        assertEquals("width", width, bitmap.width)
        assertEquals("height", height, bitmap.height)
    }

    /** [pixel] as [colour] is after lossy compression: near, not equal. */
    private fun isNear(colour: Int, pixel: Int) =
        listOf(Color::red, Color::green, Color::blue).all { abs(it(colour) - it(pixel)) < 40 }

    /** Red after lossy compression: near, not equal. */
    private fun isRed(pixel: Int) =
        Color.red(pixel) > 200 && Color.green(pixel) < 60 && Color.blue(pixel) < 60
}

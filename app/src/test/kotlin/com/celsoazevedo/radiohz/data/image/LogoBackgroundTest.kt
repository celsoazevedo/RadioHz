package com.celsoazevedo.radiohz.data.image

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * docs/design-system.md, station logos, and docs/data.md, logos: a logo with transparency is put on
 * white, or on near-black when its visible pixels are light, once, as it is stored: a download, an
 * image from the phone and a logo from a backup alike. Its stored WebP has no transparency.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [29, 36])
class LogoBackgroundTest {
    @Test
    fun aDarkOrColouredLogoGoesOnWhite() {
        for (mark in listOf(DARK_RED, Color.BLACK, Color.BLUE)) {
            assertEquals(LOGO_LIGHT_BACKGROUND, logoBackground(markOnTransparent(mark)))
        }
    }

    /** White marks drawn for a dark page, and the palest colours, go on near-black. */
    @Test
    fun aLightLogoGoesOnNearBlack() {
        for (mark in listOf(Color.WHITE, 0xFFF5F5F5.toInt(), Color.YELLOW)) {
            assertEquals(LOGO_DARK_BACKGROUND, logoBackground(markOnTransparent(mark)))
        }
        assertEquals(0xFF212121.toInt(), LOGO_DARK_BACKGROUND)
        assertEquals(Color.WHITE, LOGO_LIGHT_BACKGROUND)
    }

    /** The visible pixels' average relative luminance decides it: above 0.5 is light. */
    @Test
    fun theThresholdIsHalfTheLuminance() {
        assertEquals(LOGO_DARK_BACKGROUND, logoBackground(filled(0xFFBCBCBC.toInt())))
        assertEquals(LOGO_LIGHT_BACKGROUND, logoBackground(filled(0xFFBBBBBB.toInt())))
    }

    /**
     * Only pixels at least half opaque count: a faint white haze does not make a dark mark light;
     * nothing visible at all goes on white.
     */
    @Test
    fun onlyVisiblePixelsCount() {
        val haze = filled(Color.argb(VISIBLE_ALPHA - 1, 255, 255, 255))
        for (x in 24 until 40) for (y in 24 until 40) haze.setPixel(x, y, Color.BLACK)

        assertEquals(LOGO_LIGHT_BACKGROUND, logoBackground(haze))
        assertEquals(LOGO_LIGHT_BACKGROUND, logoBackground(filled(Color.TRANSPARENT)))
    }

    @Test
    fun putOnItsBackgroundALogoHasNoTransparencyLeft() {
        val dark = markOnTransparent(DARK_RED)
        putOnBackground(dark)
        assertFalse(dark.hasAlpha())
        assertEquals(Color.WHITE, dark.getPixel(0, 0))
        assertEquals(DARK_RED, dark.getPixel(32, 32))

        val light = markOnTransparent(Color.WHITE)
        putOnBackground(light)
        assertEquals(LOGO_DARK_BACKGROUND, light.getPixel(0, 0))
        assertEquals(Color.WHITE, light.getPixel(32, 32))
    }

    /** A soft edge, half transparent, is blended into the background, not drawn over black. */
    @Test
    fun aSoftEdgeIsBlendedIntoTheBackground() {
        val logo = markOnTransparent(DARK_RED)
        logo.setPixel(0, 0, Color.argb(128, 0, 0, 0))

        putOnBackground(logo)

        val edge = logo.getPixel(0, 0)
        assertTrue("${Integer.toHexString(edge)} is mid grey", Color.red(edge) in 120..136)
        assertEquals(255, Color.alpha(edge))
    }

    /** A logo with no transparency is left as it is: it covers its tile. */
    @Test
    fun aLogoWithNoTransparencyIsLeftAsItIs() {
        val opaque = filled(DARK_RED).apply { setHasAlpha(false) }

        putOnBackground(opaque)

        assertEquals(DARK_RED, opaque.getPixel(0, 0))
    }

    /** A WebP may have transparency when it is lossless or its extended header says so. */
    @Test
    fun whetherAWebpMayHaveTransparency() {
        val opaque = filled(DARK_RED).apply { setHasAlpha(false) }
        assertFalse(webpMayHaveAlpha(compress(opaque, lossy = true)))
        assertTrue(webpMayHaveAlpha(compress(markOnTransparent(DARK_RED), lossy = true)))
        assertTrue("Lossless", webpMayHaveAlpha(webpStartingWith("VP8L", ByteArray(10))))
        assertTrue(webpMayHaveAlpha(TestImages.animatedWebp(4, 4, TestImages.RED)))
        assertFalse(webpMayHaveAlpha(extendedWebp(flags = 0)))
        assertTrue(webpMayHaveAlpha(extendedWebp(flags = 0x10)))
        assertTrue("Too short to tell", webpMayHaveAlpha(ByteArray(10)))
    }

    /** A download with transparency is stored on its background, as a WebP with none. */
    @Test
    fun aTransparentDownloadIsStoredOnItsBackground() {
        for ((mark, background) in
            listOf(DARK_RED to LOGO_LIGHT_BACKGROUND, Color.WHITE to LOGO_DARK_BACKGROUND)) {
            val stored = shrinkLogo(png(markOnTransparent(mark)))

            assertTrue(TestImages.isLossyWebp(stored))
            assertFalse(webpMayHaveAlpha(stored))
            val bitmap = decode(stored)
            assertNear(background, bitmap.getPixel(1, 1))
            assertNear(mark, bitmap.getPixel(32, 32))
        }
    }

    /** An image from the phone with transparency, made a station's logo, is put on its own too. */
    @Test
    fun aTransparentImageFromThePhoneIsPutOnItsBackground() {
        val stored =
            ownLogo(ImageDecoder.createSource(ByteBuffer.wrap(png(markOnTransparent(Color.WHITE)))))

        assertFalse(webpMayHaveAlpha(stored))
        assertNear(LOGO_DARK_BACKGROUND, decode(stored).getPixel(1, 1))
    }

    /**
     * A small WebP from a backup that may have transparency is not kept as it is, but put on its
     * background, as one stored before logos had backgrounds would come back.
     */
    @Test
    fun aTransparentWebpFromABackupIsPutOnItsBackground() {
        val webp = compress(markOnTransparent(DARK_RED), lossy = false)

        val stored = ownLogoFromBackup(webp)

        assertFalse(stored.contentEquals(webp))
        assertFalse(webpMayHaveAlpha(stored))
        assertNear(LOGO_LIGHT_BACKGROUND, decode(stored).getPixel(1, 1))
    }

    private fun assertNear(expected: Int, actual: Int) {
        val apart =
            listOf(Color::red, Color::green, Color::blue).maxOf { abs(it(expected) - it(actual)) }
        assertTrue(
            "${Integer.toHexString(actual)} is not near ${Integer.toHexString(expected)}",
            apart <= 12,
        )
    }

    private fun decode(bytes: ByteArray): Bitmap =
        checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size)) { "Not decodable" }

    private companion object {
        const val SIDE = 64
        val DARK_RED = 0xFF8B0000.toInt()

        /** A logo of [SIDE] pixels, filled with [colour]. */
        fun filled(colour: Int): Bitmap =
            Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888).apply { eraseColor(colour) }

        /** A logo with a [mark] in its middle half, and nothing around it. */
        fun markOnTransparent(mark: Int): Bitmap =
            filled(Color.TRANSPARENT).apply {
                for (x in SIDE / 4 until SIDE * 3 / 4) {
                    for (y in SIDE / 4 until SIDE * 3 / 4) setPixel(x, y, mark)
                }
            }

        fun png(bitmap: Bitmap): ByteArray =
            ByteArrayOutputStream()
                .also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                .toByteArray()

        @Suppress("DEPRECATION")
        fun compress(bitmap: Bitmap, lossy: Boolean): ByteArray {
            val format =
                when {
                    Build.VERSION.SDK_INT < 30 -> Bitmap.CompressFormat.WEBP
                    lossy -> Bitmap.CompressFormat.WEBP_LOSSY
                    else -> Bitmap.CompressFormat.WEBP_LOSSLESS
                }
            return ByteArrayOutputStream()
                .also { bitmap.compress(format, if (lossy) 80 else 100, it) }
                .toByteArray()
        }

        /** The start of an extended WebP with the feature [flags]: enough to read them. */
        fun extendedWebp(flags: Int): ByteArray =
            webpStartingWith("VP8X", byteArrayOf(flags.toByte(), 0, 0, 0, 3, 0, 0, 3, 0, 0))

        /** The start of a WebP whose first chunk is a [chunk] holding [data]. */
        fun webpStartingWith(chunk: String, data: ByteArray): ByteArray =
            "RIFF".toByteArray() +
                byteArrayOf((12 + data.size).toByte(), 0, 0, 0) +
                "WEBP$chunk".toByteArray() +
                byteArrayOf(data.size.toByte(), 0, 0, 0) +
                data
    }
}

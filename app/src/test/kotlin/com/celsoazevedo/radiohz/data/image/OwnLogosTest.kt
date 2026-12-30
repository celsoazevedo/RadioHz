package com.celsoazevedo.radiohz.data.image

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * docs/data.md, logos of stations the user added: the images from the phone made logos, and the
 * files that keep them.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [29, 36])
class OwnLogosTest {
    @get:Rule val folder = TemporaryFolder()

    private val logos by lazy { OwnLogos({ folder.root.resolve(OWN_LOGOS_FOLDER) }) }

    @Test
    fun aLogoIsKeptUnderTheHashOfItsBytesAndReadBack() = runTest {
        val webp = TestImages.webp(20, 20)

        val favicon = logos.store(webp)

        assertTrue(favicon.matches(Regex("own-logo:[0-9a-f]{64}")))
        assertTrue(isOwnLogo(favicon))
        assertArrayEquals(webp, logos.read(favicon))
        assertEquals(favicon, logos.store(webp))
        assertEquals(1, folder.root.resolve(OWN_LOGOS_FOLDER).listFiles()?.size)
    }

    /** Nothing but a name of the right shape is read: no address, no path. */
    @Test
    fun onlyAnOwnLogoNameIsRead() = runTest {
        logos.store(TestImages.webp(20, 20))

        for (favicon in listOf("", "https://logos.example/a.png", "own-logo:../x", "own-logo:")) {
            assertFalse(favicon, isOwnLogo(favicon))
            assertNull(favicon, logos.read(favicon))
        }
        assertNull(logos.read("own-logo:" + "0".repeat(64)))
    }

    @Test
    fun keepOnlyDeletesTheFilesNoStationNames() = runTest {
        val kept = logos.store(TestImages.webp(20, 20))
        val gone = logos.store(TestImages.png(20, 20))
        folder.root.resolve(OWN_LOGOS_FOLDER).resolve("left.tmp").writeText("part")

        logos.keepOnly(listOf(kept, "https://logos.example/a.png"))

        assertArrayEquals(TestImages.webp(20, 20), logos.read(kept))
        assertNull(logos.read(gone))
        assertEquals(1, folder.root.resolve(OWN_LOGOS_FOLDER).listFiles()?.size)
    }

    @Test
    fun anImageFromThePhoneIsMadeASmallWebp() {
        val webp = ownLogo(source(TestImages.jpeg(4000, 2000)))

        val size = BitmapFactory.decodeByteArray(webp, 0, webp.size)
        assertEquals("Square", MAX_LOGO_SIDE / 2, size.width)
        assertEquals(MAX_LOGO_SIDE / 2, size.height)
        assertTrue(String(webp, 8, 4, Charsets.US_ASCII) == "WEBP")
        assertTrue(webp.size <= MAX_OWN_LOGO_BYTES)
    }

    /**
     * The qualities an image from the phone is tried at: the stored logos' quality, then down by
     * ten to 60, then 40, 20 and 10 (docs/data.md, logos of stations the user added).
     */
    @Test
    fun theQualityGoesDownByTenBeforeLargerSteps() {
        assertEquals(listOf(LOGO_QUALITY, 70, 60, 40, 20, 10), OWN_LOGO_QUALITIES)
    }

    /** Noise compresses badly: the quality goes down until it fits the cap. */
    @Test
    fun aLogoThatWouldBeTooLargeIsKeptAtALowerQuality() {
        val random = Random(1)
        val png = png(MAX_LOGO_SIDE) { random.nextInt() }
        check(shrinkLogo(png).size > MAX_OWN_LOGO_BYTES)

        val webp = ownLogo(source(png))

        assertTrue("${webp.size} bytes", webp.size <= MAX_OWN_LOGO_BYTES)
    }

    /**
     * A photo of the largest side kept stays at the stored logos' quality: the cap is there for
     * noise, not for photos. This one, smooth colour with grain, comes out at about 370 KB, as a
     * detailed photo does, and above the cap of logos half its side (docs/data.md, logos of
     * stations the user added).
     */
    @Test
    fun aPhotoOfTheLargestSideKeptStaysAtTheUsualQuality() {
        val random = Random(1)
        val photo =
            png(MAX_LOGO_SIDE) { i ->
                val x = i % MAX_LOGO_SIDE / MAX_LOGO_SIDE.toDouble()
                val y = i / MAX_LOGO_SIDE / MAX_LOGO_SIDE.toDouble()
                fun channel(phase: Double) =
                    (128 + 70 * sin(6 * x + phase) * cos(5 * y - phase) + random.nextInt(-20, 21))
                        .toInt()
                        .coerceIn(0, 255)
                Color.rgb(channel(0.0), channel(2.0), channel(4.0))
            }

        val webp = ownLogo(source(photo))

        assertArrayEquals(shrinkLogo(photo), webp)
        assertTrue("${webp.size} bytes", webp.size in 128 * 1024..MAX_OWN_LOGO_BYTES)
    }

    @Test
    fun anImageThatIsNotOneIsRefused() {
        assertThrows(IOException::class.java) { ownLogo(source("not an image".toByteArray())) }
    }

    /** A logo from a backup is checked as a download is: only raster formats by their bytes. */
    @Test
    fun aLogoFromABackupIsCheckedAsADownload() {
        val svg = "<svg xmlns='http://www.w3.org/2000/svg'/>".toByteArray()

        assertThrows(IOException::class.java) { ownLogoFromBackup(svg) }
        assertThrows(IOException::class.java) {
            ownLogoFromBackup(TestImages.pngClaiming(5000, 5000))
        }
        val webp = ownLogoFromBackup(TestImages.webp(30, 30))
        assertEquals(30, BitmapFactory.decodeByteArray(webp, 0, webp.size).width)
    }

    /**
     * A logo from a backup that is already a WebP of at most 1280 px and 512 KB, which decodes
     * whole, is kept byte for byte, so it loses nothing each time it goes through a backup; any
     * other is made small again, and a WebP cut short is refused.
     */
    @Test
    fun aLogoFromABackupThatIsASmallWebpIsKeptAsItIs() {
        val small = TestImages.webp(MAX_LOGO_SIDE, 200)
        val random = Random(1)
        val noise =
            IntArray(MAX_LOGO_SIDE * MAX_LOGO_SIDE) { random.nextInt() or 0xFF000000.toInt() }
        @Suppress("DEPRECATION")
        val heavy =
            ByteArrayOutputStream()
                .also {
                    Bitmap.createBitmap(
                            noise,
                            MAX_LOGO_SIDE,
                            MAX_LOGO_SIDE,
                            Bitmap.Config.ARGB_8888,
                        )
                        .compress(Bitmap.CompressFormat.WEBP, 100, it)
                }
                .toByteArray()
        check(heavy.size > MAX_OWN_LOGO_BYTES)

        assertArrayEquals(small, ownLogoFromBackup(small))
        val large = ownLogoFromBackup(TestImages.webp(MAX_LOGO_SIDE + 1, MAX_LOGO_SIDE + 1))
        assertEquals(MAX_LOGO_SIDE, BitmapFactory.decodeByteArray(large, 0, large.size).width)
        assertTrue(TestImages.isLossyWebp(ownLogoFromBackup(TestImages.png(30, 30))))
        assertTrue(ownLogoFromBackup(heavy).size <= MAX_OWN_LOGO_BYTES)
        assertThrows(IOException::class.java) {
            ownLogoFromBackup(small.copyOf(small.size / 2))
        }
    }

    private fun source(bytes: ByteArray) = ImageDecoder.createSource(ByteBuffer.wrap(bytes))

    /** A PNG [side] pixels square, opaque, the colour of each pixel by its index, row by row. */
    private fun png(side: Int, colour: (Int) -> Int): ByteArray {
        val pixels = IntArray(side * side) { colour(it) or 0xFF000000.toInt() }
        val bitmap = Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888)
        return ByteArrayOutputStream()
            .also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            .toByteArray()
    }
}

package com.celsoazevedo.radiohz

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.VectorDrawable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Theme
import com.celsoazevedo.radiohz.rules.SourceTree
import com.celsoazevedo.radiohz.ui.theme.ContrastLevel
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import com.celsoazevedo.radiohz.ui.theme.themeColorScheme
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.xmlpull.v1.XmlPullParser

/**
 * The app icon (docs/design-system.md, the app icon): an adaptive icon of three vector layers, a
 * diagonal gradient around the Blue theme's colour behind the mark, which is also the monochrome
 * layer, inside the safe zone in the Blue theme's light standard colours, and the notification's
 * small icon the same shapes in white.
 */
@RunWith(AndroidJUnit4::class)
class AppIconTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun theAdaptiveIconHasABackgroundAForegroundAndAMonochromeLayer() {
        val icon = context.getDrawable(R.mipmap.ic_launcher) as AdaptiveIconDrawable

        assertEquals(
            listOf(
                "background" to R.drawable.ic_launcher_background,
                "foreground" to R.drawable.ic_launcher_foreground,
                // The mark itself: its colours are opaque, so its shape is what is coloured.
                "monochrome" to R.drawable.ic_launcher_foreground,
            ),
            layers(R.mipmap.ic_launcher),
        )
        listOf(icon.background, icon.foreground, icon.monochrome).forEach {
            assertTrue("$it is not a vector drawable", it is VectorDrawable)
        }
    }

    /**
     * Launchers cut the 108 dp canvas to their mask, and every mask keeps the circle of 33 dp
     * around the centre: no ink of the mark lies outside it, at the pixel's farthest corner.
     */
    @Test
    fun theMarkKeepsInsideTheSafeZone() {
        val ink = ink(R.drawable.ic_launcher_foreground, CANVAS_DP)
        val centre = CANVAS_DP * PX_PER_DP / 2f
        val outside = ink.filter { (x, y) ->
            hypot(x + 0.5f - centre, y + 0.5f - centre) + HALF_DIAGONAL >
                SAFE_ZONE_RADIUS_DP * PX_PER_DP
        }

        assertTrue("No ink in the mark", ink.size > 1000)
        assertEquals(emptyList<Pair<Int, Int>>(), outside)
    }

    /**
     * The mark lies within 25.1 dp of the canvas's centre, as the design system states: no pixel
     * with ink lies wholly farther out, so the mark is centred, not only inside the safe zone.
     */
    @Test
    fun theMarkLiesWithinItsStatedDistanceOfTheCentre() {
        val ink = ink(R.drawable.ic_launcher_foreground, CANVAS_DP)
        val centre = CANVAS_DP * PX_PER_DP / 2f
        val farthest =
            ink.maxOf { (x, y) -> hypot(x + 0.5f - centre, y + 0.5f - centre) } - HALF_DIAGONAL

        assertTrue(
            "Ink at ${farthest / PX_PER_DP} dp from the centre",
            farthest <= MARK_RADIUS_DP * PX_PER_DP,
        )
    }

    /**
     * The background is a gradient across the canvas, from the top left to the bottom right,
     * from #2E86D6 to #003F75, around the theme's primary, which lies between them in luminance.
     */
    @Test
    fun theBackgroundIsADiagonalGradientAroundTheBlueThemesPrimary() {
        val primary =
            themeColorScheme(Theme.Blue, ContrastLevel.Standard, SchemeStyle.Light).primary

        assertEquals(listOf(emptyMap<String, Color>()), colours("ic_launcher_background"))
        assertEquals(
            listOf(
                mapOf(
                    "type" to "linear",
                    "startX" to "0",
                    "startY" to "0",
                    "endX" to "108",
                    "endY" to "108",
                    "startColor" to "#FF2E86D6",
                    "endColor" to "#FF003F75",
                ),
            ),
            gradients("ic_launcher_background"),
        )
        val (lighter, deeper) = listOf("#FF2E86D6", "#FF003F75").map { colour(it).luminance() }
        assertTrue(primary.luminance() in deeper..lighter)
    }

    /**
     * The mark's colours are the theme's roles, so that a change to the theme cannot leave them
     * behind.
     */
    @Test
    fun theMarksColoursAreTheBlueThemesLightStandardRoles() {
        val scheme = themeColorScheme(Theme.Blue, ContrastLevel.Standard, SchemeStyle.Light)

        assertEquals(
            listOf(
                mapOf("fillColor" to scheme.surface, "strokeColor" to scheme.surface),
                mapOf("strokeColor" to scheme.primaryContainer),
                mapOf("strokeColor" to scheme.inversePrimary),
            ),
            colours("ic_launcher_foreground"),
        )
    }

    /** The status bar keeps only the shape of the small icon and colours it itself. */
    @Test
    fun theNotificationIconIsTheMarkInWhite() {
        assertEquals(shapes("ic_launcher_foreground"), shapes("ic_notification"))
        val colours = paths("ic_notification").flatMap { it.filterKeys(::isColour).values }
        assertEquals(setOf("@android:color/white"), colours.toSet())
    }

    /**
     * The notification's small icon fills the 20 dp inside Android's 2 dp padding: within it, and
     * as tall as it, to the pixel.
     */
    @Test
    fun theNotificationIconFillsItsAreaInsideThePadding() {
        val ink = ink(R.drawable.ic_notification, NOTIFICATION_DP)
        val first = PADDING_DP * PX_PER_DP - 1
        val last = (NOTIFICATION_DP - PADDING_DP) * PX_PER_DP

        listOf(ink.map { it.first }, ink.map { it.second }).forEach { pixels ->
            assertTrue("Ink from ${pixels.min()} to ${pixels.max()}", pixels.min() >= first)
            assertTrue("Ink from ${pixels.min()} to ${pixels.max()}", pixels.max() <= last)
        }
        val rows = ink.map { it.second }
        val height = rows.max() - rows.min() + 1
        assertTrue("$height px tall", height >= (NOTIFICATION_DP - 2 * PADDING_DP) * PX_PER_DP)
    }

    /**
     * The stores' icon, fastlane/metadata/android/en-GB/images/icon.png, is the app's icon as a
     * launcher shows it: its two layers drawn 512 px square, the 72 dp in the middle of the 108 dp
     * canvas filling it, opaque to the corners (docs/release.md, changelog and store listing).
     */
    @Test
    fun theStoreIconIsTheAppIconAsALauncherShowsIt() {
        val file = File(SourceTree.root, "fastlane/metadata/android/en-GB/images/icon.png")
        val stored = checkNotNull(BitmapFactory.decodeFile(file.path)) { "No PNG at $file" }
        val size = STORE_ICON_PX
        val drawn = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(drawn)
        // The canvas's 108 dp at the scale that makes its middle 72 dp the whole icon.
        val edge = size * (CANVAS_DP - SHOWN_DP) / 2 / SHOWN_DP
        listOf(R.drawable.ic_launcher_background, R.drawable.ic_launcher_foreground).forEach {
            checkNotNull(context.getDrawable(it)).apply {
                setBounds(-edge, -edge, size + edge, size + edge)
                draw(canvas)
            }
        }

        assertEquals("width", size, stored.width)
        assertEquals("height", size, stored.height)
        val differing =
            (0 until size * size).count { index ->
                stored.getPixel(index % size, index / size) !=
                    drawn.getPixel(index % size, index / size)
            }
        assertEquals("pixels that differ from the app's icon", 0, differing)
        val clear =
            (0 until size * size).count {
                android.graphics.Color.alpha(stored.getPixel(it % size, it / size)) != 255
            }
        assertEquals("pixels not opaque", 0, clear)
    }

    /** The layers of the adaptive icon [id], in order, each with the drawable it names. */
    private fun layers(id: Int): List<Pair<String, Int>> = buildList {
        val parser = context.resources.getXml(id)
        var event = parser.next()
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name != "adaptive-icon") {
                add(parser.name to parser.getAttributeResourceValue(ANDROID, "drawable", 0))
            }
            event = parser.next()
        }
    }

    /** The pixels with any ink in the drawable [id] drawn [sizeDp] square, [PX_PER_DP] to a dp. */
    private fun ink(id: Int, sizeDp: Int): List<Pair<Int, Int>> {
        val size = sizeDp * PX_PER_DP
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        checkNotNull(context.getDrawable(id)).apply {
            setBounds(0, 0, size, size)
            draw(Canvas(bitmap))
        }
        val pixels = IntArray(size * size).also { bitmap.getPixels(it, 0, size, 0, 0, size, size) }
        return pixels.indices
            .filter { android.graphics.Color.alpha(pixels[it]) > 0 }
            .map { it % size to it / size }
    }

    /** The colours of each path of the vector drawable [name] in the source tree. */
    private fun colours(name: String): List<Map<String, Color>> =
        paths(name).map { path -> path.filterKeys(::isColour).mapValues { colour(it.value) } }

    private fun colour(value: String) = Color(android.graphics.Color.parseColor(value))

    /** Each path of the vector drawable [name] in the source tree, its colours left out. */
    private fun shapes(name: String): List<Map<String, String>> =
        paths(name).map { path ->
            path.mapValues { (attribute, value) -> if (isColour(attribute)) "a colour" else value }
        }

    /** The attributes of each path of the vector drawable [name] in the source tree. */
    private fun paths(name: String) = elements(name, "path")

    /** The attributes of each gradient of the vector drawable [name] in the source tree. */
    private fun gradients(name: String) = elements(name, "gradient")

    /** The attributes of each [tag] element of the vector drawable [name] in the source tree. */
    private fun elements(name: String, tag: String): List<Map<String, String>> {
        val file = File(SourceTree.root, "app/src/main/res/drawable/$name.xml")
        val document =
            DocumentBuilderFactory.newInstance()
                .apply { isNamespaceAware = true }
                .newDocumentBuilder()
                .parse(file)
        val elements = document.getElementsByTagName(tag)
        return (0 until elements.length).map { index ->
            val attributes = elements.item(index).attributes
            (0 until attributes.length).associate {
                attributes.item(it).localName to attributes.item(it).nodeValue
            }
        }
    }

    private fun isColour(attribute: String) = attribute.endsWith("Color")

    private companion object {
        const val ANDROID = "http://schemas.android.com/apk/res/android"
        const val PX_PER_DP = 8
        const val HALF_DIAGONAL = 0.71f
        const val CANVAS_DP = 108
        /** What a launcher shows of the canvas, inside its mask: the middle 72 dp. */
        const val SHOWN_DP = 72
        const val STORE_ICON_PX = 512
        const val SAFE_ZONE_RADIUS_DP = 33
        /** The farthest point of the mark from the centre, from its paths' geometry. */
        const val MARK_RADIUS_DP = 25.1f
        const val NOTIFICATION_DP = 24
        const val PADDING_DP = 2
    }
}

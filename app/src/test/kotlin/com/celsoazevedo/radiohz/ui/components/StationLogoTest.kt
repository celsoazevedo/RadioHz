package com.celsoazevedo.radiohz.ui.components

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.asImage
import com.celsoazevedo.radiohz.data.image.FakeLogoStore
import com.celsoazevedo.radiohz.data.image.NO_LOGO_ICON_SHARE
import com.celsoazevedo.radiohz.testing.SampleData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A station's logo as screens draw it (docs/design-system.md, station logos): the radio icon, drawn
 * when a station has none, is part of its picture, sized to the logo, not to the text size; and a
 * logo that is not square fills its place.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w800dp-h600dp-xhdpi", fontScale = 2f)
class StationLogoTest {
    @get:Rule val compose = createComposeRule()

    /**
     * At 200% text and at the default text size, each logo's icon is [NO_LOGO_ICON_SHARE] of its
     * side, centred: its radio fills the middle 800 of the icon's 960 units across
     * (ic_radio_filled).
     */
    @Test
    fun theIconIsTheSameShareOfTheLogoAtAnyTextSize() {
        val sides = listOf(48.dp, 320.dp)
        compose.setContent {
            val density = LocalDensity.current
            // A black ground, so the white of the icon is all that is white.
            Row(Modifier.background(Color.Black)) {
                sides.forEach { side ->
                    Logo(side, "large")
                    CompositionLocalProvider(
                        LocalDensity provides Density(density.density, fontScale = 1f),
                    ) {
                        Logo(side, "default")
                    }
                }
            }
        }

        sides.forEach { side ->
            listOf("large", "default").forEach { text ->
                val image = compose.onNodeWithTag("$side $text").captureToImage().asAndroidBitmap()
                val columns =
                    (0 until image.width).filter { x ->
                        (0 until image.height).any { white(image, x, it) }
                    }
                val width = (columns.last() - columns.first() + 1).toFloat() / image.width
                val middle = (columns.first() + columns.last() + 1) / 2f / image.width
                assertEquals(
                    "Icon's width at $side, $text",
                    NO_LOGO_ICON_SHARE * 800 / 960,
                    width,
                    0.03f,
                )
                assertEquals("Icon's middle at $side, $text", 0.5f, middle, 0.02f)
            }
        }
    }

    /**
     * A logo kept in another shape, as earlier versions stored them and as an image from the phone
     * kept by one stays, fills its place with its middle (docs/data.md, keeping).
     */
    @Test
    fun aLogoThatIsNotSquareShowsItsMiddle() {
        val wide = Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888)
        for (x in 0 until 40) for (y in 0 until 20) {
            wide.setPixel(x, y, if (x in 10 until 30) AndroidColor.BLUE else AndroidColor.GREEN)
        }
        val station = SampleData.harbourJazz.copy(favicon = "https://logos.example/wide.png")
        val store = FakeLogoStore().apply { logos[station.favicon] = wide.asImage() }
        var shown by mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalLogoLoader provides store.imageLoader) {
                StationLogo(
                    station,
                    Modifier.size(64.dp).testTag("logo"),
                    shape = RectangleShape,
                    onShown = { shown = true },
                )
            }
        }
        compose.waitUntil(5_000) { shown }

        val image = compose.onNodeWithTag("logo").captureToImage().asAndroidBitmap()
        // Blue to its edges, where scaling blends in a little of the green beside the middle.
        for (x in listOf(1, image.width / 2, image.width - 2)) {
            val pixel = image.getPixel(x, image.height / 2)
            assertTrue("At $x", AndroidColor.blue(pixel) > 2 * AndroidColor.green(pixel))
        }
    }

    @Composable
    private fun Logo(side: Dp, text: String) {
        StationLogo(SampleData.harbourJazz, Modifier.size(side).testTag("$side $text"))
    }

    private fun white(image: Bitmap, x: Int, y: Int): Boolean {
        val pixel = image.getPixel(x, y)
        return listOf(16, 8, 0).all { (pixel shr it and 0xFF) > 200 }
    }
}

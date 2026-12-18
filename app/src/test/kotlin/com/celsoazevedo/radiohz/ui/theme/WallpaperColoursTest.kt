package com.celsoazevedo.radiohz.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.celsoazevedo.radiohz.data.model.Theme
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The wallpaper colours are readable on every phone: from the phone's colours where they meet every
 * pairing the screens use ([ColourPairings]) with the app's recording red, and Blue where they do
 * not (docs/design-system.md, colour).
 */
class WallpaperColoursTest {
    /**
     * On Android 12 and 13 Material takes each colour role from the phone's tonal palettes at a
     * fixed tone (`dynamicLightColorScheme31` and `dynamicDarkColorScheme31` in Material 3 1.5.0).
     * A tone is L*, and L* sets a colour's luminance whatever its hue and chroma, so the contrast
     * of two roles depends on their two tones alone. Greys at the same tones stand for every
     * palette.
     */
    @Test
    fun onAndroid12And13EveryPhonePaletteGivesReadableColours() {
        SchemeStyle.entries.forEach { style ->
            val phone = if (style == SchemeStyle.Light) lightTones() else darkTones()
            val scheme = wallpaperColorScheme(phone, ContrastLevel.Standard, style)

            val failures =
                ColourPairings.filter { it.shortfalls(scheme).isNotEmpty() }.map { it.element }
            assertTrue("$style: $failures", failures.isEmpty())
            assertEquals("$style keeps the phone's colours", phone.primary, scheme.primary)
            // The ring around Now playing's chip, surfaceContainerHighest, is darker than the page
            // in light mode, tone 90 on 98, and lighter in dark, 22 on 6, and pure black, 17 on 0.
            val ring = scheme.surfaceContainerHighest.luminance()
            val page = scheme.surface.luminance()
            assertTrue(
                "$style: the chip's ring",
                if (style == SchemeStyle.Light) ring < page else ring > page,
            )
        }
    }

    @Test
    fun aPhoneWithAnUnreadablePairingGetsBlue() {
        val phone = lightTones().let { it.copy(onSurfaceVariant = it.surfaceContainerHigh) }

        assertIsBlue(wallpaperColorScheme(phone, ContrastLevel.Standard, SchemeStyle.Light))
    }

    @Test
    fun aPhoneWhoseSurfacesLeaveTheRecordingRedUnreadableGetsBlue() {
        // Readable with its own darker red, but not with the app's.
        val phone =
            lightTones()
                .copy(
                    primary = tone(30),
                    secondary = tone(30),
                    outline = tone(40),
                    error = tone(25),
                    background = tone(80),
                    surface = tone(80),
                    surfaceContainerLow = tone(80),
                    surfaceContainer = tone(80),
                    surfaceContainerHigh = tone(80),
                    surfaceContainerHighest = tone(80),
                )
        assertTrue(phone.isReadable())

        assertIsBlue(wallpaperColorScheme(phone, ContrastLevel.Standard, SchemeStyle.Light))
    }

    /** ColorScheme has no equals; its text lists every role. */
    private fun assertIsBlue(scheme: ColorScheme) =
        assertEquals(
            themeColorScheme(Theme.Blue, ContrastLevel.Standard, SchemeStyle.Light).toString(),
            scheme.toString(),
        )

    /** A grey of [tone] (L*, from 0 to 100). */
    private fun tone(tone: Int): Color {
        val l = tone.toDouble()
        val y = if (l > 8) ((l + 16) / 116).pow(3) else l / (24389.0 / 27)
        val c = if (y <= 0.0031308) 12.92 * y else 1.055 * y.pow(1 / 2.4) - 0.055
        return Color(c.toFloat(), c.toFloat(), c.toFloat())
    }

    /**
     * The roles the pairings and the chip's ring use, at Material's light tones for Android 12
     * and 13.
     */
    private fun lightTones() =
        lightColorScheme(
            primary = tone(40),
            onPrimary = tone(100),
            primaryContainer = tone(90),
            onPrimaryContainer = tone(10),
            inversePrimary = tone(80),
            secondary = tone(40),
            onSecondary = tone(100),
            secondaryContainer = tone(90),
            onSecondaryContainer = tone(10),
            background = tone(98),
            surface = tone(98),
            onSurface = tone(10),
            surfaceVariant = tone(90),
            onSurfaceVariant = tone(30),
            inverseSurface = tone(20),
            inverseOnSurface = tone(95),
            outline = tone(50),
            outlineVariant = tone(80),
            surfaceBright = tone(98),
            surfaceDim = tone(87),
            surfaceContainerLowest = tone(100),
            surfaceContainerLow = tone(96),
            surfaceContainer = tone(94),
            surfaceContainerHigh = tone(92),
            surfaceContainerHighest = tone(90),
        )

    /**
     * The roles the pairings and the chip's ring use, at Material's dark tones for Android 12
     * and 13.
     */
    private fun darkTones() =
        darkColorScheme(
            primary = tone(80),
            onPrimary = tone(20),
            primaryContainer = tone(30),
            onPrimaryContainer = tone(90),
            inversePrimary = tone(40),
            secondary = tone(80),
            onSecondary = tone(20),
            secondaryContainer = tone(30),
            onSecondaryContainer = tone(90),
            background = tone(6),
            surface = tone(6),
            onSurface = tone(90),
            surfaceVariant = tone(30),
            onSurfaceVariant = tone(80),
            inverseSurface = tone(90),
            inverseOnSurface = tone(20),
            outline = tone(60),
            outlineVariant = tone(30),
            surfaceBright = tone(24),
            surfaceDim = tone(6),
            surfaceContainerLowest = tone(4),
            surfaceContainerLow = tone(10),
            surfaceContainer = tone(12),
            surfaceContainerHigh = tone(17),
            surfaceContainerHighest = tone(22),
        )
}

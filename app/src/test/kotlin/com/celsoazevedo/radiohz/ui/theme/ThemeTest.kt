package com.celsoazevedo.radiohz.ui.theme

import android.app.UiModeManager
import android.content.Context
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.data.model.Theme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Which colour scheme the theme picks for each setting, the phone's mode and its contrast. */
@RunWith(AndroidJUnit4::class)
class ThemeTest {
    @get:Rule val compose = createComposeRule()

    private fun schemeFor(
        theme: Theme,
        mode: Mode,
        pureBlack: Boolean,
        wallpaperColours: Boolean = false,
    ): ColorScheme {
        var scheme: ColorScheme? = null
        compose.setContent {
            RadioHzTheme(theme, mode, pureBlack, wallpaperColours) {
                scheme = MaterialTheme.colorScheme
            }
        }
        compose.waitForIdle()
        return checkNotNull(scheme)
    }

    private fun expected(theme: Theme, level: ContrastLevel, style: SchemeStyle) =
        themeColorScheme(theme, level, style)

    @Test
    fun lightModeIsLightEvenWithPureBlack() {
        val scheme = schemeFor(Theme.Green, Mode.Light, pureBlack = true)

        assertEquals(
            expected(Theme.Green, ContrastLevel.Standard, SchemeStyle.Light).surface,
            scheme.surface,
        )
    }

    @Test
    fun darkModeIsDarkAndPureBlackMakesItBlack() {
        assertEquals(
            expected(Theme.Teal, ContrastLevel.Standard, SchemeStyle.Dark).surface,
            schemeFor(Theme.Teal, Mode.Dark, pureBlack = false).surface,
        )
    }

    @Test
    fun pureBlackInDarkMode() {
        assertEquals(
            expected(Theme.Teal, ContrastLevel.Standard, SchemeStyle.Black).surfaceContainer,
            schemeFor(Theme.Teal, Mode.Dark, pureBlack = true).surfaceContainer,
        )
    }

    @Test
    @Config(qualifiers = "night")
    fun systemModeFollowsThePhone() {
        assertEquals(
            expected(Theme.Blue, ContrastLevel.Standard, SchemeStyle.Dark).primary,
            schemeFor(Theme.Blue, Mode.System, pureBlack = false).primary,
        )
    }

    @Test
    fun androidsContrastSettingChoosesTheLevel() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        shadowOf(context.getSystemService(UiModeManager::class.java)).setContrast(1f)

        assertEquals(
            expected(Theme.Purple, ContrastLevel.High, SchemeStyle.Light).primary,
            schemeFor(Theme.Purple, Mode.Light, pureBlack = false).primary,
        )
    }

    @Test
    fun aChangeToAndroidsContrastSettingIsFollowedAtOnce() {
        val uiModeManager =
            ApplicationProvider.getApplicationContext<Context>()
                .getSystemService(UiModeManager::class.java)
        var scheme: ColorScheme? = null
        compose.setContent {
            RadioHzTheme(Theme.Blue, Mode.Light) { scheme = MaterialTheme.colorScheme }
        }
        compose.waitForIdle()
        assertEquals(
            expected(Theme.Blue, ContrastLevel.Standard, SchemeStyle.Light).primary,
            scheme?.primary,
        )

        shadowOf(uiModeManager).setContrast(0.5f)
        compose.waitForIdle()

        assertEquals(
            expected(Theme.Blue, ContrastLevel.Medium, SchemeStyle.Light).primary,
            scheme?.primary,
        )
    }

    @Test
    fun contrastValuesMapToTheNearestLevel() {
        val table =
            listOf(
                -1f to ContrastLevel.Standard,
                0f to ContrastLevel.Standard,
                0.2f to ContrastLevel.Standard,
                0.24f to ContrastLevel.Standard,
                0.25f to ContrastLevel.Medium,
                0.5f to ContrastLevel.Medium,
                0.7f to ContrastLevel.Medium,
                0.74f to ContrastLevel.Medium,
                0.75f to ContrastLevel.High,
                1f to ContrastLevel.High,
            )
        table.forEach { (value, level) -> assertEquals("$value", level, ContrastLevel.of(value)) }
    }

    @Test
    @Config(sdk = [29])
    fun wallpaperColoursAreIgnoredBeforeAndroid12AndContrastIsStandard() {
        assertEquals(
            expected(Theme.Green, ContrastLevel.Standard, SchemeStyle.Light).primary,
            schemeFor(Theme.Green, Mode.Light, pureBlack = false, wallpaperColours = true).primary,
        )
    }

    /**
     * Android 11, the last version without wallpaper colours: with the wallpaper colours on, the
     * theme applies in every style.
     */
    @Test
    @Config(sdk = [30])
    fun wallpaperColoursAreIgnoredOnAndroid11() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        // A colour scheme has no equality of its own; its text lists every colour.
        SchemeStyle.entries.forEach { style ->
            assertEquals(
                "$style",
                expected(Theme.Green, ContrastLevel.Standard, style).toString(),
                colorSchemeOf(context, Theme.Green, true, ContrastLevel.Standard, style).toString(),
            )
        }
    }

    /** Android 12, the first version with wallpaper colours: they replace the theme's. */
    @Test
    @Config(sdk = [31])
    fun wallpaperColoursUseThePhonesFromAndroid12() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        assertEquals(
            dynamicLightColorScheme(context).primary,
            schemeFor(Theme.Green, Mode.Light, pureBlack = false, wallpaperColours = true).primary,
        )
    }

    @Test
    fun wallpaperColoursKeepTheAppsRecordingRed() {
        val scheme = schemeFor(Theme.Blue, Mode.Dark, pureBlack = true, wallpaperColours = true)
        val blue = expected(Theme.Blue, ContrastLevel.Standard, SchemeStyle.Black)

        assertEquals(blue.error, scheme.error)
        assertEquals(blue.onErrorContainer, scheme.onErrorContainer)
        assertEquals(androidx.compose.ui.graphics.Color.Black, scheme.surface)
        assertNotEquals(blue.primary, scheme.primary)
    }

    /**
     * Android's own colours, as Material reads them on Android 14 and later, are readable and kept
     * in every style and level. Android makes them at its contrast setting, the level the app reads
     * from the same setting. Robolectric's are made at standard contrast whatever the level, so at
     * medium and high contrast the phone's colours are Material's for a seed at that level, as
     * Android makes them, under the app's red at that level. Mixed with the red at another level,
     * the red's "on" roles, at the tone of their level, would not match the phone's containers, at
     * the tone of theirs, as on the menus' fill.
     */
    @Test
    fun wallpaperColoursKeepThePhonesInEveryStyleAndLevel() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        SchemeStyle.entries.forEach { style ->
            val phone =
                if (style == SchemeStyle.Light) dynamicLightColorScheme(context)
                else dynamicDarkColorScheme(context)
            val scheme = colorSchemeOf(context, Theme.Blue, true, ContrastLevel.Standard, style)

            assertEquals("$style", phone.primary, scheme.primary)
            assertTrue("$style", scheme.isReadable())
        }
        listOf(ContrastLevel.Medium, ContrastLevel.High).forEach { level ->
            SchemeStyle.entries.forEach { style ->
                // The phone's dark colours: the app makes them pure black itself.
                val dark = if (style == SchemeStyle.Light) style else SchemeStyle.Dark
                val phone = themeColorScheme(Theme.Green, level, dark)
                val scheme = wallpaperColorScheme(phone, level, style)

                assertEquals("$level $style", phone.primary, scheme.primary)
                assertEquals("$level $style", phone.secondaryContainer, scheme.secondaryContainer)
                assertTrue("$level $style", scheme.isReadable())
            }
        }
    }
}

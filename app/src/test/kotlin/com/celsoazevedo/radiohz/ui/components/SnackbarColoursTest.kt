package com.celsoazevedo.radiohz.ui.components

import androidx.compose.ui.graphics.luminance
import com.celsoazevedo.radiohz.data.model.Theme
import com.celsoazevedo.radiohz.testing.ColourUse
import com.celsoazevedo.radiohz.testing.assertColoursArePairings
import com.celsoazevedo.radiohz.ui.theme.ContrastLevel
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import com.celsoazevedo.radiohz.ui.theme.themeColorScheme
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The snackbar follows the theme (docs/design-system.md, which colour roles to use): its text and
 * its action are pairings of the table every scheme is checked against, its action is in Exit's
 * colour ([menuAccentColour]), it is the menus' fill, the theme's tonal colour, light in light mode
 * and dark in dark mode at standard contrast, as Material makes its containers, and it stands a
 * tonal step apart from the page in every scheme.
 */
class SnackbarColoursTest {
    @Test
    fun theTextAndTheActionArePairingsOnTheSnackbar() {
        assertColoursArePairings(
            ColourUse(
                "the snackbar's text",
                text = true,
                foreground = { snackbarColours(it).content },
                background = { snackbarColours(it).container },
            ),
            ColourUse(
                "the snackbar's action",
                text = true,
                foreground = { snackbarColours(it).action },
                background = { snackbarColours(it).container },
            ),
        )
    }

    @Test
    fun itIsTheMenusFillAndAccentInItsModeAtStandardContrastAndApartFromThePage() {
        val faults = schemes.mapNotNull { (name, style, scheme) ->
            val colours = snackbarColours(scheme)
            val lighterThanItsText = colours.container.luminance() > colours.content.luminance()
            val standard = " ${ContrastLevel.Standard} " in name
            when {
                colours.container != menuFill(scheme) -> "$name: not the menus' fill"
                colours.action != menuAccentColour(scheme) -> "$name: not the menus' accent"
                standard && lighterThanItsText != (style == SchemeStyle.Light) ->
                    "$name: not in its mode"
                colours.container == scheme.surface -> "$name: the page's own colour"
                else -> null
            }
        }
        assertEquals(emptyList<String>(), faults)
    }

    private val schemes =
        Theme.entries.flatMap { theme ->
            ContrastLevel.entries.flatMap { level ->
                SchemeStyle.entries.map { style ->
                    Triple("$theme $level $style", style, themeColorScheme(theme, level, style))
                }
            }
        }
}

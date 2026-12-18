package com.celsoazevedo.radiohz.testing

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import com.celsoazevedo.radiohz.data.model.Theme
import com.celsoazevedo.radiohz.ui.theme.ColourPairings
import com.celsoazevedo.radiohz.ui.theme.ContrastLevel
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import com.celsoazevedo.radiohz.ui.theme.TEXT_CONTRAST
import com.celsoazevedo.radiohz.ui.theme.pureBlack
import com.celsoazevedo.radiohz.ui.theme.themeColorScheme
import org.junit.Assert.assertTrue

/**
 * A colour a screen draws, [foreground], on another, [background]: [what] it is, and whether it is
 * [text], which needs a pairing for text, or a shape, which any pairing serves.
 */
class ColourUse(
    val what: String,
    val text: Boolean,
    val foreground: (ColorScheme) -> Color,
    val background: (ColorScheme) -> Color,
)

/**
 * Fails unless each of [uses] is a pairing of the table that ThemeContrastTest checks
 * (`ColourPairings`, docs/design-system.md, which colour roles to use) in every scheme of the app's
 * themes: the nine in light, dark and pure black at the three contrast levels, and the pure black
 * rule applied to each dark scheme. A use is a pairing when its two colours are the pairing's
 * foreground and one of its backgrounds, either way round, since contrast is the same both ways.
 */
fun assertColoursArePairings(vararg uses: ColourUse) {
    val failures = schemes.flatMap { (name, scheme) ->
        uses
            .filterNot { use ->
                val colours = setOf(use.foreground(scheme), use.background(scheme))
                ColourPairings.any { pairing ->
                    (!use.text || pairing.minimum >= TEXT_CONTRAST) &&
                        pairing.backgrounds.any {
                            setOf(pairing.foreground(scheme), it(scheme)) == colours
                        }
                }
            }
            .map { "$name: ${it.what}" }
    }
    assertTrue("Not a pairing of the table:\n" + failures.joinToString("\n"), failures.isEmpty())
}

/** Every scheme of the app's own themes, by name. */
private val schemes: List<Pair<String, ColorScheme>> =
    Theme.entries.flatMap { theme ->
        ContrastLevel.entries.flatMap { level ->
            SchemeStyle.entries.map { style ->
                "$theme $level $style" to themeColorScheme(theme, level, style)
            } +
                ("$theme $level dark made pure black" to
                    themeColorScheme(theme, level, SchemeStyle.Dark).pureBlack())
        }
    }

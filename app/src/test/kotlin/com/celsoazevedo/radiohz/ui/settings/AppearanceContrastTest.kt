package com.celsoazevedo.radiohz.ui.settings

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import com.celsoazevedo.radiohz.data.model.Theme
import com.celsoazevedo.radiohz.ui.theme.ContrastLevel
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import com.celsoazevedo.radiohz.ui.theme.contrast
import com.celsoazevedo.radiohz.ui.theme.pureBlack
import com.celsoazevedo.radiohz.ui.theme.themeColorScheme
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The marks of Settings › Appearance's swatches meet WCAG 2.2 AA on the page in every scheme: 3:1
 * for the ring, the tick and the edge, 4.5:1 for the names (docs/quality.md). The page is the
 * frame's surface. The schemes are the nine themes in light, dark and pure black at the three
 * contrast levels, and the pure black rule, which the wallpaper colours use, applied to each dark
 * scheme. The circles' own colours are the themes' colours on show, not marks.
 */
class AppearanceContrastTest {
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

    @Test
    fun theSwatchesMarksStandOutFromThePage() {
        val failures = schemes.flatMap { (name, scheme) ->
            val marks = SwatchMarks(scheme)
            val page = scheme.surface
            listOfNotNull(
                check(name, "the chosen one's ring, on the page", marks.chosen, page, SHAPE),
                check(name, "the chosen one's tick, on its disc", marks.chosen, marks.gap, SHAPE),
                check(name, "the chosen one's name", marks.chosen, page, TEXT),
                check(name, "the others' edge, on the page", marks.edge, page, SHAPE),
                check(name, "the others' names", marks.name, page, TEXT),
            )
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    /** A failure if [mark] on [background] is below [minimum], else null. */
    private fun check(
        scheme: String,
        what: String,
        mark: Color,
        background: Color,
        minimum: Double,
    ): String? {
        val ratio = contrast(mark, background)
        return if (ratio + 1e-9 < minimum) {
            "$scheme: $what: %.2f:1, needs %.1f:1".format(ratio, minimum)
        } else {
            null
        }
    }

    private companion object {
        const val TEXT = 4.5
        const val SHAPE = 3.0
    }
}

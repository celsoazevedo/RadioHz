package com.celsoazevedo.radiohz.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Test

/** The type scale is the one in docs/design-system.md, type. */
class TypeTest {
    @Test
    fun theRolesHaveTheDocumentsSizesAndWeights() {
        val type = RadioHzTypography
        val table =
            listOf(
                Triple("headlineMedium", type.headlineMedium, 28 to FontWeight.Bold),
                Triple("headlineSmall", type.headlineSmall, 24 to FontWeight.Medium),
                Triple("titleLarge", type.titleLarge, 22 to FontWeight.Medium),
                Triple("titleLargeEmphasized", type.titleLargeEmphasized, 22 to FontWeight.Bold),
                Triple("titleMedium", type.titleMedium, 16 to FontWeight.Medium),
                Triple("titleSmall", type.titleSmall, 15 to FontWeight.Medium),
                Triple("bodyLarge", type.bodyLarge, 16 to FontWeight.Normal),
                Triple("bodyMedium", type.bodyMedium, 13 to FontWeight.Normal),
                Triple("bodyMediumEmphasized", type.bodyMediumEmphasized, 13 to FontWeight.Medium),
                Triple("bodySmall", type.bodySmall, 12 to FontWeight.Normal),
                Triple("labelLarge", type.labelLarge, 14 to FontWeight.Medium),
                Triple("labelMedium", type.labelMedium, 12 to FontWeight.Medium),
                Triple("labelSmall", type.labelSmall, 11 to FontWeight.Medium),
                Triple("labelSmallEmphasized", type.labelSmallEmphasized, 11 to FontWeight.Bold),
            )
        table.forEach { (name, style, expected) ->
            assertEquals(name, expected.first.sp, style.fontSize)
            assertEquals(name, expected.second, style.fontWeight)
        }
    }

    /** Now playing's chip on the logo ("LIVE", "REC"): its letters 1 sp apart. */
    @Test
    fun theChipsLabelHasItsLettersOneSpApart() {
        assertEquals(1.sp, RadioHzTypography.labelSmallEmphasized.letterSpacing)
    }

    @Test
    fun everyStyleIsTheSystemFontWithTabularFiguresAndItsOwnDirection() {
        styles(RadioHzTypography).forEach { (name, style) ->
            assertEquals(name, FontFamily.Default, style.fontFamily)
            assertEquals(name, "tnum", style.fontFeatureSettings)
            assertEquals(name, TextDirection.Content, style.textDirection)
        }
    }

    /**
     * Every style fills lines first fit, as by default, never breaks before a mark that may not
     * start a line, breaks Japanese between phrases, and does not hyphenate, so that words stay
     * whole (docs/design-system.md, type).
     */
    @Test
    fun everyStyleBreaksLinesStrictlyBetweenPhrases() {
        styles(RadioHzTypography).forEach { (name, style) ->
            assertEquals(name, LineBreak.Strategy.Simple, style.lineBreak.strategy)
            assertEquals(name, LineBreak.Strictness.Strict, style.lineBreak.strictness)
            assertEquals(name, LineBreak.WordBreak.Phrase, style.lineBreak.wordBreak)
            assertEquals(name, Hyphens.Unspecified, style.hyphens)
        }
    }

    /** Every style of [typography], by name, read from Typography's getters. */
    private fun styles(typography: Typography): List<Pair<String, TextStyle>> =
        Typography::class
            .java
            .methods
            .filter { it.parameterCount == 0 && it.returnType == TextStyle::class.java }
            .map { it.name to it.invoke(typography) as TextStyle }
            .also { assertEquals(30, it.size) }
}

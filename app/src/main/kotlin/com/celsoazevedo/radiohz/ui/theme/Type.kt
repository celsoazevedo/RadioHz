package com.celsoazevedo.radiohz.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/*
 * The app's type: the system font (the app ships none) at its standard weights, 400, 500 and 700,
 * in Material 3's type scale with the design's sizes. Sizes are in sp, so text follows the phone's
 * font size. Every style uses tabular figures, so times, sizes and counts that change in place keep
 * their width, and takes its direction from its own first letter, so a station's Latin name or a
 * format such as "AAC+" reads correctly in a right-to-left layout, as Android's own text does.
 * Every style breaks lines by the strict rules and, in Japanese, between phrases ([LINE_BREAK]).
 *
 * Where each role is used is in docs/design-system.md, type.
 */

private val Default = Typography()

/**
 * How a name, a song or other text from outside the app aligns where it shows at the page's start:
 * at the page's own start edge, on every line. By default a text aligns to the start of its own
 * direction ([TextDirection.Content]), as [TextAlign.Start] does too, so a Latin name that wraps,
 * or fills its row, would stand at the left of a right-to-left page.
 */
internal val startEdge: TextAlign
    @Composable
    @ReadOnlyComposable
    get() =
        if (LocalLayoutDirection.current == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left

private fun style(
    base: TextStyle,
    size: Int,
    lineHeight: Int,
    weight: FontWeight,
    letterSpacing: TextUnit = base.letterSpacing,
) =
    base.copy(
        fontFamily = FontFamily.Default,
        fontSize = size.sp,
        lineHeight = lineHeight.sp,
        fontWeight = weight,
        letterSpacing = letterSpacing,
        fontFeatureSettings = TABULAR_FIGURES,
        textDirection = TextDirection.Content,
        lineBreak = LINE_BREAK,
    )

private fun TextStyle.tabular() =
    copy(
        fontFamily = FontFamily.Default,
        fontFeatureSettings = TABULAR_FIGURES,
        textDirection = TextDirection.Content,
        lineBreak = LINE_BREAK,
    )

/**
 * How lines break, from Android 13: never before a mark that may not start a line, such as Japanese
 * "ー" and small kana (strict), and in Japanese and Korean between phrases where a phrase fits its
 * line, "放送局を | 追加". Lines are filled first fit, as by default: Paragraph's strategy evens out the
 * lines of English text too, and its hyphens, which Compose offers only at Android's full
 * frequency, would break words that fit the next line.
 */
private val LINE_BREAK =
    LineBreak.Simple.copy(
        strictness = LineBreak.Strictness.Strict,
        wordBreak = LineBreak.WordBreak.Phrase,
    )

private const val TABULAR_FIGURES = "tnum"

internal val RadioHzTypography =
    Typography(
        displayLarge = Default.displayLarge.tabular(),
        displayMedium = Default.displayMedium.tabular(),
        displaySmall = Default.displaySmall.tabular(),
        headlineLarge = Default.headlineLarge.tabular(),
        headlineMedium =
            style(Default.headlineMedium, 28, 34, FontWeight.Bold, letterSpacing = (-0.01).em),
        headlineSmall = style(Default.headlineSmall, 24, 30, FontWeight.Medium),
        titleLarge = style(Default.titleLarge, 22, 28, FontWeight.Medium),
        titleMedium = style(Default.titleMedium, 16, 22, FontWeight.Medium),
        titleSmall = style(Default.titleSmall, 15, 20, FontWeight.Medium),
        bodyLarge = Default.bodyLarge.tabular(),
        bodyMedium = style(Default.bodyMedium, 13, 18, FontWeight.Normal),
        bodySmall = Default.bodySmall.tabular(),
        labelLarge = Default.labelLarge.tabular(),
        labelMedium = Default.labelMedium.tabular(),
        labelSmall = style(Default.labelSmall, 11, 15, FontWeight.Medium),
        displayLargeEmphasized = Default.displayLargeEmphasized.tabular(),
        displayMediumEmphasized = Default.displayMediumEmphasized.tabular(),
        displaySmallEmphasized = Default.displaySmallEmphasized.tabular(),
        headlineLargeEmphasized = Default.headlineLargeEmphasized.tabular(),
        headlineMediumEmphasized = Default.headlineMediumEmphasized.tabular(),
        headlineSmallEmphasized = Default.headlineSmallEmphasized.tabular(),
        titleLargeEmphasized = style(Default.titleLargeEmphasized, 22, 28, FontWeight.Bold),
        titleMediumEmphasized = style(Default.titleMediumEmphasized, 16, 22, FontWeight.Bold),
        titleSmallEmphasized = Default.titleSmallEmphasized.tabular(),
        bodyLargeEmphasized = Default.bodyLargeEmphasized.tabular(),
        bodyMediumEmphasized = style(Default.bodyMediumEmphasized, 13, 18, FontWeight.Medium),
        bodySmallEmphasized = Default.bodySmallEmphasized.tabular(),
        labelLargeEmphasized = Default.labelLargeEmphasized.tabular(),
        labelMediumEmphasized = Default.labelMediumEmphasized.tabular(),
        labelSmallEmphasized =
            style(Default.labelSmallEmphasized, 11, 15, FontWeight.Bold, letterSpacing = 1.sp),
    )

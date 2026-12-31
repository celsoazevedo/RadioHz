package com.celsoazevedo.radiohz.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.celsoazevedo.radiohz.ui.alarms.ringingSnoozeColour
import com.celsoazevedo.radiohz.ui.components.menuAccentColour
import com.celsoazevedo.radiohz.ui.components.menuDangerColour
import kotlin.math.max
import kotlin.math.min

/**
 * A foreground colour role on each of its background roles, for [element], and the contrast it
 * needs: [TEXT_CONTRAST] for text, [SHAPE_CONTRAST] for shapes such as icons.
 */
internal class ColourPairing(
    val element: String,
    val minimum: Double,
    val foreground: (ColorScheme) -> Color,
    val backgrounds: List<(ColorScheme) -> Color>,
) {
    /** The contrasts in [scheme] below [minimum], one for each background that falls short. */
    fun shortfalls(scheme: ColorScheme): List<Double> =
        backgrounds.map { contrast(foreground(scheme), it(scheme)) }.filter { it < minimum }
}

/** WCAG 2.2 AA's contrast for text (docs/quality.md). */
internal const val TEXT_CONTRAST = 4.5

/** WCAG 2.2 AA's contrast for shapes that carry meaning, such as icons and controls. */
internal const val SHAPE_CONTRAST = 3.0

private val surfaces: List<(ColorScheme) -> Color> = listOf { it.surface }
private val containers: List<(ColorScheme) -> Color> =
    listOf(
        { it.surfaceContainerLowest },
        { it.surfaceContainerLow },
        { it.surfaceContainer },
        { it.surfaceContainerHigh },
        { it.surfaceContainerHighest },
    )

/**
 * Every colour pairing the screens use, Material's default colours included, and so the only ones a
 * screen may use (docs/design-system.md, which colour roles to use). ThemeContrastTest checks them
 * in every scheme of the app's themes; the wallpaper colours check them in the phone's colours.
 */
internal val ColourPairings: List<ColourPairing> =
    listOf(
        // From the design's audit.
        ColourPairing("body text on page background", TEXT_CONTRAST, { it.onSurface }, surfaces),
        ColourPairing(
            "body text on cards, bars, dialogs, the pane",
            TEXT_CONTRAST,
            { it.onSurface },
            containers,
        ),
        ColourPairing(
            "secondary text on page background",
            TEXT_CONTRAST,
            { it.onSurfaceVariant },
            surfaces,
        ),
        ColourPairing(
            "secondary text on cards and bars, and on Recordings' player panel",
            TEXT_CONTRAST,
            { it.onSurfaceVariant },
            containers,
        ),
        ColourPairing("accent text on page background", TEXT_CONTRAST, { it.primary }, surfaces),
        ColourPairing("accent text on cards", TEXT_CONTRAST, { it.primary }, containers),
        ColourPairing(
            // The design audited onSurface and onSurfaceVariant on the gradient's top; at
            // medium and high contrast that is dark, so text there uses onPrimaryContainer.
            "mini player text, the playing station or session highlighted in its group, " +
                "the Cast sheet's card, its slider, and its Pause the other way round, " +
                "player title and subtitle over the colour gradient",
            TEXT_CONTRAST,
            { it.onPrimaryContainer },
            listOf { it.primaryContainer },
        ),
        ColourPairing(
            "recording text on page background and pane",
            TEXT_CONTRAST,
            { it.error },
            surfaces + containers,
        ),
        ColourPairing(
            // The design had red text on the mini player; at medium and high contrast its
            // container is too dark for that, so the timer sits in a recording-red pill.
            "recording timer and dot in the mini player's pill; the recording in progress card " +
                "in Recordings: its text, record dot and Stop button, and Stop's label, " +
                "the same two the other way round",
            TEXT_CONTRAST,
            { it.onErrorContainer },
            listOf { it.errorContainer },
        ),
        ColourPairing("Stop button label", TEXT_CONTRAST, { it.onError }, listOf { it.error }),
        ColourPairing(
            "selected chip, the selected navigation item's icon in its pill, tonal buttons, " +
                "the mode buttons not selected, the sleep timer's lengths not chosen, " +
                "an item's icon in its tonal circle, the selected row, the choice made in a group, " +
                "a menu's items and the snackbar's text on their fill",
            TEXT_CONTRAST,
            { it.onSecondaryContainer },
            listOf { it.secondaryContainer },
        ),
        ColourPairing(
            "play button icon, selected mode button, playing badge, " +
                "the sleep timer's length chosen, its Start and Done, " +
                "Now playing's live or recording chip",
            TEXT_CONTRAST,
            { it.onPrimary },
            listOf { it.primary },
        ),
        ColourPairing(
            "the ringing alarm's card over the app: its text, icon, Snooze and Keep listening",
            TEXT_CONTRAST,
            { it.onPrimary },
            listOf({ it.primary }, ::ringingSnoozeColour),
        ),
        ColourPairing(
            "Stop on the ringing alarm's card",
            TEXT_CONTRAST,
            { it.primary },
            listOf { it.onPrimary },
        ),
        ColourPairing(
            "hearts, slider, playing line, Play or Pause on Recordings' player panel (shapes)",
            SHAPE_CONTRAST,
            { it.primary },
            surfaces + containers,
        ),
        ColourPairing(
            "outline icons (shapes)",
            SHAPE_CONTRAST,
            { it.onSurfaceVariant },
            surfaces + containers,
        ),
        // Added by the shared components.
        // The edge of a menu's groups and of the snackbar, outline at 30%, is a decorative line,
        // as a card's border is: the fill's tonal step and the shadow part them from what is
        // under them, so it is not a pairing.
        ColourPairing(
            // primary and error fall to about 1.5:1 on secondaryContainer at high contrast, so
            // these take the strongest role of each family that keeps 4.5:1 on it at each level.
            "the app menu's Exit and the snackbar's action, on the menus' fill",
            TEXT_CONTRAST,
            ::menuAccentColour,
            listOf { it.secondaryContainer },
        ),
        ColourPairing(
            "a menu's destructive items, on the menus' fill",
            TEXT_CONTRAST,
            ::menuDangerColour,
            listOf { it.secondaryContainer },
        ),
        ColourPairing(
            "the choice made in a menu, filled in secondary: its text, icon and tick",
            TEXT_CONTRAST,
            { it.onSecondary },
            listOf { it.secondary },
        ),
        ColourPairing(
            "switch thumb and outline, off, on its track (shape)",
            SHAPE_CONTRAST,
            { it.outline },
            listOf { it.surfaceContainerHighest },
        ),
        // Used by Material's own components with their default colours.
        ColourPairing(
            "selected navigation label: the bottom bar, the rail",
            TEXT_CONTRAST,
            { it.secondary },
            listOf({ it.surface }, { it.surfaceContainer }),
        ),
        ColourPairing(
            "outline of a switch that is off, and of a text field, on the page (shapes)",
            SHAPE_CONTRAST,
            { it.outline },
            surfaces,
        ),
        ColourPairing(
            "outline of the time input's fields and of its AM and PM, in a sheet (shapes)",
            SHAPE_CONTRAST,
            { it.outline },
            listOf { it.surfaceContainerLow },
        ),
        ColourPairing(
            "outline of a switch that is off in a group, and the edge of a theme swatch (shapes)",
            SHAPE_CONTRAST,
            { it.outline },
            // An alarm's open card and a window are a step above a group's item.
            listOf({ it.surfaceContainer }, { it.surfaceContainerHigh }),
        ),
        ColourPairing(
            // On a coloured fill the ring's inner line, onSecondary, is the one that stands out.
            "the outer line of the keyboard's focus ring (shape)",
            SHAPE_CONTRAST,
            { it.secondary },
            surfaces + containers,
        ),
    )

/** Whether every pairing the screens use meets its contrast in this scheme. */
internal fun ColorScheme.isReadable(): Boolean = ColourPairings.all {
    it.shortfalls(this).isEmpty()
}

/** The WCAG contrast ratio of two opaque colours. */
internal fun contrast(a: Color, b: Color): Double {
    val la = a.luminance() + 0.05
    val lb = b.luminance() + 0.05
    return max(la, lb) / min(la, lb)
}

package com.celsoazevedo.radiohz.ui.components

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.adaptive.WindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isUnspecified
import androidx.window.core.layout.WindowSizeClass
import com.celsoazevedo.radiohz.ui.theme.Dimens

/** The width classes the layout follows (docs/design-system.md, adaptive layout). */
enum class WidthClass {
    /** Under 600 dp wide. */
    Compact,

    /** 600 to 839 dp wide. */
    Medium,

    /** 840 dp and wider. */
    Expanded,
}

/**
 * The layout of the app's window, which the frame works out once and screens read from
 * [LocalWindowLayout] to lay themselves out: [width] is the width class; [large] is set from 1,200
 * dp wide (Material 3's large width class and wider, which [width] counts as expanded); [short] is
 * set under 480 dp tall (phones held sideways); [tabletop] is set when a foldable is half open with
 * the hinge across, for the player to split at the fold. [pageWidth] is the pages' width beside the
 * rail and the pane, and [rowTextSize] the size of a station row's second line at the user's text
 * size: the frame measures both for its pages ([ProvidePageLayout]); elsewhere they are not known.
 */
@Immutable
data class WindowLayout(
    val width: WidthClass = WidthClass.Compact,
    val large: Boolean = false,
    val short: Boolean = false,
    val tabletop: Boolean = false,
    val pageWidth: Dp = Dp.Unspecified,
    val rowTextSize: Dp = Dp.Unspecified,
) {
    /**
     * Station rows in two columns from medium width, but in one where each of two would be narrower
     * than a station row's least width at the user's text size, as in a window 600 dp wide, so that
     * names keep their words whole and "Playing now" its one line. Where the pages' width is not
     * known, two from medium width.
     */
    val stationColumns: Int
        get() =
            when {
                width == WidthClass.Compact -> 1
                pageWidth.isUnspecified || rowTextSize.isUnspecified -> 2
                pageWidth / 2 < stationRowLeastWidth(rowTextSize) -> 1
                else -> 2
            }

    /**
     * The most favourites tiles across: 3, 4 or 5. The grid shows fewer at large text and more on a
     * short window (ui/favourites/TilesAcross.kt).
     */
    val gridColumns: Int
        get() =
            when (width) {
                WidthClass.Compact -> 3
                WidthClass.Medium -> 4
                WidthClass.Expanded -> 5
            }

    /** The frame shows a rail rather than a bottom bar. */
    val rail: Boolean
        get() = width != WidthClass.Compact || short

    /**
     * The frame keeps Now playing open in a pane on the right, in place of the mini player and the
     * Now playing page: on large windows that are not short. A narrower window would leave the
     * pages too little room beside the pane; a short one, however wide, is too short for it.
     */
    val pane: Boolean
        get() = large && !short

    /**
     * The margin at the start and end of a group of items, a card or a row of shortcuts, inside the
     * page's sides: beside a rail the page's own, so that they start and end in line with the title
     * and the search bar (docs/design-system.md, the shared lines); under a bottom bar less, which
     * leaves a phone's rows more room.
     */
    val groupMargin: Dp
        get() = if (rail) Dimens.pageMargin else 12.dp

    companion object {
        /**
         * The layout for [info], the window's size class and posture. The size class must know the
         * large width class, as currentWindowAdaptiveInfoV2() computes it, or [large] is never set.
         */
        fun of(info: WindowAdaptiveInfo): WindowLayout {
            val sizeClass = info.windowSizeClass
            return WindowLayout(
                width =
                    when {
                        sizeClass.isWidthAtLeastBreakpoint(
                            WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND,
                        ) -> WidthClass.Expanded
                        sizeClass.isWidthAtLeastBreakpoint(
                            WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND,
                        ) -> WidthClass.Medium
                        else -> WidthClass.Compact
                    },
                large =
                    sizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_LARGE_LOWER_BOUND),
                short =
                    !sizeClass.isHeightAtLeastBreakpoint(
                        WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND,
                    ),
                tabletop = info.windowPosture.isTabletop,
            )
        }
    }
}

/** The window's layout, provided by the frame. */
val LocalWindowLayout = staticCompositionLocalOf { WindowLayout() }

/**
 * Gives [content], the frame's pages, the window's layout with the pages' width, as the frame lays
 * them out beside the rail and the pane, and the size of a station row's second line at the user's
 * text size, from which [WindowLayout.stationColumns] works out the columns that keep station rows
 * whole.
 */
@Composable
fun ProvidePageLayout(content: @Composable () -> Unit) {
    BoxWithConstraints {
        val textSize =
            with(LocalDensity.current) { MaterialTheme.typography.bodyMedium.fontSize.toDp() }
        val layout = LocalWindowLayout.current.copy(pageWidth = maxWidth, rowTextSize = textSize)
        CompositionLocalProvider(LocalWindowLayout provides layout, content = content)
    }
}

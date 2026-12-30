package com.celsoazevedo.radiohz.ui.theme

import androidx.compose.ui.unit.dp

/** Measurements used in more than one place, from the design. */
object Dimens {
    /**
     * The margin at the start and end of pages, headers and rows, and beside a rail the one gap
     * between what stands side by side: the rail, the page, its columns, the Now playing pane and
     * the window's edge (docs/design-system.md, the shared lines).
     */
    val pageMargin = 16.dp

    /**
     * The height of a header under the status bar, a page's and the Now playing pane's: its middle
     * is the line their titles, their buttons and the rail's first icon are centred on, and its
     * lower edge the line their content starts at (docs/design-system.md, the shared lines).
     */
    val headerHeight = 56.dp

    /** The space between a row's leading logo or time and its text. */
    val rowGap = 14.dp

    /** The end padding of rows and headers whose last element is an icon button. */
    val iconButtonEnd = 4.dp

    /** A station logo in a station row. */
    val stationRowLogo = 44.dp

    /** A station logo in other rows: history, recordings, the mini player. */
    val listRowLogo = 40.dp

    /** The gap between tiles in the favourites grid. */
    val gridGap = 12.dp

    /** The space under a page's last group, so that it does not end at the edge. */
    val groupsEnd = 16.dp
}

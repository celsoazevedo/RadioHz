package com.celsoazevedo.radiohz.ui.favourites

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.celsoazevedo.radiohz.ui.theme.Dimens

/**
 * The favourites grid's tiles across (docs/features/favourites.md, window sizes), the one rule the
 * grid and reorder mode's rows follow. The tiles share [width], the grid's less its margins; its
 * rows show in [height], the grid's less its padding; a tile's name is [nameSize] in lines
 * [nameLine] apart, as the user's text size makes them.
 * 1. [most] across, the width class's 3, 4 or 5, but fewer where a tile would be narrower than its
 *    least width, [LEAST_TILE_WIDTH] times [nameSize], so that names keep their words whole. Never
 *    fewer than one.
 * 2. Then, where a whole row and the start of the next would not show in [height], as on a phone
 *    held sideways, more across, as many as it takes, but never narrower than that least width:
 *    names come first, and the grid scrolls.
 */
internal fun tilesAcross(most: Int, width: Dp, height: Dp, nameSize: Dp, nameLine: Dp): Int {
    val gap = Dimens.gridGap
    val least = nameSize * LEAST_TILE_WIDTH
    val tile = { across: Int -> (width - gap * (across - 1)) / across }
    val widest = ((width + gap) / (least + gap)).toInt().coerceAtLeast(1)
    var across = minOf(most, widest)
    // A row as tall as its tallest tile: a logo as tall as the tile is wide, a name of two lines,
    // and the 10 dp StationTile puts between and below them.
    while (across < widest && tile(across) + nameLine * 2 + 10.dp + gap + NEXT_ROW > height) {
        across++
    }
    return across
}

/**
 * A tile's least width, in the size of its name: wide enough for an ordinary word, such as
 * "Nowhere", at every text size, and small enough at the default size for a row of tiles and the
 * start of the next to show on a phone held sideways.
 */
private const val LEAST_TILE_WIDTH = 4.2f

/** How much of the next row must show under a whole row: enough to see that the grid goes on. */
private val NEXT_ROW = 8.dp

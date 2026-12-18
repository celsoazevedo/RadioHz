package com.celsoazevedo.radiohz.ui.favourites

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The favourites grid's rule for tiles across (docs/features/favourites.md, window sizes), alone;
 * FavouritesGridTest checks it in the app at each window and text size.
 */
class TilesAcrossTest {
    /** Names 13 dp high in lines 18 dp apart, as at the default text size. */
    private fun across(most: Int, width: Int, height: Int = 1_000, size: Float = 13f) =
        tilesAcross(most, width.dp, height.dp, size.dp, (size * 18f / 13f).dp)

    @Test
    fun aTallWindowAtTheDefaultTextSizeShowsTheMost() {
        assertEquals(3, across(3, 288))
        assertEquals(4, across(4, 488))
        assertEquals(5, across(5, 1_168))
    }

    @Test
    fun largeTextShowsFewerSoThatATileIsNeverNarrowerThanItsLeastWidth() {
        // 25 dp names need tiles of 105 dp: three across 328 dp are 101.3 dp, two 158 dp.
        assertEquals(2, across(3, 328, size = 25f))
        // Three across 368 dp are 114.7 dp.
        assertEquals(3, across(3, 368, size = 25f))
    }

    @Test
    fun neverFewerThanOne() {
        assertEquals(1, across(3, 40, size = 25f))
        assertEquals(1, across(3, 40, height = 50, size = 25f))
    }

    @Test
    fun aShortGridShowsMoreSoThatARowAndTheStartOfTheNextShow() {
        // Seven across 779 dp are 101 dp: a row of 147 dp, the gap and 8 dp of the next fit 175.
        assertEquals(7, across(5, 779, height = 175))
        assertEquals(6, across(5, 779, height = 195))
        assertEquals(5, across(5, 779, height = 220))
    }

    @Test
    fun aShortGridNeverMakesATileNarrowerThanItsLeastWidth() {
        // As many as 54.6 dp tiles allow, eight across 528 dp, however short the grid.
        assertEquals(8, across(4, 528, height = 50))
        // At large text, names come first, and the grid scrolls.
        assertEquals(4, across(4, 528, height = 50, size = 25f))
    }
}

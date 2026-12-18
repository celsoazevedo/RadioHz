package com.celsoazevedo.radiohz.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.ui.format.countryName
import com.celsoazevedo.radiohz.ui.format.flag
import java.util.Locale
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The row of shortcuts (docs/design-system.md, controls; docs/features/stations.md, what it shows):
 * when its shortcuts do not all fit, one is always cut by the row's end, at least [PeekShown] of it
 * showing and at least [PeekHidden] beyond the edge, at any width and text size, right to left at
 * the left edge; when all fit, all show whole.
 */
@RunWith(AndroidJUnit4::class)
class ShortcutRowTest {
    @get:Rule val compose = createComposeRule()

    // The rule, as a pure function.

    @Test
    fun nothingIsWidenedWhenEverythingFitsOrOneIsCutAlready() {
        // 10 + 100 + 8 + 100 = 218: both fit in 300.
        assertEquals(0, peekExtra(listOf(100, 100), 10, 8, 300, 24, 24))
        // The second item runs from 118 to 218, cut by an edge at 150 with 32 showing.
        assertEquals(0, peekExtra(listOf(100, 100), 10, 8, 150, 24, 24))
    }

    @Test
    fun anEdgeInTheGapWidensTheItemsTheFewestPixelsThatCutOne() {
        // The first item ends at 110 and the second starts at 118: an edge at 114 cuts neither.
        val extra = peekExtra(listOf(100, 100), 10, 8, 114, 24, 24)

        // The first then ends 24 past the edge, at 138.
        assertEquals(28, extra)
        assertTrue(cutsOne(listOf(100, 100), 10, 8, 114, 24, 24, extra))
        assertTrue(!cutsOne(listOf(100, 100), 10, 8, 114, 24, 24, extra - 1))
    }

    /** Over many rows of items of any width, and any window: always cut, by the fewest pixels. */
    @Test
    fun everyRowOfItemsThatDoNotFitHasOneCutByTheFewestPixels() {
        val random = Random(7)
        repeat(20_000) {
            val widths = List(random.nextInt(1, 14)) { random.nextInt(50, 900) }
            val start = random.nextInt(0, 60)
            val gap = random.nextInt(0, 40)
            val viewport = random.nextInt(200, 3_000)
            val shown = random.nextInt(1, 90)
            val hidden = random.nextInt(1, 90)
            val extra = peekExtra(widths, start, gap, viewport, shown, hidden)
            val whole = start + widths.sum() + gap * (widths.size - 1)
            val case = "$widths from $start, $gap apart, in $viewport: $extra"
            if (whole <= viewport) {
                assertEquals(case, 0, extra)
            } else {
                assertTrue(case, cutsOne(widths, start, gap, viewport, shown, hidden, extra))
                if (extra > 0) {
                    assertTrue(
                        case,
                        !cutsOne(widths, start, gap, viewport, shown, hidden, extra - 1),
                    )
                }
            }
        }
    }

    // The rule, on screen.

    /**
     * The genres and the longest country names of the home page, at every width from a small phone
     * to a tablet's, at text from 85% to 200%, left to right and right to left.
     */
    @Test
    fun onScreenOneShortcutIsAlwaysCutByTheEdgeAtEveryWidthAndTextSize() {
        val genres =
            listOf(
                "Pop",
                "Rock",
                "News",
                "Talk",
                "Dance",
                "Oldies",
                "Classical",
                "Jazz",
                "Electronic",
                "Country music",
            )
        val countries =
            listOf("GB", "US", "DE", "FR", "BR", "RU", "CN", "GR", "MX", "IT", "ES", "AU", "CA")
                .map(::Country)
        var width by mutableStateOf(320.dp)
        var fontScale by mutableStateOf(1f)
        var direction by mutableStateOf(LayoutDirection.Ltr)
        var shortcuts by mutableStateOf(genres.map { it to null as String? })
        compose.showComponents {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale),
                LocalLayoutDirection provides direction,
            ) {
                Box(Modifier.requiredWidth(width).testTag(ROW)) {
                    ShortcutRow {
                        shortcuts.forEach { (label, leading) ->
                            Shortcut(label, onClick = {}, leading = leading)
                        }
                    }
                }
            }
        }
        val failures = mutableListOf<String>()
        val countryShortcuts = countries.map { countryName(it, Locale.UK) to flag(it) }
        for (set in listOf(genres.map { it to null }, countryShortcuts)) {
            for (scale in listOf(0.85f, 1f, 1.3f, 2f)) {
                for (rtl in listOf(false, true)) {
                    for (dp in 280..1_280 step 13) {
                        shortcuts = set
                        fontScale = scale
                        direction = if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr
                        width = dp.dp
                        compose.waitForIdle()
                        cutAtTheEnd(rtl)?.let { failures += "$dp dp at $scale, rtl $rtl: $it" }
                    }
                }
            }
        }
        assertEquals(failures.joinToString("\n"), emptyList<String>(), failures)
    }

    /**
     * Null when one shortcut on screen is cut by the row's end, or all show whole; otherwise what
     * is wrong.
     */
    private fun cutAtTheEnd(rightToLeft: Boolean): String? {
        val row = compose.onNodeWithTag(ROW).getUnclippedBoundsInRoot()
        val items =
            compose
                .onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag(ROW)))
                .fetchSemanticsNodes()
                .indices
                .map {
                    compose
                        .onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag(ROW)))[it]
                        .getUnclippedBoundsInRoot()
                }
        // Each item's place from the row's end: its start and end, measured inwards from it.
        val fromEnd = items.map {
            if (rightToLeft) (it.right - row.left) to (it.left - row.left)
            else (row.right - it.left) to (row.right - it.right)
        }
        if (fromEnd.all { (_, end) -> end >= 0.dp }) return null
        val cut = fromEnd.any { (start, end) ->
            start >= PeekShown - TOLERANCE && end <= -PeekHidden + TOLERANCE
        }
        return if (cut) null else "none cut by the end: ${fromEnd.map { it.first to it.second }}"
    }

    /** Whether, with each item [extra] wider, one is cut as [peekExtra] promises. */
    private fun cutsOne(
        widths: List<Int>,
        start: Int,
        gap: Int,
        viewport: Int,
        shown: Int,
        hidden: Int,
        extra: Int,
    ): Boolean {
        var left = start
        return widths.any { width ->
            val right = left + width + extra
            val cut = left <= viewport - shown && right >= viewport + hidden
            left = right + gap
            cut
        }
    }

    private companion object {
        const val ROW = "row"

        /** A pixel at the densities the tests run at, against rounding to whole pixels. */
        val TOLERANCE: Dp = 1.dp
    }
}

package com.celsoazevedo.radiohz.ui.components

import com.celsoazevedo.radiohz.ui.components.GroupPlace.Alone
import com.celsoazevedo.radiohz.ui.components.GroupPlace.First
import com.celsoazevedo.radiohz.ui.components.GroupPlace.Last
import com.celsoazevedo.radiohz.ui.components.GroupPlace.Middle
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * An item's place in its group (docs/design-system.md, groups), from its index and the group's size
 * alone, in one column and in several.
 */
class GroupPlaceTest {
    @Test
    fun inOneColumnTheFirstAndTheLastAreTheEnds() {
        assertEquals(listOf(Alone), List(1) { GroupPlace.of(it, 1) })
        assertEquals(listOf(First, Last), List(2) { GroupPlace.of(it, 2) })
        assertEquals(listOf(First, Middle, Middle, Last), List(4) { GroupPlace.of(it, 4) })
    }

    @Test
    fun fromWhetherItIsFirstAndLast() {
        assertEquals(Alone, GroupPlace.of(first = true, last = true))
        assertEquals(First, GroupPlace.of(first = true, last = false))
        assertEquals(Middle, GroupPlace.of(first = false, last = false))
        assertEquals(Last, GroupPlace.of(first = false, last = true))
    }

    @Test
    fun inColumnsEachColumnIsAGroup() {
        // Row by row: 0 1 / 2 3 / 4 5.
        assertEquals(
            listOf(First, First, Middle, Middle, Last, Last),
            List(6) { GroupPlace.inColumns(it, 6, 2) },
        )
        // A shorter last row: 0 1 / 2 3 / 4, so 3 has no item under it.
        assertEquals(
            listOf(First, First, Middle, Last, Last),
            List(5) { GroupPlace.inColumns(it, 5, 2) },
        )
        // One row: each alone in its column.
        assertEquals(listOf(Alone, Alone), List(2) { GroupPlace.inColumns(it, 2, 2) })
        assertEquals(listOf(Alone), List(1) { GroupPlace.inColumns(it, 1, 2) })
    }

    @Test
    fun inOneColumnInColumnsIsTheSame() {
        for (count in 1..5) {
            assertEquals(
                List(count) { GroupPlace.of(it, count) },
                List(count) { GroupPlace.inColumns(it, count, 1) },
            )
        }
    }
}

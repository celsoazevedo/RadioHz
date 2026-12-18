package com.celsoazevedo.radiohz.ui.history

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Whether a row ends its day's group (docs/features/history.md, Listening), from the row and the
 * one after it alone, a row not loaded yet being null.
 */
class HistoryGroupsTest {
    /** Each row's day, null where the row is not loaded; whether each ends its day. */
    private fun ends(vararg days: String?): List<Boolean> =
        days.indices.map { index -> endsDay(index, days.size, { days[it] }) { it } }

    @Test
    fun aRowEndsItsDayWhenTheNextIsFromAnotherDayOrThereIsNone() {
        assertEquals(
            listOf(false, true, false, false, true),
            ends("Today", "Today", "Yesterday", "Yesterday", "Yesterday"),
        )
        assertEquals(listOf(true), ends("Today"))
        assertEquals(listOf(true, true, true), ends("Today", "Yesterday", "8 December"))
    }

    @Test
    fun aRowWhoseNextIsNotLoadedDoesNotEndItsDay() {
        assertEquals(listOf(false, false, true), ends("Today", null, "Yesterday"))
        assertEquals(listOf(false, false), ends("Today", null))
    }

    @Test
    fun aRowNotLoadedEndsNothing() {
        assertEquals(listOf(false, false), ends(null, null))
        assertEquals(listOf(false, true), ends(null, "Today"))
    }

    @Test
    fun itReadsOnlyTheRowAndTheOneAfter() {
        val read = mutableListOf<Int>()
        val days = List(100) { "Today" }
        endsDay(
            40,
            days.size,
            {
                read += it
                days[it]
            },
        ) {
            it
        }
        assertEquals(listOf(40, 41), read)
    }
}

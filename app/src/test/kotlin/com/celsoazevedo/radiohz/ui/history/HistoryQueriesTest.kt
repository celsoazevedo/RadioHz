package com.celsoazevedo.radiohz.ui.history

import com.celsoazevedo.radiohz.data.db.HistoryDao
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Each of [HistoryQueries] is found in its own paged list's query alone, as the database is sent
 * it, so that the tests that count a list's reads count that list's and no other's.
 */
class HistoryQueriesTest {
    @Test
    fun eachListIsToldByItsOwnQuery() {
        val sent =
            mapOf(
                    "sessions" to HistoryDao.SESSIONS,
                    "tracks" to HistoryDao.TRACKS,
                    "a station's tracks" to HistoryDao.STATION_TRACKS,
                    "a session's songs" to HistoryDao.SESSION_TRACKS,
                )
                .mapValues { (_, query) -> query.replace(Regex(":\\w+"), "?") }

        fun found(marker: String) = sent.filterValues { marker in it }.keys

        assertEquals(setOf("sessions"), found(HistoryQueries.SESSIONS))
        assertEquals(setOf("tracks"), found(HistoryQueries.TRACKS))
        assertEquals(setOf("a session's songs"), found(HistoryQueries.SESSION_TRACKS))
    }
}

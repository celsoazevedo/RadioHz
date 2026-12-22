package com.celsoazevedo.radiohz.data.db

import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.image.LogoDao
import com.celsoazevedo.radiohz.data.inMemoryDatabase
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/quality.md, performance, and docs/testing.md, scale: every query a screen reads, every query
 * that runs over a whole table, and the look-ups the player's history writes make, as the DAOs run
 * them, over 100,000 tracks, 10,000 sessions, 5,000 favourites, 10,000 stations, 200 of them edited
 * by the user, 10,000 logos and 13,100 Icecast entries. Each must use its index and read one page
 * or a bounded set, or say which table it reads whole and when; checked by query plan, not by
 * stopwatch. Paged queries are run the way Room's paging source runs them: wrapped in `LIMIT` and
 * `OFFSET` for a page, and in `COUNT(*)` for the size, which it reads again on the first load after
 * every change to a table the query reads (LimitOffsetPagingSource.kt, RoomPagingUtil.kt).
 */
@RunWith(AndroidJUnit4::class)
class QueryPlanTest {
    private val database = inMemoryDatabase()
    private val db = database.openHelper.writableDatabase

    @Before
    fun fillToScale() {
        db.execSQL(
            "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < $STATIONS) " +
                "INSERT INTO stations SELECT printf('00000000-0000-4000-8000-%012d', i), " +
                "'Station ' || i, 'https://stream.example/' || i, '', '', " +
                "'https://logo.example/' || i, '', '', '', '', 0, 0, " +
                "CASE i % 100 WHEN 0 THEN 'own' WHEN 1 THEN 'icecast' " +
                "ELSE 'radio_browser' END FROM n",
        )
        // Every 50th station edited, many more than a user edits by hand.
        db.execSQL(
            "WITH RECURSIVE n(i) AS (SELECT 50 UNION ALL SELECT i + 50 FROM n " +
                "WHERE i < $STATIONS) " +
                "INSERT INTO station_edits SELECT printf('00000000-0000-4000-8000-%012d', i), " +
                "'Mine ' || i, NULL, NULL FROM n",
        )
        db.execSQL(
            "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < $FAVOURITES)" +
                " INSERT INTO favourites SELECT printf('00000000-0000-4000-8000-%012d', i), " +
                "i - 1, i * 1000, CASE WHEN i % 3 = 0 THEN NULL ELSE i * 2000 END FROM n",
        )
        db.execSQL(
            "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < $SESSIONS) " +
                "INSERT INTO sessions SELECT i, printf('00000000-0000-4000-8000-%012d', " +
                "(i % $STATIONS) + 1), i * 60000, i * 60000 + 30000, i * 60000 + 30000, 1 FROM n",
        )
        db.execSQL(
            "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < $TRACKS) " +
                "INSERT INTO tracks SELECT i, printf('00000000-0000-4000-8000-%012d', " +
                "(i % $STATIONS) + 1), (i % $SESSIONS) + 1, i * 1000, 'Song ' || i, NULL, NULL " +
                "FROM n",
        )
        db.execSQL("INSERT INTO lists VALUES (1, 'list', 0, 0, 50)")
        db.execSQL(
            "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < 1000) " +
                "INSERT INTO list_entries SELECT 1, i, printf('00000000-0000-4000-8000-%012d', i) " +
                "FROM n",
        )
        db.execSQL(
            "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < 100) " +
                "INSERT INTO recordings SELECT i, printf('00000000-0000-4000-8000-%012d', i), " +
                "i * 1000, 60000, 1000000, 'mp3', 'content://media/' || i, i || '.mp3', 0, " +
                "'phone', 'external_primary', NULL FROM n",
        )
        // The Icecast directory's list, as many entries with a stream address as it has.
        db.execSQL(
            "WITH RECURSIVE n(i) AS (SELECT 0 UNION ALL SELECT i + 1 FROM n WHERE i < $ICECAST) " +
                "INSERT INTO icecast_entries SELECT i, " +
                "printf('00000000-0000-3000-8000-%012d', i), 'Station ' || i, " +
                "'https://icecast.example/' || i, '', 'MP3', 128 FROM n",
        )
        // Many more alarms than a user makes by hand.
        db.execSQL(
            "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < 50) " +
                "INSERT INTO alarms SELECT i, printf('00000000-0000-4000-8000-%012d', i), " +
                "i % 24, 0, 0, 1, 60, 10, NULL, 30, 0, NULL, 0, i * 1000 FROM n",
        )
        // Every station's logo, about 15 KB each, and every tenth a failure record.
        db.execSQL(
            "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < $STATIONS) " +
                "INSERT INTO logos SELECT 'https://logo.example/' || i, " +
                "CASE WHEN i % 10 = 0 THEN 0 ELSE 15000 END, i * 1000, " +
                "CASE WHEN i % 10 = 0 THEN i * 1000 ELSE NULL END FROM n",
        )
        assertEquals(TRACKS.toString(), single("SELECT COUNT(*) FROM tracks"))
    }

    @After fun close() = database.close()

    // Station lists.

    @Test
    fun aCachedListIsReadAPageAtATimeInOrder() {
        assertPaged(StationDao.LIST_STATIONS, arrayOf("list"), "sqlite_autoindex_list_entries_1")
        assertPlan(
            "${StationDao.LIST_STATIONS} LIMIT 8",
            "list",
            uses = listOf("sqlite_autoindex_list_entries_1", "index_lists_key"),
        )
    }

    /**
     * The lists only a search asks for are found by reading every list's key: a table of one row
     * per list kept, read whole only at start-up and by Delete history.
     */
    @Test
    fun theSearchesAreFoundByReadingTheListsAlone() {
        val searches = "DELETE FROM lists WHERE ${StationDao.SEARCHES}"
        assertPlan(searches, uses = emptyList(), scans = setOf("lists"))
    }

    /** Whether a station is in a cached list, before its next page is fetched, by their index. */
    @Test
    fun aStationIsFoundInACachedListByTheirIndex() {
        assertPlan(
            StationDao.IN_LIST,
            "list",
            "00000000-0000-4000-8000-000000000001",
            uses = listOf("index_list_entries_list_id_station_id", "index_lists_key"),
        )
    }

    /**
     * The stations a search looks through on the phone: the saved ones through the index on their
     * source, each edit by its key; and the stations the user gave a name, from the edits, read
     * whole, a bounded set made by hand, each station by its key.
     */
    @Test
    fun theStationsASearchLooksThroughAreTheSavedByIndexAndTheEdited() {
        assertPlan(
            StationDao.SEARCHED_STATIONS,
            uses =
                listOf(
                    "index_stations_source",
                    "sqlite_autoindex_station_edits_1",
                    "sqlite_autoindex_stations_1",
                ),
            scans = setOf("ed"),
        )
    }

    /** A station as shown, and as its source has it with its edit, is one look-up of each key. */
    @Test
    fun aStationIsReadWithItsEditByTheirKeys() {
        val station = "00000000-0000-4000-8000-000000000050"
        for (sql in
            listOf(
                "SELECT ${StationDao.SHOWN} FROM stations s ${StationDao.EDITS} WHERE s.id = ?",
                StationDao.EDITED_STATION,
            )) {
            assertPlan(
                sql,
                station,
                uses = listOf("sqlite_autoindex_stations_1", "sqlite_autoindex_station_edits_1"),
            )
        }
    }

    /**
     * The logos from the phone in use, read at start-up and after an import: the stations the user
     * added through the index on their source, and the edits whole, a bounded set.
     */
    @Test
    fun theLogosInUseAreTheUsersStationsByIndexAndTheEdits() {
        assertPlan(
            StationDao.KEPT_FAVICONS,
            uses = listOf("index_stations_source"),
            scans = setOf("station_edits"),
        )
    }

    /** The stations the user added are found through the index on their source. */
    @Test
    fun theUsersStationsAreReadThroughTheirIndex() {
        assertPlan(StationDao.OWN_STATIONS, uses = listOf("index_stations_source"), sortsAll = true)
    }

    /**
     * The stations at an address, on Save of a station the user adds: theirs through the index on
     * the source, and the favourites' each by key; only those, a bounded set, are read and sorted.
     */
    @Test
    fun theStationsAtAnAddressAreTheUsersAndTheFavouritesByIndex() {
        assertPlan(
            StationDao.OWN_OR_FAVOURITE_AT,
            "https://a.example/live",
            "x",
            uses = listOf("index_stations_source", "sqlite_autoindex_stations_1"),
            scans = setOf("f"),
            sortsAll = true,
        )
    }

    /**
     * A search's rows, paged as Room pages them: the cached list read through its key, after the
     * saved stations that match, each found by its key, and before the Icecast entries that match,
     * found through the text index, each read by its row ID, and the entries a station shown plays
     * from, each found through the index on their address; only the saved stations and the Icecast
     * entries that match, bounded sets, are sorted, and no table is read whole, for a page or for
     * the count.
     */
    @Test
    fun aSearchReadsItsListThroughItsKeyBetweenTheSavedStationsAndTheIcecastEntries() {
        val saved =
            listOf(100, 200, 301).map { "00000000-0000-4000-8000-%012d".format(Locale.ROOT, it) }
        val sql =
            StationDao.SEARCH_STATIONS.replace(":saved", saved.joinToString { "'$it'" })
                .replace(":order", "'${saved.joinToString(",")}'")
                .replace(":key", "'list'")
                .replace(":words", "'\"station*\"'")
                .replace(":firstPageFailed", "0")
        for (query in
            listOf("SELECT * FROM ( $sql ) LIMIT 50 OFFSET 100", "SELECT COUNT(*) FROM ( $sql )")) {
            val plan = plan(query)
            val report = "Query: $query\nPlan:\n  ${plan.joinToString("\n  ")}"
            listOf(
                    "INDEX sqlite_autoindex_list_entries_1",
                    "INDEX index_lists_key",
                    "INDEX sqlite_autoindex_stations_1",
                    "SCAN icecast_search VIRTUAL TABLE",
                    "SEARCH i USING INTEGER PRIMARY KEY",
                    "INDEX index_icecast_entries_url",
                    "INDEX sqlite_autoindex_station_edits_1",
                )
                .forEach {
                    assertTrue("Expected $it.\n$report", plan.any { line -> line.contains(it) })
                }
            assertTrue("A table is read whole.\n$report", plan.none { WHOLE_SCAN.matches(it) })
            val sorts = plan.withIndex().filter { it.value.contains("TEMP B-TREE") }
            val parts = plan.withIndex().filter { it.value == "RIGHT" }.map { it.index }
            assertEquals(report, 2, sorts.size)
            assertEquals(report, 2, parts.size)
            assertTrue(
                "The list's rows are sorted after reading.\n$report",
                sorts.first().index < parts.first() && sorts.last().index > parts.last(),
            )
        }
    }

    /** Playing or favouriting an Icecast entry copies it, found by its index on the ID. */
    @Test
    fun anIcecastEntryIsCopiedByItsIndex() {
        assertPlan(
            StationDao.COPY_ICECAST_ENTRY,
            "00000000-0000-4000-8000-000000000001",
            uses = listOf("index_icecast_entries_id"),
        )
    }

    /**
     * An update refreshes the Icecast copies, found through the index on the source, each looking
     * its entry up by its index on the ID.
     */
    @Test
    fun theIcecastCopiesAreRefreshedByIndex() {
        assertPlan(
            IcecastDao.REFRESH_COPIES,
            uses = listOf("index_stations_source", "index_icecast_entries_id"),
        )
    }

    /** The favourites re-check finds radio-browser's favourites in "Your order" by index. */
    @Test
    fun theReCheckReadsFavouritesInYourOrderAndEachStationByKey() {
        assertPlan(
            FavouriteDao.RADIO_BROWSER_IDS_IN_YOUR_ORDER,
            uses = listOf("index_favourites_position", "sqlite_autoindex_stations_1"),
        )
    }

    /**
     * The sweep reads every station once, and looks each one up in every table that refers to it.
     */
    @Test
    fun deletingUnusedStationsLooksEachUpByIndex() {
        assertPlan(
            StationDao.DELETE_UNUSED_STATIONS,
            "00000000-0000-4000-8000-000000000001",
            uses =
                listOf(
                    "index_list_entries_station_id",
                    "sqlite_autoindex_station_edits_1",
                    "sqlite_autoindex_favourites_1",
                    "index_sessions_station_id_started_at",
                    "index_tracks_station_id_played_at",
                    "index_recordings_station_id",
                    "index_alarms_station_id",
                ),
            scans = setOf("stations"),
        )
    }

    /** The sweep of one station, as a favourite or a recording goes, reads no table whole. */
    @Test
    fun deletingOneStationIfUnusedLooksItUpByIndex() {
        assertPlan(
            StationDao.DELETE_STATION_IF_UNUSED,
            "00000000-0000-4000-8000-000000000001",
            "00000000-0000-4000-8000-000000000002",
            uses =
                listOf(
                    "sqlite_autoindex_stations_1",
                    "index_list_entries_station_id",
                    "sqlite_autoindex_station_edits_1",
                    "sqlite_autoindex_favourites_1",
                    "index_sessions_station_id_started_at",
                    "index_tracks_station_id_played_at",
                    "index_recordings_station_id",
                    "index_alarms_station_id",
                ),
        )
    }

    // Favourites: one list, each sort but Name by its index; only ties are sorted again.

    @Test
    fun favouritesInYourOrderUseTheirIndex() {
        assertPlan(
            FavouriteDao.FAVOURITES_IN_YOUR_ORDER,
            uses = listOf("index_favourites_position"),
        )
    }

    /**
     * No index may hold the Name order, which follows the language (StationEntity), so every
     * favourite is read and sorted, each station looked up by its key: the 5,000 favourites here,
     * never the 10,000 stations.
     */
    @Test
    fun favouritesByNameReadEveryFavouriteAndLookUpEachStation() {
        for (sql in
            listOf(
                FavouriteDao.FAVOURITES_BY_NAME,
                "SELECT s.id FROM ${FavouriteDao.BY_NAME_FROM}",
            )) {
            assertPlan(
                sql,
                uses = listOf("sqlite_autoindex_stations_1"),
                scans = setOf("f"),
                sortsAll = true,
            )
        }
    }

    /** The alarms, a few the user made, are read whole and sorted, each station found by key. */
    @Test
    fun theAlarmsAreReadWholeAndLookUpEachStation() {
        assertPlan(
            AlarmDao.ALARMS,
            uses = listOf("sqlite_autoindex_stations_1"),
            scans = setOf("a"),
            sortsAll = true,
        )
    }

    @Test
    fun favouritesRecentlyPlayedUseTheirIndex() {
        assertPlan(
            FavouriteDao.FAVOURITES_RECENTLY_PLAYED,
            uses = listOf("index_favourites_played_at"),
            sortsTies = true,
        )
    }

    @Test
    fun favouritesRecentlyAddedUseTheirIndex() {
        assertPlan(
            FavouriteDao.FAVOURITES_RECENTLY_ADDED,
            uses = listOf("index_favourites_added_at"),
            sortsTies = true,
        )
    }

    @Test
    fun theNextPlaceInYourOrderIsReadFromItsIndex() {
        assertPlan(
            "SELECT COALESCE((SELECT MAX(position) FROM favourites) + 1, 0)",
            uses = listOf("index_favourites_position"),
        )
    }

    /**
     * Deleting sessions: each favourite's last-played time takes its station's latest session left
     * from their index. Delete history reads every favourite, a set the user made by hand; Keep
     * history finds those before its cutoff, and a selection those of its stations, by index.
     */
    @Test
    fun aLastPlayedTimeIsTakenFromTheLatestSessionLeftByIndex() {
        val sessions = "index_sessions_station_id_started_at"
        val all = FavouriteDao.PLAYED_AT_LEFT
        assertPlan(all, uses = listOf(sessions), scans = setOf("favourites"))
        assertPlan(
            "${FavouriteDao.PLAYED_AT_LEFT} WHERE played_at < ?",
            1_000_000L,
            uses = listOf("index_favourites_played_at", sessions),
        )
        assertPlan(
            "${FavouriteDao.PLAYED_AT_LEFT} WHERE station_id IN (?, ?)",
            "00000000-0000-4000-8000-000000000007",
            "00000000-0000-4000-8000-000000000008",
            uses = listOf(sessions),
        )
    }

    // History.

    @Test
    fun sessionsWithTheirSongCountsAreReadAPageAtATime() {
        assertPaged(
            HistoryDao.SESSIONS,
            emptyArray(),
            "index_sessions_started_at",
            "index_tracks_session_id_played_at",
        )
    }

    @Test
    fun tracksAreReadAPageAtATime() {
        assertPaged(HistoryDao.TRACKS, emptyArray(), "index_tracks_played_at")
    }

    /**
     * A page near the end of Tracks has the plan of the first page: a plan cannot show the offset.
     * SQLite reaches it by stepping through every index entry before it, so this page walks 99,950
     * entries of the index to return 50. Room's paging source pages by offset, so the cost of a
     * page grows with how far down the list it is.
     */
    @Test
    fun aDeepPageOfTracksWalksTheIndexUpToItsOffset() {
        val deep = "SELECT * FROM ( ${HistoryDao.TRACKS} ) LIMIT 50 OFFSET 99950"

        assertPlan(deep, uses = listOf("index_tracks_played_at"))
        assertEquals(
            plan("SELECT * FROM ( ${HistoryDao.TRACKS} ) LIMIT 50 OFFSET 100"),
            plan(deep),
        )
    }

    @Test
    fun oneStationsTracksAreReadAPageAtATime() {
        assertPaged(
            HistoryDao.STATION_TRACKS,
            arrayOf("00000000-0000-4000-8000-000000000007"),
            "index_tracks_station_id_played_at",
        )
    }

    @Test
    fun oneSessionsTracksAreReadAPageAtATime() {
        assertPaged(HistoryDao.SESSION_TRACKS, arrayOf(7L), "index_tracks_session_id_played_at")
    }

    @Test
    fun aStationsLastSessionAndLastTrackAreOneIndexLookUp() {
        val station = "00000000-0000-4000-8000-000000000007"
        assertPlan(
            HistoryDao.LAST_SESSION,
            station,
            uses = listOf("index_sessions_station_id_started_at"),
        )
        assertPlan(
            HistoryDao.LAST_TRACK,
            station,
            uses = listOf("index_tracks_station_id_played_at"),
        )
    }

    // Recordings and backup.

    @Test
    fun recordingsAreReadNewestFirstByTheirIndex() {
        assertPlan(RecordingDao.RECORDINGS, uses = listOf("index_recordings_started_at"))
    }

    /**
     * What is learned of each station's recordings is read whole, once, as the recorder is built: a
     * row for each station whose format changed or which was told of, never more than the stations
     * recorded.
     */
    @Test
    fun theConversionsAreReadWholeOnlyTheirTable() {
        assertPlan(
            RecordingDao.CONVERSIONS,
            uses = emptyList(),
            scans = setOf("station_conversions"),
        )
    }

    @Test
    fun backupReadsStationsInPagesByKeyAndChecksEachByIndex() {
        // After, then whether stations the user added, favourites, history, tracks, edits and
        // alarms go, then the page's size: SQLite numbers the parameters as they first come.
        assertPlan(
            BackupDao.STATIONS_TO_BACK_UP,
            "",
            1,
            1,
            1,
            1,
            1,
            1,
            500,
            uses =
                listOf(
                    "sqlite_autoindex_stations_1",
                    "sqlite_autoindex_favourites_1",
                    "index_sessions_station_id_started_at",
                    "index_tracks_station_id_played_at",
                    "sqlite_autoindex_station_edits_1",
                    "index_alarms_station_id",
                ),
        )
    }

    /** The user's edits in pages by their key. */
    @Test
    fun backupReadsTheEditsInPagesByKey() {
        assertPlan(
            BackupDao.STATION_EDITS_TO_BACK_UP,
            "",
            500,
            uses = listOf("sqlite_autoindex_station_edits_1"),
        )
    }

    /**
     * Read whole once as an export starts, for its progress: every station, each checked by index
     * as when the stations are read; and the counts of the other types, those the user added by the
     * index on their source, for the export's progress and the Export backup page.
     */
    @Test
    fun backupCountsItsRecordsOnceAsItStarts() {
        assertPlan(
            BackupDao.STATIONS_COUNT,
            1,
            1,
            1,
            1,
            1,
            1,
            uses =
                listOf(
                    "sqlite_autoindex_favourites_1",
                    "index_sessions_station_id_started_at",
                    "index_tracks_station_id_played_at",
                    "sqlite_autoindex_station_edits_1",
                    "index_alarms_station_id",
                ),
            scans = setOf("stations"),
        )
        assertPlan(
            BackupDao.COUNTS,
            uses = listOf("index_stations_source"),
            scans = setOf("favourites", "sessions", "tracks", "station_edits", "alarms"),
        )
    }

    /** Favourites in pages of "Your order", sorting only those that share a place. */
    @Test
    fun backupReadsFavouritesInPagesInTheirOrder() {
        assertPlan(
            BackupDao.FAVOURITES_TO_BACK_UP,
            2_500,
            "",
            500,
            uses = listOf("index_favourites_position"),
            sortsTies = true,
        )
    }

    // The logo store.

    @Test
    fun aLogoIsReadAndMarkedUsedByItsKey() {
        val logo = "https://logo.example/7"
        assertPlan("SELECT * FROM logos WHERE url = ?", logo, uses = listOf(LOGO_KEY))
        assertPlan("UPDATE logos SET used_at = 0 WHERE url = ?", logo, uses = listOf(LOGO_KEY))
    }

    /**
     * After a logo is stored, when the store may be over its limit: the least recently used walk
     * their index and stop at the page, each checked against the favourites' logo addresses, a list
     * made once from the favourites' key index.
     */
    @Test
    fun theLogosTheLimitMayRemoveAreReadAPageAtATime() {
        assertPlan(LogoDao.EVICTABLE, 50, uses = listOf("index_logos_used_at") + FAVOURITE_LOGOS)
    }

    /**
     * Read whole, each at a time that is rare or chosen: what the limit counts, only once the store
     * as a whole may be over the limit; the space used, for Settings and once per process for the
     * store; what Clear cache removes; and the start-up pass's records and failure records.
     */
    @Test
    fun theLogoQueriesThatReadTheWholeTableReadOnlyIt() {
        assertPlan(LogoDao.EVICTABLE_BYTES, uses = FAVOURITE_LOGOS, scans = setOf("logos"))
        assertPlan(LogoDao.USED_BYTES, uses = emptyList(), scans = setOf("logos"))
        assertPlan(LogoDao.CLEARABLE, uses = FAVOURITE_LOGOS, scans = setOf("logos"))
        assertPlan(LogoDao.STORED, uses = emptyList(), scans = setOf("logos"))
        assertPlan(LogoDao.DELETE_PAST_FAILURES, 0, 0, uses = emptyList(), scans = setOf("logos"))
    }

    /**
     * Fails unless the plan of [sql], with [args] bound, uses every one of [uses], reads no table
     * whole except those in [scans], and sorts nothing; with [sortsTies], it may sort the rows that
     * tie on the indexed order ("RIGHT PART OF ORDER BY"), and with [sortsAll], every row it reads.
     */
    private fun assertPlan(
        sql: String,
        vararg args: Any,
        uses: List<String>,
        scans: Set<String> = emptySet(),
        sortsTies: Boolean = false,
        sortsAll: Boolean = false,
    ) {
        val plan = plan(sql, *args)
        val report = "Query: $sql\nPlan:\n  ${plan.joinToString("\n  ")}"
        uses.forEach { index ->
            assertTrue(
                "Expected index $index.\n$report",
                plan.any { Regex("INDEX $index\\b").containsMatchIn(it) },
            )
        }
        val scanned = plan.mapNotNull { WHOLE_SCAN.matchEntire(it)?.groupValues?.get(1) }
        assertTrue("A table is read whole.\n$report", scans.containsAll(scanned))
        val sorts = plan.filter { it.contains("TEMP B-TREE") }
        assertTrue(
            "Rows are sorted after reading.\n$report",
            sorts.all { sortsAll || sortsTies && it.contains("RIGHT PART OF ORDER BY") },
        )
    }

    /**
     * A paged query as Room's paging source runs it: a page of 50 uses [indexes] and sorts nothing;
     * the count may walk a whole index, but never reads a table.
     */
    private fun assertPaged(sql: String, args: Array<Any>, vararg indexes: String) {
        assertPlan("SELECT * FROM ( $sql ) LIMIT 50 OFFSET 100", *args, uses = indexes.toList())
        val count = plan("SELECT COUNT(*) FROM ( $sql )", *args)
        assertTrue(
            "The count reads a table.\n  ${count.joinToString("\n  ")}",
            count.none { WHOLE_SCAN.matches(it) },
        )
    }

    private fun plan(sql: String, vararg args: Any): List<String> = buildList {
        db.query(SimpleSQLiteQuery("EXPLAIN QUERY PLAN $sql", args)).use {
            while (it.moveToNext()) add(it.getString(it.getColumnIndexOrThrow("detail")))
        }
    }

    private fun single(sql: String): String =
        db.query(sql).use {
            it.moveToFirst()
            it.getString(0)
        }

    private companion object {
        const val STATIONS = 10_000
        const val FAVOURITES = 5_000
        const val SESSIONS = 10_000
        const val TRACKS = 100_000
        const val ICECAST = 13_100

        const val LOGO_KEY = "sqlite_autoindex_logos_1"

        /** The favourites' logo addresses: their key index, and each station by its key. */
        val FAVOURITE_LOGOS = listOf("sqlite_autoindex_favourites_1", "sqlite_autoindex_stations_1")

        /** A plan line that reads a whole table without an index, such as "SCAN t". */
        val WHOLE_SCAN = Regex("""SCAN (\w+)""")
    }
}

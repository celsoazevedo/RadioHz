package com.celsoazevedo.radiohz.data.db

import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.rules.SourceTree
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The database schema is a frozen contract (docs/architecture.md). These tests check that the
 * exported schema matches the database, that it has not changed, that the indexes the scale rules
 * rely on serve the queries the screens make, and what the foreign keys guarantee and refuse
 * (docs/data.md, schema).
 */
@RunWith(AndroidJUnit4::class)
class SchemaTest {
    private val database =
        Room.inMemoryDatabaseBuilder(
                ApplicationProvider.getApplicationContext(),
                RadioHzDatabase::class.java,
            )
            .allowMainThreadQueries()
            .build()

    private val db: SupportSQLiteDatabase = database.openHelper.writableDatabase

    @After
    fun close() {
        database.close()
    }

    @Test
    fun anInMemoryDatabaseHasEveryTable() {
        assertEquals(EXPORTED_TABLES.keys, appTables().keys)
    }

    /** The checked-in schema file is what the database class creates, statement by statement. */
    @Test
    fun exportedSchemaMatchesTheDatabase() {
        assertEquals(EXPORTED_TABLES, appTables())
        assertEquals(EXPORTED_INDEXES, appIndexes())
        assertEquals(EXPORTED_HASH, single("SELECT identity_hash FROM room_master_table"))
    }

    /**
     * Each version has one schema, by its hash, and a schema one version had never comes back under
     * another: a change to any entity changes the hash and needs the owner's approval and a new
     * database version (docs/architecture.md, schema changes). The database's version is the
     * newest.
     */
    @Test
    fun schemaHasNotChanged() {
        val version = db.version
        assertEquals(VERSION, version)
        assertEquals(VERSION, SCHEMA["version"]!!.jsonPrimitive.content.toInt())
        assertEquals(HASHES.keys.max(), version)
        assertEquals(HASHES[version], EXPORTED_HASH)
        assertEquals("A schema under two versions", HASHES.size, HASHES.values.toSet().size)
    }

    /**
     * Every index orders its keys by one of SQLite's own collations. Android's UNICODE and
     * LOCALIZED compare by the language the connection was opened in, so an index stored in one of
     * them is out of order once the phone's or the app's language changes; SQLite then reports the
     * database corrupt, and the default error handler deletes it (docs/data.md, schema).
     */
    @Test
    fun noIndexDependsOnTheLanguage() {
        val indexes = buildList {
            db.query("SELECT name FROM sqlite_master WHERE type = 'index'").use { cursor ->
                while (cursor.moveToNext()) add(cursor.getString(0))
            }
        }
        val collated = buildList {
            for (index in indexes) {
                db.query("PRAGMA index_xinfo(`$index`)").use { cursor ->
                    val key = cursor.getColumnIndexOrThrow("key")
                    val name = cursor.getColumnIndexOrThrow("name")
                    val collation = cursor.getColumnIndexOrThrow("coll")
                    while (cursor.moveToNext()) {
                        val coll = cursor.getString(collation)
                        if (cursor.getInt(key) == 1 && coll !in SQLITE_COLLATIONS) {
                            add("$index (${cursor.getString(name)}): $coll")
                        }
                    }
                }
            }
        }

        assertTrue(indexes.isNotEmpty())
        assertEquals(emptyList<String>(), collated)
    }

    @Test
    fun tracksByDayUseTheirIndex() {
        assertUsesIndex(
            "$TRACK_ROWS ORDER BY t.played_at DESC $PAGE",
            "index_tracks_played_at",
        )
    }

    @Test
    fun tracksForOneStationUseTheirIndex() {
        assertUsesIndex(
            "$TRACK_ROWS WHERE t.station_id = 'a' ORDER BY t.played_at DESC $PAGE",
            "index_tracks_station_id_played_at",
        )
    }

    @Test
    fun tracksOfOneSessionUseTheirIndex() {
        assertUsesIndex(
            "$TRACK_ROWS WHERE t.session_id = 1 ORDER BY t.played_at DESC $PAGE",
            "index_tracks_session_id_played_at",
        )
    }

    @Test
    fun sessionsByDayWithTheirSongCountsUseTheirIndexes() {
        assertUsesIndex(
            "SELECT se.id, se.started_at, se.ended_at, s.*, " +
                "(SELECT COUNT(*) FROM tracks t WHERE t.session_id = se.id) AS song_count " +
                "FROM sessions se JOIN stations s ON s.id = se.station_id " +
                "ORDER BY se.started_at DESC $PAGE",
            "index_sessions_started_at",
            "index_tracks_session_id_played_at",
        )
    }

    @Test
    fun favouritesInYourOrderUseTheirIndex() {
        assertUsesIndex("$FAVOURITE_ROWS ORDER BY f.position", "index_favourites_position")
    }

    @Test
    fun favouritesRecentlyAddedUseTheirIndex() {
        assertUsesIndex(
            "$FAVOURITE_ROWS ORDER BY f.added_at DESC",
            "index_favourites_added_at",
        )
    }

    @Test
    fun favouritesRecentlyPlayedUseTheirIndex() {
        assertUsesIndex(
            "$FAVOURITE_ROWS ORDER BY f.played_at DESC",
            "index_favourites_played_at",
        )
    }

    @Test
    fun aCachedListInOrderUsesItsKey() {
        assertUsesIndex(
            "SELECT s.* FROM list_entries e JOIN stations s ON s.id = e.station_id " +
                "WHERE e.list_id = 1 ORDER BY e.position $PAGE",
            "sqlite_autoindex_list_entries_1",
        )
    }

    @Test
    fun recordingsNewestFirstUseTheirIndex() {
        assertUsesIndex(
            "SELECT r.*, s.* FROM recordings r JOIN stations s ON s.id = r.station_id " +
                "ORDER BY r.started_at DESC",
            "index_recordings_started_at",
        )
    }

    /** Clearing the cache or pruning lists can never delete a station something still needs. */
    @Test
    fun aStationStillNeededCannotBeDeleted() {
        val users =
            listOf(
                "INSERT INTO favourites VALUES ('a', 0, 0, NULL)",
                "INSERT INTO sessions VALUES (1, 'a', 0, NULL, 0, 0)",
                "INSERT INTO tracks VALUES (1, 'a', NULL, 0, 'Song', NULL, NULL)",
                "INSERT INTO recordings VALUES (1, 'a', 0, 0, 0, 'mp3', 'content://media/1', " +
                    "'a.mp3', 0, 'phone', 'external_primary', NULL)",
                "INSERT INTO list_entries VALUES (1, 0, 'a')",
                "INSERT INTO alarms VALUES (1, 'a', 7, 0, 0, 0, 60, 10, NULL, 30, 0, NULL, 0, 0)",
            )
        insertStation("a")
        db.execSQL("INSERT INTO lists VALUES (1, 'list', 0, 0, NULL)")
        for (user in users) {
            db.execSQL(user)

            assertThrows(user, SQLiteConstraintException::class.java) {
                db.execSQL("DELETE FROM stations WHERE id = 'a'")
            }
            // A replace deletes the old row first, so a refresh must update a station in place.
            assertThrows(user, SQLiteConstraintException::class.java) {
                insertStation("a", conflict = "OR REPLACE")
            }

            listOf("favourites", "tracks", "sessions", "recordings", "list_entries", "alarms")
                .forEach { db.execSQL("DELETE FROM $it") }
        }
        db.execSQL("DELETE FROM stations WHERE id = 'a'")
        assertEquals("0", single("SELECT COUNT(*) FROM stations"))
    }

    /**
     * Clearing listening history deletes the ended sessions and keeps the one in progress. Every
     * track is kept; only those of the session in progress keep their session.
     */
    @Test
    fun clearingListeningHistoryKeepsTracksAndTheSessionInProgress() {
        insertStation("a")
        db.execSQL("INSERT INTO sessions VALUES (1, 'a', 0, 1000, 1000, 1)")
        db.execSQL("INSERT INTO sessions VALUES (2, 'a', 2000, NULL, 3000, 1)")
        db.execSQL("INSERT INTO tracks VALUES (1, 'a', 1, 500, 'Song', NULL, NULL)")
        db.execSQL("INSERT INTO tracks VALUES (2, 'a', 2, 2500, 'Song', NULL, NULL)")

        db.execSQL("DELETE FROM sessions WHERE ended_at IS NOT NULL")

        assertEquals("2", single("SELECT id FROM sessions"))
        assertNull(single("SELECT session_id FROM tracks WHERE id = 1"))
        assertEquals("2", single("SELECT session_id FROM tracks WHERE id = 2"))
    }

    /**
     * A track cannot point at a session that no longer exists, as after an import replaced history
     * while the player held a session; so the history writes start a new session instead.
     */
    @Test
    fun aTrackForASessionThatNoLongerExistsIsRefused() {
        insertStation("a")

        assertThrows(SQLiteConstraintException::class.java) {
            db.execSQL("INSERT INTO tracks VALUES (1, 'a', 99, 500, 'Song', NULL, NULL)")
        }
    }

    /**
     * A favourite cannot exist without its station's row, so Undo after Clear cache deleted the row
     * writes the row back before the favourite.
     */
    @Test
    fun aFavouriteNeedsItsStationRow() {
        assertThrows(SQLiteConstraintException::class.java) {
            db.execSQL("INSERT INTO favourites VALUES ('a', 0, 0, NULL)")
        }

        insertStation("a")
        db.execSQL("INSERT INTO favourites VALUES ('a', 0, 0, NULL)")

        assertEquals("1", single("SELECT COUNT(*) FROM favourites"))
    }

    @Test
    fun deletingAListDeletesItsRows() {
        insertStation("a")
        db.execSQL("INSERT INTO lists VALUES (1, 'list', 0, 0, NULL)")
        db.execSQL("INSERT INTO list_entries VALUES (1, 0, 'a')")

        db.execSQL("DELETE FROM lists")

        assertEquals("0", single("SELECT COUNT(*) FROM list_entries"))
        assertEquals("1", single("SELECT COUNT(*) FROM stations"))
    }

    @Test
    fun aStationAppearsOnceInAList() {
        insertStation("a")
        db.execSQL("INSERT INTO lists VALUES (1, 'list', 0, 0, NULL)")
        db.execSQL("INSERT INTO list_entries VALUES (1, 0, 'a')")

        assertThrows(SQLiteConstraintException::class.java) {
            db.execSQL("INSERT INTO list_entries VALUES (1, 1, 'a')")
        }
    }

    private fun insertStation(id: String, conflict: String = "") {
        db.execSQL(
            "INSERT $conflict INTO stations VALUES ('$id', 'Name', '', '', '', '', '', '', '', " +
                "'', 0, 0, 'radio_browser')",
        )
    }

    /**
     * Fails unless the plan uses every one of [indexes], scans no table whole and sorts nothing.
     */
    private fun assertUsesIndex(sql: String, vararg indexes: String) {
        val plan = buildList {
            db.query("EXPLAIN QUERY PLAN $sql").use { cursor ->
                val detail = cursor.getColumnIndexOrThrow("detail")
                while (cursor.moveToNext()) add(cursor.getString(detail))
            }
        }
        val report = "Query: $sql\nPlan:\n  ${plan.joinToString("\n  ")}"
        indexes.forEach { index ->
            assertTrue(
                "Expected index $index.\n$report",
                plan.any {
                    it.contains("USING INDEX $index") || it.contains("COVERING INDEX $index")
                },
            )
        }
        assertTrue("A table is scanned whole.\n$report", plan.none { WHOLE_SCAN.matches(it) })
        assertTrue(
            "Rows are sorted after reading.\n$report",
            plan.none { it.contains("TEMP B-TREE") },
        )
    }

    /** The app's tables and the statements that created them. */
    private fun appTables(): Map<String, String> = schemaObjects("table")

    private fun appIndexes(): Map<String, String> = schemaObjects("index")

    private fun schemaObjects(type: String): Map<String, String> = buildMap {
        // Indexes SQLite makes itself for primary and unique keys have no SQL, and the tables in
        // which the text index keeps its data are SQLite's own.
        db.query(
                "SELECT name, sql FROM sqlite_master WHERE type = '$type' AND sql IS NOT NULL " +
                    "AND name NOT IN ('room_master_table', 'sqlite_sequence', 'android_metadata') " +
                    "AND name NOT LIKE 'icecast\\_search\\_%' ESCAPE '\\'",
            )
            .use { cursor ->
                while (cursor.moveToNext()) {
                    put(cursor.getString(0), normalize(cursor.getString(1)))
                }
            }
    }

    private fun single(sql: String): String? =
        db.query(sql).use { cursor ->
            check(cursor.moveToFirst()) { "No row for $sql" }
            cursor.getString(0)
        }

    private companion object {
        /**
         * The version and its hash change only with the owner's approval; see schemaHasNotChanged.
         */
        const val VERSION = 5

        /** Each version's schema hash: a version is never given another. */
        val HASHES =
            mapOf(
                1 to "5a43c3feeb2307a9b0406b59a4fb59d0",
                2 to "ee930dd2e72282d46af66444b43d6468",
                3 to "4acf033238bf38f3367839fd4716e8b6",
                4 to "01a6bcd6ef8c77e8c75ec2c3d19ef745",
                5 to "83dec12a2caf6f99b7bb832aa1491e78",
            )

        const val PAGE = "LIMIT 50 OFFSET 0"

        /** The collations SQLite defines itself, the same in every language. */
        val SQLITE_COLLATIONS = setOf("BINARY", "NOCASE", "RTRIM")

        const val TRACK_ROWS =
            "SELECT t.id, t.played_at, t.text, t.artist, t.title, s.name AS station_name " +
                "FROM tracks t JOIN stations s ON s.id = t.station_id"

        const val FAVOURITE_ROWS =
            "SELECT f.*, s.* FROM favourites f JOIN stations s ON s.id = f.station_id"

        /** A plan line that reads a whole table without an index, such as "SCAN t". */
        val WHOLE_SCAN = Regex("""SCAN \w+""")

        val SCHEMA: JsonObject by lazy {
            val file =
                File(
                    SourceTree.root,
                    "app/schemas/com.celsoazevedo.radiohz.data.db.RadioHzDatabase/$VERSION.json",
                )
            Json.parseToJsonElement(file.readText()).jsonObject["database"]!!.jsonObject
        }

        val EXPORTED_HASH: String by lazy { SCHEMA["identityHash"]!!.jsonPrimitive.content }

        val EXPORTED_TABLES: Map<String, String> by lazy {
            SCHEMA["entities"]!!.jsonArray.associate { entity ->
                val table = entity.jsonObject["tableName"]!!.jsonPrimitive.content
                table to normalize(sqlFor(entity.jsonObject, "createSql", table))
            }
        }

        val EXPORTED_INDEXES: Map<String, String> by lazy {
            SCHEMA["entities"]!!
                .jsonArray
                .flatMap { entity ->
                    val table = entity.jsonObject["tableName"]!!.jsonPrimitive.content
                    entity.jsonObject["indices"]?.jsonArray.orEmpty().map { index ->
                        index.jsonObject["name"]!!.jsonPrimitive.content to
                            normalize(sqlFor(index.jsonObject, "createSql", table))
                    }
                }
                .toMap()
        }

        fun sqlFor(json: JsonObject, field: String, table: String): String =
            json[field]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table)

        /** SQLite keeps statements as written, less "IF NOT EXISTS"; spacing may differ. */
        fun normalize(sql: String): String =
            sql.replace("IF NOT EXISTS ", "")
                .replace(Regex("""\s+"""), " ")
                .replace(" )", ")")
                .trim()
    }
}

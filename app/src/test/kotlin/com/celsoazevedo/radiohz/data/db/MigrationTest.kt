package com.celsoazevedo.radiohz.data.db

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.rules.SourceTree
import java.io.File
import java.time.Instant
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The user's data survives every change of the schema (docs/architecture.md, schema changes): each
 * version keeps its exported schema in app/schemas, each step from a version to the next has its
 * migration, and a database created from each earlier version's schema opens through the app's own
 * open at the newest, migrated, not kept aside. A migration's own test, that it keeps every row,
 * goes here too: a database made with [createVersion] and filled at the earlier version, then
 * opened with [RadioHzDatabase.build].
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val told = mutableListOf<Rescued>()

    /** When the test started, in milliseconds since the epoch. */
    private val started = System.currentTimeMillis()

    /** The database's version, as Room creates it. */
    private val version =
        Room.inMemoryDatabaseBuilder(context, RadioHzDatabase::class.java).build().run {
            openHelper.writableDatabase.version.also { close() }
        }

    @Before
    @After
    fun delete() {
        context.deleteDatabase(FILE_NAME)
        context.noBackupFilesDir
            .listFiles { it.name.startsWith(FILE_NAME) }
            ?.forEach { it.delete() }
    }

    /** Every version from 1 keeps its schema file, and there is no other. */
    @Test
    fun everyVersionKeepsItsSchema() {
        assertEquals(
            (1..version).map { "$it.json" }.toSet(),
            SCHEMAS.list()!!.toSet(),
        )
    }

    /** One migration for each step from a version to the next, and no other. */
    @Test
    fun everyStepHasItsMigration() {
        assertEquals(
            (1 until version).map { it to it + 1 },
            RadioHzDatabase.MIGRATIONS.map { it.startVersion to it.endVersion },
        )
    }

    /**
     * A database of each version, created from its exported schema, opens through the app's own
     * open at the newest version, as Room expects it, and is not kept aside: the newest opens as it
     * is, and each earlier one is migrated.
     */
    @Test
    fun aDatabaseOfEachVersionOpensAtTheNewest() = runTest {
        for (from in 1..version) {
            delete()
            createVersion(from)

            RadioHzDatabase.build(context, { told += it }, FILE_NAME).run {
                assertEquals("From $from", version, openHelper.writableDatabase.version)
                close()
            }

            assertEquals("From $from", emptyList<Rescued>(), told)
            assertFalse(
                "From $from: kept aside",
                File(context.noBackupFilesDir, "$FILE_NAME.corrupt").exists(),
            )
        }
    }

    /**
     * Version 2 adds the user's edits of stations, the format a converted recording was converted
     * from and what the recorder learns of each station's recordings: a database of version 1 with
     * rows in every table keeps each of them, its recordings converted from nothing, the Icecast
     * directory's text index still finds its entries, and the new tables are there, empty, and each
     * takes a row. Room checks every table against the schema it expects as it opens the database.
     */
    @Test
    fun fromOneToTwoEveryRowIsKept() = runTest {
        createVersion(1)
        val columns = mutableMapOf<String, String>()
        val before =
            SQLiteDatabase.openDatabase(
                    context.getDatabasePath(FILE_NAME).path,
                    null,
                    SQLiteDatabase.OPEN_READWRITE,
                )
                .use { db ->
                    VERSION_1_ROWS.forEach(db::execSQL)
                    VERSION_1_TABLES.associateWith { table ->
                        db.rawQuery("SELECT * FROM $table LIMIT 0", null).use {
                            columns[table] = it.columnNames.joinToString { name -> "`$name`" }
                        }
                        db.rows(table)
                    }
                }
        assertTrue(before.values.all { it.isNotEmpty() })

        RadioHzDatabase.build(context, { told += it }, FILE_NAME).run {
            val db = openHelper.writableDatabase
            assertEquals(version, db.version)
            for (table in VERSION_1_TABLES) {
                assertEquals(table, before[table], db.rows(table, columns.getValue(table)))
            }
            db.query(
                    "SELECT rowid FROM icecast_search WHERE icecast_search MATCH '\"night*\"'",
                )
                .use { assertEquals(1, it.count) }
            assertEquals(listOf(listOf<String?>(null)), db.rows("recordings", "converted_from"))
            assertEquals(emptyList<List<String?>>(), db.rows("station_edits"))
            stationDao().upsertEdit(StationEditEntity(STATION, "Mine", null, ""))
            assertEquals(StationEditEntity(STATION, "Mine", null, ""), stationDao().edit(STATION))
            assertEquals(emptyList<List<String?>>(), db.rows("station_conversions"))
            val conversion = StationConversionEntity(STATION, Instant.EPOCH, 1, 0)
            recordingDao().upsertConversion(conversion)
            assertEquals(listOf(conversion), recordingDao().conversions())
            close()
        }

        assertEquals(emptyList<Rescued>(), told)
        assertFalse(File(context.noBackupFilesDir, "$FILE_NAME.corrupt").exists())
    }

    /**
     * Version 3 adds the user's alarms: a database of version 2 with rows in every table keeps each
     * of them, and the new table is there, empty, and takes an alarm. What the recorder learned is
     * kept as from version 3 ([fromThreeToFourEveryRowIsKept]).
     */
    @Test
    fun fromTwoToThreeEveryRowIsKept() = runTest {
        createVersion(2)
        val tables = VERSION_1_TABLES + listOf("station_edits", "station_conversions")
        val before =
            SQLiteDatabase.openDatabase(
                    context.getDatabasePath(FILE_NAME).path,
                    null,
                    SQLiteDatabase.OPEN_READWRITE,
                )
                .use { db ->
                    VERSION_2_ROWS.forEach(db::execSQL)
                    tables.associateWith { db.rows(it) }
                }
        assertTrue(before.values.all { it.isNotEmpty() })

        RadioHzDatabase.build(context, { told += it }, FILE_NAME).run {
            val db = openHelper.writableDatabase
            assertEquals(version, db.version)
            for (table in tables - "station_conversions") {
                assertEquals(table, before[table], db.rows(table))
            }
            assertRemembered(db, listOf(STATION))
            assertEquals(
                listOf(listOf(STATION, "2", "0")),
                db.rows("station_conversions", CONVERSION_COUNTS),
            )
            db.query(
                    "SELECT rowid FROM icecast_search WHERE icecast_search MATCH '\"night*\"'",
                )
                .use { assertEquals(1, it.count) }
            assertEquals(emptyList<List<String?>>(), db.rows("alarms"))
            val alarm =
                AlarmEntity(
                    0,
                    STATION,
                    7,
                    30,
                    0,
                    true,
                    60,
                    10,
                    null,
                    30,
                    false,
                    null,
                    0,
                    Instant.EPOCH,
                )
            assertEquals(1L, alarmDao().upsert(alarm))
            assertEquals(alarm.copy(id = 1), alarmDao().alarm(1)?.alarm)
            close()
        }

        assertEquals(emptyList<Rescued>(), told)
        assertFalse(File(context.noBackupFilesDir, "$FILE_NAME.corrupt").exists())
    }

    /**
     * Version 4 keeps when a station was last heard to change its format, in place of whether it
     * was: a station remembered in version 3 was heard at the time of the migration, one not
     * remembered never, both with the counts of messages they had, also where the station's row has
     * gone. Every row of every other table stays as it was, and the table takes a row.
     */
    @Test
    fun fromThreeToFourEveryRowIsKept() = runTest {
        createVersion(3)
        val tables = VERSION_1_TABLES + listOf("station_edits", "alarms")
        val before =
            SQLiteDatabase.openDatabase(
                    context.getDatabasePath(FILE_NAME).path,
                    null,
                    SQLiteDatabase.OPEN_READWRITE,
                )
                .use { db ->
                    VERSION_3_ROWS.forEach(db::execSQL)
                    tables.associateWith { db.rows(it) }
                }
        assertTrue(before.values.all { it.isNotEmpty() })

        RadioHzDatabase.build(context, { told += it }, FILE_NAME).run {
            val db = openHelper.writableDatabase
            assertEquals(version, db.version)
            for (table in tables) assertEquals(table, before[table], db.rows(table))
            assertEquals(
                listOf(
                    listOf(STATION, "2", "0"),
                    listOf(ICECAST, "0", "1"),
                    listOf(GONE, "1", "1"),
                ),
                db.rows("station_conversions", CONVERSION_COUNTS),
            )
            assertRemembered(db, listOf(STATION, GONE))
            assertEquals(
                "Nothing is left of the table it replaces",
                emptyList<List<String?>>(),
                db.rows("sqlite_master", "name", "name LIKE 'station_conversions_%'"),
            )
            val conversion = StationConversionEntity(ICECAST, Instant.EPOCH, 1, 1)
            recordingDao().upsertConversion(conversion)
            assertEquals(
                conversion,
                recordingDao().conversions().single { it.stationId == ICECAST },
            )
            close()
        }

        assertEquals(emptyList<Rescued>(), told)
        assertFalse(File(context.noBackupFilesDir, "$FILE_NAME.corrupt").exists())
    }

    /**
     * Version 5 adds the plays to report: a database of version 4 with rows in every table keeps
     * each of them, and the new table is there, empty, and takes one.
     */
    @Test
    fun fromFourToFiveEveryRowIsKept() = runTest {
        createVersion(4)
        val tables = VERSION_1_TABLES + listOf("station_edits", "station_conversions", "alarms")
        val before =
            SQLiteDatabase.openDatabase(
                    context.getDatabasePath(FILE_NAME).path,
                    null,
                    SQLiteDatabase.OPEN_READWRITE,
                )
                .use { db ->
                    VERSION_4_ROWS.forEach(db::execSQL)
                    tables.associateWith { db.rows(it) }
                }
        assertTrue(before.values.all { it.isNotEmpty() })

        RadioHzDatabase.build(context, { told += it }, FILE_NAME).run {
            val db = openHelper.writableDatabase
            assertEquals(version, db.version)
            for (table in tables) assertEquals(table, before[table], db.rows(table))
            assertEquals(emptyList<List<String?>>(), db.rows("play_reports"))
            val report = PlayReportEntity(STATION)
            playReportDao().add(report)
            assertEquals(listOf(report), playReportDao().reports())
            close()
        }

        assertEquals(emptyList<Rescued>(), told)
        assertFalse(File(context.noBackupFilesDir, "$FILE_NAME.corrupt").exists())
    }

    /**
     * The stations heard to change their format are [stations], each at the time of the migration;
     * the others have no time.
     */
    private fun assertRemembered(db: SupportSQLiteDatabase, stations: List<String>) {
        val heard = db.rows("station_conversions", "station_id, changed_at", "changed_at NOT NULL")
        assertEquals(stations, heard.map { it.first() })
        for ((station, at) in heard) {
            assertTrue(
                "$station: $at",
                checkNotNull(at).toLong() in started..System.currentTimeMillis(),
            )
        }
    }

    /** Every row of [table], each value as text, in the order of the rows. */
    private fun SupportSQLiteDatabase.rows(
        table: String,
        columns: String = "*",
        where: String = "1",
    ): List<List<String?>> =
        query("SELECT $columns FROM $table WHERE $where ORDER BY rowid").use { it.rows() }

    private fun SQLiteDatabase.rows(table: String): List<List<String?>> =
        rawQuery("SELECT * FROM $table ORDER BY rowid", null).use { it.rows() }

    private fun Cursor.rows(): List<List<String?>> = buildList {
        while (moveToNext()) add((0 until columnCount).map { getString(it) })
    }

    /**
     * Creates the database file of [version] from its exported schema, as Room would have created
     * it at that version: its tables, indexes, text index triggers and Room's record of the schema.
     */
    private fun createVersion(version: Int) {
        val schema =
            Json.parseToJsonElement(File(SCHEMAS, "$version.json").readText())
                .jsonObject["database"]!!
                .jsonObject
        SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(FILE_NAME), null).use { db ->
            for (entity in schema["entities"]!!.jsonArray.map { it.jsonObject }) {
                val table = entity["tableName"]!!.jsonPrimitive.content
                val statements =
                    listOf(entity["createSql"]!!) +
                        entity.list("indices").map { it.jsonObject["createSql"]!! } +
                        entity.list("contentSyncTriggers")
                for (sql in statements) {
                    db.execSQL(sql.jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                }
            }
            for (sql in schema["setupQueries"]!!.jsonArray) db.execSQL(sql.jsonPrimitive.content)
            db.version = version
        }
    }

    private fun JsonObject.list(name: String) = this[name]?.jsonArray.orEmpty()

    private companion object {
        const val FILE_NAME = "migration-test.db"

        const val STATION = "00000000-0000-4000-8000-000000000001"
        const val ICECAST = "00000000-0000-3000-8000-000000000002"
        const val OWN = "00000000-0000-4000-8000-000000000003"

        /** A station whose row has gone. */
        const val GONE = "00000000-0000-4000-8000-000000000004"

        /** The columns of `station_conversions` that version 4 leaves as they are. */
        const val CONVERSION_COUNTS = "station_id, change_messages, conversion_messages"

        /**
         * The tables of version 1 that hold rows of their own; the text index reads its table's.
         */
        val VERSION_1_TABLES =
            listOf(
                "stations",
                "lists",
                "list_entries",
                "languages",
                "countries",
                "servers",
                "refresh_times",
                "refresh_failures",
                "favourites",
                "sessions",
                "tracks",
                "recordings",
                "logos",
                "icecast_entries",
            )

        /** A row or more in each table of version 1, as the app writes them. */
        val VERSION_1_ROWS =
            listOf(
                "INSERT INTO stations VALUES ('$STATION', 'Harbour Jazz', " +
                    "'https://a.example/live', 'https://a.example/live.mp3', " +
                    "'https://a.example/', 'https://a.example/logo.png', 'jazz', 'GB', " +
                    "'Bristol', 'MP3', 128, 0, 'radio_browser')",
                "INSERT INTO stations VALUES ('$ICECAST', 'Night Owl', " +
                    "'https://owl.example/live', '', '', '', 'talk', '', '', 'MP3', 64, 0, " +
                    "'icecast')",
                "INSERT INTO stations VALUES ('$OWN', 'Mine', 'https://mine.example/live', " +
                    "'', '', 'own-logo:${"a".repeat(64)}', '', '', '', '', 0, 0, 'own')",
                "INSERT INTO lists VALUES (1, 'popular', 1000, 2000, 50)",
                "INSERT INTO list_entries VALUES (1, 0, '$STATION')",
                "INSERT INTO languages VALUES ('pt', 'portuguese')",
                "INSERT INTO countries VALUES ('PT')",
                "INSERT INTO servers VALUES ('de1.api.radio-browser.info')",
                "INSERT INTO refresh_times VALUES ('languages', 3000)",
                "INSERT INTO refresh_failures VALUES ('icecast', 2, 4000)",
                "INSERT INTO favourites VALUES ('$STATION', 0, 5000, NULL)",
                "INSERT INTO favourites VALUES ('$OWN', 1, 6000, 7000)",
                "INSERT INTO sessions VALUES (1, '$ICECAST', 8000, 9000, 9000, 1)",
                "INSERT INTO sessions VALUES (2, '$STATION', 10000, NULL, 11000, 0)",
                "INSERT INTO tracks VALUES (1, '$ICECAST', 1, 8500, 'Artist - Title', " +
                    "'Artist', 'Title')",
                "INSERT INTO tracks VALUES (2, '$STATION', NULL, 10500, 'Song', NULL, NULL)",
                "INSERT INTO recordings VALUES (1, '$STATION', 10000, 60000, 1000000, 'mp3', " +
                    "'content://media/1', 'a.mp3', 0, 'phone', 'external_primary')",
                "INSERT INTO logos VALUES ('https://a.example/logo.png', 15000, 12000, NULL)",
                "INSERT INTO icecast_entries VALUES (0, '$ICECAST', 'Night Owl', " +
                    "'https://owl.example/live', 'talk', 'MP3', 64)",
            )

        /** The rows of version 1, as version 2 holds them, and a row in each table it added. */
        val VERSION_2_ROWS =
            VERSION_1_ROWS.map {
                if (it.startsWith("INSERT INTO recordings")) it.removeSuffix(")") + ", 'aac')"
                else it
            } +
                listOf(
                    "INSERT INTO station_edits VALUES ('$ICECAST', 'Owl', NULL, '')",
                    "INSERT INTO station_conversions VALUES ('$STATION', 1, 2, 0)",
                )

        /**
         * The rows of version 2, as version 3 holds them, a row in the table it added, and what the
         * recorder learned of a station that did not change its format and of one whose row has
         * gone.
         */
        val VERSION_3_ROWS =
            VERSION_2_ROWS +
                listOf(
                    "INSERT INTO station_conversions VALUES ('$ICECAST', 0, 0, 1)",
                    "INSERT INTO station_conversions VALUES ('$GONE', 1, 1, 1)",
                    "INSERT INTO alarms VALUES (1, '$STATION', 7, 30, 0, 1, 60, 10, NULL, 30, 0, " +
                        "NULL, 0, 13000)",
                )

        /**
         * The rows of version 3, as version 4 holds them: when each station was last heard to
         * change its format, in place of whether it was.
         */
        val VERSION_4_ROWS =
            VERSION_3_ROWS.filterNot { it.startsWith("INSERT INTO station_conversions") } +
                listOf(
                    "INSERT INTO station_conversions VALUES ('$STATION', 14000, 2, 0)",
                    "INSERT INTO station_conversions VALUES ('$ICECAST', NULL, 0, 1)",
                )

        val SCHEMAS = File(SourceTree.root, "app/schemas/${RadioHzDatabase::class.java.name}")
    }
}

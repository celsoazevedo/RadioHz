package com.celsoazevedo.radiohz.data

import android.graphics.BitmapFactory
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.db.StoredSource
import com.celsoazevedo.radiohz.data.image.OwnLogos
import com.celsoazevedo.radiohz.data.image.TestImages
import com.celsoazevedo.radiohz.data.image.isOwnLogo
import com.celsoazevedo.radiohz.data.model.KeepFor
import com.celsoazevedo.radiohz.testing.backgroundWorkScope
import com.celsoazevedo.radiohz.testing.stopAndJoin
import java.io.File
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/**
 * docs/data.md, backup, at the scale the app is built for (docs/quality.md, performance): a phone
 * with 100,000 tracks, 10,000 sessions, 5,000 favourites with their stations, stations the user
 * added with logos from the phone, and every setting changed exports, and an empty phone imports
 * the file. Every row and setting comes back. The file is read and written as streams and the
 * tables in pages, so the test checks what comes back, not the time taken; the emulator test
 * `BackupAtScaleDeviceTest` measures time and memory on a phone.
 */
@RunWith(AndroidJUnit4::class)
class BackupAtScaleTest {
    @get:Rule val folder = TemporaryFolder()

    private val scope = backgroundWorkScope()
    private val from = inMemoryDatabase()
    private val to = inMemoryDatabase()

    @After
    fun close() {
        scope.stopAndJoin()
        from.close()
        to.close()
    }

    @Test
    fun everyRowAndSettingComesBack() = runBlocking {
        val (backUp, backUpSettings, backUpLogos) = phone(from, "from")
        val (restore, restoreSettings, restoreLogos) = phone(to, "to")
        fillToScale(from, backUpLogos)
        backUpSettings.update { EVERY_SETTING_CHANGED }
        // An import never makes Keep recordings shorter: with the shortest here, the file's comes.
        restoreSettings.update { it.copy(keepRecordings = KeepFor.OneMonth) }
        val file = File(folder.root, "backup.json")

        backUp.export { file.outputStream() }
        val result = restore.import(file.length()) { file.inputStream() }

        assertEquals(ImportResult.Imported, result)
        assertEquals(EVERY_SETTING_CHANGED, restoreSettings.settings.first())
        for (sql in COMPARED) assertEquals(sql, rows(from, sql), rows(to, sql))
        // A logo from the phone is a small WebP, so it comes back as it was, under its name.
        val logos = rows(to, "SELECT favicon FROM stations WHERE source = '${StoredSource.OWN}'")
        assertEquals(OWN_STATIONS, logos.size)
        assertEquals(
            rows(from, "SELECT favicon FROM stations WHERE source = '${StoredSource.OWN}'"),
            logos,
        )
        logos.forEachIndexed { i, favicon ->
            assertTrue(favicon, isOwnLogo(favicon))
            val kept = checkNotNull(restoreLogos.read(favicon))
            assertEquals(ownLogoSide(i), BitmapFactory.decodeByteArray(kept, 0, kept.size).width)
        }
    }

    /**
     * docs/data.md, backup: neither export nor import has a cap on the user's data, and both hold
     * no more in memory however large the backup: a phone with 600,000 tracks, 60,000 sessions and
     * 30,000 stations the user added exports, and an empty phone imports the file whole. The heap
     * each holds, measured after collections while it runs, stays under half the file's size; a
     * transfer that held the file would hold more than all of it. The times are reported.
     */
    @Test
    fun aLargeBackupExportsAndImportsHoldingLittleOfIt() = runBlocking {
        val (backUp, _, _) = phone(from, "from")
        val (restore, _, _) = phone(to, "to")
        fillLarge(from)
        val file = File(folder.root, "large.json")

        val (exportMillis, exportHeld) = heldWhile { backUp.export { file.outputStream() } }
        var result: ImportResult? = null
        val (importMillis, importHeld) =
            heldWhile { result = restore.import(file.length()) { file.inputStream() } }

        println(
            "Large backup: ${file.length() shr 20} MB, export ${exportMillis} ms holding " +
                "${exportHeld shr 20} MB, import ${importMillis} ms holding ${importHeld shr 20} MB",
        )
        assertEquals(ImportResult.Imported, result)
        assertEquals(listOf("$LARGE_TRACKS"), rows(to, "SELECT COUNT(*) FROM tracks"))
        assertEquals(
            listOf("$LARGE_OWN_STATIONS"),
            rows(to, "SELECT COUNT(*) FROM stations WHERE source = '${StoredSource.OWN}'"),
        )
        assertTrue("Export held $exportHeld bytes", exportHeld < file.length() / 2)
        assertTrue("Import held $importHeld bytes", importHeld < file.length() / 2)
    }

    private data class Phone(
        val backup: JsonBackupRepository,
        val settings: SettingsRepository,
        val ownLogos: OwnLogos,
    )

    private fun phone(database: RadioHzDatabase, name: String): Phone {
        val settings =
            DataStoreSettingsRepository(
                PreferenceDataStoreFactory.create(scope = scope) {
                    File(folder.root, "$name.preferences_pb")
                },
                wallpaperAvailable = true,
            ) {
                null
            }
        val history = RoomHistoryRepository(database, scope) { null }
        val ownLogos = OwnLogos({ File(folder.root, "$name/own_logos") })
        val backup =
            JsonBackupRepository(
                database,
                settings,
                history::endSessionsInProgress,
                { File(folder.root, "$name/export") },
                ownLogos,
            ) {
                NOW
            }
        return Phone(backup, settings, ownLogos)
    }

    private companion object {
        val NOW: Instant = Instant.parse("2026-12-06T18:00:00Z")

        const val LARGE_TRACKS = 600_000
        const val LARGE_SESSIONS = 60_000
        const val LARGE_OWN_STATIONS = 30_000

        /**
         * [LARGE_OWN_STATIONS] stations the user added, with no logo, each a favourite;
         * [LARGE_SESSIONS] sessions an hour apart across them; and [LARGE_TRACKS] tracks, ten a
         * session, a minute apart.
         */
        fun fillLarge(database: RadioHzDatabase) {
            val db = database.openHelper.writableDatabase
            val start = NOW.toEpochMilli() - (LARGE_SESSIONS + 1) * HOUR
            db.execSQL(
                "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n " +
                    "WHERE i < $LARGE_OWN_STATIONS) INSERT INTO stations SELECT " +
                    "printf('00000000-0000-4000-8000-%012d', i), 'My station ' || i, " +
                    "'https://stream.example/' || i, '', 'https://station.example/' || i || '/', " +
                    "'', 'jazz', 'PT', '', 'AAC', 128, 0, 'own' FROM n",
            )
            db.execSQL(
                "INSERT INTO favourites SELECT id, rowid, $start, NULL FROM stations",
            )
            db.execSQL(
                "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n " +
                    "WHERE i < $LARGE_SESSIONS) INSERT INTO sessions SELECT i, " +
                    "printf('00000000-0000-4000-8000-%012d', i % $LARGE_OWN_STATIONS + 1), " +
                    "$start + i * $HOUR, $start + i * $HOUR + 1800000, " +
                    "$start + i * $HOUR + 1790000, i % 2 FROM n",
            )
            db.execSQL(
                "WITH RECURSIVE n(i) AS (SELECT 0 UNION ALL SELECT i + 1 FROM n " +
                    "WHERE i < ${LARGE_TRACKS - 1}) INSERT INTO tracks SELECT i + 1, " +
                    "printf('00000000-0000-4000-8000-%012d', " +
                    "(i / 10 + 1) % $LARGE_OWN_STATIONS + 1), i / 10 + 1, " +
                    "$start + (i / 10 + 1) * $HOUR + i % 10 * 60000, " +
                    "'Some Artist ' || i || ' - Some Song Title ' || i, NULL, NULL FROM n",
            )
        }

        /**
         * How long [work] took, in milliseconds, and the most heap it held beyond what was held as
         * it started, each measured after a collection, every 100 ms while it ran.
         */
        suspend fun heldWhile(work: suspend () -> Unit): Pair<Long, Long> {
            val runtime = Runtime.getRuntime()
            fun used(): Long {
                System.gc()
                return runtime.totalMemory() - runtime.freeMemory()
            }
            val before = used()
            val running = AtomicBoolean(true)
            val most = AtomicLong(before)
            val sampler = thread {
                while (running.get()) {
                    most.accumulateAndGet(used(), ::maxOf)
                    Thread.sleep(100)
                }
            }
            val began = System.nanoTime()
            try {
                work()
            } finally {
                running.set(false)
                sampler.join()
            }
            return (System.nanoTime() - began) / 1_000_000 to most.get() - before
        }

        const val STATIONS = 6_000
        const val FAVOURITES = 5_000
        const val SESSIONS = 10_000
        const val TRACKS = 100_000
        const val OWN_STATIONS = 50

        /** What must come back, the sessions without their IDs, which import gives anew. */
        val COMPARED =
            listOf(
                "SELECT * FROM stations WHERE source != '${StoredSource.OWN}' ORDER BY id",
                "SELECT id, name, url, url_resolved, homepage, tags, country_code, state, codec, " +
                    "bitrate, hls FROM stations WHERE source = '${StoredSource.OWN}' ORDER BY id",
                "SELECT * FROM favourites ORDER BY position",
                "SELECT station_id, started_at, ended_at, last_heard_at, sent_song_info " +
                    "FROM sessions ORDER BY started_at",
                "SELECT t.station_id, se.started_at, t.played_at, t.text, t.artist, t.title " +
                    "FROM tracks t LEFT JOIN sessions se ON se.id = t.session_id " +
                    "ORDER BY t.played_at",
            )

        /** The width and height of the logo of the [i]th station the user added. */
        fun ownLogoSide(i: Int) = 200 + i

        /**
         * [STATIONS] stations from radio-browser and the Icecast directory, every column filled;
         * [FAVOURITES] favourites of the first of them; [SESSIONS] sessions an hour apart, ending
         * before [NOW], each with ten tracks a minute apart, every twentieth track without its
         * session; and [OWN_STATIONS] stations the user added, each with a logo from the phone.
         */
        suspend fun fillToScale(database: RadioHzDatabase, ownLogos: OwnLogos) {
            val db = database.openHelper.writableDatabase
            val start = NOW.toEpochMilli() - (SESSIONS + 1) * HOUR
            db.execSQL(
                "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n " +
                    "WHERE i < $STATIONS) INSERT INTO stations SELECT " +
                    "printf('00000000-0000-4000-8000-%012d', i), 'Station ' || i, " +
                    "'https://stream.example/' || i, 'https://stream.example/' || i || '/live', " +
                    "'https://station.example/' || i || '/', " +
                    "'https://logo.example/' || i || '.png', 'jazz,swing', 'PT', 'Porto', " +
                    "'AAC', 64 + i % 256, i % 2, " +
                    "CASE i % 50 WHEN 0 THEN 'icecast' ELSE 'radio_browser' END FROM n",
            )
            db.execSQL(
                "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n " +
                    "WHERE i < $FAVOURITES) INSERT INTO favourites SELECT " +
                    "printf('00000000-0000-4000-8000-%012d', i), $FAVOURITES - i, " +
                    "$start + i * 1000, CASE WHEN i % 3 = 0 THEN NULL ELSE $start + i * 2000 END " +
                    "FROM n",
            )
            db.execSQL(
                "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n " +
                    "WHERE i < $SESSIONS) INSERT INTO sessions SELECT i, " +
                    "printf('00000000-0000-4000-8000-%012d', i % $STATIONS + 1), " +
                    "$start + i * $HOUR, $start + i * $HOUR + 1800000, " +
                    "$start + i * $HOUR + 1790000, i % 2 FROM n",
            )
            // Session i / 10 + 1 of each track's station; artist and title as import splits them.
            db.execSQL(
                "WITH RECURSIVE n(i) AS (SELECT 0 UNION ALL SELECT i + 1 FROM n " +
                    "WHERE i < ${TRACKS - 1}) INSERT INTO tracks SELECT i + 1, " +
                    "printf('00000000-0000-4000-8000-%012d', (i / 10 + 1) % $STATIONS + 1), " +
                    "CASE WHEN i % 20 = 19 THEN NULL ELSE i / 10 + 1 END, " +
                    "$start + (i / 10 + 1) * $HOUR + i % 10 * 60000, " +
                    "'Artist ' || i || ' - Song ' || i, 'Artist ' || i, 'Song ' || i FROM n",
            )
            val own =
                (0 until OWN_STATIONS).map { i ->
                    val logo =
                        TestImages.webp(ownLogoSide(i), ownLogoSide(i), 0xFF000000.toInt() + i)
                    stationRow(STATIONS + 1 + i, "My station $i")
                        .copy(source = StoredSource.OWN, favicon = ownLogos.store(logo))
                }
            database.stationDao().upsert(own)
            assertEquals(listOf("$TRACKS"), rows(database, "SELECT COUNT(*) FROM tracks"))
        }

        const val HOUR = 3_600_000L
    }
}

/** The rows [sql] reads from [database], each its columns joined by "|". */
private fun rows(database: RadioHzDatabase, sql: String): List<String> =
    database.openHelper.readableDatabase.query(sql).use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                add(
                    (0 until cursor.columnCount).joinToString("|") {
                        cursor.getString(it) ?: "null"
                    },
                )
            }
        }
    }

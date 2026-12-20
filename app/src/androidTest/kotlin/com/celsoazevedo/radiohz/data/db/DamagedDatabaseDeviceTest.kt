package com.celsoazevedo.radiohz.data.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteDatabaseCorruptException
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.io.RandomAccessFile
import java.time.Instant
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The database keeps the user's data when SQLite finds it damaged (docs/data.md, a damaged
 * database), on a real device, where SQLite reports the damage to Android's error handler:
 * Robolectric does not reproduce an index out of order. Each test opens the database as the app
 * does ([RadioHzDatabase.build]), in a file of its own.
 */
@RunWith(AndroidJUnit4::class)
class DamagedDatabaseDeviceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val defaultLocale = Locale.getDefault()
    private val database = context.getDatabasePath(FILE_NAME)
    private val kept = File(context.noBackupFilesDir, "$FILE_NAME.corrupt")

    /** The copy kept aside as it was when the user was told, before the rescue deleted it. */
    private val told = File(context.cacheDir, "$FILE_NAME.told")
    private var resets = 0

    @Before
    @After
    fun clean() {
        Locale.setDefault(defaultLocale)
        context.deleteDatabase(FILE_NAME)
        context.noBackupFilesDir
            .listFiles { file -> file.name.startsWith(FILE_NAME) }
            ?.forEach {
                it.delete()
            }
        context.cacheDir
            .listFiles { file -> file.name.startsWith(FILE_NAME) }
            ?.forEach { it.delete() }
    }

    /**
     * Android's UNICODE collation compares by the language the connection opened in, so an index
     * written in English is out of order in Japanese, and the SQLite of Android 14 and 16 reports
     * the database corrupt (error 779) when a row is looked up in it. The tables are whole:
     * rebuilding the index keeps every row. The index is made with raw SQL, since the app's schema
     * has none. Android 10's SQLite reports nothing for such an index, so there the test is
     * skipped: it can fail without the fix only where SQLite reports the index, as on Android 16,
     * where the default handler deleted the database.
     */
    @Test
    fun aDatabaseWithAnIndexOutOfOrderKeepsEveryRowAndFavourite() = runBlocking {
        Locale.setDefault(Locale.forLanguageTag("en-GB"))
        open().run {
            // The app's own tables have no such index any more; this table stands in for one.
            sql("CREATE TABLE names (name TEXT NOT NULL COLLATE UNICODE)")
            sql("CREATE INDEX names_name ON names (name)")
            NAMES.forEach { sql("INSERT INTO names (name) VALUES (?)", it) }
            stationDao().upsert(NAMES.mapIndexed { i, name -> station("s$i", name) })
            favouriteDao().insert(FavouriteEntity("s0", 0, Instant.EPOCH, null))
            close()
        }

        // Japanese sorts Kana and Han before Greek, Cyrillic, Hangul and Arabic; English does not.
        Locale.setDefault(Locale.forLanguageTag("ja-JP"))
        open().run {
            // Each row deleted is looked up in the index, which is out of order now. The SQLite of
            // Android 14 and 16 reports that; Android 10's (3.22) finds no fault, so nothing calls
            // the handler there and there is nothing to test.
            val error = runCatching { sql("DELETE FROM names WHERE rowid % 2 = 0") }
            close()
            assumeTrue("This SQLite does not report an index out of order", error.isFailure)
            assertTrue("$error", error.exceptionOrNull() is SQLiteDatabaseCorruptException)
        }

        open().run {
            assertEquals(listOf("ok"), integrityCheck())
            assertEquals(NAMES.size, count("stations"))
            assertEquals(NAMES.size, count("names"))
            assertEquals(listOf("s0"), favouriteDao().idsInYourOrder())
            close()
        }
        assertEquals(0, resets)
        assertFalse(kept.exists())
    }

    /**
     * A table's page overwritten: SQLite reports it corrupt when the table is read, rebuilding the
     * indexes does not make it whole, so the next open keeps the damaged file aside and starts an
     * empty database, says so once, and deletes the copy.
     */
    @Test
    fun aDatabaseDamagedBeyondRepairIsKeptAsideAndANewOneWorks() = runBlocking {
        val (page, size) =
            open().run {
                stationDao().upsert(NAMES.mapIndexed { i, name -> station("s$i", name) })
                favouriteDao().insert(FavouriteEntity("s0", 0, Instant.EPOCH, null))
                val page = number("SELECT rootpage FROM sqlite_master WHERE name = 'favourites'")
                val size = number("PRAGMA page_size")
                checkpointAndClose()
                page to size
            }
        overwritePage(page, size)

        open().run {
            val error = runCatching { count("favourites") }
            assertTrue("$error", error.exceptionOrNull() is SQLiteDatabaseCorruptException)
            close()
        }
        assertEquals(0, resets)

        assertTheNewDatabaseWorks()
        assertFalse("Deleted once rescued", kept.exists())
        // The repair's connection left it in write-ahead logging, as Room opens it: the header's
        // file format versions (bytes 18 and 19) are 2 in that mode, 1 out of it.
        assertEquals(listOf<Byte>(2, 2), told.readBytes().slice(18..19))
        // The copy kept is the damaged database, its undamaged tables still readable.
        SQLiteDatabase.openDatabase(told.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT COUNT(*) FROM stations", null).use {
                it.moveToFirst()
                assertEquals(NAMES.size, it.getInt(0))
            }
        }
        open().close()
        assertEquals(1, resets)
    }

    /**
     * The file's header overwritten: SQLite cannot open it at all, so it is kept aside at once and
     * Android opens an empty database in its place; the copy, from which nothing can be read, is
     * deleted.
     */
    @Test
    fun aDatabaseThatCannotBeOpenedIsKeptAsideAndANewOneWorks() = runBlocking {
        open().run {
            stationDao().upsert(NAMES.mapIndexed { i, name -> station("s$i", name) })
            checkpointAndClose()
        }
        RandomAccessFile(database, "rw").use { it.write(ByteArray(100) { 0x5A }) }
        val damaged = database.readBytes()

        assertTheNewDatabaseWorks()
        assertFalse("Deleted once rescued", kept.exists())
        assertTrue(damaged.contentEquals(told.readBytes()))
        open().close()
        assertEquals(1, resets)
    }

    /** The database opens empty and whole, takes new rows, and the damaged one was reported. */
    private suspend fun assertTheNewDatabaseWorks() =
        open().run {
            assertEquals(listOf("ok"), integrityCheck())
            assertEquals(0, count("stations"))
            stationDao().upsert(listOf(station("s1", "Radio")))
            favouriteDao().insert(FavouriteEntity("s1", 0, Instant.EPOCH, null))
            assertEquals(listOf("s1"), favouriteDao().idsInYourOrder())
            close()
            assertEquals(1, resets)
        }

    private fun open(): RadioHzDatabase =
        RadioHzDatabase.build(
            context,
            {
                resets++
                saveTheCopy()
            },
            FILE_NAME,
        )

    /**
     * Saves the copy kept aside, with its log, as [told]: the user is told before it is deleted.
     */
    private fun saveTheCopy() {
        for (suffix in listOf("", "-wal")) {
            val copy = File(kept.path + suffix)
            if (copy.exists()) copy.copyTo(File(told.path + suffix), overwrite = true)
        }
    }

    private fun RadioHzDatabase.sql(sql: String, vararg args: Any) =
        openHelper.writableDatabase.execSQL(sql, args)

    private fun RadioHzDatabase.count(table: String): Int =
        openHelper.writableDatabase.query("SELECT * FROM $table").use { it.count }

    private fun RadioHzDatabase.number(sql: String): Int =
        openHelper.writableDatabase.query(sql).use {
            it.moveToFirst()
            it.getInt(0)
        }

    private fun RadioHzDatabase.integrityCheck(): List<String> = buildList {
        openHelper.writableDatabase.query("PRAGMA integrity_check").use {
            while (it.moveToNext()) add(it.getString(0))
        }
    }

    /** Closes with every page in the database file, none left in the write-ahead log. */
    private fun RadioHzDatabase.checkpointAndClose() {
        openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.count }
        close()
    }

    /**
     * Fills [page] (numbered from 1, of [size] bytes) with a byte that makes no sense as a page's
     * header.
     */
    private fun overwritePage(page: Int, size: Int) {
        RandomAccessFile(database, "rw").use {
            it.seek((page - 1L) * size)
            it.write(ByteArray(size) { 0x5A })
        }
    }

    private fun station(id: String, name: String) =
        StationEntity(id, name, "", "", "", "", "", "", "", "", 0, false)

    private companion object {
        const val FILE_NAME = "damaged-database-test.db"

        /** Names in several scripts, each many times, so the index spans several pages. */
        val NAMES =
            (1..40).flatMap { n ->
                listOf(
                    "Radio $n",
                    "Ράδιο $n",
                    "Радио $n",
                    "ラジオ $n",
                    "らじお $n",
                    "電台 $n",
                    "라디오 $n",
                    "راديو $n",
                    "רדיו $n",
                )
            }
    }
}

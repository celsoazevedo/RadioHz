package com.celsoazevedo.radiohz.data.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A database of a version Room has no migration for, newer than the app's or older, is never
 * emptied: it is kept aside, its data read back, the user told what was lost, and the copy then
 * deleted (docs/data.md, schema; docs/architecture.md, schema changes).
 */
@RunWith(AndroidJUnit4::class)
class DatabaseVersionTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val kept by lazy { File(context.noBackupFilesDir, "$FILE_NAME.corrupt") }
    private val told = mutableListOf<Rescued>()

    @Before
    @After
    fun delete() {
        context.deleteDatabase(FILE_NAME)
        context.noBackupFilesDir
            .listFiles { it.name.startsWith(FILE_NAME) }
            ?.forEach { it.delete() }
    }

    /**
     * A database a newer build left, as after installing an older build over it or a device
     * transfer to a phone with an older one: Room refuses it as it opens it, with no migration
     * down, and it is kept aside and read back, the user's edits of stations among it, its new
     * column and table left behind.
     */
    @Test
    fun aDatabaseOfANewerVersionIsKeptAsideAndReadBack() = runTest {
        val version: Int
        RadioHzDatabase.build(context, {}, FILE_NAME).run {
            version = openHelper.writableDatabase.version
            stationDao().upsert(listOf(station()))
            favouriteDao().insert(FavouriteEntity(STATION, 0, Instant.EPOCH, null))
            backupDao().insertSessions(listOf(SessionEntity(1, STATION, AT, AT, AT, false)))
            stationDao()
                .upsertEdit(StationEditEntity(STATION, "Mine", null, "https://mine.example/"))
            close()
        }
        SQLiteDatabase.openDatabase(
                context.getDatabasePath(FILE_NAME).path,
                null,
                SQLiteDatabase.OPEN_READWRITE,
            )
            .use {
                it.execSQL("ALTER TABLE favourites ADD COLUMN note TEXT")
                it.execSQL("CREATE TABLE playlists (id INTEGER PRIMARY KEY, name TEXT)")
                it.execSQL("UPDATE room_master_table SET identity_hash = 'a newer schema'")
                it.version = version + 1
            }

        RadioHzDatabase.build(context, { told += it }, FILE_NAME).run {
            assertEquals(listOf(STATION), favouriteDao().idsInYourOrder())
            assertEquals(version, openHelper.writableDatabase.version)
            openHelper.writableDatabase.query("SELECT COUNT(*) FROM sessions").use {
                it.moveToFirst()
                assertEquals(1, it.getInt(0))
            }
            assertEquals(
                StationEditEntity(STATION, "Mine", null, "https://mine.example/"),
                stationDao().edit(STATION),
            )
            close()
        }

        assertEquals("Everything came back", emptyList<Rescued>(), told)
        assertFalse("Deleted once read back", kept.exists())
        assertFalse(File(context.noBackupFilesDir, "$FILE_NAME.damaged").exists())
        assertFalse(File(context.noBackupFilesDir, "$FILE_NAME.rescue").exists())
    }

    /**
     * A database older than the app's with no migration up, as a build that forgot one would meet:
     * Room's refusal, in its words, keeps it aside, and the open goes on with an empty database.
     */
    @Test
    fun aDatabaseOfAnOlderVersionWithNoMigrationIsKeptAside() {
        SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(FILE_NAME), null).use {
            it.execSQL("CREATE TABLE names (name TEXT)")
            it.version = 1
        }
        var keptVersion: Int? = null
        val room =
            object : SupportSQLiteOpenHelper.Callback(2) {
                // Created once the database is moved aside, before the rescue deletes the copy.
                override fun onCreate(db: SupportSQLiteDatabase) {
                    keptVersion = versionOf(kept)
                }

                override fun onUpgrade(
                    db: SupportSQLiteDatabase,
                    oldVersion: Int,
                    newVersion: Int,
                ) =
                    throw IllegalStateException(
                        "A migration from $oldVersion to $newVersion was required but not found.",
                    )
            }
        val helper = KeepingOpenHelperFactory {
            told += it
        }
            .create(
                SupportSQLiteOpenHelper.Configuration.builder(context)
                    .name(FILE_NAME)
                    .callback(room)
                    .build(),
            )

        assertEquals(2, helper.writableDatabase.version)
        helper.close()

        assertEquals("Kept aside, an empty database in its place", 1, keptVersion)
        assertFalse("Deleted once read back", kept.exists())
    }

    private fun versionOf(file: File): Int =
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use {
            it.version
        }

    private fun station() =
        StationEntity(
            STATION,
            "Bravo",
            "https://b.example/",
            "",
            "",
            "",
            "",
            "",
            "",
            "MP3",
            128,
            false,
        )

    private companion object {
        const val FILE_NAME = "database-version-test.db"
        const val STATION = "00000000-0000-4000-8000-000000000001"
        val AT: Instant = Instant.parse("2026-01-01T10:00:00Z")
    }
}

package com.celsoazevedo.radiohz.data.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.io.RandomAccessFile
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/**
 * What is done with a database SQLite finds damaged (docs/data.md, a damaged database), decided
 * without the device's own reports where it can be: [DamagedDatabase] is told what SQLite found as
 * Android's handler tells it, and the next open is a new [DamagedDatabase], as in a new process.
 * DamagedDatabaseDeviceTest shows the same on a device, with the damage SQLite reports there.
 */
@RunWith(AndroidJUnit4::class)
class KeepingOpenHelperFactoryTest {
    @get:Rule val temporary = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val folder by lazy { temporary.newFolder("no_backup") }
    private val file by lazy { File(temporary.newFolder("databases"), "radiohz.db") }
    private val kept by lazy { File(folder, "radiohz.db.corrupt") }
    private var resets = 0

    @After
    fun delete() {
        context.deleteDatabase(ROOM_FILE)
        context.noBackupFilesDir
            .listFiles { it.name.startsWith(ROOM_FILE) }
            ?.forEach { it.delete() }
    }

    private fun damage() = DamagedDatabase({ file }, { folder }, { resets++ })

    @Test
    fun withNothingFoundTheDatabaseOpensAsItIs() {
        file.writeText("not opened")

        damage().beforeOpen()

        assertEquals("not opened", file.readText())
        assertEquals(listOf("radiohz.db"), file.parentFile!!.list()!!.toList())
        assertTrue(folder.list()!!.isEmpty())
        assertEquals(0, resets)
    }

    /**
     * What a process that ended between writing a note and renaming it into place left, the note's
     * temporary file, is removed before the database opens; the notes and other files stay.
     */
    @Test
    fun theTemporaryFilesOfNotesAProcessLeftAreRemovedBeforeTheOpen() {
        createNames("Radio")
        for (name in listOf("radiohz.db.damaged.tmp", "radiohz.db.reset.tmp", "radiohz.db.reset")) {
            File(folder, name).writeText("left")
        }
        File(folder, "logos").mkdir()

        damage().beforeOpen()

        assertEquals(listOf("logos", "radiohz.db.reset"), folder.list()!!.sorted())
        assertEquals(listOf("Radio"), names())
    }

    @Test
    fun damageFoundWhileOpenIsCheckedAtTheNextOpenAndAWholeDatabaseKept() {
        createNames("Radio", "Ράδιο")

        damage().found(open = true)
        assertEquals(0, resets)
        damage().beforeOpen()

        assertEquals(listOf("Radio", "Ράδιο"), names())
        assertTrue("No note, no copy", folder.list()!!.isEmpty())
        assertEquals(0, resets)
    }

    /** The index is written in one order and read in another, as after a change of language. */
    @Test
    fun anIndexOutOfOrderIsRebuiltAndEveryRowKept() {
        createNames("a", "B", "c", "D", "e")
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use {
            it.execSQL("PRAGMA writable_schema = ON")
            it.execSQL(
                "UPDATE sqlite_master SET sql = 'CREATE INDEX names_name ON names (name)' " +
                    "WHERE name = 'names_name'",
            )
        }
        assertFalse("The index is out of order", whole())

        damage().found(open = true)
        damage().beforeOpen()

        assertTrue(whole())
        assertEquals(listOf("a", "B", "c", "D", "e"), names())
        assertEquals(0, resets)
    }

    @Test
    fun aDatabaseStillNotWholeIsMovedAside() {
        file.writeText("not a database")

        damage().found(open = true)
        damage().beforeOpen()

        assertFalse(file.exists())
        assertEquals("not a database", kept.readText())
        assertEquals(
            "The rescue owed, no note of damage left",
            listOf("radiohz.db.corrupt", "radiohz.db.rescue"),
            folder.list()!!.sorted(),
        )
        assertEquals("Told after the rescue", 0, resets)
    }

    @Test
    fun damageFoundWhileOpeningIsMovedAsideAtOnceWithItsLogReplacingTheCopyKeptBefore() {
        kept.writeText("kept before")
        File(kept.path + "-wal").writeText("its log")
        File(kept.path + "-shm").writeText("its index")
        file.writeText("not a database")
        File(file.path + "-wal").writeText("the new log")
        File(file.path + "-shm").writeText("the new index")

        damage().found(open = false)

        assertFalse(file.exists())
        assertFalse(File(file.path + "-wal").exists())
        assertFalse("SQLite builds it again", File(file.path + "-shm").exists())
        assertEquals("not a database", kept.readText())
        assertEquals("the new log", File(kept.path + "-wal").readText())
        assertEquals(
            listOf("radiohz.db.corrupt", "radiohz.db.corrupt-wal", "radiohz.db.rescue"),
            folder.list()!!.sorted(),
        )
        assertEquals("Told after the rescue", 0, resets)
    }

    /**
     * With no database to keep, the copy kept before, its rescue still owed, is not replaced, and a
     * log without its database is deleted, so that no empty database is ever opened with it.
     */
    @Test
    fun withNoDatabaseToKeepTheCopyKeptBeforeStaysAndALeftLogIsDeleted() {
        kept.writeText("kept before")
        File(kept.path + "-wal").writeText("its log")
        File(folder, "radiohz.db.rescue").createNewFile()
        File(file.path + "-wal").writeText("a log left")

        damage().found(open = false)

        assertFalse(File(file.path + "-wal").exists())
        assertEquals("kept before", kept.readText())
        assertEquals("its log", File(kept.path + "-wal").readText())
        assertEquals("Told after its rescue", 0, resets)
    }

    /**
     * A copy no rescue is owed for, which nothing in the app would ever read, is deleted with its
     * log when a reset finds it, and the user told that nothing came back.
     */
    @Test
    fun aCopyNoRescueIsOwedForIsDeleted() {
        kept.writeText("kept before")
        File(kept.path + "-wal").writeText("its log")

        damage().found(open = false)

        assertTrue(folder.list()!!.isEmpty())
        assertEquals(1, resets)
    }

    /**
     * A process that died after moving the log, before the database itself: the database is still
     * in place, and the log already moved stays with it in the copy.
     */
    @Test
    fun aMoveCutShortIsFinishedWithTheLogItMoved() {
        File(kept.path + "-wal").writeText("its log, moved")
        file.writeText("not a database")

        damage().found(open = false)

        assertFalse(file.exists())
        assertEquals("not a database", kept.readText())
        assertEquals("its log, moved", File(kept.path + "-wal").readText())
    }

    /**
     * A report of damage the check does not confirm repairs nothing, so the next report is checked
     * again: a whole database is never moved aside without a check.
     */
    /**
     * A process that dies while damage found on opening is moved aside, after the log and before
     * the database: the next start moves the rest before the database is opened, so the copy keeps
     * its own log, never the empty one that opening the database would make beside it.
     */
    @Test
    fun aMoveCutShortWhileOpeningIsFinishedBeforeTheNextOpen() {
        file.writeText("not a database")
        File(file.path + "-wal").writeText("its log")
        val dying =
            DamagedDatabase(
                { file },
                {
                    // The process ends once the log is moved, before the database is.
                    if (!File(file.path + "-wal").exists()) error("The process ended")
                    folder
                },
                { resets++ },
            )
        assertTrue(runCatching { dying.found(open = false) }.isFailure)
        assertTrue(file.exists())

        damage().beforeOpen()
        if (file.exists()) {
            // Android opens the database, which makes an empty log, and finds it damaged.
            File(file.path + "-wal").writeText("")
            damage().found(open = false)
        }

        assertFalse(file.exists())
        assertEquals("not a database", kept.readText())
        assertEquals("its log", File(kept.path + "-wal").readText())
    }

    /**
     * The rescue is noted before the note of damage goes, so that a process that ends between the
     * two still rescues the copy at the next open, never leaves it with nothing to read it.
     */
    @Test
    fun theRescueIsNotedBeforeTheNoteOfDamageGoes() {
        file.writeText("not a database")
        val damaged = File(folder, "radiohz.db.damaged")
        val dying =
            DamagedDatabase(
                { file },
                {
                    // The process ends once the database is moved and its note of damage gone.
                    if (kept.exists() && !damaged.exists()) error("The process ended")
                    folder
                },
                { resets++ },
            )

        try {
            dying.found(open = false)
        } catch (_: IllegalStateException) {
            // The process ended there.
        }
        damage().beforeOpen()

        assertEquals(
            listOf("radiohz.db.corrupt", "radiohz.db.rescue"),
            folder.list()!!.sorted(),
        )
        assertEquals("Told after the rescue", 0, resets)
    }

    @Test
    fun aWholeDatabaseReportedTwiceIsCheckedEachTimeAndKept() {
        createNames("Radio")
        val damage = damage()
        damage.found(open = true)
        damage.beforeOpen()

        damage.found(open = true)
        damage.beforeOpen()

        assertEquals(listOf("Radio"), names())
        assertTrue("No note, no copy", folder.list()!!.isEmpty())
        assertEquals(0, resets)
    }

    /** Never a loop: damage found again in the process that repaired is not repaired again. */
    @Test
    fun damageFoundAgainAfterARepairIsNotRepairedTwice() {
        createNames("a", "B", "c")
        outOfOrder()
        val damage = damage()
        damage.found(open = true)
        damage.beforeOpen()
        assertTrue("Repaired", whole())

        damage.found(open = true)
        damage.beforeOpen()

        assertFalse("Moved aside without a second repair", file.exists())
        assertTrue(kept.exists())
    }

    /**
     * A note left empty, as a full disk or a loss of power can leave one, is taken for a report of
     * damage to check, never for one to move aside.
     */
    @Test
    fun anEmptyNoteIsCheckedNotTakenForAReset() {
        createNames("Radio")
        File(folder, "radiohz.db.damaged").writeText("")

        damage().beforeOpen()

        assertEquals(listOf("Radio"), names())
        assertTrue("No note, no copy", folder.list()!!.isEmpty())
    }

    /**
     * A check that cannot run, as when the file cannot be opened at that moment, moves nothing: the
     * note stays for the next open, and the failure goes on to the open.
     */
    @Test
    fun aCheckThatCannotRunKeepsTheDatabaseAndTheNote() {
        createNames("Radio")
        damage().found(open = true)
        file.setReadable(false)
        file.setWritable(false)

        val failure = runCatching { damage().beforeOpen() }.exceptionOrNull()

        file.setReadable(true)
        file.setWritable(true)
        assertTrue("$failure", failure is android.database.sqlite.SQLiteException)
        assertEquals(listOf("Radio"), names())
        assertEquals(listOf("radiohz.db.damaged"), folder.list()!!.toList())
        assertEquals(0, resets)
    }

    /** A new database that is damaged at once does not take the place of the user's copy. */
    @Test
    fun theFirstCopyKeptInAProcessStays() {
        val damage = damage()
        file.writeText("the user's")
        damage.found(open = false)
        file.writeText("new and damaged")

        damage.found(open = false)

        assertFalse(file.exists())
        assertEquals("the user's", kept.readText())
        assertEquals(
            "Neither told yet: the first's rescue tells what came back of the user's data",
            0,
            resets,
        )
    }

    /** Through Room, as the app builds it: rows written are read back after closing. */
    @Test
    fun theAppsDatabaseWorksThroughTheFactory() = runTest {
        roomDatabase().run {
            stationDao().upsert(listOf(station("s1")))
            favouriteDao().insert(FavouriteEntity("s1", 0, Instant.EPOCH, null))
            close()
        }

        roomDatabase().run {
            assertEquals(listOf("s1"), favouriteDao().idsInYourOrder())
            close()
        }
        assertEquals(0, resets)
    }

    /** Damage found while opening the app's database: kept aside, and an empty database opened. */
    @Test
    fun theAppsDatabaseThatCannotBeOpenedIsReplacedByAnEmptyOne() = runTest {
        roomDatabase().run {
            stationDao().upsert(listOf(station("s1")))
            openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.count }
            close()
        }
        val database = context.getDatabasePath(ROOM_FILE)
        RandomAccessFile(database, "rw").use { it.write(ByteArray(100) { 0x5A }) }

        roomDatabase().run {
            assertEquals(null, stationDao().stationEntity("s1"))
            stationDao().upsert(listOf(station("s2")))
            close()
        }

        assertEquals(1, resets)
        assertNothingLeftButTheRecordingsNote()
    }

    /**
     * Damage Room's own reads find as it opens the database (its identity check reads
     * room_master_table) is dealt with at once, and the open goes on with an empty database.
     */
    @Test
    fun damageFoundWhileRoomOpensTheDatabaseIsDealtWithAtOnce() = runTest {
        val (page, size) =
            roomDatabase().run {
                stationDao().upsert(listOf(station("s1")))
                val db = openHelper.writableDatabase
                val page =
                    db.query("SELECT rootpage FROM sqlite_master WHERE name = 'room_master_table'")
                        .use {
                            it.moveToFirst()
                            it.getLong(0)
                        }
                val size =
                    db.query("PRAGMA page_size").use {
                        it.moveToFirst()
                        it.getInt(0)
                    }
                db.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.count }
                close()
                page to size
            }
        RandomAccessFile(context.getDatabasePath(ROOM_FILE), "rw").use {
            it.seek((page - 1) * size)
            it.write(ByteArray(size) { 0x5A })
        }

        roomDatabase().run {
            assertEquals(
                "A cached station is not the user's",
                null,
                stationDao().stationEntity("s1"),
            )
            close()
        }

        assertEquals("None of the user's data was lost", 0, resets)
        assertNothingLeftButTheRecordingsNote()
    }

    /**
     * A database whose schema Room cannot verify at its version, as one a build with another schema
     * left, or one whose record of its schema was damaged: no later open could read it, so it is
     * kept aside at once, and the open goes on with an empty database.
     */
    @Test
    fun aDatabaseRoomCannotVerifyIsReplacedByAnEmptyOne() = runTest {
        roomDatabase().run {
            stationDao().upsert(listOf(station("s1")))
            openHelper.writableDatabase.execSQL(
                "UPDATE room_master_table SET identity_hash = 'another schema'",
            )
            close()
        }

        roomDatabase().run {
            assertEquals(null, stationDao().stationEntity("s1"))
            stationDao().upsert(listOf(station("s2")))
            close()
        }

        assertEquals("None of the user's data was lost", 0, resets)
        assertNothingLeftButTheRecordingsNote()
    }

    /**
     * Damage only in the Icecast directory's text index, a cache: the index is rebuilt from its
     * table, and nothing else changes. `REINDEX` does not rebuild a full-text index.
     */
    @Test
    fun damageInTheIcecastSearchIndexIsRepairedInPlace() = runTest {
        roomDatabase().run {
            stationDao().upsert(listOf(station(STATION)))
            favouriteDao().insert(FavouriteEntity(STATION, 0, Instant.EPOCH, null))
            icecastDao()
                .insertEntries(
                    listOf(
                        IcecastEntryEntity(
                            1,
                            STATION,
                            "Harbour Jazz",
                            "https://a.example/",
                            "",
                            "",
                            0,
                        ),
                    ),
                )
            val db = openHelper.writableDatabase
            db.execSQL("UPDATE icecast_search_segdir SET root = randomblob(64)")
            db.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.count }
            close()
        }
        File(context.noBackupFilesDir, "$ROOM_FILE.damaged").writeText("repair")

        roomDatabase().run {
            assertEquals(listOf(STATION), favouriteDao().idsInYourOrder())
            val found =
                openHelper.writableDatabase
                    .query("SELECT rowid FROM icecast_search WHERE icecast_search MATCH 'harbour'")
                    .use { it.count }
            assertEquals(1, found)
            close()
        }

        assertEquals(0, resets)
        assertFalse(File(context.noBackupFilesDir, "$ROOM_FILE.corrupt").exists())
    }

    /**
     * Only Room's own refusal of a schema it cannot verify takes the database for unusable: any
     * other failure as Room opens it is a mistake in the code, and goes on unchanged.
     */
    @Test
    fun anotherFailureWhileRoomOpensIsNotTakenForASchemaItCannotVerify() {
        val mistake = IllegalStateException("A mistake")
        val room =
            object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(1) {
                override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) = Unit

                override fun onUpgrade(
                    db: androidx.sqlite.db.SupportSQLiteDatabase,
                    oldVersion: Int,
                    newVersion: Int,
                ) = Unit

                override fun onOpen(db: androidx.sqlite.db.SupportSQLiteDatabase) = throw mistake
            }
        val helper = KeepingOpenHelperFactory {}
            .create(
                androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                    .name(ROOM_FILE)
                    .callback(room)
                    .build(),
            )

        val failure = runCatching { helper.writableDatabase }.exceptionOrNull()
        helper.close()

        assertEquals(mistake, failure)
        assertTrue(context.noBackupFilesDir.list()!!.none { it.startsWith(ROOM_FILE) })
    }

    /**
     * The log cut short, as power lost while a change was written to it: SQLite reads the log up to
     * its last whole change, so the change cut short is lost, the one before kept, and nothing is
     * taken for damage.
     */
    @Test
    fun aLogCutShortLosesOnlyTheChangeItWasWriting() = runTest {
        val database = context.getDatabasePath(ROOM_FILE)
        val log = File(database.path + "-wal")
        val saved = temporary.newFolder("saved")
        roomDatabase().run {
            stationDao().upsert(listOf(station("s1")))
            stationDao().upsert(listOf(station("s2")))
            // As power left it: the database and its log, the log not yet written into it.
            database.copyTo(File(saved, "db"))
            log.copyTo(File(saved, "wal"))
            close()
        }
        context.deleteDatabase(ROOM_FILE)
        File(saved, "db").copyTo(database)
        val written = File(saved, "wal").readBytes()
        log.writeBytes(written.copyOf(written.size - 100))

        roomDatabase().run {
            assertEquals("Radio", stationDao().stationEntity("s1")?.name)
            assertEquals(null, stationDao().stationEntity("s2"))
            close()
        }

        assertEquals(0, resets)
        assertTrue(context.noBackupFilesDir.list()!!.none { it.startsWith(ROOM_FILE) })
    }

    /** The copy kept aside, once rescued, is deleted with its notes, but the recorder's. */
    private fun assertNothingLeftButTheRecordingsNote() =
        assertEquals(
            listOf("$ROOM_FILE.recordings"),
            context.noBackupFilesDir.list()!!.filter { it.startsWith(ROOM_FILE) },
        )

    private fun roomDatabase() = RadioHzDatabase.build(context, { resets++ }, ROOM_FILE)

    private fun createNames(vararg names: String) {
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("CREATE TABLE names (name TEXT NOT NULL)")
            db.execSQL("CREATE INDEX names_name ON names (name COLLATE NOCASE)")
            names.forEach { db.execSQL("INSERT INTO names (name) VALUES (?)", arrayOf(it)) }
        }
    }

    private fun names(): List<String> =
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT name FROM names ORDER BY rowid", null).use {
                buildList { while (it.moveToNext()) add(it.getString(0)) }
            }
        }

    private fun whole(): Boolean =
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("PRAGMA integrity_check", null).use {
                it.moveToFirst() && it.getString(0) == "ok" && it.count == 1
            }
        }

    private fun station(id: String) =
        StationEntity(id, "Radio", "", "", "", "", "", "", "", "", 0, false)

    /** Puts the index on the names out of order, as after a change of language. */
    private fun outOfOrder() =
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use {
            it.execSQL("PRAGMA writable_schema = ON")
            it.execSQL(
                "UPDATE sqlite_master SET sql = 'CREATE INDEX names_name ON names (name)' " +
                    "WHERE name = 'names_name'",
            )
        }

    private companion object {
        const val ROOM_FILE = "keeping-factory-test.db"
        const val STATION = "00000000-0000-4000-8000-000000000001"
    }
}

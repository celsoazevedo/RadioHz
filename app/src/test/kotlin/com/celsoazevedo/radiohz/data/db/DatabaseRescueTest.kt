package com.celsoazevedo.radiohz.data.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.stationRow
import java.io.File
import java.io.RandomAccessFile
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/data.md, a damaged database: what the rescue reads back from a database kept aside, through
 * the app's own open, with pages of its file damaged as they are on a device: damage only in a
 * cache keeps everything and says nothing; damage in the user's tables costs only the rows of the
 * pages it touched, and the user is told what came back. Once the rescue has committed, whatever
 * came back, the copy and its note are deleted.
 */
@RunWith(AndroidJUnit4::class)
class DatabaseRescueTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val file by lazy { context.getDatabasePath(FILE) }
    private val told = mutableListOf<Rescued>()
    private val now = Instant.now().truncatedTo(ChronoUnit.MILLIS)

    @Before
    @After
    fun delete() {
        context.deleteDatabase(FILE)
        context.noBackupFilesDir.listFiles { it.name.startsWith(FILE) }?.forEach { it.delete() }
    }

    @Test
    fun damageOnlyInACacheKeepsEveryFavouriteAndSaysNothing() = runTest {
        filled(favourites = 50, listEntries = 3_000)
        damageLeaf("list_entries")

        open().run {
            assertEquals((1..50).map(::testId), favouriteDao().idsInYourOrder())
            assertEquals(20, count("sessions"))
            assertEquals(200, count("tracks"))
            assertEquals(listOf(OWN_LOGO), stationDao().keptFavicons())
            close()
        }

        assertEquals(emptyList<Rescued>(), told)
        assertOnlyTheRecordingsNoteLeft()
    }

    /**
     * Once rescued, the copy is deleted with its log and its note, so that history the user deletes
     * afterwards is kept nowhere; only the note for the recorder stays, for its own look.
     */
    @Test
    fun theCopyIsDeletedOnceTheRescueHasCommitted() = runTest {
        filled(favourites = 50, listEntries = 3_000)
        damageLeaf("list_entries")

        open().run {
            assertEquals(20, count("sessions"))
            historyDao().deleteSessions()
            historyDao().deleteTracks()
            close()
        }

        assertOnlyTheRecordingsNoteLeft()
    }

    /**
     * A process that ends after the rescue committed and before its copy was deleted rescues again
     * at the next open: the rows copied before are left as they are, and the copy goes then.
     */
    @Test
    fun aRescueEndedBeforeItsCopyWentIsMadeAgainAndTheCopyDeleted() = runTest {
        filled(favourites = 3_000, listEntries = 10)
        File(context.noBackupFilesDir, "$FILE.damaged").delete()
        val kept = File(context.noBackupFilesDir, "$FILE.corrupt")
        val saved = File(context.cacheDir, "$FILE.saved")
        assertTrue(file.renameTo(kept))
        kept.copyTo(saved, overwrite = true)
        val database = open()
        val db = database.openHelper.writableDatabase
        val note = File(context.noBackupFilesDir, "$FILE.rescue").apply { createNewFile() }
        rescue(db)
        assertFalse(kept.exists())

        // As the process left them, ended before the copy was deleted.
        assertTrue(saved.renameTo(kept))
        note.createNewFile()
        rescue(db)

        assertEquals(3_000, database.count("favourites"))
        assertEquals(20, database.count("sessions"))
        assertEquals(200, database.count("tracks"))
        assertEquals(emptyList<Rescued>(), told)
        database.close()
        assertOnlyTheRecordingsNoteLeft()
    }

    /**
     * A process that ends once the copy was deleted, before its note was: the rescue was made and
     * told, so the next open deletes the note and says nothing.
     */
    @Test
    fun aRescueNoteWhoseCopyIsGoneIsDeletedAndSaysNothing() = runTest {
        val database = open()
        val db = database.openHelper.writableDatabase
        File(context.noBackupFilesDir, "$FILE.rescue").createNewFile()

        rescue(db)

        assertEquals(emptyList<Rescued>(), told)
        assertTrue(context.noBackupFilesDir.list()!!.none { it.startsWith(FILE) })
        database.close()
    }

    @Test
    fun damageInTheFavouritesCostsOnlyThePagesItTouchedAndIsTold() = runTest {
        filled(favourites = 3_000, listEntries = 10)
        damageLeaf("favourites")

        val back =
            open().run {
                favouriteDao().idsInYourOrder().also { close() }
            }

        assertTrue("Most came back: ${back.size}", back.size in 2_000 until 3_000)
        assertEquals("In their order", back.sortedBy { it.number() }, back)
        assertEquals(listOf(Rescued(Kept.Some, Kept.All)), told)
        assertOnlyTheRecordingsNoteLeft()
    }

    /**
     * The user's edits of stations come back with the stations they edit, those of a cached list
     * among them, which nothing else of the user's refers to.
     */
    @Test
    fun theUsersEditsComeBackWithTheirStations() = runTest {
        filled(favourites = 5, listEntries = 3_000)
        rawDatabase {
            execSQL(
                "INSERT INTO station_edits VALUES (?, 'Mine', ?, 'https://mine.example/')",
                arrayOf(testId(2_000), OWN_LOGO),
            )
            execSQL(
                "INSERT INTO station_edits VALUES (?, NULL, NULL, 'https://mine.example/')",
                arrayOf(testId(3)),
            )
        }
        damageLeaf("list_entries")

        open().run {
            assertEquals(
                StationEditEntity(testId(2_000), "Mine", OWN_LOGO, "https://mine.example/"),
                stationDao().edit(testId(2_000)),
            )
            assertEquals(
                StationEditEntity(testId(3), null, null, "https://mine.example/"),
                stationDao().edit(testId(3)),
            )
            assertNotNull(stationDao().stationEntity(testId(2_000)))
            close()
        }
        assertEquals(emptyList<Rescued>(), told)
    }

    /**
     * A copy of version 1, kept aside for damage in a cache before it was migrated, had no edits of
     * stations, no record of the stations whose recordings are converted, no format converted from
     * and no alarms: it loses nothing for them, its recordings come back as converted from nothing,
     * and nothing is said.
     */
    @Test
    fun aCopyOfVersionOneLosesNothingForWhatLaterVersionsAdded() = runTest {
        filled(favourites = 5, listEntries = 3_000)
        rawDatabase {
            execSQL(recording(1, null))
            execSQL("DROP TABLE station_edits")
            execSQL("DROP TABLE station_conversions")
            execSQL("DROP TABLE alarms")
            execSQL("DROP TABLE play_reports")
            execSQL("ALTER TABLE recordings DROP COLUMN converted_from")
            version = 1
        }
        damageLeaf("list_entries")

        open().run {
            assertEquals(5, favouriteDao().idsInYourOrder().size)
            assertEquals(200, count("tracks"))
            assertEquals(0, count("station_edits"))
            assertEquals(listOf(1L to null), convertedFrom())
            close()
        }
        assertEquals(emptyList<Rescued>(), told)
        assertOnlyTheRecordingsNoteLeft()
    }

    /**
     * The user's alarms come back as they were, on or off, with their stations, those of a cached
     * list among them, which nothing else of the user's refers to.
     */
    @Test
    fun theUsersAlarmsComeBackWithTheirStations() = runTest {
        filled(favourites = 5, listEntries = 3_000)
        val weekly = alarm(1, testId(2_000)).copy(days = 0b0011111, snoozedUntil = now, snoozes = 2)
        val once = alarm(4, testId(3)).copy(on = false, snoozeLimit = 3, playMinutes = null)
        rawDatabase { listOf(weekly, once).forEach { insert(it) } }
        damageLeaf("list_entries")

        open().run {
            assertEquals(listOf(weekly, once), alarmDao().alarms().first().map { it.alarm })
            assertNotNull(stationDao().stationEntity(testId(2_000)))
            close()
        }
        assertEquals(emptyList<Rescued>(), told)
    }

    /**
     * An alarm at no time of day is lost, and the user told so with the favourites; one with
     * choices the app does not offer is kept, with the default of each.
     */
    @Test
    fun anAlarmIsLostOnlyWhenItCannotRing() = runTest {
        filled(favourites = 5, listEntries = 3_000)
        rawDatabase {
            insert(alarm(1, testId(1)).copy(hour = 24))
            insert(alarm(2, testId(1)).copy(riseSeconds = 7, snoozeMinutes = 0, playMinutes = -1))
        }
        damageLeaf("list_entries")

        open().run {
            val asNew = alarm(2, testId(1)).copy(riseSeconds = 30, snoozeMinutes = 5)
            assertEquals(listOf(asNew), alarmDao().alarms().first().map { it.alarm })
            close()
        }
        assertEquals(listOf(Rescued(Kept.Some, Kept.All)), told)
    }

    /**
     * A recording comes back with the format it was converted from, one the app does not know as
     * none, and the recording kept. What was learned of each station's recordings is not read back:
     * it is learned again.
     */
    @Test
    fun aRecordingComesBackWithTheFormatItWasConvertedFrom() = runTest {
        filled(favourites = 5, listEntries = 3_000)
        rawDatabase {
            execSQL(recording(1, "aac_plus"))
            execSQL(recording(2, null))
            execSQL(recording(3, "alac"))
            execSQL("INSERT INTO station_conversions VALUES (?, 1, 2, 0)", arrayOf(testId(1)))
        }
        damageLeaf("list_entries")

        open().run {
            assertEquals(listOf(1L to "aac_plus", 2L to null, 3L to null), convertedFrom())
            assertEquals(0, count("station_conversions"))
            close()
        }
        assertEquals(emptyList<Rescued>(), told)
    }

    /**
     * The stations to report as played, and when they were last made ready, are not the user's
     * data: they are not read back, and nothing is said of them (docs/data.md, play reports).
     */
    @Test
    fun theStationsToReportAreNotReadBack() = runTest {
        filled(favourites = 5, listEntries = 3_000)
        rawDatabase {
            execSQL("INSERT INTO play_reports VALUES (?, 1)", arrayOf(testId(1)))
            execSQL("INSERT INTO refresh_times VALUES ('play_reports', 1000)")
        }
        damageLeaf("list_entries")

        open().run {
            assertEquals(5, favouriteDao().idsInYourOrder().size)
            assertEquals(emptyList<PlayReportEntity>(), playReportDao().reports())
            assertNull(referenceDao().refreshTime("play_reports"))
            close()
        }
        assertEquals(emptyList<Rescued>(), told)
    }

    /**
     * An edit of a station the user added, which no build makes, fails the checks: it is lost, and
     * the user told so with the favourites.
     */
    @Test
    fun anEditOfAStationTheUserAddedIsLost() = runTest {
        filled(favourites = 5, listEntries = 3_000)
        rawDatabase {
            execSQL("INSERT INTO station_edits VALUES (?, 'Mine', NULL, NULL)", arrayOf(testId(1)))
        }
        damageLeaf("list_entries")

        open().run {
            assertEquals(null, stationDao().edit(testId(1)))
            assertEquals(5, favouriteDao().idsInYourOrder().size)
            close()
        }
        assertEquals(listOf(Rescued(Kept.Some, Kept.All)), told)
    }

    @Test
    fun aCopyThatCannotBeReadAtAllIsToldAsNothingBack() = runTest {
        filled(favourites = 5, listEntries = 10)
        RandomAccessFile(file, "rw").use { it.write(ByteArray(100) { 0x5A }) }

        open().run {
            assertEquals(emptyList<String>(), favouriteDao().idsInYourOrder())
            close()
        }

        assertEquals(listOf(Rescued.NOTHING), told)
        assertOnlyTheRecordingsNoteLeft()
    }

    /** Every value is checked as a backup's: a row that fails the checks is lost. */
    @Test
    fun rowsThatFailTheChecksAreLost() = runTest {
        filled(favourites = 3, listEntries = 10)
        rawDatabase {
            // A session last heard before it started, and a track with no song.
            execSQL("UPDATE sessions SET last_heard_at = started_at - 1 WHERE id = 1")
            execSQL("UPDATE tracks SET text = '' WHERE id = 1")
        }
        damageLeaf("list_entries")

        open().run {
            assertEquals(19, count("sessions"))
            assertEquals(199, count("tracks"))
            close()
        }
        assertEquals(listOf(Rescued(Kept.All, Kept.Some)), told)
    }

    /**
     * The scale the app is built for: 5,000 favourites, 10,000 sessions and 100,000 tracks are read
     * back whole; the time it takes is printed.
     */
    @Test
    fun aDatabaseAtScaleIsReadBackWhole() = runTest {
        filled(favourites = 5_000, listEntries = 3_000, sessions = 10_000, tracks = 100_000)
        damageLeaf("list_entries")

        val started = System.nanoTime()
        val database = open()
        database.openHelper.writableDatabase
        val took = (System.nanoTime() - started) / 1_000_000
        println("RESCUE_AT_SCALE ${took} ms")
        database.run {
            assertEquals(5_000, favouriteDao().idsInYourOrder().size)
            assertEquals(10_000, count("sessions"))
            assertEquals(100_000, count("tracks"))
            close()
        }
        assertEquals(emptyList<Rescued>(), told)
    }

    /**
     * A phone too full for the rescue, as a cap on the database's pages makes it: SQLite rolls the
     * rescue's transaction back by itself, the note stays and the user is told nothing; the next
     * open, with room, reads everything back.
     */
    @Test
    fun aRescueAFullDiskStopsIsTriedAgainAtTheNextOpen() = runTest {
        filled(favourites = 3_000, listEntries = 10)
        // Kept aside with the rescue owed, as a reset leaves it.
        File(context.noBackupFilesDir, "$FILE.damaged").delete()
        assertTrue(file.renameTo(File(context.noBackupFilesDir, "$FILE.corrupt")))
        val database = open()
        val db = database.openHelper.writableDatabase
        val note = File(context.noBackupFilesDir, "$FILE.rescue").apply { createNewFile() }

        db.maxPages(db.pages())
        rescue(db)

        assertTrue("The rescue still owed", note.exists())
        assertTrue("The copy kept for it", File(context.noBackupFilesDir, "$FILE.corrupt").exists())
        assertEquals(emptyList<Rescued>(), told)
        assertEquals(0, database.count("favourites"))

        db.maxPages(Int.MAX_VALUE.toLong())
        rescue(db)

        assertEquals(3_000, database.count("favourites"))
        assertEquals(200, database.count("tracks"))
        assertEquals(emptyList<Rescued>(), told)
        database.close()
        assertOnlyTheRecordingsNoteLeft()
    }

    /**
     * A copy kept aside in the journal mode Room uses on a low-RAM phone (TRUNCATE), with the
     * journal of a transaction a process left unfinished: SQLite must roll it back before the copy
     * can be read, which a read-only connection cannot, so the copy is opened to write, and its
     * last committed state read back whole.
     */
    @Test
    fun aCopyWithAnUnfinishedTransactionIsReadBackAsLastCommitted() = runTest {
        filled(favourites = 1_000, listEntries = 10)
        File(context.noBackupFilesDir, "$FILE.damaged").delete()
        val kept = File(context.noBackupFilesDir, "$FILE.corrupt")
        rawDatabase {
            rawQuery("PRAGMA journal_mode = TRUNCATE", null).use { it.moveToFirst() }
            // A small page cache, so that the transaction writes pages into the file itself.
            rawQuery("PRAGMA cache_size = 1", null).use { it.moveToFirst() }
            beginTransaction()
            try {
                execSQL("DELETE FROM favourites")
                // Copied while the transaction is open, as a process ended now leaves the files.
                file.copyTo(kept)
                File(file.path + "-journal").copyTo(File(kept.path + "-journal"))
            } finally {
                endTransaction()
            }
        }
        assertTrue("A journal to roll back", File(kept.path + "-journal").length() > 0)
        assertTrue(context.deleteDatabase(FILE))
        File(context.noBackupFilesDir, "$FILE.rescue").createNewFile()

        open().run {
            assertEquals(1_000, favouriteDao().idsInYourOrder().size)
            assertEquals(200, count("tracks"))
            close()
        }

        assertEquals(emptyList<Rescued>(), told)
    }

    /**
     * A copy of a newer version, as an older build meets after a downgrade: the tables and columns
     * the rescue knows are read back, a new column and a new table left behind; a table whose
     * columns are not all there, as one a newer version changed, is not read at all, and counts as
     * lost, without a search through its rows for some that can be read.
     */
    @Test
    fun aCopyOfANewerVersionIsReadAsFarAsItsColumnsAreKnown() = runTest {
        filled(favourites = 50, listEntries = 10, tracks = 100_000)
        File(context.noBackupFilesDir, "$FILE.damaged").delete()
        rawDatabase {
            execSQL("ALTER TABLE favourites ADD COLUMN note TEXT")
            execSQL("ALTER TABLE tracks RENAME COLUMN text TO song")
            execSQL("CREATE TABLE playlists (id INTEGER PRIMARY KEY, name TEXT)")
            execSQL("UPDATE room_master_table SET identity_hash = 'a newer schema'")
            version = NEWER
        }

        val started = System.nanoTime()
        open().run {
            assertEquals((1..50).map(::testId), favouriteDao().idsInYourOrder())
            assertEquals(20, count("sessions"))
            assertEquals(0, count("tracks"))
            close()
        }
        val took = (System.nanoTime() - started) / 1_000_000

        assertEquals(listOf(Rescued(Kept.All, Kept.Some)), told)
        assertTrue("Not searched row by row: $took ms", took < 5_000)
        assertOnlyTheRecordingsNoteLeft()
    }

    /** A table a newer version changed that has no rows loses none, and nothing is said. */
    @Test
    fun anEmptyTableANewerVersionChangedLosesNothing() = runTest {
        filled(favourites = 5, listEntries = 10)
        File(context.noBackupFilesDir, "$FILE.damaged").delete()
        rawDatabase {
            execSQL("ALTER TABLE recordings DROP COLUMN volume")
            execSQL("UPDATE room_master_table SET identity_hash = 'a newer schema'")
            version = NEWER
        }

        open().run {
            assertEquals(5, favouriteDao().idsInYourOrder().size)
            assertEquals(200, count("tracks"))
            close()
        }

        assertEquals(emptyList<Rescued>(), told)
        assertOnlyTheRecordingsNoteLeft()
    }

    /** An alarm that rings once at 7:30, with every choice at its default. */
    private fun alarm(id: Long, stationId: String) =
        AlarmEntity(id, stationId, 7, 30, 0, true, 60, 10, null, 30, false, null, 0, now)

    private fun SQLiteDatabase.insert(alarm: AlarmEntity) =
        with(alarm) {
            execSQL(
                "INSERT INTO alarms VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                arrayOf<Any?>(
                    id,
                    stationId,
                    hour,
                    minute,
                    days,
                    if (on) 1 else 0,
                    riseSeconds,
                    snoozeMinutes,
                    snoozeLimit,
                    playMinutes,
                    if (vibrate) 1 else 0,
                    snoozedUntil?.toEpochMilli(),
                    snoozes,
                    savedAt.toEpochMilli(),
                ),
            )
        }

    private fun open() = RadioHzDatabase.build(context, { told += it }, FILE)

    /** The rescue owed, as the next open makes it, in a new process. */
    private fun rescue(db: SupportSQLiteDatabase) =
        DamagedDatabase({ file }, { context.noBackupFilesDir }, { told += it }).afterOpen(db)

    /**
     * The copy, its log and the rescue's note were deleted, and the note for the recorder, which
     * its own look deletes, is all that is left of the reset.
     */
    private fun assertOnlyTheRecordingsNoteLeft() =
        assertEquals(
            listOf("$FILE.recordings"),
            context.noBackupFilesDir.list()!!.filter { it.startsWith(FILE) },
        )

    private fun SupportSQLiteDatabase.pages(): Long =
        query("PRAGMA page_count").use {
            it.moveToFirst()
            it.getLong(0)
        }

    /**
     * Caps the database at [pages] pages, as a full disk stops it growing, on the connection that
     * writes: the one a transaction holds.
     */
    private fun SupportSQLiteDatabase.maxPages(pages: Long) {
        beginTransaction()
        try {
            query("PRAGMA max_page_count = $pages").use { it.moveToFirst() }
            setTransactionSuccessful()
        } finally {
            endTransaction()
        }
    }

    private fun RadioHzDatabase.count(table: String): Int =
        openHelper.writableDatabase.query("SELECT COUNT(*) FROM $table").use {
            it.moveToFirst()
            it.getInt(0)
        }

    private fun String.number() = substringAfterLast('-').toInt()

    /** Each recording's ID with the format it was converted from, as stored. */
    private fun RadioHzDatabase.convertedFrom(): List<Pair<Long, String?>> =
        openHelper.writableDatabase
            .query("SELECT id, converted_from FROM recordings ORDER BY id")
            .use {
                buildList {
                    while (it.moveToNext()) add(it.getLong(0) to it.getString(1))
                }
            }

    /**
     * A statement that adds a recording [id] of the first favourite, converted from [from], or a
     * copy.
     */
    private fun recording(id: Long, from: String?) =
        "INSERT INTO recordings VALUES ($id, '${testId(1)}', ${now.toEpochMilli()}, 60000, " +
            "1000000, 'opus', 'content://media/$id', '$id.opus', 0, 'phone', " +
            "'external_primary', ${from?.let { "'$it'" } ?: "NULL"})"

    /**
     * The app's database, closed, with [favourites] favourites, the first of them a station the
     * user added with a logo from the device; 20 or [sessions] sessions and 200 or [tracks] tracks
     * of the first favourite; and a cached list of [listEntries] stations. A note says damage was
     * found in it, as the statement that met it leaves.
     */
    private suspend fun filled(
        favourites: Int,
        listEntries: Int,
        sessions: Int = 20,
        tracks: Int = 200,
    ) {
        RadioHzDatabase.build(context, {}, FILE).run {
            val stations =
                (1..maxOf(favourites, listEntries)).map { stationRow(it).copy(id = testId(it)) }
            val own = stations[0].copy(source = StoredSource.OWN, favicon = OWN_LOGO)
            backupDao().insertStations(listOf(own) + stations.drop(1))
            backupDao()
                .insertFavourites(
                    (1..favourites).map {
                        FavouriteEntity(testId(it), it - 1, now.minusSeconds(it.toLong()), null)
                    },
                )
            val start = now.minusSeconds(10L * sessions + 100)
            backupDao()
                .insertSessions(
                    (1..sessions).map {
                        val at = start.plusSeconds(10L * it)
                        SessionEntity(it.toLong(), testId(1), at, at.plusSeconds(5), at, true)
                    },
                )
            backupDao()
                .insertTracks(
                    (1..tracks).map {
                        TrackEntity(
                            it.toLong(),
                            testId(1),
                            (it % sessions + 1).toLong(),
                            start.plusSeconds(it.toLong()),
                            "Artist $it - Title $it",
                            "Artist $it",
                            "Title $it",
                        )
                    },
                )
            val db = openHelper.writableDatabase
            db.execSQL(
                "INSERT INTO lists (id, `key`, fetched_at, opened_at, next_offset) " +
                    "VALUES (1, 'popular', 0, 0, NULL)",
            )
            db.beginTransaction()
            for (n in 1..listEntries) {
                db.execSQL(
                    "INSERT INTO list_entries (list_id, position, station_id) VALUES (1, ?, ?)",
                    arrayOf<Any>(n, testId(n)),
                )
            }
            db.setTransactionSuccessful()
            db.endTransaction()
            db.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.count }
            close()
        }
        File(context.noBackupFilesDir, "$FILE.damaged").writeText("repair")
    }

    private fun rawDatabase(block: SQLiteDatabase.() -> Unit) =
        SQLiteDatabase.openDatabase(
                file.path,
                null,
                SQLiteDatabase.OPEN_READWRITE,
            )
            .use(block)

    /**
     * Overwrites a leaf page in the middle of [table]'s tree with bytes no page holds, as damage
     * leaves one: the rows of that page cannot be read, and the others can.
     */
    private fun damageLeaf(table: String) {
        val (root, size) =
            SQLiteDatabase.openDatabase(
                    file.path,
                    null,
                    SQLiteDatabase.OPEN_READONLY,
                )
                .use { db ->
                    val root =
                        db.rawQuery(
                                "SELECT rootpage FROM sqlite_master WHERE name = ?",
                                arrayOf(table),
                            )
                            .use {
                                it.moveToFirst()
                                it.getLong(0)
                            }
                    val size =
                        db.rawQuery("PRAGMA page_size", null).use {
                            it.moveToFirst()
                            it.getInt(0)
                        }
                    root to size
                }
        RandomAccessFile(file, "rw").use { raf ->
            val leaves = leaves(raf, root, size)
            val leaf = leaves[leaves.size / 2]
            raf.seek((leaf - 1) * size)
            raf.write(ByteArray(size) { 0x5A })
        }
    }

    /** The leaf pages of the b-tree whose root is [page], in key order. */
    private fun leaves(raf: RandomAccessFile, page: Long, size: Int): List<Long> {
        val bytes = ByteArray(size)
        raf.seek((page - 1) * size)
        raf.readFully(bytes)
        val header = if (page == 1L) 100 else 0
        val type = bytes[header].toInt() and 0xFF
        // 0x0D a table leaf, 0x0A an index leaf; 0x05 and 0x02 interior pages.
        if (type == 0x0D || type == 0x0A) return listOf(page)
        val cells = bytes.u16(header + 3)
        val children =
            (0 until cells).map { bytes.u32(bytes.u16(header + 12 + 2 * it)) } +
                bytes.u32(header + 8)
        return children.flatMap { leaves(raf, it, size) }
    }

    private fun ByteArray.u16(at: Int) =
        ((this[at].toInt() and 0xFF) shl 8) or (this[at + 1].toInt() and 0xFF)

    private fun ByteArray.u32(at: Int): Long =
        ((this[at].toLong() and 0xFF) shl 24) or
            ((this[at + 1].toLong() and 0xFF) shl 16) or
            ((this[at + 2].toLong() and 0xFF) shl 8) or
            (this[at + 3].toLong() and 0xFF)

    private companion object {
        const val FILE = "rescue-test.db"

        /** A version no build has yet. */
        const val NEWER = 1_000

        val OWN_LOGO = "own-logo:" + "a".repeat(64)

        fun testId(n: Int) = "00000000-0000-4000-8000-%012d".format(Locale.ROOT, n)
    }
}

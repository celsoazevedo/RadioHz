package com.celsoazevedo.radiohz.data

import android.graphics.BitmapFactory
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.db.AlarmEntity
import com.celsoazevedo.radiohz.data.db.FavouriteEntity
import com.celsoazevedo.radiohz.data.db.PlayReportEntity
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.db.RecordingEntity
import com.celsoazevedo.radiohz.data.db.RefreshTimeEntity
import com.celsoazevedo.radiohz.data.db.SessionEntity
import com.celsoazevedo.radiohz.data.db.StationEditEntity
import com.celsoazevedo.radiohz.data.db.StoredSource
import com.celsoazevedo.radiohz.data.db.TrackEntity
import com.celsoazevedo.radiohz.data.image.MAX_OWN_LOGO_BYTES
import com.celsoazevedo.radiohz.data.image.OwnLogos
import com.celsoazevedo.radiohz.data.image.TestImages
import com.celsoazevedo.radiohz.data.image.isOwnLogo
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.data.model.FavouritesSort
import com.celsoazevedo.radiohz.data.model.KeepFor
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.Theme
import com.celsoazevedo.radiohz.testing.DebugLogLines
import com.celsoazevedo.radiohz.testing.backgroundWorkScope
import com.celsoazevedo.radiohz.testing.stopAndJoin
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.LockSupport
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/** docs/data.md, backup: the file, the round trip, and files that are not what they claim. */
@RunWith(AndroidJUnit4::class)
class JsonBackupRepositoryTest {
    @get:Rule val folder = TemporaryFolder()

    @get:Rule val log = DebugLogLines()

    private val scope = backgroundWorkScope()
    private val database = inMemoryDatabase()
    private var inUse: String? = null
    private val history = RoomHistoryRepository(database, scope) { inUse }
    private val settings by lazy {
        DataStoreSettingsRepository(
            PreferenceDataStoreFactory.create(scope = scope) {
                File(folder.root, "settings.preferences_pb")
            },
            wallpaperAvailable = true,
        ) {
            null
        }
    }
    private val transferFolder by lazy { File(folder.root, "transfer") }
    private val ownLogos by lazy { OwnLogos({ File(folder.root, "own_logos") }) }
    private val backup by lazy {
        JsonBackupRepository(
            database,
            settings,
            history::endSessionsInProgress,
            { transferFolder },
            ownLogos,
        ) {
            T0
        }
    }
    private val server = ApiTestServer()
    private val favourites =
        RoomFavouriteRepository(database, server.api(database, TestTime())) { T0 }

    @After
    fun close() {
        scope.stopAndJoin()
        server.close()
        database.close()
    }

    @Test
    fun theSuggestedNameIsTheLocalTimeToTheSecond() {
        assertEquals(
            "RadioHz_Backup_20261206-211459.json",
            backupFileName(LocalDateTime.of(2026, 12, 6, 21, 14, 59)),
        )
    }

    /**
     * docs/features/settings-and-menu.md, the debug log: each transfer's start and end, the kinds
     * it carries with their counts, and why one failed; never what the records hold.
     */
    @Test
    fun aTransferGoesInTheDebugLogInKindsAndCounts() = runTest {
        fill(database)
        val file = export()
        log.on()

        backup.export(setOf(BackupType.Favourites)) { ByteArrayOutputStream() }
        assertEquals(ImportResult.Imported, backup.import { ByteArrayInputStream(file) })
        val notABackup = "not a backup".toByteArray()
        assertEquals(ImportResult.NotABackup, backup.import { ByteArrayInputStream(notABackup) })
        assertTrue(
            runCatching { backup.export { throw IOException("Cannot be opened") } }.isFailure,
        )

        val lines = log.lines("backup: ")
        assertEquals(
            listOf(
                "backup: Export started",
                "backup: Export holds Favourites",
                "backup: # records written",
                "backup: Export ended: Exported",
                "backup: Read started",
                "backup: Read ended",
                "backup: Import started",
                "backup: Import takes ...",
                "backup: Import ended: Imported",
                "backup: Read started",
                "backup: Read ended: NotABackup",
                "backup: Export started",
                "backup: Export holds Favourites, OwnStations, StationEdits, Alarms, History, " +
                    "Tracks, Settings",
                "backup: # records written",
                "backup: Export failed: IOException",
            ),
            lines.map { it.replace(Regex("takes .+"), "takes ...").replace(Regex("""\d+"""), "#") },
        )
        val importing = lines[7]
        assertTrue(
            importing,
            importing.matches(Regex("""backup: Import takes Favourites \d+(, \w+ \d+)*""")),
        )
    }

    @Test
    fun whileTheDebugLogIsOffATransferLogsNothing() = runTest {
        fill(database)
        val file = export()

        assertEquals(ImportResult.Imported, backup.import { ByteArrayInputStream(file) })

        assertEquals(emptyList<String>(), log.lines())
    }

    @Test
    fun theFileIsOneJsonArrayHeadedByItsFormatVersion() = runTest {
        val records = Json.parseToJsonElement(export().decodeToString()).jsonArray

        val header = records.first().jsonObject
        assertEquals("radiohz_backup", header["type"]?.jsonPrimitive?.content)
        assertEquals(BACKUP_VERSION, header["version"]?.jsonPrimitive?.int)
        assertEquals("settings", records[1].jsonObject["type"]?.jsonPrimitive?.content)
    }

    @Test
    fun importingAnExportPutsBackSettingsFavouritesHistoryAndTracks() = runTest {
        fill(database)
        settings.update { it.copy(theme = Theme.Pink, pureBlack = true) }
        val file = export()
        val before = snapshot(database)
        replaceEverything()

        assertEquals(ImportResult.Imported, backup.import { ByteArrayInputStream(file) })

        assertEquals(before, snapshot(database))
        assertEquals(Settings(theme = Theme.Pink, pureBlack = true), settings.settings.first())
    }

    /**
     * A backup the first release wrote, kept as it was: [fill]'s data with Pink and pure black, in
     * format version 3. Every later version imports it whole, so that a change to the export, the
     * import or the schema that would leave such a file behind fails here (docs/data.md, import).
     */
    @Test
    fun aBackupOfTheFirstReleaseImportsWhole() = runTest {
        val expected =
            inMemoryDatabase().run {
                fill(this, later = false).let { snapshot(this) }.also { close() }
            }
        val file = checkNotNull(javaClass.getResourceAsStream(FIRST_RELEASE_BACKUP)).readBytes()

        assertEquals(ImportResult.Imported, backup.import { ByteArrayInputStream(file) })

        assertEquals(expected, snapshot(database))
        assertEquals(Settings(theme = Theme.Pink, pureBlack = true), settings.settings.first())
    }

    /**
     * docs/data.md, import: a backup 0.5.0 wrote can hold a song that began to play before its
     * session started, carried there from a listen too short to keep. The session counts it still.
     */
    @Test
    fun aSongThatBeganBeforeItsSessionStaysInIt() = runTest {
        val start = T0.minusSeconds(3_600).toEpochMilli()
        val end = start + 300_000
        val file =
            """[{"type":"radiohz_backup","version":5,"types":["history","tracks"]},""" +
                station(1, source = "radio_browser") +
                "," +
                session(7, startedAt = start, endedAt = end, lastHeardAt = end) +
                "," +
                track(sessionId = 7, playedAt = start - 51_000, text = "Carried - Song") +
                "," +
                track(sessionId = 7, playedAt = start + 120_000, text = "Next - Song") +
                "]"

        assertEquals(ImportResult.Imported, backup.import { file.byteInputStream() })

        val session = checkNotNull(history.session(history.endedSessionIds().single()).first())
        assertEquals(2, session.songCount)
    }

    /**
     * docs/data.md, export: history is read in one transaction, so the file is one moment's history
     * even while the player writes. A session and its track written from another thread as the
     * export, having read the sessions, starts on the tracks must wait for the end of that
     * transaction; read between the two, the track would be in the file without its session.
     */
    @Test
    fun anExportIsOneMomentsHistoryWhileThePlayerWrites() = runTest {
        lateinit var watched: RadioHzDatabase
        val writer = AtomicReference<Thread>()
        fun writeASessionAndItsTrack() {
            val db = watched.openHelper.writableDatabase
            db.beginTransaction()
            try {
                db.execSQL(
                    "INSERT INTO sessions VALUES " +
                        "(100, '${testStationId(1)}', 5000000, 5060000, 5060000, 1)",
                )
                db.execSQL(
                    "INSERT INTO tracks VALUES " +
                        "(NULL, '${testStationId(1)}', 100, 5030000, 'Late', NULL, NULL)",
                )
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
        watched =
            Room.inMemoryDatabaseBuilder(
                    ApplicationProvider.getApplicationContext(),
                    RadioHzDatabase::class.java,
                )
                .setQueryCallback(
                    { sql, _ ->
                        if (sql.startsWith("SELECT * FROM tracks") && writer.get() == null) {
                            val started = thread { writeASessionAndItsTrack() }.also(writer::set)
                            // On once the write is done, or waits for the database's connection.
                            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
                            while (started.isAlive && !waitsForTheDatabase(started)) {
                                check(System.nanoTime() < deadline) {
                                    "The write neither ended nor waited for the database's " +
                                        "connection within 10 seconds: it is " +
                                        "${started.state}, waiting on " +
                                        "${LockSupport.getBlocker(started)}"
                                }
                                Thread.onSpinWait()
                            }
                        }
                    },
                    Runnable::run,
                )
                .build()
        try {
            fill(watched)
            val backUp =
                JsonBackupRepository(
                    watched,
                    settings,
                    {},
                    { transferFolder },
                    OwnLogos({ File(transferFolder.parentFile, "own_logos") }),
                )

            val text =
                ByteArrayOutputStream().also { backUp.export { it } }.toByteArray().decodeToString()
            checkNotNull(writer.get()).join()

            val records = Json.parseToJsonElement(text).jsonArray.map { it.jsonObject }
            fun ofType(type: String) = records.filter { it["type"]?.jsonPrimitive?.content == type }
            val sessions = ofType("session").map { it["id"]?.jsonPrimitive?.content }
            val links = ofType("track").mapNotNull { it["session_id"]?.jsonPrimitive?.content }
            assertTrue("Tracks link to $links, sessions are $sessions", sessions.containsAll(links))
            val landed =
                watched.openHelper.readableDatabase.query("SELECT COUNT(*) FROM sessions").use {
                    it.moveToFirst()
                    it.getInt(0)
                }
            assertEquals("The write landed after the export", 3, landed)
        } finally {
            watched.close()
        }
    }

    /**
     * docs/data.md, export: the database's transaction ends before the file picker's provider has
     * to take a byte, so a provider that stalls holds up none of the player's history writes.
     */
    @Test
    fun historyWritesDoNotWaitForTheFileBeingSaved() = runTest {
        fill(database)
        // More than any buffer holds, so the export writes while it reads.
        database.openHelper.writableDatabase.execSQL(
            "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < 2000) " +
                "INSERT INTO tracks SELECT NULL, '${testStationId(1)}', NULL, i, " +
                "'Artist ' || i || ' - Title ' || i, NULL, NULL FROM n",
        )
        val release = CountDownLatch(1)
        val stalled = CountDownLatch(1)
        val stalling =
            object : OutputStream() {
                override fun write(b: Int) {
                    stalled.countDown()
                    release.await()
                }
            }
        val exporting = launch(Dispatchers.IO) { backup.export { stalling } }
        try {
            assertTrue(stalled.await(10, TimeUnit.SECONDS))

            val started =
                withContext(Dispatchers.IO) {
                    withTimeoutOrNull(5_000) { history.startSession(testStationId(2), T0) }
                }

            assertTrue("The history write waited for the stalled file", started != null)
        } finally {
            release.countDown()
            exporting.join()
        }
    }

    /**
     * docs/data.md, export: an export is never refused for its size or its count of records: one
     * favourite more than import once took is saved, and imported whole.
     */
    @Test
    fun anExportOfAnyCountIsSavedAndImported() = runTest {
        val db = database.openHelper.writableDatabase
        db.execSQL(
            "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n " +
                "WHERE i <= 10000) INSERT INTO stations SELECT " +
                "printf('00000000-0000-4000-8000-%012d', i), 'Station ' || i, " +
                "'https://stream.example/' || i, '', '', '', '', '', '', 'MP3', 128, 0, " +
                "'radio_browser' FROM n",
        )
        db.execSQL(
            "INSERT INTO favourites SELECT id, rowid, ${T0.toEpochMilli()}, NULL FROM stations",
        )

        val file = export()
        db.execSQL("DELETE FROM favourites")

        assertEquals(ImportResult.Imported, backup.import { ByteArrayInputStream(file) })
        assertEquals(10_001, count("favourites"))
    }

    /**
     * docs/data.md, import: the file is copied whole, in the transfer folder, before the import's
     * transaction, so a provider that stalls holds up none of the player's history writes. The copy
     * is deleted once the import ends.
     */
    @Test
    fun historyWritesDoNotWaitForTheFileBeingRead() = runTest {
        fill(database)
        val text = export().decodeToString()
        // White space after the header, more than the JSON reader takes at once, so that a reader
        // that had begun the transaction after the header would stall inside it.
        val headerEnd = text.indexOf('}') + 1
        val padding = " ".repeat(200_000)
        val stalling =
            StallingStream(
                (text.substring(0, headerEnd) + padding + text.substring(headerEnd)).toByteArray(),
                stallAt = headerEnd + padding.length,
            )
        val importing = async(Dispatchers.IO) { backup.import { stalling } }
        try {
            assertTrue(stalling.stalled.await(10, TimeUnit.SECONDS))

            val started =
                withContext(Dispatchers.IO) {
                    withTimeoutOrNull(5_000) { history.startSession(testStationId(2), T0) }
                }

            assertTrue("The history write waited for the stalled file", started != null)
            assertEquals(1, transferFolder.listFiles()?.size)
        } finally {
            stalling.release.countDown()
        }
        assertEquals(ImportResult.Imported, importing.await())
        assertEquals(0, transferFolder.listFiles()?.size)
    }

    /**
     * docs/data.md, import: a file the free space would not take, with its copy and its data, is
     * refused before anything changes, as it starts when its size is given, or as the copy grows
     * when it is not, or before the import when the space has gone since; and the copy is deleted
     * however the import ends.
     */
    @Test
    fun aFileTheFreeSpaceWouldNotTakeIsRefusedAndTheCopyIsAlwaysDeleted() = runTest {
        val before = arrange()
        val whole = export()
        val size = whole.size.toLong()
        // What a file of this size needs before its copy: the copy and the database, with the
        // margin.
        val needed = size + DATABASE_BYTES_PER_FILE_BYTE * size + SPACE_MARGIN
        var free = needed - 1
        val tight = backupWith { free }
        val ends =
            listOf(
                Triple("too little space", needed - 1, ImportResult.NotEnoughSpace) to
                    {
                        ByteArrayInputStream(whole)
                    },
                Triple("not a backup", needed, ImportResult.NotABackup) to
                    {
                        ByteArrayInputStream(whole.copyOf(100))
                    },
                Triple("unreadable", needed, ImportResult.Unreadable) to
                    {
                        object : InputStream() {
                            override fun read(): Int = throw IOException("The file went")
                        }
                    },
            )

        for ((end, file) in ends) {
            val (name, space, result) = end
            free = space
            assertEquals(name, result, tight.import(size) { file() })
            assertUnchanged(before)
            assertEquals(name, 0, transferFolder.listFiles()?.size)
        }
        free = needed
        val read = tight.read(size) { ByteArrayInputStream(whole) } as ReadResult.Read
        assertEquals(1, transferFolder.listFiles()?.size)
        // The copy is made; the database then needs its share, which has gone.
        free = DATABASE_BYTES_PER_FILE_BYTE * size + SPACE_MARGIN - 1
        assertEquals(ImportResult.NotEnoughSpace, tight.import(read.file, read.file.holds.keys))
        assertUnchanged(before)
        assertEquals(0, transferFolder.listFiles()?.size)
        free = needed
        assertEquals(ImportResult.Imported, tight.import(size) { ByteArrayInputStream(whole) })
        assertEquals(0, transferFolder.listFiles()?.size)
    }

    /**
     * A file read and forgotten, as when the page is left or another file is chosen, has its copy
     * deleted, and can no longer be imported: the import fails, changing nothing.
     */
    @Test
    fun aFileForgottenIsDeletedAndCannotBeImported() = runTest {
        val before = arrange()
        val whole = export()
        val read = backup.read(null) { ByteArrayInputStream(whole) } as ReadResult.Read
        assertEquals(1, transferFolder.listFiles()?.size)

        backup.forget(read.file)

        assertEquals(0, transferFolder.listFiles()?.size)
        val failure = runCatching { backup.import(read.file, read.file.holds.keys) }
        assertTrue("${failure.exceptionOrNull()}", failure.exceptionOrNull() is IOException)
        assertUnchanged(before)
    }

    /** Reading a file given up, as when the page is left, deletes its copy and owes nothing. */
    @Test
    fun aReadingGivenUpDeletesItsCopy() = runTest {
        fill(database)
        val text = export().decodeToString()
        val stalling = StallingStream(text.toByteArray(), stallAt = text.length / 2)
        val reading = launch(Dispatchers.IO) { backup.read(null) { stalling } }
        assertTrue(stalling.stalled.await(10, TimeUnit.SECONDS))
        assertEquals(1, transferFolder.listFiles()?.size)

        reading.cancel()
        stalling.release.countDown()
        reading.join()

        assertEquals(0, transferFolder.listFiles()?.size)
        assertNull(backup.transfer.value)
        assertEquals(listOf(TransferOutcome.Exported), backup.outcomes.value)
    }

    /**
     * One UTF-8 byte-order mark at the start, as some editors write, is skipped; a second is not.
     */
    @Test
    fun aByteOrderMarkAtTheStartIsSkipped() = runTest {
        fill(database)
        settings.update { it.copy(theme = Theme.Pink) }
        val file = export()
        val before = snapshot(database)
        replaceEverything()
        val mark = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())

        assertEquals(ImportResult.Imported, backup.import { ByteArrayInputStream(mark + file) })
        assertEquals(before, snapshot(database))
        assertEquals(Theme.Pink, settings.settings.first().theme)
        assertEquals(
            ImportResult.NotABackup,
            backup.import { ByteArrayInputStream(mark + mark + file) },
        )
    }

    /**
     * docs/data.md, import: an import never makes Keep recordings shorter, which would delete
     * recordings at the next start; it keeps the longer of the phone's and the file's, and takes
     * every other setting from the file.
     */
    @Test
    fun anImportNeverMakesKeepRecordingsShorter() = runTest {
        for ((here, there, kept) in
            listOf(
                Triple(KeepFor.Forever, KeepFor.OneMonth, KeepFor.Forever),
                Triple(KeepFor.OneYear, KeepFor.SixMonths, KeepFor.OneYear),
                Triple(KeepFor.OneMonth, KeepFor.ThreeMonths, KeepFor.ThreeMonths),
                Triple(KeepFor.SixMonths, KeepFor.Forever, KeepFor.Forever),
            )) {
            settings.update { Settings(theme = Theme.Pink, keepRecordings = there) }
            val file = export()
            settings.update { Settings(keepRecordings = here) }

            assertEquals(ImportResult.Imported, backup.import { ByteArrayInputStream(file) })

            assertEquals(
                "$here, $there",
                Settings(theme = Theme.Pink, keepRecordings = kept),
                settings.settings.first(),
            )
        }
    }

    /**
     * docs/data.md, import: an import may switch play reports off, and never switches them on; a
     * file from before the setting changes nothing.
     */
    @Test
    fun anImportNeverSwitchesPlayReportsOn() = runTest {
        for ((here, there, kept) in
            listOf(
                Triple(true, true, true),
                Triple(true, false, false),
                Triple(false, true, false),
                Triple(false, false, false),
                Triple(true, null, true),
                Triple(false, null, false),
            )) {
            settings.update { Settings(theme = Theme.Pink, playReports = there ?: true) }
            val file =
                export().decodeToString().let {
                    if (there == null) it.replace("\"play_reports\":true,", "") else it
                }
            assertEquals("$here, $there", there != null, "play_reports" in file)
            settings.update { Settings(playReports = here) }

            assertEquals(
                ImportResult.Imported,
                backup.import { ByteArrayInputStream(file.encodeToByteArray()) },
            )

            assertEquals(
                "$here, $there",
                Settings(theme = Theme.Pink, playReports = kept),
                settings.settings.first(),
            )
        }
    }

    /**
     * docs/data.md, play reports: the list is not in a backup, and an import leaves it alone, which
     * of its stations are ready and the time they were made so with it.
     */
    @Test
    fun theStationsWaitingToBeReportedAreInNoBackup() = runTest {
        val waiting = "00000000-0000-4000-8000-00000000abcd"
        val ready = "00000000-0000-4000-8000-00000000abce"
        val reports = listOf(PlayReportEntity(waiting), PlayReportEntity(ready, ready = true))
        reports.forEach { database.playReportDao().add(it) }
        val turn = RefreshTimeEntity("play_reports", T0)
        database.referenceDao().setRefreshTime(turn)

        val file = export()
        assertEquals(ImportResult.Imported, backup.import { ByteArrayInputStream(file) })

        for (id in listOf(waiting, ready)) assertFalse(id in file.decodeToString())
        assertEquals(reports, database.playReportDao().reports())
        assertEquals(turn.at, database.referenceDao().refreshTime(turn.name))
    }

    // Chosen types (docs/data.md, export and import).

    /**
     * An export holds the types ticked, listed in its header, and the stations their records refer
     * to, as references: a station the user added goes as one of theirs, with its logo, only when
     * they are ticked. A track keeps its session only when the listening history goes too.
     */
    @Test
    fun anExportHoldsTheTypesTickedAndTheStationsTheyReferTo() = runTest {
        fill(database)
        val logo = ownLogos.store(TestImages.webp(24, 24))
        database.openHelper.writableDatabase.execSQL(
            "UPDATE stations SET favicon = '$logo' WHERE id = '${testStationId(2)}'",
        )
        suspend fun recordsOf(vararg types: BackupType): List<JsonObject> {
            val file = ByteArrayOutputStream().also { backup.export(types.toSet()) { it } }
            return Json.parseToJsonElement(file.toByteArray().decodeToString()).jsonArray.map {
                it.jsonObject
            }
        }
        fun List<JsonObject>.kinds() = map { it.getValue("type").jsonPrimitive.content }
        fun List<JsonObject>.stationIds() = filter {
            it.getValue("type").jsonPrimitive.content == "station"
        }
            .map { it.getValue("station").jsonObject.getValue("stationuuid").jsonPrimitive.content }

        val settingsOnly = recordsOf(BackupType.Settings)
        assertEquals(listOf("radiohz_backup", "settings"), settingsOnly.kinds())
        assertEquals(
            listOf("settings"),
            settingsOnly[0].getValue("types").jsonArray.map { it.jsonPrimitive.content },
        )

        val favourites = recordsOf(BackupType.Favourites)
        assertEquals(
            listOf("radiohz_backup", "station", "station", "favourite", "favourite"),
            favourites.kinds(),
        )
        // The user's station, only referred to, goes without its logo.
        assertTrue(favourites.none { it.containsKey("logo") })

        val own = recordsOf(BackupType.OwnStations)
        assertEquals(listOf(testStationId(2)), own.stationIds())
        assertTrue(own.any { it.containsKey("logo") })

        val tracks = recordsOf(BackupType.Tracks)
        assertEquals(listOf(testStationId(1), testStationId(2)), tracks.stationIds())
        assertTrue(
            tracks
                .filter { it.getValue("type").jsonPrimitive.content == "track" }
                .none { it.containsKey("session_id") },
        )
        val withHistory = recordsOf(BackupType.History, BackupType.Tracks)
        assertEquals(
            1,
            withHistory.count {
                it.getValue("type").jsonPrimitive.content == "track" && it.containsKey("session_id")
            },
        )
    }

    /**
     * Only the types ticked change: favourites, history and tracks ticked take the place of the
     * phone's, and the others stay as the phone has them, settings included. History replaced while
     * the tracks stay leaves those tracks without a session; tracks imported without the history
     * come without one.
     */
    @Test
    fun onlyTheTypesTickedChange() = runTest {
        fill(database)
        settings.update { it.copy(theme = Theme.Pink) }
        val file = export()
        for (types in
            listOf(
                setOf(BackupType.Favourites),
                setOf(BackupType.Alarms),
                setOf(BackupType.History),
                setOf(BackupType.Tracks),
                setOf(BackupType.History, BackupType.Tracks),
                setOf(BackupType.Settings),
            )) {
            phoneOfItsOwn()
            val phone = tablesNow()

            val read = backup.read(null) { ByteArrayInputStream(file) } as ReadResult.Read
            assertEquals("$types", ImportResult.Imported, backup.import(read.file, types))

            val now = tablesNow()
            for ((table, rows) in now) {
                val type =
                    when (table) {
                        "favourites" -> BackupType.Favourites
                        "alarms" -> BackupType.Alarms
                        "sessions" -> BackupType.History
                        else -> BackupType.Tracks
                    }
                if (type !in types) {
                    // Tracks kept while the history is replaced keep their rows, not their link.
                    val expected =
                        if (table == "tracks" && BackupType.History in types) {
                            phone.getValue(table).map { it.replaceAfterLast('|', "null") }
                        } else {
                            phone.getValue(table)
                        }
                    assertEquals("$types: $table", expected, rows)
                }
            }
            if (BackupType.Favourites in types) {
                assertEquals(
                    "$types",
                    listOf(testStationId(2), testStationId(1)),
                    now["favourites"],
                )
            }
            if (BackupType.Alarms in types) {
                assertEquals("$types", listOf("22", "7"), now["alarms"])
            }
            if (BackupType.Tracks in types) {
                val links = rows("SELECT ifnull(session_id, 'none') FROM tracks ORDER BY played_at")
                assertEquals(
                    "$types",
                    if (BackupType.History in types) 1 else 0,
                    links.count { it != "none" },
                )
            }
            assertEquals(
                "$types",
                if (BackupType.Settings in types) Theme.Pink else Theme.Orange,
                settings.settings.first().theme,
            )
        }
    }

    /**
     * A station the user added comes with what refers to it. With Stations you added not ticked, a
     * favourite or track of one the phone does not have brings it, as one of the user's, with its
     * logo; one that nothing imported refers to is not added, and its logo is not kept.
     */
    @Test
    fun aStationTheUserAddedComesWithWhatRefersToIt() = runTest {
        fill(database)
        val logo = TestImages.webp(24, 24)
        val unusedLogo = TestImages.webp(32, 32)
        val logoName = ownLogos.store(logo)
        val unusedLogoName = ownLogos.store(unusedLogo)
        database.openHelper.writableDatabase.execSQL(
            "UPDATE stations SET favicon = '$logoName' WHERE id = '${testStationId(2)}'",
        )
        database
            .stationDao()
            .upsert(listOf(stationRow(4).copy(source = StoredSource.OWN, favicon = unusedLogoName)))
        val file = export()
        replaceEverything()
        database.stationDao().deleteOwn(testStationId(2))
        database.stationDao().deleteOwn(testStationId(4))
        ownLogos.delete(listOf(logoName, unusedLogoName))

        val first = backup.read(null) { ByteArrayInputStream(file) } as ReadResult.Read
        backup.import(first.file, setOf(BackupType.Favourites))

        assertEquals(
            listOf(testStationId(2), testStationId(1)),
            rows("SELECT station_id FROM favourites ORDER BY position"),
        )
        assertEquals(
            logoName,
            single(
                "SELECT favicon FROM stations WHERE id = '${testStationId(2)}' AND source = 'own'",
            ),
        )
        assertArrayEquals(logo, ownLogos.read(logoName))
        assertEquals(0, count("stations WHERE id = '${testStationId(4)}'"))
        assertNull(ownLogos.read(unusedLogoName))

        replaceEverything()
        database.stationDao().deleteOwn(testStationId(2))
        val again = backup.read(null) { ByteArrayInputStream(file) } as ReadResult.Read
        backup.import(again.file, setOf(BackupType.Tracks))

        assertEquals(
            listOf(testStationId(1), testStationId(2)),
            rows("SELECT station_id FROM tracks ORDER BY played_at"),
        )
        assertEquals(1, count("stations WHERE id = '${testStationId(2)}' AND source = 'own'"))
        assertEquals(0, count("stations WHERE id = '${testStationId(4)}'"))
    }

    /**
     * Without the history imported, the phone's history is the player's own: a session in progress
     * is not ended, as an import of the history ends the file's.
     */
    @Test
    fun anImportWithoutTheHistoryLeavesASessionInProgress() = runTest {
        fill(database)
        val file = export()
        val started = history.startSession(testStationId(1), T0.plusSeconds(5_000))

        val read = backup.read(null) { ByteArrayInputStream(file) } as ReadResult.Read
        backup.import(read.file, setOf(BackupType.Favourites, BackupType.Tracks))

        assertNull(single("SELECT ended_at FROM sessions WHERE id = ${started.id}"))
    }

    /**
     * A file reads what it holds: an older one, with no list of types, every type, with its counts;
     * one of version 3 those its header lists that the app knows, its records of others not
     * counted.
     */
    @Test
    fun aFileHoldsTheTypesItsHeaderListsOrEveryTypeWithNone() = runTest {
        val older =
            fileOfVersion(
                2,
                station(1, StoredSource.RADIO_BROWSER),
                """{"type":"favourite","station_id":"${testStationId(1)}","position":0,"added_at":1}""",
            )
        val listed =
            ByteArrayInputStream(
                ("""[{"type":"radiohz_backup","version":3,"types":["favourites","weather"]},""" +
                        station(1, StoredSource.RADIO_BROWSER) +
                        """,{"type":"favourite","station_id":"${testStationId(1)}","position":0,"added_at":1}""" +
                        """,{"type":"track","station_id":"${testStationId(1)}","played_at":1,"text":"A"}]""")
                    .toByteArray(),
            )

        val all = backup.read(null) { older } as ReadResult.Read
        val some = backup.read(null) { listed } as ReadResult.Read

        assertEquals(
            mapOf(
                BackupType.Favourites to 1,
                BackupType.OwnStations to 0,
                BackupType.History to 0,
                BackupType.Tracks to 0,
                BackupType.Settings to 0,
            ),
            all.file.holds,
        )
        assertEquals(mapOf(BackupType.Favourites to 1), some.file.holds)
        assertEquals(ImportResult.Imported, backup.import(some.file, BackupType.entries.toSet()))
        assertEquals(0, count("tracks"))
        assertEquals(1, count("favourites"))
        backup.forget(all.file)
    }

    /**
     * docs/data.md, export: the temporary file is made in the transfer folder, which removing the
     * leftovers of ended processes leaves alone while this process writes it, and is deleted after.
     */
    @Test
    fun anExportsTemporaryFileIsKeptWhileItIsWrittenAndDeletedAfter() = runTest {
        fill(database)
        val left = File(transferFolder.apply { mkdirs() }, "left.json").apply { writeText("[") }
        val release = CountDownLatch(1)
        val stalled = CountDownLatch(1)
        val stalling =
            object : OutputStream() {
                override fun write(b: Int) {
                    stalled.countDown()
                    release.await()
                }
            }
        val exporting = launch(Dispatchers.IO) { backup.export { stalling } }
        try {
            assertTrue(stalled.await(10, TimeUnit.SECONDS))

            removeTransferLeftovers(transferFolder)

            assertFalse(left.exists())
            assertEquals(1, transferFolder.listFiles()?.size)
        } finally {
            release.countDown()
            exporting.join()
        }
        assertEquals(0, transferFolder.listFiles()?.size)
    }

    @Test
    fun anExportHoldsNoRecordingsAndNoneOfThePlayersMessages() = runTest {
        fill(database)
        settings.updatePendingMessages { setOf("low_space") }

        val text = export().decodeToString()

        assertFalse(text.contains("content://media"))
        assertFalse(text.contains("low_space"))
        assertFalse(text.contains("pending_messages"))
    }

    @Test
    fun recordingsAndTheirIndexAreNeverTouched() = runTest {
        fill(database)
        val file = export()
        database.historyDao().deleteSessions()

        backup.import { ByteArrayInputStream(file) }

        assertEquals(1, count("recordings"))
        assertEquals("content://media/external/audio/media/1", single("SELECT uri FROM recordings"))
    }

    @Test
    fun importedSessionsWithNoEndAreEndedAtTheirLastHeardTimeOrDropped() = runTest {
        // History's start-up work, which ends sessions in progress, is done before these are
        // written, so the file holds them still in progress.
        history.awaitStartUpWork()
        database.stationDao().upsert(listOf(stationRow(1)))
        database
            .historyDao()
            .insertSession(SessionEntity(0, testStationId(1), T0, null, T0.plusSeconds(600), true))
        database
            .historyDao()
            .insertSession(
                SessionEntity(
                    0,
                    testStationId(1),
                    T0.plusSeconds(1000),
                    null,
                    T0.plusSeconds(1010),
                    false,
                ),
            )
        val file = export()
        assertEquals(
            "Both sessions were in progress when exported",
            2,
            single("SELECT COUNT(*) FROM sessions WHERE ended_at IS NULL")!!.toInt(),
        )

        backup.import { ByteArrayInputStream(file) }

        assertEquals(1, count("sessions"))
        assertEquals(
            T0.plusSeconds(600).toEpochMilli().toString(),
            single("SELECT ended_at FROM sessions"),
        )
    }

    /** Playback goes on: the player's next write starts a session, with no play report. */
    @Test
    fun aPlayerSessionReplacedByAnImportGoesOnInANewSession() = runTest {
        database.stationDao().upsert(listOf(stationRow(1)))
        inUse = testStationId(1)
        val held = history.startSession(testStationId(1), T0).id
        val file = export()

        backup.import { ByteArrayInputStream(file) }
        val next = history.heard(held, T0.plusSeconds(60))

        assertTrue(next != held)
        assertEquals(testStationId(1), database.historyDao().sessionEntity(next)?.stationId)
    }

    @Test
    fun favouritesKeepTheirOrderAndAreNumberedFromZero() = runTest {
        val file =
            file(
                station(1),
                station(2),
                station(3),
                """{"type":"favourite","station_id":"${testStationId(3)}","position":9,"added_at":1}""",
                """{"type":"favourite","station_id":"${testStationId(1)}","position":5,"added_at":2}""",
                """{"type":"favourite","station_id":"${testStationId(2)}","position":7,"added_at":3}""",
            )

        assertEquals(ImportResult.Imported, backup.import { file })

        val order = favourites.favourites(FavouritesSort.YourOrder).first()
        assertEquals(listOf(1, 2, 3).map(::testStationId), order.map { it.station.id })
        assertEquals(listOf(0, 1, 2), order.map { it.position })
    }

    @Test
    fun aTrackKeepsItsLinkToItsSessionAndLosesALinkToNone() = runTest {
        val file =
            file(
                station(1),
                """{"type":"session","id":77,"station_id":"${testStationId(1)}","started_at":0,"ended_at":60000,"last_heard_at":60000,"sent_song_info":true}""",
                """{"type":"track","station_id":"${testStationId(1)}","session_id":77,"played_at":1000,"text":"A - B"}""",
                """{"type":"track","station_id":"${testStationId(1)}","session_id":5,"played_at":2000,"text":"C"}""",
            )

        backup.import { file }

        val sessionId = single("SELECT id FROM sessions")
        assertEquals(sessionId, single("SELECT session_id FROM tracks WHERE text = 'A - B'"))
        assertEquals("A", single("SELECT artist FROM tracks WHERE text = 'A - B'"))
        assertNull(single("SELECT session_id FROM tracks WHERE text = 'C'"))
    }

    /**
     * A track as a backup made before songs lost their station's own parts holds it: its song is
     * built again for the station as the phone keeps it, the phone's own row where it had one.
     */
    @Test
    fun aTracksSongIsBuiltAgainWithoutItsStationsOwnParts() = runTest {
        database.stationDao().upsert(listOf(stationRow(2, "Harbour Jazz")))
        val file =
            file(
                """{"type":"station","station":{"stationuuid":"${testStationId(1)}","name":"Meadow Talk","homepage":"https://meadowtalk.example/","url":"https://stream.example/1"}}""",
                """{"type":"station","station":{"stationuuid":"${testStationId(2)}","name":"Riverside Classical","url":"https://stream.example/2"}}""",
                """{"type":"track","station_id":"${testStationId(1)}","played_at":1000,"text":"Stand by Me by Ben E. King - Meadow Talk on meadowtalk.example"}""",
                """{"type":"track","station_id":"${testStationId(2)}","played_at":2000,"text":"Miles Davis - So What - Harbour Jazz"}""",
                """{"type":"track","station_id":"${testStationId(2)}","played_at":3000,"text":"Mozart - Requiem - Riverside Classical"}""",
            )

        backup.import { file }

        assertEquals(
            "Stand by Me by Ben E. King",
            single("SELECT text FROM tracks WHERE played_at = 1000"),
        )
        assertNull(single("SELECT artist FROM tracks WHERE played_at = 1000"))
        assertEquals(
            "Miles Davis - So What",
            single("SELECT text FROM tracks WHERE played_at = 2000"),
        )
        assertEquals("So What", single("SELECT title FROM tracks WHERE played_at = 2000"))
        assertEquals(
            "Mozart - Requiem - Riverside Classical",
            single("SELECT text FROM tracks WHERE played_at = 3000"),
        )
    }

    // Files that are not backups change nothing.

    @Test
    fun aNewerFormatIsRefusedAndChangesNothing() = runTest {
        val before = arrange()

        val result = backup.import {
            ByteArrayInputStream(
                """[{"type":"radiohz_backup","version":${BACKUP_VERSION + 1}},{"type":"hologram"}]"""
                    .toByteArray(),
            )
        }

        assertEquals(ImportResult.NewerVersion, result)
        assertUnchanged(before)
    }

    @Test
    fun filesThatAreNotBackupsChangeNothing() = runTest {
        val before = arrange()
        val files =
            listOf(
                "",
                "Not a backup",
                "{}",
                "[]",
                """[{"type":"settings","settings":{}}]""",
                """[{"type":"radiohz_backup","version":0}]""",
                """[{"type":"radiohz_backup","version":1},{"type":"radiohz_backup","version":1}]""",
                """[{"type":"radiohz_backup","version":1},{"type":"spaceship"}]""",
                """[{"type":"radiohz_backup","version":1},{"type":"favourite","position":1}]""",
            )

        for (text in files) {
            assertEquals(
                text,
                ImportResult.NotABackup,
                backup.import { ByteArrayInputStream(text.toByteArray()) },
            )
        }
        assertUnchanged(before)
    }

    /** One transaction: a file that breaks half-way changes nothing, settings included. */
    @Test
    fun aFileCutShortChangesNothing() = runTest {
        val before = arrange()
        val whole = export().decodeToString()
        settings.update { it.copy(theme = Theme.Orange) }
        val cut = whole.substring(0, whole.lastIndexOf("\"type\":\"track\"") + 10)

        assertEquals(
            ImportResult.NotABackup,
            backup.import { ByteArrayInputStream(cut.toByteArray()) },
        )

        assertEquals(before.second, snapshot(database))
        assertEquals(Theme.Orange, settings.settings.first().theme)
    }

    /**
     * docs/data.md, export: what an export the process ended part-way leaves in the user's file is
     * the start of a backup, whose array is not closed. Cut anywhere before its closing bracket,
     * between records and at the very end included, it is refused and changes nothing.
     */
    @Test
    fun aFileCutAnywhereBeforeItsEndIsRefusedAndChangesNothing() = runTest {
        val before = arrange()
        val whole = export()
        val end = whole.lastIndexOf(']'.code.toByte())

        for (length in 0 until end) {
            val result = backup.import { ByteArrayInputStream(whole, 0, length) }

            assertEquals("Cut at $length", ImportResult.NotABackup, result)
        }
        assertUnchanged(before)
        val closed = ByteArrayInputStream(whole, 0, end + 1)
        assertEquals(ImportResult.Imported, backup.import { closed })
    }

    /**
     * A file of no size given, endless as an attack could make it, is copied only while the free
     * space would take its data: checked every 16 MB as it grows, it stops before the disk fills.
     */
    @Test
    fun anEndlessFileIsRefusedForSpaceAsItIsCopied() = runTest {
        val before = arrange()
        var read = 0L
        val endless =
            object : InputStream() {
                override fun read(): Int = if (read++ == 0L) '['.code else ' '.code

                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    for (i in off until off + len) b[i] = read().toByte()
                    return len
                }
            }
        val mb = 1024L * 1024
        // Room for the data of 16 MB, and not of 32.
        val tight = backupWith { 100 * mb }

        assertEquals(ImportResult.NotEnoughSpace, tight.import { endless })

        assertTrue("Read $read bytes", read in 32 * mb..33 * mb)
        assertUnchanged(before)
        assertEquals(0, transferFolder.listFiles()?.size)
    }

    /**
     * The JSON reader holds a whole string, a whole skipped value, or a whole record when its type
     * is not its first key, so one record is capped while it is read, long before the file's cap.
     */
    @Test
    fun aRecordOverItsCapIsRefusedWhileItIsRead() = runTest {
        val before = arrange()
        val header = """[{"type":"radiohz_backup","version":1},"""
        // What each record starts with, and what it repeats for ever.
        val endless =
            listOf(
                Triple("a long text", """{"type":"track","played_at":1,"text":"""", "x"),
                Triple("a long unknown value", """{"type":"track","note":"""", "x"),
                Triple("a long unknown list", """{"type":"track","notes":[""", "1,"),
                Triple("a record whose type comes last", """{""", """"a":1,"""),
                Triple("a long number", """{"type":"track","played_at":""", "1"),
            )

        for ((name, start, repeated) in endless) {
            val stream = EndlessStream(header + start, repeated)

            assertEquals(name, ImportResult.TooLarge, backup.import { stream })

            assertTrue("$name: read ${stream.read} bytes", stream.read < 2L * 1024 * 1024)
        }
        assertUnchanged(before)
        assertEquals(1024 * 1024, MAX_BACKUP_RECORD_BYTES)
    }

    /** docs/data.md, caps: one record may hold 1 MB, its braces included, and not a byte more. */
    @Test
    fun aRecordOfItsCapIsReadAndOneOfAByteMoreIsNot() = runTest {
        val cap = 1024 * 1024
        fun trackOf(bytes: Int): String {
            val start =
                """{"type":"track","station_id":"${testStationId(1)}","played_at":1,"text":""""
            val end = """"}"""
            return start + "x".repeat(bytes - start.length - end.length) + end
        }
        val over = trackOf(cap + 1)
        val atCap = trackOf(cap)
        assertEquals(listOf(cap + 1, cap), listOf(over, atCap).map { it.toByteArray().size })

        assertEquals(ImportResult.TooLarge, backup.import { file(station(1), over) })
        assertEquals(0, count("tracks"))

        assertEquals(ImportResult.Imported, backup.import { file(station(1), atCap) })
        assertEquals(1, count("tracks"))
    }

    // Hostile rows are refused one by one.

    @Test
    fun rowsWithIdsThatAreNotStationIdsAreRefused() = runTest {
        val bad = "../vote/960e57c5"
        val file =
            file(
                station(1),
                """{"type":"station","station":{"stationuuid":"$bad","url":"https://a.example/"}}""",
                """{"type":"favourite","station_id":"$bad","position":0,"added_at":1}""",
                """{"type":"favourite","station_id":"${testStationId(9)}","position":0,"added_at":1}""",
                """{"type":"favourite","station_id":"${testStationId(1)}","position":1,"added_at":1}""",
                """{"type":"session","id":1,"station_id":"$bad","started_at":0,"last_heard_at":60000,"sent_song_info":false}""",
                """{"type":"track","station_id":"$bad","played_at":1,"text":"Song"}""",
            )

        assertEquals(ImportResult.Imported, backup.import { file })

        assertEquals(listOf(testStationId(1)), favourites.ids.first().toList())
        assertEquals(0, count("sessions"))
        assertEquals(0, count("tracks"))
        assertEquals(0, count("stations WHERE id = '$bad'"))
    }

    @Test
    fun dangerousAddressesAreDroppedAndAStationWithNoStreamLeftIsRefused() = runTest {
        val file =
            file(
                """{"type":"station","station":{"stationuuid":"${testStationId(1)}","name":"A","url":"javascript:alert(1)","url_resolved":"file:///data/data"}}""",
                """{"type":"station","station":{"stationuuid":"${testStationId(2)}","name":"B","url":"https://b.example/live","homepage":"javascript:alert(1)","favicon":"content://media/1"}}""",
                """{"type":"favourite","station_id":"${testStationId(1)}","position":0,"added_at":1}""",
                """{"type":"favourite","station_id":"${testStationId(2)}","position":1,"added_at":1}""",
            )

        backup.import { file }

        assertEquals(0, count("stations WHERE id = '${testStationId(1)}'"))
        val b = checkNotNull(database.stationDao().station(testStationId(2)).first())
        assertEquals("", b.homepage)
        assertEquals("", b.favicon)
        assertEquals(listOf(testStationId(2)), favourites.ids.first().toList())
    }

    @Test
    fun textHasDirectionAndControlCharactersRemovedAndIsCapped() = runTest {
        val file =
            file(
                """{"type":"station","station":{"stationuuid":"${testStationId(1)}","name":"\u202Eevil\u0000 name","url":"https://a.example/"}}""",
                """{"type":"track","station_id":"${testStationId(1)}","played_at":1,"text":"${"x".repeat(600)}\u2066"}""",
                """{"type":"track","station_id":"${testStationId(1)}","played_at":2,"text":"\u202E \u0007"}""",
            )

        backup.import { file }

        assertEquals("evil name", single("SELECT name FROM stations"))
        assertEquals("500", single("SELECT length(text) FROM tracks"))
        assertEquals(1, count("tracks"))
    }

    // Times in the file are not trusted: the clock of the phone that made it may have been wrong.

    @Test
    fun aSessionThatEndsOrIsLastHeardBeforeItStartsIsRefusedAlone() = runTest {
        val file =
            file(
                station(1),
                session(1, startedAt = 60_000, endedAt = 0, lastHeardAt = 120_000),
                session(2, startedAt = 60_000, endedAt = 120_000, lastHeardAt = 0),
                session(3, startedAt = 60_000, endedAt = 60_000, lastHeardAt = 60_000),
                track(sessionId = 1, playedAt = 61_000, text = "Kept without its session"),
            )

        assertEquals(ImportResult.Imported, backup.import { file })

        assertEquals("60000|60000|60000", single(SESSION_TIMES))
        assertEquals(1, count("sessions"))
        assertNull(single("SELECT session_id FROM tracks WHERE text = 'Kept without its session'"))
    }

    @Test
    fun aRecordDatedMoreThanADayAfterTheImportIsRefusedAlone() = runTest {
        val day = T0.plus(Duration.ofDays(1)).toEpochMilli()
        val file =
            file(
                station(1),
                station(2),
                station(3),
                """{"type":"favourite","station_id":"${testStationId(1)}","position":0,"added_at":${day + 1}}""",
                """{"type":"favourite","station_id":"${testStationId(2)}","position":1,"added_at":1,"played_at":${day + 1}}""",
                """{"type":"favourite","station_id":"${testStationId(3)}","position":2,"added_at":$day,"played_at":$day}""",
                session(1, startedAt = day + 1, endedAt = day + 2, lastHeardAt = day + 2),
                session(2, startedAt = 0, endedAt = day + 1, lastHeardAt = 1),
                session(3, startedAt = 0, endedAt = 1, lastHeardAt = day + 1),
                session(4, startedAt = 0, endedAt = day, lastHeardAt = day),
                track(sessionId = 4, playedAt = day + 1, text = "Refused"),
                track(sessionId = 4, playedAt = day, text = "Kept"),
            )

        assertEquals(ImportResult.Imported, backup.import { file })

        assertEquals(listOf(testStationId(3)), favourites.ids.first().toList())
        assertEquals("0|$day|$day", single(SESSION_TIMES))
        assertEquals(1, count("sessions"))
        assertEquals("Kept", single("SELECT text FROM tracks"))
        assertEquals(1, count("tracks"))
    }

    /**
     * A session and a track dated in 2100 are refused, so the next listen to their station is a
     * session of its own, with its songs, ended when it ends. Kept, they would swallow every later
     * listen to that station: each would continue the imported session with no play report, its
     * songs would be dropped, and the session would then be deleted.
     */
    @Test
    fun aBackupDatedInTheFutureSwallowsNoLaterListen() = runTest {
        val start = Instant.parse("2100-01-01T00:00:00Z").toEpochMilli()
        database.stationDao().upsert(listOf(stationRow(1)))
        val file =
            file(
                station(1),
                session(1, startedAt = start, endedAt = start + 3_600_000, lastHeardAt = start),
                track(sessionId = 1, playedAt = start + 60_000, text = "Imported"),
            )
        assertEquals(ImportResult.Imported, backup.import { file })
        inUse = testStationId(1)

        val listen = history.startSession(testStationId(1), T0)
        history.addTrack(listen.id, T0.plusSeconds(30), songOf("A - First", "", "")!!)
        history.addTrack(listen.id, T0.plusSeconds(90), songOf("B - Second", "", "")!!)
        history.endSession(listen.id, T0.plusSeconds(2400))

        assertTrue(listen.isNew)
        assertEquals(2, count("tracks"))
        assertEquals(1, count("sessions"))
        assertEquals(
            T0.plusSeconds(2400).toEpochMilli().toString(),
            single("SELECT ended_at FROM sessions"),
        )
    }

    // Sources (docs/data.md, sources).

    /**
     * Each station record carries its source. A station the user added is exported whether or not
     * anything refers to it; an Icecast copy, like radio-browser's stations, only when something
     * does.
     */
    @Test
    fun stationsAreExportedWithTheirSourceAndOwnStationsAlways() = runTest {
        database
            .stationDao()
            .upsert(
                listOf(
                    stationRow(1).copy(source = StoredSource.ICECAST),
                    stationRow(2).copy(source = StoredSource.OWN),
                    stationRow(3),
                    stationRow(4).copy(source = StoredSource.ICECAST),
                ),
            )
        favourites.add(testStationId(1))

        val stations =
            Json.parseToJsonElement(export().decodeToString())
                .jsonArray
                .map { it.jsonObject }
                .filter { it["type"]?.jsonPrimitive?.content == "station" }
                .associate {
                    it["station"]!!.jsonObject["stationuuid"]!!.jsonPrimitive.content to
                        it["source"]?.jsonPrimitive?.content
                }

        assertEquals(
            mapOf(testStationId(1) to "icecast", testStationId(2) to "own"),
            stations,
        )
    }

    /** A file of version 1 has no sources: every station in it is radio-browser's. */
    @Test
    fun aVersionOneFileImportsEveryStationAsRadioBrowsers() = runTest {
        val file =
            file(
                """{"type":"station","station":{"stationuuid":"${testStationId(1)}","url":"https://a.example/"},"source":"own"}""",
                """{"type":"favourite","station_id":"${testStationId(1)}","position":0,"added_at":1}""",
            )

        assertEquals(ImportResult.Imported, backup.import { file })

        assertEquals("radio_browser", single("SELECT source FROM stations"))
    }

    /**
     * A station the user added is kept though nothing in the file refers to it; an Icecast copy
     * nothing refers to is not, as radio-browser's are not.
     */
    @Test
    fun anOwnStationIsImportedWhetherOrNotAnythingRefersToIt() = runTest {
        val file =
            fileOfVersion(
                2,
                station(1, "own"),
                station(2, "icecast"),
                station(3, "radio_browser"),
                station(4, "icecast"),
                """{"type":"favourite","station_id":"${testStationId(4)}","position":0,"added_at":1}""",
            )

        assertEquals(ImportResult.Imported, backup.import { file })

        assertEquals(
            listOf("${testStationId(1)}|own", "${testStationId(4)}|icecast"),
            rows("SELECT id || '|' || source FROM stations ORDER BY id"),
        )
    }

    /** From version 2 a station record without its source is a record missing a field. */
    @Test
    fun aStationWithoutItsSourceInVersionTwoIsNotABackup() = runTest {
        val before = arrange()
        val file = fileOfVersion(2, station(1))

        assertEquals(ImportResult.NotABackup, backup.import { file })

        assertUnchanged(before)
    }

    /** A source the app does not know refuses its station alone, and what refers to it. */
    @Test
    fun aStationWithAnUnknownSourceIsRefusedAlone() = runTest {
        val file =
            fileOfVersion(
                2,
                station(1, "satellite"),
                station(2, "own"),
                """{"type":"favourite","station_id":"${testStationId(1)}","position":0,"added_at":1}""",
                """{"type":"favourite","station_id":"${testStationId(2)}","position":1,"added_at":1}""",
            )

        assertEquals(ImportResult.Imported, backup.import { file })

        assertEquals(listOf(testStationId(2)), favourites.ids.first().toList())
        assertEquals(0, count("stations WHERE id = '${testStationId(1)}'"))
    }

    @Test
    fun aStationThePhoneHasKeepsItsRow() = runTest {
        database.stationDao().upsert(listOf(stationRow(1, "Newer")))

        backup.import { file(station(1)) }

        assertEquals("Newer", single("SELECT name FROM stations"))
    }

    /**
     * A station the user added whose logo is an image from the phone carries the image itself, in
     * Base64, and no `favicon`, which names a file only this phone has.
     */
    @Test
    fun anOwnStationsLogoFromThePhoneIsExportedInTheFile() = runTest {
        val webp = TestImages.webp(24, 24)
        val favicon = ownLogos.store(webp)
        database
            .stationDao()
            .upsert(listOf(stationRow(1).copy(source = StoredSource.OWN, favicon = favicon)))

        val record =
            Json.parseToJsonElement(export().decodeToString())
                .jsonArray
                .map { it.jsonObject }
                .single { it["type"]?.jsonPrimitive?.content == "station" }

        assertEquals(
            Base64.getEncoder().encodeToString(webp),
            record["logo"]?.jsonPrimitive?.content,
        )
        assertEquals("", record["station"]!!.jsonObject["favicon"]!!.jsonPrimitive.content)
    }

    @Test
    fun anOwnStationsLogoInTheFileIsKeptAsItsLogo() = runTest {
        val logo = Base64.getEncoder().encodeToString(TestImages.webp(24, 24))

        backup.import { fileOfVersion(2, ownStation(1, logo)) }

        val favicon = checkNotNull(single("SELECT favicon FROM stations"))
        assertTrue(favicon, isOwnLogo(favicon))
        val kept = checkNotNull(ownLogos.read(favicon))
        assertEquals(24, BitmapFactory.decodeByteArray(kept, 0, kept.size).width)
    }

    /**
     * docs/data.md, caps: the record of a station the user added holds the largest logo kept, in
     * Base64, beside its texts at their caps, those that are not addresses written six bytes to a
     * character.
     */
    @Test
    fun aStationWithTheLargestLogoKeptFitsInARecord() = runTest {
        val logo = Base64.getEncoder().encodeToString(ByteArray(MAX_OWN_LOGO_BYTES))
        fun text(characters: Int) = "\\u00e9".repeat(characters)
        val address = "https://stream.example/" + "a".repeat(2000 - 23)
        val record =
            """{"type":"station","station":{"stationuuid":"${testStationId(1)}",""" +
                """"name":"${text(400)}","url":"$address","url_resolved":"$address",""" +
                """"homepage":"$address","favicon":"$address","tags":"${text(800)}",""" +
                """"countrycode":"GB","state":"${text(100)}","codec":"${text(32)}",""" +
                """"bitrate":128,"hls":0},"source":"own","logo":"$logo"}"""

        assertTrue(record.length > 4 * MAX_OWN_LOGO_BYTES / 3)
        assertTrue(record.length < MAX_BACKUP_RECORD_BYTES)
        assertEquals(ImportResult.Imported, backup.import { fileOfVersion(2, record) })
        assertEquals(1, count("stations"))
    }

    /**
     * A logo that is already a WebP of at most 1024 px and 512 KB is kept as it is, so it loses
     * nothing each time it goes through a backup, and keeps its name.
     */
    @Test
    fun anOwnStationsSmallWebPLogoIsKeptByteForByte() = runTest {
        val webp = TestImages.webp(24, 24)

        backup.import { fileOfVersion(2, ownStation(1, Base64.getEncoder().encodeToString(webp))) }

        val favicon = checkNotNull(single("SELECT favicon FROM stations"))
        assertArrayEquals(webp, ownLogos.read(favicon))
        assertEquals(ownLogos.store(webp), favicon)
    }

    /**
     * A logo that cannot be kept, as on a full disk, is the app's failure, not the file's: the
     * import could not make the change, and changes nothing.
     */
    @Test
    fun aLogoThatCannotBeKeptFailsTheChange() = runTest {
        val before = arrange()
        // A file where the logos' folder should be: nothing can be written in it.
        val full = File(folder.root, "full").apply { writeText("") }
        val failing =
            JsonBackupRepository(
                database,
                settings,
                history::endSessionsInProgress,
                { transferFolder },
                OwnLogos({ full }),
            ) {
                T0
            }
        val logo = Base64.getEncoder().encodeToString(TestImages.webp(24, 24))

        val failure = runCatching {
            failing.import { fileOfVersion(2, ownStation(5, logo)) }
        }
            .exceptionOrNull()

        assertTrue("$failure", failure is IOException)
        assertEquals(listOf(TransferOutcome.ImportFailed), failing.outcomes.value)
        assertUnchanged(before)
        assertEquals(0, transferFolder.listFiles()?.size)
    }

    /**
     * An import that fails keeps none of the logos its stations brought, but one a station of the
     * phone's uses.
     */
    @Test
    fun anImportThatFailsKeepsNoneOfTheLogosItBrought() = runTest {
        val used = TestImages.webp(30, 30, TestImages.BLUE)
        val usedName = ownLogos.store(used)
        database
            .stationDao()
            .upsert(listOf(stationRow(9).copy(source = StoredSource.OWN, favicon = usedName)))
        val file =
            fileOfVersion(
                2,
                ownStation(1, Base64.getEncoder().encodeToString(TestImages.webp(24, 24))),
                ownStation(2, Base64.getEncoder().encodeToString(used)),
                """{"type":"recording","uri":"content://media/external/audio/media/1"}""",
            )

        assertEquals(ImportResult.NotABackup, backup.import { file })

        assertEquals(
            listOf(usedName.removePrefix("own-logo:") + ".webp"),
            File(folder.root, "own_logos").list()?.toList(),
        )
        assertArrayEquals(used, ownLogos.read(usedName))
    }

    // The user's edits of stations.

    /**
     * Each edit goes after the stations, with its station as a reference even when nothing else
     * refers to it, each field only when edited, and a logo from the phone as the image itself;
     * imported on a phone that never saw the station, it comes back whole, logo included.
     */
    @Test
    fun anEditGoesWithItsStationAndItsLogoAndImportsOntoAnEmptyPhone() = runTest {
        fill(database)
        val webp = TestImages.webp(24, 24)
        val logo = ownLogos.store(webp)
        database.stationDao().upsertEdit(StationEditEntity(testStationId(1), "Mine", logo, ""))
        val file =
            ByteArrayOutputStream()
                .also { backup.export(setOf(BackupType.StationEdits)) { it } }
                .toByteArray()

        val records = Json.parseToJsonElement(file.decodeToString()).jsonArray.map { it.jsonObject }
        assertEquals(
            listOf("radiohz_backup", "station", "station", "station_edit", "station_edit"),
            records.map { it.getValue("type").jsonPrimitive.content },
        )
        assertEquals(
            listOf("station_edits"),
            records[0].getValue("types").jsonArray.map { it.jsonPrimitive.content },
        )
        val first = records[3]
        assertEquals(testStationId(1), first["station_id"]?.jsonPrimitive?.content)
        assertEquals("Mine", first["name"]?.jsonPrimitive?.content)
        assertEquals("", first["homepage"]?.jsonPrimitive?.content)
        assertFalse(first.containsKey("favicon"))
        assertEquals(
            Base64.getEncoder().encodeToString(webp),
            first["logo"]?.jsonPrimitive?.content,
        )
        assertEquals(setOf("type", "station_id", "favicon", "homepage"), records[4].keys)

        val elsewhere = inMemoryDatabase()
        val theirLogos = OwnLogos({ File(folder.root, "their_logos") })
        val theirs =
            JsonBackupRepository(
                elsewhere,
                settings,
                {},
                { File(folder.root, "theirs") },
                theirLogos,
            ) {
                T0
            }
        try {
            assertEquals(ImportResult.Imported, theirs.import { ByteArrayInputStream(file) })

            val dao = elsewhere.stationDao()
            assertEquals(
                StationEditEntity(testStationId(1), "Mine", logo, ""),
                dao.edit(testStationId(1)),
            )
            assertArrayEquals(webp, theirLogos.read(logo))
            assertEquals(
                StationEditEntity(
                    testStationId(3),
                    null,
                    "https://three.example/logo.png",
                    "https://three.example/",
                ),
                dao.edit(testStationId(3)),
            )
            assertEquals(StoredSource.ICECAST, dao.stationEntity(testStationId(3))?.source)
            assertEquals("Mine", dao.station(testStationId(1)).first()?.name)
            assertEquals("Station 1", dao.stationEntity(testStationId(1))?.name)
        } finally {
            elsewhere.close()
        }
    }

    /**
     * Edits ticked take the place of the phone's; not ticked, the phone's stay, and the stations
     * only the file's edits refer to are not kept.
     */
    @Test
    fun editsImportedReplaceThePhonesAndEditsNotTickedStay() = runTest {
        fill(database)
        val file = export()
        val phones = StationEditEntity(testStationId(1), "The phone's", null, null)
        database.backupDao().deleteStationEdits()
        database.stationDao().upsertEdit(phones)
        database.stationDao().deleteIfUnused(testStationId(3), spare = null)
        assertEquals(0, count("stations WHERE id = '${testStationId(3)}'"))

        val untouched = backup.read(null) { ByteArrayInputStream(file) } as ReadResult.Read
        assertEquals(2, untouched.file.holds[BackupType.StationEdits])
        backup.import(untouched.file, BackupType.entries.toSet() - BackupType.StationEdits)
        assertEquals(listOf(testStationId(1)), rows("SELECT station_id FROM station_edits"))
        assertEquals(phones, database.stationDao().edit(testStationId(1)))
        assertEquals(0, count("stations WHERE id = '${testStationId(3)}'"))

        val replaced = backup.read(null) { ByteArrayInputStream(file) } as ReadResult.Read
        backup.import(replaced.file, setOf(BackupType.StationEdits))
        assertEquals(
            StationEditEntity(testStationId(1), "Mine", null, ""),
            database.stationDao().edit(testStationId(1)),
        )
        assertEquals(2, count("station_edits"))
    }

    /**
     * An edit is checked as data from the network, as the user's are when saved: of a station the
     * user added, of a station not in the file, or of one edited before in the file, it is refused
     * alone; a field the station has the same, an address that is not one and a logo that is not an
     * image are dropped, and an edit left with nothing is none.
     */
    @Test
    fun anEditIsCheckedAndRefusedAlone() = runTest {
        val svg = Base64.getEncoder().encodeToString("<svg/>".toByteArray())
        fun edit(n: Int, fields: String) =
            """{"type":"station_edit","station_id":"${testStationId(n)}"$fields}"""
        val file =
            ByteArrayInputStream(
                (listOf(
                        """{"type":"radiohz_backup","version":4,"types":["station_edits"]}""",
                        station(1, StoredSource.RADIO_BROWSER),
                        station(2, StoredSource.RADIO_BROWSER),
                        station(3, StoredSource.RADIO_BROWSER),
                        ownStation(4, ""),
                        edit(
                            1,
                            ""","name":"  My\u202e one ","favicon":"javascript:alert(1)","homepage":"HTTPS://ONE.example"""",
                        ),
                        edit(1, ""","name":"Twice""""),
                        edit(2, ""","name":"Station 2","logo":"$svg""""),
                        edit(3, ""","favicon":"own-logo:${"a".repeat(64)}","homepage":"""""),
                        edit(4, ""","name":"Mine""""),
                        edit(5, ""","name":"Nowhere""""),
                    )
                    .joinToString(",", "[", "]")
                    .toByteArray()),
            )

        assertEquals(ImportResult.Imported, backup.import { file })

        assertEquals(
            listOf("${testStationId(1)}|My one|null|https://one.example/"),
            rows(
                "SELECT station_id || '|' || name || '|' || ifnull(favicon, 'null') || '|' || homepage FROM station_edits",
            ),
        )
        // Only station 1, which its edit refers to, is kept: the stations the user added are not
        // imported, and an edit refers to none of theirs.
        assertEquals(listOf(testStationId(1)), rows("SELECT id FROM stations ORDER BY id"))
    }

    /**
     * An alarm comes back with every choice, on or off as it was, in the order they were added, but
     * with no snooze; its station comes with it, one the user added too, with nothing else ticked.
     */
    @Test
    fun alarmsComeBackWithTheirStationsAndNoSnooze() = runTest {
        fill(database)
        val before = database.alarmDao().alarms().first().map { it.alarm }.sortedBy { it.id }
        val file = ByteArrayOutputStream().also { backup.export(setOf(BackupType.Alarms)) { it } }
        database.openHelper.writableDatabase.run {
            for (table in listOf("alarms", "favourites", "tracks", "sessions", "recordings")) {
                execSQL("DELETE FROM $table")
            }
            execSQL("DELETE FROM station_edits")
            execSQL("DELETE FROM stations")
        }

        val result = backup.import { ByteArrayInputStream(file.toByteArray()) }

        assertEquals(ImportResult.Imported, result)
        val after = database.alarmDao().alarms().first().map { it.alarm }.sortedBy { it.id }
        assertEquals(
            before.map { it.copy(id = 0, snoozedUntil = null, snoozes = 0) },
            after.map { it.copy(id = 0) },
        )
        assertEquals(
            listOf(testStationId(1), testStationId(2)),
            rows("SELECT id FROM stations ORDER BY id"),
        )
    }

    /**
     * An alarm at no time of day, on days that are not, or of a station not in the file is refused
     * alone; a choice the app does not offer, or a time saved in the future, never costs the alarm.
     */
    @Test
    fun anAlarmIsCheckedAndRefusedAlone() = runTest {
        fun alarm(
            hour: Long = 7,
            minute: Long = 0,
            days: Long = 0,
            station: Int = 1,
            rise: Long = 60,
            snooze: Long = 10,
            limit: Long = 3,
            play: Long = 30,
            saved: Long = 5,
        ) =
            """{"type":"alarm","station_id":"${testStationId(station)}","hour":$hour,"minute":$minute,"days":$days,"on":true,"rise_seconds":$rise,"snooze_minutes":$snooze,"snooze_limit":$limit,"play_minutes":$play,"vibrate":false,"saved_at":$saved}"""
        val header = """{"type":"radiohz_backup","version":5,"types":["alarms"]}"""
        fun file(vararg alarms: String) =
            ByteArrayInputStream(
                (listOf(header, station(1, StoredSource.RADIO_BROWSER)) + alarms)
                    .joinToString(",", "[", "]")
                    .toByteArray(),
            )

        assertEquals(
            ImportResult.Imported,
            backup.import {
                file(
                    alarm(hour = 24),
                    alarm(hour = -1),
                    alarm(minute = 60),
                    alarm(days = 128),
                    alarm(days = -1),
                    alarm(station = 2),
                    alarm(
                        hour = 6,
                        rise = 7,
                        snooze = 0,
                        limit = 99,
                        play = -5,
                        saved = Long.MAX_VALUE,
                    ),
                )
            },
        )

        assertEquals(
            listOf("6|30|5|null|30|1|0"),
            rows(
                "SELECT hour || '|' || rise_seconds || '|' || snooze_minutes || '|' || ifnull(snooze_limit, 'null') || '|' || play_minutes || '|' || is_on || '|' || saved_at FROM alarms",
            ),
        )
        // A value that is no number of the app's makes the file not a backup, and changes nothing.
        assertEquals(
            ImportResult.NotABackup,
            backup.import { file(alarm(hour = Long.MAX_VALUE)) },
        )
        // More alarms than any user makes are refused with the file.
        val many = Array(MAX_BACKUP_ALARMS + 1) { alarm() }
        assertEquals(ImportResult.TooLarge, backup.import { file(*many) })
        assertEquals(1, count("alarms"))
    }

    /** A file of version 4, the newest before the alarms came, leaves the phone's alarms. */
    @Test
    fun anOlderFileLeavesThePhonesAlarms() = runTest {
        fill(database)
        phoneOfItsOwn()
        val older =
            ByteArrayInputStream(
                listOf(
                        """{"type":"radiohz_backup","version":4,"types":["favourites","own_stations","station_edits","history","tracks","settings"]}""",
                        station(2, StoredSource.RADIO_BROWSER),
                        """{"type":"favourite","station_id":"${testStationId(2)}","position":0,"added_at":1}""",
                    )
                    .joinToString(",", "[", "]")
                    .toByteArray(),
            )

        val read = backup.read(null) { older } as ReadResult.Read
        assertFalse(BackupType.Alarms in read.file.holds)
        assertEquals(
            ImportResult.Imported,
            backup.import(read.file, BackupType.entries.toSet()),
        )

        assertEquals(listOf("5"), rows("SELECT hour FROM alarms"))
        assertEquals(listOf(testStationId(2)), rows("SELECT station_id FROM favourites"))
    }

    /**
     * A file of version 3 or older holds no edits, so an import of every type it holds leaves the
     * phone's edits as they are.
     */
    @Test
    fun anOlderFileLeavesThePhonesEdits() = runTest {
        fill(database)
        val older =
            fileOfVersion(
                2,
                station(1, StoredSource.RADIO_BROWSER),
                """{"type":"favourite","station_id":"${testStationId(1)}","position":0,"added_at":1}""",
            )

        val read = backup.read(null) { older } as ReadResult.Read
        assertFalse(BackupType.StationEdits in read.file.holds)
        backup.import(read.file, BackupType.entries.toSet())

        assertEquals(2, count("station_edits"))
    }

    /** A logo that is not Base64, or not an image, is dropped; the station is kept. */
    @Test
    fun aLogoThatIsNotAnImageIsDroppedAndItsStationKept() = runTest {
        val svg = Base64.getEncoder().encodeToString("<svg/>".toByteArray())

        backup.import { fileOfVersion(2, ownStation(1, "not base64!"), ownStation(2, svg)) }

        assertEquals(listOf("", ""), rows("SELECT favicon FROM stations ORDER BY id"))
    }

    @Test
    fun aLogoOnAStationNotTheUsersIsIgnored() = runTest {
        val logo = Base64.getEncoder().encodeToString(TestImages.webp(24, 24))
        val file =
            fileOfVersion(
                2,
                ownStation(1, logo).replace("\"own\"", "\"radio_browser\""),
                """{"type":"favourite","station_id":"${testStationId(1)}","position":0,"added_at":1}""",
            )

        backup.import { file }

        assertEquals("", single("SELECT favicon FROM stations"))
    }

    @Test
    fun anOwnStationThePhoneHasKeepsItsLogo() = runTest {
        database
            .stationDao()
            .upsert(listOf(stationRow(1).copy(source = StoredSource.OWN, favicon = "")))
        val logo = Base64.getEncoder().encodeToString(TestImages.webp(24, 24))

        backup.import { fileOfVersion(2, ownStation(1, logo)) }

        assertEquals("", single("SELECT favicon FROM stations"))
    }

    // Progress (docs/data.md, backup).

    /**
     * An export's progress is the records written of those it counted as it started: the count is
     * every record of the file but the header and the settings, so the export reaches 100% as it
     * writes the last, before the file is copied to the provider.
     */
    @Test
    fun anExportCountsItsRecordsAndHasWrittenThemAllBeforeTheCopy() = runTest {
        fill(database)
        database.stationDao().upsert(listOf(stationRow(3).copy(source = StoredSource.OWN)))
        val records = Json.parseToJsonElement(export().decodeToString()).jsonArray.size
        val seen = mutableListOf<Int?>()

        backup.export {
            object : OutputStream() {
                override fun write(b: Int) {
                    seen += backup.transfer.value?.percent
                }
            }
        }

        val counts = database.backupDao().counts()
        assertEquals(
            (records - 2).toLong(),
            database.backupDao().stationCount(true, true, true, true, true, true) +
                counts.stationEdits +
                counts.alarms +
                counts.favourites +
                counts.sessions +
                counts.tracks,
        )
        assertEquals(setOf(100), seen.toSet())
    }

    /**
     * Reading a file shows the share done of the file's size, in whole percent, going up as it
     * reads: the copy takes it half way, and the check's reading of the copy the rest; with no size
     * given it is not known until the copy is made. The import then shows the share of the copy it
     * has read, always known.
     */
    @Test
    fun anImportShowsTheShareOfTheFileItHasRead() = runTest {
        fill(database)
        // Enough to be read in many steps.
        database.openHelper.writableDatabase.execSQL(
            "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < 10000) " +
                "INSERT INTO tracks SELECT NULL, '${testStationId(1)}', NULL, i, " +
                "'Artist ' || i || ' - Title ' || i, NULL, NULL FROM n",
        )
        val file = export()

        val known = percentsWhileImporting(file, file.size.toLong())
        val unknown = percentsWhileImporting(file, null)

        for ((name, seen) in listOf("known" to known, "unknown" to unknown)) {
            val imported = seen.filter { it.kind == Transfer.Kind.Import }.map { it.percent }
            assertEquals(name, 0, imported.first())
            assertEquals(name, imported.sortedBy { it }, imported)
            assertTrue("$name: $imported", imported.last()!! >= 95)
            assertTrue("$name: $imported", imported.distinct().size >= 10)
        }
        val read = known.filter { it.kind == Transfer.Kind.Read }.map { it.percent }
        assertEquals(0, read.first())
        assertEquals(read.sortedBy { it }, read)
        assertTrue("$read", read.any { it in 45..55 })
        assertTrue("$read", read.last()!! >= 95)
        val readUnknown = unknown.filter { it.kind == Transfer.Kind.Read }.map { it.percent }
        assertEquals(null, readUnknown.first())
        assertTrue("$readUnknown", readUnknown.drop(1).all { it != null && it >= 50 })
        // The reading of the file, then its import: one transfer after the other.
        assertEquals(
            listOf(Transfer.Kind.Read, Transfer.Kind.Import),
            known.map { it.kind }.distinct(),
        )
    }

    // Helpers.

    /**
     * Each transfer shown while [file], given as of [size], is read and imported, as it changes:
     * the collector runs in the thread that changes it.
     */
    private suspend fun percentsWhileImporting(file: ByteArray, size: Long?): List<Transfer> =
        coroutineScope {
            val seen = CopyOnWriteArrayList<Transfer>()
            val watching =
                launch(Dispatchers.Unconfined) {
                    backup.transfer.collect { if (it != null) seen += it }
                }
            assertEquals(ImportResult.Imported, backup.import(size) { ByteArrayInputStream(file) })
            watching.cancel()
            seen.toList()
        }

    /** This test's backup, with [freeSpace] as the space free. */
    private fun backupWith(freeSpace: () -> Long) =
        JsonBackupRepository(
            database,
            settings,
            history::endSessionsInProgress,
            { transferFolder },
            ownLogos,
            freeSpace,
        ) {
            T0
        }

    /**
     * [bytes], read as they come up to [stallAt], where a read waits until [release], after saying
     * so through [stalled].
     */
    private class StallingStream(private val bytes: ByteArray, private val stallAt: Int) :
        InputStream() {
        val stalled = CountDownLatch(1)
        val release = CountDownLatch(1)
        private var at = 0

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (at == bytes.size) return -1
            if (at == stallAt) {
                stalled.countDown()
                check(release.await(60, TimeUnit.SECONDS)) { "Never released" }
            }
            val end = if (at < stallAt) stallAt else bytes.size
            val count = minOf(len, end - at)
            bytes.copyInto(b, off, at, at + count)
            at += count
            return count
        }
    }

    private suspend fun export(): ByteArray =
        ByteArrayOutputStream().also { backup.export { it } }.toByteArray()

    private fun file(vararg records: String): InputStream = fileOfVersion(1, *records)

    private fun fileOfVersion(version: Int, vararg records: String): InputStream =
        ByteArrayInputStream(
            (listOf("""{"type":"radiohz_backup","version":$version}""") + records)
                .joinToString(",", "[", "]")
                .toByteArray(),
        )

    /** A station record, with [source] when given, as version 2 writes it. */
    private fun station(n: Int, source: String? = null) =
        """{"type":"station","station":{"stationuuid":"${testStationId(n)}","name":"Station $n","url":"https://stream.example/$n"}""" +
            (source?.let { ""","source":"$it"}""" } ?: "}")

    /** A record of station [n], added by the user, with [logo] as its logo from the phone. */
    private fun ownStation(n: Int, logo: String) =
        """{"type":"station","station":{"stationuuid":"${testStationId(n)}","name":"Station $n","url":"https://stream.example/$n"},"source":"own","logo":"$logo"}"""

    /** A session record of station 1, with times in milliseconds. */
    private fun session(id: Long, startedAt: Long, endedAt: Long, lastHeardAt: Long) =
        """{"type":"session","id":$id,"station_id":"${testStationId(1)}","started_at":$startedAt,"ended_at":$endedAt,"last_heard_at":$lastHeardAt,"sent_song_info":true}"""

    /** A track record of station 1. */
    private fun track(sessionId: Long, playedAt: Long, text: String) =
        """{"type":"track","station_id":"${testStationId(1)}","session_id":$sessionId,"played_at":$playedAt,"text":"$text"}"""

    /**
     * The phone with history and favourites of its own, unlike [fill]'s: a favourite of station 1
     * alone, an alarm of it, one session of station 1 a day later, a track in it, and Orange
     * settings.
     */
    private suspend fun phoneOfItsOwn() {
        replaceEverything()
        database
            .alarmDao()
            .upsert(Alarm(stationId = testStationId(1), hour = 5, minute = 0).toEntity(T0))
        database.favouriteDao().insert(FavouriteEntity(testStationId(1), 0, T0, null))
        val session =
            database
                .historyDao()
                .insertSession(
                    SessionEntity(
                        0,
                        testStationId(1),
                        T0.plusSeconds(86_400),
                        T0.plusSeconds(87_000),
                        T0.plusSeconds(87_000),
                        false,
                    ),
                )
        database
            .historyDao()
            .insertTrack(
                TrackEntity(
                    0,
                    testStationId(1),
                    session,
                    T0.plusSeconds(86_430),
                    "Own - Song",
                    "Own",
                    "Song",
                ),
            )
    }

    /**
     * The favourites, alarms, sessions and tracks as rows to compare: a favourite's station in
     * "Your order", an alarm's hour, a session's station and times, and a track's station, time,
     * text and session link.
     */
    private fun tablesNow(): Map<String, List<String>> =
        mapOf(
            "favourites" to rows("SELECT station_id FROM favourites ORDER BY position"),
            "alarms" to rows("SELECT hour FROM alarms ORDER BY id"),
            "sessions" to
                rows(
                    "SELECT station_id || '|' || started_at || '|' || ended_at FROM sessions " +
                        "ORDER BY started_at",
                ),
            "tracks" to
                rows(
                    "SELECT station_id || '|' || played_at || '|' || text || '|' || " +
                        "ifnull(session_id, 'null') FROM tracks ORDER BY played_at",
                ),
        )

    /** Some settings and data that a bad file must leave as they are. */
    private suspend fun arrange(): Pair<Settings, String> {
        fill(database)
        settings.update { it.copy(theme = Theme.Purple) }
        return settings.settings.first() to snapshot(database)
    }

    private suspend fun assertUnchanged(before: Pair<Settings, String>) {
        assertEquals(before.first, settings.settings.first())
        assertEquals(before.second, snapshot(database))
    }

    private suspend fun replaceEverything() {
        database.historyDao().deleteTracks()
        database.historyDao().deleteSessions()
        database.backupDao().deleteFavourites()
        database.backupDao().deleteAlarms()
        settings.update { Settings(theme = Theme.Orange) }
    }

    /** [start], then [repeated] for ever, counting the bytes read. */
    private class EndlessStream(start: String, repeated: String) : InputStream() {
        private val start = start.toByteArray()
        private val repeated = repeated.toByteArray()
        var read = 0L

        override fun read(): Int {
            val index = read++
            return if (index < start.size) start[index.toInt()].toInt()
            else repeated[((index - start.size) % repeated.size).toInt()].toInt()
        }
    }

    /**
     * Whether [thread] is parked waiting for a connection of Android's SQLite connection pool, as a
     * write waits while another thread holds the connection in a transaction.
     */
    private fun waitsForTheDatabase(thread: Thread): Boolean =
        LockSupport.getBlocker(thread)?.javaClass?.name ==
            "android.database.sqlite.SQLiteConnectionPool"

    private fun count(table: String): Int = single("SELECT COUNT(*) FROM $table")!!.toInt()

    private fun rows(sql: String): List<String> =
        database.openHelper.readableDatabase.query(sql).use {
            buildList { while (it.moveToNext()) add(it.getString(0)) }
        }

    private fun single(sql: String): String? =
        database.openHelper.readableDatabase.query(sql).use {
            if (it.moveToFirst()) it.getString(0) else null
        }

    companion object {
        val T0: Instant = Instant.parse("2026-12-06T18:00:00Z")

        /** A backup the first release wrote, kept as it was. */
        const val FIRST_RELEASE_BACKUP = "/backup/format-3.json"

        const val SESSION_TIMES =
            "SELECT started_at || '|' || ended_at || '|' || last_heard_at FROM sessions"

        /**
         * Two stations, two favourites, two sessions, two tracks and a recording; with [later],
         * what the first release did not have: a third station, an Icecast copy, the user's edits
         * of it and of station 1, and an alarm of each of the first two stations. The two rows of
         * each table a backup holds differ in every column, as [BackupCoverageTest] needs.
         */
        suspend fun fill(database: RadioHzDatabase, later: Boolean = true) {
            database
                .stationDao()
                .upsert(
                    listOf(
                        stationRow(1)
                            .copy(
                                urlResolved = "https://stream.example/1/live",
                                homepage = "https://one.example/",
                                favicon = "https://one.example/logo.png",
                                tags = "jazz,swing",
                                countryCode = "PT",
                                state = "Porto",
                                codec = "AAC",
                                bitrate = 96,
                                hls = true,
                            ),
                        stationRow(2).copy(source = StoredSource.OWN),
                    ),
                )
            database.favouriteDao().insert(FavouriteEntity(testStationId(2), 0, T0, null))
            database
                .favouriteDao()
                .insert(FavouriteEntity(testStationId(1), 1, T0.plusSeconds(5), T0.plusSeconds(9)))
            val history = database.historyDao()
            val first =
                history.insertSession(
                    SessionEntity(
                        0,
                        testStationId(1),
                        T0,
                        T0.plusSeconds(600),
                        T0.plusSeconds(600),
                        true,
                    ),
                )
            history.insertSession(
                SessionEntity(
                    0,
                    testStationId(2),
                    T0.plusSeconds(900),
                    T0.plusSeconds(1000),
                    T0.plusSeconds(1000),
                    false,
                ),
            )
            history.insertTrack(
                TrackEntity(
                    0,
                    testStationId(1),
                    first,
                    T0.plusSeconds(30),
                    "Artist - Title",
                    "Artist",
                    "Title",
                ),
            )
            history.insertTrack(
                TrackEntity(0, testStationId(2), null, T0.plusSeconds(90), "Jingle", null, null),
            )
            database
                .recordingDao()
                .insert(
                    RecordingEntity(
                        0,
                        testStationId(1),
                        T0,
                        60000,
                        1000,
                        "aac",
                        "content://media/external/audio/media/1",
                        "a.aac",
                        false,
                        "phone",
                        "external_primary",
                    ),
                )
            if (!later) return
            database
                .stationDao()
                .upsert(listOf(stationRow(3, "Night Owl").copy(source = StoredSource.ICECAST)))
            database.stationDao().upsertEdit(StationEditEntity(testStationId(1), "Mine", null, ""))
            database
                .stationDao()
                .upsertEdit(
                    StationEditEntity(
                        testStationId(3),
                        null,
                        "https://three.example/logo.png",
                        "https://three.example/",
                    ),
                )
            database
                .alarmDao()
                .upsert(
                    AlarmEntity(
                        0,
                        testStationId(1),
                        22,
                        5,
                        0b1000001,
                        true,
                        300,
                        20,
                        3,
                        120,
                        true,
                        T0.plusSeconds(60),
                        2,
                        T0.plusSeconds(3),
                    ),
                )
            database
                .alarmDao()
                .upsert(
                    AlarmEntity(
                        0,
                        testStationId(2),
                        7,
                        30,
                        0,
                        false,
                        60,
                        10,
                        null,
                        null,
                        false,
                        null,
                        0,
                        T0,
                    ),
                )
        }

        /**
         * Everything a backup holds, as text: stations, the user's edits of them, alarms,
         * favourites, sessions without their IDs, and tracks with the start of their session in
         * place of its ID.
         */
        fun snapshot(database: RadioHzDatabase): String {
            val queries =
                listOf(
                    "SELECT * FROM stations ORDER BY id",
                    "SELECT * FROM station_edits ORDER BY station_id",
                    "SELECT station_id, hour, minute, days, is_on, rise_seconds, snooze_minutes, snooze_limit, play_minutes, vibrate, saved_at FROM alarms ORDER BY id",
                    "SELECT * FROM favourites ORDER BY position",
                    "SELECT station_id, started_at, ended_at, last_heard_at, sent_song_info FROM sessions ORDER BY started_at",
                    "SELECT t.station_id, se.started_at, t.played_at, t.text, t.artist, t.title FROM tracks t LEFT JOIN sessions se ON se.id = t.session_id ORDER BY t.played_at",
                )
            return queries.joinToString("\n") { sql ->
                database.openHelper.readableDatabase.query(sql).use { cursor ->
                    buildList {
                            while (cursor.moveToNext()) add(
                                (0 until cursor.columnCount).joinToString("|") {
                                    cursor.getString(it) ?: "null"
                                },
                            )
                        }
                        .joinToString("\n")
                }
            }
        }
    }
}

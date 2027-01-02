package com.celsoazevedo.radiohz

import android.content.Context
import android.database.sqlite.SQLiteCantOpenDatabaseException
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteFullException
import android.database.sqlite.SQLiteReadOnlyDatabaseException
import android.os.Looper
import android.util.Log
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.DataGraph
import com.celsoazevedo.radiohz.data.STORAGE_RETRY
import com.celsoazevedo.radiohz.data.StorageFailures
import com.celsoazevedo.radiohz.data.db.FavouriteEntity
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.db.Rescued
import com.celsoazevedo.radiohz.data.db.SessionEntity
import com.celsoazevedo.radiohz.data.db.StoredSource
import com.celsoazevedo.radiohz.data.image.OWN_LOGOS_FOLDER
import com.celsoazevedo.radiohz.data.isStorageFailure
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.readAgainAfterStorageFailures
import com.celsoazevedo.radiohz.data.stationRow
import com.celsoazevedo.radiohz.playback.PlaybackGraph
import com.celsoazevedo.radiohz.playback.PlayerMessage
import com.celsoazevedo.radiohz.testing.backgroundWorkScope
import com.celsoazevedo.radiohz.testing.stopAndJoin
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLog

/**
 * docs/data.md, damage to each store: a failure of the phone's storage ends only the background
 * work it stopped, never the app, in each graph's scope ([StorageFailures]). Each test that builds
 * a graph runs in runTest, which fails a test when any coroutine's failure goes uncaught, as one
 * would end the app; and stops the graph's work before it ends.
 */
@RunWith(AndroidJUnit4::class)
class DamagedStorageTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val databaseFile = context.getDatabasePath(RadioHzDatabase.FILE_NAME)
    private val settingsFolder =
        context.preferencesDataStoreFile(DataGraph.SETTINGS_STORE).parentFile!!

    @Before
    @After
    fun clean() {
        databaseFile.parentFile?.setWritable(true)
        settingsFolder.setWritable(true)
        context.deleteDatabase(RadioHzDatabase.FILE_NAME)
        context.noBackupFilesDir
            .listFiles { it.name.startsWith(RadioHzDatabase.FILE_NAME) }
            ?.forEach { it.delete() }
    }

    /**
     * Each table damaged, as a page overwritten: the start-up work finds it, which ends that work
     * alone and notes the damage; the next start moves the database aside, reads back what it can,
     * deletes the copy, and owes the user the message.
     */
    @Test
    fun damageTheStartUpWorkFindsEndsOnlyThatWorkAndIsDealtWithAtTheNextStart() = runTest {
        damage(givenADatabaseWithAFavouriteAndASessionInProgress())

        val graph = DataGraph(context)
        graph.awaitStartUpWork()
        graph.stopBackgroundWork()

        assertTrue(File(context.noBackupFilesDir, "radiohz.db.damaged").exists())
        val next = DataGraph(context)
        next.awaitStartUpWork()
        assertEquals(emptyList<String>(), next.favourites.ids.first().toList())
        assertEquals(Rescued.NOTHING, next.databaseReset.owed.first())
        assertFalse(File(context.noBackupFilesDir, "radiohz.db.corrupt").exists())
        next.stopBackgroundWork()
    }

    /**
     * A database the app cannot write, as on a phone whose storage went read-only: every read and
     * write fails, the start-up work ends without ending the app, and nothing is taken for damage.
     */
    @Test
    fun aDatabaseThatCannotBeWrittenEndsOnlyTheWorkThatUsesIt() = runTest {
        givenADatabaseWithAFavouriteAndASessionInProgress()
        databaseFile.parentFile!!.listFiles()!!.forEach { it.setWritable(false) }
        databaseFile.parentFile!!.setWritable(false)

        val graph = DataGraph(context)
        graph.awaitStartUpWork()
        val read = runCatching { graph.favourites.ids.first() }
        graph.stopBackgroundWork()

        assertTrue("$read", read.exceptionOrNull() is android.database.SQLException)
        assertFalse(File(context.noBackupFilesDir, "radiohz.db.damaged").exists())
        assertTrue(databaseFile.exists())
    }

    /**
     * The player's message, kept in the settings store, on a phone too full to write it: the
     * message is lost, and the app goes on.
     */
    @Test
    fun aMessageTheSettingsStoreCannotKeepEndsOnlyThatWrite() = runTest {
        settingsFolder.mkdirs()
        settingsFolder.setWritable(false)
        val data = DataGraph(context)
        val playback =
            PlaybackGraph(
                context,
                data,
                alarmsIn(context),
                emptyFlow(),
                playingOn = { it },
                stationDetails = { _, _ -> "" },
                castDetails = { null },
            )

        playback.messages.send(PlayerMessage.LowSpace)
        // The settings store runs a write's change on its caller's thread: for the message, the
        // main thread, which this test runs on. So the test lets the main thread run while it
        // waits, for 10 seconds at most, for a write of its own made after the message's; as the
        // store makes writes one at a time, once the test's has failed so has the message's.
        shadowOf(Looper.getMainLooper()).idle()
        val write =
            async(Dispatchers.IO) {
                runCatching { data.settings.updatePendingMessages { it + "test" } }
            }
        val until = System.nanoTime() + 10_000_000_000
        while (!write.isCompleted && System.nanoTime() < until) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        shadowOf(Looper.getMainLooper()).idle()
        playback.stopBackgroundWork()
        data.stopBackgroundWork()

        val failure = write.await().exceptionOrNull()
        assertTrue("$failure", failure is IOException)
    }

    /**
     * Damage found, a full disk, a read-only database and an I/O error each end their work alone.
     */
    @Test
    fun aFailureOfStorageEndsOnlyItsOwnWork() = runTest {
        val scope = backgroundWorkScope() + StorageFailures
        try {
            listOf(
                    SQLiteDatabaseCorruptException(),
                    SQLiteFullException(),
                    SQLiteReadOnlyDatabaseException(),
                    IOException("No space left on device"),
                )
                .map { failure -> scope.launch { throw failure } }
                .joinAll()
            val after = scope.launch {}
            after.join()

            assertTrue("The scope still takes work", after.isCompleted && !after.isCancelled)
        } finally {
            scope.stopAndJoin()
        }
    }

    /**
     * A mistake in the code is not a failure of storage, a broken constraint or a table missing
     * among them: the handler throws it on, which passes it to the handling of an uncaught failure
     * (kotlinx.coroutines, `handleCoroutineException`), as without the handler. Asked directly: a
     * mistake let go in a coroutine here would be held by the test library and fail the next test.
     */
    @Test
    fun anyOtherFailureStillGoesUncaught() {
        val mistakes =
            listOf(
                IllegalStateException("A mistake"),
                SQLiteConstraintException("FOREIGN KEY constraint failed"),
                SQLiteException("no such table: lists (code 1 SQLITE_ERROR)"),
            )

        for (mistake in mistakes) {
            val thrown = runCatching {
                StorageFailures.handleException(EmptyCoroutineContext, mistake)
            }
            assertEquals(mistake, thrown.exceptionOrNull())
        }
        StorageFailures.handleException(EmptyCoroutineContext, SQLiteFullException())
    }

    /**
     * A full disk inside a transaction of the app's own, as the start-up deletion of old history or
     * the Icecast directory's store: SQLite rolls the transaction back by itself, so ending it
     * fails as well, with a failure that hides the first. That is still a storage failure, which
     * ends only its own work, and the database is left as it was.
     */
    @Test
    fun aFullDiskInsideATransactionIsAStorageFailure() = runTest {
        val database = RadioHzDatabase.build(context, {})
        val station = stationRow(1)
        database.stationDao().upsert(listOf(station))
        val db = database.openHelper.writableDatabase
        val pages =
            db.query("PRAGMA page_count").use {
                it.moveToFirst()
                it.getLong(0)
            }
        // A cap on the pages, as a full disk stops the file growing, on the connection that
        // writes: the one a transaction holds.
        db.beginTransaction()
        try {
            db.query("PRAGMA max_page_count = $pages").use { it.moveToFirst() }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        val at = Instant.now()

        val failure = runCatching {
            database.withTransaction {
                repeat(10_000) {
                    database
                        .historyDao()
                        .insertSession(SessionEntity(0, station.id, at, at, at, false))
                }
            }
        }
            .exceptionOrNull()
        val sessions =
            db.query("SELECT COUNT(*) FROM sessions").use {
                it.moveToFirst()
                it.getInt(0)
            }
        database.close()

        assertTrue("$failure", failure is SQLiteException)
        assertTrue("$failure", isStorageFailure(failure!!))
        StorageFailures.handleException(EmptyCoroutineContext, failure)
        assertEquals(0, sessions)
    }

    /**
     * The settings the player and the recorder follow, read in the main scope for the process's
     * life, are read again after a failure of storage, rather than never again; a mistake still
     * ends the flow.
     */
    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun aFlowThePlayerFollowsIsReadAgainAfterAFailureOfStorage() = runTest {
        var reads = 0
        val settings = flow {
            reads++
            if (reads == 1) throw IOException("The storage failed")
            emit(reads)
        }

        assertEquals(2, settings.readAgainAfterStorageFailures().first())
        assertEquals(STORAGE_RETRY.inWholeMilliseconds, testScheduler.currentTime)
        val mistake = flow<Int> { throw IllegalStateException("A mistake") }
        assertTrue(
            runCatching { mistake.readAgainAfterStorageFailures().first() }.exceptionOrNull()
                is IllegalStateException,
        )
    }

    /** A failure of storage the app goes on after is logged, as a warning naming its class. */
    @Test
    fun aFailureOfStorageIsLogged() = runTest {
        val scope = backgroundWorkScope() + StorageFailures
        try {
            scope.launch { throw SQLiteFullException() }.join()
        } finally {
            scope.stopAndJoin()
        }

        val logged = ShadowLog.getLogs().filter { it.type == Log.WARN && it.tag == "RadioHz" }
        assertTrue(
            "$logged",
            logged.any { it.msg.contains("android.database.sqlite.SQLiteFullException") },
        )
    }

    /**
     * Room's own work, the watch of its tables that paged lists use among it, carries
     * [StorageFailures]: a database SQLite cannot open while a paged list is shown ends only that
     * work, not the app.
     */
    @Suppress("RestrictedApi")
    @Test
    fun roomsOwnWorkEndsAloneWhenStorageFailsIt() {
        val uncaught = CopyOnWriteArrayList<Throwable>()
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, failure -> uncaught += failure }
        val database = RadioHzDatabase.build(context, {})
        try {
            runBlocking {
                database
                    .getCoroutineScope()
                    .launch {
                        throw SQLiteCantOpenDatabaseException("unable to open database file")
                    }
                    .join()
            }

            assertEquals(emptyList<Throwable>(), uncaught.toList())
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before)
            database.close()
        }
    }

    /**
     * Settings damaged, as a device transfer can leave them, are replaced by the defaults, and the
     * user is told once, with the player's messages.
     */
    @Test
    fun damagedSettingsAreResetAndTheUserTold() = runTest {
        val file = context.preferencesDataStoreFile(DataGraph.SETTINGS_STORE)
        file.parentFile!!.mkdirs()
        file.writeBytes(ByteArray(64) { 0x5A })

        val graph = DataGraph(context)
        val pending = graph.settings.pendingMessages.first()
        assertEquals(Settings(), graph.settings.settings.first())
        graph.stopBackgroundWork()

        assertEquals(setOf("settings_reset"), pending)
        file.delete()
    }

    /**
     * docs/data.md, logos of stations the user added: after a reset, the start-up pass removes the
     * logos from the device that no station names only once the rescue has read the user's stations
     * back: the logo of a station the rescue brought back stays, and one nothing names goes.
     */
    @Test
    fun aResetKeepsTheLogosOfTheStationsTheRescueBroughtBack() = runTest {
        val logos = File(context.filesDir, OWN_LOGOS_FOLDER).apply { mkdirs() }
        val (used, unused) =
            listOf("a", "b").map {
                File(logos, it.repeat(64) + ".webp").apply { writeText("an image") }
            }
        givenADatabaseWithAFavouriteAndASessionInProgress(logo = "own-logo:" + "a".repeat(64))
        // As damage found while the database was open leaves it, to be moved aside at the start.
        File(context.noBackupFilesDir, "radiohz.db.damaged").writeText("reset")

        val graph = DataGraph(context)
        graph.awaitStartUpWork()
        graph.stopBackgroundWork()

        assertTrue("The rescued station's logo", used.exists())
        assertFalse("A logo no station names", unused.exists())
        logos.deleteRecursively()
    }

    /**
     * The app's database with a favourite and a session in progress, as a killed app leaves it,
     * closed; the favourite a station the user added with [logo] when one is given. Returns the
     * first page of each table and index, but Room's own table and Android's, and the size of a
     * page.
     */
    private suspend fun givenADatabaseWithAFavouriteAndASessionInProgress(
        logo: String? = null,
    ): Pair<List<Long>, Int> {
        val database = RadioHzDatabase.build(context, {})
        val station =
            stationRow(1).let {
                if (logo == null) it else it.copy(source = StoredSource.OWN, favicon = logo)
            }
        database.stationDao().upsert(listOf(station))
        database.favouriteDao().insert(FavouriteEntity(station.id, 0, Instant.EPOCH, null))
        val started = Instant.now().minusSeconds(3_600)
        database
            .historyDao()
            .insertSession(SessionEntity(0, station.id, started, null, started, false))
        val db = database.openHelper.writableDatabase
        val pages =
            db.query(
                    "SELECT rootpage FROM sqlite_master WHERE rootpage > 0 AND " +
                        "name NOT IN ('room_master_table', 'android_metadata')",
                )
                .use { buildList { while (it.moveToNext()) add(it.getLong(0)) } }
        val size =
            db.query("PRAGMA page_size").use {
                it.moveToFirst()
                it.getInt(0)
            }
        db.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.count }
        database.close()
        return pages to size
    }

    /**
     * Overwrites each of [pages] of the database file with bytes no page holds: Room opens the
     * database as it is, and SQLite finds it damaged when a statement reads any of the app's
     * tables.
     */
    private fun damage(pages: Pair<List<Long>, Int>) {
        val (numbers, size) = pages
        RandomAccessFile(databaseFile, "rw").use { file ->
            for (page in numbers) {
                file.seek((page - 1) * size)
                file.write(ByteArray(size) { 0x5A })
            }
        }
    }
}

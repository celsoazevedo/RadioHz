package com.celsoazevedo.radiohz.data

import android.content.Context
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.db.StationEntity
import com.celsoazevedo.radiohz.data.db.StoredSource
import com.celsoazevedo.radiohz.data.image.OwnLogos
import com.celsoazevedo.radiohz.data.image.TestImages
import com.celsoazevedo.radiohz.data.image.isOwnLogo
import com.celsoazevedo.radiohz.data.model.AlarmChoices
import com.celsoazevedo.radiohz.data.model.ConvertedFormat
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.CountryChoice
import com.celsoazevedo.radiohz.data.model.FavouritesSort
import com.celsoazevedo.radiohz.data.model.FavouritesView
import com.celsoazevedo.radiohz.data.model.IcecastUpdate
import com.celsoazevedo.radiohz.data.model.KeepFor
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.data.model.RecordingConversion
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.StartPage
import com.celsoazevedo.radiohz.data.model.Theme
import java.io.File
import java.time.Instant
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/data.md, backup, at the scale the app is built for (docs/quality.md, performance), on a
 * phone: 100,000 tracks, 10,000 sessions, 5,000 favourites with their stations, stations the user
 * added with logos from the phone, and every setting changed, exported from one database and
 * imported into an empty one, each opened as the app opens its own. Every row and setting comes
 * back, as `BackupAtScaleTest` checks on the JVM, whose filling this mirrors. Each transfer's time
 * on the clock, and the process's resident memory and Java heap at their highest while it runs, go
 * to the instrumentation's status (`BACKUP_AT_SCALE`) and the log, to be read; no time or size is
 * asserted, since an emulator's speed depends on the machine.
 */
@RunWith(AndroidJUnit4::class)
class BackupAtScaleDeviceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val folder = File(context.cacheDir, "backup-at-scale-test")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val databases = mutableListOf<RadioHzDatabase>()

    @Before
    fun clean() {
        folder.deleteRecursively()
        NAMES.forEach { context.deleteDatabase(it) }
    }

    @After
    fun close() {
        scope.cancel()
        databases.forEach { it.close() }
        clean()
    }

    @Test
    fun everyRowAndSettingComesBack() = runBlocking {
        val (backUp, backUpSettings, backUpLogos) = phone(NAMES[0])
        val (restore, restoreSettings, restoreLogos) = phone(NAMES[1])
        fillToScale(backUp.database, backUpLogos)
        backUpSettings.update { EVERY_SETTING_CHANGED }
        // An import never makes Keep recordings shorter: with the shortest here, the file's comes.
        restoreSettings.update { it.copy(keepRecordings = KeepFor.OneMonth) }
        val file = File(folder, "backup.json")

        val exported = measured {
            backUp.repository.export(BackupType.entries.toSet()) { file.outputStream() }
        }
        val imported = measured {
            val read = restore.repository.read(file.length()) { file.inputStream() }
            val chosen = (read as ReadResult.Read).file
            restore.repository.import(chosen, chosen.holds.keys)
        }

        report("export", exported, "import", imported, file.length())
        assertEquals(ImportResult.Imported, imported.result)
        assertEquals(EVERY_SETTING_CHANGED, restoreSettings.settings.first())
        for (sql in COMPARED) {
            assertEquals(sql, rows(backUp.database, sql), rows(restore.database, sql))
        }
        val logos =
            rows(
                restore.database,
                "SELECT favicon FROM stations WHERE source = '${StoredSource.OWN}'",
            )
        assertEquals(OWN_STATIONS, logos.size)
        logos.forEachIndexed { i, favicon ->
            assertTrue(favicon, isOwnLogo(favicon))
            val kept = checkNotNull(restoreLogos.read(favicon))
            assertEquals(ownLogoSide(i), BitmapFactory.decodeByteArray(kept, 0, kept.size).width)
        }
    }

    private class Backup(val database: RadioHzDatabase, val repository: JsonBackupRepository)

    private data class Phone(
        val backup: Backup,
        val settings: SettingsRepository,
        val ownLogos: OwnLogos,
    )

    private fun phone(name: String): Phone {
        val database = RadioHzDatabase.build(context, {}, name).also { databases += it }
        val settings =
            DataStoreSettingsRepository(
                PreferenceDataStoreFactory.create(scope = scope) {
                    File(folder, "$name.preferences_pb")
                },
                wallpaperAvailable = true,
            ) {
                null
            }
        val history = RoomHistoryRepository(database, scope) { null }
        val ownLogos = OwnLogos({ File(folder, "$name/own_logos") })
        val repository =
            JsonBackupRepository(
                database,
                settings,
                history::endSessionsInProgress,
                { File(folder, "$name/export") },
                ownLogos,
            ) {
                NOW
            }
        return Phone(Backup(database, repository), settings, ownLogos)
    }

    /** What [block] returned, how long it took, and the memory it took at its highest. */
    private class Measured<T>(
        val result: T,
        val millis: Long,
        val residentBefore: Long,
        val residentPeak: Long,
        val heapBefore: Long,
        val heapPeak: Long,
    )

    /**
     * Runs [block] while a thread reads the process's resident memory and the Java heap in use
     * every 5 ms, after a collection so that what an earlier step left does not count.
     */
    private suspend fun <T> measured(block: suspend () -> T): Measured<T> {
        Runtime.getRuntime().gc()
        val residentBefore = resident()
        val heapBefore = heap()
        var residentPeak = residentBefore
        var heapPeak = heapBefore
        val running = AtomicBoolean(true)
        val sampler = thread {
            while (running.get()) {
                residentPeak = maxOf(residentPeak, resident())
                heapPeak = maxOf(heapPeak, heap())
                SystemClock.sleep(5)
            }
        }
        val started = SystemClock.elapsedRealtime()
        val result = block()
        val millis = SystemClock.elapsedRealtime() - started
        running.set(false)
        sampler.join()
        return Measured(result, millis, residentBefore, residentPeak, heapBefore, heapPeak)
    }

    /** The process's resident memory, in bytes, from /proc/self/statm. */
    private fun resident(): Long =
        File("/proc/self/statm").readText().split(" ")[1].toLong() *
            Os.sysconf(OsConstants._SC_PAGESIZE)

    private fun heap(): Long = Runtime.getRuntime().run { totalMemory() - freeMemory() }

    private fun report(vararg parts: Any) {
        val text = buildString {
            for ((name, measured) in parts.toList().dropLast(1).chunked(2)) {
                measured as Measured<*>
                append(
                    "$name ${measured.millis} ms, resident ${mb(measured.residentBefore)} to " +
                        "${mb(measured.residentPeak)} MB, heap ${mb(measured.heapBefore)} to " +
                        "${mb(measured.heapPeak)} MB; ",
                )
            }
            append("file ${mb(parts.last() as Long)} MB")
        }
        android.util.Log.i("BACKUP_AT_SCALE", text)
        InstrumentationRegistry.getInstrumentation()
            .sendStatus(0, Bundle().apply { putString("BACKUP_AT_SCALE", text) })
    }

    private fun mb(bytes: Long) = "%.1f".format(bytes / 1048576.0)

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

    private companion object {
        val NAMES = listOf("backup-at-scale-from.db", "backup-at-scale-to.db")
        val NOW: Instant = Instant.parse("2026-12-06T18:00:00Z")

        const val STATIONS = 6_000
        const val FAVOURITES = 5_000
        const val SESSIONS = 10_000
        const val TRACKS = 100_000
        const val OWN_STATIONS = 50
        const val HOUR = 3_600_000L

        val EVERY_SETTING_CHANGED =
            Settings(
                theme = Theme.Graphite,
                wallpaperColours = true,
                mode = Mode.Light,
                pureBlack = true,
                country = CountryChoice.Chosen(Country("NZ")),
                favouritesSort = FavouritesSort.RecentlyAdded,
                favouritesView = FavouritesView.Grid,
                history = false,
                recording = false,
                continueAfterPause = true,
                alarms = false,
                alarmsTab = true,
                newAlarms = AlarmChoices(20, 3, 300, playMinutes = null, vibrate = true),
                startPage = StartPage.History,
                keepHistory = KeepFor.OneMonth,
                keepRecordings = KeepFor.OneYear,
                recordingConversion = RecordingConversion.AlwaysConvert,
                convertedFormat = ConvertedFormat.Flac,
                opusBitrate = 64,
                aacBitrate = 160,
                icecastDirectory = true,
                icecastUpdate = IcecastUpdate.EveryMonth,
                icecastWifiOnly = false,
                sleepTimerMinutes = 50,
            )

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

        fun ownLogoSide(i: Int) = 200 + i

        /** As `BackupAtScaleTest.fillToScale` fills the database; change both together. */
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
                    StationEntity(
                        id = "00000000-0000-4000-8000-%012d".format(Locale.ROOT, STATIONS + 1 + i),
                        name = "My station $i",
                        url = "https://stream.example/own/$i",
                        urlResolved = "",
                        homepage = "",
                        favicon = ownLogos.store(logo),
                        tags = "",
                        countryCode = "",
                        state = "",
                        codec = "MP3",
                        bitrate = 128,
                        hls = false,
                        source = StoredSource.OWN,
                    )
                }
            database.stationDao().upsert(own)
        }
    }
}

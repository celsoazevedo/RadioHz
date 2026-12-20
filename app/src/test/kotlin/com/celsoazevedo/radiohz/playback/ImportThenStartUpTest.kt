package com.celsoazevedo.radiohz.playback

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.RadioHzApplication
import com.celsoazevedo.radiohz.RadioHzGraph
import com.celsoazevedo.radiohz.data.DataGraph
import com.celsoazevedo.radiohz.data.DataStoreSettingsRepository
import com.celsoazevedo.radiohz.data.HttpClientFactory
import com.celsoazevedo.radiohz.data.ImportResult
import com.celsoazevedo.radiohz.data.JsonBackupRepository
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.db.RecordingEntity
import com.celsoazevedo.radiohz.data.discoveryDns
import com.celsoazevedo.radiohz.data.image.OwnLogos
import com.celsoazevedo.radiohz.data.import
import com.celsoazevedo.radiohz.data.model.KeepFor
import com.celsoazevedo.radiohz.data.stationRow
import com.celsoazevedo.radiohz.testing.testHttpClientFactory
import java.io.File
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * docs/data.md, import: an import never makes Keep recordings shorter, so the start after it
 * deletes no recording it kept. With Keep recordings at Forever, a backup with Recording on and
 * Keep recordings at 1 month is imported before the app's graph is built; as the graph starts, a
 * saved recording of 40 days ago is kept.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = ImportThenStartUpTest.App::class)
class ImportThenStartUpTest {
    /**
     * The app, over an in-memory database holding [OLD], with the backup imported before it starts.
     */
    class App : RadioHzApplication() {
        lateinit var database: RadioHzDatabase
            private set

        lateinit var keptFor: KeepFor
            private set

        override fun createGraph(): RadioHzGraph {
            StoredMedia.install(OLD)
            database = Room.inMemoryDatabaseBuilder(this, RadioHzDatabase::class.java).build()
            runBlocking {
                val station = stationRow(1)
                database.stationDao().upsert(listOf(station))
                database
                    .recordingDao()
                    .insert(
                        RecordingEntity(
                            OLD,
                            station.id,
                            Instant.now().minus(Duration.ofDays(40)),
                            1_000,
                            100,
                            "aac",
                            "content://media/external_primary/audio/media/$OLD",
                            "$OLD.aac",
                            false,
                            "phone",
                            "external_primary",
                        ),
                    )
                // Imported into the settings as stored, before the graph's own store reads them.
                val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
                val settings =
                    DataStoreSettingsRepository(
                        PreferenceDataStoreFactory.create(scope = scope) {
                            preferencesDataStoreFile(DataGraph.SETTINGS_STORE)
                        },
                        wallpaperAvailable = true,
                    ) {
                        null
                    }
                val backup =
                    JsonBackupRepository(
                        database,
                        settings,
                        {},
                        { File(cacheDir, "transfer") },
                        OwnLogos({ File(filesDir, "own_logos") }),
                    )
                val file =
                    """[{"type":"radiohz_backup","version":2},""" +
                        """{"type":"settings","settings":{"recording":true,"keep_recordings":"one_month"}}]"""
                check(backup.import { file.byteInputStream() } == ImportResult.Imported)
                keptFor = settings.settings.first().keepRecordings
                scope.coroutineContext.job.cancelAndJoin()
            }
            val data =
                DataGraph(
                    this,
                    database,
                    testHttpClientFactory(),
                    HttpClientFactory::apiClient,
                    discoveryDns(emptyList()),
                    443,
                )
            return RadioHzGraph(this, data)
        }
    }

    private val app = ApplicationProvider.getApplicationContext<App>()

    @After fun stop() = runBlocking { app.graph.stopBackgroundWork() }

    @Test
    fun aRecordingTheImportedPeriodWouldDeleteIsKeptAsTheGraphStarts() = runBlocking {
        app.graph.awaitStartUpWork()

        assertEquals(KeepFor.Forever, app.keptFor)
        assertEquals(listOf(OLD), app.database.recordingDao().recordings().first().map { it.id })
    }

    companion object {
        const val OLD = 1L
    }
}

package com.celsoazevedo.radiohz.playback

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.RadioHzApplication
import com.celsoazevedo.radiohz.RadioHzGraph
import com.celsoazevedo.radiohz.data.DataGraph
import com.celsoazevedo.radiohz.data.HttpClientFactory
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.db.RecordingEntity
import com.celsoazevedo.radiohz.data.discoveryDns
import com.celsoazevedo.radiohz.data.stationRow
import com.celsoazevedo.radiohz.testing.testHttpClientFactory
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
 * docs/data.md, retention: as the app's graph is built, with Recording on and Keep recordings at 1
 * month, the saved recordings older than it are deleted, through the recorder, and the newer one is
 * kept.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = StartUpRetentionTest.App::class)
class StartUpRetentionTest {
    /** The app, over an in-memory database holding [OLD] and [RECENT] before it starts. */
    class App : RadioHzApplication() {
        lateinit var database: RadioHzDatabase
            private set

        override fun createGraph(): RadioHzGraph {
            database = Room.inMemoryDatabaseBuilder(this, RadioHzDatabase::class.java).build()
            runBlocking {
                val station = stationRow(1)
                database.stationDao().upsert(listOf(station))
                val now = Instant.now()
                for ((id, daysAgo) in listOf(OLD to 40L, RECENT to 10L)) {
                    database
                        .recordingDao()
                        .insert(
                            RecordingEntity(
                                id,
                                station.id,
                                now.minus(Duration.ofDays(daysAgo)),
                                1_000,
                                100,
                                "aac",
                                "content://media/external_primary/audio/media/$id",
                                "$id.aac",
                                false,
                                "phone",
                                "external_primary",
                            ),
                        )
                }
                // The settings as stored, before the graph's own store reads them.
                val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
                PreferenceDataStoreFactory.create(scope = scope) {
                        preferencesDataStoreFile(DataGraph.SETTINGS_STORE)
                    }
                    .edit { it[stringPreferencesKey("keep_recordings")] = "one_month" }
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
    fun theRecordingsOlderThanKeepRecordingsAreDeletedAsTheGraphStarts() = runBlocking {
        app.graph.awaitStartUpWork()

        assertEquals(listOf(RECENT), app.database.recordingDao().recordings().first().map { it.id })
    }

    companion object {
        const val OLD = 1L
        const val RECENT = 2L
    }
}

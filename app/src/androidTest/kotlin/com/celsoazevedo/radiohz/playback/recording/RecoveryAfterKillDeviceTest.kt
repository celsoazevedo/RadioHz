package com.celsoazevedo.radiohz.playback.recording

import android.content.Context
import android.os.Process
import android.provider.MediaStore
import android.util.Log
import androidx.core.net.toUri
import androidx.media3.exoplayer.ExoPlayer
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.celsoazevedo.radiohz.data.HttpClientFactory
import com.celsoazevedo.radiohz.data.RoomRecordingIndex
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.toEntity
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.StationLoadControl
import com.celsoazevedo.radiohz.playback.StreamAddress
import com.celsoazevedo.radiohz.playback.StreamConnections
import com.celsoazevedo.radiohz.playback.buildExoPlayer
import com.celsoazevedo.radiohz.playback.cast.PhoneCastRelay
import com.celsoazevedo.radiohz.playback.mediaItem
import java.net.InetAddress
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/playback.md, recovery and missing files: a recording whose process was killed is recovered
 * at the next start. The process must die between the two halves, so they run as two
 * instrumentation runs, chosen with the argument `recorderStep`; without it both are skipped:
 * 1. `kill`: records a local stream for three seconds, its row in a database file of the test's
 *    own, then kills the process as a crash would. The argument `recorderStream` names the tone
 *    fixture played, `/lc.aac` by default; `/opus.ogg`, `/vorbis.ogg` and `/flac.oga` for Opus,
 *    Vorbis and FLAC.
 * 2. `recover`: in a new process, recovers what the first left, checks it, and deletes the file and
 *    the database.
 *
 * The test APK's runner is the app's own (app/build.gradle.kts, testInstrumentationRunner). The
 * first run reports that the process crashed, as it kills itself:
 * ```
 * ANDROID_SERIAL=$SERIAL ./gradlew installFossDebug installFossDebugAndroidTest
 * RUNNER=com.celsoazevedo.radiohz.test/com.celsoazevedo.radiohz.testing.RadioHzTestRunner
 * TEST=com.celsoazevedo.radiohz.playback.recording.RecoveryAfterKillDeviceTest
 * adb -s $SERIAL shell am instrument -w -e recorderStep kill -e class $TEST $RUNNER
 * adb -s $SERIAL shell am instrument -w -e recorderStep recover -e class $TEST $RUNNER
 * adb -s $SERIAL shell pm clear com.celsoazevedo.radiohz
 * ```
 */
@RunWith(AndroidJUnit4::class)
class RecoveryAfterKillDeviceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val step = InstrumentationRegistry.getArguments().getString("recorderStep")
    private val stream =
        InstrumentationRegistry.getArguments().getString("recorderStream") ?: "/lc.aac"

    @Test
    fun killWhileRecording() {
        assumeTrue(step == "kill")
        val database = database()
        val index = RoomRecordingIndex(database)
        val station = deviceStation()
        runBlocking { database.stationDao().upsert(listOf(station.toEntity())) }
        // The process is killed below, which ends the recorder's work in this scope.
        val recorder =
            MediaStoreRecorder(context, PhoneRecordingPlaces(context), index, {}, recorderScope())
        val server = FixtureServer(times = 20)
        lateinit var exo: ExoPlayer
        onMain {
            exo =
                buildExoPlayer(
                    context,
                    recorder,
                    StreamConnections(clients().streamClient()),
                    StationLoadControl(),
                    PhoneCastRelay(context),
                )
            exo.setMediaItem(StreamAddress(server.url(stream).toHttpUrl(), false).mediaItem())
            exo.prepare()
            exo.play()
        }
        waitFor { recorder.state.value == RecordingState.Available }
        onMain { recorder.start(station) }
        waitFor { runBlocking { index.recordings.first() }.any { it.inProgress } }

        Thread.sleep(3_000)

        Log.i(TAG, "Killed with ${recorder.progress.value.bytes} bytes written")
        Process.killProcess(Process.myPid())
    }

    @Test
    fun recoverAfterTheKill() {
        assumeTrue(step == "recover")
        val database = database()
        val index = RoomRecordingIndex(database)
        val files = MediaStoreFiles(context)
        val left = runBlocking { index.recordings.first() }.single()
        assertTrue(left.inProgress)
        val uri = left.uri.toUri()
        assertEquals("1", mediaStoreColumn(context, uri, MediaStore.Audio.Media.IS_PENDING))
        val onDisk = checkNotNull(files.open(left.uri)).use { it.statSize }

        // The recorder's scope outlives the recovery: it also gives up folders no longer needed.
        val work = recorderScope()
        try {
            runBlocking {
                MediaStoreRecorder(context, PhoneRecordingPlaces(context), index, {}, work)
                    .recover()
                    .join()
            }

            val recovered = runBlocking { index.recordings.first() }.single()
            Log.i(TAG, "$onDisk bytes on disk after the kill, ${recovered.sizeBytes} whole")
            assertFalse(recovered.inProgress)
            assertEquals(formatOf(stream), recovered.format)
            assertEquals("0", mediaStoreColumn(context, uri, MediaStore.Audio.Media.IS_PENDING))
            assertTrue("At most a second lost", recovered.duration.inWholeMilliseconds > 1_500)
            // Up to the last whole frame (ADTS: 8,191 bytes at most) or Ogg page (65,307).
            val unit = if (recovered.format == RecordingFormat.Aac) 8_191 else 65_307
            assertTrue(recovered.sizeBytes in (onDisk - unit)..onDisk)
            val decoded = decode(context, uri)
            assertEquals(recovered.duration.inWholeMilliseconds, decoded.durationUs / 1000)
            if (recovered.format == RecordingFormat.Aac) {
                assertEquals(
                    decoded.frames * 1024 * 1_000_000L / decoded.frameRate / 1000,
                    recovered.duration.inWholeMilliseconds,
                )
            }
        } finally {
            work.stopAndJoin()
            files.delete(left.uri)
            database.close()
            context.deleteDatabase(DATABASE)
        }
    }

    private fun database() =
        Room.databaseBuilder(context, RadioHzDatabase::class.java, DATABASE).build()

    private fun clients() =
        HttpClientFactory(
            { "RadioHz/test" },
            Dns { listOf(InetAddress.getByName("127.0.0.1")) },
            InetAddress::isLoopbackAddress,
        )

    private companion object {
        const val DATABASE = "recorder-kill-test.db"
        const val TAG = "RecoveryAfterKill"
    }
}

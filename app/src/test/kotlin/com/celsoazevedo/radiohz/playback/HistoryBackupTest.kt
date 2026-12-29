package com.celsoazevedo.radiohz.playback

import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.FakeSettingsRepository
import com.celsoazevedo.radiohz.data.ImportResult
import com.celsoazevedo.radiohz.data.JsonBackupRepository
import com.celsoazevedo.radiohz.data.RoomHistoryRepository
import com.celsoazevedo.radiohz.data.export
import com.celsoazevedo.radiohz.data.image.OwnLogos
import com.celsoazevedo.radiohz.data.import
import com.celsoazevedo.radiohz.data.inMemoryDatabase
import com.celsoazevedo.radiohz.data.model.Session
import com.celsoazevedo.radiohz.data.toEntity
import com.celsoazevedo.radiohz.testing.backgroundWorkScope
import com.celsoazevedo.radiohz.testing.stopAndJoin
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/**
 * docs/data.md, history and import: the history the real player writes to the app's database, by
 * pausing and playing, is the same after it is exported, cleared and imported.
 */
@RunWith(AndroidJUnit4::class)
class HistoryBackupTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    @get:Rule val folder = TemporaryFolder()

    private val rig = PlayerRig()
    private val player = rig.player
    private val station = rig.station("/live.aac")
    private val work = backgroundWorkScope()
    private val database = inMemoryDatabase()
    private val history = RoomHistoryRepository(database, work) { station.id }
    private val backup by lazy {
        JsonBackupRepository(
            database,
            FakeSettingsRepository(),
            history::endSessionsInProgress,
            { File(folder.root, "transfer") },
            OwnLogos({ File(folder.root, "own_logos") }),
            now = rig::now,
        )
    }

    @After
    fun tearDown() {
        rig.close()
        work.stopAndJoin()
        database.close()
    }

    /**
     * A song goes on across a pause in a listen under 30 seconds, which is dropped, and stays its
     * 60 seconds in the next: it counts in the session kept, which starts after the song did.
     */
    @Test
    fun aSongBegunInAListenTooShortToKeepStaysInItsSession() {
        runBlocking { database.stationDao().upsert(listOf(station.toEntity())) }
        rig.historyStore = history
        // 51.5 seconds, so the song cannot stay its 60 in the first listen.
        serve(repeats = 15)
        player.playStation(station.id)
        rig.runUntil { player.state.value.song is SongState.Known }
        rig.runUntil { "start" in rig.historyWrites }
        player.pause()
        rig.runUntil { rig.historyWrites == listOf("start", "end") }
        rig.passTime(5_000)
        // 68.7 seconds, so it stays them in the second, by the stream's end at the latest.
        serve(repeats = 20)

        player.play()
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.passTime(40_000)
        rig.runUntil { rig.historyWrites.count { it == "end" } == 2 }

        val heard = sessions()
        assertEquals(listOf(1), heard.map { it.songCount })
        val songAt = rig.trackTimes.single()
        assertTrue("$songAt, $heard", songAt < heard.single().startedAt)
        val file = ByteArrayOutputStream().also { runBlocking { backup.export { it } } }
        runBlocking {
            database.historyDao().deleteTracks()
            database.historyDao().deleteSessions()
        }
        assertEquals(
            ImportResult.Imported,
            runBlocking { backup.import { file.toByteArray().inputStream() } },
        )
        assertEquals(heard, sessions())
    }

    private fun serve(repeats: Int) {
        val stream = withIcy(repeated(fixture("lc.aac"), repeats), listOf("Miles Davis - So What"))
        rig.server.answer("/live.aac", audio(stream, "audio/aac", "icy-metaint" to "$ICY_INTERVAL"))
    }

    /** The sessions as History shows them, without their IDs, which an import gives anew. */
    private fun sessions(): List<Session> = runBlocking {
        history.endedSessionIds().map { checkNotNull(history.session(it).first()).copy(id = 0) }
    }
}

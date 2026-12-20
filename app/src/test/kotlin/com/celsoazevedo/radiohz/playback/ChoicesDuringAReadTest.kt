package com.celsoazevedo.radiohz.playback

import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.testing.SampleData
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric

/**
 * docs/playback.md, the player interface: what each choice does while the row of the station or
 * recording chosen before it is still being read. The last choice wins, and from the choice until
 * the new item is loaded the item loaded before it shows as it was. Each test reads every state the
 * player publishes, as a collector of [RadioPlayer.state] sees them, and holds the reads until the
 * main looper and Media3 have nothing left to do, as a slow database read would.
 */
@RunWith(AndroidJUnit4::class)
class ChoicesDuringAReadTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val folder = createTempDirectory("recordings").toFile()
    private val rig = PlayerRig()
    private val player = rig.player
    private val live = repeated(fixture("lc.aac"), 20)
    private val first = rig.station("/first.aac")
    private val second = rig.station("/second.aac", id = SECOND_ID, name = "Second")
    private val states = CopyOnWriteArrayList<PlayerState>()

    init {
        Robolectric.setupContentProvider(TestMediaStore::class.java, "media")
        rig.server.answer("/first.aac", audio(live))
        rig.server.answer("/second.aac", audio(live))
        rig.scope.launch(start = CoroutineStart.UNDISPATCHED) {
            player.state.collect { states += it }
        }
    }

    @After
    fun tearDown() {
        TestMediaStore.files.clear()
        folder.deleteRecursively()
        rig.close()
    }

    @Test
    fun aStationPlayingShowsAsItWasUntilTheNextIsLoaded() {
        playing(first)
        val chosenAt = states.size

        duringARead { player.playStation(second.id) }
        rig.runUntil { item() == second && status() == PlayerStatus.Playing }

        assertShownAsItWasUntilReplaced(chosenAt, first, PlayerStatus.Playing)
        assertEquals("Connected again", 1, rig.server.requestsTo("/first.aac"))
    }

    @Test
    fun aStationPausedShowsAsItWasUntilTheNextIsLoaded() {
        playing(first)
        player.pause()
        val chosenAt = states.size

        duringARead { player.playStation(second.id) }
        rig.runUntil { item() == second && status() == PlayerStatus.Playing }

        assertShownAsItWasUntilReplaced(chosenAt, first, PlayerStatus.Paused)
    }

    @Test
    fun aRecordingPlayingShowsAsItWasUntilTheStationIsLoaded() {
        val recording = saved()
        player.playRecording(recording.id)
        rig.runUntil { status() == PlayerStatus.Playing }
        val chosenAt = states.size

        duringARead { player.playStation(second.id) }
        rig.runUntil { item() == second && status() == PlayerStatus.Playing }

        val shown = states.drop(chosenAt).takeWhile { it.item is PlayerItem.SavedRecording }
        assertEquals(
            "The recording shown in another status before the station was loaded",
            emptyList<PlayerStatus>(),
            shown.map { it.status }.filter { it != PlayerStatus.Playing },
        )
        assertEquals(PlayerStatus.Connecting, states[chosenAt + shown.size].status)
    }

    @Test
    fun aStationPlayingShowsAsItWasUntilARecordingIsLoaded() {
        val recording = saved()
        playing(first)
        val chosenAt = states.size

        duringARead { player.playRecording(recording.id) }
        rig.runUntil { status() == PlayerStatus.Playing && item() == null }

        assertShownAsItWasUntilReplaced(chosenAt, first, PlayerStatus.Playing, next = null)
    }

    /**
     * Choosing the station still loaded while another is read keeps it, and the read is dropped.
     */
    @Test
    fun theStationLoadedChosenAgainDuringAReadStays() {
        playing(first)

        duringARead {
            player.playStation(second.id)
            player.playStation(first.id)
        }
        settle()

        assertFalse(
            "The station read first was loaded though the one loaded was chosen after it",
            states.any { it.item?.station == second },
        )
        assertEquals(first, item())
        assertEquals(PlayerStatus.Playing, status())
        assertEquals("Connected again", 1, rig.server.requestsTo("/first.aac"))
        assertEquals(0, rig.server.requestsTo("/second.aac"))
        assertEquals("inUse ${first.id}", rig.dataEvents.last())
    }

    @Test
    fun thePausedStationLoadedChosenAgainDuringAReadPlays() {
        playing(first)
        player.pause()

        duringARead {
            player.playStation(second.id)
            player.playStation(first.id)
        }
        rig.runUntilStatus(PlayerStatus.Playing)

        assertEquals("The station chosen first was played", first, item())
    }

    @Test
    fun theStationLoadedChosenDuringARecordingsReadStays() {
        val recording = saved()
        playing(first)

        duringARead {
            player.playRecording(recording.id)
            player.playStation(first.id)
        }
        settle()

        assertFalse(
            "The recording read first was loaded",
            states.any { it.item is PlayerItem.SavedRecording },
        )
        assertEquals(first, item())
        assertEquals(PlayerStatus.Playing, status())
        assertEquals(1, rig.server.requestsTo("/first.aac"))
    }

    @Test
    fun aStationChosenDuringARecordingsReadWins() {
        val recording = saved()
        playing(first)

        duringARead {
            player.playRecording(recording.id)
            player.playStation(second.id)
        }
        rig.runUntil { item() == second && status() == PlayerStatus.Playing }

        assertFalse(
            "The recording read first was loaded",
            states.any { it.item is PlayerItem.SavedRecording },
        )
    }

    /** Play during a read leaves the read to finish: what is read plays. */
    @Test
    fun playDuringAReadPlaysWhatIsRead() {
        playing(first)

        duringARead {
            player.playStation(second.id)
            player.play()
        }
        rig.runUntil { item() == second && status() == PlayerStatus.Playing }

        assertEquals(1, rig.server.requestsTo("/first.aac"))
        assertEquals(1, rig.server.requestsTo("/second.aac"))
    }

    @Test
    fun pauseThenPlayDuringAReadPlaysWhatIsRead() {
        playing(first)
        player.pause()

        duringARead {
            player.playStation(second.id)
            player.pause()
            player.play()
        }
        rig.runUntilStatus(PlayerStatus.Playing)

        assertEquals("Play after Pause restarted the station loaded", second, item())
        assertEquals(1, rig.server.requestsTo("/first.aac"))
    }

    /** Play during a recording's read leaves it to finish: the recording plays. */
    @Test
    fun playDuringARecordingsReadPlaysTheRecording() {
        val recording = saved()
        playing(first)
        player.pause()

        duringARead {
            player.playRecording(recording.id)
            player.play()
        }
        rig.runUntil { status() == PlayerStatus.Playing }

        assertEquals(
            "Play during the read played the station loaded",
            PlayerItem.SavedRecording(recording),
            player.state.value.item,
        )
        assertEquals("Connected again", 1, rig.server.requestsTo("/first.aac"))
    }

    /**
     * Choosing the station being read again plays it, as Play does: after Pause during the read, it
     * is no longer loaded paused.
     */
    @Test
    fun theStationBeingReadChosenAgainPlays() {
        playing(first)

        duringARead {
            player.playStation(second.id)
            player.pause()
            player.playStation(second.id)
        }
        settle()

        assertEquals(second, item())
        assertTrue("Chosen again during the read, it was loaded paused", player.wantsToPlay.value)
        rig.runUntilStatus(PlayerStatus.Playing)
        // Once to load it, and once as the player follows its row for the user's edits.
        assertEquals("Read twice", 2, rig.dataEvents.count { it == "read ${second.id}" })
    }

    /** Exit and the session's Stop drop the read: nothing is loaded once it would have ended. */
    @Test fun exitDuringAReadDropsIt() = assertStopDropsTheRead { player.exit() }

    @Test fun theSessionsStopDuringAReadDropsIt() = assertStopDropsTheRead { player.stop() }

    private fun assertStopDropsTheRead(stop: () -> Unit) {
        playing(first)

        duringARead {
            player.playStation(second.id)
            stop()
        }
        settle()

        assertEquals(
            "The station read was loaded after the stop",
            PlayerState(),
            player.state.value,
        )
        assertEquals(0, rig.server.requestsTo("/second.aac"))
        assertEquals("inUse null", rig.dataEvents.last())
    }

    /** Pause during a read stops what plays at once, and what is read is loaded paused. */
    @Test
    fun pauseDuringAReadWhileAStationPlaysLoadsTheNextPaused() {
        playing(first)
        val chosenAt = states.size

        duringARead(
            choices = {
                player.playStation(second.id)
                player.pause()
            },
            whileRead = {
                assertEquals(
                    "Pause did not stop the station playing",
                    PlayerStatus.Paused,
                    status(),
                )
                assertEquals(first, item())
            },
        )
        settle()

        assertEquals(PlayerState(item = PlayerItem.LiveStation(second)), player.state.value)
        assertEquals("Connected though paused", 0, rig.server.requestsTo("/second.aac"))
        assertEquals(
            listOf(
                first.name to PlayerStatus.Playing,
                first.name to PlayerStatus.Paused,
                second.name to PlayerStatus.Paused,
            ),
            states.drop(chosenAt - 1).map { it.item?.station?.name to it.status }.distinctInARow(),
        )
    }

    @Test
    fun pauseDuringAReadWithNothingLoadedLoadsItPaused() {
        duringARead {
            player.playStation(second.id)
            player.pause()
        }
        settle()

        assertEquals(
            "Pause during the read was lost",
            PlayerState(item = PlayerItem.LiveStation(second)),
            player.state.value,
        )
        assertEquals(0, rig.server.requestsTo("/second.aac"))
        assertEquals("The service started with nothing to play", 0, rig.serviceStarts)
        assertFalse(player.wantsToPlay.value)

        player.play()
        rig.runUntilStatus(PlayerStatus.Playing)
        assertEquals(second, item())
    }

    @Test
    fun pauseDuringAReadWhileARecordingPlaysLoadsTheStationPaused() {
        val recording = saved()
        player.playRecording(recording.id)
        rig.runUntil { status() == PlayerStatus.Playing }

        duringARead(
            choices = {
                player.playStation(second.id)
                player.pause()
            },
            whileRead = {
                assertEquals("Pause did not pause the recording", PlayerStatus.Paused, status())
            },
        )
        settle()

        assertEquals(
            "Pause during the read was lost",
            PlayerState(item = PlayerItem.LiveStation(second)),
            player.state.value,
        )
        assertEquals(0, rig.server.requestsTo("/second.aac"))
    }

    @Test
    fun pauseDuringARecordingsReadLoadsItPaused() {
        val recording = saved()
        playing(first)

        duringARead {
            player.playRecording(recording.id)
            player.pause()
        }
        settle()

        assertEquals(PlayerItem.SavedRecording(recording), player.state.value.item)
        assertEquals("Pause during the read was lost", PlayerStatus.Paused, status())
        assertFalse(rig.exo.playWhenReady)
    }

    /** Record during a read does nothing: what is loaded is about to be replaced. */
    @Test
    fun recordDuringAReadDoesNothing() {
        playing(first)
        rig.recorder.state.value = RecordingState.Available

        duringARead {
            player.playStation(second.id)
            player.startRecording()
        }
        rig.runUntil { item() == second }

        assertFalse(
            "A recording started on the station being replaced",
            rig.recorder.calls.any { it.startsWith("start") },
        )
    }

    private fun playing(station: Station) {
        player.playStation(station.id)
        rig.runUntil { item() == station && status() == PlayerStatus.Playing }
    }

    /**
     * Makes the [choices] while every read they start is held, then lets the main looper and Media3
     * do everything else, and checks [whileRead], before the reads end.
     */
    private fun duringARead(whileRead: () -> Unit = {}, choices: () -> Unit) {
        val reads = CompletableDeferred<Unit>()
        rig.readsHeld = reads
        choices()
        settle()
        whileRead()
        rig.readsHeld = null
        reads.complete(Unit)
    }

    /**
     * Runs what is due on the main looper and until Media3 has handled what the player asked: a
     * wait that ends whatever the player chose.
     */
    private fun settle() {
        rig.passTime(0)
        rig.runUntilMedia3HasHandledItsCommands()
        rig.passTime(0)
    }

    private fun item(): Station? = (player.state.value.item as? PlayerItem.LiveStation)?.station

    private fun status() = player.state.value.status

    /**
     * Every state published from [chosenAt] shows [old] in [status] until the [next] station (null
     * for a recording) is loaded, whose first status is Connecting, and [old] never shows again.
     */
    private fun assertShownAsItWasUntilReplaced(
        chosenAt: Int,
        old: Station,
        status: PlayerStatus,
        next: Station? = second,
    ) {
        val after = states.drop(chosenAt)
        val before = after.takeWhile { it.item?.station == old }
        assertEquals(
            "The station replaced shown in another status before the next was loaded",
            emptyList<PlayerStatus>(),
            before.map { it.status }.filter { it != status },
        )
        val loaded = after.drop(before.size)
        assertTrue("Nothing loaded", loaded.isNotEmpty())
        assertEquals(next, (loaded[0].item as? PlayerItem.LiveStation)?.station)
        assertEquals("The next item's first status", PlayerStatus.Connecting, loaded[0].status)
        assertTrue("The station replaced shown again", loaded.none { it.item?.station == old })
    }

    private fun saved(): Recording {
        val file = File(folder, "9-lc.aac").apply { writeBytes(repeated(fixture("lc.aac"), 4)) }
        val uri = "content://media/external/audio/media/9"
        TestMediaStore.files[uri] = file
        val recording = SampleData.recordingAac.copy(id = 9, sizeBytes = file.length(), uri = uri)
        rig.recordings.put(recording)
        return recording
    }

    private fun <T> List<T>.distinctInARow(): List<T> =
        fold(emptyList()) { kept, next -> if (kept.lastOrNull() == next) kept else kept + next }

    private companion object {
        const val SECOND_ID = "0a1b2c3d-0000-4000-8000-000000000002"
    }
}

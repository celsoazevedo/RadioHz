package com.celsoazevedo.radiohz.wholeapp

import android.content.ContentUris
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.core.content.IntentCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.db.FavouriteEntity
import com.celsoazevedo.radiohz.data.db.StationEntity
import com.celsoazevedo.radiohz.data.model.RecordingLimit
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.recording.mediaStoreColumn
import com.celsoazevedo.radiohz.testing.WholeApp
import com.celsoazevedo.radiohz.testing.assumeInlinePlayer
import com.celsoazevedo.radiohz.testing.catchActivities
import com.celsoazevedo.radiohz.testing.chooseHistoryTab
import com.celsoazevedo.radiohz.testing.closeNowPlaying
import com.celsoazevedo.radiohz.testing.execSql
import com.celsoazevedo.radiohz.testing.fixture
import com.celsoazevedo.radiohz.testing.hasPane
import com.celsoazevedo.radiohz.testing.inPlayer
import com.celsoazevedo.radiohz.testing.liveStream
import com.celsoazevedo.radiohz.testing.openHistory
import com.celsoazevedo.radiohz.testing.openNowPlaying
import com.celsoazevedo.radiohz.testing.openPopularWorldwide
import com.celsoazevedo.radiohz.testing.openSettings
import com.celsoazevedo.radiohz.testing.pressRecord
import com.celsoazevedo.radiohz.testing.showsPage
import com.celsoazevedo.radiohz.testing.stored
import com.celsoazevedo.radiohz.testing.string
import com.celsoazevedo.radiohz.testing.tapInDialog
import com.celsoazevedo.radiohz.testing.tapInList
import com.celsoazevedo.radiohz.testing.tapTab
import com.celsoazevedo.radiohz.testing.tapWhenShown
import com.celsoazevedo.radiohz.testing.timeFormats
import com.celsoazevedo.radiohz.testing.waitForNoNode
import com.celsoazevedo.radiohz.testing.waitForNode
import com.celsoazevedo.radiohz.testing.waitForText
import com.celsoazevedo.radiohz.ui.format.formatClock
import com.celsoazevedo.radiohz.ui.format.formatCount
import com.celsoazevedo.radiohz.ui.format.formatDuration
import com.celsoazevedo.radiohz.ui.format.formatSize
import com.celsoazevedo.radiohz.ui.navigation.Destination
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Recording across the app's features, through its screens (docs/features/recordings.md,
 * docs/features/player.md and docs/playback.md, recording and ending a recording): recording from
 * Now playing, stopping from the notification and from Recordings, the file in Recordings and in
 * the media store, the inline player, sharing and deleting, and the question each place that starts
 * a station asks while something records.
 */
@RunWith(AndroidJUnit4::class)
class RecordingFlowTest {
    @get:Rule(order = 0) val app = WholeApp()

    @get:Rule(order = 1) val compose = app.composeRule()

    /**
     * Record in Now playing, answered Record in its question, starts a recording; the
     * notification's Stop recording stops it at once, without a question, and keeps the file, and
     * the station plays on. Recordings then lists it with its start, its stored length and its
     * size, under the file name the rule gives, in Music/RadioHz in the media store
     * (docs/playback.md, ending a recording, file name, index and where files go). It records for 4
     * seconds of audio, so that the length shown is not zero.
     */
    @Test
    fun recordFromNowPlayingStopFromTheNotificationAndFindTheFile() {
        val station = app.givenStation(1, "Tone FM")
        app.openApp()
        app.play(station)
        compose.openNowPlaying(app, "Tone FM")

        compose.pressRecord(app)
        compose.waitForNode(hasContentDescription(app.string(R.string.stop_recording)))
        app.waitFor("4 seconds recorded") { app.progress().recorded >= 4.seconds }
        app.waitFor("Stop recording in the notification") { stopRecording in actionTitles() }
        press(stopRecording)

        app.waitFor("the file to be kept") {
            app.rows("SELECT in_progress FROM recordings") == listOf(listOf("0"))
        }
        assertEquals(RecordingState.Available, app.player.state.value.recording)
        assertEquals(PlayerStatus.Playing, app.status())
        compose.waitForNode(
            hasContentDescription(app.string(R.string.player_record)) and isEnabled(),
        )
        val recording = savedRecording()
        val name = "${fileTime(recording.startedAt)}_Tone_FM.aac"
        assertEquals(name, recording.fileName)
        assertEquals(name, mediaStore(recording.uri, MediaStore.Audio.Media.DISPLAY_NAME))
        assertEquals(
            "Music/RadioHz/",
            mediaStore(recording.uri, MediaStore.Audio.Media.RELATIVE_PATH),
        )
        assertEquals("0", mediaStore(recording.uri, MediaStore.Audio.Media.IS_PENDING))
        assertEquals(ContentUris.parseId(recording.uri), inMusicRadioHz(name))
        assertEquals(recording.sizeBytes, fileSize(recording.uri))
        // The length is counted from the frames written, each 1,024 samples at the rate in its
        // header, and the file holds whole frames only.
        val frames = adtsFrames(recording.uri)
        assertEquals("Bytes in whole frames", recording.sizeBytes, frames.bytes)
        assertEquals(
            "Length of ${frames.count} frames at ${frames.rate} Hz, in milliseconds",
            frames.count * 1024L * 1_000_000 / frames.rate / 1000,
            recording.duration.inWholeMilliseconds,
        )
        assertTrue(recording.duration >= 4.seconds)

        compose.closeNowPlaying(app)
        compose.openHistory(app, R.string.history_tab_recordings)

        compose.waitForNode(hasText("Tone FM") and hasText(rowLine(recording)))
        val resources = app.application.resources
        compose.waitForText(formatSize(resources, recording.sizeBytes))
        compose.waitForText(
            app.string(
                R.string.files_and_duration,
                formatCount(resources, R.plurals.files, 1),
                formatDuration(resources, recording.duration),
            ),
        )
    }

    /**
     * A station whose AAC changes its format within the connection (docs/playback.md, conversion,
     * and messages): its recording goes on converted, to Opus, from the change, and the frame says
     * so in a long message whose Settings opens Settings › Recording options.
     */
    @Test
    fun aStationThatChangesItsFormatSaysItsRecordingsAreConverted() {
        val station = app.givenStation(1, "Changing FM")
        val changing = fixture("aac-change.aac")
        app.streams.answer("/station-1.aac") {
            liveStream(it, changing, WholeApp.LC_BYTES_PER_SECOND)
        }
        app.openApp()
        app.play(station)
        app.waitFor("Record available") {
            app.player.state.value.recording == RecordingState.Available
        }
        app.onMain { app.player.startRecording() }

        compose.waitForText(app.string(R.string.message_format_changes_converted), millis = 30_000)
        compose
            .onNode(hasText(app.string(R.string.menu_settings)) and hasClickAction())
            .performClick()
        compose.showsPage(Destination.RecordingOptions)
        app.waitFor("the converted file") {
            app.rows("SELECT format, converted_from FROM recordings WHERE in_progress = 1") ==
                listOf(listOf("opus", "aac"))
        }
        app.onMain { app.player.stopRecording() }
    }

    /**
     * Recording limit (docs/playback.md, Recording limit), chosen in its window on Recording
     * options, is stored, shows on its row and is still chosen when the page opens again; a
     * recording then starts and goes on under it, 6 hours being far beyond this test.
     */
    @Test
    fun aRecordingLimitChosenIsKeptAndARecordingStartsUnderIt() {
        val station = app.givenStation(1, "Tone FM")
        app.openApp()
        compose.openSettings(app)
        val options = hasText(app.string(R.string.settings_recording_options)) and hasClickAction()
        val limit = hasText(app.string(R.string.settings_recording_limit)) and hasClickAction()
        val sixHours = app.string(R.string.recording_limit_6_hours)
        compose.onNode(options).performScrollTo().performClick()
        compose.showsPage(Destination.RecordingOptions)
        compose.waitForNode(limit and hasText(app.string(R.string.recording_limit_none)))

        compose.tapWhenShown(limit)
        compose.tapInDialog(sixHours)

        app.waitFor("6 hours stored") {
            runBlocking { app.graph.settings.settings.first() }.recordingLimit ==
                RecordingLimit.SixHours
        }
        compose.waitForNode(limit and hasText(sixHours))
        app.systemBack()
        compose.showsPage(Destination.Settings)
        compose.onNode(options).performScrollTo().performClick()
        compose.showsPage(Destination.RecordingOptions)
        compose.waitForNode(limit and hasText(sixHours))
        compose.tapWhenShown(limit)
        compose
            .onNode(hasText(sixHours) and hasAnyAncestor(isDialog()) and isSelectable())
            .assertIsSelected()
        compose.tapInDialog(app.string(R.string.cancel))
        compose.waitForNoNode(isDialog())
        app.systemBack()
        compose.showsPage(Destination.Settings)
        app.systemBack()
        compose.waitForNoNode(hasTestTag(Destination.Settings.toString()))

        app.play(station)
        compose.openNowPlaying(app, "Tone FM")
        compose.pressRecord(app)
        app.waitFor("2 seconds recorded") { app.progress().recorded >= 2.seconds }

        assertEquals(RecordingState.InProgress, app.player.state.value.recording)
        assertTrue(app.player.messages.value.isEmpty())
    }

    /**
     * The recording in progress has its card in Recordings, with the station and "Recording ·
     * time"; its Stop asks first, and the answer Stop stops the recording and keeps the file, which
     * then shows under Saved, and the station plays on (docs/features/recordings.md, what it shows
     * and actions).
     */
    @Test
    fun stopFromTheRecordingsCard() {
        val station = app.givenStation(1, "Tone FM")
        app.openApp()
        app.play(station)
        compose.openNowPlaying(app, "Tone FM")
        compose.pressRecord(app)
        app.waitFor("audio in the file") { app.progress().recordedBytes > 0 }
        compose.closeNowPlaying(app)

        compose.openHistory(app, R.string.history_tab_recordings)
        // The card counts as the player does, once a second.
        compose.waitUntil(10_000) {
            val time = app.string(R.string.recording_time, clock(app.progress().recorded))
            compose
                .onAllNodes(hasText("Tone FM") and hasText(time))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        compose.tapWhenShown(
            hasContentDescription(app.string(R.string.stop_recording)) and !inPlayer(),
        )
        compose.waitForText(app.string(R.string.end_recording_title))
        assertEquals(RecordingState.InProgress, app.player.state.value.recording)
        compose.tapInDialog(app.string(R.string.stop))

        app.waitFor("the file to be kept") {
            app.rows("SELECT in_progress FROM recordings") == listOf(listOf("0"))
        }
        compose.waitForText(app.string(R.string.recordings_saved))
        compose.waitForNode(hasText("Tone FM") and hasText(rowLine(savedRecording())))
        compose.waitForNoNode(hasContentDescription(app.string(R.string.stop_recording)))
        assertEquals(RecordingState.Available, app.player.state.value.recording)
        assertEquals(PlayerStatus.Playing, app.status())
    }

    /**
     * Recording switched off in Settings (docs/features/settings-and-menu.md, settings; docs/
     * playback.md, ending a recording) stops the recording in progress and keeps its file, which
     * stays in Music/RadioHz; Record goes from Now playing, and the Recordings tab from History,
     * which keeps Listening and Tracks. Switched on again, both come back.
     */
    @Test
    fun recordingSwitchedOffStopsTheRecordingAndHidesRecord() {
        val station = app.givenStation(1, "Tone FM")
        app.openApp()
        app.play(station)
        compose.openNowPlaying(app, "Tone FM")
        compose.pressRecord(app)
        app.waitFor("audio in the file") { app.progress().recordedBytes > 0 }
        compose.closeNowPlaying(app)

        compose.openSettings(app)
        compose.waitForNode(recordingSwitch())
        compose.onNode(recordingSwitch()).performScrollTo().performClick()

        app.waitFor("the file to be kept") {
            app.rows("SELECT in_progress FROM recordings") == listOf(listOf("0"))
        }
        val recording = savedRecording()
        assertEquals("0", mediaStore(recording.uri, MediaStore.Audio.Media.IS_PENDING))
        assertEquals(ContentUris.parseId(recording.uri), inMusicRadioHz(recording.fileName))
        assertEquals(PlayerStatus.Playing, app.status())
        compose.waitForNoNode(hasText(app.string(R.string.settings_keep_recordings)))
        // Each Back leaves Settings: the mini player and the tabs used next work over it too.
        app.systemBack()
        compose.waitForNoNode(hasTestTag(Destination.Settings.toString()))
        compose.openNowPlaying(app, "Tone FM")
        compose.waitForNoNode(hasContentDescription(app.string(R.string.player_record)))
        compose.waitForNoNode(hasContentDescription(app.string(R.string.stop_recording)))
        compose.closeNowPlaying(app)
        compose.openHistory(app, R.string.history_tab_tracks)
        compose.waitForNoNode(
            hasText(app.string(R.string.history_tab_recordings)) and
                SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected),
        )

        compose.openSettings(app)
        compose.waitForNode(recordingSwitch())
        compose.onNode(recordingSwitch()).performScrollTo().performClick()
        app.systemBack()
        compose.waitForNoNode(hasTestTag(Destination.Settings.toString()))
        compose.chooseHistoryTab(app, R.string.history_tab_recordings)
        compose.waitForNode(hasText("Tone FM") and hasText(rowLine(recording)))
    }

    /**
     * A saved recording opens in the inline player under its row; Play plays it from the start in
     * place of the station, the slider moves within it and Back 10 seconds goes no further than the
     * start; Menu › Share sends its media store address with its MIME type and a read grant; Menu ›
     * Delete asks, then removes it from the list and the media store and says so
     * (docs/features/recordings.md, actions; docs/playback.md, playing a recording and sharing). It
     * records 8 seconds, room to move in.
     */
    @Test
    fun playSeekShareAndDeleteASavedRecording() {
        app.givenStation(1, "Tone FM").let { record(it, 8.seconds) }
        app.assumeInlinePlayer()
        val recording = savedRecording()
        val formats = app.timeFormats()
        val label = arrayOf("Tone FM", formats.dayAndTime(recording.startedAt))
        compose.openHistory(app, R.string.history_tab_recordings)

        compose.tapInList(hasText(rowLine(recording)) and hasClickAction())
        val slider = inList(hasContentDescription(app.string(R.string.recording_position)))
        compose.waitForNode(slider)
        compose.tapWhenShown(inList(hasContentDescription(app.string(R.string.play))))

        app.waitFor("the recording playing") {
            loadedRecording() == recording.id && app.status() == PlayerStatus.Playing
        }
        compose.waitForNode(slider and isEnabled())
        compose.waitForNode(inList(hasContentDescription(app.string(R.string.pause))))
        compose.onNode(slider).performSemanticsAction(SemanticsActions.SetProgress) {
            check(it(5f))
        }
        app.waitFor("the position moved to 5 seconds") { position() >= 4_400.milliseconds }
        compose.tapWhenShown(inList(hasContentDescription(app.string(R.string.recording_back_10))))
        app.waitFor("the position back at the start") { position() < 2.seconds }
        assertEquals(recording.id, loadedRecording())

        val shares = app.catchActivities(IntentFilter(Intent.ACTION_CHOOSER))
        compose.tapWhenShown(
            hasContentDescription(app.string(R.string.recordings_more_options, *label)),
        )
        compose.tapWhenShown(
            hasText(app.string(R.string.recordings_menu_share)) and hasClickAction(),
        )
        app.waitFor("the share sheet") { shares.intents.isNotEmpty() }
        shares.stop()
        val send =
            checkNotNull(
                IntentCompat.getParcelableExtra(
                    shares.intents.single(),
                    Intent.EXTRA_INTENT,
                    Intent::class.java,
                ),
            )
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("audio/aac", send.type)
        assertEquals(
            recording.uri,
            IntentCompat.getParcelableExtra(send, Intent.EXTRA_STREAM, Uri::class.java),
        )
        assertEquals(recording.uri, send.clipData?.getItemAt(0)?.uri)
        assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertTrue(send.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION == 0)

        compose.tapWhenShown(
            hasContentDescription(app.string(R.string.recordings_more_options, *label)),
        )
        compose.tapWhenShown(hasText(app.string(R.string.recordings_delete)) and hasClickAction())
        compose.waitForText(app.string(R.string.recordings_delete_title))
        compose.tapInDialog(app.string(R.string.recordings_delete))

        compose.waitForText(app.string(R.string.recordings_delete_message))
        compose.waitForText(app.string(R.string.recordings_empty))
        app.waitFor("the row to go") { app.rows("SELECT id FROM recordings").isEmpty() }
        assertNull(mediaStore(recording.uri, MediaStore.Audio.Media.DISPLAY_NAME))
        assertNull(inMusicRadioHz(recording.fileName))
    }

    /**
     * A saved recording's menu › Details opens its page, with its file's name as the media store
     * gave it and its format, and no sample rate for AAC; the page's Delete asks, then deletes it
     * from the media store and returns to Recordings, which says so (docs/features/recordings.md, a
     * recording's details).
     */
    @Test
    fun aRecordingsDetailsShowItsFileAndItsDeleteReturnsToRecordings() {
        app.givenStation(1, "Tone FM").let { record(it, 2.seconds) }
        val recording = savedRecording()
        val label = arrayOf("Tone FM", app.timeFormats().dayAndTime(recording.startedAt))
        compose.openHistory(app, R.string.history_tab_recordings)

        compose.tapWhenShown(
            hasContentDescription(app.string(R.string.recordings_more_options, *label)),
        )
        compose.tapWhenShown(hasText(app.string(R.string.recordings_details)) and hasClickAction())
        compose.showsPage(Destination.RecordingDetails(recording.id))
        compose.waitForNode(
            hasText(app.string(R.string.recording_details_file_name)) and
                hasText(recording.fileName),
        )
        compose.waitForNode(
            hasText(app.string(R.string.recording_details_format)) and
                hasText(app.string(R.string.format_aac)),
        )
        compose.waitForNoNode(hasText(app.string(R.string.recording_details_sample_rate)))

        compose.tapWhenShown(hasText(app.string(R.string.recordings_delete)) and hasClickAction())
        compose.waitForText(app.string(R.string.recordings_delete_title))
        compose.tapInDialog(app.string(R.string.recordings_delete))

        compose.waitForText(app.string(R.string.recordings_delete_message))
        compose.waitForNoNode(hasTestTag(Destination.RecordingDetails(recording.id).toString()))
        compose.waitForText(app.string(R.string.recordings_empty))
        app.waitFor("the row to go") { app.rows("SELECT id FROM recordings").isEmpty() }
        assertNull(mediaStore(recording.uri, MediaStore.Audio.Media.DISPLAY_NAME))
    }

    /**
     * A row of a station list, here Popular worldwide, asks before it ends the recording
     * (docs/playback.md, ending a recording: playing another station).
     */
    @Test
    fun aStationRowAsksBeforeEndingTheRecording() {
        val other = app.directory.station(app.directory.popularWorldwide(), 1)
        recordTone()
        compose.openPopularWorldwide(app)

        asksFirst(other.id) { compose.tapWhenShown(hasText(other.name) and hasClickAction()) }
    }

    /** A favourite asks before it ends the recording (docs/features/favourites.md, actions). */
    @Test
    fun aFavouriteAsksBeforeEndingTheRecording() {
        val other = app.givenStation(2, "Second FM")
        runBlocking {
            app.database.favouriteDao().insert(FavouriteEntity(other.id, 0, Instant.now(), null))
        }
        recordTone()
        compose.tapTab(app, R.string.tab_favourites)

        asksFirst(other.id) { compose.tapWhenShown(hasText("Second FM") and hasClickAction()) }
    }

    /**
     * A session's play button in History › Listening asks before it ends the recording
     * (docs/features/history.md, Listening).
     */
    @Test
    fun aSessionsPlayButtonAsksBeforeEndingTheRecording() {
        val other = givenPastSession()
        recordTone()
        compose.openHistory(app, R.string.history_tab_listening)

        asksFirst(other.id) {
            compose.tapWhenShown(
                hasContentDescription(app.string(R.string.history_play_station, "Second FM")),
            )
        }
    }

    /**
     * Listen, on a session's songs, asks before it ends the recording (docs/features/history.md,
     * session detail). The songs are on their own page in a compact window and beside the list in
     * an expanded one; Listen is the same in both.
     */
    @Test
    fun aSessionsListenAsksBeforeEndingTheRecording() {
        val other = givenPastSession()
        recordTone()
        compose.openHistory(app, R.string.history_tab_listening)
        compose.tapWhenShown(hasText("Second FM") and hasClickAction())
        val session =
            app.rows("SELECT started_at, ended_at FROM sessions WHERE station_id = '${other.id}'")
                .single()
        compose.waitForText(
            app.timeFormats().dayAndRange(stored(session[0]), stored(session[1])),
        )

        asksFirst(other.id) {
            compose.tapWhenShown(hasText(app.string(R.string.history_listen)) and hasClickAction())
        }
    }

    /**
     * Play on a saved recording in Recordings, or beside the Now playing pane a tap on its row,
     * asks before it ends the recording in progress; once answered, the saved recording plays and
     * both files are kept (docs/features/recordings.md, actions).
     */
    @Test
    fun playingASavedRecordingAsksBeforeEndingTheRecording() {
        val station = app.givenStation(1, "Tone FM")
        record(station, 2.seconds)
        val saved = savedRecording()
        app.onMain { app.player.startRecording() }
        app.waitFor("audio in the second file") { app.progress().recordedBytes > 0 }
        compose.openHistory(app, R.string.history_tab_recordings)
        val row = hasText(rowLine(saved)) and hasClickAction()
        if (!app.hasPane()) compose.tapInList(row)

        asksFirst(stationId = null, recordings = 2) {
            if (app.hasPane()) compose.tapInList(row)
            else compose.tapWhenShown(inList(hasContentDescription(app.string(R.string.play))))
        }
        app.waitFor("the saved recording playing") { loadedRecording() == saved.id }
    }

    private val stopRecording
        get() = app.string(R.string.stop_recording)

    private companion object {
        /** The sample rates an ADTS header names by index (ISO/IEC 14496-3). */
        val ADTS_RATES =
            intArrayOf(
                96000,
                88200,
                64000,
                48000,
                44100,
                32000,
                24000,
                22050,
                16000,
                12000,
                11025,
                8000,
                7350,
            )
    }

    /**
     * Plays "Tone FM" and records it, through the player, which these tests only arrange: the flows
     * they follow come after. Returns once audio reaches the file.
     */
    private fun recordTone() {
        val station = app.givenStation(1, "Tone FM")
        app.openApp()
        app.play(station)
        app.waitFor("Record available") {
            app.player.state.value.recording == RecordingState.Available
        }
        app.onMain { app.player.startRecording() }
        app.waitFor("audio in the file") { app.progress().recordedBytes > 0 }
    }

    /**
     * Arranges a saved recording of [station], [length] long, through the player, with the app open
     * and the station still playing.
     */
    private fun record(station: StationEntity, length: Duration) {
        app.openApp()
        app.play(station)
        app.waitFor("Record available") {
            app.player.state.value.recording == RecordingState.Available
        }
        app.onMain { app.player.startRecording() }
        app.waitFor("$length recorded") { app.progress().recorded >= length }
        app.onMain { app.player.stopRecording() }
        app.waitFor("the file to be kept") {
            app.rows("SELECT id FROM recordings WHERE in_progress = 0").isNotEmpty()
        }
    }

    /**
     * Stores "Second FM" and a session on it that ended 50 minutes ago, so that History lists it
     * below the session in progress.
     */
    private fun givenPastSession(): StationEntity {
        val other = app.givenStation(2, "Second FM")
        val start = System.currentTimeMillis() - 60 * 60_000
        val end = start + 10 * 60_000
        app.execSql(
            "INSERT INTO sessions (station_id, started_at, ended_at, last_heard_at, " +
                "sent_song_info) VALUES ('${other.id}', $start, $end, $end, 0)",
        )
        return other
    }

    /**
     * Checks that [action] asks "Stop the recording?" while "Tone FM" records: Cancel leaves it
     * recording, and Play, asked again, stops it, keeps its file, and plays the station with
     * [stationId] (null for a saved recording). [recordings] files are then kept.
     */
    private fun asksFirst(stationId: String?, recordings: Int = 1, action: () -> Unit) {
        val title = app.string(R.string.end_recording_title)
        val recorded = app.player.state.value.item

        action()
        compose.waitForText(title)
        compose.tapInDialog(app.string(R.string.cancel))
        compose.waitForNoNode(hasText(title))
        assertEquals(RecordingState.InProgress, app.player.state.value.recording)
        assertEquals(recorded, app.player.state.value.item)

        action()
        compose.waitForText(title)
        compose.tapInDialog(app.string(R.string.play))

        if (stationId != null) {
            app.waitFor("the other station loaded") {
                (app.player.state.value.item as? PlayerItem.LiveStation)?.station?.id == stationId
            }
        }
        app.waitFor("the files to be kept") {
            app.rows("SELECT in_progress FROM recordings") == List(recordings) { listOf("0") }
        }
        app.rows("SELECT uri FROM recordings").forEach {
            assertTrue("The file holds audio", (fileSize(checkNotNull(it[0])) ?: 0) > 0)
        }
        app.waitFor("playing") { app.status() == PlayerStatus.Playing }
    }

    /** The one saved recording, as the database stores it. */
    private fun savedRecording(): StoredRecording {
        val row =
            app.rows(
                    "SELECT id, started_at, duration_ms, size_bytes, uri, file_name " +
                        "FROM recordings WHERE in_progress = 0",
                )
                .single()
        return StoredRecording(
            id = row[0]!!.toLong(),
            startedAt = stored(row[1]),
            duration = row[2]!!.toLong().milliseconds,
            sizeBytes = row[3]!!.toLong(),
            uri = Uri.parse(row[4]),
            fileName = row[5]!!,
        )
    }

    private data class StoredRecording(
        val id: Long,
        val startedAt: Instant,
        val duration: Duration,
        val sizeBytes: Long,
        val uri: Uri,
        val fileName: String,
    )

    /** Settings' Recording switch. */
    private fun recordingSwitch() =
        isToggleable() and hasText(app.string(R.string.settings_recording))

    /** "Today, 18:32 · 0:08 · 128kB", as a saved recording's row shows it. */
    private fun rowLine(recording: StoredRecording): String =
        app.string(
            R.string.recordings_when_length_size,
            app.timeFormats().dayAndTime(recording.startedAt),
            clock(recording.duration),
            formatSize(app.application.resources, recording.sizeBytes),
        )

    private fun clock(duration: Duration) =
        formatClock(duration, app.application.resources.configuration.locales[0])

    /** The start of a file name: the local time a recording started, `YYYYMMDD-HHMMSS`. */
    private fun fileTime(startedAt: Instant): String =
        DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
            .format(LocalDateTime.ofInstant(startedAt, ZoneId.systemDefault()))

    /** A node in the Recordings list, not in the mini player or the pane, which have Play too. */
    private fun inList(matcher: SemanticsMatcher) =
        matcher and hasAnyAncestor(hasScrollAction()) and !inPlayer()

    private fun loadedRecording(): Long? =
        (app.player.state.value.item as? PlayerItem.SavedRecording)?.recording?.id

    private fun position(): Duration = app.progress().position

    private fun mediaStore(uri: Uri, column: String): String? =
        mediaStoreColumn(app.application, uri, column)

    /**
     * The media store ID of the audio file named [name] in Music/RadioHz, or null when there is
     * none.
     */
    private fun inMusicRadioHz(name: String): Long? =
        app.application.contentResolver
            .query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Audio.Media._ID),
                "${MediaStore.Audio.Media.RELATIVE_PATH} = ? AND " +
                    "${MediaStore.Audio.Media.DISPLAY_NAME} = ?",
                arrayOf("Music/RadioHz/", name),
                null,
            )
            ?.use { if (it.moveToFirst()) it.getLong(0) else null }

    /**
     * The ADTS frames from the start of the file at [uri], read by their headers: how many, the
     * bytes they take, which pass the end of the file if the last is cut short, and the sample rate
     * of the last.
     */
    private fun adtsFrames(uri: Uri): AdtsFrames {
        val file =
            checkNotNull(app.application.contentResolver.openInputStream(uri)).use {
                it.readBytes()
            }
        var offset = 0
        var count = 0
        var rate = 0
        while (offset + 7 <= file.size) {
            val header = IntArray(7) { file[offset + it].toInt() and 0xFF }
            val length = ((header[3] and 3) shl 11) or (header[4] shl 3) or (header[5] shr 5)
            check(header[0] == 0xFF && header[1] and 0xF6 == 0xF0 && length >= 7) {
                "No frame at byte $offset"
            }
            rate = ADTS_RATES[(header[2] shr 2) and 0xF]
            offset += length
            count++
        }
        return AdtsFrames(count, offset.toLong(), rate)
    }

    private class AdtsFrames(val count: Int, val bytes: Long, val rate: Int)

    private fun fileSize(uri: String): Long? = fileSize(Uri.parse(uri))

    private fun fileSize(uri: Uri): Long? =
        app.application.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize }

    private fun actionTitles(): List<String> =
        app.mediaNotification()?.actions.orEmpty().map { it.title.toString() }

    /**
     * Presses the notification's button [title] by sending its pending intent, as the shade does.
     */
    private fun press(title: String) =
        checkNotNull(app.mediaNotification())
            .actions
            .first { it.title.toString() == title }
            .actionIntent
            .send()
}

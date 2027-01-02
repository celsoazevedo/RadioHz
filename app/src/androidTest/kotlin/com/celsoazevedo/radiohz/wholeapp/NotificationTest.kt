package com.celsoazevedo.radiohz.wholeapp

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Notification
import android.app.NotificationManager
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.db.StationEntity
import com.celsoazevedo.radiohz.data.image.noLogoColour
import com.celsoazevedo.radiohz.data.toModel
import com.celsoazevedo.radiohz.playback.CLOSE
import com.celsoazevedo.radiohz.playback.PlaybackService
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.STOP_RECORDING
import com.celsoazevedo.radiohz.playback.SongState
import com.celsoazevedo.radiohz.testing.WholeApp
import com.celsoazevedo.radiohz.testing.WholeApp.Companion.centreIs
import com.celsoazevedo.radiohz.ui.chooseLanguage
import com.celsoazevedo.radiohz.ui.format.stationDetails
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The playback service's notification on a real Android (docs/playback.md, notification and lock
 * screen): what it shows, and its buttons. A button is pressed by sending its pending intent, as
 * the system's notification shade does. The station is played from the app's own screen, with no
 * controller connected to the session.
 */
@RunWith(AndroidJUnit4::class)
class NotificationTest {
    @get:Rule val app = WholeApp()

    private val close
        get() = app.application.getString(R.string.playback_close)

    private val stopRecording
        get() = app.application.getString(R.string.stop_recording)

    private val play
        get() =
            app.application.getString(
                androidx.media3.session.R.string.media3_controls_play_description,
            )

    private val pause
        get() =
            app.application.getString(
                androidx.media3.session.R.string.media3_controls_pause_description,
            )

    @Test
    fun playingFromTheAppStartsTheForegroundServiceAndItsNotification() {
        val station = app.givenStation(1, "Tone FM")
        app.openApp()

        app.play(station)

        app.waitFor("playing") { app.status() == PlayerStatus.Playing }
        app.waitFor("the notification") { app.mediaNotification() != null }
        assertTrue(app.serviceInForeground())
    }

    /**
     * Playback goes on outside the app's screens: Android stops a background service that is not in
     * the foreground about a minute after its app leaves the screen.
     */
    @Test
    fun playbackGoesOnForTwoMinutesAfterLeavingTheApp() {
        val station = app.givenStation(1)
        app.openApp()
        app.play(station)
        app.waitFor("playing") { app.status() == PlayerStatus.Playing }

        app.shell("input keyevent KEYCODE_HOME")

        app.keepsPlaying("playing in the foreground service", seconds = 130) {
            app.serviceInForeground()
        }
    }

    @Test
    fun theNotificationShowsTheStationTheSongItsButtonsAndTheLogo() {
        val logo = Color.rgb(0x20, 0x80, 0xc0)
        val station =
            app.givenStation(
                1,
                "Tone FM",
                title = { "Artist - Song" },
                logo = logo,
                // The song's artwork, never fetched or shown while Song artwork is off, as by
                // default.
                streamUrl = app.streams.url("/stream-artwork.png"),
            )
        app.streams.answer("/stream-artwork.png", WholeApp.image(Color.RED))
        app.openApp()

        app.play(station)

        app.waitFor("the song in the notification") {
            app.mediaNotification()?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString() ==
                "Artist - Song"
        }
        app.waitFor("the logo in the notification") { largeIcon() != null }
        val notification = checkNotNull(app.mediaNotification())
        assertEquals(
            "Tone FM",
            notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString(),
        )
        assertEquals(listOf(pause, close), actionTitles())
        assertTrue(notification.flags and Notification.FLAG_FOREGROUND_SERVICE != 0)
        assertTrue(app.serviceInForeground())
        assertTrue("The stored logo", centreIs(checkNotNull(largeIcon()), logo))
        assertEquals(0, app.streams.requestsTo("/stream-artwork.png"))
    }

    /**
     * The notification's second line, which Android 10 draws itself and the system's media controls
     * take in place of an empty artist, is never empty: "Connecting", then the station's details as
     * the player shows them under its name, with the format the player read from the stream, then
     * "No song info" for a station that sends none.
     */
    @Test
    fun theNotificationsSecondLineIsNeverEmpty() {
        val station = app.givenStation(1, "Tone FM")
        val noSongInfo = app.application.getString(R.string.no_song_info)
        val texts = mutableListOf<String?>()
        app.openApp()

        // Each text the notification shows, once for each change.
        fun seeText() {
            val notification = app.mediaNotification() ?: return
            val text = notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            if (texts.isEmpty() || texts.last() != text) texts += text
        }

        app.play(station)

        app.waitFor("the station known to send no song information") {
            seeText()
            app.player.state.value.song == SongState.None
        }
        // Ends at "No song info" or at a line that is empty, which the assertion names.
        app.waitFor("the notification's line once the station sends none") {
            seeText()
            texts.isNotEmpty() && texts.last().let { it == noSongInfo || it.isNullOrBlank() }
        }
        val details = details(station)
        val shown = texts.map { text -> text?.let { "\"$it\"" } }
        assertTrue("An empty second line in $shown", texts.none { it.isNullOrBlank() })
        assertTrue("The station's details, $details, not in $shown", details in texts)
        assertTrue(
            "Only \"Connecting\", the details and \"No song info\": $shown",
            texts.all {
                it == app.application.getString(R.string.player_connecting) ||
                    it == details ||
                    it == noSongInfo
            },
        )
    }

    /**
     * The system's media controls (Android 13 and later) read the station and the second line out
     * as "<station> by <second line> is playing from <app>", never "by null" nor an empty second
     * line. They are read from the notification shade, as a screen reader reads them.
     */
    @Test
    @SdkSuppress(minSdkVersion = 33)
    fun theSystemsMediaControlsReadTheStationAndTheSecondLine() {
        val station = app.givenStation(1, "Tone FM")
        val noSongInfo = app.application.getString(R.string.no_song_info)
        val label = app.application.applicationInfo.loadLabel(app.application.packageManager)
        app.openApp()
        app.play(station)
        app.waitFor("playing") { app.status() == PlayerStatus.Playing }
        val details = details(station)

        app.shell("cmd statusbar expand-notifications")
        try {
            var description: String? = null
            app.waitFor("the media controls' description") {
                description = mediaControlsDescription()
                description != null
            }
            // The station sends no song information, so 10 seconds into its sound the line
            // becomes "No song info".
            assertTrue(
                "Read as \"$description\"",
                description == "Tone FM by $details is playing from $label" ||
                    description == "Tone FM by $noSongInfo is playing from $label",
            )
        } finally {
            app.shell("cmd statusbar collapse")
        }
    }

    @Test
    fun aStationWithoutALogoShowsTheRadioIcon() {
        val station = app.givenStation(2, "Tone FM")
        app.openApp()

        app.play(station)

        app.waitFor("the radio icon in the notification") { largeIcon() != null }
        val artwork = checkNotNull(largeIcon())
        assertEquals(noLogoColour(station.id), artwork.getPixel(2, 2))
        assertTrue("The icon's white in the middle", centreIs(artwork, Color.WHITE))
    }

    @Test
    fun stopRecordingDoesNotShowWhileNothingRecords() {
        val station = app.givenStation(1)
        app.openApp()

        app.play(station)

        app.waitFor("Record available") { recording() == RecordingState.Available }
        app.waitFor("the notification") { actionTitles().isNotEmpty() }
        assertFalse(stopRecording in actionTitles())
    }

    /**
     * Stop recording shows while recording; pressing it stops the recording and keeps the file, and
     * playback goes on (docs/playback.md, ending a recording).
     */
    @Test
    fun stopRecordingInTheNotificationStopsTheRecordingAndKeepsTheFile() {
        val station = app.givenStation(1)
        app.openApp()
        app.play(station)
        app.waitFor("Record available") { recording() == RecordingState.Available }

        app.onMain { app.player.startRecording() }
        app.waitFor("Stop recording in the notification") { stopRecording in actionTitles() }
        app.waitFor("audio in the file") { app.progress().recordedBytes > 0 }
        press(stopRecording)

        app.waitFor("the recording to stop") { recording() == RecordingState.Available }
        app.waitFor("Stop recording to go") { stopRecording !in actionTitles() }
        app.waitFor("the file to be kept") {
            app.rows("SELECT in_progress FROM recordings") == listOf(listOf("0"))
        }
        val uri = Uri.parse(app.rows("SELECT uri FROM recordings").single()[0])
        val size = app.application.contentResolver.openFileDescriptor(uri, "r").use { it?.statSize }
        assertTrue("The file holds audio: $size bytes", (size ?: 0) > 0)
        app.keepsPlaying("playing on", seconds = 1)
    }

    /**
     * Pause in the notification while recording, with Continue after a pause off, the default: the
     * recording ends and keeps the file, and Play starts no other (docs/playback.md, ending a
     * recording).
     */
    @Test
    fun pauseInTheNotificationEndsTheRecordingAndKeepsTheFile() {
        val station = app.givenStation(1)
        app.openApp()
        app.play(station)
        app.waitFor("Record available") { recording() == RecordingState.Available }
        app.onMain { app.player.startRecording() }
        app.waitFor("audio in the file") { app.progress().recordedBytes > 0 }
        app.waitFor("Pause in the notification") { pause in actionTitles() }

        press(pause)

        app.waitFor("paused") { app.status() == PlayerStatus.Paused }
        app.waitFor("the recording to stop") { recording() == RecordingState.Available }
        app.waitFor("Stop recording to go") { stopRecording !in actionTitles() }
        app.waitFor("the file to be kept") {
            app.rows("SELECT in_progress FROM recordings") == listOf(listOf("0"))
        }
        val uri = Uri.parse(app.rows("SELECT uri FROM recordings").single()[0])
        val size = app.application.contentResolver.openFileDescriptor(uri, "r").use { it?.statSize }
        assertTrue("The file holds audio: $size bytes", (size ?: 0) > 0)

        press(play)

        app.waitFor("playing") { app.status() == PlayerStatus.Playing }
        assertEquals(RecordingState.Available, recording())
        assertEquals(1, app.rows("SELECT id FROM recordings").size)
    }

    /**
     * Another app, here the shell, starts the service with Close and Stop recording as notification
     * actions of its own making: without the token they do nothing (docs/playback.md, the media
     * session and other apps). Record is available once the stream's format is known, which can be
     * before the sound starts, so the test waits for both.
     */
    @Test
    fun aForgedNotificationActionDoesNothing() {
        val station = app.givenStation(1)
        val screen = app.openApp()
        app.play(station)
        app.waitFor("playing") { app.status() == PlayerStatus.Playing }
        app.waitFor("Record available") { recording() == RecordingState.Available }
        app.onMain { app.player.startRecording() }
        app.waitFor("Stop recording in the notification") { stopRecording in actionTitles() }

        repeat(2) {
            forge(CLOSE.customAction)
            forge(STOP_RECORDING.customAction)
        }

        app.keepsPlaying("playing and recording", seconds = 3) {
            recording() == RecordingState.InProgress
        }
        assertEquals(Lifecycle.State.RESUMED, screen.state)
    }

    /**
     * A language chosen in the app while the service lives changes the notification's buttons, its
     * text and its channel's name at once, and Automatic brings the device's language back
     * (docs/settings.md, Language).
     */
    @Test
    fun theNotificationFollowsTheLanguageChosen() {
        val station = app.givenStation(1)
        val screen = app.openApp()
        app.play(station)
        app.waitFor("\"No song info\"") { notificationSays() == listOf("No song info", "Close") }
        assertEquals("Playback", channelName())

        try {
            screen.onActivity { chooseLanguage(it, Locale.forLanguageTag("sr-Latn")) }

            app.waitFor("the notification in Serbian") {
                notificationSays() == listOf("Nema podataka o pesmi", "Zatvori")
            }
            app.waitFor("Pause in Serbian") { actionTitles().first() == pause }
            app.waitFor("the channel in Serbian") { channelName() == "Reprodukcija" }
        } finally {
            screen.onActivity { chooseLanguage(it, null) }
        }

        app.waitFor("the notification in English") {
            notificationSays() == listOf("No song info", "Close")
        }
        app.waitFor("the channel in English") { channelName() == "Playback" }
    }

    /** The notification's text and its last button's name. */
    private fun notificationSays(): List<String?> =
        listOf(
            app.mediaNotification()?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            actionTitles().lastOrNull(),
        )

    /** The name of the notification's channel, as Android's settings show it. */
    private fun channelName(): String? =
        app.application
            .getSystemService(NotificationManager::class.java)
            .getNotificationChannel(checkNotNull(app.mediaNotification()).channelId)
            .name
            ?.toString()

    @Test
    fun pauseAndPlayFromTheNotification() {
        val station = app.givenStation(1)
        app.openApp()
        app.play(station)
        app.waitFor("Pause in the notification") { pause in actionTitles() }

        press(pause)

        app.waitFor("paused") { app.status() == PlayerStatus.Paused }
        app.waitFor("Play in the notification") { actionTitles() == listOf(play, close) }
        // Media3 keeps the service in the foreground for 10 minutes after a pause
        // (MediaSessionService.DEFAULT_FOREGROUND_SERVICE_TIMEOUT_MS), so that is not checked here.

        press(play)

        app.waitFor("playing") { app.status() == PlayerStatus.Playing }
        app.waitFor("the service in the foreground") { app.serviceInForeground() }
    }

    @Test
    fun closeDoesWhatExitDoes() {
        val station = app.givenStation(1)
        val screen = app.openApp()
        app.play(station)
        app.waitFor("Close in the notification") { close in actionTitles() }

        press(close)

        app.waitFor("nothing loaded") { app.player.state.value.item == null }
        app.waitFor("the notification to go") { app.mediaNotification() == null }
        app.waitFor("the screen to close") { screen.state == Lifecycle.State.DESTROYED }
    }

    /**
     * Swiping the paused notification away sends its delete intent, the session's Stop: playback
     * stops and the station unloads, and the app's screen stays open.
     */
    @Test
    fun swipingAwayThePausedNotificationStopsWithoutClosingTheApp() {
        val station = app.givenStation(1)
        val screen = app.openApp()
        app.play(station)
        app.waitFor("Pause in the notification") { pause in actionTitles() }
        press(pause)
        app.waitFor("Play in the notification") { play in actionTitles() }

        checkNotNull(app.mediaNotification()).deleteIntent.send()

        app.waitFor("nothing loaded") { app.player.state.value.item == null }
        app.waitFor("the notification to go") { app.mediaNotification() == null }
        assertEquals(Lifecycle.State.RESUMED, screen.state)
        assertNull(app.player.state.value.item)
    }

    private fun recording(): RecordingState = app.player.state.value.recording

    /**
     * [station]'s details as the player shows them under its name, with the format the player read
     * from the stream, which it knows once the station plays.
     */
    private fun details(station: StationEntity): String {
        val stream = checkNotNull(app.player.state.value.streamFormat) { "No stream format" }
        return stationDetails(app.application.resources, station.toModel(), stream)
    }

    /**
     * Starts the service from the shell with the notification action [action], as Media3 names it.
     */
    private fun forge(action: String) {
        val service = "${app.application.packageName}/${PlaybackService::class.java.name}"
        app.shell(
            "am startservice -n $service -a androidx.media3.session.CUSTOM_NOTIFICATION_ACTION " +
                "--es androidx.media3.session.EXTRAS_KEY_CUSTOM_NOTIFICATION_ACTION $action",
        )
    }

    private fun actionTitles(): List<String> =
        app.mediaNotification()?.actions.orEmpty().map { it.title.toString() }

    private fun press(title: String) =
        checkNotNull(app.mediaNotification())
            .actions
            .first { it.title.toString() == title }
            .actionIntent
            .send()

    /**
     * The description of the system's media controls, as a screen reader reads it, from any window
     * on screen, or null while none shows.
     */
    private fun mediaControlsDescription(): String? {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        automation.serviceInfo =
            automation.serviceInfo.apply {
                flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            }
        return automation.windows
            .mapNotNull { it.root }
            .firstNotNullOfOrNull { root ->
                descriptions(root).firstOrNull { it.contains(" is playing from ") }
            }
    }

    /** The content descriptions of [node] and every node under it. */
    private fun descriptions(node: AccessibilityNodeInfo): List<String> =
        listOfNotNull(node.contentDescription?.toString()) +
            (0 until node.childCount).flatMap { i ->
                node.getChild(i)?.let(::descriptions).orEmpty()
            }

    private fun largeIcon(): Bitmap? =
        app.mediaNotification()?.getLargeIcon()?.loadDrawable(app.application)?.toBitmap()
}

package com.celsoazevedo.radiohz.playback

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.ConnectivityManager
import android.os.BadParcelableException
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.Parcel
import android.os.Parcelable
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaController
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.RadioHzApplication
import com.celsoazevedo.radiohz.RadioHzGraph
import com.celsoazevedo.radiohz.data.DataGraph
import com.celsoazevedo.radiohz.data.HttpClientFactory
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.discoveryDns
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.networkCapabilities
import com.celsoazevedo.radiohz.data.toEntity
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.testHttpClientFactory
import com.celsoazevedo.radiohz.ui.LANGUAGE_FILE
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.io.File
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowActivityManager
import org.robolectric.shadows.ShadowMediaSession
import org.robolectric.shadows.ShadowService

/**
 * The playback service with the real graph, its data part reaching only a local [server]
 * (docs/playback.md, the media session and other apps, and ending a recording): a notification
 * action forged by another app does nothing, and swiping the app away from recent apps stops the
 * service only when the player does not want to play. The graph's background work is stopped after
 * each test.
 */
@RunWith(AndroidJUnit4::class)
@Config(
    application = PlaybackServiceTest.App::class,
    shadows = [OwnServices::class, ServiceRecord::class, PlatformSession::class],
)
class PlaybackServiceTest {
    /**
     * The app, with a graph over an in-memory database and the test client factory, on a phone that
     * is online.
     */
    open class App : RadioHzApplication() {
        lateinit var database: RadioHzDatabase
            private set

        override fun createGraph(): RadioHzGraph {
            // Robolectric's default network lacks internet capability, so the player would wait for
            // the network instead of connecting. It is given it before the graph is built, so that
            // every part of the graph finds the phone online from the start.
            val connectivity = getSystemService(ConnectivityManager::class.java)
            shadowOf(connectivity)
                .setNetworkCapabilities(
                    connectivity.activeNetwork,
                    networkCapabilities(internet = true),
                )
            database = Room.inMemoryDatabaseBuilder(this, RadioHzDatabase::class.java).build()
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

        /**
         * Android changes the process's configuration to the language [qualifier], and tells the
         * application.
         */
        fun androidChangesTheLanguage(qualifier: String) {
            RuntimeEnvironment.setQualifiers("+$qualifier")
            onConfigurationChanged(resources.configuration)
        }

        /** Before Android 13, the language [tag] is chosen in Settings. */
        fun theLanguageIsChosen(tag: String) {
            File(noBackupFilesDir, LANGUAGE_FILE).writeText(tag)
            followChosenLanguage()
        }
    }

    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val app = ApplicationProvider.getApplicationContext<App>()
    private val player = app.graph.playback.radioPlayer
    private val server = StreamServer()
    private val service: ServiceController<PlaybackService> =
        Robolectric.buildService(PlaybackService::class.java).also {
            OwnServices.service = it.get()
            it.create()
        }

    @After
    fun tearDown() {
        service.destroy()
        OwnServices.service = null
        PlatformSession.playbackStates.clear()
        runBlocking { app.graph.stopBackgroundWork() }
        server.close()
        app.database.close()
    }

    /** Close and Stop recording sent by another app, without the token, do nothing. */
    @Test
    fun aForgedNotificationActionDoesNothing() {
        playStation(stationAt("/missing.aac"))
        val guess = Bundle().apply { putString("com.celsoazevedo.radiohz.TOKEN", "guess") }

        for (extras in listOf(null, Bundle.EMPTY, guess)) {
            repeat(2) { start(notificationAction(CLOSE.customAction, extras)) }
            repeat(2) { start(notificationAction(STOP_RECORDING.customAction, extras)) }
        }

        assertNotNull(player.state.value.item)
        assertFalse(shadowOf(service.get()).isStoppedBySelf)
    }

    /**
     * Any app's controller is given the session's buttons, Close and Stop recording among them, but
     * not the token: the same actions made from what it is given do nothing.
     */
    @Test
    fun anotherAppCannotCloseWithTheButtonsTheSessionShowsIt() {
        playStation(stationAt("/missing.aac"))
        val future =
            MediaController.Builder(app, service.get().sessions.single().token).buildAsync()
        runMainLooperUntil { future.isDone }
        val shown = future.get().mediaButtonPreferences.mapNotNull { it.sessionCommand }
        future.get().release()
        assertTrue(shown.contains(CLOSE))

        shown.forEach { start(notificationAction(it.customAction, it.customExtras)) }

        assertNotNull(player.state.value.item)
        assertFalse(shadowOf(service.get()).isStoppedBySelf)
    }

    /** The notification's own Close, which carries the token, closes the app. */
    @Test
    fun theNotificationsOwnCloseStillWorks() {
        playStation(stationAt("/missing.aac"))
        val close = app.getString(R.string.playback_close)
        runMainLooperUntil {
            shadowOf(service.get()).lastForegroundNotification?.actions.orEmpty().any {
                it.title == close
            }
        }
        val action =
            checkNotNull(shadowOf(service.get()).lastForegroundNotification).actions.single {
                it.title == close
            }

        start(shadowOf(action.actionIntent).savedIntent)

        runMainLooperUntil { player.state.value.item == null }
    }

    /**
     * An alarm that rings with the phone's sound alone, with nothing loaded, ends with Exit too.
     */
    @Test
    fun exitEndsTheAlarm() {
        app.alarms.ringTrial(Alarm(stationId = "gone", hour = 7, minute = 0))
        runMainLooperUntil { app.alarms.ringing.value?.phoneSound == true }

        app.graph.player.exit()

        assertNull(app.alarms.ringing.value)
    }

    /**
     * Any app can send media keys by starting the service. Play with nothing loaded plays nothing;
     * keys for what the session does not offer (next, previous, seeking) do nothing; Pause, Play
     * and Stop work as in any media app.
     */
    @Test
    fun mediaKeysFromAnotherAppDoOnlyWhatTheSessionOffers() {
        start(mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY))
        assertNull(player.state.value.item)

        playStation(stationAt("/missing.aac"))
        listOf(
                KeyEvent.KEYCODE_MEDIA_NEXT,
                KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD,
                KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD,
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
                KeyEvent.KEYCODE_MEDIA_REWIND,
                KeyEvent.KEYCODE_MEDIA_RECORD,
                KeyEvent.KEYCODE_VOLUME_DOWN,
            )
            .forEach { start(mediaKey(it)) }
        assertNotNull(player.state.value.item)
        assertTrue(player.wantsToPlay.value)

        start(mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE))
        assertFalse(player.wantsToPlay.value)
        start(mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY))
        runMainLooperUntil { player.wantsToPlay.value }
        start(mediaKey(KeyEvent.KEYCODE_MEDIA_STOP))
        runMainLooperUntil { player.state.value.item == null }
    }

    /**
     * Start intents another app can make that the service has no use for: none, an unknown action,
     * a media key without a key or with something else in its place, and a notification action
     * without a name or with something else in place of its extras. Each is ignored, and playback
     * goes on. Media3 stops a service that such an intent started before its own start intent
     * arrived, which Android delivers when the service first goes to the foreground; it is
     * delivered here first, as on a phone.
     */
    @Test
    fun startIntentsWithNothingUsableAreIgnored() {
        playStation(stationAt("/missing.aac"))
        val running = service.get()
        runMainLooperUntil { shadowOf(running).lastForegroundNotification != null }
        generateSequence { shadowOf(app).nextStartedService }.toList().forEach(::start)

        running.onStartCommand(null, 0, 1)
        listOf(
                Intent("com.example.UNKNOWN"),
                Intent(Intent.ACTION_MEDIA_BUTTON),
                Intent(Intent.ACTION_MEDIA_BUTTON).putExtra(Intent.EXTRA_KEY_EVENT, "PLAY"),
                Intent(Intent.ACTION_MEDIA_BUTTON).putExtra(Intent.EXTRA_KEY_EVENT, ByteArray(1)),
                Intent(CUSTOM_NOTIFICATION_ACTION),
                Intent(CUSTOM_NOTIFICATION_ACTION).putExtra(EXTRAS_KEY_ACTION, 7),
                notificationAction(CLOSE.customAction, null).putExtra(EXTRAS_KEY_EXTRAS, "token"),
                notificationAction("com.example.OTHER", Bundle.EMPTY),
                notificationAction(CLOSE.customAction, null)
                    .putExtra("padding", ByteArray(512 * 1024)),
            )
            .forEach { start(it.setClass(app, PlaybackService::class.java)) }

        assertNotNull(player.state.value.item)
        assertTrue(player.wantsToPlay.value)
        assertFalse(shadowOf(running).isStoppedBySelf)
    }

    /**
     * Another app can start the service in the foreground with nothing for it to do, and Android
     * ends an app whose service does not then go into the foreground. With nothing loaded, the
     * service goes into the foreground, with a notification that is never shown, and out again at
     * once, and stops.
     */
    @Test
    fun aStartWithNothingToPlayGoesIntoTheForegroundAndStops() {
        start(Intent(app, PlaybackService::class.java))

        val shadow = shadowOf(service.get())
        assertTrue(shadow.isForegroundStopped)
        assertTrue(shadow.notificationShouldRemoved)
        assertTrue(shadow.isStoppedBySelf)
    }

    /**
     * Media3 keeps the service in the foreground for 10 minutes after a pause, so that Play still
     * works from the notification, and then takes it out (docs/playback.md, the player and its
     * service).
     */
    @Test
    fun thePausedServiceStaysInTheForegroundForTenMinutes() {
        pausedInTheForeground()
        val shadow = shadowOf(service.get())
        val looper = shadowOf(Looper.getMainLooper())

        looper.idleFor(Duration.ofMinutes(10).minusSeconds(1))
        assertTrue("Out of the foreground before 10 minutes", shadow.isForegroundAttached())
        looper.idleFor(Duration.ofSeconds(2))
        assertTrue("Still in the foreground after 10 minutes", shadow.isForegroundStopped)
    }

    /**
     * The same start once Media3 has taken the paused service out of the foreground, 10 minutes
     * after the pause: the service answers it, and the station stays loaded.
     */
    @Test
    fun aStartAfterThePausedServiceLeftTheForegroundIsAnswered() {
        pausedInTheForeground()
        val shadow = shadowOf(service.get())
        val media3Notification = shadow.lastForegroundNotificationId
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(11))
        assertTrue("Media3 out of the foreground", shadow.isForegroundStopped)

        start(Intent(app, PlaybackService::class.java))

        assertNotEquals(media3Notification, ANSWER_NOTIFICATION_ID)
        assertEquals(ANSWER_NOTIFICATION_ID, shadow.lastForegroundNotificationId)
        assertTrue(shadow.isForegroundStopped)
        assertFalse(shadow.isStoppedBySelf)
        assertNotNull(player.state.value.item)
    }

    /**
     * Another app can start the service in the foreground again at any moment, and so as the
     * service answers a start, after it has left the foreground and before it stops. Android ends
     * an app whose service stops while a start in the foreground waits for it to go into the
     * foreground. So the service stops only for the last start it has seen: Android refuses the
     * stop, and the service answers the second start when it arrives.
     */
    @Test
    fun aSecondStartWhileTheServiceAnswersTheFirstIsAnsweredToo() {
        val record = Shadow.extract<ServiceRecord>(service.get())
        record.startOnLeavingTheForeground = 2

        start(Intent(app, PlaybackService::class.java), startId = 1)

        assertFalse(
            "Stopped while a start waited for the foreground: Android ends the app",
            record.appEnded,
        )
        assertFalse("Stopped before the second start arrived", record.isStoppedBySelf)

        start(Intent(app, PlaybackService::class.java), startId = 2)

        assertEquals(ANSWER_NOTIFICATION_ID, record.lastForegroundNotificationId)
        assertTrue(record.isStoppedBySelf)
        assertFalse(record.appEnded)
    }

    /**
     * Swiped away after the user's pause as a start is on its way, as Media3 sends one each time it
     * puts the service in the foreground: Android refuses the stop, which the service makes again
     * when the start arrives.
     */
    @Test
    fun swipedAwayWhilePausedAsAStartIsOnItsWayStopsWhenItArrives() {
        pausedInTheForeground()
        val record = Shadow.extract<ServiceRecord>(service.get())
        start(Intent(app, PlaybackService::class.java), startId = 1)
        record.lastStartId = 2

        service.get().onTaskRemoved(null)
        assertFalse("Stopped before the start on its way arrived", record.isStoppedBySelf)
        start(Intent(app, PlaybackService::class.java), startId = 2)

        assertTrue("Still running after being swiped away while paused", record.isStoppedBySelf)
    }

    /**
     * Every notification the service puts in the foreground has the app's mark as its small icon
     * (docs/design-system.md, the app icon), not Media3's own: the media notification, and the one
     * that answers a start with nothing to play.
     */
    @Test
    fun theNotificationsShowTheAppsMark() {
        pausedInTheForeground()
        val media = checkNotNull(mediaNotification())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(11))
        start(Intent(app, PlaybackService::class.java))

        val shown = Shadow.extract<ServiceRecord>(service.get()).shown
        assertEquals(R.drawable.ic_notification, media.smallIcon.resId)
        assertTrue(shown.any { it.first != ANSWER_NOTIFICATION_ID })
        assertTrue(shown.any { it.first == ANSWER_NOTIFICATION_ID })
        shown.forEach { assertEquals(R.drawable.ic_notification, it.second.smallIcon.resId) }
    }

    /**
     * The notification's text is the session's second line, never empty, while no song is known
     * (docs/playback.md, notification and lock screen): Android 10 draws the notification itself,
     * and would show an empty text as an empty line.
     */
    @Test
    @Config(sdk = [Build.VERSION_CODES.Q])
    fun theNotificationsTextIsTheSecondLineOnAndroidTen() = assertTextIsTheSecondLine()

    /**
     * From Android 14 the system's media controls take the notification's text in place of an empty
     * artist (docs/playback.md, notification and lock screen): the two are the same, never empty.
     */
    @Test fun theNotificationsTextIsTheSecondLine() = assertTextIsTheSecondLine()

    /**
     * While a station plays that has sent no song, the media notification's title is the station
     * and its text the session's second line, which is not empty.
     */
    private fun assertTextIsTheSecondLine() {
        val station = stationAt("/missing.aac")
        playStation(station)
        runMainLooperUntil { mediaNotification() != null }
        val extras = checkNotNull(mediaNotification()).extras
        val line = service.get().sessions.single().player.mediaMetadata.artist?.toString()
        assertFalse("An empty second line: \"$line\"", line.isNullOrBlank())
        assertEquals(line, extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
        assertEquals(station.name, extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
    }

    /**
     * The session sends the position again only with a change of the player's state or a seek, not
     * every 3 seconds while something plays, as Media3 does by default (docs/playback.md,
     * notification and lock screen). The service's session is given a player that starts to play
     * and then never changes, as a station does, since the app's own player does not reach playing
     * on Android's clock here: in the next 10 seconds the session sends the platform's media
     * session nothing.
     */
    @Test
    fun theSessionSendsNoPositionWhileNothingChanges() {
        val session = service.get().sessions.single()
        val station = Playable()
        session.player = station
        station.play()
        val looper = shadowOf(Looper.getMainLooper())
        looper.idle()
        assertTrue(session.player.isPlaying)
        val sent = PlatformSession.playbackStates.size

        looper.idleFor(Duration.ofSeconds(10))

        assertEquals(
            "The session sent the position again with nothing changed, as every 3 seconds",
            sent,
            PlatformSession.playbackStates.size,
        )
    }

    /** A player with one item, ready, that only plays when asked to. */
    @OptIn(UnstableApi::class)
    private class Playable : SimpleBasePlayer(Looper.getMainLooper()) {
        private var playWhenReady = false

        override fun getState(): State =
            State.Builder()
                .setAvailableCommands(
                    Player.Commands.Builder().add(Player.COMMAND_PLAY_PAUSE).build(),
                )
                .setPlaylist(listOf(MediaItemData.Builder("station").build()))
                .setPlayWhenReady(playWhenReady, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                .setPlaybackState(Player.STATE_READY)
                .build()

        override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
            this.playWhenReady = playWhenReady
            return Futures.immediateVoidFuture()
        }
    }

    /** Once a song is known, the notification's text is the song. */
    @Test
    fun theNotificationsTextIsTheSong() {
        val live = repeated(fixture("lc.aac"), 20)
        server.answer(
            "/live.aac",
            audio(
                withIcy(live, listOf("Miles Davis - So What")),
                "audio/aac",
                "icy-metaint" to "$ICY_INTERVAL",
            ),
        )
        playStation(stationAt("/live.aac"))

        runMainLooperUntil {
            mediaNotification()?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString() ==
                "Miles Davis - So What"
        }
    }

    /**
     * The language the app is shown in changes while the service lives (docs/settings.md,
     * Language): the names of the notification's buttons, its text and its channel's name follow at
     * once. From Android 13 Android gives the process its new configuration.
     */
    @Test
    fun theNotificationFollowsTheLanguage() = assertTheNotificationFollowsTheLanguage {
        app.androidChangesTheLanguage("de")
    }

    /** Before Android 13 the app applies the language itself, and the service's text follows it. */
    @Test
    @Config(sdk = [Build.VERSION_CODES.Q, Build.VERSION_CODES.S])
    fun theNotificationFollowsTheLanguageBeforeAndroid13() =
        assertTheNotificationFollowsTheLanguage {
            app.theLanguageIsChosen("de")
        }

    private fun assertTheNotificationFollowsTheLanguage(toGerman: () -> Unit) {
        // Nothing is known of the station, so the second line is the app's own text.
        val station = stationAt("/missing.aac").copy(state = "", countryCode = "", codec = "")
        store(station.copy(bitrate = 0))
        pausedInTheForeground(station)
        assertNotificationSays("Live radio", listOf("Play", "Close"), "Playback")

        toGerman()
        shadowOf(Looper.getMainLooper()).idle()

        assertNotificationSays("Live-Radio", listOf("Wiedergabe", "Schließen"), "Wiedergabe")
    }

    /**
     * Two languages can share the names of the app's own buttons and the second line, and differ in
     * Media3's Play and Pause, which it names only as it posts the notification.
     */
    @Test
    fun playFollowsTheLanguageAlone() = assertPlayFollowsTheLanguageAlone {
        app.androidChangesTheLanguage(if (it == "fr") "fr" else "fr-rCA")
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.Q, Build.VERSION_CODES.S])
    fun playFollowsTheLanguageAloneBeforeAndroid13() = assertPlayFollowsTheLanguageAlone {
        app.theLanguageIsChosen(it)
    }

    private fun assertPlayFollowsTheLanguageAlone(choose: (String) -> Unit) {
        choose("fr-CA")
        pausedInTheForeground()
        val before = checkNotNull(mediaNotification())
        val text = before.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        assertNotificationSays(text, listOf("Lire", "Fermer"), "Lecture")

        choose("fr")
        shadowOf(Looper.getMainLooper()).idle()

        assertNotificationSays(text, listOf("Lecture", "Fermer"), "Lecture")
    }

    /** A phone with the notification's channel from before, named in German. */
    class ChannelInGermanApp : App() {
        override fun onCreate() {
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(
                    NotificationChannel(
                        DefaultMediaNotificationProvider.DEFAULT_CHANNEL_ID,
                        "Wiedergabe",
                        NotificationManager.IMPORTANCE_LOW,
                    ),
                )
            super.onCreate()
        }
    }

    /**
     * Android keeps a channel's name, as when the language changed while the app did not run: the
     * service names it again as it starts, before anything plays.
     */
    @Test
    @Config(application = ChannelInGermanApp::class)
    fun aChannelInAnotherLanguageIsNamedAgainAsTheServiceStarts() {
        shadowOf(Looper.getMainLooper()).idle()

        val channel =
            app.getSystemService(NotificationManager::class.java)
                .getNotificationChannel(DefaultMediaNotificationProvider.DEFAULT_CHANNEL_ID)
        assertEquals("Playback", channel.name.toString())
    }

    /** With nothing loaded, the service's start shows nothing and leaves the foreground alone. */
    @Test
    @Config(sdk = [Build.VERSION_CODES.Q, Build.VERSION_CODES.BAKLAVA])
    fun theServicesStartWithNothingLoadedShowsNoNotification() {
        shadowOf(Looper.getMainLooper()).idle()

        assertNull(mediaNotification())
        assertTrue(Shadow.extract<ServiceRecord>(service.get()).shown.isEmpty())
        assertFalse(shadowOf(service.get()).isStoppedBySelf)
    }

    private fun assertNotificationSays(text: String, buttons: List<String>, channel: String) {
        val shown = checkNotNull(mediaNotification())
        assertEquals(text, shown.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
        assertEquals(buttons, shown.actions.map { it.title.toString() })
        val session = service.get().sessions.single()
        assertEquals(
            buttons.drop(1),
            session.mediaButtonPreferences.map { it.displayName.toString() },
        )
        val channels = app.getSystemService(NotificationManager::class.java)
        assertEquals(channel, channels.getNotificationChannel(shown.channelId).name.toString())
    }

    /**
     * Another app can put in a start intent an extra that cannot be read, such as one of a class
     * the app does not have. Reading it throws, which would crash the app: such an intent is
     * ignored, and playback goes on. Android 10 to 12 read every extra at once, later versions only
     * the one asked for.
     */
    @Test
    @Config(sdk = [Build.VERSION_CODES.Q])
    fun anExtraThatCannotBeReadIsIgnoredOnAndroidTen() = assertUnreadableExtrasAreIgnored()

    @Test fun anExtraThatCannotBeReadIsIgnored() = assertUnreadableExtrasAreIgnored()

    private fun assertUnreadableExtrasAreIgnored() {
        playStation(stationAt("/missing.aac"))
        val key = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE)
        val token = Bundle().apply { putParcelable("com.celsoazevedo.radiohz.TOKEN", Unreadable()) }

        listOf(
                Intent(Intent.ACTION_MEDIA_BUTTON) to
                    Bundle().apply {
                        putParcelable(Intent.EXTRA_KEY_EVENT, key)
                        putParcelable("other", Unreadable())
                    },
                Intent(CUSTOM_NOTIFICATION_ACTION) to
                    Bundle().apply {
                        putString(EXTRAS_KEY_ACTION, CLOSE.customAction)
                        putParcelable(EXTRAS_KEY_EXTRAS, Unreadable())
                    },
                Intent(CUSTOM_NOTIFICATION_ACTION) to
                    Bundle().apply {
                        putString(EXTRAS_KEY_ACTION, CLOSE.customAction)
                        putBundle(EXTRAS_KEY_EXTRAS, token)
                    },
            )
            .forEach { (intent, extras) ->
                start(intent.setClass(app, PlaybackService::class.java).withSentExtras(extras))
            }

        assertNotNull(player.state.value.item)
        assertTrue(player.wantsToPlay.value)
    }

    /** A value that another app wrote, and that cannot be read back. */
    class Unreadable : Parcelable {
        override fun describeContents() = 0

        override fun writeToParcel(dest: Parcel, flags: Int) = dest.writeInt(0)

        companion object CREATOR : Parcelable.Creator<Unreadable> {
            override fun createFromParcel(source: Parcel): Unreadable =
                throw BadParcelableException("No such class")

            override fun newArray(size: Int): Array<Unreadable?> = arrayOfNulls(size)
        }
    }

    /** This intent with [extras] as they arrive from another app: written, and read only on use. */
    private fun Intent.withSentExtras(extras: Bundle): Intent {
        val parcel = Parcel.obtain()
        try {
            parcel.writeBundle(extras)
            parcel.setDataPosition(0)
            return replaceExtras(parcel.readBundle(javaClass.classLoader))
        } finally {
            parcel.recycle()
        }
    }

    /** Swiped away while connecting or reconnecting: playback goes on. */
    @Test
    fun swipedAwayWhileConnectingKeepsGoing() {
        playStation(stationAt("/missing.aac"))
        assertTrue(
            player.state.value.status in setOf(PlayerStatus.Connecting, PlayerStatus.Reconnecting),
        )

        service.get().onTaskRemoved(null)

        assertFalse(shadowOf(service.get()).isStoppedBySelf)
        assertNotNull(player.state.value.item)
    }

    /** Swiped away while waiting for the network: playback goes on, waiting. */
    @Test
    fun swipedAwayWhileWaitingForTheNetworkKeepsGoing() {
        val connectivity = app.getSystemService(ConnectivityManager::class.java)
        shadowOf(connectivity).networkCallbacks.forEach { it.onLost(connectivity.activeNetwork!!) }
        playStation(stationAt("/missing.aac"))
        assertEquals(PlayerStatus.WaitingForNetwork, player.state.value.status)

        service.get().onTaskRemoved(null)

        assertFalse(shadowOf(service.get()).isStoppedBySelf)
        assertEquals(PlayerStatus.WaitingForNetwork, player.state.value.status)
    }

    /**
     * Swiped away after the user's pause: the service stops, its notification still the foreground
     * service's, which Android removes with the service (see
     * [swipingAwayThePausedNotificationRemovesItFromTheForeground]).
     */
    @Test
    fun swipedAwayWhilePausedStops() {
        pausedInTheForeground()

        service.get().onTaskRemoved(null)
        shadowOf(Looper.getMainLooper()).idle()

        val shadow = shadowOf(service.get())
        assertTrue(shadow.isStoppedBySelf)
        assertTrue("Out of the foreground while shown", shadow.isForegroundAttached())
    }

    /**
     * The page of an alarm that rang closes, a task of its own, once the alarm has stopped or been
     * snoozed and its station is paused: Android tells the service as when the app is swiped away,
     * but the station stays in the player.
     */
    @Test
    fun theRingingPageClosingLeavesThePausedStation() {
        for (action in listOf(ACTION_SHOW_RINGING, ACTION_KEEP_LISTENING)) {
            pausedInTheForeground()

            service.get().onTaskRemoved(Intent(action))
            shadowOf(Looper.getMainLooper()).idle()

            assertFalse(shadowOf(service.get()).isStoppedBySelf)
            assertEquals(PlayerStatus.Paused, player.state.value.status)
            assertNotNull(player.state.value.item)
        }
    }

    /** Swiped away in the error state: the service stops. */
    @Test
    fun swipedAwayInTheErrorStateStops() {
        playStation(SampleData.harbourJazz.copy(url = "", urlResolved = "").also(::store))
        runMainLooperUntil { player.state.value.status == PlayerStatus.Error }

        service.get().onTaskRemoved(null)

        assertTrue(shadowOf(service.get()).isStoppedBySelf)
    }

    /**
     * Swiping away the paused notification sends its delete intent, the session's Stop: the station
     * unloads, the service stops and the notification goes. Until it goes, it stays the foreground
     * service's. Android ignores an app's cancel of a foreground service's notification, and takes
     * that mark off only some time after the service leaves the foreground, so a notification taken
     * out of the foreground just before it is cancelled can stay behind.
     */
    @Test
    fun swipingAwayThePausedNotificationRemovesItFromTheForeground() {
        val shadow = shadowOf(service.get())
        pausedInTheForeground()

        val dismissal = checkNotNull(mediaNotification()).deleteIntent
        service.get().onStartCommand(shadowOf(dismissal).savedIntent, 0, 1)

        val looper = shadowOf(Looper.getMainLooper())
        while (!looper.isIdle) {
            looper.runOneTask()
            if (mediaNotification() != null) {
                assertTrue("Out of the foreground while shown", shadow.isForegroundAttached())
            }
        }
        assertNull(player.state.value.item)
        assertNull(mediaNotification())
        assertTrue(shadow.isStoppedBySelf)
    }

    /** Swiped away with nothing loaded: the service stops. */
    @Test
    fun swipedAwayWithNothingLoadedStops() {
        assertNull(player.state.value.item)

        service.get().onTaskRemoved(null)

        assertTrue(shadowOf(service.get()).isStoppedBySelf)
    }

    /**
     * The session's activity, which the notification opens, is the launcher's intent, without a
     * package, with flags that bring back the open screen instead of starting another on top of it,
     * however the app's task was started. The tasks themselves are shown on emulators by
     * SessionActivityTest.
     */
    @Test
    fun theSessionActivityBringsBackTheOpenScreen() {
        val session = service.get().sessions.single()

        val intent = shadowOf(checkNotNull(session.sessionActivity)).savedIntent

        val launch = checkNotNull(app.packageManager.getLaunchIntentForPackage(app.packageName))
        assertEquals(Intent.ACTION_MAIN, intent.action)
        assertEquals(setOf(Intent.CATEGORY_LAUNCHER), intent.categories)
        assertEquals(launch.component, intent.component)
        assertNull(intent.`package`)
        val flags =
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
        assertEquals(flags, intent.flags and flags)
    }

    /**
     * Plays a station that never gives sound, with the notification in the foreground, and pauses:
     * Media3 keeps the service in the foreground for a while after a pause.
     */
    private fun pausedInTheForeground(station: Station = stationAt("/missing.aac")) {
        val shadow = shadowOf(service.get())
        playStation(station)
        runMainLooperUntil { mediaNotification() != null && shadow.isForegroundAttached() }
        player.pause()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(shadow.isForegroundAttached())
    }

    /** The media notification Android shows, if any. */
    private fun mediaNotification(): Notification? =
        shadowOf(app.getSystemService(NotificationManager::class.java))
            .allNotifications
            .firstOrNull {
                it.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)
            }

    /** Whether the service is in the foreground with its notification. */
    private fun ShadowService.isForegroundAttached() =
        !isForegroundStopped && isLastForegroundNotificationAttached

    /** A stored station whose stream is [path] on the [server], which never gives sound. */
    private fun stationAt(path: String) =
        SampleData.harbourJazz.copy(urlResolved = server.url(path), url = "").also(::store)

    private fun store(station: Station) = runBlocking {
        app.graph.awaitStartUpWork()
        app.database.stationDao().upsert(listOf(station.toEntity()))
    }

    private fun playStation(station: Station) {
        player.playStation(station.id)
        runMainLooperUntil { player.state.value.item != null }
    }

    /**
     * The start intent of a notification button, as Media3 builds it and as another app can: the
     * command's [action], and the [extras] its button would carry, if any.
     */
    private fun notificationAction(action: String, extras: Bundle?): Intent =
        Intent(CUSTOM_NOTIFICATION_ACTION)
            .setClass(app, PlaybackService::class.java)
            .putExtra(EXTRAS_KEY_ACTION, action)
            .apply { if (extras != null) putExtra(EXTRAS_KEY_EXTRAS, extras) }

    /** A media key pressed, as another app can send it by starting the service. */
    private fun mediaKey(keyCode: Int): Intent =
        Intent(Intent.ACTION_MEDIA_BUTTON)
            .setClass(app, PlaybackService::class.java)
            .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, keyCode))

    /**
     * Starts the service with [intent], as another app can, as Android's start [startId], and lets
     * the session handle it.
     */
    private fun start(intent: Intent, startId: Int = 1) {
        service.get().onStartCommand(intent, 0, startId)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private companion object {
        const val CUSTOM_NOTIFICATION_ACTION = "androidx.media3.session.CUSTOM_NOTIFICATION_ACTION"
        const val EXTRAS_KEY_ACTION =
            "androidx.media3.session.EXTRAS_KEY_CUSTOM_NOTIFICATION_ACTION"
        const val EXTRAS_KEY_EXTRAS =
            "androidx.media3.session.EXTRAS_KEY_CUSTOM_NOTIFICATION_ACTION_EXTRAS"
    }
}

/**
 * Android's activity manager as it answers an app about its own services: the playback [service]
 * while it is set, in the foreground while Robolectric's shadow of it has a foreground notification
 * that was not taken out of the foreground. Robolectric's own lists no services.
 */
@Implements(ActivityManager::class)
class OwnServices : ShadowActivityManager() {
    @Implementation
    override fun getRunningServices(maxNum: Int): List<ActivityManager.RunningServiceInfo> =
        listOfNotNull(service).map {
            val shadow = shadowOf(it)
            ActivityManager.RunningServiceInfo().apply {
                this.service = ComponentName(it, PlaybackService::class.java)
                foreground =
                    !shadow.isForegroundStopped && shadow.lastForegroundNotification != null
            }
        }

    companion object {
        var service: PlaybackService? = null
    }
}

/**
 * The platform's media session, keeping each playback state Media3 sets on it, with its position;
 * Robolectric's own passes them to a stand-in for Android's session service that keeps nothing.
 */
@Implements(MediaSession::class)
class PlatformSession : ShadowMediaSession() {
    @Implementation
    fun setPlaybackState(state: PlaybackState?) {
        playbackStates += state
    }

    companion object {
        val playbackStates = CopyOnWriteArrayList<PlaybackState?>()
    }
}

/**
 * Robolectric's shadow of a service, with more of Android's record of it: each notification the
 * service put in the foreground, with its ID, which Robolectric's own forgets once it leaves the
 * foreground; and the starts Android has received. As in Android's `ActiveServices`
 * (`stopServiceTokenLocked` and `bringDownServiceLocked`), a stop that names a start is refused
 * once a later one has arrived, and a service stopped while a start in the foreground waits for it
 * to go into the foreground ends the app.
 */
@Implements(Service::class)
class ServiceRecord : ShadowService() {
    val shown = mutableListOf<Pair<Int, Notification>>()

    /**
     * A start in the foreground, by its ID, that Android receives as the service next leaves the
     * foreground, as another app can send one at any moment.
     */
    var startOnLeavingTheForeground: Int? = null

    /** Whether Android ended the app for a start in the foreground the service did not answer. */
    var appEnded = false
        private set

    /** The ID of the last start Android has received, which the service may not have seen yet. */
    var lastStartId = 0

    private var waitingForTheForeground = false

    @Implementation(minSdk = Build.VERSION_CODES.Q)
    override fun startForeground(id: Int, notification: Notification, foregroundServiceType: Int) {
        shown += id to notification
        waitingForTheForeground = false
        super.startForeground(id, notification, foregroundServiceType)
    }

    @Implementation
    override fun stopForeground(removeNotification: Boolean) {
        super.stopForeground(removeNotification)
        startOnLeavingTheForeground?.let {
            lastStartId = it
            waitingForTheForeground = true
        }
        startOnLeavingTheForeground = null
    }

    @Implementation override fun stopSelf() = stopSelf(-1)

    @Implementation
    override fun stopSelf(id: Int) {
        stopSelfResult(id)
    }

    @Implementation
    override fun stopSelfResult(id: Int): Boolean {
        if (id >= 0 && id < lastStartId) return false
        super.stopSelfResult(id)
        if (waitingForTheForeground) appEnded = true
        return true
    }
}

package com.celsoazevedo.radiohz.wholeapp

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.media.session.MediaSession
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.Process
import androidx.media3.common.MediaItem
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.testing.WholeApp
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit.SECONDS
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Ignore
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The media session's rules for controllers on a real Android (docs/playback.md, the media session
 * and other apps): a controller in the app's own process, media buttons from the system, and
 * another app's controller, running under another user ID ([ForeignController]).
 *
 * What these cannot show: a controller that Media3 trusts for holding Android's media control
 * permission or being a notification listener, as the system's media controls and Bluetooth are,
 * since no test app can hold that permission; the shell's media buttons come through the system.
 */
@RunWith(AndroidJUnit4::class)
class ControllerTest {
    @get:Rule val app = WholeApp()

    private val thread = HandlerThread("replies").apply { start() }
    private var connection: ServiceConnection? = null

    @After
    fun unbind() {
        connection?.let(app.application::unbindService)
        thread.quitSafely()
    }

    @Test
    fun theAppsOwnControllerPlaysAndPauses() {
        val station = app.givenStation(1, "Tone FM")
        app.openApp()
        val controller = app.connectController()
        app.play(station)
        app.waitFor("playing") { app.status() == PlayerStatus.Playing }
        assertEquals("Tone FM", app.onMain { controller.mediaMetadata.title.toString() })

        app.onMain { controller.pause() }
        app.waitFor("paused") { app.status() == PlayerStatus.Paused }

        app.onMain { controller.play() }
        app.waitFor("playing") { app.status() == PlayerStatus.Playing }
    }

    /** A request to play is accepted only for a station ID in the database. */
    @Test
    fun aControllerPlaysOnlyAStoredStationById() {
        val station = app.givenStation(1, "Tone FM")
        app.openApp()
        val controller = app.connectController()

        app.onMain {
            controller.setMediaItem(MediaItem.fromUri(station.url))
            controller.play()
        }
        app.holdsFor("nothing loaded after an address", seconds = 2) {
            app.player.state.value.item == null
        }
        app.onMain {
            controller.setMediaItem(
                MediaItem.Builder().setMediaId("00000000-0000-4000-8000-000000000099").build(),
            )
            controller.play()
        }
        app.holdsFor("nothing loaded after an unknown station", seconds = 2) {
            app.player.state.value.item == null
        }

        app.onMain {
            controller.setMediaItem(MediaItem.Builder().setMediaId(station.id).build())
            controller.play()
        }
        app.waitFor("playing") { app.status() == PlayerStatus.Playing }
        assertEquals(0, app.streams.requests.count { it.url.encodedPath != "/station-1.aac" })
    }

    /**
     * Media keys pressed on a keyboard or headset reach the session through Android: here injected
     * as hardware key events by the shell, another user.
     */
    @Test
    fun mediaKeysPlayAndPause() {
        val station = app.givenStation(1)
        app.openApp()
        app.play(station)
        app.waitFor("playing") { app.status() == PlayerStatus.Playing }
        app.shell("input keyevent KEYCODE_MEDIA_PAUSE")
        app.waitFor("paused") { app.status() == PlayerStatus.Paused }

        app.shell("input keyevent KEYCODE_MEDIA_PLAY")
        app.waitFor("playing") { app.status() == PlayerStatus.Playing }
    }

    @Ignore(
        "The record of a Media3 1.11.1 bug, not fixed in the app: on Android 10 a media key that " +
            "arrives with no package name crashes the app (MediaSessionLegacyStub." +
            "onMediaButtonEvent: packageName should be nonempty). Only the shell's media " +
            "dispatch sends such a key; real hardware keys work (mediaKeysPlayAndPause). Passes " +
            "on Android 16.",
    )
    @Test
    fun aMediaKeyWithNoPackageNameDoesNotCrashTheApp() {
        val station = app.givenStation(1)
        app.openApp()
        app.play(station)
        app.waitFor("playing") { app.status() == PlayerStatus.Playing }
        val command = if (Build.VERSION.SDK_INT >= 30) "cmd media_session" else "media"

        app.shell("$command dispatch pause")

        app.waitFor("paused") { app.status() == PlayerStatus.Paused }
    }

    /**
     * Another app reads what plays, and nothing it sends changes it: Pause, Stop, Play, playing a
     * stored station by its ID, and the notification's Close.
     */
    @Test
    fun anotherAppGetsReadOnlyAccess() {
        val station = app.givenStation(1, "Tone FM")
        val other = app.givenStation(2, "Other FM")
        app.openApp()
        app.play(station)
        app.waitFor("playing") { app.status() == PlayerStatus.Playing }
        app.waitFor("the notification") { app.mediaNotification() != null }
        val token = sessionToken()

        for (command in listOf("pause", "stop", "close")) {
            val reply = foreign(token, command)
            assertNotEquals(Process.myUid(), reply.getInt(ForeignController.UID))
            assertEquals("Tone FM", reply.getString(ForeignController.TITLE))
            app.holdsFor("still playing after $command", seconds = 2) {
                app.status() == PlayerStatus.Playing
            }
        }

        app.onMain { app.player.pause() }
        app.waitFor("paused") { app.status() == PlayerStatus.Paused }
        foreign(token, "play")
        app.holdsFor("still paused after play", seconds = 2) {
            app.status() == PlayerStatus.Paused
        }
        foreign(token, "playStation", other.id)
        app.holdsFor("the same station after playStation", seconds = 2) {
            app.player.state.value.item.toString().contains(station.id)
        }
        assertEquals(0, app.streams.requestsTo("/station-2.aac"))
    }

    /** The platform session token, as the notification gives it to the system and listeners. */
    private fun sessionToken(): MediaSession.Token {
        val extras = checkNotNull(app.mediaNotification()).extras
        @Suppress("DEPRECATION") // The typed overload needs API 33.
        return checkNotNull(extras.getParcelable(Notification.EXTRA_MEDIA_SESSION))
    }

    /** Has [ForeignController] send [command] with the session's [token]; returns its reply. */
    private fun foreign(
        token: MediaSession.Token,
        command: String,
        station: String? = null,
    ): Bundle {
        val service = bind()
        val replies = LinkedBlockingQueue<Bundle>()
        val message = Message.obtain()
        message.data =
            Bundle().apply {
                putParcelable(ForeignController.TOKEN, token)
                putString(ForeignController.COMMAND, command)
                putString(ForeignController.STATION, station)
            }
        message.replyTo =
            Messenger(
                object : Handler(thread.looper) {
                    override fun handleMessage(reply: Message) {
                        replies += Bundle(reply.data)
                    }
                },
            )
        service.send(message)
        return checkNotNull(replies.poll(10, SECONDS)) { "No reply from the other app" }
    }

    private var bound: Messenger? = null

    private fun bind(): Messenger {
        bound?.let {
            return it
        }
        val ready = LinkedBlockingQueue<Messenger>()
        val serviceConnection =
            object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                    ready += Messenger(binder)
                }

                override fun onServiceDisconnected(name: ComponentName) {}
            }
        val intent =
            Intent()
                .setClassName(
                    app.instrumentation.context.packageName,
                    ForeignController::class.java.name,
                )
        assertTrue(
            app.application.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE),
        )
        connection = serviceConnection
        return checkNotNull(ready.poll(10, SECONDS)) { "The other app did not start" }
            .also {
                bound = it
            }
    }
}

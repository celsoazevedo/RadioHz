package com.celsoazevedo.radiohz.wholeapp

import android.app.Notification
import android.content.ContextWrapper
import android.media.session.MediaController
import android.media.session.MediaSession
import android.os.Build
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.playback.CLOSE
import com.celsoazevedo.radiohz.playback.PlaybackService
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.STOP_RECORDING
import com.celsoazevedo.radiohz.testing.WholeApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What other apps can do to the playback service on a real Android (docs/playback.md, the media
 * session and other apps): give a controller the system's package name, which Android 10 passes on
 * without checking it and Android 16 refuses, and start the exported service in the foreground with
 * nothing for it to do.
 */
@RunWith(AndroidJUnit4::class)
class OtherAppsTest {
    @get:Rule val app = WholeApp()

    /**
     * Below Android 13 the system's notification sends Close and Stop recording through its own
     * buttons, never through the session, so a controller that names itself the system's user
     * interface is refused them. Android hands the session whatever package name a controller
     * gives: here a controller in the app's own process gives `com.android.systemui`.
     */
    @Test
    fun belowAndroid13AControllerGivingTheSystemsNameCannotCloseOrStopRecording() {
        assumeTrue(Build.VERSION.SDK_INT < 33)
        val screen = recordingWithTheAppOpen()
        val controller = controllerNamed(SYSTEM_UI)

        repeat(2) {
            app.onMain {
                controller.transportControls.sendCustomAction(CLOSE.customAction, null)
                controller.transportControls.sendCustomAction(STOP_RECORDING.customAction, null)
            }
        }

        app.holdsFor("the station loaded and recording", seconds = 3) {
            app.player.state.value.item != null && recording() == RecordingState.InProgress
        }
        assertEquals(Lifecycle.State.RESUMED, screen.state)
    }

    /**
     * From Android 13 the system's media controls send Close and Stop recording to the session in
     * the notification's name, and the session carries them out. Android checks the package name a
     * controller gives on an up-to-date Android 16, so no other app can send them so.
     */
    @Test
    fun fromAndroid13AndroidRefusesAControllerGivingTheSystemsName() {
        assumeTrue(Build.VERSION.SDK_INT >= 33)
        val screen = recordingWithTheAppOpen()
        val controller = controllerNamed(SYSTEM_UI)

        for (command in listOf(CLOSE, STOP_RECORDING)) {
            assertThrows(IllegalArgumentException::class.java) {
                app.onMain {
                    controller.transportControls.sendCustomAction(command.customAction, null)
                }
            }
        }

        app.holdsFor("the station loaded and recording", seconds = 3) {
            app.player.state.value.item != null && recording() == RecordingState.InProgress
        }
        assertEquals(Lifecycle.State.RESUMED, screen.state)
    }

    /**
     * Another app, here the shell, starts the service in the foreground while nothing is loaded.
     * Android ends an app whose service does not then go into the foreground within seconds; the
     * service goes into the foreground and stops at once, and the app lives on.
     */
    @Test
    fun aForegroundStartWithNothingToPlayStopsTheServiceAndTheAppLivesOn() {
        startInTheForeground()

        app.waitFor("the service to stop") { !app.serviceRunning() }
        app.holdsFor("the service stopped", seconds = FOREGROUND_TIME_OUT_SECONDS) {
            !app.serviceRunning() && app.player.state.value.item == null
        }
    }

    /** The same start while the station plays changes nothing. */
    @Test
    fun aForegroundStartWhilePlayingChangesNothing() {
        val station = app.givenStation(1)
        app.openApp()
        app.play(station)
        app.waitFor("playing in the foreground") {
            app.status() == PlayerStatus.Playing && app.serviceInForeground()
        }

        startInTheForeground()

        app.holdsFor("playing in the foreground", seconds = FOREGROUND_TIME_OUT_SECONDS) {
            app.status() == PlayerStatus.Playing && app.serviceInForeground()
        }
    }

    /**
     * The same start once Media3 has taken the paused service out of the foreground, which it does
     * 10 minutes after a pause, here shortened to seconds: the service answers it, and the app
     * lives on with the station loaded.
     */
    @Test
    fun aForegroundStartAfterThePausedServiceLeftTheForegroundIsAnswered() {
        app.graph.playback.foregroundTimeoutMs = 2_000
        val station = app.givenStation(1)
        app.openApp()
        app.play(station)
        app.waitFor("playing in the foreground") {
            app.status() == PlayerStatus.Playing && app.serviceInForeground()
        }
        app.onMain { app.player.pause() }
        app.waitFor("the paused service out of the foreground") {
            app.serviceRunning() && !app.serviceInForeground()
        }

        startInTheForeground()

        app.holdsFor("the station loaded and paused", seconds = FOREGROUND_TIME_OUT_SECONDS) {
            app.player.state.value.item != null && app.status() == PlayerStatus.Paused
        }
    }

    /** Plays and records a station from the app's open screen; returns the screen. */
    private fun recordingWithTheAppOpen() =
        app.openApp().also {
            app.play(app.givenStation(1))
            app.waitFor("Record available") { recording() == RecordingState.Available }
            app.onMain { app.player.startRecording() }
            app.waitFor("recording") { recording() == RecordingState.InProgress }
            app.waitFor("the notification") { app.mediaNotification() != null }
        }

    /**
     * Android's own controller for the session, made with a context that gives [packageName] as its
     * package name, as any app can make one.
     */
    private fun controllerNamed(packageName: String): MediaController {
        val extras = checkNotNull(app.mediaNotification()).extras
        @Suppress("DEPRECATION") // The typed overload needs API 33.
        val token: MediaSession.Token =
            checkNotNull(extras.getParcelable(Notification.EXTRA_MEDIA_SESSION))
        val named =
            object : ContextWrapper(app.application) {
                override fun getPackageName(): String = packageName
            }
        return app.onMain { MediaController(named, token) }
    }

    private fun startInTheForeground() {
        val service = "${app.application.packageName}/${PlaybackService::class.java.name}"
        app.shell("am start-foreground-service -n $service")
    }

    private fun recording(): RecordingState = app.player.state.value.recording

    private companion object {
        const val SYSTEM_UI = "com.android.systemui"

        /**
         * Longer than Android gives a service to go into the foreground: 10 seconds on Android 10,
         * about 30 on Android 16.
         */
        const val FOREGROUND_TIME_OUT_SECONDS = 40
    }
}

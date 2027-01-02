package com.celsoazevedo.radiohz.playback

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import android.os.PowerManager
import android.os.UserManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.ui.LANGUAGE_FILE
import java.io.File
import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock

/**
 * The ringing alarm's notification as its service shows it, again and again (docs/playback.md, the
 * alarm's notifications): on Android 10 one that follows the first at once must not drop over the
 * ringing page, nor one take away the one that dropped down, in use or over another app's page.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = PlaybackServiceTest.App::class, sdk = [29])
class AlarmServiceTest {
    private val app = ApplicationProvider.getApplicationContext<PlaybackServiceTest.App>()
    private val service = Robolectric.buildService(AlarmService::class.java).create()

    @After
    fun tearDown() {
        app.alarms.stop()
        service.destroy()
        runBlocking { app.graph.stopBackgroundWork() }
        app.database.close()
    }

    @Test
    fun thoseJustAfterTheFirstAreSilentWithTheScreenOff() {
        screenOn(false)
        assertEquals(listOf(true, false, false, true), alerts())
        // Another alarm the same service rings: its notification is a new one.
        app.alarms.stop()
        screenOn(false)
        assertEquals(listOf(true, false, false, true), alerts())
    }

    @Test
    fun thoseJustAfterTheFirstAreSilentOnTheLockScreen() {
        screenOn(true)
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        assertEquals(listOf(true, false, false, true), alerts())
    }

    @Test
    fun allMayAlertWhileThePhoneIsInUse() {
        screenOn(true)
        assertEquals(listOf(true, true, true, true), alerts())
    }

    @Test
    @Config(sdk = [36])
    fun allMayAlertOnLaterAndroids() {
        screenOn(false)
        assertEquals(listOf(true, true, true, true), alerts())
    }

    /** The language changes as the alarm rings: its notification and channel follow at once. */
    @Test
    @Config(sdk = [36])
    fun theAlarmsNotificationFollowsTheLanguage() {
        screenOn(true)
        app.alarms.ringTrial(Alarm(stationId = "gone", hour = 7, minute = 0))
        service.get().onStartCommand(null, 0, 1)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Test alarm" to "Alarms", titleAndChannel())

        app.androidChangesTheLanguage("de")
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Testwecker" to "Wecker", titleAndChannel())
    }

    /** A phone restarted and not yet unlocked, with German chosen in Settings before Android 13. */
    class LockedApp : PlaybackServiceTest.App() {
        override fun attachBaseContext(base: Context) {
            shadowOf(base.getSystemService(UserManager::class.java)).setUserUnlocked(false)
            File(base.noBackupFilesDir, LANGUAGE_FILE).writeText("de")
            super.attachBaseContext(base)
        }
    }

    /**
     * Before the first unlock the choice cannot be read, so an alarm that rings then does so in the
     * device's language; ringing through the unlock, it takes the one chosen.
     */
    @Test
    @Config(application = LockedApp::class, sdk = [29, 31])
    fun anAlarmThatRingsThroughTheFirstUnlockTakesTheLanguageChosen() {
        screenOn(true)
        app.alarms.ringTrial(Alarm(stationId = "gone", hour = 7, minute = 0))
        service.get().onStartCommand(null, 0, 1)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Test alarm" to "Alarms", titleAndChannel())

        shadowOf(app.getSystemService(UserManager::class.java)).setUserUnlocked(true)
        app.buildGraphIfUnlocked()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("Testwecker" to "Wecker", titleAndChannel())
    }

    private fun titleAndChannel(): Pair<String, String> {
        val shown = shadowOf(service.get()).lastForegroundNotification
        val channels = app.getSystemService(NotificationManager::class.java)
        return shown.extras.getCharSequence(Notification.EXTRA_TITLE).toString() to
            channels.getNotificationChannel(ALARM_CHANNEL_ID).name.toString()
    }

    /**
     * Rings, and says of four notifications whether Android may alert with each: the first, one at
     * once, and those just before and at the end of the silence. Nothing the alarm itself posts to
     * the main thread runs meanwhile, so it shows none between them.
     */
    private fun alerts(): List<Boolean> {
        app.alarms.ringTrial(Alarm(stationId = "gone", hour = 7, minute = 0))
        service.get().onStartCommand(null, 0, 1)
        // The page has the screen on after the first.
        return listOf(mayAlert()) +
            listOf(0, SILENT_FOR_MS - 1, 1).map { later ->
                screenOn(true)
                ShadowSystemClock.advanceBy(Duration.ofMillis(later))
                service.get().show()
                mayAlert()
            }
    }

    private fun mayAlert(): Boolean {
        val shown = shadowOf(service.get()).lastForegroundNotification
        return shown.group == null || shown.groupAlertBehavior == Notification.GROUP_ALERT_ALL
    }

    private fun screenOn(on: Boolean) =
        shadowOf(app.getSystemService(PowerManager::class.java)).turnScreenOn(on)
}

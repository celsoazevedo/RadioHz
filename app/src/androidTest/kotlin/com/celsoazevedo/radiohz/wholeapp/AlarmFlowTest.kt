package com.celsoazevedo.radiohz.wholeapp

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.os.Build
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.db.StationEntity
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.playback.ACTION_SHOW_RINGING
import com.celsoazevedo.radiohz.playback.ALARM_NOTIFICATION_ID
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.showIntent
import com.celsoazevedo.radiohz.testing.WholeApp
import com.celsoazevedo.radiohz.testing.hasPane
import com.celsoazevedo.radiohz.testing.resumedActivity
import com.celsoazevedo.radiohz.testing.showsPage
import com.celsoazevedo.radiohz.testing.string
import com.celsoazevedo.radiohz.testing.tapWhenShown
import com.celsoazevedo.radiohz.testing.waitForNode
import com.celsoazevedo.radiohz.ui.alarms.RingingActivity
import com.celsoazevedo.radiohz.ui.chooseLanguage
import com.celsoazevedo.radiohz.ui.navigation.Destination
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Alarms on a real Android (docs/features/alarms.md; docs/playback.md, alarms): the first one made
 * through the screens, and one that Android rings at its time with the screen off, on its page over
 * the lock screen and from its notification. Each ring waits for the next full minute, the soonest
 * an alarm can be set for.
 */
@RunWith(AndroidJUnit4::class)
class AlarmFlowTest {
    @get:Rule(order = 0) val app = WholeApp()

    @get:Rule(order = 1) val compose = app.composeRule()

    private val alarms
        get() = app.graph.alarms

    private val ringing
        get() = app.graph.alarmControls.ringing.value

    /** Allows what the app asks the user for. */
    @Before
    fun allowAlarms() {
        val name = app.application.packageName
        val sdk = Build.VERSION.SDK_INT
        if (sdk >= 31) app.shell("appops set $name SCHEDULE_EXACT_ALARM allow")
        if (sdk >= 33) app.shell("pm grant $name android.permission.POST_NOTIFICATIONS")
        if (sdk >= 34) app.shell("appops set $name USE_FULL_SCREEN_INTENT allow")
    }

    @After
    fun wake() {
        app.onMain { app.graph.alarmControls.stop() }
        app.shell("input keyevent KEYCODE_WAKEUP")
        app.shell("wm dismiss-keyguard")
    }

    /**
     * The menu's Alarms, Add alarm, its time and a favourite: the alarm is set, and the tab comes.
     * Its card is open: a day chosen there is stored, and Delete takes Android's alarm with it
     * until Undo. Selected from its card's menu, it is turned off.
     */
    @Test
    fun theFirstAlarmMadeInTheAppIsSetAndBringsTheTab() {
        val station = app.givenStation(1, "Tone FM")
        runBlocking { app.graph.favourites.add(station.id) }
        app.openApp()
        compose.showsPage(Destination.Favourites)

        compose.tapWhenShown(hasContentDescription(app.string(R.string.more_options)))
        compose.tapWhenShown(button(R.string.alarms_title))
        compose.showsPage(Destination.Alarms)
        compose.tapWhenShown(button(R.string.alarms_add))
        compose.tapWhenShown(button(R.string.alarms_save))
        compose.tapWhenShown(hasText("Tone FM") and hasClickAction())

        compose.showsPage(Destination.Alarms)
        val saved = runBlocking { alarms.alarms.first() }.single()
        assertEquals(station.id, saved.station.id)
        assertTrue(saved.alarm.on)
        app.waitFor("Android's alarm for it") { nextAlarm() != null }
        compose.waitForNode(
            hasText(app.string(R.string.alarms_title)) and
                SemanticsMatcher.expectValue(SemanticsProperties.Selected, true),
        )

        val monday = DayOfWeek.MONDAY.getDisplayName(TextStyle.FULL, Locale.getDefault())
        compose.tapWhenShown(hasContentDescription(monday) and hasClickAction())
        app.waitFor("the day") { alarm(saved.alarm.id).days == setOf(DayOfWeek.MONDAY) }
        compose.tapWhenShown(button(R.string.delete))
        app.waitFor("no alarm of Android's") { nextAlarm() == null }
        compose.tapWhenShown(button(R.string.undo))
        app.waitFor("Android's alarm again") { nextAlarm() != null }
        assertEquals(setOf(DayOfWeek.MONDAY), alarm(saved.alarm.id).days)

        val card = hasText("Tone FM", substring = true) and hasClickAction()
        compose.waitForNode(card)
        compose.onNode(card).performTouchInput { longClick() }
        compose.tapWhenShown(button(R.string.select))
        compose.waitForNode(hasContentDescription(app.string(R.string.selection_close)))
        compose.tapWhenShown(hasContentDescription(app.string(R.string.more_options)))
        compose.tapWhenShown(button(R.string.alarms_turn_off))
        app.waitFor("no alarm of Android's while it is off") { nextAlarm() == null }
        assertFalse(alarm(saved.alarm.id).on)
    }

    /**
     * With the screen off the alarm plays its station and shows its page. Snooze there ends the
     * sound and sets Android's alarm again for the end of the snooze.
     */
    @Test
    fun anAlarmPlaysItsStationWithTheScreenOffAndSnoozes() {
        val id = ringsSoon(app.givenStation(1, "Tone FM"))

        waitForPlaying()
        compose.waitForNode(button(R.string.alarms_snooze), millis = 20_000)
        compose.waitForNode(hasText("Tone FM", substring = true))
        assertEquals(
            listOf(R.string.alarms_snooze, R.string.stop, R.string.alarms_keep_listening).map {
                app.string(it)
            },
            alarmNotification()?.actions?.map { it.title.toString() },
        )
        compose.tapWhenShown(button(R.string.alarms_snooze))

        app.waitFor("the snooze") { alarm(id).snoozedUntil != null }
        waitForQuiet()
        assertFalse(app.status() == PlayerStatus.Playing)
        assertTrue(alarm(id).on)
        app.waitFor("Android's alarm at the end of the snooze") {
            nextAlarm() == alarm(id).snoozedUntil?.toEpochMilli()
        }
    }

    /**
     * Stop on the page over the lock screen takes more than a touch: one tap leaves the alarm
     * ringing, and a slide to its end stops it and its station, which stays in the player.
     */
    @Test
    fun aSlideOfStopEndsTheAlarmAndItsStation() {
        val id = ringsSoon(app.givenStation(1, "Tone FM"))
        waitForPlaying()
        val stop = button(R.string.stop)

        compose.tapWhenShown(stop, millis = 20_000)
        app.holdsFor("ringing after one tap", seconds = 5) { ringing != null }
        compose.onNode(stop).performTouchInput {
            down(center)
            repeat(20) { moveBy(Offset(width / 20f, 0f)) }
            up()
        }

        waitForQuiet()
        // The page's task is gone a moment later, which Android tells the player's service.
        app.holdsFor("the station paused in the player", seconds = 5) {
            app.status() == PlayerStatus.Paused && app.player.state.value.item != null
        }
        app.waitFor("the alarm to be off") { !alarm(id).on }
    }

    /**
     * A station that does not play gives the phone's alarm sound, and the notification's Stop ends
     * it: an alarm for once is off after.
     */
    @Test
    fun aStationThatDoesNotPlayGivesThePhonesSoundUntilStopped() {
        val id = ringsSoon(app.givenStation(1, "Broken FM", works = { false }))

        app.waitFor("the phone's sound", seconds = 120) { ringing?.phoneSound == true }
        app.waitFor("the notification without Keep listening") {
            alarmNotification()?.actions?.size == 2
        }
        press(R.string.stop)

        waitForQuiet()
        app.waitFor("the alarm to be off") { !alarm(id).on }
        app.waitFor("no alarm of Android's") { nextAlarm() == null }
    }

    /**
     * Keep listening ends the alarm, leaves its station to the player, with its service, and opens
     * Now playing.
     */
    @Test
    fun keepListeningLeavesTheStationPlaying() {
        ringsSoon(app.givenStation(1, "Tone FM"))
        waitForPlaying()

        compose.tapWhenShown(button(R.string.alarms_keep_listening), millis = 20_000)

        waitForQuiet()
        app.waitFor("the player's own service") {
            app.mediaNotification() != null && app.serviceInForeground()
        }
        app.keepsPlaying("playing on in the player's service", seconds = 10) {
            app.serviceInForeground()
        }
        if (!app.hasPane()) compose.showsPage(Destination.NowPlaying)
    }

    /**
     * In the app, whose bar the notification covers as it comes, the notification's Keep listening
     * does the same.
     */
    @Test
    fun keepListeningInTheNotificationOpensNowPlayingToo() {
        val station = app.givenStation(1, "Tone FM")
        app.openApp()
        compose.showsPage(Destination.Stations)
        ringsSoon(station, screenOff = false)
        waitForPlaying()

        press(R.string.alarms_keep_listening)

        waitForQuiet()
        // Android takes the app's activity off the screen for a moment as it hands it the
        // notification's intent: the window's layout can be read only once it is back.
        app.waitFor("the app back on screen") { app.resumedActivity() != null }
        if (!app.hasPane()) compose.showsPage(Destination.NowPlaying)
        app.keepsPlaying("playing on in the player's service", seconds = 10) {
            app.serviceInForeground()
        }
    }

    /**
     * A language chosen in the app while an alarm rings reaches the alarm's page, a task of its
     * own, and its notification; the station plays on.
     */
    @Test
    fun theRingingPageFollowsTheLanguageChosen() {
        ringsSoon(app.givenStation(1, "Tone FM"))
        waitForPlaying()
        compose.waitForNode(button(R.string.alarms_snooze), millis = 20_000)
        app.shell("wm dismiss-keyguard")
        val screen = app.openApp()

        try {
            screen.onActivity { chooseLanguage(it, Locale.forLanguageTag("sr-Latn")) }
            app.waitFor("the notification in Serbian") {
                "Odloži" in alarmNotification()?.actions.orEmpty().map { it.title.toString() }
            }
            app.application.startActivity(showIntent(app.application, ACTION_SHOW_RINGING))

            app.waitFor("the page in Serbian") {
                val page = app.resumedActivity() as? RingingActivity
                page?.getString(R.string.alarms_snooze) == "Odloži"
            }
            compose.waitForNode(hasText("Odloži") and hasClickAction())
            app.keepsPlaying("ringing with its station", seconds = 3) {
                ringing?.phoneSound == false
            }
        } finally {
            screen.onActivity { chooseLanguage(it, null) }
        }
    }

    /**
     * Saves an alarm for once at the next full minute, with [station], and turns the screen off,
     * unless told not to.
     */
    private fun ringsSoon(station: StationEntity, screenOff: Boolean = true): Long {
        // A minute that starts too soon could be past before the alarm is set.
        val at = LocalTime.now().plusSeconds(10).plusMinutes(1)
        val id = runBlocking {
            alarms.save(Alarm(stationId = station.id, hour = at.hour, minute = at.minute))
        }
        app.waitFor("Android's alarm for it") { nextAlarm() != null }
        if (screenOff) app.shell("input keyevent KEYCODE_SLEEP")
        return id
    }

    private fun waitForPlaying() =
        app.waitFor("the alarm's station playing", seconds = 90) {
            ringing?.phoneSound == false && app.status() == PlayerStatus.Playing
        }

    private fun waitForQuiet() =
        app.waitFor("the alarm to end") { ringing == null && alarmNotification() == null }

    private fun alarm(id: Long): Alarm = checkNotNull(runBlocking { alarms.alarm(id) }).alarm

    /** When Android rings next for the app, unless another app's alarm comes before it. */
    private fun nextAlarm(): Long? =
        app.application
            .getSystemService(AlarmManager::class.java)
            .nextAlarmClock
            ?.takeIf { it.showIntent?.creatorPackage == app.application.packageName }
            ?.triggerTime

    private fun alarmNotification(): Notification? =
        app.application
            .getSystemService(NotificationManager::class.java)
            .activeNotifications
            .firstOrNull { it.id == ALARM_NOTIFICATION_ID }
            ?.notification

    /** Presses a button of the alarm's notification, as the notification shade does. */
    private fun press(label: Int) {
        val title = app.string(label)
        checkNotNull(alarmNotification()?.actions?.firstOrNull { it.title.toString() == title })
            .actionIntent
            .send()
    }

    private fun button(label: Int) = hasText(app.string(label)) and hasClickAction()
}

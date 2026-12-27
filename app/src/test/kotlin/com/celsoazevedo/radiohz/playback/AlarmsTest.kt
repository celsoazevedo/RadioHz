package com.celsoazevedo.radiohz.playback

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Looper
import android.os.SystemClock
import android.os.Vibrator
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.AlarmReceiver
import com.celsoazevedo.radiohz.AlarmResetReceiver
import com.celsoazevedo.radiohz.data.AlarmRepository
import com.celsoazevedo.radiohz.data.FakeAlarmRepository
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.testing.DebugLogLines
import com.celsoazevedo.radiohz.testing.SampleData
import java.io.File
import java.io.IOException
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlarmManager

/**
 * An alarm from its time to its end, with the plan on the disk and the table it is told to
 * (docs/playback.md, alarms). The station gives no sound: its address is missing.
 */
@RunWith(AndroidJUnit4::class)
class AlarmsTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    @get:Rule val log = DebugLogLines()

    private val rig = PlayerRig()
    private val station = rig.station("/missing.aac")
    private val table = FakeAlarmRepository(rig.stations)
    /** Whether alarms are on in Settings. */
    private val on = MutableStateFlow(true)
    private val zone = ZoneId.systemDefault()
    private val seven = SampleData.NOW.atZone(zone).toLocalDate().plusDays(1).atTime(7, 0)
    private var now: Instant = SampleData.NOW

    /** The alarms as a process has them; another made later is the next process's. */
    private fun process() = lockedProcess().apply { unlock() }

    /** The alarms as a process started before the phone's first unlock has them. */
    private fun lockedProcess() =
        Alarms(rig.context, ComponentName(rig.context, AlarmResetReceiver::class.java)) { now }

    private fun Alarms.unlock(table: AlarmRepository = this@AlarmsTest.table) =
        connect(
            AlarmSources(
                table,
                on,
                rig.stations,
                player = { rig.player },
                playerIfBuilt = { rig.player },
                rig.scope,
            ),
        )

    private val alarms by lazy { process() }

    @Before
    fun setUp() {
        now = seven.minusHours(8).atZone(zone).toInstant()
        alarms
    }

    @After fun tearDown() = rig.close()

    /** Saves [alarm], and waits for the plan to follow. */
    private fun save(alarm: Alarm): Long {
        val id = runBlocking { table.save(alarm) }
        val saved = table.current.value.single { it.id == id }
        rig.runUntil { plan().times.any { it.alarm == saved.copy(stationId = "") } }
        return id
    }

    private fun plan() = AlarmStore(rig.context).read()

    /** Changes the choices of the alarm with [id] as its card does, and waits for the plan. */
    private fun change(id: Long, change: (Alarm) -> Alarm) {
        runBlocking { table.change(id, change) }
        rig.runUntil { plan().times.any { it.alarm == stored().copy(stationId = "") } }
    }

    /** Waits for the ringing to end and the table to be told all. */
    private fun ends() = rig.runUntil {
        alarms.ringing.value == null && plan().guard == null && plan().untold.isEmpty()
    }

    /** Waits for the row of what rings to be read. */
    private fun rings(alarms: Alarms = this.alarms) = rig.runUntil {
        alarms.ringing.value?.station != null
    }

    private fun alarm(days: Set<DayOfWeek> = emptySet()) =
        Alarm(stationId = station.id, hour = 7, minute = 0, days = days, snoozeMinutes = 10)

    private fun ringAtSeven() {
        now = seven.atZone(zone).toInstant()
        alarms.ring(null)
        rings()
    }

    private fun stored() = table.current.value.single()

    /** The times Android has been given. */
    private fun set() =
        shadowOf(rig.context.getSystemService(AlarmManager::class.java)).scheduledAlarms.map {
            Instant.ofEpochMilli(it.triggerAtMs).atZone(zone).toLocalDateTime()
        }

    private fun missed() =
        shadowOf(rig.context.getSystemService(NotificationManager::class.java))
            .allNotifications
            .size

    @Test
    fun anAlarmForOnceIsTurnedOffWhenItEndsNotWhenItRings() {
        save(alarm())
        ringAtSeven()
        assertTrue(stored().on)

        alarms.stop()
        ends()

        assertFalse(stored().on)
        assertNull(alarms.ringing.value)
    }

    /** Edited, saved again with nothing changed, or turned off and on: it is to ring again. */
    @Test
    fun anAlarmSavedOrTurnedOnWhileItRingsStaysOnAfterStop() {
        val id = save(alarm())
        listOf<suspend () -> Unit>(
                { table.save(alarm().copy(id = id, hour = 9)) },
                { table.save(alarm().copy(id = id)) },
                {
                    table.setOn(listOf(id), false)
                    table.setOn(listOf(id), true)
                },
            )
            .forEach { change ->
                now = seven.minusHours(1).atZone(zone).toInstant()
                save(alarm().copy(id = id))
                var checked = false
                alarms.check(clockSet = true) { checked = true }
                rig.runUntil { checked }
                ringAtSeven()

                runBlocking { change() }
                alarms.stop()
                ends()

                assertTrue(stored().on)
                rig.runUntil { plan().times.singleOrNull()?.let { it.at > now } == true }
            }
    }

    /** A snooze nobody could see or turn off: what the user saved stays, and rings at its time. */
    @Test
    fun anAlarmSavedWhileItRingsCannotBeSnoozed() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val id = save(alarm())
        ringAtSeven()
        assertTrue(alarms.ringing.value!!.canSnooze)
        save(alarm().copy(id = id, hour = 9))
        assertFalse(alarms.ringing.value!!.canSnooze)

        alarms.snooze()

        ends()
        assertEquals(9, stored().hour)
        assertNull(stored().snoozedUntil)
        assertEquals(listOf(seven.withHour(9)), set())
    }

    /** Any choice but its time leaves it the alarm that rings: Snooze stays, and is kept. */
    @Test
    fun anAlarmWhoseChoicesChangeWhileItRingsOrIsSnoozedCanStillBeSnoozed() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val id = save(alarm())
        ringAtSeven()

        change(id) { it.copy(snoozeMinutes = 30, vibrate = true) }
        assertTrue(alarms.ringing.value!!.canSnooze)
        assertNotNull(plan().guard)
        alarms.snooze()
        ends()
        // As long as it was when the alarm began to ring.
        val until = seven.plusMinutes(10)
        assertEquals(until.atZone(zone).toInstant(), stored().snoozedUntil)
        assertEquals(listOf(until), set())

        change(id) { it.copy(days = DayOfWeek.entries.toSet(), snoozeLimit = 1) }
        assertEquals(until.atZone(zone).toInstant(), stored().snoozedUntil)
        assertEquals(listOf(until), set())
        now = stored().snoozedUntil!!
        alarms.ring(null)
        rings()
        assertFalse(alarms.ringing.value!!.canSnooze)
        alarms.stop()
        ends()
        assertTrue(stored().on)
        rig.runUntil { set() == listOf(seven.plusDays(1)) }
    }

    /** What it has by the end decides whether it rings again. */
    @Test
    fun theDaysChangedWhileAnAlarmRingsSayWhetherItRingsAgain() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val everyDay = DayOfWeek.entries.toSet()
        for ((before, after) in listOf(everyDay to emptySet(), emptySet<DayOfWeek>() to everyDay)) {
            now = seven.minusHours(1).atZone(zone).toInstant()
            table.current.value = emptyList()
            rig.runUntil { plan().times.isEmpty() }
            val id = save(alarm(before))
            ringAtSeven()

            change(id) { it.copy(days = after) }
            alarms.stop()
            ends()

            assertEquals(after.isNotEmpty(), stored().on)
            val next = listOfNotNull(seven.plusDays(1).takeIf { after.isNotEmpty() })
            rig.runUntil { set() == next }
            assertEquals(next.size, plan().times.size)
        }
    }

    /** The page over the lock screen closes on null: it is set before the notification shows. */
    @Test
    fun whatRingsIsKnownAtOnceAndGoesStraightToTheNext() {
        save(alarm())
        now = seven.atZone(zone).toInstant()
        alarms.ring(null)
        assertEquals(7, alarms.ringing.value!!.alarm.hour)
        rings()

        save(alarm().copy(hour = 7, minute = 5))
        now = seven.plusMinutes(5).atZone(zone).toInstant()
        alarms.ring(null)
        assertEquals(5, alarms.ringing.value!!.alarm.minute)
        rings()
        assertEquals(station, alarms.ringing.value!!.station)
    }

    @Test
    fun snoozeIsRefusedOnceItsLimitIsReached() {
        save(alarm(setOf(seven.dayOfWeek)).copy(snoozeLimit = 1))
        ringAtSeven()
        alarms.snooze()
        ends()
        assertEquals(1, stored().snoozes)

        now = stored().snoozedUntil!!
        assertEquals(seven.plusMinutes(10).atZone(zone).toInstant(), now)
        alarms.ring(null)
        rings()
        assertFalse(alarms.ringing.value!!.alarm.canSnooze)
        alarms.snooze()
        assertNotNull(alarms.ringing.value)

        alarms.stop()
        ends()
        assertEquals(0, stored().snoozes)
        assertNull(stored().snoozedUntil)
    }

    /** The app ended as it rang: the next process rings it with the phone's sound, or misses it. */
    @Test
    fun theGuardRingsAgainInTheNextProcess() {
        save(alarm())
        ringAtSeven()

        now += GUARD_AHEAD
        val next = process()
        next.ringAgain()
        rings(next)
        rig.runUntil { next.ringing.value!!.phoneSound }

        assertTrue(next.ringing.value!!.phoneSound)
        assertEquals(station, next.ringing.value!!.station)
        next.stop()
        rig.runUntil { plan().untold.isEmpty() }
        assertFalse(stored().on)
    }

    /**
     * The phone restarted and was not unlocked: the phone's sound rings, the station is not known,
     * and the table is told once it can be. The ring goes on through the unlock.
     */
    @Test
    fun anAlarmRingsBeforeTheFirstUnlockAndTheTableIsToldAfterIt() {
        save(alarm())
        val locked = lockedProcess()
        var checked = false
        locked.check { checked = true }
        assertTrue(checked)
        now = seven.atZone(zone).toInstant()
        locked.ring(null)
        assertTrue(locked.ringing.value!!.phoneSound)
        assertNull(locked.ringing.value!!.station)

        locked.snooze()
        assertEquals(1, plan().untold.size)
        assertNull(stored().snoozedUntil)

        now = plan().times.single().at
        assertEquals(seven.plusMinutes(10).atZone(zone).toInstant(), now)
        locked.ring(null)
        locked.unlock()
        rig.runUntil { stored().snoozes == 1 }
        assertTrue(locked.ringing.value!!.phoneSound)

        locked.stop()
        rig.runUntil { !stored().on }
        assertNull(locked.ringing.value)
    }

    @Test
    fun anAlarmThePhoneWasOffForIsMissedAndTurnedOff() {
        save(alarm())
        now = (seven.atZone(zone).toInstant() + STILL_RINGS).plusSeconds(1)

        process()
        rig.runUntil { !stored().on }

        assertEquals(1, missed())
        assertNull(alarms.ringing.value)
    }

    @Test
    fun anAlarmDeletedAsItsTimeComesDoesNotRing() {
        val id = save(alarm())
        val plan = plan()
        runBlocking { table.delete(listOf(id)) }
        rig.runUntil { plan().times.isEmpty() }
        AlarmStore(rig.context).write(plan)

        now = seven.atZone(zone).toInstant()
        alarms.ring(null)
        assertNotNull(plan().guard)
        rig.runUntil { plan().guard == null }

        assertNull(alarms.ringing.value)
    }

    /**
     * Alarms off in Settings: Android has none to deliver, and the alarm stays as it was, for when
     * they are on again. What was set just before does not ring either.
     */
    @Test
    fun alarmsSwitchedOffSetNoneAndComeBackAsTheyWere() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        save(alarm(setOf(seven.dayOfWeek)))
        val fired = Fired(plan().times.single().alarm, seven.atZone(zone).toInstant())
        val saved = stored()
        alarms.tryIt(alarm())
        assertEquals(2, set().size)

        on.value = false
        rig.runUntil { plan().times.isEmpty() }
        assertEquals(emptyList<LocalDateTime>(), set())
        assertEquals(saved, stored())
        now = seven.atZone(zone).toInstant()
        alarms.ring(fired)
        rig.runUntil { alarms.ringing.value == null }
        assertEquals(0, missed())

        now += Duration.ofHours(1)
        on.value = true
        rig.runUntil { plan().times.isNotEmpty() }
        assertEquals(listOf(seven.plusWeeks(1)), set())
        assertEquals(0, missed())
    }

    /** As Stop ends it: an alarm for once is over with it. */
    @Test
    fun alarmsSwitchedOffEndTheOneThatRings() {
        save(alarm())
        ringAtSeven()

        on.value = false
        ends()

        assertFalse(rig.player.wantsToPlay.value)
        assertFalse(stored().on)
    }

    /** Its snooze ends as Stop ends a ring: one for once is over, and the count starts again. */
    @Test
    fun alarmsSwitchedOffEndASnooze() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        for (days in listOf(emptySet(), DayOfWeek.entries.toSet())) {
            now = seven.minusHours(1).atZone(zone).toInstant()
            table.current.value = emptyList()
            rig.runUntil { plan().times.isEmpty() }
            save(alarm(days).copy(snoozeLimit = 1))
            ringAtSeven()
            alarms.snooze()
            ends()
            assertEquals(1, stored().snoozes)

            now += Duration.ofMinutes(5)
            on.value = false
            rig.runUntil { plan().times.isEmpty() && plan().untold.isEmpty() }
            assertNull(stored().snoozedUntil)
            assertEquals(0, stored().snoozes)
            assertEquals(days.isNotEmpty(), stored().on)

            now += Duration.ofHours(12)
            on.value = true
            val next = listOfNotNull(seven.plusDays(1).takeIf { days.isNotEmpty() })
            rig.runUntil { plan().times.size == next.size }
            assertEquals(next, set())
        }
    }

    /** As after a restart or a new clock, which work it all out again. */
    @Test
    fun aCheckWhileAlarmsAreOffSetsNone() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        save(alarm())
        on.value = false
        rig.runUntil { plan().times.isEmpty() }

        var checked = false
        alarms.check(clockSet = true) { checked = true }
        rig.runUntil { checked }

        assertEquals(emptyList<LocalDateTime>(), set())
        assertTrue(stored().on)
    }

    /** The player shows such a station as connecting until Keep trying for has run out. */
    @Test
    fun thePhonesSoundComesSoonerForAStationWhoseTriesFail() {
        save(alarm())
        val main = shadowOf(Looper.getMainLooper())
        now = seven.atZone(zone).toInstant()
        alarms.ring(null)
        val sinceMs = SystemClock.elapsedRealtime()
        while (rig.player.awakeUntilMs.value == null) {
            main.idle()
            Thread.sleep(1)
        }
        assertEquals(PlayerStatus.Connecting, rig.player.state.value.status)

        val leftMs = sinceMs + FAILING_FALLBACK_MS - SystemClock.elapsedRealtime()
        main.idleFor(Duration.ofMillis(leftMs - 1_000))
        assertFalse(alarms.ringing.value!!.phoneSound)
        main.idleFor(Duration.ofMillis(1_100))
        assertTrue(alarms.ringing.value!!.phoneSound)
    }

    /** As just after the phone started: the alarm sounds, and its service is started again. */
    @Test
    fun aServiceAndroidRefusesIsStartedAgainWithTheGuard() {
        save(alarm())
        ringAtSeven()
        val app = shadowOf(rig.context as Application)
        assertEquals(AlarmService::class.java.name, app.nextStartedService.component?.className)

        alarms.notShown()
        assertEquals(now + SHOW_AGAIN, plan().guard!!.at)
        now += SHOW_AGAIN
        alarms.ringAgain()

        assertEquals(AlarmService::class.java.name, app.nextStartedService.component?.className)
        assertEquals(now + GUARD_AHEAD, plan().guard!!.at)
        assertFalse(alarms.ringing.value!!.phoneSound)
    }

    @Test
    fun aGuardThatIsDueTakesOverFromTryIt() {
        save(alarm())
        ringAtSeven()
        now += GUARD_AHEAD
        val next = process()
        next.ringTrial(alarm().copy(hour = 9))
        rings(next)

        next.ringAgain()

        assertFalse(next.ringing.value!!.trial)
        assertEquals(7, next.ringing.value!!.alarm.hour)
        assertEquals(now + GUARD_AHEAD, plan().guard!!.at)
    }

    /** A plan's file with a day or a time there is not: the app starts, and makes it again. */
    @Test
    fun aPlanThatCannotBeReadIsAnEmptyOne() {
        save(alarm(setOf(DayOfWeek.MONDAY)))
        val file =
            rig.context
                .createDeviceProtectedStorageContext()
                .getSharedPreferences(AlarmStore.FILE, Context.MODE_PRIVATE)
        val written = file.getString("plan", null)!!
        for (bad in
            listOf(
                "{",
                written.replace("\"days\":[1]", "\"days\":[9]"),
                written.replace("\"hour\":7", "\"hour\":70"),
            )) {
            assertNotEquals(written, bad)
            file.edit().putString("plan", bad).commit()
            assertEquals(AlarmPlan(), plan())
        }
    }

    /** Try it rings an alarm that is not saved, and leaves nothing behind. */
    @Test
    fun tryItKeepsNothing() {
        now += Duration.ofMinutes(1)
        alarms.ringTrial(alarm())
        rings()
        assertTrue(alarms.ringing.value!!.trial)
        assertNull(plan().guard)
        assertFalse(alarms.ringing.value!!.canSnooze)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        alarms.snooze()
        assertEquals(emptyList<LocalDateTime>(), set())
        alarms.stop()
        ends()
        assertEquals(emptyList<Alarm>(), table.current.value)
    }

    /**
     * Also when the phone's sound rings alone, which the player knows nothing of. It is not the end
     * of Play for: the test's clock moves on as it waits.
     */
    @Test
    fun whatTheUserPlaysEndsTheAlarm() {
        val other = rig.station("/other.aac", id = "other")
        save(alarm().copy(playMinutes = null))
        ringAtSeven()
        now += GUARD_AHEAD
        val next = process()
        next.ringAgain()
        rig.runUntil { next.ringing.value?.phoneSound == true }

        rig.player.playStation(other.id)

        assertTrue(rig.holdsSoon { next.ringing.value == null })
        assertTrue(rig.player.wantsToPlay.value)
    }

    /**
     * A saved recording says that it plays for a moment after the alarm paused it, which is not the
     * user playing something: the phone's sound, for a station that cannot be read, rings on.
     */
    @Test
    fun aRecordingThatPlaysAsAnAlarmComesDoesNotEndIt() {
        Robolectric.setupContentProvider(TestMediaStore::class.java, "media")
        val file = File.createTempFile("recording", ".aac").apply { deleteOnExit() }
        file.writeBytes(repeated(fixture("lc.aac"), 4))
        val uri = "content://media/external/audio/media/9"
        TestMediaStore.files[uri] = file
        rig.recordings.put(
            SampleData.recordingAac.copy(id = 9, sizeBytes = file.length(), uri = uri),
        )
        save(alarm().copy(playMinutes = null))
        rig.player.playRecording(9)
        rig.runUntil { rig.player.state.value.status == PlayerStatus.Playing }
        val unread =
            object : AlarmRepository by table {
                override suspend fun alarm(id: Long) = throw IOException("Damaged")
            }
        now = seven.atZone(zone).toInstant()
        val next = lockedProcess().apply { unlock(unread) }

        next.ring(null)
        rig.runUntil { next.ringing.value?.phoneSound == true }

        assertFalse(rig.holdsSoon { next.ringing.value == null })
        assertFalse(rig.player.wantsToPlay.value)
        TestMediaStore.files.clear()
    }

    /** Android ends an app's vibration for good as the power button turns the screen off. */
    @Test
    fun anAlarmGoesOnVibratingAfterAndroidEndsTheVibration() {
        val vibrator = rig.context.getSystemService(Vibrator::class.java)
        save(alarm().copy(vibrate = true))
        ringAtSeven()
        assertTrue(shadowOf(vibrator).isVibrating)
        vibrator.cancel()
        assertFalse(shadowOf(vibrator).isVibrating)

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(VIBRATE_AGAIN_MS))
        assertTrue(shadowOf(vibrator).isVibrating)

        alarms.stop()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(VIBRATE_AGAIN_MS))
        assertFalse(shadowOf(vibrator).isVibrating)
    }

    /** As before the alarm's service is in the foreground: asked again, so that others pause. */
    @Test
    fun audioFocusAndroidRefusesIsAskedForAgain() {
        val audio = shadowOf(rig.context.getSystemService(AudioManager::class.java))
        audio.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        save(alarm())
        ringAtSeven()
        val refused = audio.lastAudioFocusRequest
        audio.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5))
        val given = audio.lastAudioFocusRequest
        assertNotSame(refused, given)

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10))
        assertSame(given, audio.lastAudioFocusRequest)
    }

    /** From Android 14 it can be swiped away: Android then tells the alarms' receiver. */
    @Test
    fun theNotificationSwipedAwayIsHeardOf() {
        save(alarm())
        ringAtSeven()

        val gone = shadowOf(alarms.notification().deleteIntent).savedIntent

        assertEquals(ACTION_NOTIFICATION_GONE, gone.action)
        assertEquals(
            listOf(AlarmReceiver::class.java.name),
            rig.context.packageManager.queryBroadcastReceivers(gone, 0).map {
                it.activityInfo.name
            },
        )
    }

    @Test
    fun whatTheUserPlaysEndsAnAlarmThatRangBeforeTheFirstUnlock() {
        save(alarm().copy(playMinutes = null))
        now = seven.atZone(zone).toInstant()
        val locked = lockedProcess()
        locked.ring(null)
        locked.unlock()

        rig.player.playStation(station.id)

        assertTrue(rig.holdsSoon { locked.ringing.value == null })
        assertTrue(rig.player.wantsToPlay.value)
    }

    /** The plan could not be written, as on a full disk, and the app's process ended. */
    @Test
    fun anAlarmThePlanDoesNotHaveRingsAsAndroidDeliversIt() {
        save(alarm(setOf(seven.dayOfWeek)))
        val fired = Fired(plan().times.single().alarm, seven.atZone(zone).toInstant())
        AlarmStore(rig.context).write(AlarmPlan())
        now = seven.atZone(zone).toInstant()

        val next = process()
        next.ring(fired)
        rings(next)
        assertEquals(7, next.ringing.value!!.alarm.hour)
        next.stop()
        rig.runUntil { plan().untold.isEmpty() }
        assertEquals(seven.plusWeeks(1).atZone(zone).toInstant(), plan().times.single().at)

        AlarmStore(rig.context).write(AlarmPlan())
        val locked = lockedProcess()
        locked.ring(fired)
        assertTrue(locked.ringing.value!!.phoneSound)
    }

    /** A clock that ran fast is put right after Stop. */
    @Test
    fun anAlarmDoesNotRingAgainWhenTheClockIsPutBackALittle() {
        save(alarm(DayOfWeek.entries.toSet()))
        ringAtSeven()
        now += Duration.ofSeconds(5)
        alarms.stop()
        ends()

        now -= Duration.ofSeconds(12)
        var checked = false
        alarms.check(clockSet = true) { checked = true }
        rig.runUntil { checked }

        assertEquals(seven.plusDays(1).atZone(zone).toInstant(), plan().times.single().at)
    }

    /** Whoever has no alarm that is on pays nothing at a restart, a new clock or an update. */
    /**
     * docs/features/settings-and-menu.md, the debug log: an alarm set for its next time, exactly,
     * ringing with what stands in the way, its station, snoozed, set for the snooze's end, and
     * stopped.
     */
    @Test
    fun anAlarmsStepsGoInTheDebugLog() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        log.on()
        val id = save(alarm(setOf(seven.dayOfWeek)))
        ringAtSeven()
        alarms.snooze()
        ends()
        now = stored().snoozedUntil!!
        alarms.ring(null)
        rings()
        alarms.stop()
        ends()

        val at = logTime(seven.atZone(zone).toInstant())
        val until = logTime(now)
        val lines = log.lines("alarms: ")
        listOf(
                "alarms: next alarm $id at $at, set exactly",
                "alarms: alarm $id plays ${station.name} (${station.id})",
                "alarms: alarm $id snoozed until $until",
                "alarms: next alarm $id at $until, set exactly",
                "alarms: alarm $id stopped",
            )
            .forEach { assertTrue("$it in $lines", it in lines) }
        assertEquals(2, lines.count { it.startsWith("alarms: ringing alarm $id, in the way: ") })
    }

    /** Without the exact alarm permission it cannot be set; once its time has passed, missed. */
    @Test
    fun anAlarmNotSetOrMissedSaysSoInTheDebugLog() {
        log.on()
        val id = save(alarm())
        now = (seven.atZone(zone).toInstant() + STILL_RINGS).plusSeconds(1)

        process()
        rig.runUntil { !stored().on }

        val at = logTime(seven.atZone(zone).toInstant())
        val lines = log.lines("alarms: ")
        listOf(
                "alarms: next alarm $id at $at, not set: exact alarms not allowed",
                "alarms: alarm $id missed, due at $at",
            )
            .forEach { assertTrue("$it in $lines", it in lines) }
    }

    /** The phone's alarm sound says why it rings in the station's place. */
    @Test
    fun thePhonesSoundSaysWhyInTheDebugLog() {
        log.on()
        save(alarm())
        ringAtSeven()

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(NO_SOUND_FALLBACK_MS))

        assertTrue(alarms.ringing.value!!.phoneSound)
        val lines = log.lines("alarms: the phone's alarm sound rings: ")
        assertEquals(lines.toString(), 1, lines.size)
    }

    @Test
    fun whileTheDebugLogIsOffAlarmsLogNothing() {
        save(alarm())
        ringAtSeven()
        alarms.stop()
        ends()

        assertEquals(emptyList<String>(), log.lines())
    }

    @Test
    fun androidsBroadcastsReachTheAppOnlyWhileAnAlarmIsOn() {
        fun listening() =
            rig.context.packageManager
                .queryBroadcastReceivers(
                    Intent(Intent.ACTION_BOOT_COMPLETED).setPackage(rig.context.packageName),
                    0,
                )
                .isNotEmpty()
        assertFalse(listening())

        val id = save(alarm())
        assertTrue(listening())
        runBlocking { table.setOn(listOf(id), false) }
        rig.runUntil { plan().times.isEmpty() }
        assertFalse(listening())

        runBlocking { table.setOn(listOf(id), true) }
        rig.runUntil { plan().times.isNotEmpty() }
        assertTrue(listening())

        // Rung before the unlock, and not told to the table yet.
        val locked = lockedProcess()
        now = seven.atZone(zone).toInstant()
        locked.ring(null)
        locked.stop()
        assertTrue(listening())
        alarms.check()
        rig.runUntil { plan().untold.isEmpty() }
        assertFalse(listening())
        runBlocking { table.setOn(listOf(id), true) }
        rig.runUntil { plan().times.isNotEmpty() }

        val deleted = runBlocking { table.delete(listOf(id)) }
        rig.runUntil { plan().times.isEmpty() }
        assertFalse(listening())
        runBlocking { table.restore(deleted) }
        rig.runUntil { plan().times.isNotEmpty() }
        assertTrue(listening())
    }
}

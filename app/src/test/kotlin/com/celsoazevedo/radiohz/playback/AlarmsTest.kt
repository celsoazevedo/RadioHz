package com.celsoazevedo.radiohz.playback

import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Looper
import android.os.SystemClock
import android.os.Vibrator
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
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
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlarmManager
import org.robolectric.shadows.ShadowSystemClock

/**
 * An alarm from its time to its end, with the plan on the disk and the table it is told to
 * (docs/playback.md, alarms). The station gives no sound: its address is missing. Each runs with
 * coroutines that [post], as the app's do, and that start and resume at once: the two have the
 * player, the alarm and the table hear of each other in another order.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
class AlarmsTest(post: Boolean) {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    @get:Rule val log = DebugLogLines()

    private val rig = PlayerRig(main = if (post) Dispatchers.Main else Dispatchers.Main.immediate)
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

    /**
     * Moves the alarm's own timers, which are on Robolectric's clock, on by [ms], and runs what
     * falls due, as [PlayerRig.passTime] does for the player's. `idleFor` could run for ever, for
     * as long as Media3's clock keeps the main looper busy, which also moves Robolectric's on, by
     * up to a few seconds: a test leaves room for that.
     */
    private fun ringsFor(ms: Long) {
        ShadowSystemClock.advanceBy(Duration.ofMillis(ms))
        rig.passTime(0)
    }

    /**
     * Waits for a try at the station to fail, in real time: Robolectric's clock, which the alarm's
     * own times run on, stays, where [PlayerRig.runUntil] can move it past them.
     */
    private fun aTryFails() {
        while (rig.player.awakeUntilMs.value == null) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(1)
        }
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

    /** It stays the alarm that rings, which Alarms says, but its snooze could not be turned off. */
    @Test
    fun anAlarmTurnedOffWhileItRingsRingsOnWithoutSnooze() {
        val id = save(alarm(DayOfWeek.entries.toSet()))
        ringAtSeven()

        runBlocking { table.setOn(listOf(id), false) }
        rig.runUntil { !alarms.ringing.value!!.canSnooze }
        assertFalse(alarms.ringing.value!!.changed)

        alarms.snooze()
        ends()
        assertFalse(stored().on)
        assertNull(stored().snoozedUntil)
    }

    @Test
    fun anAlarmSetAgainOrDeletedWhileItRingsIsNoLongerTheOneThatRings() {
        val id = save(alarm())
        ringAtSeven()
        runBlocking {
            table.setOn(listOf(id), false)
            table.setOn(listOf(id), true)
        }
        rig.runUntil { alarms.ringing.value!!.changed }
        alarms.stop()
        ends()
        rig.runUntil { plan().times.singleOrNull()?.let { it.at > now } == true }

        now += Duration.ofDays(1)
        alarms.ring(null)
        rings()
        assertFalse(alarms.ringing.value!!.changed)
        runBlocking { table.delete(listOf(id)) }
        rig.runUntil { alarms.ringing.value!!.changed }
        assertFalse(alarms.ringing.value!!.canSnooze)
        alarms.stop()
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

    /** Its limit of snoozes reached, an alarm for every day waits for the end of its snooze. */
    private fun snoozedToItsLimit(): Long {
        val id = save(alarm(DayOfWeek.entries.toSet()).copy(snoozeLimit = 1))
        ringAtSeven()
        alarms.snooze()
        ends()
        assertEquals(1, stored().snoozes)
        return id
    }

    /** A move to another phone takes the table, with the count in it, and never the plan. */
    @Test
    fun theSnoozesOfAnAlarmMovedFromAnotherPhoneDoNotCount() {
        snoozedToItsLimit()
        // The last process has followed the table to its end, and writes no plan after this.
        rig.passTime(0)
        AlarmStore(rig.context).write(AlarmPlan())

        now += Duration.ofHours(1)
        val here = process()
        rig.runUntil { stored().snoozes == 0 }
        rig.runUntil { plan().times.singleOrNull()?.alarm?.snoozes == 0 }
        now = seven.plusDays(1).atZone(zone).toInstant()
        here.ring(null)
        rings(here)

        assertTrue(here.ringing.value!!.canSnooze)
        here.stop()
    }

    /** The app ended after the plan was written and before the table was changed. */
    @Test
    fun theSnoozesOfAnotherPhoneAreForgottenByTheProcessAfterOneThatEnded() {
        snoozedToItsLimit()
        rig.passTime(0)
        AlarmStore(rig.context).write(AlarmPlan())
        val ending =
            object : AlarmRepository by table {
                override suspend fun change(id: Long, change: (Alarm) -> Alarm) =
                    awaitCancellation()
            }
        val ended = lockedProcess().apply { unlock(ending) }
        rig.runUntil { plan().times.isNotEmpty() }
        // It worked the plan out again too, from the table as it still is.
        var checked = false
        ended.check { checked = true }
        rig.runUntil { checked }
        assertEquals(1, stored().snoozes)

        process()

        assertTrue("The count is forgotten", rig.holdsSoon { stored().snoozes == 0 })
        rig.runUntil { plan().times.single().alarm.snoozes == 0 }
        // Its snooze is still to end, and rings.
        assertEquals(stored().snoozedUntil, plan().times.single().at)
        assertNotNull(stored().snoozedUntil)
    }

    /** The app ended while it was snoozed, and again as it rang after that. */
    @Test
    fun theSnoozesOfThisPhoneCountInTheNextProcess() {
        snoozedToItsLimit()

        val next = process()
        rig.passTime(0)
        now = stored().snoozedUntil!!
        next.ring(null)
        rings(next)
        assertFalse(next.ringing.value!!.canSnooze)

        val last = process()
        rig.passTime(0)
        now += GUARD_AHEAD
        last.ringAgain()
        rings(last)
        assertFalse(last.ringing.value!!.canSnooze)
        next.stop()
        last.stop()
    }

    /** Deleted while it is snoozed, it leaves the plan, and comes back as it was. */
    @Test
    fun undoGivesASnoozedAlarmItsSnoozesBack() {
        val id = snoozedToItsLimit()
        val deleted = runBlocking { table.delete(listOf(id)) }
        rig.runUntil { plan().times.isEmpty() }

        runBlocking { table.restore(deleted) }
        rig.runUntil { plan().times.isNotEmpty() }
        rig.passTime(0)

        assertEquals(1, stored().snoozes)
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
        rig.runUntil { next.ringing.value!!.phoneSound == true }

        assertEquals(true, next.ringing.value!!.phoneSound)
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
        assertEquals(true, locked.ringing.value!!.phoneSound)
        assertNull(locked.ringing.value!!.station)

        locked.snooze()
        assertEquals(1, plan().untold.size)
        assertNull(stored().snoozedUntil)

        now = plan().times.single().at
        assertEquals(seven.plusMinutes(10).atZone(zone).toInstant(), now)
        locked.ring(null)
        locked.unlock()
        rig.runUntil { stored().snoozes == 1 }
        assertEquals(true, locked.ringing.value!!.phoneSound)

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
        now = seven.atZone(zone).toInstant()
        alarms.ring(null)
        val sinceMs = SystemClock.elapsedRealtime()
        aTryFails()
        assertEquals(PlayerStatus.Connecting, rig.player.state.value.status)

        val leftMs = sinceMs + FAILING_FALLBACK_MS - SystemClock.elapsedRealtime()
        ringsFor(leftMs / 2)
        assertNull(alarms.ringing.value!!.phoneSound)
        ringsFor(leftMs / 2 + 1)
        assertEquals(true, alarms.ringing.value!!.phoneSound)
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
        assertNull(alarms.ringing.value!!.phoneSound)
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

    /** As the page over the lock screen and the bar in the app say it. */
    @Test
    fun theNotificationOfTryItSaysThatItIsATest() {
        fun title() = alarms.notification().extras.getCharSequence(Notification.EXTRA_TITLE)
        alarms.ringTrial(alarm())
        assertEquals("Test alarm", title())
        rings()
        assertEquals("Test alarm", title())
        alarms.stop()

        save(alarm())
        ringAtSeven()
        assertEquals("Alarm: 7:00 AM", title())
    }

    /**
     * Each way an alarm stops, over nothing, over a paused station and over one that plays: its own
     * station stays in the player, paused. The notification, the bar in the app, the page over the
     * lock screen and the media controls all press [Alarms.stop].
     */
    @Test
    fun howeverAnAlarmStopsItsStationIsLeftPaused() {
        val other = rig.station("/other.aac", id = "other")
        val ways =
            mapOf<String, () -> Unit>(
                "Stop" to { alarms.stop() },
                "Play for is over" to { ringsFor(Duration.ofMinutes(15).toMillis()) },
                "alarms switched off" to { on.value = false },
            )
        for ((way, stops) in ways) {
            for (before in listOf(null, PlayerStatus.Paused, PlayerStatus.Connecting)) {
                val case = "$way, before: $before"
                on.value = true
                now = seven.minusHours(1).atZone(zone).toInstant()
                rig.player.stop()
                if (before != null) {
                    rig.player.playStation(other.id)
                    rig.runUntil { rig.player.state.value.item != null }
                }
                if (before == PlayerStatus.Paused) rig.player.pause()
                assertEquals(case, before != PlayerStatus.Paused && before != null, plays())
                table.current.value = emptyList()
                rig.runUntil { plan().times.isEmpty() }
                save(alarm().copy(playMinutes = 15))
                ringAtSeven()
                rig.runUntil { loaded() == station.id && plays() }

                stops()

                ends()
                assertEquals(case, station.id, loaded())
                assertEquals(case, PlayerStatus.Paused, rig.player.state.value.status)
                assertFalse(case, plays())
            }
        }
    }

    private fun plays() = rig.player.wantsToPlay.value

    /** The ID of the station in the player. */
    private fun loaded() = (rig.player.state.value.item as? PlayerItem.LiveStation)?.station?.id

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

        // The pause has reached Media3, and what it says of it the player and the alarm.
        rig.runUntilMedia3HasHandledItsCommands()
        rig.passTime(0)
        assertNotNull(next.ringing.value)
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

        ringsFor(VIBRATE_AGAIN_MS)
        assertTrue(shadowOf(vibrator).isVibrating)

        alarms.stop()
        ringsFor(VIBRATE_AGAIN_MS)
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

        ringsFor(5_000)
        val given = audio.lastAudioFocusRequest
        assertNotSame(refused, given)

        ringsFor(10_000)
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
        assertEquals(true, locked.ringing.value!!.phoneSound)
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
        assertEquals(2, lines.count { it.startsWith("alarms: alarm $id rings, in the way: ") })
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

    /** A station with sound, at the address the alarm's station had none at. */
    private fun soundingStation() =
        rig.station("/live").also {
            rig.server.answer("/live", audio(repeated(fixture("lc.aac"), 20)))
        }

    /** Whether the station's tries are answered with its sound again, in [soundsThenDrops]. */
    @Volatile private var back = false

    /** The alarm's station sounds until its stream ends, and every try after that fails. */
    private fun soundsThenDrops() {
        rig.station("/live")
        rig.server.answer("/live") { n ->
            if (n == 1 || back) audio(repeated(fixture("lc.aac"), 2))
            else MockResponse.Builder().code(503).build()
        }
        save(alarm().copy(riseSeconds = 0, playMinutes = null))
        ringAtSeven()
        rig.runUntil { alarms.ringing.value!!.canKeep }
        rig.runUntilStopped(1)
        rig.passTime(0)
    }

    /** The phone's sound rings once a station that has sounded stays silent this long. */
    @Test
    fun aStationThatStopsSoundingHasThePhonesSoundAfterAWhile() {
        soundsThenDrops()

        ringsFor(STUCK_FALLBACK_MS / 2)
        assertEquals(PlayerStatus.Reconnecting, rig.player.state.value.status)
        assertEquals(false, alarms.ringing.value!!.phoneSound)
        ringsFor(STUCK_FALLBACK_MS / 2)
        assertEquals(true, alarms.ringing.value!!.phoneSound)
        assertFalse(alarms.ringing.value!!.canKeep)
    }

    /** Back in time, the phone's sound never rings; back later, it gives way to the station. */
    @Test
    fun aStationThatSoundsAgainNeedsNoPhonesSound() {
        soundsThenDrops()
        ringsFor(STUCK_FALLBACK_MS / 2)
        back = true
        rig.passTime(FIRST_WAIT_MS)
        rig.runUntil { rig.server.requestsTo("/live") == 2 && sounds() }
        back = false
        rig.runUntilStopped(2)
        rig.passTime(0)

        ringsFor(STUCK_FALLBACK_MS / 2)
        assertEquals(false, alarms.ringing.value!!.phoneSound)
        ringsFor(STUCK_FALLBACK_MS / 2)
        assertEquals(true, alarms.ringing.value!!.phoneSound)

        back = true
        rig.passTime(FIRST_WAIT_MS)
        rig.runUntil { alarms.ringing.value!!.phoneSound == false }
        assertTrue(alarms.ringing.value!!.canKeep)
    }

    private fun sounds() = rig.player.state.value.status == PlayerStatus.Playing

    /** How often the player asked for the station: it reads its row for each. */
    private fun asked() = rig.dataEvents.count { it == "read ${station.id}" }

    /** Each giving up asks radio-browser for the station anew, so the tries come ever later. */
    @Test
    fun aStationThePlayerGaveUpIsTriedAgainAfterWaitsThatDouble() {
        rig.stations.put(station.copy(urlResolved = "", url = ""))
        save(alarm().copy(playMinutes = null))
        ringAtSeven()
        var triedMs = SystemClock.uptimeMillis()
        rig.passTime(0)
        assertEquals(PlayerStatus.Error, rig.player.state.value.status)

        for (waitMs in listOf(5_000L, 10_000, 20_000, 40_000, 80_000, 120_000, 120_000)) {
            val before = asked()
            while (asked() == before) ringsFor(500)
            val sinceMs = SystemClock.uptimeMillis() - triedMs
            assertTrue("$sinceMs ms, not $waitMs", sinceMs in waitMs * 2 / 3..waitMs * 5 / 3)
            triedMs += sinceMs
        }
        assertEquals(true, alarms.ringing.value!!.phoneSound)
    }

    /** The waits start again with the first of them once the station has sounded. */
    @Test
    fun aStationThatCameBackAndFailsAgainIsTriedSoonAgain() {
        soundsThenDrops()
        rig.passTime(GIVE_UP_AFTER_MS)
        ringsFor(FIRST_RETRY_MS)
        rig.passTime(GIVE_UP_AFTER_MS)
        assertEquals(PlayerStatus.Error, rig.player.state.value.status)
        back = true
        ringsFor(FIRST_RETRY_MS * 2)
        rig.runUntil { alarms.ringing.value!!.phoneSound == false }
        val played = rig.server.requestsTo("/live")
        val before = asked()
        back = false
        rig.runUntilStopped(played)
        rig.passTime(0)
        rig.passTime(GIVE_UP_AFTER_MS)
        ringsFor(FIRST_RETRY_MS)
        assertEquals(before + 1, asked())
    }

    private val audio = rig.context.getSystemService(AudioManager::class.java)

    /** Has Android tell the alarm of a [change] of audio focus, as when another app takes it. */
    private fun focus(change: Int) {
        shadowOf(audio).lastAudioFocusRequest.listener.onAudioFocusChange(change)
        rig.passTime(0)
    }

    private fun silences() = log.lines().filter { "silenced" in it || "heard again" in it }

    /** The station plays on unheard, however long the call, and is heard once it is over. */
    @Test
    fun aCallSilencesTheAlarmUntilItIsOver() {
        log.on()
        soundsThenDrops()
        assertEquals(1f, rig.exo.volume)

        audio.mode = AudioManager.MODE_IN_CALL
        focus(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        assertEquals(0f, rig.exo.volume)
        val asked = shadowOf(audio).lastAudioFocusRequest
        repeat(20) { ringsFor(RETAKE_FOCUS_MS / 2) }
        assertEquals(0f, rig.exo.volume)
        assertSame("Not asked for during a call", asked, shadowOf(audio).lastAudioFocusRequest)
        assertNotNull(alarms.ringing.value)

        audio.mode = AudioManager.MODE_NORMAL
        focus(AudioManager.AUDIOFOCUS_GAIN)
        assertEquals(1f, rig.exo.volume)
        assertEquals(
            listOf(
                "alarms: silenced: another app has the sound",
                "alarms: heard again",
            ),
            silences(),
        )
    }

    /** Without a call nobody may keep the alarm silent, whether or not the sound is given back. */
    @Test
    fun anotherAppThatTakesTheSoundSilencesTheAlarmOnlyForAWhile() {
        soundsThenDrops()

        focus(AudioManager.AUDIOFOCUS_LOSS)
        assertEquals(0f, rig.exo.volume)
        ringsFor(RETAKE_FOCUS_MS / 2)
        assertEquals(0f, rig.exo.volume)
        ringsFor(RETAKE_FOCUS_MS / 2)

        assertEquals(1f, rig.exo.volume)
        assertNotNull(alarms.ringing.value)
    }

    /** One that comes during a call is silent from its start. */
    @Test
    fun anAlarmThatComesDuringACallIsSilentAndSoundsAfterIt() {
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        shadowOf(audio).setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_DELAYED)
        soundsThenDrops()
        assertEquals(0f, rig.exo.volume)

        audio.mode = AudioManager.MODE_NORMAL
        focus(AudioManager.AUDIOFOCUS_GAIN)

        assertEquals(1f, rig.exo.volume)
    }

    /** A sound that only asks others to be quieter, as a message's, changes nothing. */
    @Test
    fun aShortSoundOfAnotherAppLeavesTheAlarmAsItIs() {
        soundsThenDrops()

        focus(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)

        assertEquals(1f, rig.exo.volume)
    }

    /** As when the player gave it up the evening before, and it is back in the morning. */
    @Test
    fun aStationThatFailedBeforeTheAlarmRingsWithoutThePhonesSoundFirst() {
        log.on()
        rig.stations.put(station.copy(urlResolved = "", url = ""))
        rig.player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Error)
        soundingStation()
        rig.passTime(0)
        save(alarm().copy(playMinutes = null))

        ringAtSeven()
        rig.runUntilStatus(PlayerStatus.Playing)
        rig.passTime(0)

        assertEquals(false, alarms.ringing.value!!.phoneSound)
        val lines = log.lines().filter { "rings the phone's alarm sound" in it }
        assertEquals(emptyList<String>(), lines)
    }

    /** One without any address to try, too: the player gives it up without a try. */
    @Test
    fun aStationThePlayerGivesUpAtOnceHasThePhonesSoundAtOnce() {
        rig.stations.put(station.copy(urlResolved = "", url = ""))
        save(alarm().copy(playMinutes = null))
        ringAtSeven()

        rig.passTime(0)

        assertEquals(PlayerStatus.Error, rig.player.state.value.status)
        assertEquals(true, alarms.ringing.value!!.phoneSound)
    }

    /** The error waits for no fresh data while an alarm rings; what comes is used all the same. */
    @Test
    fun anAlarmNeverWaitsForTheStationsFreshData() {
        rig.stations.put(station.copy(urlResolved = "", url = ""))
        rig.holdTheAnswer()
        save(alarm().copy(playMinutes = null))
        ringAtSeven()

        rig.passTime(0)

        assertEquals(PlayerStatus.Error, rig.player.state.value.status)
        assertEquals(true, alarms.ringing.value!!.phoneSound)

        rig.stations.fresh[station.id] = soundingStation()
        rig.stations.put(station.copy(urlResolved = "", url = ""))
        rig.answer()
        ringsFor(FIRST_RETRY_MS)
        rig.runUntil { alarms.ringing.value!!.phoneSound == false }
    }

    /** One that begins as the player waits for fresh data asks for the station anew, at once. */
    @Test
    fun anAlarmEndsTheWaitForTheStationsFreshData() {
        rig.stations.put(station.copy(urlResolved = "", url = ""))
        rig.holdTheAnswer()
        rig.player.playStation(station.id)
        rig.runUntil { rig.stations.refreshedStations.isNotEmpty() }
        rig.passTime(0)
        assertEquals(PlayerStatus.Connecting, rig.player.state.value.status)
        val before = asked()
        save(alarm().copy(playMinutes = null))

        ringAtSeven()
        rig.passTime(0)

        assertEquals(before + 1, asked())
        assertEquals(PlayerStatus.Error, rig.player.state.value.status)
        ringsFor(NO_SOUND_FALLBACK_MS)
        assertEquals(true, alarms.ringing.value!!.phoneSound)
    }

    /** The player's read of the row fails, though the alarm's did not. */
    @Test
    fun aStationWhoseRowThePlayerCannotReadHasThePhonesSoundAtOnce() {
        rig.rowsUnreadable = true
        save(alarm().copy(playMinutes = null))
        ringAtSeven()

        rig.passTime(0)

        assertEquals(PlayerStatus.Error, rig.player.state.value.status)
        assertEquals(true, alarms.ringing.value!!.phoneSound)
    }

    /**
     * It failed before the alarm and its row cannot be read as it rings: nothing in the player
     * changes, and the phone's sound comes with the time a station has.
     */
    @Test
    fun aStationThatFailedBeforeAndCannotBeReadHasThePhonesSoundInTime() {
        rig.stations.put(station.copy(urlResolved = "", url = ""))
        rig.player.playStation(station.id)
        rig.runUntilStatus(PlayerStatus.Error)
        rig.rowsUnreadable = true
        save(alarm().copy(playMinutes = null))
        ringAtSeven()

        ringsFor(NO_SOUND_FALLBACK_MS)

        assertEquals(PlayerStatus.Error, rig.player.state.value.status)
        assertEquals(true, alarms.ringing.value!!.phoneSound)
    }

    /** What the notification of the alarm that rings offers. */
    private fun offered() = alarms.notification().actions.map { it.title.toString() }

    /** Pressed before, it would end the alarm with a station that may never sound. */
    @Test
    fun keepListeningIsOfferedOnceTheStationSounds() {
        val live = rig.station("/live", id = SampleData.meadowTalk.id)
        rig.server.answer("/live", audio(repeated(fixture("lc.aac"), 20)))
        rig.readsHeld = CompletableDeferred()
        save(alarm().copy(stationId = live.id, playMinutes = null))
        ringAtSeven()
        assertFalse(alarms.ringing.value!!.canKeep)
        assertEquals(listOf("Snooze", "Stop"), offered())

        rig.readsHeld!!.complete(Unit)

        rig.runUntilStatus(PlayerStatus.Playing)
        rig.passTime(0)
        assertTrue(alarms.ringing.value!!.canKeep)
        assertEquals(listOf("Snooze", "Stop", "Keep listening"), offered())
    }

    /**
     * Pressed on the lock screen just before the station failed, as it does while the user unlocks:
     * the alarm would be over with nothing sounding.
     */
    @Test
    fun keepListeningPressedAsTheStationFailedLeavesTheAlarmRinging() {
        soundsThenDrops()
        rig.passTime(GIVE_UP_AFTER_MS)
        assertFalse(alarms.ringing.value!!.canKeep)

        alarms.keepListening()

        assertNotNull(alarms.ringing.value)
        assertEquals(true, alarms.ringing.value!!.phoneSound)
    }

    /** From its time, through the tries, to the phone's sound. */
    @Test
    fun keepListeningIsNeverOfferedForAStationThatDoesNotSound() {
        save(alarm())
        now = seven.atZone(zone).toInstant()
        alarms.ring(null)
        assertFalse(alarms.ringing.value!!.canKeep)
        rings()
        assertFalse(alarms.ringing.value!!.canKeep)
        aTryFails()
        assertFalse(alarms.ringing.value!!.canKeep)
        assertEquals(listOf("Snooze", "Stop"), offered())

        ringsFor(NO_SOUND_FALLBACK_MS)

        assertEquals(true, alarms.ringing.value!!.phoneSound)
        assertFalse(alarms.ringing.value!!.canKeep)
    }

    /** The phone's alarm sound says why it rings in the station's place. */
    @Test
    fun thePhonesSoundSaysWhyInTheDebugLog() {
        log.on()
        val id = save(alarm())
        ringAtSeven()

        ringsFor(NO_SOUND_FALLBACK_MS)

        assertEquals(true, alarms.ringing.value!!.phoneSound)
        val lines = log.lines("alarms: alarm $id rings the phone's alarm sound: ")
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

    companion object {
        @JvmStatic @Parameters(name = "post={0}") fun posts() = listOf(true, false)
    }
}

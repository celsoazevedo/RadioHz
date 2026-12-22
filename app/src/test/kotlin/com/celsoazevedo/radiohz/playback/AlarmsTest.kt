package com.celsoazevedo.radiohz.playback

import android.app.AlarmManager
import android.app.NotificationManager
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.FakeAlarmRepository
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.testing.SampleData
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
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

    private val rig = PlayerRig()
    private val station = rig.station("/missing.aac")
    private val table = FakeAlarmRepository(rig.stations)
    private val zone = ZoneId.systemDefault()
    private val seven = SampleData.NOW.atZone(zone).toLocalDate().plusDays(1).atTime(7, 0)
    private var now: Instant = SampleData.NOW

    /** The alarms as a process has them; another made later is the next process's. */
    private fun process() = lockedProcess().apply { unlock() }

    /** The alarms as a process started before the phone's first unlock has them. */
    private fun lockedProcess() = Alarms(rig.context, now = { now })

    private fun Alarms.unlock() =
        connect(
            AlarmSources(
                table,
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
                    table.setOn(id, false)
                    table.setOn(id, true)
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

    /** Its snooze rings all the same, as Try it does, and what the user saved stays. */
    @Test
    fun anAlarmSavedWhileItRingsIsStillSnoozed() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val id = save(alarm())
        ringAtSeven()
        save(alarm().copy(id = id, hour = 9))

        alarms.snooze()

        val until = seven.plusMinutes(10).atZone(zone).toInstant()
        val set = shadowOf(rig.context.getSystemService(AlarmManager::class.java)).scheduledAlarms
        assertTrue(set.any { it.triggerAtMs == until.toEpochMilli() })
        ends()
        assertEquals(9, stored().hour)
        assertNull(stored().snoozedUntil)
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
        runBlocking { table.delete(id) }
        rig.runUntil { plan().times.isEmpty() }
        AlarmStore(rig.context).write(plan)

        now = seven.atZone(zone).toInstant()
        alarms.ring(null)
        assertNotNull(plan().guard)
        rig.runUntil { plan().guard == null }

        assertNull(alarms.ringing.value)
    }

    /** Try it rings an alarm that is not saved, and leaves nothing behind. */
    @Test
    fun tryItKeepsNothing() {
        now += Duration.ofMinutes(1)
        alarms.ringTrial(alarm())
        rings()
        assertTrue(alarms.ringing.value!!.trial)
        assertNull(plan().guard)
        alarms.stop()
        ends()
        assertEquals(emptyList<Alarm>(), table.current.value)
    }
}

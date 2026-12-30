package com.celsoazevedo.radiohz.data

import android.database.sqlite.SQLiteConstraintException
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.db.IcecastEntryEntity
import com.celsoazevedo.radiohz.data.db.StationEditEntity
import com.celsoazevedo.radiohz.data.db.StoredSource
import com.celsoazevedo.radiohz.data.image.OwnLogos
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.data.model.StationAlarm
import java.time.DayOfWeek
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/** docs/data.md, alarms: the user's alarms, in the database. */
@RunWith(AndroidJUnit4::class)
class RoomAlarmRepositoryTest {
    @get:Rule val folder = TemporaryFolder()

    private val database = inMemoryDatabase()
    private val time = TestTime()
    private var inUse: String? = null
    private val stations = database.stationDao()
    private val repository = RoomAlarmRepository(database, { inUse }) { time.now }

    @After fun close() = database.close()

    /** Every choice comes back as it was saved, by time of day, then as added. */
    @Test
    fun alarmsComeBackAsSavedByTimeThenAsAdded() = runTest {
        store(1, 2)
        val late = alarm(1, hour = 22, minute = 5)
        val every =
            alarm(2)
                .copy(
                    days = setOf(DayOfWeek.MONDAY, DayOfWeek.SUNDAY),
                    on = false,
                    riseSeconds = 300,
                    snoozeMinutes = 20,
                    snoozeLimit = 3,
                    playMinutes = null,
                    vibrate = true,
                )
        val ids = listOf(late, every, alarm(1)).map { repository.save(it) }

        assertEquals(
            listOf(every.copy(id = ids[1]), alarm(1).copy(id = ids[2]), late.copy(id = ids[0])),
            stored(),
        )
        assertEquals("Station 2", repository.alarm(ids[1])?.station?.name)
    }

    @Test
    fun aSaveReplacesTheAlarmEndsItsSnoozeAndMakesItTheLastSaved() = runTest {
        store(1, 2)
        val first = repository.save(alarm(1))
        time.advance(Duration.ofMinutes(1))
        val second = repository.save(alarm(2))
        assertEquals(second, repository.savedLast()?.id)
        repository.snoozed(checkNotNull(repository.alarm(first)).alarm, time.now)
        time.advance(Duration.ofMinutes(1))

        val snoozed = checkNotNull(repository.alarm(first)).alarm
        assertEquals(first, repository.save(snoozed.copy(stationId = testStationId(2), hour = 9)))

        val saved = alarm(2, hour = 9).copy(id = first)
        assertEquals(saved, repository.alarm(first)?.alarm?.asChosen())
        assertEquals(saved, repository.savedLast()?.asChosen())
        // Nothing else needs the station it had.
        assertNull(stations.stationEntity(testStationId(1)))
    }

    /** A station that is not stored cannot be saved: the save fails, and nothing is kept. */
    @Test
    fun anAlarmOfAStationNotStoredFails() = runTest {
        val failure = runCatching { repository.save(alarm(1)) }.exceptionOrNull()

        assertTrue("$failure", failure is SQLiteConstraintException)
        assertEquals(emptyList<Alarm>(), stored())
    }

    @Test
    fun snoozesAreCountedUntilTheAlarmHasRung() = runTest {
        store(1)
        val once = repository.save(alarm(1))
        val weekly = repository.save(alarm(1).copy(days = setOf(DayOfWeek.FRIDAY)))
        for (id in listOf(once, weekly)) {
            val rang = checkNotNull(repository.alarm(id)).alarm
            assertTrue(repository.snoozed(rang, time.now))
            assertTrue(repository.snoozed(rang, time.now.plusSeconds(600)))
            val snoozed = checkNotNull(repository.alarm(id)).alarm
            assertTrue(snoozed.on)
            assertEquals(2, snoozed.snoozes)
            assertEquals(time.now.plusSeconds(600), snoozed.snoozedUntil)

            assertTrue(repository.rang(rang))
        }

        assertEquals(
            alarm(1).copy(id = once, on = false),
            repository.alarm(once)?.alarm?.asChosen(),
        )
        assertEquals(
            alarm(1).copy(id = weekly, days = setOf(DayOfWeek.FRIDAY)),
            repository.alarm(weekly)?.alarm?.asChosen(),
        )
    }

    /** What became of an alarm as it rang does not touch what the user did with it since. */
    @Test
    fun anAlarmSavedOrTurnedOffSinceItRangStaysAsTheUserHasIt() = runTest {
        store(1)
        val id = repository.save(alarm(1))
        val rang = checkNotNull(repository.alarm(id)).alarm
        suspend fun staysAs(alarm: Alarm) {
            assertFalse(repository.snoozed(rang, time.now))
            assertFalse(repository.rang(rang))
            assertEquals(alarm, repository.alarm(id)?.alarm)
        }

        repository.setOn(listOf(id), false)
        staysAs(rang.copy(on = false))
        time.advance(Duration.ofMinutes(1))
        repository.save(rang)
        staysAs(rang.copy(savedAt = time.now))
        repository.delete(listOf(id))
        assertFalse(repository.rang(rang))
    }

    /** Turning it on counts as saving it; a snooze, its end and turning it off do not. */
    @Test
    fun anAlarmKeepsWhenItWasSavedOrTurnedOnLast() = runTest {
        store(1)
        val id = repository.save(alarm(1))
        val saved = time.now
        val rang = checkNotNull(repository.alarm(id)).alarm
        suspend fun savedAt() = repository.alarm(id)?.alarm?.savedAt
        assertEquals(saved, savedAt())

        time.advance(Duration.ofMinutes(1))
        repository.snoozed(rang, time.now)
        repository.rang(rang)
        repository.setOn(listOf(id), false)
        assertEquals(saved, savedAt())

        repository.setOn(listOf(id), true)
        assertEquals(time.now, savedAt())
        repository.restore(repository.delete(listOf(id)))
        assertEquals(time.now, savedAt())
    }

    /** Each starts from what the one before it stored, however close they come. */
    @Test
    fun changesMadeAtTheSameTimeAreAllKept() = runTest {
        store(1)
        val id = repository.save(alarm(1))

        val days =
            DayOfWeek.entries.map { day ->
                async(Dispatchers.IO) { repository.change(id) { it.copy(days = it.days + day) } }
            }
        val snooze = async(Dispatchers.IO) { repository.change(id) { it.copy(snoozeMinutes = 5) } }
        val time = async(Dispatchers.IO) { repository.setTime(id, hour = 9, minute = 15) }
        (days + snooze + time).awaitAll()

        assertEquals(
            listOf(
                alarm(1, hour = 9, minute = 15)
                    .copy(id = id, days = DayOfWeek.entries.toSet(), snoozeMinutes = 5),
            ),
            stored(),
        )
    }

    /** A tap on a day must not turn off an alarm that is snoozed, nor make it the last saved. */
    @Test
    fun aChangeOfAChoiceKeepsTheSnoozeAndDoesNotCountAsASave() = runTest {
        store(1, 2)
        val id = repository.save(alarm(1))
        time.advance(Duration.ofMinutes(1))
        val last = repository.save(alarm(1).copy(on = false))
        repository.snoozed(checkNotNull(repository.alarm(id)).alarm, time.now.plusSeconds(600))
        val snoozed = checkNotNull(repository.alarm(id)).alarm
        time.advance(Duration.ofMinutes(1))
        val change = { it: Alarm ->
            it.copy(
                stationId = testStationId(2),
                days = setOf(DayOfWeek.MONDAY),
                riseSeconds = 0,
                snoozeMinutes = 5,
                snoozeLimit = 3,
                playMinutes = null,
                vibrate = true,
            )
        }

        repository.change(id, change)
        repository.change(last) { it.copy(vibrate = true) }

        assertEquals(change(snoozed), repository.alarm(id)?.alarm)
        assertEquals(false, repository.alarm(last)?.alarm?.on)
        assertEquals(last, repository.savedLast()?.id)
    }

    @Test
    fun aNewTimeTurnsTheAlarmOnEndsItsSnoozeAndMakesItTheLastSaved() = runTest {
        store(1)
        val id = repository.save(alarm(1).copy(days = setOf(DayOfWeek.MONDAY)))
        repository.save(alarm(1))
        val rang = checkNotNull(repository.alarm(id)).alarm
        repository.snoozed(rang, time.now.plusSeconds(600))
        time.advance(Duration.ofMinutes(1))

        val set = repository.setTime(id, hour = 6, minute = 5)

        assertEquals(rang.copy(hour = 6, minute = 5, savedAt = time.now), set)
        assertEquals(set, repository.alarm(id)?.alarm)
        assertEquals(id, repository.savedLast()?.id)

        repository.setOn(listOf(id), false)
        assertEquals(true, repository.setTime(id, hour = 6, minute = 6)?.on)
    }

    /** As it rings, its days as they are by the end say whether it is over for good. */
    @Test
    fun anAlarmWhoseDaysChangedSinceItRangEndsByThoseItHas() = runTest {
        store(1)
        val weekly = repository.save(alarm(1).copy(days = setOf(DayOfWeek.FRIDAY)))
        val once = repository.save(alarm(1))
        val (rangWeekly, rangOnce) =
            listOf(weekly, once).map { checkNotNull(repository.alarm(it)).alarm }

        repository.change(weekly) { it.copy(days = emptySet()) }
        repository.change(once) { it.copy(days = setOf(DayOfWeek.FRIDAY)) }

        assertTrue(repository.snoozed(rangWeekly, time.now))
        assertTrue(repository.rang(rangWeekly))
        assertTrue(repository.rang(rangOnce))
        assertEquals(false, repository.alarm(weekly)?.alarm?.on)
        assertEquals(true, repository.alarm(once)?.alarm?.on)
    }

    /** One deleted as its card was tapped is not brought back. */
    @Test
    fun aChangeOfAnAlarmThatHasGoneDoesNothing() = runTest {
        store(1)
        val id = repository.save(alarm(1))
        repository.delete(listOf(id))

        repository.change(id) { it.copy(vibrate = true) }

        assertNull(repository.setTime(id, hour = 9, minute = 0))
        assertEquals(emptyList<Alarm>(), stored())
    }

    /** Undo puts back the alarm and its station's row, as its source had it, not as edited. */
    @Test
    fun aDeletedAlarmTakesItsUnusedStationAndUndoPutsBothBack() = runTest {
        store(1)
        stations.upsertEdit(StationEditEntity(testStationId(1), "Mine", null, null))
        val id = repository.save(alarm(1))
        repository.snoozed(checkNotNull(repository.alarm(id)).alarm, time.now)
        val before = repository.alarm(id)

        val deleted = repository.delete(listOf(id))
        assertEquals(listOf(before), deleted)
        assertEquals(emptyList<StationAlarm>(), repository.delete(listOf(id)))
        stations.deleteEdit(testStationId(1))
        stations.deleteUnusedStations(null)
        assertNull(stations.stationEntity(testStationId(1)))
        repository.restore(deleted)

        assertEquals(before?.alarm, repository.alarm(id)?.alarm)
        assertEquals(stationRow(1), stations.stationEntity(testStationId(1)))
        // The ID of an alarm deleted for good is never given to another.
        repository.delete(listOf(id))
        store(1)
        assertTrue(repository.save(alarm(1)) > id)
    }

    /** Several go and come back in one change of the list, also when they share a station. */
    @OptIn(ExperimentalCoroutinesApi::class) // UnconfinedTestDispatcher.
    @Test
    fun alarmsChangeTogether() = runTest {
        store(1, 2)
        val ids = listOf(1, 1, 2).map { repository.save(alarm(it)) }
        val before = repository.alarms.first()
        // Filled on Room's thread, and read here while it may still be.
        val lists = CopyOnWriteArrayList<List<Long>>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            repository.alarms.collect { all -> lists += all.map { it.alarm.id } }
        }

        val deleted = repository.delete(ids + 99L)
        assertEquals(ids, deleted.map { it.alarm.id })
        assertNull(stations.stationEntity(testStationId(1)))
        repository.restore(deleted)
        assertEquals(before, repository.alarms.first())

        repository.setOn(ids.take(2), false)
        assertEquals(listOf(false, false, true), repository.alarms.first().map { it.alarm.on })
        assertTrue("$lists", lists.all { it.isEmpty() || it.size == 3 })
    }

    @Test
    fun anAlarmsStationIsSparedOnOrOffAndTheStationInUseWhenItGoes() = runTest {
        store(1, 2)
        val id = repository.save(alarm(1).copy(on = false))

        stations.deleteUnusedStations(null)
        assertNotNull(stations.stationEntity(testStationId(1)))
        assertNull(stations.stationEntity(testStationId(2)))

        inUse = testStationId(1)
        repository.delete(listOf(id))
        assertNotNull(stations.stationEntity(testStationId(1)))
    }

    @Test
    fun anIcecastEntryIsCopiedIntoTheStations() = runTest {
        database
            .icecastDao()
            .insertEntries(
                listOf(
                    IcecastEntryEntity(
                        0,
                        testStationId(9),
                        "Night Owl",
                        "https://owl.example/live",
                        "talk",
                        "MP3",
                        64,
                    ),
                ),
            )

        repository.save(alarm(9))

        assertEquals(StoredSource.ICECAST, stations.stationEntity(testStationId(9))?.source)
    }

    /** docs/data.md, sources: deleting a station the user added deletes its alarms with it. */
    @Test
    fun aStationTheUserAddedTakesItsAlarmsWithIt() = runTest {
        store(1)
        val own =
            RoomOwnStationRepository(
                database,
                OwnLogos({ folder.root.resolve("own_logos") }),
                { time.now },
                stationInUse = { inUse },
            )
        val id = own.add("Mine", "https://mine.example/live", "", "")
        repository.save(Alarm(stationId = id, hour = 6, minute = 0))
        val kept = repository.save(alarm(1))

        assertTrue(own.delete(id))

        assertNull(stations.stationEntity(id))
        assertEquals(listOf(kept), stored().map { it.id })
    }

    private suspend fun store(vararg stationNumbers: Int) =
        stations.upsert(stationNumbers.map { stationRow(it) })

    private suspend fun stored() = repository.alarms.first().map { it.alarm.asChosen() }

    /** Without when it was saved. */
    private fun Alarm.asChosen() = copy(savedAt = null)

    private fun alarm(station: Int, hour: Int = 7, minute: Int = 30) =
        Alarm(stationId = testStationId(station), hour = hour, minute = minute)
}

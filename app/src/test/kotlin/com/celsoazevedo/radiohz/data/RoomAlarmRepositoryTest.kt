package com.celsoazevedo.radiohz.data

import android.database.sqlite.SQLiteConstraintException
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.db.IcecastEntryEntity
import com.celsoazevedo.radiohz.data.db.StationEditEntity
import com.celsoazevedo.radiohz.data.db.StoredSource
import com.celsoazevedo.radiohz.data.image.OwnLogos
import com.celsoazevedo.radiohz.data.model.Alarm
import java.time.DayOfWeek
import java.time.Duration
import kotlinx.coroutines.flow.first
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

        repository.setOn(id, false)
        staysAs(rang.copy(on = false))
        time.advance(Duration.ofMinutes(1))
        repository.save(rang)
        staysAs(rang.copy(savedAt = time.now))
        repository.delete(id)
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
        repository.setOn(id, false)
        assertEquals(saved, savedAt())

        repository.setOn(id, true)
        assertEquals(time.now, savedAt())
        repository.restore(checkNotNull(repository.delete(id)))
        assertEquals(time.now, savedAt())
    }

    /** Undo puts back the alarm and its station's row, as its source had it, not as edited. */
    @Test
    fun aDeletedAlarmTakesItsUnusedStationAndUndoPutsBothBack() = runTest {
        store(1)
        stations.upsertEdit(StationEditEntity(testStationId(1), "Mine", null, null))
        val id = repository.save(alarm(1))
        repository.snoozed(checkNotNull(repository.alarm(id)).alarm, time.now)
        val before = repository.alarm(id)

        val deleted = checkNotNull(repository.delete(id))
        assertEquals(before, deleted)
        assertNull(repository.delete(id))
        stations.deleteEdit(testStationId(1))
        stations.deleteUnusedStations(null)
        assertNull(stations.stationEntity(testStationId(1)))
        repository.restore(deleted)

        assertEquals(before?.alarm, repository.alarm(id)?.alarm)
        assertEquals(stationRow(1), stations.stationEntity(testStationId(1)))
        // The ID of an alarm deleted for good is never given to another.
        repository.delete(id)
        store(1)
        assertTrue(repository.save(alarm(1)) > id)
    }

    @Test
    fun anAlarmsStationIsSparedOnOrOffAndTheStationInUseWhenItGoes() = runTest {
        store(1, 2)
        val id = repository.save(alarm(1).copy(on = false))

        stations.deleteUnusedStations(null)
        assertNotNull(stations.stationEntity(testStationId(1)))
        assertNull(stations.stationEntity(testStationId(2)))

        inUse = testStationId(1)
        repository.delete(id)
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

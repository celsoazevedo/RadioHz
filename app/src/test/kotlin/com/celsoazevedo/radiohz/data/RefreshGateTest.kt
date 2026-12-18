package com.celsoazevedo.radiohz.data

import android.database.sqlite.SQLiteFullException
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.api.OfflineException
import com.celsoazevedo.radiohz.data.db.RefreshFailureEntity
import com.celsoazevedo.radiohz.testing.DamagedTables
import java.io.IOException
import java.time.Duration
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/data.md, refreshing and numbers: freshness, back-off and the user's Retry; and the Icecast
 * directory's back-off, which is longer and kept across processes.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class RefreshGateTest {
    private val time = TestTime()
    private val gate = RefreshGate { time.now }
    private val damaged = DamagedTables()
    private val database = inMemoryDatabase(damaged = damaged)

    /** The app's gate, which keeps the Icecast directory's back-off in [database]. */
    private val keeping = keepingGate()
    private var fetches = 0
    private var fresh = false

    @After
    fun close() {
        database.close()
    }

    /** A gate as a new process builds it, on the same database. */
    private fun keepingGate() =
        RefreshGate(RoomIcecastRepository.keptBackOffs(database.referenceDao())) { time.now }

    private suspend fun run(
        trigger: Trigger = Trigger.Automatic,
        fail: IOException? = null,
        on: RefreshGate = gate,
        name: String = NAME,
    ) =
        on.run(name, trigger, isFresh = { fresh }) {
            fetches++
            if (fail != null) throw fail
        }

    private suspend fun kept(): RefreshFailureEntity? =
        database.referenceDao().refreshFailure(ICECAST)

    @Test
    fun anAutomaticRefreshOfSomethingFreshFetchesNothing() = runTest {
        fresh = true

        assertEquals(Outcome.Fresh, run())
        assertEquals(0, fetches)
    }

    /**
     * docs/data.md, damage to each store: a refresh the device's storage fails, as a full or
     * damaged database does, backs off as a failure of the server does, says it failed, and goes on
     * to fail.
     */
    @Test
    fun aRefreshTheStorageFailsBacksOffAndFails() = runTest {
        val failure = runCatching {
            gate.run(NAME, Trigger.Automatic, isFresh = { false }) {
                fetches++
                throw SQLiteFullException()
            }
        }
            .exceptionOrNull()

        assertTrue("$failure", failure is SQLiteFullException)
        assertEquals(RefreshStatus.Failed, gate.status(NAME).value)
        time.advance(Duration.ofSeconds(30))
        assertEquals("Backing off", Outcome.Failed, run())
        assertEquals(1, fetches)
    }

    @Test
    fun theBackOffStartsAtOneMinuteAndDoublesUpToOneHour() = runTest {
        assertBacksOff(gate, NAME, HOUR_WAITS)
    }

    /**
     * The Icecast directory's list backs off from a minute, doubling up to a day; a list of
     * radio-browser's beside it in the same gate still stops at an hour.
     */
    @Test
    fun theIcecastBackOffDoublesUpToADayAndAListStaysAtAnHour() = runTest {
        val waits =
            listOf(1L, 2, 4, 8, 16, 32, 64, 128, 256, 512, 1024, 1440, 1440)
                .map(Duration::ofMinutes)

        assertBacksOff(keeping, ICECAST, waits)
        assertBacksOff(keeping, NAME, HOUR_WAITS)
    }

    /**
     * A new process, as after Android ended the app, waits out the Icecast back-off that runs, and
     * goes on doubling it; a list of radio-browser's starts again from nothing.
     */
    @Test
    fun aNewProcessWaitsOutTheIcecastBackOff() = runTest {
        run(fail = IOException(), on = keeping, name = ICECAST)
        time.advance(FIRST_BACK_OFF)
        run(fail = IOException(), on = keeping, name = ICECAST)
        run(fail = IOException(), on = keeping)
        assertEquals(RefreshFailureEntity(ICECAST, 2, time.now), kept())
        assertNull(database.referenceDao().refreshFailure(NAME))

        val next = keepingGate()
        assertFalse(next.isBackingOff(NAME))
        time.advance(Duration.ofMinutes(2).minusSeconds(1))
        assertEquals(Outcome.Failed, run(on = next, name = ICECAST))
        assertEquals(3, fetches)

        time.advance(Duration.ofSeconds(1))
        assertEquals(Outcome.Failed, run(fail = IOException(), on = next, name = ICECAST))
        assertEquals(4, fetches)
        val third = keepingGate()
        time.advance(Duration.ofMinutes(4).minusSeconds(1))
        assertTrue("The third failure waits 4 minutes", third.isBackingOff(ICECAST))
        time.advance(Duration.ofSeconds(1))
        assertFalse(third.isBackingOff(ICECAST))
    }

    /** A success, automatic or the user's Update, ends the Icecast back-off where it is kept. */
    @Test
    fun aSuccessClearsTheKeptIcecastBackOff() = runTest {
        run(fail = IOException(), on = keeping, name = ICECAST)
        time.advance(FIRST_BACK_OFF)
        assertEquals(Outcome.Fetched, run(on = keeping, name = ICECAST))
        assertNull(kept())

        run(fail = IOException(), on = keeping, name = ICECAST)
        val next = keepingGate()
        assertEquals(Outcome.Fetched, run(Trigger.Retry, on = next, name = ICECAST))
        assertNull(kept())
        assertFalse(keepingGate().isBackingOff(ICECAST))

        // Starting again from one minute, not two.
        run(fail = IOException(), on = next, name = ICECAST)
        time.advance(FIRST_BACK_OFF)
        assertFalse(keepingGate().isBackingOff(ICECAST))
    }

    /** An Icecast failure kept at a time ahead of the clock holds nothing back (docs/data.md). */
    @Test
    fun aKeptIcecastFailureAheadOfTheClockHoldsNothingBack() = runTest {
        run(fail = IOException(), on = keeping, name = ICECAST)
        time.advance(Duration.ofHours(-1))

        val next = keepingGate()
        assertFalse(next.isBackingOff(ICECAST))
        assertEquals(Outcome.Fetched, run(on = next, name = ICECAST))
    }

    /** Ending the back-off, as switching the directory off does, ends it where it is kept too. */
    @Test
    fun endingTheIcecastBackOffClearsItWhereItIsKept() = runTest {
        run(fail = IOException(), on = keeping, name = ICECAST)

        keeping.endBackOff(ICECAST)

        assertFalse(keeping.isBackingOff(ICECAST))
        assertNull(kept())
        assertFalse(keepingGate().isBackingOff(ICECAST))
    }

    /** Being offline, and a failed Update, start no Icecast back-off, in memory or kept. */
    @Test
    fun offlineAndAFailedRetryKeepNoIcecastBackOff() = runTest {
        run(fail = OfflineException(), on = keeping, name = ICECAST)
        run(Trigger.Retry, fail = IOException(), on = keeping, name = ICECAST)

        assertFalse(keeping.isBackingOff(ICECAST))
        assertNull(kept())
    }

    /**
     * docs/data.md, damage to each store: storage that cannot keep the Icecast failures does not
     * fail the refresh further: it fails as the server failed it, and backs off in this process.
     */
    @Test
    fun anIcecastBackOffTheStorageCannotKeepHoldsInMemory() = runTest {
        assertFalse(keeping.isBackingOff(ICECAST))
        damaged.damage("refresh_failures")

        assertEquals(Outcome.Failed, run(fail = IOException(), on = keeping, name = ICECAST))

        assertTrue(keeping.isBackingOff(ICECAST))
    }

    /**
     * docs/data.md, damage to each store: storage that cannot say whether the Icecast list backs
     * off fails the automatic update before it runs, as storage that cannot say whether the list is
     * fresh does; the user's Update still runs.
     */
    @Test
    fun anIcecastBackOffTheStorageCannotReadFetchesNothing() = runTest {
        damaged.damage("refresh_failures")

        val failure = runCatching { run(on = keeping, name = ICECAST) }.exceptionOrNull()

        assertTrue("$failure", failure != null && isStorageFailure(failure))
        assertEquals(0, fetches)
        assertEquals(Outcome.Fetched, run(Trigger.Retry, on = keeping, name = ICECAST))
    }

    private suspend fun assertBacksOff(on: RefreshGate, name: String, waits: List<Duration>) {
        for (wait in waits) {
            assertEquals(Outcome.Failed, run(fail = IOException(), on = on, name = name))
            val before = fetches

            time.advance(wait.minusSeconds(1))
            assertEquals("$name backing off for $wait", Outcome.Failed, run(on = on, name = name))
            assertEquals(before, fetches)

            time.advance(Duration.ofSeconds(1))
            assertFalse(on.isBackingOff(name))
        }
    }

    @Test
    fun aSuccessEndsTheBackOff() = runTest {
        run(fail = IOException())
        time.advance(FIRST_BACK_OFF)
        assertEquals(Outcome.Fetched, run())

        run(fail = IOException())

        // Starting again from one minute, not two.
        time.advance(FIRST_BACK_OFF)
        assertFalse(gate.isBackingOff(NAME))
    }

    @Test
    fun beingOfflineIsNotAServerFailureAndStartsNoBackOff() = runTest {
        assertEquals(Outcome.Failed, run(fail = OfflineException()))

        assertFalse(gate.isBackingOff(NAME))
        assertEquals(RefreshStatus.Failed, gate.status(NAME).value)
    }

    @Test
    fun theBackOffAppliesOnlyToAutomaticRefreshesNotToRetry() = runTest {
        run(fail = IOException())

        assertEquals(Outcome.Fetched, run(Trigger.Retry))
    }

    @Test
    fun aFailedRetryStartsNoBackOff() = runTest {
        run(Trigger.Retry, fail = IOException())

        assertFalse(gate.isBackingOff(NAME))
    }

    @Test
    fun retryRunsAtMostOnceEveryThirtySeconds() = runTest {
        assertEquals(Outcome.Fetched, run(Trigger.Retry))
        time.advance(Duration.ofSeconds(29))
        assertEquals(Outcome.Failed, run(Trigger.Retry))
        assertEquals(1, fetches)

        time.advance(Duration.ofSeconds(1))
        assertEquals(Outcome.Fetched, run(Trigger.Retry))
        assertEquals(2, fetches)
    }

    /**
     * A retry dated ahead of the clock, as after the clock was set back, is not inside the 30
     * seconds: the next retry runs at once (docs/data.md, times).
     */
    @Test
    fun aRetryAheadOfTheClockDoesNotHoldBackTheNext() = runTest {
        for (setBack in listOf(Duration.ofHours(1), Duration.ofDays(1))) {
            time.advance(Duration.ofDays(2))
            assertEquals(Outcome.Fetched, run(Trigger.Retry))
            time.advance(setBack.negated())

            assertEquals(
                "Retry after the clock went back $setBack",
                Outcome.Fetched,
                run(Trigger.Retry),
            )
        }
    }

    /**
     * A failure dated ahead of the clock, as after the clock was set back, is not inside its
     * back-off: the next automatic refresh runs at once (docs/data.md, times).
     */
    @Test
    fun aFailureAheadOfTheClockDoesNotBackOff() = runTest {
        for (setBack in listOf(Duration.ofHours(1), Duration.ofDays(1))) {
            time.advance(Duration.ofDays(2))
            assertEquals(Outcome.Failed, run(fail = IOException()))
            time.advance(setBack.negated())

            assertFalse("Backing off after the clock went back $setBack", gate.isBackingOff(NAME))
            assertEquals(Outcome.Fetched, run())
        }
    }

    @Test
    fun theRetryLimitIsPerName() = runTest {
        assertTrue(gate.tryRetry("a"))
        assertTrue(gate.tryRetry("b"))
        assertFalse(gate.tryRetry("a"))
    }

    @Test
    fun theBackOffIsPerName() = runTest {
        run(fail = IOException())

        assertFalse(gate.isBackingOff("other"))
    }

    @Test
    fun theStatusShowsARunningAndAFailedRefresh() = runTest {
        val release = CompletableDeferred<Unit>()
        val running = launch {
            gate.run(NAME, Trigger.Automatic, { false }) {
                release.await()
                throw IOException()
            }
        }
        runCurrent()
        assertEquals(RefreshStatus.Running, gate.status(NAME).value)

        release.complete(Unit)
        running.join()
        assertEquals(RefreshStatus.Failed, gate.status(NAME).value)

        time.advance(FIRST_BACK_OFF)
        run()
        assertEquals(RefreshStatus.Idle, gate.status(NAME).value)
    }

    @Test
    fun aCancelledRefreshPutsTheStatusBack() = runTest {
        run(fail = IOException())
        time.advance(FIRST_BACK_OFF)
        val job = launch {
            gate.run(NAME, Trigger.Automatic, { false }) { CompletableDeferred<Unit>().await() }
        }
        runCurrent()

        job.cancel()
        job.join()

        assertEquals(RefreshStatus.Failed, gate.status(NAME).value)
    }

    /** A refresh another caller has just finished is not repeated. */
    @Test
    fun refreshesOfOneNameRunOneAtATime() = runTest {
        val release = CompletableDeferred<Unit>()
        val first = async {
            gate.run(NAME, Trigger.Automatic, { fresh }) {
                fetches++
                release.await()
                fresh = true
            }
        }
        val second = async { gate.run(NAME, Trigger.Automatic, { fresh }) { fetches++ } }
        runCurrent()

        release.complete(Unit)

        assertEquals(Outcome.Fetched, first.await())
        assertEquals(Outcome.Fresh, second.await())
        assertEquals(1, fetches)
    }

    private companion object {
        const val NAME = "list"
        const val ICECAST = RoomIcecastRepository.REFRESH_NAME
        val HOUR_WAITS = listOf(1L, 2, 4, 8, 16, 32, 60, 60).map(Duration::ofMinutes)
    }
}

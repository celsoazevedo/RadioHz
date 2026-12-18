package com.celsoazevedo.radiohz.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.api.storedKey
import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.testing.backgroundWorkScope
import com.celsoazevedo.radiohz.testing.stopAndJoin
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The rig arranges what a list or the languages show alone (docs/testing.md, the data tests): a
 * refresh that the repository started for an earlier state, still on its way when the test arranges
 * the next, as on a busy machine, runs before or after the arrangement, never between its writes.
 */
@RunWith(AndroidJUnit4::class)
class DataTestRigTest {
    @get:Rule val rig = DataTestRig(recordStatements = true)

    /** Where the refreshes a test starts run. */
    private val work = backgroundWorkScope()

    private val started = AtomicBoolean()

    /** Whether the refresh started between the rig's writes got its turn at the gate there. */
    private val gotItsTurn = AtomicBoolean()

    @After
    fun stopWork() {
        work.stopAndJoin()
    }

    @Test
    fun aRefreshOfTheLanguagesNeverRunsBetweenTheRigsWrites() = runTest {
        val languages = listOf(Language("pt", "portuguese"))
        rig.givenLanguages(ListState.Showing(languages))

        // After the rig deletes the languages and before it inserts them again.
        startRefreshAt("languages", { it == DELETE_LANGUAGES_TIME }) {
            rig.references.retryLanguages()
        }
        rig.givenLanguages(ListState.Showing(languages, refreshFailed = true))

        assertTrue("No statement started the refresh", started.get())
        assertFalse("A refresh ran between the rig's writes", gotItsTurn.get())
        rig.references.languages.firstWithin("The languages are not as arranged") {
            it == ListState.Showing(languages, refreshFailed = true)
        }
    }

    @Test
    fun aRefreshOfAListNeverRunsBetweenTheRigsWrites() = runTest {
        val list = ListKey.Genre("jazz")
        val rows = listOf(stationRow(1).toModel(), stationRow(2).toModel())
        rig.givenList(list, ListState.Showing(rows))

        // After the rig deletes the list and before it inserts it again: its first statement is
        // the delete, and each of the rest is in a transaction, which waits for the refresh's.
        startRefreshAt(
            storedKey(list),
            { it.startsWith(DELETE_LIST) },
            landsOnceGone = "SELECT id FROM lists WHERE key = '${storedKey(list)}'",
        ) {
            rig.stations.retry(list)
        }
        rig.givenList(list, ListState.Showing(rows, refreshFailed = true))

        assertTrue("No statement started the refresh", started.get())
        assertFalse("A refresh ran between the rig's writes", gotItsTurn.get())
        rig.stations.section(list).firstWithin("The list is not as arranged") {
            it == ListState.Showing(rows, refreshFailed = true)
        }
    }

    /**
     * Starts [refresh] of [name] in the background just before the first statement that [at] picks
     * is sent, on the thread that sends it, as a refresh an earlier state started may get its turn
     * at any moment on a busy machine. If it has to wait for its turn at the gate, the statement
     * goes on at once. If it gets its turn, the statement waits until the refresh has ended, or,
     * given [landsOnceGone], until it is about to begin its transaction, which then waits until
     * that query finds nothing, and so lands after the statement.
     */
    private fun startRefreshAt(
        name: String,
        at: (String) -> Boolean,
        landsOnceGone: String? = null,
        refresh: suspend () -> Unit,
    ) {
        val inRefresh = ThreadLocal<Boolean>()
        val requestsBefore = rig.server.server.requestCount
        val atTransaction = CountDownLatch(1)
        val holdTransaction = AtomicBoolean()
        rig.beforeStatement = { sql ->
            if (inRefresh.get() == true) {
                // Its first transaction after its request is the one that stores what it fetched.
                if (
                    landsOnceGone != null &&
                        sql.startsWith("BEGIN") &&
                        rig.server.server.requestCount > requestsBefore &&
                        holdTransaction.compareAndSet(true, false)
                ) {
                    atTransaction.countDown()
                    waitUntilNothingFound(landsOnceGone)
                }
            } else if (at(sql) && started.compareAndSet(false, true)) {
                holdTransaction.set(landsOnceGone != null)
                val job =
                    work.launch(inRefresh.asContextElement(true), CoroutineStart.UNDISPATCHED) {
                        refresh()
                    }
                gotItsTurn.set(rig.gate.status(name).value == RefreshStatus.Running)
                if (!gotItsTurn.get()) {
                    holdTransaction.set(false)
                } else if (landsOnceGone == null) {
                    runBlocking { withTimeoutOrNull(10.seconds) { job.join() } }
                } else {
                    atTransaction.await(10, TimeUnit.SECONDS)
                }
            }
        }
    }

    private fun waitUntilNothingFound(query: String) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (System.nanoTime() < deadline) {
            val found = rig.database.openHelper.readableDatabase.query(query).use { it.count > 0 }
            if (!found) return
            Thread.sleep(1)
        }
    }

    private companion object {
        /** Statements only the rig sends, never a repository. */
        const val DELETE_LANGUAGES_TIME = "DELETE FROM refresh_times WHERE name = 'languages'"
        const val DELETE_LIST = "DELETE FROM lists WHERE id = "
    }
}

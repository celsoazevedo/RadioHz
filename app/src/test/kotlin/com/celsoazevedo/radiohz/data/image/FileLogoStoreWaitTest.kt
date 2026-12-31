package com.celsoazevedo.radiohz.data.image

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.testing.backgroundWorkScope
import com.celsoazevedo.radiohz.testing.stopAndJoin
import com.celsoazevedo.radiohz.testing.testHttpClientFactory
import java.io.File
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Call
import okhttp3.EventListener
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/**
 * The wait before a logo's download (docs/data.md, logos), on virtual time: the store and the
 * database run on the test's dispatcher, so everything up to the HTTP call happens at a known
 * virtual time. Calls are counted as OkHttp starts them, which it does inside `enqueue`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class FileLogoStoreWaitTest {
    @get:Rule val temporary = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val server = MockWebServer()
    private val dispatcher = StandardTestDispatcher()
    private val database =
        Room.inMemoryDatabaseBuilder(context, RadioHzDatabase::class.java)
            .setQueryCoroutineContext(dispatcher)
            .build()
    private val dao = database.logoDao()
    private val time = Instant.parse("2026-12-06T10:00:00Z")
    private val calls = AtomicInteger()

    /** The virtual time each call started at, in milliseconds. */
    private val callTimes = CopyOnWriteArrayList<Long>()

    /**
     * The path each call asks for, in the order they start. The server may see two calls the other
     * way round: the virtual time between them passes while the first is still on its way.
     */
    private val callPaths = CopyOnWriteArrayList<String>()
    private val scope = backgroundWorkScope()
    private lateinit var store: FileLogoStore

    @Before
    fun setUp() {
        server.start()
        val client =
            testHttpClientFactory()
                .logoClient()
                .newBuilder()
                .eventListener(
                    object : EventListener() {
                        override fun callStart(call: Call) {
                            calls.incrementAndGet()
                            callTimes += dispatcher.scheduler.currentTime
                            callPaths += call.request().url.encodedPath
                        }
                    },
                )
                .build()
        store =
            FileLogoStore(
                context,
                dao,
                client,
                folder = { File(temporary.root, "logos") },
                isOnline = { true },
                scope = scope,
                now = { time },
                dispatcher = dispatcher,
                turns = SongArtworkTurns(timeSource = dispatcher.scheduler.timeSource),
            )
    }

    @After
    fun tearDown() {
        scope.stopAndJoin()
        server.close()
        database.close()
    }

    @Test
    fun aRequestThatLeavesWithinTheWaitSendsNothing() =
        runTest(dispatcher) {
            server.enqueue(image())
            val address = server.url("/logo.png").toString()
            val request = launch { store.logo(address) }

            advanceTimeBy(LOGO_WAIT - 1.milliseconds)
            runCurrent()
            request.cancel()
            advanceUntilIdle()

            assertEquals(0, calls.get())
            assertNull(dao.get(address))
            assertEquals(0, server.requestCount)
        }

    /** So a stream that sends one address after another makes the phone ask for few of them. */
    @Test
    fun aSongsArtworkThatChangesWithinTheWaitSendsNothing() =
        runTest(dispatcher) {
            server.enqueue(image())
            for (song in 1..20) {
                val request = launch { store.songArtwork(server.url("/$song.jpg").toString()) }
                advanceTimeBy(LOGO_WAIT - 1.milliseconds)
                runCurrent()
                request.cancel()
                runCurrent()
            }
            assertEquals(0, calls.get())

            val last = async { store.songArtwork(server.url("/last.jpg").toString()) }

            assertNotNull(last.await())
            assertEquals(1, calls.get())
        }

    // The time between two requests for songs' artwork.

    @Test
    fun aSongsArtworkIsAskedForAtTheEarliest5SecondsAfterTheOneBefore() =
        runTest(dispatcher) {
            repeat(3) { server.enqueue(image()) }

            for (song in 1..2) assertNotNull(store.songArtwork(song(song)))
            advanceTimeBy(60.seconds)
            assertNotNull(store.songArtwork(song(3)))

            // The first after the wait, the second 5 seconds after it, the third after the wait.
            assertEquals(listOf(300L, 5300L, 65_600L), callTimes)
            assertEquals(5.seconds, SONG_ARTWORK_GAP)
        }

    /** As with an address that a stream replaces while it waits: the song on air's is next. */
    @Test
    fun ofTheSongsArtworkThatWaitsTheNewestIsAskedForFirst() =
        runTest(dispatcher) {
            repeat(3) { server.enqueue(image()) }
            assertNotNull(store.songArtwork(song(1)))

            val old = async { store.songArtwork(song(2)) }
            // Asked for so late that its own wait ends after the time between two has passed.
            advanceTimeBy(4900.milliseconds)
            val new = async { store.songArtwork(song(3)) }
            assertNotNull(new.await())
            assertNotNull(old.await())

            assertEquals(listOf("/1.jpg", "/3.jpg", "/2.jpg"), callPaths)
            assertEquals(listOf(300L, 5500L, 10_500L), callTimes)
        }

    @Test
    fun aSongsArtworkReplacedWhileItWaitsForItsTurnIsNeverAskedFor() =
        runTest(dispatcher) {
            repeat(2) { server.enqueue(image()) }
            assertNotNull(store.songArtwork(song(1)))
            for (replaced in 2..4) {
                val request = launch { store.songArtwork(song(replaced)) }
                advanceTimeBy(1.seconds)
                request.cancel()
                runCurrent()
            }

            assertNotNull(store.songArtwork(song(5)))

            assertEquals(listOf(300L, 5300L), callTimes)
        }

    /** The time between two holds back neither a logo nor a picture already in memory. */
    @Test
    fun logosAndSongsArtworkInMemoryWaitForNoTurn() =
        runTest(dispatcher) {
            repeat(2) { server.enqueue(image()) }
            assertNotNull(store.songArtwork(song(1)))

            assertNotNull(store.songArtwork(song(1)))
            assertEquals(300L, testScheduler.currentTime)
            assertNotNull(store.logo(server.url("/logo.png").toString()))

            assertEquals(listOf(300L, 600L), callTimes)
        }

    /**
     * A stream that sends one address after another that gives no picture: nothing of it is kept on
     * the phone, and what is kept in memory is bounded, so that the first is asked for again.
     */
    @Test
    fun songsArtworkThatFailsLeavesNothingOnThePhone() =
        runTest(dispatcher) {
            repeat(FAILURES_REMEMBERED + 2) {
                server.enqueue(MockResponse.Builder().code(404).build())
            }
            val failing = List(FAILURES_REMEMBERED + 1) { song(it) }
            for (address in failing) assertNull(store.songArtwork(address))
            assertEquals(failing.size, calls.get())

            assertNull("Remembered", store.songArtwork(failing.last()))
            assertEquals(failing.size, calls.get())
            assertNull("The oldest is not", store.songArtwork(failing.first()))
            assertEquals(failing.size + 1, calls.get())

            assertTrue(dao.clearable().isEmpty())
            assertTrue(File(temporary.root, "logos").list().isNullOrEmpty())
        }

    @Test
    fun aRequestThatStaysMakesOneCallOnceTheWaitIsOver() =
        runTest(dispatcher) {
            server.enqueue(image())
            val request = async { store.logo(server.url("/logo.png").toString()) }

            advanceTimeBy(LOGO_WAIT - 1.milliseconds)
            runCurrent()
            assertEquals("No call within the wait", 0, calls.get())
            advanceTimeBy(1.milliseconds)
            runCurrent()
            assertEquals("The call starts as the wait ends", 1, calls.get())

            assertNotNull(request.await())
            assertEquals(1, calls.get())
            assertEquals(1, server.requestCount)
        }

    @Test
    fun aStoredLogoAndARecentFailureAreAnsweredWithoutWaiting() =
        runTest(dispatcher) {
            val stored = server.url("/stored.png").toString()
            val webp = shrinkLogo(TestImages.png(16, 16))
            store.fileFor(stored).writeBytes(webp)
            // Stored now, by the store's clock: not yet to be fetched again.
            store.fileFor(stored).setLastModified(time.toEpochMilli())
            dao.upsert(LogoEntity(stored, webp.size.toLong(), usedAt = time, failedAt = null))
            val failed = server.url("/failed.png").toString()
            dao.upsert(LogoEntity(failed, bytes = 0, usedAt = time, failedAt = time))

            assertArrayEquals(webp, store.logo(stored))
            assertNull(store.logo(failed))

            assertEquals("No virtual time passed", 0L, testScheduler.currentTime)
            assertEquals(0, calls.get())
        }

    private fun song(number: Int) = server.url("/$number.jpg").toString()

    private fun image() =
        MockResponse.Builder()
            .setHeader("Content-Type", "image/png")
            .body(Buffer().write(TestImages.png(8, 8)))
            .build()
}

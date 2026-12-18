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
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds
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
            dao.upsert(LogoEntity(stored, webp.size.toLong(), usedAt = time, failedAt = null))
            val failed = server.url("/failed.png").toString()
            dao.upsert(LogoEntity(failed, bytes = 0, usedAt = time, failedAt = time))

            assertArrayEquals(webp, store.logo(stored))
            assertNull(store.logo(failed))

            assertEquals("No virtual time passed", 0L, testScheduler.currentTime)
            assertEquals(0, calls.get())
        }

    private fun image() =
        MockResponse.Builder()
            .setHeader("Content-Type", "image/png")
            .body(Buffer().write(TestImages.png(8, 8)))
            .build()
}

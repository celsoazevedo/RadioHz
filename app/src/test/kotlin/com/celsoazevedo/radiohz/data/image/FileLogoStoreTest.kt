package com.celsoazevedo.radiohz.data.image

import android.content.Context
import android.graphics.BitmapFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.decode.DataSource
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.celsoazevedo.radiohz.data.HttpClientFactory
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.validation.isGloballyRoutable
import com.celsoazevedo.radiohz.testing.MapDns
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TEST_USER_AGENT
import com.celsoazevedo.radiohz.testing.backgroundWorkScope
import com.celsoazevedo.radiohz.testing.stopAndJoin
import com.celsoazevedo.radiohz.testing.testHttpClientFactory
import java.io.File
import java.net.InetAddress
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/**
 * The logo store's rules (docs/data.md, logos; caps and time-outs), against a local server through
 * the test client factory, with an in-memory database and a test clock.
 */
@RunWith(AndroidJUnit4::class)
class FileLogoStoreTest {
    @get:Rule val temporary = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val server = MockWebServer()
    private val database =
        Room.inMemoryDatabaseBuilder(context, RadioHzDatabase::class.java).build()
    private val dao = CountingLogoDao(database.logoDao())
    private lateinit var folder: File
    private var time = Instant.parse("2026-12-06T10:00:00Z")
    private var online = true
    private val scope = backgroundWorkScope()
    private lateinit var store: FileLogoStore

    @Before
    fun setUp() {
        server.start()
        folder = File(temporary.root, "logos")
        store = storeWith(testHttpClientFactory().logoClient())
    }

    @After
    fun tearDown() {
        scope.stopAndJoin()
        server.close()
        database.close()
    }

    // Fetching.

    @Test
    fun aLogoIsFetchedThroughTheLogoClientAndKeptAsAWebpFileWithItsRecord() = runTest {
        server.enqueue(image(TestImages.png(64, 64)))
        val address = address("/logo.png")

        val webp = assertNotNull(store.logo(address))

        assertEquals(TEST_USER_AGENT, server.takeRequest().headers["User-Agent"])
        assertTrue(TestImages.isLossyWebp(webp))
        assertArrayEquals(webp, store.fileFor(address).readBytes())
        val record = assertNotNull(dao.get(address))
        assertEquals(webp.size.toLong(), record.bytes)
        assertEquals(time, record.usedAt)
        assertNull(record.failedAt)
    }

    @Test
    fun aStoredLogoIsReadFromTheStoreWithoutTheNetwork() = runTest {
        server.enqueue(image(TestImages.png(64, 64)))
        val address = address("/logo.png")
        val first = store.logo(address)

        time = time.plus(USED_AT_RESOLUTION).plusMillis(1)
        val second = store.logo(address)

        assertArrayEquals(first, second)
        assertEquals(1, server.requestCount)
        assertEquals("Reading it marks it used", time, dao.get(address)?.usedAt)
    }

    @Test
    fun showingAStoredLogoMarksItUsedAtMostOnceADay() = runTest {
        val shown = time
        plant("logo", megabytes = 1, usedAt = shown)

        for (later in listOf(Duration.ZERO, Duration.ofHours(1), USED_AT_RESOLUTION)) {
            time = shown.plus(later)
            assertNotNull(store.logo(planted("logo")))
        }
        assertEquals("Within a day nothing is written", 0, dao.touches)

        time = shown.plus(USED_AT_RESOLUTION).plusMillis(1)
        repeat(3) { assertNotNull(store.logo(planted("logo"))) }

        assertEquals("Once a day has passed it is written once", 1, dao.touches)
        assertEquals(time, dao.get(planted("logo"))?.usedAt)
        assertEquals(1, USED_AT_RESOLUTION.toDays())
    }

    /** The clock can be set back (docs/data.md, untidy data): a time ahead of it is not recent. */
    @Test
    fun aLogoMarkedUsedAheadOfTheClockIsMarkedAgainWhenShown() = runTest {
        plant("logo", megabytes = 1, usedAt = time.plusSeconds(60))

        assertNotNull(store.logo(planted("logo")))

        assertEquals(time, dao.get(planted("logo"))?.usedAt)
    }

    @Test
    fun aLogoIsStoredSquareAfterItsLongerSideIsMadeTheLargestKept() = runTest {
        server.enqueue(image(TestImages.png(4000, 2000)))

        val webp = assertNotNull(store.logo(address("/big.png")))

        val bitmap = BitmapFactory.decodeByteArray(webp, 0, webp.size)
        assertEquals(MAX_LOGO_SIDE / 2, bitmap.width)
        assertEquals(MAX_LOGO_SIDE / 2, bitmap.height)
        assertArrayEquals("Stored so", webp, store.fileFor(address("/big.png")).readBytes())
    }

    /** A logo is made square only as it is stored: one stored before stays as it is. */
    @Test
    fun aLogoStoredInAnotherShapeStaysAsItIs() = runTest {
        plant("wide", megabytes = 1, usedAt = time)
        val file = store.fileFor(planted("wide"))
        file.writeBytes(TestImages.webp(40, 20))
        // Stored now, by the store's clock: not yet to be fetched again.
        file.setLastModified(time.toEpochMilli())

        assertArrayEquals(TestImages.webp(40, 20), store.logo(planted("wide")))

        assertArrayEquals(TestImages.webp(40, 20), file.readBytes())
        assertEquals(0, server.requestCount)
    }

    // Fetching a stored logo again.

    @Test
    fun aStoredLogoIsShownAndFetchedAgainOnceItIs7DaysOld() = runTest {
        server.enqueue(image(TestImages.png(64, 64)))
        server.enqueue(image(TestImages.png(64, 64, TestImages.BLUE)))
        val address = address("/logo.png")
        val first = assertNotNull(store.logo(address))

        time = time.plus(REFRESH_AFTER).minusSeconds(1)
        assertArrayEquals(first, store.logo(address))
        awaitRefreshes()
        assertEquals("Not before", 1, server.requestCount)

        time = time.plusSeconds(1)
        assertArrayEquals("The one stored shows meanwhile", first, store.logo(address))
        awaitRefreshes()

        assertEquals(2, server.requestCount)
        val second = assertNotNull(store.logo(address))
        assertFalse("The new one is stored", first.contentEquals(second))
        assertArrayEquals(second, store.fileFor(address).readBytes())
        assertEquals(second.size.toLong(), dao.get(address)?.bytes)
        awaitRefreshes()
        assertEquals("And is not fetched again at once", 2, server.requestCount)
        assertEquals(7, REFRESH_AFTER.toDays())
    }

    @Test
    fun aLogoFetchedAgainUnchangedStaysAndWaitsAnother7Days() = runTest {
        repeat(3) { server.enqueue(image(TestImages.png(64, 64))) }
        val address = address("/logo.png")
        val first = assertNotNull(store.logo(address))
        val file = store.fileFor(address)

        time = time.plus(REFRESH_AFTER)
        store.logo(address)
        awaitRefreshes()

        assertEquals(2, server.requestCount)
        assertArrayEquals(first, file.readBytes())
        time = time.plus(REFRESH_AFTER).minusSeconds(1)
        store.logo(address)
        awaitRefreshes()
        assertEquals("Not within 7 days of the last time", 2, server.requestCount)
    }

    /** The server is told when the logo was stored, and need not send it again. */
    @Test
    fun aServerThatSaysTheLogoHasNotChangedSendsNoneAndIsAskedAgainAfter7Days() = runTest {
        server.enqueue(image(TestImages.png(64, 64)))
        repeat(2) { server.enqueue(MockResponse.Builder().code(304).build()) }
        val address = address("/logo.png")
        val first = assertNotNull(store.logo(address))
        assertNull(
            "Not asked of a logo not stored",
            server.takeRequest().headers["If-Modified-Since"],
        )
        val storedAt = "Sun, 06 Dec 2026 10:00:00 GMT"

        time = time.plus(REFRESH_AFTER)
        store.logo(address)
        awaitRefreshes()

        assertEquals(storedAt, server.takeRequest().headers["If-Modified-Since"])
        assertArrayEquals(first, store.fileFor(address).readBytes())
        assertNull("Not a failure", dao.get(address)?.failedAt)
        time = time.plus(REFRESH_AFTER).minusSeconds(1)
        store.logo(address)
        awaitRefreshes()
        assertEquals("Stored as of the answer", 2, server.requestCount)

        time = time.plusSeconds(1)
        store.logo(address)
        awaitRefreshes()
        assertEquals(
            "Sun, 13 Dec 2026 10:00:00 GMT",
            server.takeRequest().headers["If-Modified-Since"],
        )
    }

    @Test
    fun aLogoThatFailsWhenFetchedAgainStaysAndIsTriedAgainAfter7Days() = runTest {
        server.enqueue(image(TestImages.png(64, 64)))
        server.enqueue(MockResponse.Builder().code(404).build())
        server.enqueue(image(TestImages.png(64, 64, TestImages.BLUE)))
        val address = address("/logo.png")
        val first = assertNotNull(store.logo(address))

        time = time.plus(REFRESH_AFTER)
        store.logo(address)
        awaitRefreshes()

        assertEquals(2, server.requestCount)
        assertArrayEquals("The one stored stays", first, store.logo(address))
        assertEquals(time, dao.get(address)?.failedAt)
        time = time.plus(RETRY_AFTER).minusSeconds(1)
        store.logo(address)
        awaitRefreshes()
        assertEquals("Not within the wait", 2, server.requestCount)

        time = time.plusSeconds(1)
        store.logo(address)
        awaitRefreshes()
        assertEquals(3, server.requestCount)
        assertNull(dao.get(address)?.failedAt)
        assertFalse(first.contentEquals(store.logo(address)))
    }

    @Test
    fun aStoredLogoIsNotFetchedAgainWhileOffline() = runTest {
        repeat(2) { server.enqueue(image(TestImages.png(64, 64))) }
        val address = address("/logo.png")
        store.logo(address)
        time = time.plus(REFRESH_AFTER)

        online = false
        assertNotNull(store.logo(address))
        awaitRefreshes()
        assertEquals(1, server.requestCount)
        assertNull("Not a failure", dao.get(address)?.failedAt)

        online = true
        store.logo(address)
        awaitRefreshes()
        assertEquals(2, server.requestCount)
    }

    /** A long list flung through, every logo of it old, starts no more than the most allowed. */
    @Test
    fun noMoreStoredLogosWaitToBeFetchedAgainThanTheMostAllowed() = runTest {
        val release = CountDownLatch(1)
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    release.await(10, TimeUnit.SECONDS)
                    return image(TestImages.png(8, 8))
                }
            }
        val logos = List(MAX_REFRESHES + 5) { address("/$it.png") }
        for (logo in logos) {
            store.fileFor(logo).apply { parentFile?.mkdirs() }.writeBytes(TestImages.webp(4, 4))
            store.fileFor(logo).setLastModified(0)
            dao.upsert(LogoEntity(logo, bytes = 1, usedAt = time, failedAt = null))
        }

        for (logo in logos) assertNotNull(store.logo(logo))
        release.countDown()
        awaitRefreshes()

        assertEquals(MAX_REFRESHES, server.requestCount)
        for (logo in logos.takeLast(5)) store.logo(logo)
        awaitRefreshes()
        assertEquals("Those left are fetched when they next show", logos.size, server.requestCount)
    }

    @Test
    fun onlyHttpAndHttpsAddressesAreFetched() = runTest {
        val refused =
            listOf(
                "",
                "null",
                "ftp://localhost:${server.port}/logo.png",
                "file:///etc/hosts",
                "content://media/external/images/1",
                "data:image/png;base64,iVBORw0KGgo=",
                "javascript:alert(1)",
            )
        for (address in refused) assertNull(address, store.logo(address))

        assertEquals(0, server.requestCount)
        assertEquals(0L, store.usedBytes.first())
        assertTrue(dao.stored().isEmpty())
    }

    @Test
    fun theServersContentTypeIsNotTrusted() = runTest {
        server.enqueue(image(TestImages.png(64, 64), contentType = "text/html"))
        server.enqueue(image(TestImages.HTML, contentType = "image/png"))

        assertNotNull("A PNG called a web page is kept", store.logo(address("/a")))
        assertNull("A web page called a PNG is not", store.logo(address("/b")))
        assertFailed(address("/b"))
    }

    @Test
    fun anSvgLogoFails() = runTest {
        server.enqueue(image(TestImages.SVG, contentType = "image/svg+xml"))

        assertNull(store.logo(address("/logo.svg")))
        assertFailed(address("/logo.svg"))
    }

    @Test
    fun anHttpErrorFails() = runTest {
        server.enqueue(MockResponse.Builder().code(404).body("Not found").build())

        assertNull(store.logo(address("/missing.png")))
        assertFailed(address("/missing.png"))
    }

    // The 5 MB cap and the time-out.

    @Test
    fun aLogoOver5MbWithAContentLengthFails() = runTest {
        server.enqueue(
            MockResponse.Builder().body(Buffer().write(padded(FIVE_MB + 1))).build(),
        )

        assertNull(store.logo(address("/huge.png")))
        assertFailed(address("/huge.png"))
    }

    @Test
    fun aLogoOver5MbWithoutAContentLengthFailsWhileReading() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .chunkedBody(Buffer().write(padded(FIVE_MB + 1)), maxChunkSize = 64 * 1024)
                .build(),
        )

        assertNull(store.logo(address("/huge.png")))
        assertFailed(address("/huge.png"))
    }

    @Test
    fun aLogoOfExactly5MbIsKept() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .chunkedBody(Buffer().write(padded(FIVE_MB)), maxChunkSize = 64 * 1024)
                .build(),
        )

        assertNotNull(store.logo(address("/exact.png")))
    }

    /**
     * The headers come at once and the body drips, so only a time-out over the whole call, the body
     * included, ends it. The logo client's own 15 seconds are pinned in HttpClientFactoryTest
     * (clientsHaveTheirTimeOuts); here the same client has 300 ms, so the test is quick. Without a
     * call time-out the logo would arrive whole after 32 seconds, and the test would fail.
     */
    @Test
    fun aSlowDripFailsAtTheCallTimeOutAndIsRecordedAsAFailure() = runTest {
        val client =
            testHttpClientFactory()
                .logoClient()
                .newBuilder()
                .callTimeout(300, TimeUnit.MILLISECONDS)
                .build()
        store =
            FileLogoStore(
                context,
                dao,
                client,
                folder = { folder },
                isOnline = { online },
                scope = scope,
                now = { time },
            )
        // 2 KB a second: the whole 64 KB would take 32 seconds.
        server.enqueue(
            image(padded(64 * 1024)).newBuilder().throttleBody(2048, 1, TimeUnit.SECONDS).build(),
        )

        assertNull(store.logo(address("/slow.png")))

        assertFailed(address("/slow.png"))
    }

    // Hostile addresses.

    @Test
    fun aRedirectToARefusedAddressFails() = runTest {
        server.enqueue(redirectTo("http://10.0.0.1/logo.png"))
        // The test factory allows loopback only; the app's own rule is HttpClientFactoryTest's.
        server.enqueue(redirectTo("http://[fe80::1]/logo.png"))
        server.enqueue(redirectTo("file:///etc/hosts"))

        for (path in listOf("/a", "/b", "/c")) {
            assertNull(path, store.logo(address(path)))
            assertFailed(address(path))
        }
        // The redirects were read and none was followed.
        assertEquals(3, server.requestCount)
    }

    @Test
    fun noAddressNamesAFileOutsideTheStoreFolder() = runTest {
        val paths =
            listOf("/../../../escape.png", "/a/..%2f..%2fx.png", "/x.png?name=../../../escape")
        paths.forEach { server.enqueue(image(TestImages.png(8, 8))) }

        for (path in paths) assertNotNull(path, store.logo(address(path)))

        val names = folder.list().orEmpty().toList()
        assertEquals(3, names.size)
        assertTrue(names.toString(), names.all { it.matches(Regex("[0-9a-f]{64}\\.webp")) })
        assertEquals(listOf("logos"), temporary.root.list().orEmpty().toList())
    }

    // Failures and the 7-day wait.

    @Test
    fun aLogoThatFailedIsNotTriedAgainFor7Days() = runTest {
        server.enqueue(MockResponse.Builder().code(500).build())
        server.enqueue(image(TestImages.png(8, 8)))
        val address = address("/flaky.png")
        assertNull(store.logo(address))

        time = time.plus(SEVEN_DAYS).minusMillis(1)
        assertNull(store.logo(address))
        assertEquals(1, server.requestCount)

        time = time.plusMillis(1)
        assertNotNull(store.logo(address))
        assertEquals(2, server.requestCount)
        assertNull(dao.get(address)?.failedAt)
    }

    /**
     * The clock can be set back (docs/data.md, untidy data): a failure ahead of it is not recent.
     */
    @Test
    fun aLogoWhoseFailureIsDatedAheadOfTheClockIsTriedAgain() = runTest {
        val address = address("/logo.png")
        dao.upsert(LogoEntity(address, 0, time, failedAt = time.plus(Duration.ofDays(1))))
        server.enqueue(image(TestImages.png(8, 8)))

        assertNotNull(store.logo(address))

        assertEquals(1, server.requestCount)
        assertNull(dao.get(address)?.failedAt)
    }

    @Test
    fun aFailureWhileOfflineIsNotRecorded() = runTest {
        online = false
        server.enqueue(MockResponse.Builder().code(503).build())
        server.enqueue(image(TestImages.png(8, 8)))
        val address = address("/logo.png")

        assertNull(store.logo(address))
        assertNull(dao.get(address))
        assertNotNull("Tried again at once", store.logo(address))
    }

    // Sharing and limiting downloads.

    @Test
    fun concurrentRequestsForOneLogoFetchItOnce() = runTest {
        server.enqueue(
            image(TestImages.png(64, 64))
                .newBuilder()
                .headersDelay(500, TimeUnit.MILLISECONDS)
                .build(),
        )
        val address = address("/shared.png")

        val logos = List(20) { async { store.logo(address) } }.awaitAll()

        assertEquals(1, server.requestCount)
        logos.forEach { assertArrayEquals(logos.first(), it) }
    }

    @Test
    fun aDownloadIsCancelledWhenNoRequestWaitsForItAndIsNotAFailure() = runTest {
        server.enqueue(
            image(TestImages.png(8, 8)).newBuilder().headersDelay(30, TimeUnit.SECONDS).build(),
        )
        server.enqueue(image(TestImages.png(8, 8)))
        val address = address("/abandoned.png")
        // On a real thread, so that the request starts while this test blocks below.
        val request = async(Dispatchers.IO) { store.logo(address) }
        assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))

        withTimeout(5.seconds) { request.cancel() }
        request.join()

        assertNull(dao.get(address))
        assertNotNull("A new request starts a new download", store.logo(address))
        assertEquals(2, server.requestCount)
    }

    /**
     * Every download is held until the first four have arrived and the test has waited for a fifth,
     * so a fifth can only arrive if more than four run at once, however slow the machine.
     */
    @Test
    fun atMost4DownloadsRunAtOnce() = runTest {
        val release = CountDownLatch(1)
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    release.await(10, TimeUnit.SECONDS)
                    return image(TestImages.png(8, 8))
                }
            }

        val logos = List(6) { async(Dispatchers.IO) { store.logo(address("/$it.png")) } }
        val received = List(MAX_DOWNLOADS) { server.takeRequest(5, TimeUnit.SECONDS) }
        val fifth = server.takeRequest(300, TimeUnit.MILLISECONDS)
        release.countDown()

        assertTrue(received.all { it != null })
        assertNull("The fifth waits for a free download", fifth)
        assertEquals(6, logos.awaitAll().count { it != null })
        assertEquals(4, MAX_DOWNLOADS)
    }

    /** docs/data.md, logos: two downloads are decoded and shrunk at once, and a third waits. */
    @Test
    fun atMost2DecodesRunAtOnce() = runTest {
        val decoding = AtomicInteger()
        val most = AtomicInteger()
        val started = Semaphore(0)
        val release = CountDownLatch(1)
        val held =
            FileLogoStore(
                context,
                dao,
                testHttpClientFactory().logoClient(),
                folder = { folder },
                isOnline = { online },
                scope = scope,
                now = { time },
                shrink = { download ->
                    most.accumulateAndGet(decoding.incrementAndGet(), ::maxOf)
                    started.release()
                    try {
                        release.await(10, TimeUnit.SECONDS)
                        shrinkLogo(download)
                    } finally {
                        decoding.decrementAndGet()
                    }
                },
            )
        repeat(3) { server.enqueue(image(TestImages.png(8, 8))) }

        val logos = List(3) { async(Dispatchers.IO) { held.logo(address("/$it.png")) } }
        assertTrue("Two decodes did not start", started.tryAcquire(2, 10, TimeUnit.SECONDS))
        repeat(3) { server.takeRequest(5, TimeUnit.SECONDS) }
        val third = started.tryAcquire(300, TimeUnit.MILLISECONDS)
        release.countDown()

        assertFalse("The third decode did not wait for a free one", third)
        assertEquals(3, logos.awaitAll().count { it != null })
        assertEquals(2, most.get())
        assertEquals(2, MAX_DECODES)
    }

    // Keeping: missing files, the 100 MB limit, favourites, clearing, start-up.

    @Test
    fun aRecordWhoseFileIsMissingCountsAsNotFetched() = runTest {
        server.enqueue(image(TestImages.png(8, 8)))
        server.enqueue(image(TestImages.png(8, 8)))
        val address = address("/logo.png")
        store.logo(address)

        assertTrue(store.fileFor(address).delete())

        assertNotNull(store.logo(address))
        assertEquals(2, server.requestCount)
        assertTrue(store.fileFor(address).exists())
    }

    /**
     * docs/data.md, damage to each store: a stored logo damaged, cut short or overwritten, counts
     * as not fetched, and is fetched again in its place.
     */
    @Test
    fun aDamagedLogoIsFetchedAgain() = runTest {
        repeat(3) { server.enqueue(image(TestImages.png(8, 8))) }
        val address = address("/logo.png")
        val stored = checkNotNull(store.logo(address))

        store.fileFor(address).writeBytes(stored.copyOf(stored.size / 2))
        assertArrayEquals(stored, store.logo(address))
        store.fileFor(address).writeBytes(ByteArray(stored.size) { 0x5A })
        assertArrayEquals(stored, store.logo(address))

        assertEquals(3, server.requestCount)
        assertArrayEquals(stored, store.fileFor(address).readBytes())
    }

    @Test
    fun over100MbTheLeastRecentlyUsedLogoIsRemovedFirst() = runTest {
        // Records stand in for large files: the limit counts the recorded bytes.
        val dayAgo = time.minus(USED_AT_RESOLUTION)
        plant("old", megabytes = 40, usedAt = dayAgo.minusSeconds(300))
        plant("older", megabytes = 40, usedAt = dayAgo.minusSeconds(400))
        plant("newer", megabytes = 20, usedAt = dayAgo.minusSeconds(100))
        // Reading "older", unseen for over a day, makes it the most recently used.
        assertNotNull(store.logo(planted("older")))
        server.enqueue(image(TestImages.png(8, 8)))

        store.logo(address("/new.png"))

        assertNull("Least recently used: removed", dao.get(planted("old")))
        assertFalse(store.fileFor(planted("old")).exists())
        for (kept in listOf("older", "newer")) {
            assertNotNull(kept, dao.get(planted(kept)))
            assertTrue(kept, store.fileFor(planted(kept)).exists())
        }
        assertNotNull(dao.get(address("/new.png")))
        assertTrue(dao.evictableBytes() <= MAX_STORE_BYTES)
        assertEquals(100L * 1024 * 1024, MAX_STORE_BYTES)
    }

    /** Under the limit, storing a logo reads no records to find what the limit removes. */
    @Test
    fun underTheLimitStoringALogoReadsNothingToEvict() = runTest {
        repeat(3) { server.enqueue(image(TestImages.png(8, 8))) }

        repeat(3) { store.logo(address("/$it.png")) }

        assertEquals(0, dao.evictableBytesReads)
        assertEquals(emptyList<Int>(), dao.evictableLimits)
    }

    /** Over the limit, what may be removed is read a bounded piece at a time, oldest first. */
    @Test
    fun aLargeExcessIsRemovedABoundedPieceAtATime() = runTest {
        for (i in 1..160) plant("old$i", megabytes = 1, usedAt = time.minusSeconds(1000L - i))
        server.enqueue(image(TestImages.png(8, 8)))

        store.logo(address("/new.png"))

        // 160 MB and the new logo: the 61 least recently used go.
        for (i in 1..61) assertNull("old$i", dao.get(planted("old$i")))
        for (i in 62..160) assertNotNull("old$i", dao.get(planted("old$i")))
        assertTrue(dao.evictableLimits.toString(), dao.evictableLimits.size > 1)
        assertTrue(dao.evictableLimits.all { it <= EVICTION_PAGE })
    }

    @Test
    fun favouritesLogosAreNeverRemovedByTheLimitAndDoNotCountTowardsIt() = runTest {
        plant("favourite", megabytes = 150, usedAt = time.minusSeconds(1000))
        favourite(planted("favourite"))
        plant("other", megabytes = 99, usedAt = time.minusSeconds(500))
        server.enqueue(image(TestImages.png(8, 8)))

        store.logo(address("/new.png"))

        assertNotNull("Under 100 MB without the favourite", dao.get(planted("other")))
        assertNotNull(dao.get(planted("favourite")))

        plant("more", megabytes = 10, usedAt = time.minusSeconds(100))
        server.enqueue(image(TestImages.png(8, 8)))
        store.logo(address("/newer.png"))

        assertNull(
            "Over 100 MB: the oldest that is not a favourite goes",
            dao.get(planted("other")),
        )
        assertNotNull(dao.get(planted("favourite")))
        assertTrue(store.fileFor(planted("favourite")).exists())
    }

    /**
     * A favourite's logo is the one shown: with the user's edit of it, the edited logo is kept
     * outside the limit and through clearing, and the source's, no longer shown, is not.
     */
    @Test
    fun aFavouritesEditedLogoIsTheOneKept() = runTest {
        plant("source", megabytes = 1, usedAt = time)
        plant("edited", megabytes = 1, usedAt = time)
        favourite(planted("source"), editedLogo = planted("edited"))

        store.clear()

        assertEquals(listOf(planted("edited")), dao.stored().map { it.url })
    }

    @Test
    fun usedBytesIsTheSumOfTheStoredLogos() = runTest {
        server.enqueue(image(TestImages.png(64, 64)))
        assertEquals(0L, store.usedBytes.first())
        plant("planted", megabytes = 1, usedAt = time)

        val webp = assertNotNull(store.logo(address("/logo.png")))

        assertEquals(1024L * 1024 + webp.size, store.usedBytes.first())
    }

    @Test
    fun clearingRemovesEveryLogoButFavouritesLogos() = runTest {
        plant("favourite", megabytes = 1, usedAt = time)
        favourite(planted("favourite"))
        plant("other", megabytes = 2, usedAt = time)
        server.enqueue(MockResponse.Builder().code(404).build())
        store.logo(address("/failed.png"))

        store.clear()

        assertEquals(listOf(planted("favourite")), dao.stored().map { it.url })
        assertNull("Failures go too", dao.get(address("/failed.png")))
        assertEquals(listOf(store.fileFor(planted("favourite")).name), folder.list()?.toList())
        assertEquals(1024L * 1024, store.usedBytes.first())
    }

    /** Kept, so that a favourite has its logo offline, and due, whatever failed before. */
    @Test
    fun clearingLeavesFavouritesLogosToBeFetchedAgainWhenNextShown() = runTest {
        server.enqueue(image(TestImages.png(64, 64)))
        server.enqueue(MockResponse.Builder().code(404).build())
        server.enqueue(image(TestImages.png(64, 64, TestImages.BLUE)))
        val address = address("/favourite.png")
        favourite(address)
        val first = assertNotNull(store.logo(address))
        time = time.plus(REFRESH_AFTER)
        store.logo(address)
        awaitRefreshes()
        assertEquals("It failed when fetched again", time, dao.get(address)?.failedAt)

        store.clear()

        assertArrayEquals("Kept", first, store.fileFor(address).readBytes())
        assertEquals(2, server.requestCount)
        assertArrayEquals("And shown", first, store.logo(address))
        awaitRefreshes()
        assertEquals(3, server.requestCount)
        assertFalse(first.contentEquals(store.logo(address)))
    }

    /** One fetched again as Clear cache removes it is not stored after all. */
    @Test
    fun aLogoClearedWhileItIsFetchedAgainIsNotStoredAgain() = runTest {
        val release = CountDownLatch(1)
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    release.await(10, TimeUnit.SECONDS)
                    return image(TestImages.png(8, 8))
                }
            }
        val address = address("/logo.png")
        val file = store.fileFor(address).apply { parentFile?.mkdirs() }
        file.writeBytes(TestImages.webp(4, 4))
        file.setLastModified(0)
        dao.upsert(LogoEntity(address, bytes = 1, usedAt = time, failedAt = null))
        assertNotNull(store.logo(address))
        assertNotNull("It is asked for", server.takeRequest(5, TimeUnit.SECONDS))

        store.clear()
        release.countDown()
        awaitRefreshes()

        assertNull(dao.get(address))
        assertFalse(file.exists())
    }

    /**
     * docs/data.md, clear cache: a logo shown before, which the image loader keeps decoded, is
     * fetched again once shown after Clear cache, and a favourite's is read again from the store.
     */
    @Test
    fun afterClearingALogoShownBeforeIsFetchedAgainAndAFavouritesReadFromDisk() = runTest {
        val other = address("/other.png")
        repeat(2) { server.enqueue(image(TestImages.png(16, 16))) }
        plant("favourite", megabytes = 1, usedAt = time)
        favourite(planted("favourite"))
        assertEquals(DataSource.DISK, show(other))
        assertEquals(DataSource.DISK, show(planted("favourite")))
        // Shown again, both come from the loader's memory, and nothing is asked of the store.
        assertEquals(DataSource.MEMORY_CACHE, show(other))
        assertEquals(DataSource.MEMORY_CACHE, show(planted("favourite")))
        assertEquals(1, server.requestCount)

        store.clear()

        assertEquals(DataSource.DISK, show(other))
        assertEquals("Fetched again", 2, server.requestCount)
        assertEquals(DataSource.DISK, show(planted("favourite")))
        assertEquals("The favourite's was read from disk", 2, server.requestCount)
    }

    @Test
    fun atStartRecordsWhoseFileIsMissingAreRemoved() = runTest {
        plant("present", megabytes = 1, usedAt = time)
        plant("transferred", megabytes = 1, usedAt = time)
        assertTrue(store.fileFor(planted("transferred")).delete())

        store.removeMissing()

        assertNotNull(dao.get(planted("present")))
        assertNull(dao.get(planted("transferred")))
        assertEquals(1024L * 1024, store.usedBytes.first())
    }

    @Test
    fun atStartFilesLeftByAProcessThatDiedWhileWritingAreRemoved() = runTest {
        plant("present", megabytes = 1, usedAt = time)
        val kept = store.fileFor(planted("present"))
        // Died mid-write: a temporary file. Died after the rename: a file with no record.
        File(folder, "${store.fileFor("x").name}.tmp").writeText("half")
        store.fileFor("unrecorded").writeText("whole")

        store.removeMissing()

        assertEquals(listOf(kept.name), folder.list()?.toList())
    }

    /** A failure dated ahead of the clock, as before it was set back, is past the wait too. */
    @Test
    fun atStartFailuresPastThe7DayWaitAreRemoved() = runTest {
        dao.upsert(
            LogoEntity("http://a/", 0, time, failedAt = time.minus(SEVEN_DAYS).minusMillis(1)),
        )
        dao.upsert(
            LogoEntity("http://b/", 0, time, failedAt = time.minus(SEVEN_DAYS).plusMillis(1)),
        )
        dao.upsert(LogoEntity("http://c/", 0, time, failedAt = time.plusMillis(1)))

        store.removeMissing()

        assertNull(dao.get("http://a/"))
        assertNotNull(dao.get("http://b/"))
        assertNull(dao.get("http://c/"))
    }

    // Songs' artwork: every check a logo goes through, and nothing on disk.

    @Test
    fun aSongsArtworkIsFetchedAndShrunkAsALogoIsAndKeptInMemory() = runTest {
        server.enqueue(image(TestImages.jpeg(3000, 3000), contentType = "binary/octet-stream"))
        val address = address("/song.jpg")

        val picture = assertNotNull(store.songArtwork(address))

        assertEquals(TEST_USER_AGENT, server.takeRequest().headers["User-Agent"])
        assertEquals(MAX_LOGO_SIDE, picture.width)
        assertEquals(MAX_LOGO_SIDE, picture.height)
        assertSame("Held in memory", picture, store.songArtwork(address))
        assertEquals(1, server.requestCount)
        assertNothingWritten()
    }

    @Test
    fun aSongsArtworkIsFetchedOnlyFromHttpAndHttpsAddresses() = runTest {
        val refused =
            listOf(
                "",
                "null",
                "not an address",
                "ftp://localhost:${server.port}/song.jpg",
                "file:///etc/hosts",
                "content://media/external/images/1",
                "data:image/png;base64,iVBORw0KGgo=",
                "javascript:alert(1)",
                "radiohz://artwork/1",
                OWN_LOGO_PREFIX + "0".repeat(64),
                address("/" + "a".repeat(2000)),
            )
        for (address in refused) assertNull(address, store.songArtwork(address))

        assertEquals(0, server.requestCount)
        assertTrue(dao.clearable().isEmpty())
    }

    /** With the app's own address rule, which refuses the local server too. */
    @Test
    fun aSongsArtworkIsNeverFetchedFromAPrivateOrLocalAddress() = runTest {
        val names = mapOf("home.example" to listOf(InetAddress.getByName("192.168.1.1")))
        val client =
            HttpClientFactory({ TEST_USER_AGENT }, MapDns(names), ::isGloballyRoutable).logoClient()
        val guarded = storeWith(client)
        val refused =
            listOf(
                address("/song.jpg"),
                "http://127.0.0.1:${server.port}/song.jpg",
                "http://[::1]:${server.port}/song.jpg",
                "http://10.0.0.1/song.jpg",
                "http://192.168.1.1/song.jpg",
                "http://169.254.169.254/song.jpg",
                "http://[fd00::1]/song.jpg",
                "http://2130706433:${server.port}/song.jpg",
                "http://home.example/song.jpg",
            )

        for (address in refused) {
            assertNull(address, guarded.songArtwork(address))
        }

        assertEquals(0, server.requestCount)
    }

    @Test
    fun aRedirectOfASongsArtworkToARefusedAddressFails() = runTest {
        server.enqueue(redirectTo("http://10.0.0.1/song.jpg"))
        server.enqueue(redirectTo("http://[fe80::1]/song.jpg"))
        server.enqueue(redirectTo("file:///etc/hosts"))

        for (path in listOf("/a", "/b", "/c")) {
            assertNull(path, store.songArtwork(address(path)))
        }
        assertEquals(3, server.requestCount)
        assertNothingWritten()
    }

    /** What a logo is refused for: its size, its format, its dimensions, the server's answer. */
    @Test
    fun aSongsArtworkThatIsNotAUsablePictureFails() = runTest {
        val answers =
            mapOf(
                "/huge" to
                    MockResponse.Builder()
                        .chunkedBody(Buffer().write(padded(FIVE_MB + 1)), 64 * 1024)
                        .build(),
                "/page" to image(TestImages.HTML, contentType = "image/jpeg"),
                "/svg" to image(TestImages.SVG, contentType = "image/svg+xml"),
                "/bomb" to image(TestImages.pngClaiming(100_000, 100_000)),
                "/cut" to image(TestImages.png(200, 200).copyOf(40)),
                "/missing" to MockResponse.Builder().code(404).build(),
            )

        for ((path, answer) in answers) {
            server.enqueue(answer)
            assertNull(path, store.songArtwork(address(path)))
        }
        assertEquals(answers.size, server.requestCount)
        assertNothingWritten()
    }

    @Test
    fun aSongsArtworkThatDripsFailsAtTheCallTimeOut() = runTest {
        val client =
            testHttpClientFactory()
                .logoClient()
                .newBuilder()
                .callTimeout(300, TimeUnit.MILLISECONDS)
                .build()
        // 2 KB a second: the whole 64 KB would take 32 seconds.
        server.enqueue(
            image(padded(64 * 1024)).newBuilder().throttleBody(2048, 1, TimeUnit.SECONDS).build(),
        )

        assertNull(storeWith(client).songArtwork(address("/slow.jpg")))

        assertNothingWritten()
    }

    /** As [atMost4DownloadsRunAtOnce]: songs' artwork and logos share the 4. */
    @Test
    fun songsArtworkAndLogosShareTheDownloads() = runTest {
        val release = CountDownLatch(1)
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    release.await(10, TimeUnit.SECONDS)
                    return image(TestImages.png(8, 8))
                }
            }

        val logos = List(3) { async(Dispatchers.IO) { store.logo(address("/$it.png")) } }
        val songs = List(3) { async(Dispatchers.IO) { store.songArtwork(address("/$it.jpg")) } }
        val received = List(MAX_DOWNLOADS) { server.takeRequest(5, TimeUnit.SECONDS) }
        // Longer than the songs take their turns, one after another.
        val fifth = server.takeRequest(LOGO_WAIT.inWholeMilliseconds * 4, TimeUnit.MILLISECONDS)
        release.countDown()

        assertTrue(received.all { it != null })
        assertNull("The fifth waits for a free download", fifth)
        assertEquals(6, (logos + songs).awaitAll().count { it != null })
    }

    @Test
    fun aSongsArtworkThatFailedIsTriedAgainAfterAnHour() = runTest {
        server.enqueue(MockResponse.Builder().code(500).build())
        server.enqueue(image(TestImages.png(8, 8)))
        val address = address("/song.jpg")
        assertNull(store.songArtwork(address))

        time = time.plus(ONE_HOUR).minusMillis(1)
        assertNull(store.songArtwork(address))
        assertEquals(1, server.requestCount)

        time = time.plusMillis(1)
        assertNotNull(store.songArtwork(address))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun aSongsArtworkThatFailedWhileOfflineIsTriedAgainAtOnce() = runTest {
        online = false
        server.enqueue(MockResponse.Builder().code(503).build())
        server.enqueue(image(TestImages.png(8, 8)))
        val address = address("/song.jpg")

        assertNull(store.songArtwork(address))
        online = true
        assertNotNull(store.songArtwork(address))
    }

    /** A failed picture says nothing about a logo at the same address, nor the reverse. */
    @Test
    fun aFailureOfASongsArtworkHoldsNoLogoBackNorTheReverse() = runTest {
        repeat(2) {
            server.enqueue(MockResponse.Builder().code(500).build())
            server.enqueue(image(TestImages.png(8, 8)))
        }

        assertNull(store.songArtwork(address("/a")))
        assertNotNull(store.logo(address("/a")))
        assertNull(store.logo(address("/b")))
        assertNotNull(store.songArtwork(address("/b")))
    }

    /** Beside a logo and a failed one, neither a picture nor a failure adds a file or a record. */
    @Test
    fun aSongsArtworkIsNeverWrittenToDisk() = runTest {
        server.enqueue(image(TestImages.png(8, 8)))
        repeat(2) { server.enqueue(MockResponse.Builder().code(404).build()) }
        server.enqueue(image(TestImages.png(300, 300)))
        store.logo(address("/logo.png"))
        store.logo(address("/missing.png"))
        val files = folder.list().orEmpty().toList()
        val records = dao.clearable()
        val used = store.usedBytes.first()
        assertEquals(1, files.size)
        assertEquals(2, records.size)

        assertNull(store.songArtwork(address("/missing.jpg")))
        assertNotNull(store.songArtwork(address("/song.jpg")))

        assertEquals(files, folder.list().orEmpty().toList())
        assertEquals(records, dao.clearable())
        assertEquals(used, store.usedBytes.first())
        assertEquals(listOf("logos"), temporary.root.list().orEmpty().toList())
    }

    /** As when the memory is needed elsewhere, or the process ended: the accepted cost. */
    @Test
    fun aSongsArtworkTheLoaderNoLongerHoldsIsDownloadedAgain() = runTest {
        repeat(3) { server.enqueue(image(TestImages.png(8, 8))) }
        val address = address("/song.jpg")
        repeat(3) { assertNotNull(store.songArtwork(address)) }
        assertEquals("Held", 1, server.requestCount)

        store.imageLoader.memoryCache?.clear()
        assertNotNull(store.songArtwork(address))
        assertEquals("Dropped", 2, server.requestCount)

        store.clear()
        assertNotNull(store.songArtwork(address))
        assertEquals("After Clear cache", 3, server.requestCount)
    }

    /** As [atMost2DecodesRunAtOnce]: a song's artwork waits while two logos are decoded. */
    @Test
    fun songsArtworkAndLogosShareTheDecodes() = runTest {
        val started = Semaphore(0)
        val release = CountDownLatch(1)
        val held =
            storeWith(testHttpClientFactory().logoClient()) { download ->
                started.release()
                release.await(10, TimeUnit.SECONDS)
                shrinkLogo(download)
            }
        repeat(3) { server.enqueue(image(TestImages.png(8, 8))) }
        val logos = List(2) { async(Dispatchers.IO) { held.logo(address("/$it.png")) } }
        assertTrue("Two decodes did not start", started.tryAcquire(2, 10, TimeUnit.SECONDS))
        repeat(2) { server.takeRequest(5, TimeUnit.SECONDS) }

        val song = async(Dispatchers.IO) { held.songArtwork(address("/song.jpg")) }
        assertNotNull("It is downloaded", server.takeRequest(5, TimeUnit.SECONDS))
        val early = withContext(Dispatchers.IO) { withTimeoutOrNull(300) { song.join() } }
        release.countDown()

        assertNull("It did not wait for a free decode", early)
        assertNotNull(song.await())
        assertTrue(logos.awaitAll().all { it != null })
    }

    /**
     * What a station sends between songs, should it ever be asked for: no picture, once an hour.
     */
    @Test
    fun theAddressBauersStationsSendBetweenSongsGivesNoPicture() = runTest {
        server.enqueue(image("""{"error":"invalid paramaters"}""".toByteArray()))
        val address = address("/api9.2/eventdata/-1")

        repeat(2) { assertNull(store.songArtwork(address)) }

        assertEquals(1, server.requestCount)
        assertNothingWritten()
    }

    @Test
    fun clearCacheForgetsTheFailuresOfSongsArtwork() = runTest {
        server.enqueue(MockResponse.Builder().code(500).build())
        server.enqueue(image(TestImages.png(8, 8)))
        assertNull(store.songArtwork(address("/song.jpg")))

        store.clear()

        assertNotNull(store.songArtwork(address("/song.jpg")))
    }

    // Helpers.

    /** A store like the test's own, with [client]. */
    private fun storeWith(client: OkHttpClient, shrink: (ByteArray) -> ByteArray = ::shrinkLogo) =
        FileLogoStore(
            context,
            dao,
            client,
            folder = { folder },
            isOnline = { online },
            scope = scope,
            now = { time },
            shrink = shrink,
            turns = NO_GAP,
        )

    /** Waits until no stored logo is being fetched again. */
    private suspend fun awaitRefreshes() =
        withContext(Dispatchers.IO) {
            withTimeout(10.seconds) { scope.coroutineContext.job.children.forEach { it.join() } }
        }

    /** Shows the logo at [address] as a row does, and gives where the image came from. */
    private suspend fun show(address: String): DataSource {
        val station = SampleData.harbourJazz.copy(favicon = address)
        val result =
            store.imageLoader.execute(
                ImageRequest.Builder(context).data(station).size(48, 48).build(),
            )
        assertTrue("Expected the logo at $address, got $result", result is SuccessResult)
        return (result as SuccessResult).dataSource
    }

    private fun address(path: String) = server.url(path).toString()

    private fun image(bytes: ByteArray, contentType: String = "image/png") =
        MockResponse.Builder()
            .setHeader("Content-Type", contentType)
            .body(Buffer().write(bytes))
            .build()

    private fun redirectTo(location: String) =
        MockResponse.Builder().code(302).setHeader("Location", location).build()

    /** A valid PNG followed by zeros, [size] bytes in all; decoders ignore what follows its end. */
    private fun padded(size: Long): ByteArray = TestImages.png(8, 8).copyOf(size.toInt())

    private fun planted(name: String) = "https://logos.example/$name.png"

    private companion object {
        /** The logo cap of docs/data.md, where 1 MB is 1,048,576 bytes. */
        const val FIVE_MB = 5L * 1024 * 1024

        /** The wait of docs/data.md before a logo that failed is tried again. */
        val SEVEN_DAYS: Duration = Duration.ofDays(7)

        /** The same for a song's artwork. */
        val ONE_HOUR: Duration = Duration.ofHours(1)
    }

    /**
     * The store's records, counting the reads that look for what the limit removes and the writes
     * that mark a logo used.
     */
    private class CountingLogoDao(private val dao: LogoDao) : LogoDao by dao {
        var evictableBytesReads = 0
        val evictableLimits = mutableListOf<Int>()
        var touches = 0

        override suspend fun touch(url: String, usedAt: Instant) {
            touches++
            dao.touch(url, usedAt)
        }

        override suspend fun evictableBytes(): Long {
            evictableBytesReads++
            return dao.evictableBytes()
        }

        override suspend fun evictable(limit: Int): List<LogoEntity> {
            evictableLimits += limit
            return dao.evictable(limit)
        }
    }

    /** A stored logo whose record claims [megabytes], with a small file standing in for it. */
    private fun plant(name: String, megabytes: Long, usedAt: Instant) = runBlocking {
        val address = planted(name)
        folder.mkdirs()
        store.fileFor(address).writeBytes(TestImages.webp(4, 4))
        // Stored now, by the store's clock: not yet to be fetched again.
        store.fileFor(address).setLastModified(time.toEpochMilli())
        dao.upsert(LogoEntity(address, megabytes * 1024 * 1024, usedAt, failedAt = null))
    }

    /**
     * Makes the logo at [address] a favourite's: a station with that logo, and its favourite. With
     * [editedLogo], the user has given the station that logo in its place.
     */
    private fun favourite(address: String, editedLogo: String? = null) {
        val id = "00000000-0000-0000-0000-00000000000${address.length % 10}"
        database.openHelper.writableDatabase.run {
            execSQL(
                "INSERT INTO stations (id, name, url, url_resolved, homepage, favicon, tags, " +
                    "country_code, state, codec, bitrate, hls) " +
                    "VALUES (?, 'Station', 'http://s/', '', '', ?, '', '', '', '', 0, 0)",
                arrayOf(id, address),
            )
            execSQL(
                "INSERT INTO favourites (station_id, position, added_at, played_at) " +
                    "VALUES (?, 0, 0, NULL)",
                arrayOf(id),
            )
            if (editedLogo != null) {
                execSQL(
                    "INSERT INTO station_edits (station_id, favicon) VALUES (?, ?)",
                    arrayOf(id, editedLogo),
                )
            }
        }
    }

    /** No picture and no failure is on disk. */
    private suspend fun assertNothingWritten() {
        assertTrue(dao.clearable().isEmpty())
        assertTrue(folder.list().isNullOrEmpty())
    }

    private suspend fun assertFailed(address: String) {
        val record = assertNotNull("No record for $address", dao.get(address))
        assertEquals(0L, record.bytes)
        assertEquals(time, record.failedAt)
    }

    private fun <T : Any> assertNotNull(message: String, value: T?): T {
        org.junit.Assert.assertNotNull(message, value)
        return value!!
    }

    private fun <T : Any> assertNotNull(value: T?): T = assertNotNull("Expected a value", value)
}

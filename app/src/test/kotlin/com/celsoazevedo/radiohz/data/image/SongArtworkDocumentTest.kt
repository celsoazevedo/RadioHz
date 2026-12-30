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
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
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
 * The documents that name a song's picture (docs/data.md, song artwork). The local server stands in
 * for Bauer's: a request for one of [HOSTS] goes to it, with the host as the first part of the
 * path. Any other address, such as a private one, goes where it would in the app, and is refused by
 * the client's address rule, which here allows the local server only.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class SongArtworkDocumentTest {
    @get:Rule val temporary = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val server = MockWebServer()
    private val database =
        Room.inMemoryDatabaseBuilder(context, RadioHzDatabase::class.java).build()
    private val dao = database.logoDao()
    private val scope = backgroundWorkScope()
    private var time = Instant.parse("2026-12-29T21:00:00Z")
    private var online = true
    private lateinit var store: FileLogoStore

    /** What the server answers, by address; anything else is 404. */
    private val answers = mutableMapOf<String, MockResponse>()

    @Before
    fun setUp() {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    answers[request.address()] ?: MockResponse.Builder().code(404).build()
            }
        server.start()
        store = store(dao)
    }

    @After
    fun tearDown() {
        scope.stopAndJoin()
        server.close()
        database.close()
    }

    // The address.

    @Test
    fun onlyASongsDocumentOnBauersServerIsOne() {
        assertTrue(isSongArtworkDocument(DOCUMENT))

        val others =
            listOf(
                // What the stations send between songs.
                "https://listenapi.planetradio.co.uk/api9.2/eventdata/-1",
                "https://listenapi.planetradio.co.uk/api9.2/eventdata/",
                "https://listenapi.planetradio.co.uk/api9.2/eventdata/1?x=1",
                "https://listenapi.planetradio.co.uk/api9.2/other/1",
                "http://listenapi.planetradio.co.uk/api9.2/eventdata/1",
                "https://listenapi.planetradio.co.uk.example/api9.2/eventdata/1",
                "https://a.example/listenapi.planetradio.co.uk/api9.2/eventdata/1",
                "https://listenapi.planetradio.co.uk@a.example/api9.2/eventdata/1",
                "https://listenapi.planetradio.co.uk:8443/api9.2/eventdata/1",
                PICTURE,
                "",
            )
        for (address in others) assertFalse(address, isSongArtworkDocument(address))
    }

    // What a document says.

    @Test
    fun aSongsDocumentNamesItsPicture() {
        assertEquals(PICTURE.toHttpUrl(), pictureNamedIn(event().toByteArray()))
    }

    @Test
    fun aDocumentThatNamesNoUsablePictureNamesNone() {
        val documents =
            listOf(
                """{"error":"invalid paramaters"}""",
                event(type = "Advert"),
                event().replace(""""eventType":"Song",""", ""),
                event().replace("eventImageUrl\"", "eventImage\""),
                event(picture = null),
                event(picture = ""),
                event(picture = "https://media.bauerradio.com/image/upload/tracks/0.jpg"),
                event(picture = "https://media.bauerradio.com/image/upload/tracks/0.jpg?ver=1"),
                event(picture = DOCUMENT),
                event(picture = "ftp://media.bauerradio.com/a.jpg"),
                event(picture = "file:///etc/hosts"),
                event(picture = "/image/upload/tracks/427834.jpg"),
                event(picture = "https://a.example/" + "a".repeat(2000)),
                // Not JSON, cut short, or of another shape.
                "",
                "null",
                "[]",
                "<html></html>",
                event().dropLast(40),
                """{"eventType":["Song"],"eventImageUrl":{"a":1}}""",
                """{"eventType":"Song","a":""" + "[".repeat(16_000),
                "\u0000\u0001\uFFFD",
            )
        for (document in documents) {
            assertNull(document.take(200), pictureNamedIn(document.toByteArray()))
        }
        assertNull("Not UTF-8", pictureNamedIn(ByteArray(64) { 0xFF.toByte() }))
    }

    // Fetching the document, then the picture.

    @Test
    fun aSongsDocumentIsReadAndItsPictureHeldByThePicturesOwnAddress() = runTest {
        answers[DOCUMENT] = json(event())
        answers[PICTURE] = image(TestImages.jpeg(500, 500))

        val picture = store.songArtwork(DOCUMENT)

        assertNotNull(picture)
        assertEquals(listOf(DOCUMENT, PICTURE), requested())
        assertSame(picture, store.songArtwork(DOCUMENT))
        assertSame("At its own address too", picture, store.songArtwork(PICTURE))
        assertEquals("Nothing is asked for again", 2, server.requestCount)
        assertTrue("Nothing is written", dao.clearable().isEmpty())
    }

    /** The song played again, with a new document, while its picture is in memory. */
    @Test
    fun aPictureNamedByTwoDocumentsIsDownloadedOnce() = runTest {
        val next = DOCUMENT.dropLast(1) + "9"
        answers[DOCUMENT] = json(event())
        answers[next] = json(event())
        answers[PICTURE] = image(TestImages.jpeg(500, 500))

        val first = store.songArtwork(DOCUMENT)

        assertSame(first, store.songArtwork(next))
        assertEquals(listOf(DOCUMENT, PICTURE, next), requested())
    }

    /** As after the process ended: nothing of either is on disk. */
    @Test
    fun aNewStoreReadsTheDocumentAndDownloadsThePictureAgain() = runTest {
        answers[DOCUMENT] = json(event())
        answers[PICTURE] = image(TestImages.jpeg(500, 500))
        store.songArtwork(DOCUMENT)

        assertNotNull(store(dao).songArtwork(DOCUMENT))

        assertEquals(listOf(DOCUMENT, PICTURE, DOCUMENT, PICTURE), requested())
    }

    @Test
    fun requestsAtTheSameTimeShareTheDocumentAndThePicture() = runTest {
        answers[DOCUMENT] = json(event()).delayed(300)
        answers[PICTURE] = image(TestImages.jpeg(500, 500)).delayed(300)

        val pictures = List(5) { async { store.songArtwork(DOCUMENT) } }.awaitAll()

        assertTrue(pictures.all { it != null })
        assertEquals(listOf(DOCUMENT, PICTURE), requested())
    }

    /**
     * One turn covers the document and its picture, and the next request waits for its own, also
     * when it needs only the picture of a document already read.
     */
    @Test
    fun everyRequestWaitsForItsTurnOnce() {
        val dispatcher = StandardTestDispatcher()
        runTest(dispatcher) {
            val turns = SongArtworkTurns(timeSource = testScheduler.timeSource)
            val waiting = store(dao, dispatcher, turns = turns)
            answers[DOCUMENT] = json(event())
            // The picture fails while the phone is offline, so nothing is remembered of it.
            online = false
            assertNull(waiting.songArtwork(DOCUMENT))
            assertEquals(LOGO_WAIT.inWholeMilliseconds, currentTime)
            advanceTimeBy(SONG_ARTWORK_GAP)

            online = true
            answers[PICTURE] = image(TestImages.jpeg(500, 500))
            assertNotNull(waiting.songArtwork(DOCUMENT))

            assertEquals(listOf(DOCUMENT, PICTURE, PICTURE), requested())
            val waits = LOGO_WAIT * 2 + SONG_ARTWORK_GAP
            assertEquals(waits.inWholeMilliseconds, currentTime)
        }
    }

    /** The three spellings are one address, in canonical form, and one request. */
    @Test
    fun aDocumentIsOneHoweverItsAddressIsSpelt() = runTest {
        val canonical = "https://listenapi.planetradio.co.uk/b/eventdata/1"
        answers[canonical] = json(event())
        answers[PICTURE] = image(TestImages.jpeg(500, 500))

        for (spelling in
            listOf(
                "HTTPS://LISTENAPI.PLANETRADIO.CO.UK:443/b/eventdata/1",
                "  https://listenapi.planetradio.co.uk/b/eventdata/1 ",
                "https://listenapi.planetradio.co.uk/a/%2e%2e/b/eventdata/1",
            )) {
            assertNotNull(spelling, store.songArtwork(spelling))
        }

        assertEquals(listOf(canonical, PICTURE), requested())
    }

    // What fails gives no picture, and is not asked for again at once.

    /** A minute, since a document is for one play of a song. */
    @Test
    fun aDocumentThatFailedIsNotAskedForAgainForAMinute() = runTest {
        answers[DOCUMENT] = json(event(type = "Advert"))
        assertNull(store.songArtwork(DOCUMENT))

        time = time.plus(Duration.ofMinutes(1)).minusMillis(1)
        assertNull(store.songArtwork(DOCUMENT))
        assertEquals(listOf(DOCUMENT), requested())

        answers[DOCUMENT] = json(event())
        answers[PICTURE] = image(TestImages.jpeg(500, 500))
        time = time.plusMillis(1)
        assertNotNull(store.songArtwork(DOCUMENT))
    }

    @Test
    fun aPictureThatFailedIsNotAskedForAgainNorIsItsDocument() = runTest {
        answers[DOCUMENT] = json(event())

        assertNull(store.songArtwork(DOCUMENT))
        assertNull(store.songArtwork(DOCUMENT))

        time = time.plus(Duration.ofHours(1)).minusMillis(1)
        assertNull(store.songArtwork(DOCUMENT))

        assertEquals(listOf(DOCUMENT, PICTURE), requested())
        assertTrue("Nothing is written", dao.clearable().isEmpty())
    }

    @Test
    fun aDocumentThatFailsWhileOfflineIsAskedForAgainAtOnce() = runTest {
        online = false
        assertNull(store.songArtwork(DOCUMENT))
        assertTrue(dao.clearable().isEmpty())

        online = true
        answers[DOCUMENT] = json(event())
        answers[PICTURE] = image(TestImages.jpeg(500, 500))
        assertNotNull(store.songArtwork(DOCUMENT))
    }

    /** With a length declared, and without one, so that it is found only while reading. */
    @Test
    fun aDocumentOver16KbFails() = runTest {
        val document = event() + " ".repeat(16 * 1024 - event().length)
        val next = DOCUMENT.dropLast(1) + "9"
        val exact = DOCUMENT.dropLast(1) + "8"
        answers[DOCUMENT] = json("$document ")
        answers[next] =
            MockResponse.Builder()
                .chunkedBody(Buffer().writeUtf8("$document "), maxChunkSize = 1024)
                .build()
        answers[exact] = json(document)
        answers[PICTURE] = image(TestImages.jpeg(500, 500))

        assertNull(store.songArtwork(DOCUMENT))
        assertNull(store.songArtwork(next))

        assertEquals(listOf(DOCUMENT, next), requested())
        assertNotNull(store.songArtwork(exact))
    }

    /** The time-out covers the whole call, here with 300 ms in place of the client's 15 s. */
    @Test
    fun aDocumentThatDripsFailsAtTheCallTimeOut() = runTest {
        answers[DOCUMENT] = json(event()).newBuilder().throttleBody(16, 1, TimeUnit.SECONDS).build()

        assertNull(store(dao, callTimeoutMs = 300).songArtwork(DOCUMENT))

        assertEquals(listOf(DOCUMENT), requested())
    }

    // The addresses a document leads to are checked again.

    @Test
    fun aDocumentRedirectedToAPrivateAddressFails() = runTest {
        answers[DOCUMENT] = redirectTo("http://10.0.0.1/api9.2/eventdata/1")

        assertNull(store.songArtwork(DOCUMENT))

        assertEquals(listOf(DOCUMENT), requested())
    }

    @Test
    fun aDocumentThatNamesAPrivateAddressOrAnotherDocumentLeadsNowhere() = runTest {
        val named =
            listOf(
                "http://10.0.0.1/a.jpg",
                "http://192.168.1.1/a.jpg",
                "http://[fe80::1]/a.jpg",
                "http://2130706433/a.jpg",
                "file:///etc/hosts",
                "https://listenapi.planetradio.co.uk/api9.2/eventdata/7",
                // Not a document by its address, so a picture that is none.
                "http://listenapi.planetradio.co.uk/api9.2/eventdata/7",
            )
        answers["https://listenapi.planetradio.co.uk/api9.2/eventdata/7"] = json(event())
        answers[PICTURE] = image(TestImages.jpeg(500, 500))
        val documents = named.indices.map { DOCUMENT + it }
        documents.zip(named).forEach { (document, address) ->
            answers[document] = json(event(picture = address))
        }

        for ((document, address) in documents.zip(named)) {
            assertNull(address, store.songArtwork(document))
        }

        // Nothing but the last, asked for as the picture it is not, is asked for beside them.
        assertEquals(documents + named.last(), requested())
    }

    // Cancelling.

    @Test
    fun cancellingWhileTheDocumentIsReadAsksForNoPictureAndIsNoFailure() = runTest {
        answers[DOCUMENT] = json(event()).delayed(30_000)
        answers[PICTURE] = image(TestImages.jpeg(500, 500))
        val request = async(Dispatchers.IO) { store.songArtwork(DOCUMENT) }
        assertEquals(DOCUMENT, server.takeRequest(5, TimeUnit.SECONDS)?.address())

        withContext(Dispatchers.IO) { withTimeout(5.seconds) { request.cancelAndJoin() } }

        assertNull(server.takeRequest(500, TimeUnit.MILLISECONDS))
        assertTrue(dao.clearable().isEmpty())
    }

    /**
     * Cancelled as the store, which has read the document, looks whether the phone is online before
     * it asks for the picture. On one thread, so that nothing runs between that and the cancelling.
     */
    @Test
    fun cancellingBetweenTheTwoRequestsAsksForNoPicture() = runTest {
        answers[DOCUMENT] = json(event())
        answers[PICTURE] = image(TestImages.jpeg(500, 500))
        var looks = 0
        lateinit var request: Job
        val cancelling =
            store(
                dao,
                Dispatchers.IO.limitedParallelism(1),
                isOnline = {
                    if (++looks == 2) request.cancel()
                    true
                },
            )
        request =
            launch(Dispatchers.IO, CoroutineStart.LAZY) {
                cancelling.songArtwork(DOCUMENT, ahead = true)
            }

        request.join()

        assertEquals(2, looks)
        assertTrue(request.isCancelled)
        assertEquals(DOCUMENT, server.takeRequest(1, TimeUnit.SECONDS)?.address())
        assertNull(server.takeRequest(500, TimeUnit.MILLISECONDS))
        assertTrue(dao.clearable().isEmpty())
        assertNotNull("The document is not read again", cancelling.songArtwork(DOCUMENT))
        assertEquals(listOf(PICTURE), requested())
    }

    @Test
    fun afterClearCacheTheDocumentAndThePictureAreFetchedAgain() = runTest {
        answers[DOCUMENT] = json(event())
        answers[PICTURE] = image(TestImages.jpeg(500, 500))
        store.songArtwork(DOCUMENT)

        store.clear()
        store.songArtwork(DOCUMENT)

        assertEquals(listOf(DOCUMENT, PICTURE, DOCUMENT, PICTURE), requested())
    }

    // Helpers.

    private fun store(
        dao: LogoDao,
        dispatcher: CoroutineDispatcher = Dispatchers.IO,
        callTimeoutMs: Long = 15_000,
        turns: SongArtworkTurns = NO_GAP,
        isOnline: () -> Boolean = { online },
    ): FileLogoStore {
        fun OkHttpClient.toServer() =
            newBuilder()
                .callTimeout(callTimeoutMs, TimeUnit.MILLISECONDS)
                .addInterceptor(toServer)
                .build()
        return FileLogoStore(
            context,
            dao,
            testHttpClientFactory().logoClient().toServer(),
            folder = { File(temporary.root, "logos") },
            isOnline = isOnline,
            scope = scope,
            now = { time },
            dispatcher = dispatcher,
            turns = turns,
        )
    }

    /**
     * Sends a request for one of [HOSTS] to the server, after the client's check of its address.
     */
    private val toServer = Interceptor { chain ->
        val url = chain.request().url
        val request =
            if (url.host in HOSTS) {
                val query = url.encodedQuery?.let { "?$it" }.orEmpty()
                chain
                    .request()
                    .newBuilder()
                    .url(server.url("/${url.scheme}/${url.host}${url.encodedPath}$query"))
                    .build()
            } else {
                chain.request()
            }
        chain.proceed(request)
    }

    /** The address the store asked for, before [toServer]. */
    private fun RecordedRequest.address(): String {
        val query = url.encodedQuery?.let { "?$it" }.orEmpty()
        return url.encodedPath.removePrefix("/").replaceFirst("/", "://") + query
    }

    /** The addresses asked for since last read, in order. */
    private fun requested() = generateSequence {
        server.takeRequest(0, TimeUnit.SECONDS)?.address()
    }
        .toList()

    /** A song's document as Bauer's server sends it. */
    private fun event(type: String = "Song", picture: String? = PICTURE) =
        """{"eventId":441020680,"eventStart":"2026-12-29 20:57:15",""" +
            """"eventFinish":"2026-12-29 20:59:54","eventDuration":159,"eventType":"$type",""" +
            """"eventSongTitle":"That's So True","eventSongArtist":"Gracie Abrams",""" +
            """"eventImageUrl":${picture?.let { "\"$it\"" }},""" +
            """"eventImageUrlSmall":"https://media.bauerradio.com/image/upload/tracks/160x160/""" +
            """427834.jpg?ver=1730655532","eventAppleMusicUrl":null}"""

    private fun json(document: String) =
        MockResponse.Builder().setHeader("Content-Type", "application/json").body(document).build()

    private fun redirectTo(location: String) =
        MockResponse.Builder().code(302).setHeader("Location", location).build()

    private fun image(bytes: ByteArray) = MockResponse.Builder().body(Buffer().write(bytes)).build()

    private fun MockResponse.delayed(ms: Long) =
        newBuilder().headersDelay(ms, TimeUnit.MILLISECONDS).build()

    private companion object {
        const val DOCUMENT = "https://listenapi.planetradio.co.uk/api9.2/eventdata/441020680"
        const val PICTURE =
            "https://media.bauerradio.com/image/upload/tracks/427834.jpg?ver=1730655532"
        val HOSTS = setOf("listenapi.planetradio.co.uk", "media.bauerradio.com")
    }
}

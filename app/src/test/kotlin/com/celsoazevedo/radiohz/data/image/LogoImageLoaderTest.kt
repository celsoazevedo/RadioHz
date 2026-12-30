package com.celsoazevedo.radiohz.data.image

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.decode.DataSource
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.request.SuccessResult
import coil3.size.Precision
import coil3.size.Scale
import coil3.size.Size
import coil3.toBitmap
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.testing.backgroundWorkScope
import com.celsoazevedo.radiohz.testing.stopAndJoin
import com.celsoazevedo.radiohz.testing.testHttpClientFactory
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/** The image loader screens and the media session use (LogoRepository.imageLoader). */
@RunWith(AndroidJUnit4::class)
class LogoImageLoaderTest {
    @get:Rule val temporary = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val server = MockWebServer()
    private val database =
        Room.inMemoryDatabaseBuilder(context, RadioHzDatabase::class.java).build()
    private val scope = backgroundWorkScope()
    private lateinit var store: FileLogoStore

    /** Whether the store finds the phone online. */
    private var online = true

    @Before
    fun setUp() {
        server.start()
        store =
            FileLogoStore(
                context,
                database.logoDao(),
                testHttpClientFactory().logoClient(),
                folder = { File(temporary.root, "logos") },
                isOnline = { online },
                scope = scope,
                turns = NO_GAP,
            )
    }

    @After
    fun tearDown() {
        scope.stopAndJoin()
        server.close()
        database.close()
    }

    @Test
    fun aScreenGetsTheStoredLogo() = runTest {
        server.enqueue(image(TestImages.png(2048, 2048)))

        val bitmap = success(load(station(server.url("/logo.png").toString())))

        assertEquals(MAX_LOGO_SIDE, bitmap.width)
        assertTrue(isRed(bitmap.getPixel(10, 10)))
    }

    @Test
    fun aScreenGetsAnErrorForAStationWithoutALogo() = runTest {
        server.enqueue(MockResponse.Builder().code(404).build())

        for (favicon in listOf("", "null", server.url("/missing.png").toString())) {
            val result = load(station(favicon))

            assertTrue(favicon, (result as? ErrorResult)?.throwable is NoLogoException)
        }
    }

    @Test
    fun theArtworkIsTheRadioIconOnTheStationsColourWhenThereIsNoLogo() = runTest {
        val station = station("")

        val bitmap = success(load(station) { artwork() })

        assertEquals(MAX_LOGO_SIDE, bitmap.width)
        assertEquals(MAX_LOGO_SIDE, bitmap.height)
        assertNotEquals(Bitmap.Config.HARDWARE, bitmap.config)
        assertEquals(noLogoColour(station.id), bitmap.getPixel(2, 2))
        // The middle of the icon, below its dial, is filled.
        assertEquals(Color.WHITE, bitmap.getPixel(MAX_LOGO_SIDE / 2, MAX_LOGO_SIDE / 2))
        // The icon's box is NO_LOGO_ICON_SHARE of the side, centred, and its radio fills the
        // middle 800 of the box's 960 units across (ic_radio_filled).
        val columns =
            (0 until MAX_LOGO_SIDE).filter { x ->
                (0 until MAX_LOGO_SIDE).any { y -> bitmap.getPixel(x, y) == Color.WHITE }
            }
        val box = MAX_LOGO_SIDE * NO_LOGO_ICON_SHARE
        assertEquals(box * 800 / 960, (columns.last() - columns.first() + 1).toFloat(), 3f)
        assertEquals(MAX_LOGO_SIDE / 2f, (columns.first() + columns.last() + 1) / 2f, 2f)
    }

    @Test
    fun theArtworkIsTheLogoWhenThereIsOne() = runTest {
        server.enqueue(image(TestImages.png(64, 64)))

        val bitmap = success(load(station(server.url("/logo.png").toString())) { artwork() })

        assertTrue(isRed(bitmap.getPixel(10, 10)))
    }

    @Test
    fun aListRowDecodesAtItsOwnSizeNotTheStoredOne() = runTest {
        server.enqueue(image(TestImages.png(1024, 1024)))

        val bitmap = success(load(station(server.url("/logo.png").toString())) { size(48, 48) })

        assertTrue("Decoded at ${bitmap.width} px", bitmap.width <= 64)
    }

    @Test
    fun aSongsArtworkThatIsNotSquareIsGivenSquare() = runTest {
        serve("/song.jpg" to image(TestImages.jpeg(400, 200)))

        val shown = success(load(SongArtwork(station(""), address("/song.jpg"))))

        assertEquals(200 to 200, shown.width to shown.height)
    }

    @Test
    fun concurrentRequestsForOneLogoFetchItOnce() = runTest {
        server.enqueue(
            image(TestImages.png(64, 64))
                .newBuilder()
                .headersDelay(300, TimeUnit.MILLISECONDS)
                .build(),
        )
        val favicon = server.url("/logo.png").toString()

        // Different stations and sizes, so Coil's memory cache cannot answer for the others.
        val results = List(5) { async { load(station(favicon, id = it)) { size(20 + it) } } }

        assertTrue(results.awaitAll().all { it is SuccessResult })
        assertEquals(1, server.requestCount)
    }

    @Test
    fun theLoaderHasNoDiskCacheAndNeverReadsTheNetworkItself() = runTest {
        server.enqueue(image(TestImages.png(64, 64)))
        val loader = store.imageLoader

        val result =
            loader.execute(
                ImageRequest.Builder(context).data(server.url("/logo.png").toString()).build(),
            )

        assertNull(loader.diskCache)
        assertTrue(result is ErrorResult)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun aLogoAskedForAheadIsNotDownloadedWhileOffline() = runTest {
        server.enqueue(image(TestImages.png(64, 64)))
        val station = station(server.url("/logo.png").toString())

        online = false
        val offline = load(station) { ahead() }
        online = true
        val back = load(station) { ahead() }

        assertTrue("Offline: $offline", offline is ErrorResult)
        assertTrue("Back online: $back", back is SuccessResult)
        assertEquals(1, server.requestCount)
    }

    /** What was decoded of the old one is dropped, for screens and for the media session. */
    @Test
    fun aLogoFetchedAgainAndChangedIsTheOneGivenNext() = runTest {
        serve("/logo.png" to redPicture)
        val station = station(address("/logo.png"))
        assertTrue(isRed(success(load(station) { artwork() }).getPixel(8, 8)))
        serve("/logo.png" to bluePicture)
        store.fileFor(station.favicon).setLastModified(0)

        assertTrue("The one stored shows", isRed(success(load(station)).getPixel(8, 8)))
        scope.coroutineContext.job.children.forEach {
            withContext(Dispatchers.IO) { withTimeout(5.seconds) { it.join() } }
        }

        assertTrue(isBlue(success(load(station)).getPixel(8, 8)))
        assertTrue(isBlue(success(load(station) { artwork() }).getPixel(8, 8)))
    }

    // A song's artwork, or else its station's logo.

    @Test
    fun aSongsArtworkIsThePictureAtItsAddressForScreensAndTheMediaSession() = runTest {
        serve("/logo.png" to redPicture, "/song.jpg" to bluePicture)
        val artwork = SongArtwork(station(address("/logo.png")), address("/song.jpg"))

        assertTrue(isBlue(success(load(artwork)).getPixel(10, 10)))
        val session = success(load(artwork) { artwork() })

        assertTrue(isBlue(session.getPixel(10, 10)))
        assertNotEquals(Bitmap.Config.HARDWARE, session.config)
        assertEquals("The logo is not asked for", listOf("/song.jpg"), requestedPaths())
    }

    /** Whatever is wrong with the picture, the request ends as the station's own does. */
    @Test
    fun aSongsArtworkThatCannotBeHadGivesTheStationsLogo() = runTest {
        serve("/logo.png" to redPicture, "/page.jpg" to image(TestImages.HTML))
        val station = station(address("/logo.png"))

        for (song in listOf("", "ftp://a.example/a.jpg", "/missing.jpg", "/page.jpg")) {
            val address = if (song.startsWith("/")) address(song) else song
            for (configure in listOf(screen, session)) {
                val result = load(SongArtwork(station, address), configure)

                assertTrue(song, isRed(success(result).getPixel(10, 10)))
                assertEquals("Tells what shows", station, result.request.data)
            }
        }
    }

    @Test
    fun aSongsArtworkThatCannotBeHadForAStationWithoutALogoGivesWhatTheStationDoes() = runTest {
        serve()
        val station = station("")
        val artwork = SongArtwork(station, address("/missing.jpg"))

        val screen = load(artwork)
        val session = success(load(artwork) { artwork() })

        assertTrue((screen as? ErrorResult)?.throwable is NoLogoException)
        assertTrue(session.sameAs(success(load(station) { artwork() })))
    }

    /** The image from the phone the user gave the station shows as for the station itself. */
    @Test
    fun aSongsArtworkFallsBackToALogoFromThePhone() = runTest {
        serve()
        val ownLogos = OwnLogos({ File(context.filesDir, OWN_LOGOS_FOLDER) })
        val favicon = ownLogos.store(TestImages.webp(16, 16))
        try {
            val artwork = SongArtwork(station(favicon), address("/missing.jpg"))

            assertTrue(isRed(success(load(artwork)).getPixel(8, 8)))
        } finally {
            ownLogos.delete(listOf(favicon))
        }
    }

    /**
     * The loader's memory holds the song's picture as the song's and the logo as the station's, by
     * the picture's address, and never the one as the other: a picture that failed is asked for
     * again although the logo that showed in its place is in memory.
     */
    @Test
    fun theMemoryNeverHoldsALogoAsASongsArtworkNorTheReverse() = runTest {
        serve("/logo.png" to redPicture)
        val station = station(address("/logo.png"))
        online = false
        assertTrue(isRed(success(load(SongArtwork(station, address("/1.jpg")))).getPixel(8, 8)))
        online = true

        serve("/logo.png" to redPicture, "/1.jpg" to bluePicture, "/2.jpg" to redPicture)
        val back = load(SongArtwork(station, address("/1.jpg")))
        val again = load(SongArtwork(station, address("/1.jpg")))
        val next = load(SongArtwork(station, address("/2.jpg")))
        val logo = load(station)

        assertTrue(isBlue(success(back).getPixel(8, 8)))
        assertEquals(DataSource.MEMORY_CACHE, (again as SuccessResult).dataSource)
        assertTrue(isBlue(success(again).getPixel(8, 8)))
        assertEquals("Another address", DataSource.MEMORY, (next as SuccessResult).dataSource)
        assertTrue(isRed(success(logo).getPixel(8, 8)))
    }

    /**
     * Now playing, the mini player and the media session ask at sizes of their own, at once and
     * later, in any order, and share one download. Each gets the picture as large as it shows it,
     * or up to twice that, never another's larger one, which it would draw jagged.
     */
    @Test
    fun aSongsArtworkIsDownloadedOnceAndGivenNearEverySizeShown() = runTest {
        serve("/song.jpg" to image(TestImages.jpeg(1280, 1280)))
        val artwork = SongArtwork(station(""), address("/song.jpg"))
        // The session, a large Now playing, a small one, the mini player.
        val shown = listOf(session, screen(720), screen(480), screen(147))
        val widths = listOf(1280, 1280, 640, 160)

        val together = shown.map { async { load(artwork, it) } }.awaitAll()
        val again = shown.map { load(artwork, it) }
        val back = shown.reversed().map { load(artwork, it) }

        assertEquals(widths, together.map { success(it).width })
        assertEquals(widths, again.map { success(it).width })
        assertEquals(widths.reversed(), back.map { success(it).width })
        assertEquals("Downloaded once", listOf("/song.jpg"), requestedPaths())
        // At once, as Coil's memory gives a logo, so that a page opened shows it with no gap.
        for (result in again + back) {
            assertEquals(DataSource.MEMORY_CACHE, (result as SuccessResult).dataSource)
        }
    }

    /**
     * On a phone that gives an app 256 MB, the memory cache holds the pictures of 8 songs of the
     * largest side, each counted once, with the mini player's copies (docs/data.md, song artwork).
     */
    @Test
    fun theMemoryHoldsThePicturesOf8SongsEachOnce() = runTest {
        shadowOf(context.getSystemService(ActivityManager::class.java)).setMemoryClass(256)
        val songs = List(9) { "/$it.jpg" }
        val picture = image(TestImages.jpeg(MAX_LOGO_SIDE, MAX_LOGO_SIDE))
        serve(*songs.map { it to picture }.toTypedArray())
        val memory = checkNotNull(store.imageLoader.memoryCache)
        val whole = 4L * MAX_LOGO_SIDE * MAX_LOGO_SIDE
        val copy = 4L * 160 * 160
        suspend fun show(song: String) {
            val artwork = SongArtwork(station(""), address(song))
            for (size in listOf(session, screen(720), screen(147))) success(load(artwork, size))
        }

        songs.take(8).forEachIndexed { index, song ->
            show(song)
            assertEquals((index + 1) * (whole + copy), memory.size)
        }
        for (song in songs.take(8)) show(song)
        assertEquals("Every one is held", songs.take(8), requestedPaths())

        show(songs.last())
        show(songs.last())
        assertEquals("Downloaded once", listOf(songs.last()), requestedPaths())
        assertEquals("One picture made room for it", 8 * whole + 9 * copy, memory.size)
        assertEquals("6.25 MB", 6.25, whole / (1024.0 * 1024), 0.0)
        assertEquals(51L, memory.maxSize / (1024 * 1024))
    }

    /**
     * A picture much larger than its place is averaged down to it, not left for the drawing to skip
     * its pixels: stripes a pixel wide become grey.
     */
    @Test
    fun aSongsArtworkIsHalvedForAPlaceLessThanHalfItsSize() {
        val picture = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888)
        for (x in 0 until 400) for (y in 0 until 200) {
            picture.setPixel(x, y, if (x % 2 == 0) Color.BLACK else Color.WHITE)
        }
        fun at(size: Size, scale: Scale) = halvedFor(picture, size, scale)

        val small = at(Size(50, 50), Scale.FILL)
        assertEquals("As high as its place", 100 to 50, small.width to small.height)
        assertTrue(Color.red(small.getPixel(50, 25)) in 100..155)
        assertEquals("As wide as its place", 50, at(Size(50, 50), Scale.FIT).width)
        assertSame(picture, at(Size(201, 101), Scale.FILL))
        assertSame(picture, at(Size.ORIGINAL, Scale.FIT))
    }

    /** Some stations send their own logo with every song (docs/data.md, song artwork). */
    @Test
    fun aSongsArtworkThatIsTheStationsLogoIsFetchedAndStoredOnce() = runTest {
        serve("/logo.png" to redPicture)
        val station = station(address("/logo.png"))

        success(load(station))
        for (address in listOf(station.favicon, station.favicon.replace("http:", "HTTP:"))) {
            val result = load(SongArtwork(station, address))
            assertEquals(DataSource.MEMORY_CACHE, (result as SuccessResult).dataSource)
        }

        assertEquals(listOf("/logo.png"), requestedPaths())
        assertEquals(listOf(station.favicon), database.logoDao().stored().map { it.url })
    }

    /** A song that ends while its picture is on its way: nothing is left running or asked for. */
    @Test
    fun aCancelledRequestForASongsArtworkCancelsItsDownloadAndAsksForNoLogo() = runTest {
        server.enqueue(bluePicture.newBuilder().headersDelay(30, TimeUnit.SECONDS).build())
        val artwork = SongArtwork(station(address("/logo.png")), address("/song.jpg"))
        val request = async(Dispatchers.IO) { load(artwork) }
        assertEquals("/song.jpg", server.takeRequest(5, TimeUnit.SECONDS)?.url?.encodedPath)

        request.cancelAndJoin()
        scope.coroutineContext.job.children.forEach {
            withContext(Dispatchers.IO) { withTimeout(5.seconds) { it.join() } }
        }

        assertNull(server.takeRequest(LOGO_WAIT.inWholeMilliseconds * 2, TimeUnit.MILLISECONDS))
        assertTrue("Not a failure", database.logoDao().clearable().isEmpty())
    }

    /** Asks for [data], a [Station] or a [SongArtwork]. */
    private suspend fun load(
        data: Any,
        configure: ImageRequest.Builder.() -> Unit = {},
    ): ImageResult =
        store.imageLoader.execute(
            ImageRequest.Builder(context).data(data).apply(configure).build(),
        )

    private fun address(path: String) = server.url(path).toString()

    /** Answers each path of [pictures] with its picture, and any other with 404. */
    private fun serve(vararg pictures: Pair<String, MockResponse>) {
        val answers = mapOf(*pictures)
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) =
                    answers[request.url.encodedPath] ?: MockResponse.Builder().code(404).build()
            }
    }

    /** How a screen asks for a picture it shows [side] pixels square, as Coil's AsyncImage does. */
    private fun screen(side: Int): ImageRequest.Builder.() -> Unit = {
        size(side).scale(Scale.FILL).precision(Precision.INEXACT)
    }

    /** The paths asked for since last read, in order. */
    private fun requestedPaths() = generateSequence {
        server.takeRequest(0, TimeUnit.SECONDS)?.url?.encodedPath
    }
        .toList()

    private fun success(result: ImageResult): Bitmap {
        assertTrue("Expected success, got $result", result is SuccessResult)
        return (result as SuccessResult).image.toBitmap()
    }

    private fun station(favicon: String, id: Int = 1) =
        Station(
            id = "00000000-0000-0000-0000-%012d".format(Locale.ROOT, id),
            name = "Station",
            url = "http://stream.example/",
            urlResolved = "",
            homepage = "",
            favicon = favicon,
            tags = "",
            countryCode = "",
            state = "",
            codec = "",
            bitrate = 0,
            hls = false,
        )

    private fun image(bytes: ByteArray) =
        MockResponse.Builder()
            .setHeader("Content-Type", "image/png")
            .body(Buffer().write(bytes))
            .build()

    private fun isRed(pixel: Int) =
        Color.red(pixel) > 200 && Color.green(pixel) < 60 && Color.blue(pixel) < 60

    private fun isBlue(pixel: Int) =
        Color.blue(pixel) > 200 && Color.green(pixel) < 60 && Color.red(pixel) < 60

    private val redPicture by lazy { image(TestImages.png(16, 16)) }
    private val bluePicture by lazy { image(TestImages.png(16, 16, TestImages.BLUE)) }

    private companion object {
        /** How a screen asks, and the media session. */
        val screen: ImageRequest.Builder.() -> Unit = {}
        val session: ImageRequest.Builder.() -> Unit = { artwork() }
    }
}

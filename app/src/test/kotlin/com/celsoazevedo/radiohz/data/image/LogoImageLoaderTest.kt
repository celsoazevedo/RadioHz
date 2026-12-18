package com.celsoazevedo.radiohz.data.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.request.SuccessResult
import coil3.toBitmap
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.testing.backgroundWorkScope
import com.celsoazevedo.radiohz.testing.stopAndJoin
import com.celsoazevedo.radiohz.testing.testHttpClientFactory
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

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

    private suspend fun load(
        station: Station,
        configure: ImageRequest.Builder.() -> Unit = {},
    ): ImageResult =
        store.imageLoader.execute(
            ImageRequest.Builder(context).data(station).apply(configure).build(),
        )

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
}

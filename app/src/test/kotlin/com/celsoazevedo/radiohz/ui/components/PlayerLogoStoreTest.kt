package com.celsoazevedo.radiohz.ui.components

import android.content.Context
import android.graphics.Color
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.image.LogoGraph
import com.celsoazevedo.radiohz.data.image.OwnLogos
import com.celsoazevedo.radiohz.data.image.TestImages
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.backgroundWorkScope
import com.celsoazevedo.radiohz.testing.stopAndJoin
import com.celsoazevedo.radiohz.testing.testHttpClientFactory
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The player's logo with the real logo store and its image loader, over a local server: what the
 * store gives, late or not at all, is what [PlayerLogo] takes it for. Each test downloads one
 * song's artwork at most, since the store leaves time between two.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-mdpi")
class PlayerLogoStoreTest {
    @get:Rule val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val server = MockWebServer()
    private val database =
        Room.inMemoryDatabaseBuilder(context, RadioHzDatabase::class.java).build()
    private val scope = backgroundWorkScope()

    /** Holds the song's picture back until it is let go. */
    private val picture = CountDownLatch(1)

    /** Let go once the song's picture has been asked for. */
    private val pictureAskedFor = CountDownLatch(1)

    private val failed = mutableSetOf<String>()

    private var artwork by mutableStateOf<String?>(null)

    @Before
    fun setUp() {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    when (request.url.encodedPath) {
                        "/logo.png" -> image(TestImages.png(64, 64, Color.RED))
                        "/song.jpg" -> {
                            pictureAskedFor.countDown()
                            picture.await(WAIT_MILLIS, TimeUnit.MILLISECONDS)
                            image(TestImages.png(64, 64, Color.BLUE))
                        }
                        else -> MockResponse.Builder().code(404).build()
                    }
            }
        server.start()
    }

    @After
    fun tearDown() {
        picture.countDown()
        scope.stopAndJoin()
        server.close()
        database.close()
    }

    private fun show() {
        val logos =
            LogoGraph(
                    context,
                    database,
                    testHttpClientFactory(),
                    scope,
                    OwnLogos({ File(context.filesDir, "own-logos") }),
                )
                .logos
        val station = SampleData.harbourJazz.copy(favicon = address("/logo.png"))
        compose.setContent {
            CompositionLocalProvider(
                LocalLogoLoader provides logos.imageLoader,
                LocalFailedLogos provides failed,
            ) {
                PlayerLogo(station, artwork, Modifier.size(100.dp).testTag("logo"))
            }
        }
    }

    /** The logo stays while the picture is on its way, and the picture then takes its place. */
    @Test
    fun aSlowPictureTakesTheLogosPlaceOnceItIsThere() {
        show()
        waitFor(Color.RED)

        artwork = address("/song.jpg")
        waitUntil { pictureAskedFor.count == 0L }
        compose.waitForIdle()
        assertEquals("while it downloads", Color.RED, shown())

        picture.countDown()
        waitFor(Color.BLUE)
    }

    /** A song that ends before its picture comes leaves the logo, and nothing comes after it. */
    @Test
    fun aPictureNoLongerWantedIsNeverShown() {
        show()
        waitFor(Color.RED)
        artwork = address("/song.jpg")
        waitUntil { pictureAskedFor.count == 0L }

        artwork = null
        compose.waitForIdle()
        picture.countDown()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()

        assertEquals(Color.RED, shown())
    }

    /** Opened with a picture that is not there: the logo, which has not failed. */
    @Test
    fun aPictureThatCannotBeHadGivesTheLogo() {
        artwork = address("/missing.jpg")
        show()

        waitFor(Color.RED)
        waitUntil { server.requestCount == 2 }
        compose.waitForIdle()

        assertEquals(Color.RED, shown())
        assertEquals(emptySet<String>(), failed)
    }

    private fun waitFor(colour: Int) = waitUntil { shown() == colour }

    /** Waits for [condition], running the main thread's work, where the loader's requests start. */
    private fun waitUntil(condition: () -> Boolean) =
        compose.waitUntil(WAIT_MILLIS) {
            compose.waitForIdle()
            condition()
        }

    /** The colour shown, red or blue, whatever the stored WebP's compression made of it. */
    private fun shown(): Int? {
        val pixel =
            compose.onNodeWithTag("logo").captureToImage().asAndroidBitmap().getPixel(50, 50)
        return listOf(Color.RED, Color.BLUE).find { colour ->
            listOf(16, 8, 0).all { abs((colour shr it and 0xFF) - (pixel shr it and 0xFF)) < 60 }
        }
    }

    private fun address(path: String) = server.url(path).toString()

    private fun image(bytes: ByteArray) =
        MockResponse.Builder()
            .setHeader("Content-Type", "image/png")
            .body(Buffer().write(bytes))
            .build()

    private companion object {
        const val WAIT_MILLIS = 10_000L
    }
}

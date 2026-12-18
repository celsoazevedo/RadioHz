package com.celsoazevedo.radiohz.canary

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.test.runTest
import okio.Buffer
import okio.FileSystem
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Canary: Coil 3 without its network artefact decodes an image that a custom fetcher supplies. */
@RunWith(AndroidJUnit4::class)
class CoilCanaryTest {
    /** Stands in for the logo store's key type. */
    data class LogoKey(val stationId: String)

    private class LogoFetcher(private val png: ByteArray) : Fetcher {
        override suspend fun fetch() =
            SourceFetchResult(
                source = ImageSource(Buffer().write(png), FileSystem.SYSTEM),
                mimeType = "image/png",
                dataSource = DataSource.DISK,
            )
    }

    @Test
    fun loadsAnImageFromACustomFetcher() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val png = pngOf(width = 6, height = 4)
        val loader =
            ImageLoader.Builder(context)
                .components {
                    add(Fetcher.Factory<LogoKey> { _, _, _ -> LogoFetcher(png) })
                }
                .build()

        val result = loader.execute(ImageRequest.Builder(context).data(LogoKey("s1")).build())

        val success = result as? SuccessResult ?: error("Expected success, got $result")
        assertEquals(6, success.image.width)
        assertEquals(4, success.image.height)
    }

    private fun pngOf(width: Int, height: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.BLUE)
        return ByteArrayOutputStream()
            .also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            .toByteArray()
    }
}

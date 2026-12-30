package com.celsoazevedo.radiohz.data.image

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.ColorImage
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.testing.SampleData
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FakeLogoStoreTest : LogoStoreContract() {
    private val fake = FakeLogoStore()

    override val store: LogoStore = fake

    // Every usable logo address gives an image in the fake.
    override suspend fun givenLogo(station: Station) = Unit

    override suspend fun givenSongArtwork(address: String) = Unit

    @Test
    fun aFailingStationGetsAnErrorAndEveryRequestIsRecorded() = runTest {
        fake.failing += SampleData.harbourJazz.id
        val context = ApplicationProvider.getApplicationContext<Context>()

        val result =
            fake.imageLoader.execute(
                ImageRequest.Builder(context).data(SampleData.harbourJazz).build(),
            )

        assertTrue(result is ErrorResult)
        assertEquals(listOf(SampleData.harbourJazz), fake.requested)
    }

    @Test
    fun aSongsFailingArtworkGivesTheStationsLogoAndBothAreRecorded() = runTest {
        val artwork = SongArtwork(SampleData.harbourJazz, "https://art.example/song.jpg")
        fake.failing += artwork.address
        val context = ApplicationProvider.getApplicationContext<Context>()

        val result = fake.imageLoader.execute(ImageRequest.Builder(context).data(artwork).build())

        assertEquals(FakeLogoStore.LOGO_COLOUR, (result.image as ColorImage).color)
        assertEquals(listOf(artwork, SampleData.harbourJazz), fake.asked)
    }
}

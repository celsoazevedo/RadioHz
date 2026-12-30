package com.celsoazevedo.radiohz.data.image

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import coil3.ColorImage
import coil3.memory.MemoryCache
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.request.SuccessResult
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.testing.SampleData
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What screens and the playback service rely on from the logo store ([LogoRepository] and
 * [LogoStore]): their KDoc and docs/data.md, logos. Written once, run against the fake and the real
 * store under Robolectric (docs/testing.md, contract tests). Fetching, checking, sizing and the
 * limits are the real store's own tests.
 */
abstract class LogoStoreContract {
    protected abstract val store: LogoStore

    /** Makes [station]'s logo address give a small image the first time it is asked for. */
    protected abstract suspend fun givenLogo(station: Station)

    /** Makes [address] give a small image when a song's artwork is asked for there. */
    protected abstract suspend fun givenSongArtwork(address: String)

    @Test
    fun aStationWithAUsableLogoGetsAnImage() = runTest {
        givenLogo(SampleData.harbourJazz)

        val result = load(SampleData.harbourJazz)

        assertTrue("Expected an image, got $result", result is SuccessResult)
    }

    /** docs/data.md, untidy data: these mean no logo, so the screen draws the radio icon. */
    @Test
    fun aStationWithoutAUsableLogoGetsAnError() = runTest {
        listOf("", "null", "ftp://logos.example/a.png", "logos.example/a.png").forEach { favicon ->
            val result = load(SampleData.meadowTalk.copy(favicon = favicon))

            assertTrue("Expected an error for \"$favicon\", got $result", result is ErrorResult)
        }
    }

    @Test
    fun aSongsArtworkGetsAnImageAlsoForAStationWithoutALogo() = runTest {
        givenSongArtwork(ARTWORK)

        val result = load(SongArtwork(SampleData.meadowTalk.copy(favicon = ""), ARTWORK))

        assertTrue("Expected an image, got $result", result is SuccessResult)
    }

    /** What cannot be had gives what the station gives: its logo, or the error without one. */
    @Test
    fun aSongsArtworkThatCannotBeHadGivesWhatItsStationGives() = runTest {
        givenLogo(SampleData.harbourJazz)

        for (address in listOf("", "ftp://art.example/a.jpg", "art.example/a.jpg")) {
            val logo = load(SongArtwork(SampleData.harbourJazz, address))
            val none = load(SongArtwork(SampleData.meadowTalk.copy(favicon = ""), address))

            assertTrue("Expected the logo for \"$address\", got $logo", logo is SuccessResult)
            assertTrue("Expected an error for \"$address\", got $none", none is ErrorResult)
        }
    }

    @Test
    fun clearingNeverLeavesMoreSpaceUsed() = runTest {
        val before = store.usedBytes.first()

        store.clear()

        val after = store.usedBytes.first()
        assertTrue(after in 0..before)
    }

    /**
     * Clearing forgets every logo the image loader keeps decoded in memory, so that none shows as
     * it was, and counts one more clear for the screens, which then ask for each logo again.
     */
    @Test
    fun clearingEmptiesTheLoadersMemoryAndCountsTheClear() = runTest {
        val memory = checkNotNull(store.imageLoader.memoryCache) { "No memory cache" }
        val key = MemoryCache.Key("logo:https://logos.example/a.png")
        memory[key] = MemoryCache.Value(ColorImage(0xFF00FF00.toInt(), 4, 4))
        assertNotNull(memory[key])
        assertEquals(0, store.clears.value)

        store.clear()

        assertNull(memory[key])
        assertEquals(0L, memory.size)
        assertEquals(1, store.clears.value)
        store.clear()
        assertEquals(2, store.clears.value)
    }

    /** Asks for [data], a [Station] or a [SongArtwork]. */
    private suspend fun load(data: Any): ImageResult {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return store.imageLoader.execute(ImageRequest.Builder(context).data(data).build())
    }

    private companion object {
        const val ARTWORK = "https://art.example/song.jpg"
    }
}

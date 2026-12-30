package com.celsoazevedo.radiohz.data.image

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import coil3.ColorImage
import coil3.Image
import coil3.ImageLoader
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.ImageResult
import coil3.request.SuccessResult
import coil3.size.Size
import com.celsoazevedo.radiohz.data.model.Station
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

/**
 * The logo store, in memory, with no files and no network. Its image loader answers a request for a
 * [Station] at once, on the caller's thread: a square of [LOGO_COLOUR] when the station's logo
 * address is usable (docs/data.md, untidy data), or the image [logos] has for it, and an error
 * result, so the screen draws the radio icon, when it is not or when the station is in [failing]. A
 * request for a [SongArtwork] gets the image [pictures] has for its address, or a square of the
 * address's own colour ([colourOf]), when the address is usable and not in [failing], and
 * otherwise, or when the address is the station's own logo, what its station gets. A request for
 * what is in [held] waits until it no longer is. It records what it was asked for in [asked] and
 * [requested], and the size each station was asked for in [requestedSizes]. A test sets
 * [usedBytes], and [keptBytes] for what [clear] leaves.
 *
 * The image loader needs an Android context, so a test that shows logos runs under Robolectric.
 */
class FakeLogoStore : LogoStore {
    private val sizes = CopyOnWriteArrayList<Size>()

    /**
     * What fails as if it could not be fetched or decoded: a station's logo by the station's ID, a
     * song's artwork by its address.
     */
    val failing: MutableSet<String> = mutableSetOf()

    /** The images of songs' artwork, by address, for a test that needs its own. */
    val pictures: MutableMap<String, Image> = mutableMapOf()

    /** The images of stations' logos, by address, for a test that tells one from another. */
    val logos: MutableMap<String, Image> = mutableMapOf()

    /** What has not come yet, named as in [failing]. */
    val held = MutableStateFlow(emptySet<String>())

    /**
     * Each [Station] and [SongArtwork] asked for, in order, with the station of a song's artwork
     * that gave no picture after it.
     */
    val asked = CopyOnWriteArrayList<Any>()

    /** What of [asked] was no longer wanted before it came. */
    val cancelled = CopyOnWriteArrayList<Any>()

    /** Every station asked for, in order, also when a song's artwork gave none. */
    val requested: List<Station>
        get() = asked.filterIsInstance<Station>()

    /** The size of every request, in pixels, in the order of [requested]. */
    val requestedSizes: List<Size>
        get() = sizes.toList()

    override val usedBytes = MutableStateFlow(0L)

    /** What [clear] leaves in [usedBytes]: the bytes of favourites' logos. */
    var keptBytes = 0L

    /** How many times [clear] was called. */
    override val clears = MutableStateFlow(0)

    private val loader = lazy {
        ImageLoader.Builder(ApplicationProvider.getApplicationContext<Context>())
            .components { add(Interceptor { chain -> answer(chain) }) }
            .build()
    }

    override val imageLoader: ImageLoader by loader

    /** Leaves [keptBytes], empties the image loader's memory if it was built, and counts. */
    override suspend fun clear() {
        usedBytes.value = keptBytes
        if (loader.isInitialized()) imageLoader.memoryCache?.clear()
        clears.value++
    }

    private suspend fun answer(chain: Interceptor.Chain): ImageResult {
        val artwork = chain.request.data as? SongArtwork
        if (artwork != null) {
            val address = artwork.address
            await(artwork, address)
            if (isWeb(address) && address !in failing && address != artwork.station.favicon) {
                val picture = pictures[address] ?: square(colourOf(address))
                return SuccessResult(picture, chain.request)
            }
        }
        val station = artwork?.station ?: chain.request.data as? Station
        station?.let {
            sizes.add(chain.size)
            await(it, it.id)
        }
        return if (station != null && station.id !in failing && isWeb(station.favicon)) {
            SuccessResult(logos[station.favicon] ?: square(LOGO_COLOUR), chain.request)
        } else {
            ErrorResult(null, chain.request, IOException("No usable logo for ${station?.id}"))
        }
    }

    /** Records that [data] was asked for, and waits while [name], which names it, is [held]. */
    private suspend fun await(data: Any, name: String) {
        asked += data
        try {
            held.first { name !in it }
        } catch (e: CancellationException) {
            cancelled += data
            throw e
        }
    }

    private fun isWeb(address: String) =
        address.startsWith("http://") || address.startsWith("https://")

    companion object {
        /**
         * The colour of every logo the fake gives, opaque teal, so screenshots show where it is.
         */
        const val LOGO_COLOUR = 0xFF00897B.toInt()

        const val LOGO_SIZE = 64

        /** The opaque colour of the song's artwork at [address], unless a test gives an image. */
        fun colourOf(address: String): Int = address.hashCode() or 0xFF000000.toInt()

        /** An image of [colour] alone, of the size of every image the fake gives. */
        fun square(colour: Int): Image = ColorImage(colour, LOGO_SIZE, LOGO_SIZE)
    }
}

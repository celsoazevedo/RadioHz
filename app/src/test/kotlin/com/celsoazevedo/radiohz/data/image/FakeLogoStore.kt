package com.celsoazevedo.radiohz.data.image

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import coil3.ColorImage
import coil3.ImageLoader
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.ImageResult
import coil3.request.SuccessResult
import coil3.size.Size
import com.celsoazevedo.radiohz.data.model.Station
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The logo store, in memory, with no files and no network. Its image loader answers a request for a
 * [Station] at once, on the caller's thread: a square of [LOGO_COLOUR] when the station's logo
 * address is usable (docs/data.md, untidy data), and an error result, so the screen draws the radio
 * icon, when it is not or when the station is in [failing]. It records the stations asked for in
 * [requested], and the size each was asked for in [requestedSizes]. A test sets [usedBytes], and
 * [keptBytes] for what [clear] leaves.
 *
 * The image loader needs an Android context, so a test that shows logos runs under Robolectric.
 */
class FakeLogoStore : LogoStore {
    private val requests = CopyOnWriteArrayList<Station>()
    private val sizes = CopyOnWriteArrayList<Size>()

    /** IDs of stations whose logo fails as if it could not be fetched or decoded. */
    val failing: MutableSet<String> = mutableSetOf()

    /** Every station asked for, in order. */
    val requested: List<Station>
        get() = requests.toList()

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

    private fun answer(chain: Interceptor.Chain): ImageResult {
        val station = chain.request.data as? Station
        station?.let {
            requests.add(it)
            sizes.add(chain.size)
        }
        val usable =
            station != null &&
                station.id !in failing &&
                (station.favicon.startsWith("http://") || station.favicon.startsWith("https://"))
        return if (usable) {
            SuccessResult(ColorImage(LOGO_COLOUR, LOGO_SIZE, LOGO_SIZE), chain.request)
        } else {
            ErrorResult(null, chain.request, IOException("No usable logo for ${station?.id}"))
        }
    }

    companion object {
        /**
         * The colour of every logo the fake gives, opaque teal, so screenshots show where it is.
         */
        const val LOGO_COLOUR = 0xFF00897B.toInt()

        const val LOGO_SIZE = 64
    }
}

package com.celsoazevedo.radiohz.ui.components

import android.content.Context
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.key.Keyer
import coil3.size.Size
import com.celsoazevedo.radiohz.data.image.FakeLogoStore
import com.celsoazevedo.radiohz.data.image.TestImages
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import okio.Buffer
import okio.FileSystem
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A list asks for the logos of the rows about to scroll into view (docs/data.md, fetching): the
 * next five lines past the last on screen, in the direction it last scrolled, of those loaded, each
 * once, at the size its row shows it.
 *
 * The list is 475 dp tall and its rows 50 dp, so rows 0 to 9 show, the last of them in part. Its
 * rows draw no logo, so every logo the fake store is asked for is asked for ahead, unless a test
 * says otherwise.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class PrefetchLogosTest {
    private val compose = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val stations = List(100, ::station)
    private val logos = FakeLogoStore()
    private val list = LazyListState()
    private lateinit var scope: CoroutineScope

    @Test
    fun theNextFiveRowsPastTheLastOnScreenAreAskedForAtTheirRowsSize() {
        show { stations.getOrNull(it) }

        assertEquals(9, list.layoutInfo.visibleItemsInfo.last().index)
        assertEquals(stations.subList(10, 15), logos.requested)
        // 44 dp at 2 pixels a dp, as the row's StationLogo asks.
        assertEquals(List(5) { Size(88, 88) }, logos.requestedSizes)
    }

    @Test
    fun aGridOfTwoColumnsAsksForTheNextFiveLinesOfTwo() {
        assertAsksForTheNextFiveLines(columns = 2)
    }

    @Test
    fun aGridOfFiveAcrossAsksForTheNextFiveLinesOfFive() {
        assertAsksForTheNextFiveLines(columns = 5)
    }

    /**
     * A grid of [columns] across, its lines 50 dp tall in 475 dp, so lines 0 to 9 show: the items
     * of the five lines after them are asked for, and none further.
     */
    private fun assertAsksForTheNextFiveLines(columns: Int) {
        val grid = LazyGridState()
        compose.showComponents(logos = logos) {
            Box(Modifier.height(475.dp)) {
                LazyVerticalGrid(GridCells.Fixed(columns), state = grid) {
                    items(stations.size) { Box(Modifier.height(50.dp)) }
                }
            }
            PrefetchLogos(grid, 44.dp) { stations.getOrNull(it) }
        }
        compose.waitForIdle()

        val shown = columns * 10
        assertEquals(shown - 1, grid.layoutInfo.visibleItemsInfo.last().index)
        assertEquals(stations.subList(shown, shown + 5 * columns), logos.requested)
    }

    @Test
    fun nothingPastTheEndIsAskedFor() {
        show(count = 12) { stations.take(12).getOrNull(it) }

        assertEquals(stations.subList(10, 12), logos.requested)
    }

    @Test
    fun aPagedListAsksOnlyForTheRowsItHasLoadedAndLoadsNoPageForThem() {
        val source = CountedSource(stations, firstLoad = 12)
        show(
            rows = {
                val items = remember {
                    Pager(source.config) { source }.flow
                }
                    .collectAsLazyPagingItems()
                Rows(items.itemCount)
                PrefetchLogos(list, 44.dp, items::loaded)
            },
        )
        compose.waitUntil(WAIT_MILLIS) { logos.requested.size == 2 }
        compose.waitForIdle()

        assertEquals(stations.subList(10, 12), logos.requested)
        assertEquals("Pages loaded", 1, source.loads)
    }

    @Test
    fun eachLogoIsAskedForOnce() {
        show { stations.getOrNull(it) }

        // Not far enough for another row to show.
        scroll(5.dp)
        assertEquals(stations.subList(10, 15), logos.requested)
        // Row 10 shows and row 0 goes: row 15 is the one more to ask for.
        scroll(50.dp)

        assertEquals(1, list.layoutInfo.visibleItemsInfo.first().index)
        assertEquals(stations.subList(10, 16), logos.requested)
    }

    @Test
    fun aListThatLastScrolledBackAsksForTheRowsBeforeTheFirstOnScreen() {
        show { stations.getOrNull(it) }
        compose.runOnIdle { scope.launch { list.scrollToItem(50) } }
        compose.waitForIdle()
        val before = logos.requested.size

        scroll((-5).dp)

        val first = list.firstVisibleItemIndex
        assertEquals(49, first)
        assertEquals(stations.subList(first - 5, first), logos.requested.drop(before))
    }

    @Test
    fun aLogoThatFailedOnThePageIsNotAskedFor() {
        val failed = hashSetOf(stations[11].favicon)
        show(failed = failed) { stations.getOrNull(it) }

        assertEquals(listOf(10, 12, 13, 14).map(stations::get), logos.requested)
    }

    @Test
    fun theItemsAheadAreTheFiveInTheDirectionTheListLastScrolled() {
        assertEquals(10..14, logosAhead(0..9, backward = false, count = 5))
        assertEquals(44..48, logosAhead(49..58, backward = true, count = 5))
        assertEquals(0..1, logosAhead(2..10, backward = true, count = 5))
        assertEquals(IntRange.EMPTY, logosAhead(0..9, backward = true, count = 5))
        assertEquals(IntRange.EMPTY, logosAhead(IntRange.EMPTY, backward = false, count = 5))
    }

    /**
     * The request made ahead is the one the row's StationLogo makes, so the row finds the logo
     * decoded in the loader's memory: each logo is fetched once, whether its row showed first or it
     * was asked for ahead.
     */
    @Test
    fun aRowFindsItsLogoAskedForAheadDecoded() {
        val fetched = CopyOnWriteArrayList<String>()
        val loader = decodingLoader(fetched)
        show(
            rows = {
                CompositionLocalProvider(LocalLogoLoader provides loader) {
                    Rows(stations.size) { StationLogo(stations[it], Modifier.size(44.dp)) }
                    PrefetchLogos(list, 44.dp) { stations.getOrNull(it) }
                }
            },
        )
        compose.waitUntil(WAIT_MILLIS) { loader.memoryCache?.keys?.size == 15 }

        scroll(250.dp)
        compose.waitUntil(WAIT_MILLIS) { loader.memoryCache?.keys?.size == 20 }

        assertEquals(5, list.firstVisibleItemIndex)
        assertEquals(stations.take(20).map { it.id }, fetched.sorted())
    }

    private fun show(
        count: Int = stations.size,
        failed: MutableSet<String>? = null,
        rows: (@Composable () -> Unit)? = null,
        station: (Int) -> Station? = { null },
    ) {
        compose.showComponents(logos = logos) {
            scope = rememberCoroutineScope()
            CompositionLocalProvider(LocalFailedLogos provides failed) {
                if (rows != null) {
                    rows()
                } else {
                    Rows(count)
                    PrefetchLogos(list, 44.dp, station)
                }
            }
        }
        compose.waitForIdle()
    }

    /** The list: [count] rows of 50 dp, each drawn by [row], in 475 dp. */
    @Composable
    private fun Rows(count: Int, row: @Composable (Int) -> Unit = {}) {
        Box(Modifier.height(475.dp)) {
            LazyColumn(state = list) {
                items(count) { Box(Modifier.height(50.dp).fillMaxWidth()) { row(it) } }
            }
        }
    }

    private fun scroll(by: Dp) {
        val pixels = with(compose.density) { by.toPx() }
        compose.runOnIdle { scope.launch { list.scrollBy(pixels) } }
        compose.waitForIdle()
    }

    /**
     * An image loader that answers a station with a decoded picture, keyed by its logo address as
     * the logo store's is, and records the station of each fetch in [fetched].
     */
    private fun decodingLoader(fetched: MutableList<String>): ImageLoader {
        val png = TestImages.png(256, 256)
        return ImageLoader.Builder(ApplicationProvider.getApplicationContext<Context>())
            .components {
                add(Keyer<Station> { station, _ -> "logo:${station.favicon}" })
                add(
                    Fetcher.Factory<Station> { station, _, _ ->
                        Fetcher {
                            fetched += station.id
                            SourceFetchResult(
                                ImageSource(Buffer().write(png), FileSystem.SYSTEM),
                                mimeType = "image/png",
                                dataSource = DataSource.DISK,
                            )
                        }
                    },
                )
            }
            .build()
    }

    /** Pages of [stations] with their places held, the first [firstLoad] long; counts its loads. */
    private class CountedSource(private val stations: List<Station>, firstLoad: Int) :
        PagingSource<Int, Station>() {
        val config =
            PagingConfig(
                pageSize = 10,
                prefetchDistance = 1,
                enablePlaceholders = true,
                initialLoadSize = firstLoad,
            )

        var loads = 0

        override suspend fun load(params: LoadParams<Int>): LoadResult<Int, Station> {
            loads++
            val start = params.key ?: 0
            val end = minOf(start + params.loadSize, stations.size)
            return LoadResult.Page(
                data = stations.subList(start, end),
                prevKey = null,
                nextKey = end.takeIf { it < stations.size },
                itemsBefore = start,
                itemsAfter = stations.size - end,
            )
        }

        override fun getRefreshKey(state: PagingState<Int, Station>): Int? = null
    }

    private companion object {
        const val WAIT_MILLIS = 5_000L

        fun station(n: Int) =
            SampleData.harbourJazz.copy(
                id = "0a1b2c3d-0000-4000-8000-100000000%03d".format(Locale.ROOT, n),
                name = "Station $n",
                favicon = "https://logos.example/$n.png",
            )
    }
}

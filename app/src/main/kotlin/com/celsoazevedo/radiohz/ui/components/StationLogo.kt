package com.celsoazevedo.radiohz.ui.components

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.request.Disposable
import coil3.request.ImageRequest
import coil3.size.Precision
import coil3.size.Scale
import com.celsoazevedo.radiohz.data.image.NO_LOGO_ICON
import com.celsoazevedo.radiohz.data.image.NO_LOGO_ICON_COLOUR
import com.celsoazevedo.radiohz.data.image.NO_LOGO_ICON_SHARE
import com.celsoazevedo.radiohz.data.image.ahead
import com.celsoazevedo.radiohz.data.image.noLogoColour
import com.celsoazevedo.radiohz.data.model.Station

/**
 * The logo store's image loader (`AppGraph.logos.imageLoader`), which the frame provides. Without
 * one, as in previews, logos show the radio icon.
 */
val LocalLogoLoader = staticCompositionLocalOf<ImageLoader?> { null }

/**
 * How many times Clear cache has cleared the logos (`AppGraph.logos.clears`), which the frame
 * provides. Each time it changes, every logo shown is asked for again, as if shown for the first
 * time, so that none shows as it was before Clear cache (docs/data.md, showing).
 */
val LocalLogoClears = compositionLocalOf { 0 }

/**
 * The logo addresses that gave no logo on the page that provides the set ([ProvideFailedLogos]). A
 * station whose logo is among them shows the radio icon at once and asks the loader for nothing, so
 * a row whose logo failed does not ask again, wait for the error and recompose each time it comes
 * back into view. Without a set, every logo is asked for.
 */
val LocalFailedLogos = staticCompositionLocalOf<MutableSet<String>?> { null }

/**
 * Gives [content] a set of the logos that failed in it, kept for as long as [content] stays
 * composed and the logos are not cleared ([LocalLogoClears]): a page wraps itself in it. Opened
 * again, or after Clear cache, the page asks again, so a logo stored since, after the logo store's
 * wait or Clear cache, shows (docs/design-system.md, station logos). Used on the main thread only,
 * as composition and the loader's callbacks are.
 */
@Composable
fun ProvideFailedLogos(content: @Composable () -> Unit) {
    val failed = remember(LocalLogoClears.current) { HashSet<String>() }
    CompositionLocalProvider(LocalFailedLogos provides failed, content)
}

/** How many lines past those on screen a list or grid asks for the logos of ahead. */
const val LINES_AHEAD = 5

/**
 * Asks for the logos of the next [LINES_AHEAD] lines of the lazy grid at [state], past the last on
 * screen, or before the first when it last scrolled back, so that they are ready as their rows
 * arrive (docs/data.md, fetching): as many items as that many lines hold in the grid's columns.
 * [station] gives the station of an item, null for one that is not a station or not loaded: a paged
 * list peeks ([loaded]), so that this loads no page. Each logo is asked for as [StationLogo] asks
 * for it, at [logoSize], so that the row finds it decoded.
 */
@Composable
fun PrefetchLogos(state: LazyGridState, logoSize: Dp, station: (index: Int) -> Station?) =
    PrefetchLogos(
        state,
        { state.layoutInfo.visibleItemsInfo.indexSpan { it.index } },
        { state.layoutInfo.maxSpan },
        logoSize,
        station,
    )

/** As [PrefetchLogos] for a lazy grid, for the lazy list at [state]: an item to a line. */
@Composable
fun PrefetchLogos(state: LazyListState, logoSize: Dp, station: (index: Int) -> Station?) =
    PrefetchLogos(
        state,
        { state.layoutInfo.visibleItemsInfo.indexSpan { it.index } },
        { 1 },
        logoSize,
        station,
    )

/**
 * Asks for the logos of the [LINES_AHEAD] lines, of [columns] items each, ahead of the items
 * [shown] on screen of the list that [scrolling] scrolls, while the screen is started. Each logo is
 * asked for once, through the logo store's image loader, so that its memory cache, the store's
 * shared downloads, its limits and its back-off all apply; a logo that failed on the page
 * ([LocalFailedLogos]) is not asked for. A request whose item has left both the screen and the
 * items ahead is cancelled: one passed in a fling leaves within the store's wait, so nothing is
 * sent for it, while one whose row is on screen goes on, as the row's own request shares its
 * download. Nothing is read in composition, so scrolling recomposes nothing.
 */
@Composable
private fun PrefetchLogos(
    scrolling: ScrollableState,
    shown: () -> IntRange,
    columns: () -> Int,
    logoSize: Dp,
    station: (index: Int) -> Station?,
) {
    val loader = LocalLogoLoader.current ?: return
    val failed = LocalFailedLogos.current
    val context = LocalContext.current
    val side = with(LocalDensity.current) { logoSize.roundToPx() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val stationAt by rememberUpdatedState(station)
    LaunchedEffect(loader, failed, context, side, lifecycle, LocalLogoClears.current) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            // The requests made, by logo address.
            val asked = HashMap<String, Disposable>()
            try {
                snapshotFlow {
                    val onScreen = shown()
                    val ahead =
                        logosAhead(
                            onScreen,
                            scrolling.lastScrolledBackward,
                            LINES_AHEAD * columns(),
                        )
                    ahead.mapNotNull(stationAt) to
                        onScreen.mapNotNullTo(HashSet()) { stationAt(it)?.favicon }
                }
                    .collect { (ahead, onScreen) ->
                        val wanted = onScreen + ahead.map { it.favicon }
                        asked.entries.removeAll { (favicon, request) ->
                            (favicon !in wanted).also { gone -> if (gone) request.dispose() }
                        }
                        ahead.forEach {
                            val favicon = it.favicon
                            if (
                                favicon.isNotEmpty() &&
                                    failed?.contains(favicon) != true &&
                                    favicon !in asked
                            ) {
                                asked[favicon] = loader.enqueue(logoRequest(context, it, side))
                            }
                        }
                    }
            } finally {
                asked.values.forEach(Disposable::dispose)
            }
        }
    }
}

/** The indices from the first of these items to the last, in a list sorted by [index]. */
private fun <T> List<T>.indexSpan(index: (T) -> Int): IntRange =
    if (isEmpty()) IntRange.EMPTY else index(first())..index(last())

/**
 * The [count] items ahead of those [shown] on screen: after the last, or before the first when the
 * list last scrolled [backward]. None while nothing shows. An index past the end is left to the
 * caller, whose items give no station there.
 */
internal fun logosAhead(shown: IntRange, backward: Boolean, count: Int): IntRange =
    when {
        shown.isEmpty() -> IntRange.EMPTY
        backward -> maxOf(0, shown.first - count) until shown.first
        else -> shown.last + 1..shown.last + count
    }

/**
 * The request [StationLogo] makes for [station]'s logo at [side] pixels square, as Coil's
 * [AsyncImage] makes it with [ContentScale.Crop], asked for ahead of its row.
 */
private fun logoRequest(context: Context, station: Station, side: Int): ImageRequest =
    ImageRequest.Builder(context)
        .data(station)
        .size(side)
        .scale(Scale.FILL)
        .precision(Precision.INEXACT)
        .ahead()
        .build()

/** The corners of a logo in a row: a rounded square. */
val LogoShape = RoundedCornerShape(percent = 30)

/**
 * A station's logo, at whatever size [modifier] gives it: the stored logo, cropped to [shape], or,
 * when the station has no usable logo, the radio icon in white on its own colour
 * (docs/design-system.md, station logos). It is decorative: the row or tile around it names the
 * station for TalkBack.
 */
@Composable
fun StationLogo(station: Station, modifier: Modifier = Modifier, shape: Shape = LogoShape) {
    val loader = LocalLogoLoader.current
    val failed = LocalFailedLogos.current
    // After Clear cache, shown as if for the first time, so the logo is asked for again.
    key(LocalLogoClears.current) {
        // A station with no logo address has no logo to ask for (docs/data.md, untidy data), and
        // one whose logo failed on this page has none to give: the radio icon shows at once,
        // rather than after a request that can only fail.
        var showIcon by
            remember(station, loader) {
                mutableStateOf(
                    loader == null ||
                        station.favicon.isEmpty() ||
                        failed?.contains(station.favicon) == true,
                )
            }
        val box = modifier.clip(shape)
        if (showIcon || loader == null) {
            NoLogo(station, box)
        } else {
            AsyncImage(
                model = station,
                contentDescription = null,
                imageLoader = loader,
                onError = {
                    failed?.add(station.favicon)
                    showIcon = true
                },
                contentScale = ContentScale.Crop,
                modifier = box.background(MaterialTheme.colorScheme.surfaceContainerHighest),
            )
        }
    }
}

/**
 * Draws the radio icon on the colour of [station], at the size share the notification's drawing
 * uses too, sized to the logo: it is part of the picture, which does not grow with text.
 */
@Composable
private fun NoLogo(station: Station, modifier: Modifier) {
    val icon = painterResource(NO_LOGO_ICON)
    val colour = remember(station.id) { Color(noLogoColour(station.id)) }
    val drawing = Modifier.drawWithCache {
        val side = size.minDimension * NO_LOGO_ICON_SHARE
        val tint = ColorFilter.tint(Color(NO_LOGO_ICON_COLOUR))
        onDrawBehind {
            drawRect(colour)
            translate((size.width - side) / 2f, (size.height - side) / 2f) {
                with(icon) { draw(Size(side, side), colorFilter = tint) }
            }
        }
    }
    Spacer(modifier.then(drawing))
}

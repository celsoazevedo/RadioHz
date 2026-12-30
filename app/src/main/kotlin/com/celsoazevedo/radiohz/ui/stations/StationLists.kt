package com.celsoazevedo.radiohz.ui.stations

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.stringResource
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.ui.components.AskForRowsOnScreen
import com.celsoazevedo.radiohz.ui.components.COULD_NOT_LOAD_MORE
import com.celsoazevedo.radiohz.ui.components.CouldNotLoadMore
import com.celsoazevedo.radiohz.ui.components.GroupItem
import com.celsoazevedo.radiohz.ui.components.GroupPlace
import com.celsoazevedo.radiohz.ui.components.ItemMenu
import com.celsoazevedo.radiohz.ui.components.ListStateContent
import com.celsoazevedo.radiohz.ui.components.LocalFavouriteActions
import com.celsoazevedo.radiohz.ui.components.LocalPageEnd
import com.celsoazevedo.radiohz.ui.components.LocalPlayerActions
import com.celsoazevedo.radiohz.ui.components.LocalWindowLayout
import com.celsoazevedo.radiohz.ui.components.MenuEntry
import com.celsoazevedo.radiohz.ui.components.PrefetchLogos
import com.celsoazevedo.radiohz.ui.components.StationRow
import com.celsoazevedo.radiohz.ui.components.StationRowPlaceholder
import com.celsoazevedo.radiohz.ui.components.besideIndex
import com.celsoazevedo.radiohz.ui.components.couldNotLoadMore
import com.celsoazevedo.radiohz.ui.components.listState
import com.celsoazevedo.radiohz.ui.components.loaded
import com.celsoazevedo.radiohz.ui.components.menuPlace
import com.celsoazevedo.radiohz.ui.components.rememberMenuPlace
import com.celsoazevedo.radiohz.ui.navigation.LocalFeatures
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.movesInTheList
import kotlin.math.roundToInt

/**
 * A station row of the Stations page: a tap plays the station through the player actions, which ask
 * first when a recording would end, and does not open Now playing; the row names it "Play" for
 * screen readers. The heart adds the favourite, or asks to remove it, through the favourite
 * actions, each with Undo; it is hidden while [favouriteIds] are not known. While [playing], the
 * row marks the playing station, as Favourites' rows do. [showSource] shows where a saved station
 * came from, as only the search results do.
 *
 * Playing takes the focus from the search bar, which hides the keyboard, so that it does not cover
 * the mini player and the results. With a keyboard the focus stays where it is, on the row: let go,
 * Android would give it to the bar.
 *
 * Press and hold, right-click, the keyboard's menu key and screen readers' "Open menu" open its
 * menu, as a favourite's opens (docs/features/stations.md, actions): Play; Edit station, which
 * calls [onEdit]; Set alarm, while alarms are on, which calls [onSetAlarm]; and Add to favourites
 * or Remove from favourites, as the heart does, while the heart shows. Remove from favourites is in
 * a section of its own, in the error colour, as in Favourites.
 */
@Composable
private fun StationsPageRow(
    station: Station,
    favouriteIds: Set<String>?,
    playing: Boolean,
    onEdit: (Station) -> Unit,
    onSetAlarm: (Station) -> Unit,
    showSource: Boolean = false,
    beside: Station? = null,
) {
    val actions = LocalPlayerActions.current
    val favourites = LocalFavouriteActions.current
    val isFavourite = favouriteIds?.let { station.id in it }
    val focus = LocalFocusManager.current
    val inputMode = LocalInputModeManager.current
    val play = {
        if (inputMode.inputMode == InputMode.Touch) focus.clearFocus()
        actions.playStation(station.id)
    }
    val toggleFavourite: () -> Unit = {
        isFavourite?.let { favourites.toggle(station.id, station.name, it) }
    }
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    val menuPlace = rememberMenuPlace()
    Box(Modifier.menuPlace(menuPlace, onOpen = { menuOpen = true })) {
        StationRow(
            station = station,
            isFavourite = isFavourite,
            onClick = play,
            onFavouriteClick = toggleFavourite,
            playing = playing,
            onLongClick = {
                menuPlace.takePress()
                menuOpen = true
            },
            onLongClickLabel = stringResource(R.string.open_menu),
            showSource = showSource,
            beside = beside,
        )
        fun entry(text: String, icon: Int, destructive: Boolean = false, action: () -> Unit) =
            MenuEntry(text, icon, destructive = destructive) {
                menuOpen = false
                action()
            }
        ItemMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
            place = menuPlace,
            sections =
                listOf(
                    listOfNotNull(
                        entry(
                            stringResource(R.string.play),
                            R.drawable.ic_play_circle,
                            action = play,
                        ),
                        entry(stringResource(R.string.edit_station), R.drawable.ic_edit) {
                            onEdit(station)
                        },
                        if (LocalFeatures.current.alarms) {
                            entry(stringResource(R.string.alarms_set), R.drawable.ic_alarm) {
                                onSetAlarm(station)
                            }
                        } else {
                            null
                        },
                        if (isFavourite == false) {
                            entry(
                                stringResource(R.string.add_to_favourites),
                                R.drawable.ic_favorite,
                                action = toggleFavourite,
                            )
                        } else {
                            null
                        },
                    ),
                    listOfNotNull(
                        if (isFavourite == true) {
                            entry(
                                stringResource(R.string.remove_from_favourites),
                                R.drawable.ic_heart_broken,
                                destructive = true,
                                action = toggleFavourite,
                            )
                        } else {
                            null
                        },
                    ),
                ),
        )
    }
}

/**
 * The grid every list of station rows on the Stations page is, and the rows of the Genres and
 * Countries pages: as many columns as the window has for station rows, filled row by row, so
 * TalkBack and Tab go across, then down. Each station is an item of its own, so scrolling composes
 * one line at a time, and the place [state] keeps is a station's, whatever the number of columns
 * when the page comes back. Each column is a group of its own, whose margins keep the columns apart
 * ([stationPlace]), and the two rows of a line are as tall as each other ([stationBeside]), so that
 * neither column has a gap under a shorter row. It ends clear of what is under the page
 * ([LocalPageEnd]).
 */
@Composable
fun StationGrid(
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberLazyGridState(),
    content: LazyGridScope.() -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(LocalWindowLayout.current.stationColumns),
        state = state,
        contentPadding = PaddingValues(bottom = LocalPageEnd.current),
        modifier = modifier,
        content = content,
    )
}

/** An item of a [StationGrid] across all its columns: the chips, a header. */
val fullWidth: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }

/**
 * The place in its group of the row at [index] of a list of [count] in a [StationGrid]: each column
 * a group, from the two numbers and the window's columns alone, so that a paged list reads no other
 * row for it.
 */
@Composable
internal fun stationPlace(index: Int, count: Int): GroupPlace =
    GroupPlace.inColumns(index, count, LocalWindowLayout.current.stationColumns)

/**
 * The index of the row beside the one at [index] of a list of [count] in a [StationGrid], whose
 * room it keeps, or null in one column ([besideIndex]).
 */
@Composable
internal fun stationBeside(index: Int, count: Int): Int? =
    besideIndex(index, count, LocalWindowLayout.current.stationColumns)

/**
 * A home section's few stations, or the stations the user added on their page, as items of a
 * [StationGrid], one group. [section] keeps this section's items apart from the others', since a
 * station can be in more than one; the station with [playingStationId] is marked in each. They come
 * and go as the home page's items do ([movesInTheList]). A row's menu's Edit station calls
 * [onEdit], and its Set alarm [onSetAlarm].
 */
fun LazyGridScope.sectionStations(
    section: Any,
    stations: List<Station>,
    favouriteIds: Set<String>?,
    playingStationId: String?,
    onEdit: (Station) -> Unit,
    onSetAlarm: (Station) -> Unit,
) {
    itemsIndexed(
        stations,
        key = { _, station -> "$section/${station.id}" },
        contentType = { _, _ -> STATION_ROW },
    ) { index, station ->
        GroupItem(stationPlace(index, stations.size), movesInTheList()) {
            val beside = stationBeside(index, stations.size)?.let(stations::get)
            StationsPageRow(
                station,
                favouriteIds,
                playing = station.id == playingStationId,
                onEdit = onEdit,
                onSetAlarm = onSetAlarm,
                beside = beside,
            )
        }
    }
}

/**
 * A full list or the search results: [items] in their list state ([ListStateContent]), loaded a
 * page at a time as the user scrolls, in a [StationGrid] whose place [state] keeps, one group in
 * each column, a row not loaded yet held at its place in it. [header], when given, shows over the
 * list in every state, the same as the state changes under it, and scrolls away with the stations
 * and back with them as far as [headerScroll] keeps. Retry is the paged items' own, as is that of
 * [CouldNotLoadMore], at the end while the next page cannot be fetched. [emptyDetail], when given,
 * shows under "No stations found". [showSource] is set for the search results, the one list whose
 * saved stations show where they came from. The station with [playingStationId] is marked; each row
 * is given only whether it is that station, so a new playing station recomposes only the rows it
 * changes. A row's menu's Edit station calls [onEdit], and its Set alarm [onSetAlarm].
 */
@Composable
fun PagedStations(
    items: LazyPagingItems<Station>,
    favouriteIds: Set<String>?,
    playingStationId: String?,
    onEdit: (Station) -> Unit,
    onSetAlarm: (Station) -> Unit,
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberLazyGridState(),
    header: (@Composable () -> Unit)? = null,
    headerScroll: HeaderScroll = remember { HeaderScroll() },
    emptyDetail: String? = null,
    showSource: Boolean = false,
) {
    val listState = items.listState
    val scrolls = if (header != null) Modifier.nestedScroll(headerScroll) else Modifier
    Column(modifier.fillMaxSize().then(scrolls)) {
        if (header != null) Box(headerScroll.shownPart()) { header() }
        ListStateContent(
            state = listState,
            emptyText = stringResource(R.string.stations_empty),
            errorText = stringResource(R.string.stations_error),
            onRetry = items::retry,
            modifier = Modifier.fillMaxWidth().weight(1f),
            emptyDetail = emptyDetail,
        ) { stations ->
            PrefetchLogos(state, Dimens.stationRowLogo, stations::loaded)
            AskForRowsOnScreen(stations, state)
            val loadMore = stations.couldNotLoadMore()
            StationGrid(state = state) {
                items(
                    count = stations.itemCount,
                    key = stations.itemKey { it.id },
                    contentType = stations.itemContentType { STATION_ROW },
                ) { index ->
                    val station = stations[index]
                    // Peeked, so that it loads no page: it is loaded with the line it is on.
                    val beside = stationBeside(index, stations.itemCount)?.let(stations::peek)
                    GroupItem(stationPlace(index, stations.itemCount)) {
                        if (station == null)
                            StationRowPlaceholder(beside = beside, showSource = showSource)
                        else
                            StationsPageRow(
                                station,
                                favouriteIds,
                                playing = station.id == playingStationId,
                                onEdit = onEdit,
                                onSetAlarm = onSetAlarm,
                                showSource = showSource,
                                beside = beside,
                            )
                    }
                }
                if (loadMore != null) {
                    item(
                        key = COULD_NOT_LOAD_MORE,
                        span = fullWidth,
                        contentType = COULD_NOT_LOAD_MORE,
                    ) {
                        CouldNotLoadMore(loadMore, stations::retry)
                    }
                }
            }
        }
    }
}

/** The content type of a station row in a lazy list. */
private const val STATION_ROW = "station"

/**
 * How far the header over a paged list ([PagedStations]) has scrolled away with the stations: as
 * they scroll towards their end it goes first, and it comes back once they are back at their start,
 * as their first item would. It stays outside the list, so that it is the same while the list's
 * state changes under it (docs/features/stations.md, motion), and at large text sizes it leaves the
 * stations the room. [Saver] keeps it with the page's saved state.
 */
@Stable
class HeaderScroll(gone: Float = 0f) : NestedScrollConnection {
    /** How much of the header has gone, in pixels: from 0, shown whole, to its height. */
    private var gone by mutableFloatStateOf(gone)

    /** The header's height when last measured, which [gone] cannot pass. */
    private var height = 0

    // Towards the end, the header goes before the stations scroll.
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
        if (available.y < 0) take(available.y) else Offset.Zero

    // Back at their start, the stations leave the rest of the scroll to the header.
    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ): Offset = if (available.y > 0) take(available.y) else Offset.Zero

    /** Moves the header by [delta], as far as it can go, and returns what it took. */
    private fun take(delta: Float): Offset {
        val next = (gone - delta).coerceIn(0f, height.toFloat())
        val taken = gone - next
        gone = next
        return Offset(0f, taken)
    }

    /**
     * The header's part that is still shown: it lays the header out whole, takes its height less
     * what has gone, and shows its lower part there, clipped. Read while laying out, so that a
     * scroll lays the page out again without composing it.
     */
    fun shownPart(): Modifier =
        Modifier.clipToBounds().layout { measurable, constraints ->
            val placeable = measurable.measure(constraints.copy(minHeight = 0))
            height = placeable.height
            val shown = placeable.height - gone.coerceAtMost(height.toFloat()).roundToInt()
            layout(placeable.width, shown) { placeable.place(0, shown - placeable.height) }
        }

    companion object {
        val Saver: Saver<HeaderScroll, Float> = Saver(save = { it.gone }, restore = ::HeaderScroll)
    }
}

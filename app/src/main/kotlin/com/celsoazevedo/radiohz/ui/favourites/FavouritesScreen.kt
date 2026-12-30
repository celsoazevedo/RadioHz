package com.celsoazevedo.radiohz.ui.favourites

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Favourite
import com.celsoazevedo.radiohz.data.model.FavouritesSort
import com.celsoazevedo.radiohz.data.model.FavouritesView
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.ui.components.GroupItem
import com.celsoazevedo.radiohz.ui.components.GroupPlace
import com.celsoazevedo.radiohz.ui.components.ItemMenu
import com.celsoazevedo.radiohz.ui.components.ListStateContent
import com.celsoazevedo.radiohz.ui.components.LocalFavouriteActions
import com.celsoazevedo.radiohz.ui.components.LocalPlayerActions
import com.celsoazevedo.radiohz.ui.components.LocalWindowLayout
import com.celsoazevedo.radiohz.ui.components.MenuEntry
import com.celsoazevedo.radiohz.ui.components.PageHeader
import com.celsoazevedo.radiohz.ui.components.PrefetchLogos
import com.celsoazevedo.radiohz.ui.components.RingRoom
import com.celsoazevedo.radiohz.ui.components.Selection
import com.celsoazevedo.radiohz.ui.components.SnackbarMessage
import com.celsoazevedo.radiohz.ui.components.SortLine
import com.celsoazevedo.radiohz.ui.components.StationRow
import com.celsoazevedo.radiohz.ui.components.StationTile
import com.celsoazevedo.radiohz.ui.components.WithPageEnd
import com.celsoazevedo.radiohz.ui.components.menuPlace
import com.celsoazevedo.radiohz.ui.components.rememberMenuPlace
import com.celsoazevedo.radiohz.ui.components.withoutBottom
import com.celsoazevedo.radiohz.ui.format.formatCount
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.LocalFeatures
import com.celsoazevedo.radiohz.ui.navigation.LocalSelectTab
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.navigation.PageBackHandler
import com.celsoazevedo.radiohz.ui.navigation.Tab
import com.celsoazevedo.radiohz.ui.navigation.TabReselectHandler
import com.celsoazevedo.radiohz.ui.navigation.editStationPage
import com.celsoazevedo.radiohz.ui.theme.CrossfadeContent
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.FadeThroughContent
import com.celsoazevedo.radiohz.ui.theme.Motion
import com.celsoazevedo.radiohz.ui.theme.movesInTheList
import java.text.NumberFormat

/**
 * The Favourites page (docs/features/favourites.md): the title with the app menu, the line with the
 * sort, the count and the list or grid switch, then the favourites in the list or the grid, in each
 * of their states, with Find stations under the empty state's message, which chooses the Stations
 * tab as the bar does ([LocalSelectTab]). In reorder mode each favourite has a drag handle, and
 * Done or Back finishes. The Favourites tab tapped while the page shows scrolls the favourites to
 * their top. A favourite's Edit station opens its page with [navigator].
 */
@Composable
fun FavouritesScreen(model: FavouritesViewModel, navigator: Navigator) {
    val state by model.state.collectAsStateWithLifecycle()
    val selectTab = LocalSelectTab.current
    val findStations = remember(selectTab) { { selectTab(Tab.Stations) } }
    // The favourite at the top of the list or the grid, where the other opens.
    var firstShown by rememberSaveable { mutableIntStateOf(0) }

    SnackbarMessage(state.message?.let { stringResource(it) }, model::messageShown)
    // Back ends reorder mode as Done does, and the selection as Close does, before it can leave the
    // page, while the page is the top of the back stack: once a page is opened over it, Back is
    // that page's.
    PageBackHandler(enabled = state.reordering, onBack = model::finishReordering)
    PageBackHandler(enabled = state.selected.isNotEmpty(), onBack = model::endSelection)
    val favouriteActions = LocalFavouriteActions.current
    val removeLabel = stringResource(R.string.remove_from_favourites)
    val selection =
        if (state.selected.isEmpty()) {
            null
        } else {
            Selection(
                count = state.selected.size,
                onClose = model::endSelection,
                onSelectAll = model::selectAll,
                actionLabel = removeLabel,
                onAction = {
                    // In the order shown, with their names, for the question and the snackbar.
                    val shown = (state.favourites as? ListState.Showing)?.items.orEmpty()
                    favouriteActions.removeAll(
                        shown
                            .filter { it.station.id in state.selected }
                            .map { it.station.id to it.station.name },
                    )
                },
            )
        }

    // Transparent, so the frame's background shows. Tagged with its destination, as every page
    // is, for the frame's tests.
    Scaffold(
        modifier = Modifier.testTag(Destination.Favourites.toString()),
        containerColor = Color.Transparent,
        topBar = {
            PageHeader(
                stringResource(R.string.tab_favourites),
                selection = selection,
                actions = {
                    // Done fades in as its room opens beside the title, and out as it closes.
                    AnimatedVisibility(
                        state.reordering,
                        enter = Motion.expandAcross,
                        exit = Motion.collapseAcross,
                    ) {
                        TextButton(
                            onClick = model::finishReordering,
                            shapes = ButtonDefaults.shapes(),
                            contentPadding = ButtonDefaults.TextButtonContentPadding,
                        ) {
                            Text(stringResource(R.string.favourites_done))
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding.withoutBottom()),
        ) {
            // The sort line shows with the favourites, so it comes and goes with them, in place.
            ListStateContent(
                state = state.favourites,
                emptyText = stringResource(R.string.favourites_empty),
                emptyDetail = stringResource(R.string.favourites_empty_detail),
                emptyAction = { FindStationsButton(findStations) },
                errorText = stringResource(R.string.favourites_error),
                onRetry = model::retry,
                modifier = Modifier.fillMaxSize(),
            ) { items ->
                Column {
                    SortAndView(state.sort, state.view, items.size, model)
                    // The list and the grid replace each other in place, each a lazy grid of its
                    // own, and so does each order another sort gives, each with its favourites; the
                    // one coming opens as far down as the one going showed its first favourite.
                    FadeThroughContent(
                        ShownAs(state.view, state.order, items),
                        Modifier.testTag(FAVOURITES_SHOWN),
                        contentKey = { it.view to it.order },
                    ) { (view, _, favourites) ->
                        // Read once, as the view comes, so that scrolling recomposes nothing.
                        val first = Snapshot.withoutReadObservation { firstShown }
                        val grid = rememberLazyGridState(first)
                        LaunchedEffect(grid) {
                            snapshotFlow { grid.firstVisibleItemIndex }.collect { firstShown = it }
                        }
                        // The Favourites tab tapped while the page shows: back to the top, the
                        // selection and reorder mode staying as they are.
                        TabReselectHandler(Tab.Favourites) { Motion.scrollToTop(grid) }
                        val bottom = padding.calculateBottomPadding()
                        BoxWithConstraints {
                            val columns =
                                if (view == FavouritesView.Grid) {
                                    // A tile's name, as StationTile writes it, at the user's text
                                    // size.
                                    val name = MaterialTheme.typography.bodyMediumEmphasized
                                    with(LocalDensity.current) {
                                        tilesAcross(
                                            most = LocalWindowLayout.current.gridColumns,
                                            width = maxWidth - Dimens.pageMargin * 2,
                                            height = maxHeight - GRID_TOP - bottom,
                                            nameSize = name.fontSize.toDp(),
                                            nameLine = name.lineHeight.toDp(),
                                        )
                                    }
                                } else {
                                    LocalWindowLayout.current.stationColumns
                                }
                            // A tile's logo is as wide as the tile.
                            val logo =
                                if (view == FavouritesView.Grid) {
                                    (maxWidth -
                                        Dimens.pageMargin * 2 -
                                        Dimens.gridGap * (columns - 1)) / columns
                                } else {
                                    Dimens.stationRowLogo
                                }
                            PrefetchLogos(grid, logo) { favourites.getOrNull(it)?.station }
                            WithPageEnd(
                                padding,
                                if (view == FavouritesView.Grid) RingRoom else 0.dp,
                            ) {
                                Favourites(
                                    favourites,
                                    view,
                                    state,
                                    grid,
                                    columns,
                                    bottom,
                                    model,
                                    navigator,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The favourites [items] in [view] and in the order numbered [order] ([FavouritesState.order]). */
private data class ShownAs(val view: FavouritesView, val order: Int, val items: List<Favourite>)

/** The test tag of the favourites under the sort line, in the list or the grid. */
internal const val FAVOURITES_SHOWN = "favourites_shown"

/** The sort button with its menu, the station count, and the switch between list and grid. */
@Composable
private fun SortAndView(
    sort: FavouritesSort,
    view: FavouritesView,
    count: Int,
    model: FavouritesViewModel,
) {
    val sorts = FavouritesSort.entries
    val toGrid = view == FavouritesView.List
    SortLine(
        sorts = sorts.map { stringResource(it.label) },
        selected = sorts.indexOf(sort),
        onSort = { model.sortBy(sorts[it]) },
        count = formatCount(LocalResources.current, R.plurals.favourites_stations, count),
    ) {
        IconButton(
            onClick = { model.show(if (toGrid) FavouritesView.Grid else FavouritesView.List) },
            shapes = IconButtonDefaults.shapes(),
        ) {
            CrossfadeContent(toGrid) { grid ->
                Icon(
                    painterResource(if (grid) R.drawable.ic_grid_view else R.drawable.ic_view_list),
                    stringResource(
                        if (grid) R.string.favourites_show_grid else R.string.favourites_show_list,
                    ),
                )
            }
        }
    }
}

/** The name of each sort, on the sort button and in its menu. */
private val FavouritesSort.label: Int
    @StringRes
    get() =
        when (this) {
            FavouritesSort.YourOrder -> R.string.favourites_sort_your_order
            FavouritesSort.Name -> R.string.favourites_sort_name
            FavouritesSort.RecentlyPlayed -> R.string.favourites_sort_recently_played
            FavouritesSort.RecentlyAdded -> R.string.favourites_sort_recently_added
        }

/** The space above the grid's first row of tiles. */
private val GRID_TOP = 4.dp

/**
 * The favourites [items] in [view], in [columns]: a list of station rows (in two columns from
 * medium width), one group in each column, or a grid of tiles (as many across as [tilesAcross]
 * gives), keyed by station, only those on screen composed, each opening its Edit station with
 * [navigator]. The page keeps its own copy of [items], which a drag reorders as it goes; it is
 * replaced whenever the favourites change, as when the drop has been saved.
 */
@Composable
private fun Favourites(
    items: List<Favourite>,
    view: FavouritesView,
    state: FavouritesState,
    grid: LazyGridState,
    columns: Int,
    bottom: Dp,
    model: FavouritesViewModel,
    navigator: Navigator,
) {
    val asGrid = view == FavouritesView.Grid
    // The last move by a key or an action, where the favourite moved is hidden while it moves. Not
    // state: read only as the favourites or a favourite's place change, which may be after
    // [stepped] has done its work.
    val lastStep = remember { arrayOfNulls<Step>(1) }
    val shown =
        remember(items) {
            val step = lastStep[0]
            if (step != null && !step.landed && items.getOrNull(step.to)?.station?.id == step.id) {
                step.landed = true
                // A lazy grid keeps its first visible item in place when its items change. When
                // the step moves that item, or onto its place, the grid would scroll after it;
                // keep it still, as a drag does.
                Snapshot.withoutReadObservation {
                    val first = grid.firstVisibleItemIndex
                    if (first == step.from || first == step.to) {
                        grid.requestScrollToItem(first, grid.firstVisibleItemScrollOffset)
                    }
                }
            }
            items.toMutableStateList()
        }
    val reordering = rememberReordering(grid)
    var menuFor by rememberSaveable { mutableStateOf<String?>(null) }
    // The favourite last moved by a key or an accessibility action, and the place it was moved
    // to: once the favourites show it there, the grid scrolls to keep it on screen.
    var stepped by remember { mutableStateOf<Pair<String, Int>?>(null) }
    // Where the dragged favourite was picked up, and the place it was last moved to. The drop
    // saves that place, even if the favourites changed meanwhile and replaced the page's copy.
    var pickedFrom by remember { mutableIntStateOf(-1) }
    var draggedTo by remember { mutableIntStateOf(-1) }
    // The favourite to take keyboard focus: the one after a favourite removed while it had focus,
    // so the focus stays in the list rather than going back to the top of the page.
    var focusOn by remember { mutableStateOf<String?>(null) }
    // Read when a favourite is removed, so the favourites' callbacks need not change with the copy.
    val current by rememberUpdatedState(shown)
    val favouriteActions = LocalFavouriteActions.current
    // Asks first; the focus moves on only after Remove, so Cancel leaves it where it was.
    val remove = { station: Station, hadFocus: Boolean ->
        favouriteActions.remove(station.id, station.name) {
            if (hadFocus) {
                val index = current.indexOfFirst { it.station.id == station.id }
                focusOn =
                    (current.getOrNull(index + 1) ?: current.getOrNull(index - 1))?.station?.id
            }
        }
    }
    val resources = LocalResources.current
    val numbers =
        remember(resources) { NumberFormat.getIntegerInstance(resources.configuration.locales[0]) }

    // A menu chosen for a favourite that has gone is closed, so it does not open by itself if the
    // favourite comes back.
    LaunchedEffect(items) {
        if (menuFor != null && items.none { it.station.id == menuFor }) menuFor = null
    }

    LaunchedEffect(stepped, items) {
        val (id, to) = stepped ?: return@LaunchedEffect
        if (items.getOrNull(to)?.station?.id != id) return@LaunchedEffect
        stepped = null
        val visible = grid.layoutInfo.visibleItemsInfo
        if (visible.isEmpty()) return@LaunchedEffect
        when {
            to < visible.first().index -> grid.scrollToItem(to)
            to > visible.last().index ->
                grid.scrollToItem((to - visible.size + columns).coerceAtLeast(0))
        }
    }

    val margin = if (asGrid) Dimens.pageMargin else 0.dp
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        state = grid,
        contentPadding =
            PaddingValues(
                start = margin,
                end = margin,
                top = if (asGrid) GRID_TOP else 0.dp,
                bottom = bottom + if (asGrid) Dimens.pageMargin else 8.dp,
            ),
        horizontalArrangement =
            if (asGrid) Arrangement.spacedBy(Dimens.gridGap) else Arrangement.Start,
        verticalArrangement = if (asGrid) Arrangement.spacedBy(Dimens.gridGap) else Arrangement.Top,
        modifier = Modifier.fillMaxSize(),
    ) {
        itemsIndexed(shown, key = { _, it -> it.station.id }, contentType = { _, _ -> asGrid }) {
            index,
            favourite ->
            val id = favourite.station.id
            val moveTo = { to: Int ->
                lastStep[0] = Step(id, index, to)
                stepped = id to to
                model.move(id, to)
            }
            // The whole favourite drags at once, its handle included.
            val drag =
                rememberItemDrag(
                    key = id,
                    reordering = reordering,
                    columns = columns,
                    onPickUp = {
                        pickedFrom = index
                        draggedTo = index
                        // Under another sort the order shown becomes "Your order" now, so the drop
                        // is saved in the order it was made in.
                        if (state.sort != FavouritesSort.YourOrder) model.move(id, index)
                    },
                    // Found by its key, in case the copy changed since the grid laid it out.
                    moveTo = { to ->
                        val from = shown.indexOfFirst { it.station.id == id }
                        if (from >= 0 && to in shown.indices) {
                            shown.add(to, shown.removeAt(from))
                            draggedTo = to
                        }
                    },
                    onDrop = { if (draggedTo != pickedFrom) model.move(id, draggedTo) },
                )
            val playing = id == state.playingStationId
            FavouriteItem(
                favourite = favourite,
                ticked = if (state.selected.isEmpty()) null else id in state.selected,
                index = index,
                columns = columns,
                place = if (asGrid) null else GroupPlace.inColumns(index, shown.size, columns),
                stepped = { from, to ->
                    lastStep[0].let { it?.id == id && it.from == from && it.to == to }
                },
                asGrid = asGrid,
                playing = playing,
                menuOpen = menuFor == id,
                onMenu = { menuFor = if (it) id else null },
                onRemove = { hadFocus -> remove(favourite.station, hadFocus) },
                takeFocus = focusOn == id,
                onFocusTaken = { focusOn = null },
                model = model,
                navigator = navigator,
                lifted = reordering.isLifted(id),
                drawnOffset = { reordering.offsetOf(id) },
                moves =
                    if (!state.reordering) {
                        null
                    } else {
                        Moves(
                            up = if (index > 0) ({ moveTo(index - 1) }) else null,
                            down = if (index < shown.lastIndex) ({ moveTo(index + 1) }) else null,
                            // A playing tile's place replaces its state, so it says both.
                            place =
                                resources.getQuantityString(
                                    if (playing && asGrid) R.plurals.favourites_playing_place
                                    else R.plurals.favourites_place,
                                    shown.size,
                                    numbers.format(index + 1),
                                    numbers.format(shown.size),
                                ),
                        )
                    },
                drag = drag,
                handle = { modifier, onBackground, tint ->
                    DragHandle(
                        key = id,
                        columns = columns,
                        onStep = { step ->
                            // Up from the top row stays; down from the last row stays, and down
                            // onto a shorter last row goes to its end.
                            val to = index + step
                            when {
                                to in shown.indices -> moveTo(to)
                                step == columns &&
                                    columns > 1 &&
                                    index / columns < shown.lastIndex / columns ->
                                    moveTo(shown.lastIndex)
                            }
                        },
                        modifier = modifier,
                        onBackground = onBackground,
                        tint = tint,
                    )
                },
            )
        }
    }
}

/** Find stations, which opens the Stations tab, as choosing the tab does, through [onClick]. */
@Composable
private fun FindStationsButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    FilledTonalButton(
        onClick = onClick,
        shapes = ButtonDefaults.shapes(),
        contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
        modifier = modifier,
    ) {
        Icon(
            painterResource(R.drawable.ic_search),
            contentDescription = null,
            modifier = Modifier.size(ButtonDefaults.IconSize),
        )
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(stringResource(R.string.favourites_find_stations))
    }
}

/**
 * A move by a key or an action of the favourite [id] from the place [from] to [to], [landed] once
 * the favourites show it there.
 */
private class Step(val id: String, val from: Int, val to: Int) {
    var landed = false
}

/**
 * What reorder mode gives a favourite for screen readers: Move up and Move down, each null where
 * the favourite cannot move, and its [place] in the order, read as its state, so a move is heard.
 * Equal when nothing in it changed, so a move recomposes only the favourites whose place changed.
 */
private data class Moves(val up: (() -> Unit)?, val down: (() -> Unit)?, val place: String)

/**
 * One favourite: a station row or a tile. A tap plays it, through the player actions that ask first
 * while recording; press and hold or right-click opens its menu (Select, Play, Edit station and Set
 * alarm, which open their pages with [navigator], Reorder, Remove from favourites) where it was
 * pressed, and the keyboard's menu key at its start. While [ticked] is not null, the page is
 * selecting: it shows its tick, and a tap, or press and hold, selects it or leaves it out. Removing
 * it, by its heart or its menu, calls [onRemove] with whether it had keyboard focus; with
 * [takeFocus] it takes the focus, then calls [onFocusTaken]. With [moves], in reorder mode, it
 * shows the drag [handle] and offers Move up and Move down to screen readers, with its place as its
 * state; then it is for moving alone: a tap does nothing, its menu does not open, and the whole of
 * it, its handle included, drags at once, by [drag]. While [lifted], dragged or settling into its
 * place after the drop, it is drawn above the others at [drawnOffset], on the page's colour, which
 * hides what it passes over. At [index] among [columns], it is hidden while it moves to another
 * row, or while it makes a move that [stepped] says a key or an action made ([hiddenWhileMoving]).
 * In the list it is an item of its column's group at [place]; dragged, it keeps the corners of the
 * place it would be dropped in, which change as it passes the others, so that it shows where it
 * will land and the drop changes nothing in its look. In two columns its row is as tall as a row
 * can be, as every row of the list is.
 */
@Composable
private fun LazyGridItemScope.FavouriteItem(
    favourite: Favourite,
    ticked: Boolean?,
    index: Int,
    columns: Int,
    place: GroupPlace?,
    stepped: (from: Int, to: Int) -> Boolean,
    asGrid: Boolean,
    playing: Boolean,
    menuOpen: Boolean,
    onMenu: (open: Boolean) -> Unit,
    onRemove: (hadFocus: Boolean) -> Unit,
    takeFocus: Boolean,
    onFocusTaken: () -> Unit,
    model: FavouritesViewModel,
    navigator: Navigator,
    lifted: Boolean,
    drawnOffset: () -> Offset,
    moves: Moves?,
    drag: Modifier,
    handle: @Composable (Modifier, onBackground: Boolean, tint: Color) -> Unit,
) {
    val player = LocalPlayerActions.current
    val station = favourite.station
    val toggle = { model.toggle(station.id) }
    val play = { player.playStation(station.id) }
    val menuPlace = rememberMenuPlace()
    val openMenu = {
        menuPlace.takePress()
        onMenu(true)
    }
    // Never both selecting and reordering.
    val onTap =
        when {
            ticked != null -> toggle
            moves != null -> null
            else -> play
        }
    val onHold =
        when {
            ticked != null -> toggle
            moves != null -> null
            else -> openMenu
        }
    val tapLabel =
        when (ticked) {
            null -> stringResource(R.string.play)
            true -> stringResource(R.string.deselect)
            false -> stringResource(R.string.select)
        }
    val holdLabel = if (ticked != null) tapLabel else stringResource(R.string.open_menu)
    val moveUp = stringResource(R.string.favourites_move_up)
    val moveDown = stringResource(R.string.favourites_move_down)
    val focus = remember { FocusRequester() }
    // Whether it, its heart or its handle has keyboard focus.
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(takeFocus) {
        if (takeFocus) {
            focus.requestFocus()
            onFocusTaken()
        }
    }
    val actions =
        if (moves == null) {
            Modifier
        } else {
            Modifier.semantics {
                stateDescription = moves.place
                customActions =
                    listOfNotNull(
                        moves.up?.let { up ->
                            CustomAccessibilityAction(moveUp) {
                                up()
                                true
                            }
                        },
                        moves.down?.let { down ->
                            CustomAccessibilityAction(moveDown) {
                                down()
                                true
                            }
                        },
                    )
            }
        }
    // Set on the box that holds the row or tile and its handle, so that a press on either drags.
    val dragged = if (moves == null) Modifier else drag
    val opacity = hiddenWhileMoving(index, columns, stepped, lifted)
    val page = MaterialTheme.colorScheme.surface
    Box(
        // The favourite dragged, or settling after the drop, follows the pointer and then its own
        // settling, not a move to each place it passes.
        movesInTheList(moves = !lifted)
            .zIndex(if (lifted) 1f else 0f)
            // The layer that moves it is the one that hides it, so that hiding adds no layer.
            .graphicsLayer {
                val offset = drawnOffset()
                translationX = offset.x
                translationY = offset.y
                alpha = if (lifted) 1f else opacity.value
            }
            .then(if (lifted) Modifier.background(page) else Modifier)
            .focusRequester(focus)
            .onFocusChanged { focused = it.hasFocus }
            .menuPlace(menuPlace, onOpen = { if (ticked == null && moves == null) onMenu(true) })
            // A tile fills this box; a row's box, below, leaves out its group's margins.
            .then(if (asGrid) dragged else Modifier),
    ) {
        if (asGrid) {
            StationTile(
                station = station,
                onClick = onTap,
                modifier = actions,
                playing = playing,
                onLongClick = onHold,
                onLongClickLabel = holdLabel,
                ticked = ticked,
                onClickLabel = tapLabel,
            )
            // The handle fades in and out over the logo, in the room of the handle, kept for it.
            CrossfadeContent(
                moves != null,
                Modifier.align(Alignment.TopStart),
                room = { handle(Modifier, true, Color.Unspecified) },
            ) {
                if (it) handle(Modifier, true, Color.Unspecified)
            }
        } else {
            // In reorder mode the handle takes the heart's place, each cross-fading into the other,
            // so that the row keeps its width, and its lines their lines, at every text size. On
            // the playing station's highlight it takes the highlight's own colour, as the heart.
            val handleTint =
                if (playing) MaterialTheme.colorScheme.onPrimaryContainer else Color.Unspecified
            GroupItem(checkNotNull(place)) {
                Box(dragged, contentAlignment = Alignment.CenterEnd) {
                    StationRow(
                        station = station,
                        // Hidden, its room kept, while the handle is shown.
                        isFavourite = if (moves == null) true else null,
                        onClick = onTap,
                        onFavouriteClick = { onRemove(focused) },
                        modifier = actions,
                        showLabels = false,
                        playing = playing,
                        onLongClick = onHold,
                        onLongClickLabel = holdLabel,
                        onClickLabel = tapLabel,
                        ticked = ticked,
                        tallest = columns > 1,
                    )
                    CrossfadeContent(
                        moves != null,
                        Modifier.padding(end = Dimens.iconButtonEnd),
                        room = { handle(Modifier, false, handleTint) },
                    ) {
                        if (it) handle(Modifier, false, handleTint)
                    }
                }
            }
        }
        ItemMenu(
            expanded = menuOpen,
            onDismissRequest = { onMenu(false) },
            place = menuPlace,
            sections =
                listOf(
                    listOfNotNull(
                        MenuEntry(stringResource(R.string.select), R.drawable.ic_check_circle) {
                            onMenu(false)
                            model.select(station.id)
                        },
                        MenuEntry(stringResource(R.string.play), R.drawable.ic_play_circle) {
                            onMenu(false)
                            play()
                        },
                        MenuEntry(stringResource(R.string.edit_station), R.drawable.ic_edit) {
                            onMenu(false)
                            navigator.navigate(editStationPage(station))
                        },
                        if (LocalFeatures.current.alarms) {
                            MenuEntry(stringResource(R.string.alarms_set), R.drawable.ic_alarm) {
                                onMenu(false)
                                navigator.navigate(Destination.SetAlarm(station.id))
                            }
                        } else {
                            null
                        },
                        MenuEntry(
                            stringResource(R.string.favourites_reorder),
                            R.drawable.ic_drag_indicator,
                        ) {
                            onMenu(false)
                            model.startReordering()
                        },
                    ),
                    listOf(
                        MenuEntry(
                            stringResource(R.string.remove_from_favourites),
                            R.drawable.ic_heart_broken,
                            destructive = true,
                        ) {
                            onMenu(false)
                            onRemove(focused)
                        },
                    ),
                ),
        )
    }
}

/**
 * The opacity of a favourite at [index] among [columns]: 1, except from the frame on which it moves
 * to another row in more than one column, where it would cross those moving along their row, or
 * makes a move that [stepped] says a key or an action made, where it would cross those it passes.
 * Then it is hidden while it moves, its node moving steadily all the same, so that it keeps its
 * key, its place and screen readers' focus, and fades in at its new place only once the move is
 * over. Never while [lifted], when it follows the pointer.
 */
@Composable
private fun hiddenWhileMoving(
    index: Int,
    columns: Int,
    stepped: (from: Int, to: Int) -> Boolean,
    lifted: Boolean,
): Animatable<Float, *> {
    // Its place when last composed, and how many moves have hidden it since it came. Not state:
    // written while composing, they change only with [index], which composes this again.
    val last = remember { intArrayOf(index, 0) }
    if (index != last[0]) {
        val anotherRow = columns > 1 && index / columns != last[0] / columns
        if (!lifted && (anotherRow || stepped(last[0], index))) last[1]++
        last[0] = index
    }
    val hidden = last[1]
    // A new opacity for each move that hides it: hidden from its first frame, before any effect.
    val opacity = remember(hidden) { Animatable(if (hidden == 0) 1f else 0f) }
    LaunchedEffect(opacity) { opacity.animateTo(1f, Motion.fadeInAfterMove()) }
    return opacity
}

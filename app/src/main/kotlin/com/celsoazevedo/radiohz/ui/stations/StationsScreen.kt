package com.celsoazevedo.radiohz.ui.stations

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.SECTION_LENGTH
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.SearchSort
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.ui.components.GroupItem
import com.celsoazevedo.radiohz.ui.components.GroupPlace
import com.celsoazevedo.radiohz.ui.components.ListStateContent
import com.celsoazevedo.radiohz.ui.components.LoadingState
import com.celsoazevedo.radiohz.ui.components.LocalStationSearches
import com.celsoazevedo.radiohz.ui.components.LocalWindowLayout
import com.celsoazevedo.radiohz.ui.components.PageHeader
import com.celsoazevedo.radiohz.ui.components.PrefetchLogos
import com.celsoazevedo.radiohz.ui.components.RemovableChip
import com.celsoazevedo.radiohz.ui.components.SearchBar
import com.celsoazevedo.radiohz.ui.components.SectionHeader
import com.celsoazevedo.radiohz.ui.components.Shortcut
import com.celsoazevedo.radiohz.ui.components.ShortcutRow
import com.celsoazevedo.radiohz.ui.components.SortLine
import com.celsoazevedo.radiohz.ui.components.StationRowPlaceholder
import com.celsoazevedo.radiohz.ui.components.WithPageEnd
import com.celsoazevedo.radiohz.ui.components.collectAsLazyPagingItemsWhileStarted
import com.celsoazevedo.radiohz.ui.components.rememberKeyboardUp
import com.celsoazevedo.radiohz.ui.components.retryNamed
import com.celsoazevedo.radiohz.ui.components.withoutBottom
import com.celsoazevedo.radiohz.ui.format.countryName
import com.celsoazevedo.radiohz.ui.format.flag
import com.celsoazevedo.radiohz.ui.format.languageName
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.LocalPagePlace
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.navigation.PageBackHandler
import com.celsoazevedo.radiohz.ui.navigation.Tab
import com.celsoazevedo.radiohz.ui.navigation.TabReselectHandler
import com.celsoazevedo.radiohz.ui.navigation.editStationPage
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.FadeThroughContent
import com.celsoazevedo.radiohz.ui.theme.Motion
import com.celsoazevedo.radiohz.ui.theme.movesInTheList

/**
 * The Stations page (docs/features/stations.md): the title with the app menu and the search bar
 * stay at the top; under them, the home page (genres, countries and sections), or the search
 * results once a search is due. The filters open over the page. The page holds Back, and keeps its
 * short lists fresh, only while it is the top of the back stack ([LocalPagePlace]): not once a page
 * is opened over it, though it is drawn under that page until the move ends.
 */
@Composable
fun StationsScreen(model: StationsViewModel, navigator: Navigator, modifier: Modifier = Modifier) {
    // "Popular in <language>" follows the language the page is shown in.
    val locale = LocalConfiguration.current.locales[0]
    LaunchedEffect(model, locale) { model.showIn(locale) }
    val state by model.state.collectAsStateWithLifecycle()
    val open = { list: ListKey -> navigator.navigate(Destination.StationList(list)) }
    // A row's menu's Edit station and Set alarm, on the home page and in the search results alike.
    // An Icecast entry is copied first: their page then opens only if this one is still on top,
    // never over a page the user has opened meanwhile.
    val place = LocalPagePlace.current
    val openFor = { station: Station, page: Destination ->
        model.openStored(station) { if (place.onTop) navigator.navigate(page) }
    }
    val edit = { station: Station -> openFor(station, editStationPage(station)) }
    val setAlarm = { station: Station -> openFor(station, Destination.SetAlarm(station.id)) }
    val text = rememberTextFieldState()
    // How many times Back has cleared a search. Each time the home page is a new one, shown from
    // its top as the page opens; the number is kept with the page, so that after the process ends
    // the home page comes back at its place.
    var cleared by rememberSaveable { mutableIntStateOf(0) }
    val focus = LocalFocusManager.current
    // Whether the keyboard is up, read when Back comes: up while it is up or rising, and not once
    // it has begun to go down, which takes a few hundred milliseconds, while it still shows.
    val keyboardUp = rememberKeyboardUp()
    val keyboard = LocalSoftwareKeyboardController.current
    // Back with a search showing, text in the bar or a filter set, clears it and shows the page as
    // it opens; the next Back leaves the page as usual. The sort shows only over the results, so
    // it does not hold Back of its own, but it goes with the rest. With the keyboard up, Back
    // closes it and nothing else, as Android's own first Back does, and the next Back clears, also
    // while the keyboard is still going down: Android asks the handler switched on last first,
    // and the first letter typed switches this one on after the keyboard has risen; Escape comes
    // here too. With a keyboard the focus stays where it is, as a search field's Escape
    // leaves it: let go in keyboard mode, Android gives it back to the first thing that takes it,
    // the bar, whose focus would raise the phone's keyboard again. For that reason, on what the
    // cleared search takes away (Clear search, or what shows under the bar), the focus goes to the
    // filter button, the last of the bar's controls.
    val inputMode = LocalInputModeManager.current
    val filterButton = remember { FocusRequester() }
    // The app menu's Add a station, searching the directory, opens the page with the search bar
    // focused, which raises the keyboard. Asked for once the page is laid out, a frame after it
    // is composed, when the bar can take the focus.
    val searchField = remember { FocusRequester() }
    val searches = LocalStationSearches.current
    LaunchedEffect(searches) {
        searches.collect {
            withFrameNanos {}
            searchField.requestFocus()
            keyboard?.show()
        }
    }
    var clearFocused by remember { mutableStateOf(false) }
    var contentFocused by remember { mutableStateOf(false) }
    PageBackHandler(enabled = text.text.isNotEmpty() || state.filters.anySet) {
        if (keyboardUp.value) {
            keyboard?.hide()
        } else {
            when {
                inputMode.inputMode == InputMode.Touch -> focus.clearFocus()
                clearFocused || contentFocused -> filterButton.requestFocus()
            }
            text.clearText()
            model.clearSearch()
            cleared++
        }
    }
    // The Stations tab tapped while the page shows: the bar lets go of its focus, so the keyboard
    // goes down, and a search showing is cleared. Results give way to the home page from its top,
    // as Back gives it; a home page shown under text too short for a search stays, and scrolls to
    // its top as it does with no search ([HomePage]). With a keyboard the focus is on the tab.
    TabReselectHandler(Tab.Stations) {
        if (inputMode.inputMode == InputMode.Touch) focus.clearFocus()
        if (text.text.isNotEmpty() || state.filters.anySet) {
            text.clearText()
            model.clearSearch()
            if (state.content == Content.Results) cleared++
        }
    }
    // While Stations is the page the user is on, the top of the back stack, with the app shown, its
    // short lists are kept fresh: each is checked as the page shows, and so again each time it
    // shows again, and when the phone comes back online meanwhile.
    val current = place.onTop
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(model, current, lifecycle) {
        if (current) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { model.keepListsFresh() }
    }
    // Transparent, so the frame's background shows.
    Scaffold(
        modifier = modifier,
        containerColor = Color.Transparent,
        topBar = {
            Column {
                PageHeader(stringResource(R.string.tab_stations))
                StationsSearchBar(
                    text,
                    model,
                    filtersOpen = state.filterPage != null,
                    filterButton = filterButton,
                    onClearFocus = { clearFocused = it },
                    modifier = Modifier.focusRequester(searchField),
                )
            }
        },
    ) { contentPadding ->
        // The home page, its loading indicator and the search results replace one another in
        // place. The indicator goes at once; so do the results, whose rows the paged list no
        // longer holds once no search is due. A home page cleared by Back is replaced by a new
        // one in the same way.
        FadeThroughContent(
            state to cleared,
            Modifier.padding(contentPadding.withoutBottom()).onFocusChanged {
                contentFocused = it.hasFocus
            },
            contentKey = { (state, cleared) -> contentKey(state.content, cleared) },
            goesAtOnce = { (state, _) -> state.content != Content.Home },
        ) { (shown, _) ->
            WithPageEnd(contentPadding) {
                when (shown.content) {
                    Content.Loading -> LoadingState(Modifier.fillMaxSize())
                    Content.Home ->
                        HomePage(
                            checkNotNull(shown.home),
                            shown,
                            model,
                            open,
                            navigator::navigate,
                            edit,
                            setAlarm,
                        )
                    Content.Results -> SearchResults(shown, model, edit, setAlarm)
                }
            }
        }
    }
    if (state.filterPage != null) FilterSheet(state, model)
}

/**
 * The page's [SearchBar]: "Search stations", with Clear search while it has text, then the filter
 * button, at its end. Its [text] is kept with the screen's saved state and passed to the view model
 * as it changes; the keyboard's search key searches at once. The search key and the filter button
 * take the focus from the bar, which hides the keyboard; otherwise the bar would take the focus
 * back when the filters close, and the keyboard would rise over the results. Opened with a
 * keyboard, the filters give the focus back to the filter button once they close ([filtersOpen]
 * false again), as to what opened them. The filter button takes the focus from [filterButton];
 * whether Clear search has it goes to [onClearFocus]. [modifier] is the field's.
 */
@Composable
private fun StationsSearchBar(
    text: TextFieldState,
    model: StationsViewModel,
    filtersOpen: Boolean,
    filterButton: FocusRequester,
    onClearFocus: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(text) { snapshotFlow { text.text.toString() }.collect(model::onTextChange) }
    val focus = LocalFocusManager.current
    val inputMode = LocalInputModeManager.current
    var refocusFilters by remember { mutableStateOf(false) }
    LaunchedEffect(filtersOpen, refocusFilters) {
        if (!filtersOpen && refocusFilters) {
            filterButton.requestFocus()
            refocusFilters = false
        }
    }
    SearchBar(
        text,
        stringResource(R.string.stations_search),
        // Clear of a navigation bar or a display cut-out at the side, as the header above is.
        modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        onKeyboardAction = {
            model.search(text.text.toString())
            focus.clearFocus()
        },
        onClearFocus = onClearFocus,
    ) {
        IconButton(
            onClick = {
                refocusFilters = inputMode.inputMode == InputMode.Keyboard
                focus.clearFocus()
                model.openFilterPage(FilterPage.Filters)
            },
            shapes = IconButtonDefaults.shapes(),
            modifier = Modifier.focusRequester(filterButton),
        ) {
            Icon(painterResource(R.drawable.ic_tune), stringResource(R.string.stations_filters))
        }
    }
}

/**
 * The home page, in a [StationGrid]: the genres, then the countries, each a row of shortcuts under
 * a header that opens the page of them all ([openPage]), then the sections, each with a header that
 * opens its full list, and last, while the user has added stations, theirs, whose header opens Your
 * stations. The Stations tab tapped while it shows scrolls it to its top. A row's menu's Edit
 * station calls [onEdit], and its Set alarm [onSetAlarm].
 */
@Composable
private fun HomePage(
    home: Home,
    state: StationsState,
    model: StationsViewModel,
    open: (ListKey) -> Unit,
    openPage: (Destination) -> Unit,
    onEdit: (Station) -> Unit,
    onSetAlarm: (Station) -> Unit,
) {
    // Inside the Scaffold's padding, but for its bottom: the list is clipped at its own bounds, so
    // its rows never show under the header or the status bar.
    val grid = rememberLazyGridState()
    TabReselectHandler(Tab.Stations) { Motion.scrollToTop(grid) }
    // The station of each item of the grid below, in its order: the genres, the countries, then
    // each section's header and its stations, and those of the user's.
    val stations =
        remember(home) {
            buildList {
                add(null)
                add(null)
                home.sections.forEach {
                    add(null)
                    addAll((it.state as? ListState.Showing)?.items.orEmpty())
                }
                if (home.yourStations.isNotEmpty()) {
                    add(null)
                    addAll(home.yourStations)
                }
            }
        }
    PrefetchLogos(grid, Dimens.stationRowLogo, stations::getOrNull)
    StationGrid(Modifier.fillMaxSize(), grid) {
        // The home page's few items move as the sections arrive, fail or change; the paged lists'
        // rows, which arrive while the user scrolls, do not.
        item(key = GENRES, span = fullWidth, contentType = SHORTCUTS) {
            Column(movesInTheList()) {
                SectionHeader(
                    stringResource(R.string.stations_genres),
                    onClick = { openPage(Destination.Genres) },
                    actionLabel = stringResource(R.string.stations_show_all_genres),
                )
                ShortcutRow(Modifier.padding(bottom = ShortcutsBottom)) {
                    Genre.entries.forEach {
                        Shortcut(stringResource(it.label), onClick = { open(it.list) })
                    }
                }
            }
        }
        item(key = COUNTRIES, span = fullWidth, contentType = SHORTCUTS) {
            Column(movesInTheList()) { Countries(home.countries, model, open, openPage) }
        }
        home.sections.forEach { section ->
            item(key = section.list.toString(), span = fullWidth, contentType = SECTION) {
                Column(movesInTheList()) {
                    val title = listTitle(section.list)
                    SectionHeader(title, onClick = { open(section.list) })
                    // The stations follow, as items of their own.
                    ListStateContent(
                        state = section.state,
                        emptyText = stringResource(R.string.stations_empty),
                        errorText = stringResource(R.string.stations_error),
                        onRetry = { model.retrySection(section.list) },
                        modifier = Modifier.fillMaxWidth(),
                        retryLabel = retryNamed(title),
                        loadingRoom = { SectionRoom() },
                        itemsBelow = true,
                    ) {}
                }
            }
            (section.state as? ListState.Showing)?.let {
                sectionStations(
                    section.list,
                    it.items,
                    state.favouriteIds,
                    state.playingStationId,
                    onEdit,
                    onSetAlarm,
                )
            }
        }
        // Read from the phone, so it has no list states: with none, there is no section.
        if (home.yourStations.isNotEmpty()) {
            item(key = YOUR_STATIONS, span = fullWidth, contentType = SECTION) {
                SectionHeader(
                    stringResource(R.string.sources_your_stations),
                    onClick = { openPage(Destination.YourStations) },
                    modifier = movesInTheList(),
                )
            }
            sectionStations(
                YOUR_STATIONS,
                home.yourStations,
                state.favouriteIds,
                state.playingStationId,
                onEdit,
                onSetAlarm,
            )
        }
    }
}

/**
 * The home page's countries: their header, which opens the Countries page ([openPage]), and the row
 * of [countries] in its state, each a shortcut with its flag that opens its "Popular in" list. A
 * row led by another country, as when the stations country is found, replaces the last in place.
 */
@Composable
private fun Countries(
    countries: ListState<List<Country>>,
    model: StationsViewModel,
    open: (ListKey) -> Unit,
    openPage: (Destination) -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    val title = stringResource(R.string.stations_countries)
    SectionHeader(
        title,
        onClick = { openPage(Destination.Countries) },
        actionLabel = stringResource(R.string.stations_show_all_countries),
    )
    ListStateContent(
        state = countries,
        emptyText = stringResource(R.string.stations_countries_empty),
        errorText = stringResource(R.string.stations_countries_error),
        onRetry = model::retryCountries,
        modifier = Modifier.fillMaxWidth(),
        retryLabel = retryNamed(title),
        // A row's room, so that the countries arrive in it.
        loadingRoom = { ShortcutRow { Shortcut(" ", onClick = {}) } },
    ) { shown ->
        FadeThroughContent(shown, contentKey = { it.firstOrNull() }) { row ->
            ShortcutRow(Modifier.padding(bottom = ShortcutsBottom)) {
                row.forEach {
                    Shortcut(
                        countryName(it, locale),
                        onClick = { open(ListKey.PopularInCountry(it)) },
                        leading = flag(it),
                    )
                }
            }
        }
    }
}

/** The space under a row of shortcuts, before the next header. */
private val ShortcutsBottom = 8.dp

/**
 * The room a home section keeps while it loads: the lines its stations take when as many arrive as
 * a section shows, laid out in the home page's columns, each line as tall as a station row with a
 * one-line name ([StationRowPlaceholder]) in its group's item, with the gaps between them. A full
 * section then arrives in it, moving nothing.
 */
@Composable
private fun SectionRoom() {
    val columns = LocalWindowLayout.current.stationColumns
    val lines = (SECTION_LENGTH + columns - 1) / columns
    Column { repeat(lines) { GroupItem(GroupPlace.of(it, lines)) { StationRowPlaceholder() } } }
}

/**
 * The search results, a page at a time, under the filters that are set, each as a chip that clears
 * it, and the sort button. The chips and the button stay as they are while the results change under
 * them, and scroll away with the results, so that at large text sizes they leave the results room;
 * a filter set or cleared replaces the chips in place. Each search opens at its first row, with its
 * chips and the button shown. A row's menu's Edit station calls [onEdit], and its Set alarm
 * [onSetAlarm].
 */
@Composable
private fun SearchResults(
    state: StationsState,
    model: StationsViewModel,
    onEdit: (Station) -> Unit,
    onSetAlarm: (Station) -> Unit,
) {
    val items = model.results.collectAsLazyPagingItemsWhileStarted()
    val locale = LocalConfiguration.current.locales[0]
    val place = rememberSaveable(state.search, saver = LazyGridState.Saver) { LazyGridState() }
    val headerScroll = rememberSaveable(state.search, saver = HeaderScroll.Saver) { HeaderScroll() }
    val header =
        @Composable {
            Column {
                // Keyed by the filters alone: another sort replaces the stations, not the chips.
                FadeThroughContent(
                    state.filters,
                    resize = true,
                    contentKey = { Triple(it.country, it.language, it.genre) },
                ) { filters ->
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.pageMargin),
                    ) {
                        filters.country?.let {
                            RemovableChip(countryName(it, locale), { model.setCountry(null) })
                        }
                        filters.language?.let {
                            RemovableChip(languageName(it, locale), { model.setLanguage(null) })
                        }
                        filters.genre?.let {
                            RemovableChip(stringResource(it.label), { model.setGenre(null) })
                        }
                    }
                }
                val sorts = SearchSort.entries
                SortLine(
                    sorts = sorts.map { stringResource(it.label) },
                    selected = sorts.indexOf(state.filters.sort),
                    onSort = { model.setSort(sorts[it]) },
                )
            }
        }
    PagedStations(
        items,
        state.favouriteIds,
        state.playingStationId,
        onEdit,
        onSetAlarm,
        state = place,
        header = header,
        headerScroll = headerScroll,
        // A station not found can be added by hand (docs/features/stations.md, search results).
        emptyDetail = stringResource(R.string.stations_search_add_hint),
        // Only the search results say where a saved station came from
        // (docs/features/stations.md, station row).
        showSource = true,
    )
}

/** The name of each sort, on the sort button over the results and in its menu. */
private val SearchSort.label: Int
    @StringRes
    get() =
        when (this) {
            SearchSort.Popular -> R.string.stations_sort_popular
            SearchSort.Name -> R.string.stations_sort_name
        }

/** What the page shows under the search bar. */
internal enum class Content {
    Loading,
    Home,
    Results,
}

/**
 * The key of what the page shows under the search bar: the [content], by its name, and how many
 * times Back has [cleared] a search. The key is part of where the home page's place is saved, so
 * its hash must be the same in the process Android starts to bring the page back: not the enum's,
 * which is the object's own and differs from one process to the next, even inside a [Pair].
 */
internal fun contentKey(content: Content, cleared: Int): Any = content.name to cleared

/**
 * The search results once a search is due; the home page once it is read, and until then its
 * loading indicator.
 */
private val StationsState.content: Content
    get() =
        when {
            search != null -> Content.Results
            home == null -> Content.Loading
            else -> Content.Home
        }

/**
 * The keys of the genres, the countries and the stations the user added in the home page's list.
 */
private const val GENRES = "genres"
private const val COUNTRIES = "countries"
private const val YOUR_STATIONS = "yourStations"

/** The content type of a header with its row of shortcuts in the home page's list. */
private const val SHORTCUTS = "shortcuts"

/** The content type of a section's header and state in the home page's list. */
private const val SECTION = "section"

package com.celsoazevedo.radiohz.ui.stations

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.celsoazevedo.radiohz.data.FavouriteRepository
import com.celsoazevedo.radiohz.data.OwnStationRepository
import com.celsoazevedo.radiohz.data.ReferenceRepository
import com.celsoazevedo.radiohz.data.SECTION_LENGTH
import com.celsoazevedo.radiohz.data.SettingsRepository
import com.celsoazevedo.radiohz.data.StationRepository
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.SearchSort
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.playback.RadioPlayer
import com.celsoazevedo.radiohz.ui.components.heartIds
import com.celsoazevedo.radiohz.ui.components.launchWrite
import com.celsoazevedo.radiohz.ui.components.playingStationId
import com.celsoazevedo.radiohz.ui.components.readOrNull
import com.celsoazevedo.radiohz.ui.components.stateForPage
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The filters of a search (docs/features/stations.md, filter button): a country, a language and a
 * genre, each optional, and the sort, chosen over the results. Any one of the three is a search on
 * its own; the sort only orders one.
 */
@Serializable
data class SearchFilters(
    val country: Country? = null,
    val language: Language? = null,
    val genre: Genre? = null,
    val sort: SearchSort = SearchSort.Popular,
) {
    /** Whether a country, language or genre is set. */
    val anySet: Boolean
        get() = country != null || language != null || genre != null
}

/** The page of the filters that is open: the filters themselves, or the choice of one. */
enum class FilterPage {
    Filters,
    Country,
    Language,
    Genre,
}

/** A home section: its [list], and the list's first stations in their [state]. */
data class HomeSection(val list: ListKey, val state: ListState<List<Station>>)

/**
 * The home page: [country] is the stations country, null when neither the settings nor the phone
 * give one; [countries] are the countries of its row, in their state ([countryRow]); [sections]
 * follow ([homeSections]); [yourStations], the last section's, are the first [SECTION_LENGTH] of
 * the stations the user added, by name, none when there are none and no section shows.
 */
data class Home(
    val country: Country?,
    val countries: ListState<List<Country>>,
    val sections: List<HomeSection>,
    val yourStations: List<Station>,
)

/** How many countries the home page's row shows after the stations country. */
internal const val COUNTRY_ROW_LENGTH = 12

/**
 * The countries of the home page's row (docs/features/stations.md, countries), from radio-browser's
 * countries [byStations], most stations first: the stations [country] first, when there is one,
 * then the [COUNTRY_ROW_LENGTH] with the most stations after it, of those the phone [known]s by
 * code. With radio-browser's list found empty, the stations country shows alone; loading and an
 * error stay as they are, as the row's own states.
 */
internal fun countryRow(
    country: Country?,
    byStations: ListState<List<Country>>,
    known: Set<String>,
): ListState<List<Country>> =
    when (byStations) {
        is ListState.Showing ->
            ListState.Showing(
                listOfNotNull(country) +
                    byStations.items
                        .filter { it != country && it.code in known }
                        .take(COUNTRY_ROW_LENGTH),
                byStations.refreshFailed,
            )
        ListState.Empty -> if (country != null) ListState.Showing(listOf(country)) else byStations
        else -> byStations
    }

/**
 * The language of [languages], radio-browser's, that is the language of [locale], the app's: the
 * one with the same ISO 639 code, or null when radio-browser has none with stations in it. Each
 * code is read as the phone reads a language tag, so that Hebrew's "he" and Indonesian's "id" match
 * a locale that gives them by their old codes, "iw" and "in", as Android's does. Two languages are
 * exceptions. A device gives Norwegian as Bokmål ("nb") or Nynorsk ("nn"), while radio-browser has
 * only Norwegian as a whole ("no"), so both are read as "no"; and it gives Filipino as "fil", while
 * radio-browser has it as Tagalog ("tl").
 */
internal fun languageOf(locale: Locale, languages: List<Language>): Language? {
    val wanted =
        when (locale.language) {
            "nb",
            "nn" -> "no"
            "fil" -> "tl"
            else -> locale.language
        }
    return languages.firstOrNull { Locale.forLanguageTag(it.code).language == wanted }
}

/** Everything the Stations page shows, except the paged search results. */
data class StationsState(
    /** Null until the home page has been read, and while a search shows instead. */
    val home: Home? = null,
    /** The favourites' IDs for the hearts; null, and the hearts hidden, until read or if unread. */
    val favouriteIds: Set<String>? = null,
    /** The station the playing marker is on, or null. */
    val playingStationId: String? = null,
    val filters: SearchFilters = SearchFilters(),
    /** The search the results show, or null when the home page shows. */
    val search: ListKey.Search? = null,
    /** The page of the filters that is open, or null when they are closed. */
    val filterPage: FilterPage? = null,
    /** The languages, read only while their page of the filters is open; Loading otherwise. */
    val languages: ListState<List<Language>> = ListState.Loading,
    /**
     * The country the Country page of the filters suggests, the stations country; read only while
     * that page is open, and null otherwise or when there is none.
     */
    val suggestedCountry: Country? = null,
    /**
     * The language the Language page of the filters suggests, the app's ([languageOf]), from
     * [languages]; null while they do not show or have none of it.
     */
    val suggestedLanguage: Language? = null,
)

/**
 * The Stations page (docs/features/stations.md): the home page's countries and sections, the
 * stations the user added, the search with its filters, the hearts, and the playing marker. It asks
 * radio-browser for nothing the data rules would not (docs/data.md): a section, and the countries,
 * are read while no search shows, with the app shown, whatever page is open ([stateForPage]), and
 * its list is fetched only when its saved copy is missing or old, as it is first read, each time
 * the page shows again and when the phone comes back online while it shows ([keepListsFresh]); a
 * full list is never read here; the languages are read only for the home page's "Popular in
 * <language>" and while their page of the filters is open; and a search is read only once it is
 * due. The stations the user added are read from the phone alone, with the home page.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StationsViewModel(
    private val stations: StationRepository,
    private val ownStations: OwnStationRepository,
    private val references: ReferenceRepository,
    private val favourites: FavouriteRepository,
    private val settings: SettingsRepository,
    player: RadioPlayer,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    /**
     * The text searched for: the bar's once submitted, once emptied, or after [SEARCH_DELAY]
     * without typing. It is kept in [savedState], with [filters] and [filterPage], so the page
     * searches the same after the process ends as before.
     */
    private val searchedText = savedState.getMutableStateFlow(SEARCHED, "")

    /**
     * The text in the search bar, as typed. It starts as [searchedText], which the bar's own saved
     * text matches, so the text the bar gives back after the process ends changes no search.
     */
    private val typed = MutableStateFlow(searchedText.value)

    /** The filters; kept in [savedState] as JSON, since the saved state cannot hold their types. */
    private val filters =
        MutableStateFlow(
            savedState.get<String>(FILTERS)?.let { Json.decodeFromString<SearchFilters>(it) }
                ?: SearchFilters(),
        )
    private val filterPage = savedState.getMutableStateFlow<FilterPage?>(FILTER_PAGE, null)
    /** The search that is due, or null when the home page shows. */
    private val search: StateFlow<ListKey.Search?> =
        combine(searchedText, filters, ::searchFor)
            .distinctUntilChanged()
            // Only in-memory values: running it for the view model's life reads nothing.
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        // An empty bar is searched at once: nothing more is being typed, and the page shows at once
        // what it shows with no text (docs/features/stations.md, actions).
        viewModelScope.launch {
            typed.collectLatest { text ->
                if (text.isNotEmpty()) delay(SEARCH_DELAY)
                searchedText.value = text.trim()
            }
        }
    }

    /**
     * The search results, a page at a time. Nothing is read while there is no search: an empty list
     * stands in, and the page shows the home page instead.
     */
    val results: Flow<PagingData<Station>> =
        search
            .flatMapLatest { key ->
                if (key == null) flowOf(PagingData.empty()) else stations.stations(key)
            }
            .cachedIn(viewModelScope)

    /** The language the app is shown in, which the screen keeps up to date ([showIn]). */
    private val locale = MutableStateFlow(Locale.getDefault())

    /**
     * radio-browser's language of the app's [locale] ([languageOf]), for "Popular in <language>":
     * null while the languages are loading, found empty or cannot be loaded, and when they have
     * none of it. Collecting it opens the languages, as their page of the filters does.
     */
    private val homeLanguage: Flow<Language?> =
        combine(locale, references.languages) { locale, languages ->
                (languages as? ListState.Showing)?.let { languageOf(locale, it.items) }
            }
            .distinctUntilChanged()

    /**
     * The home page's country and its sections' lists ([homeSections]); null during a search, when
     * neither the country nor the languages are read.
     */
    private val homeLists: Flow<Pair<Country?, List<ListKey>>?> =
        search
            .map { it == null }
            .distinctUntilChanged()
            .flatMapLatest { homeShown ->
                if (homeShown) {
                    combine(settings.stationsCountry, homeLanguage) { country, language ->
                        country to homeSections(country, language)
                    }
                } else {
                    flowOf(null)
                }
            }
            .distinctUntilChanged()

    /**
     * The first stations the user added, by name, for the home page's last section. A read that
     * fails leaves the section out, as having none does: the section adds to the page, which shows
     * without it, and Settings › Sources says the stations could not be read.
     */
    private val yourStations: Flow<List<Station>> =
        ownStations.stations
            .map { it.take(SECTION_LENGTH) }
            // A failed read. Cancellation is not caught: catch passes it on.
            .catch { emit(emptyList()) }
            .distinctUntilChanged()

    /**
     * The home page, read only while no search shows, so the sections and the stations the user
     * added are not read while they are hidden; null during a search.
     */
    private val home: Flow<Home?> = homeLists.flatMapLatest { shown ->
        if (shown == null) {
            flowOf(null)
        } else {
            val (country, lists) = shown
            val sections = lists.map { list ->
                stations.section(list).map { HomeSection(list, it) }
            }
            val countries =
                references.countriesByStations.map { countryRow(country, it, knownCountries) }
            combine(combine(sections) { it.toList() }, countries, yourStations) {
                sections,
                countries,
                yours ->
                Home(country, countries, sections, yours)
            }
        }
    }

    private val languages: Flow<ListState<List<Language>>> =
        filterPage
            .map { it == FilterPage.Language }
            .distinctUntilChanged()
            .flatMapLatest { open -> if (open) references.languages else flowOf(ListState.Loading) }

    /**
     * The stations country, for the Country page of the filters to suggest: read only while that
     * page is open.
     */
    private val suggestedCountry: Flow<Country?> =
        filterPage
            .map { it == FilterPage.Country }
            .distinctUntilChanged()
            .flatMapLatest { open -> if (open) settings.stationsCountry else flowOf(null) }

    /** The countries for the country filter: the phone's own list, so it has no list states. */
    val countries: List<Country> by lazy { references.countries() }

    /** The codes of [countries], which the home page's row keeps to. */
    private val knownCountries: Set<String> by lazy { countries.map { it.code }.toSet() }

    private val searchPart =
        combine(filters, search, filterPage, languages, suggestedCountry) {
                filters,
                search,
                page,
                languages,
                country ->
                StationsState(
                    filters = filters,
                    search = search,
                    filterPage = page,
                    languages = languages,
                    suggestedCountry = country,
                )
            }
            .combine(locale) { part, locale ->
                val shown = part.languages as? ListState.Showing
                part.copy(suggestedLanguage = shown?.let { languageOf(locale, it.items) })
            }

    val state: StateFlow<StationsState> =
        combine(home, favourites.heartIds(), player.playingStationId(), searchPart) {
                home,
                ids,
                playing,
                part ->
                part.copy(home = home, favouriteIds = ids, playingStationId = playing)
            }
            .stateForPage(viewModelScope, StationsState())

    /**
     * Keeps the page's short lists fresh while it is shown (docs/data.md, refreshing): the home
     * sections, the countries and the languages while the home page shows, and the languages while
     * their page of the filters is open. The screen runs this while Stations is the page the user
     * is on, with the app shown, so each list is checked again whenever the page shows again, and
     * when the phone comes back online meanwhile. Returns only when cancelled.
     */
    suspend fun keepListsFresh() {
        combine(homeLists, filterPage) { home, page ->
                Triple(home?.second, home != null, page == FilterPage.Language)
            }
            .distinctUntilChanged()
            .collectLatest { (lists, homeShown, languages) ->
                coroutineScope {
                    lists.orEmpty().forEach { launch { stations.keepFresh(it) } }
                    if (homeShown) launch { references.keepCountriesFresh() }
                    if (homeShown || languages) launch { references.keepLanguagesFresh() }
                }
            }
    }

    /** The app is shown in [locale]: the language of "Popular in <language>" follows it. */
    fun showIn(locale: Locale) {
        this.locale.value = locale
    }

    /** The text in the search bar changed. */
    fun onTextChange(text: String) {
        typed.value = text
    }

    /** The search was submitted from the keyboard: searches for [text], the bar's, at once. */
    fun search(text: String) {
        typed.value = text
        searchedText.value = text.trim()
    }

    /**
     * Back with a search showing: clears the text, typed and searched, and the filters with the
     * sort, so that the page shows its home page as it opens, and the next search is by popularity
     * again. The search bar empties its own text.
     */
    fun clearSearch() {
        typed.value = ""
        searchedText.value = ""
        changeFilters { SearchFilters() }
    }

    /** Opens [page] of the filters, or returns to the filters themselves. */
    fun openFilterPage(page: FilterPage) {
        filterPage.value = page
    }

    fun closeFilters() {
        filterPage.value = null
    }

    /** Sets the country filter, or clears it with null, and returns to the filters. */
    fun setCountry(country: Country?) = setFilter { it.copy(country = country) }

    /** Sets the language filter, or clears it with null, and returns to the filters. */
    fun setLanguage(language: Language?) = setFilter { it.copy(language = language) }

    /** Sets the genre filter, or clears it with null, and returns to the filters. */
    fun setGenre(genre: Genre?) = setFilter { it.copy(genre = genre) }

    /** Orders the search by [sort], from the sort button over the results. */
    fun setSort(sort: SearchSort) = changeFilters { it.copy(sort = sort) }

    private fun setFilter(change: (SearchFilters) -> SearchFilters) {
        changeFilters(change)
        if (filterPage.value != null) filterPage.value = FilterPage.Filters
    }

    private fun changeFilters(change: (SearchFilters) -> SearchFilters) {
        filters.update(change)
        savedState[FILTERS] = Json.encodeToString(filters.value)
    }

    /**
     * Retry on a home section: fetches its list again, at most once every 30 seconds. A failure
     * needs no message: the section's own state shows that the list could not be updated.
     */
    fun retrySection(list: ListKey) = launchWrite(onFailure = {}) { stations.retry(list) }

    /** Retry on the home page's countries. A failure needs no message: their row shows it. */
    fun retryCountries() = launchWrite(onFailure = {}) { references.retryCountries() }

    /** Retry on the languages. A failure needs no message: their own state shows it. */
    fun retryLanguages() = launchWrite(onFailure = {}) { references.retryLanguages() }

    /**
     * Edit station and Set alarm, from a row's menu: calls [open], which opens a page that reads
     * [station] from the device's own, after copying it into the stations when it is an entry of
     * the Icecast directory, as playing it does (docs/data.md, the Icecast directory). A copy that
     * fails opens the page all the same, which then says it could not read the station, as for any
     * station the device cannot read. [open] is called once the copy ends, whatever page the user
     * is on by then: Stations stays under the other tabs, and its view model with it, so [open]
     * looks whether the page is still on top.
     */
    fun openStored(station: Station, open: () -> Unit) {
        if (station.source != StationSource.Icecast) return open()
        viewModelScope.launch {
            readOrNull { stations.copyIcecastEntry(station.id) }
            open()
        }
    }

    companion object {
        /** How long the search bar waits after the last key before it searches. */
        val SEARCH_DELAY = 500.milliseconds

        private const val SEARCHED = "searched"
        private const val FILTERS = "filters"
        private const val FILTER_PAGE = "filterPage"
    }
}

/**
 * The search for [text] with [filters], or null when it is not a search: a search needs 3 or more
 * characters of text, or a country, language or genre (docs/data.md, search). With a filter set,
 * shorter text still narrows it.
 */
internal fun searchFor(text: String, filters: SearchFilters): ListKey.Search? =
    if (text.length >= ListKey.Search.MIN_TEXT || filters.anySet) {
        ListKey.Search(text, filters.country, filters.language, filters.genre?.tag, filters.sort)
    } else {
        null
    }

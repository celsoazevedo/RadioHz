package com.celsoazevedo.radiohz.ui.stations

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.ui.components.ChoiceRow
import com.celsoazevedo.radiohz.ui.components.CountrySearch
import com.celsoazevedo.radiohz.ui.components.GroupHeader
import com.celsoazevedo.radiohz.ui.components.ListRow
import com.celsoazevedo.radiohz.ui.components.ListStateContent
import com.celsoazevedo.radiohz.ui.components.NameMatches
import com.celsoazevedo.radiohz.ui.components.NameSearch
import com.celsoazevedo.radiohz.ui.components.Sheet
import com.celsoazevedo.radiohz.ui.format.countryName
import com.celsoazevedo.radiohz.ui.format.languageName
import com.celsoazevedo.radiohz.ui.theme.Dimens

/**
 * The filters, in a sheet over the Stations page (docs/features/stations.md, filter button): the
 * country, language and genre, each opening its choices on a page of the sheet. A choice applies at
 * once and returns to the filters. The countries are the phone's, named in its language and sorted
 * by that name; the languages are radio-browser's, with their list states. Each of the two has the
 * search bar over its choices, and its page takes the sheet's whole height, so that nothing moves
 * when the keyboard rises.
 */
@Composable
fun FilterSheet(state: StationsState, model: StationsViewModel) {
    val onChoices = state.filterPage != FilterPage.Filters && state.filterPage != null
    // Back and Escape go up a level: from a page of choices to the filters, as the page's back
    // button does, and from the filters out of the sheet.
    val up = { if (onChoices) model.openFilterPage(FilterPage.Filters) else model.closeFilters() }
    val title = stringResource(state.filterPage.title)
    // No drag handle: the sheet closes with its close button, Back or a tap outside, and TalkBack
    // reaches all three without one.
    Sheet(title = title, onDismissRequest = model::closeFilters, onEscape = up) {
        BackHandler(enabled = onChoices) { up() }
        when (state.filterPage) {
            FilterPage.Country -> CountryChoices(title, state, model)
            FilterPage.Language -> LanguageChoices(title, state, model)
            FilterPage.Genre -> GenreChoices(title, state, model)
            FilterPage.Filters,
            null -> Filters(title, state, model)
        }
    }
}

/** The title of each page of the sheet, which heads it and names it: the filters, or a filter. */
private val FilterPage?.title: Int
    get() =
        when (this) {
            FilterPage.Country -> R.string.stations_filter_country
            FilterPage.Language -> R.string.stations_filter_language
            FilterPage.Genre -> R.string.stations_filter_genre
            FilterPage.Filters,
            null -> R.string.stations_filters
        }

/**
 * The filters themselves, under [title]: what each is set to. They scroll when the window is too
 * short for them, as on a phone held sideways at large text sizes.
 */
@Composable
private fun Filters(title: String, state: StationsState, model: StationsViewModel) {
    val locale = LocalConfiguration.current.locales[0]
    val filters = state.filters
    val any = stringResource(R.string.stations_filter_any)
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = Dimens.pageMargin)) {
        SheetHeader(
            title = title,
            icon = R.drawable.ic_close,
            iconLabel = stringResource(R.string.stations_close),
            onIconClick = model::closeFilters,
        )
        FilterRow(
            stringResource(FilterPage.Country.title),
            filters.country?.let { countryName(it, locale) } ?: any,
        ) {
            model.openFilterPage(FilterPage.Country)
        }
        FilterRow(
            stringResource(FilterPage.Language.title),
            filters.language?.let { languageName(it, locale) } ?: any,
        ) {
            model.openFilterPage(FilterPage.Language)
        }
        FilterRow(
            stringResource(FilterPage.Genre.title),
            filters.genre?.let { stringResource(it.label) } ?: any,
        ) {
            model.openFilterPage(FilterPage.Genre)
        }
    }
}

/**
 * A filter and what it is set to; a tap opens its choices to change it, which screen readers say
 * after the row.
 */
@Composable
private fun FilterRow(name: String, value: String, onClick: () -> Unit) {
    ListRow(
        headline = name,
        supporting = value,
        trailing = {
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                modifier = Modifier.padding(12.dp),
            )
        },
        onClick = onClick,
        onClickLabel = stringResource(R.string.stations_filter_change),
    )
}

/**
 * The countries, under [title]: the search bar, then, with nothing searched, Any, the stations
 * country suggested, and every country the phone knows, by name; with text, only the countries
 * whose names hold it ([CountrySearch]).
 */
@Composable
private fun CountryChoices(title: String, state: StationsState, model: StationsViewModel) {
    val locale = LocalConfiguration.current.locales[0]
    ChoicesPage(title, model) {
        CountrySearch(model.countries, bottom = 0.dp, Modifier.fillMaxSize()) { searched, shown ->
            Choices(
                choices = shown,
                selected = state.filters.country,
                key = { it.code },
                onSelect = model::setCountry,
                searching = searched.isNotBlank(),
                suggested =
                    state.suggestedCountry?.let {
                        Suggestion(
                            it to countryName(it, locale),
                            stringResource(R.string.stations_your_country),
                            stringResource(R.string.stations_all_countries),
                        )
                    },
            )
        }
    }
}

/**
 * The languages, under [title]: the search bar, then the languages in their list state, with
 * nothing searched Any, the app's language suggested and radio-browser's languages, most stations
 * first; with text, only those whose names hold it.
 */
@Composable
private fun LanguageChoices(title: String, state: StationsState, model: StationsViewModel) {
    val locale = LocalConfiguration.current.locales[0]
    ChoicesPage(title, model) {
        NameSearch(
            stringResource(R.string.stations_search_languages),
            Modifier.fillMaxSize(),
        ) { query ->
            ListStateContent(
                state = state.languages,
                emptyText = stringResource(R.string.stations_languages_empty),
                errorText = stringResource(R.string.stations_languages_error),
                onRetry = model::retryLanguages,
                modifier = Modifier.fillMaxSize(),
            ) { languages ->
                val named =
                    remember(languages, locale) { languages.map { it to languageName(it, locale) } }
                NameMatches(
                    named,
                    query,
                    stringResource(R.string.stations_language_no_match),
                    bottom = 0.dp,
                    Modifier.fillMaxSize(),
                ) { searched, shown ->
                    Choices(
                        choices = shown,
                        selected = state.filters.language,
                        key = { it.code },
                        onSelect = model::setLanguage,
                        searching = searched.isNotBlank(),
                        suggested =
                            state.suggestedLanguage?.let {
                                Suggestion(
                                    it to languageName(it, locale),
                                    stringResource(R.string.stations_your_language),
                                    stringResource(R.string.stations_most_stations_first),
                                )
                            },
                    )
                }
            }
        }
    }
}

/** The genres, under [title]: Any, then the page's own list. */
@Composable
private fun GenreChoices(title: String, state: StationsState, model: StationsViewModel) {
    ChoicesPage(title, model) {
        Choices(
            choices = Genre.entries.map { it to stringResource(it.label) },
            selected = state.filters.genre,
            key = { it.name },
            onSelect = model::setGenre,
        )
    }
}

/** A page of choices for the filter called [title], with Back to the filters. */
@Composable
private fun ChoicesPage(title: String, model: StationsViewModel, content: @Composable () -> Unit) {
    Column {
        SheetHeader(
            title = title,
            icon = R.drawable.ic_arrow_back,
            iconLabel = stringResource(R.string.back),
            onIconClick = { model.openFilterPage(FilterPage.Filters) },
        )
        content()
    }
}

/**
 * The choice a page suggests before its list, as a pair of the choice and its name, with [detail]
 * under its name ("Your country"), and the heading of the list that follows it ("All countries").
 */
private class Suggestion<T>(val choice: Pair<T, String>, val detail: String, val list: String)

/**
 * Any, then [choices], each with its name, as one group of radio buttons with [selected] checked
 * (Any when it is null). With a [suggested] choice, it follows Any under the heading "Suggested",
 * and the choices follow under the suggestion's own heading. While [searching], the choices show
 * alone. Choosing one calls [onSelect] with it, or with null for Any.
 */
@Composable
private fun <T : Any> Choices(
    choices: List<Pair<T, String>>,
    selected: T?,
    key: (T) -> Any,
    onSelect: (T?) -> Unit,
    searching: Boolean = false,
    suggested: Suggestion<T>? = null,
) {
    LazyColumn(Modifier.selectableGroup()) {
        if (!searching) {
            item(key = ANY) {
                ChoiceRow(
                    stringResource(R.string.stations_filter_any),
                    selected == null,
                    onClick = { onSelect(null) },
                )
            }
            if (suggested != null) {
                val (choice, name) = suggested.choice
                item(key = SUGGESTED_HEADING) {
                    GroupHeader(stringResource(R.string.stations_suggested))
                }
                item(key = SUGGESTED) {
                    ChoiceRow(
                        name,
                        choice == selected,
                        onClick = { onSelect(choice) },
                        detail = suggested.detail,
                    )
                }
                item(key = LIST_HEADING) { GroupHeader(suggested.list) }
            }
        }
        items(choices, key = { (choice, _) -> key(choice) }) { (choice, name) ->
            ChoiceRow(name, choice == selected, onClick = { onSelect(choice) })
        }
    }
}

/** The keys of Any, the suggestion and the headings in a list of choices. */
private const val ANY = "any"
private const val SUGGESTED_HEADING = "suggestedHeading"
private const val SUGGESTED = "suggested"
private const val LIST_HEADING = "listHeading"

/**
 * The top of a page of the sheet: [icon], a button labelled [iconLabel], then the [title]. With a
 * keyboard, the button takes the focus as its page opens, so that Tab and Enter go on from there.
 */
@Composable
private fun SheetHeader(
    title: String,
    @DrawableRes icon: Int,
    iconLabel: String,
    onIconClick: () -> Unit,
) {
    val inputMode = LocalInputModeManager.current
    val button = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (inputMode.inputMode == InputMode.Keyboard) button.requestFocus() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(start = Dimens.iconButtonEnd, end = Dimens.pageMargin, top = 8.dp),
    ) {
        IconButton(
            onClick = onIconClick,
            shapes = IconButtonDefaults.shapes(),
            modifier = Modifier.focusRequester(button),
        ) {
            Icon(painterResource(icon), iconLabel)
        }
        Spacer(Modifier.width(4.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
    }
}

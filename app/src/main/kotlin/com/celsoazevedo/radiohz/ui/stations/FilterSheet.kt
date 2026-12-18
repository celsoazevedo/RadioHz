package com.celsoazevedo.radiohz.ui.stations

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import com.celsoazevedo.radiohz.data.model.SearchSort
import com.celsoazevedo.radiohz.ui.components.ChoiceButtonGroup
import com.celsoazevedo.radiohz.ui.components.ChoiceRow
import com.celsoazevedo.radiohz.ui.components.GroupHeader
import com.celsoazevedo.radiohz.ui.components.ListRow
import com.celsoazevedo.radiohz.ui.components.ListStateContent
import com.celsoazevedo.radiohz.ui.components.Sheet
import com.celsoazevedo.radiohz.ui.format.countriesByName
import com.celsoazevedo.radiohz.ui.format.countryName
import com.celsoazevedo.radiohz.ui.format.languageName
import com.celsoazevedo.radiohz.ui.theme.Dimens

/**
 * The filters, in a sheet over the Stations page (docs/features/stations.md, filter button): the
 * country, language and genre, each opening its choices on a page of the sheet, and the sort. A
 * choice applies at once and returns to the filters. The countries are the phone's, named in its
 * language and sorted by that name; the languages are radio-browser's, with their list states.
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
 * The filters themselves, under [title]: what each is set to, and the sort. They scroll when the
 * window is too short for them, as on a phone held sideways at large text sizes.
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
        GroupHeader(stringResource(R.string.stations_sort))
        ChoiceButtonGroup(
            choices = SearchSort.entries.map { stringResource(it.label) },
            selected = filters.sort.ordinal,
            onSelect = { model.setSort(SearchSort.entries[it]) },
            modifier = Modifier.padding(horizontal = Dimens.pageMargin),
        )
    }
}

/** What each sort is called. */
private val SearchSort.label: Int
    get() =
        when (this) {
            SearchSort.Popular -> R.string.stations_sort_popular
            SearchSort.Name -> R.string.stations_sort_name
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

/** The countries, under [title]: Any, then every country the phone knows, by name. */
@Composable
private fun CountryChoices(title: String, state: StationsState, model: StationsViewModel) {
    val locale = LocalConfiguration.current.locales[0]
    val named = remember(locale) { countriesByName(model.countries, locale).toMap() }
    ChoicesPage(title, model) {
        Choices(
            choices = named.keys.toList(),
            selected = state.filters.country,
            key = { it.code },
            label = { named.getValue(it) },
            onSelect = model::setCountry,
        )
    }
}

/**
 * The languages, under [title], in their list state: Any, then radio-browser's, most stations
 * first.
 */
@Composable
private fun LanguageChoices(title: String, state: StationsState, model: StationsViewModel) {
    val locale = LocalConfiguration.current.locales[0]
    ChoicesPage(title, model) {
        ListStateContent(
            state = state.languages,
            emptyText = stringResource(R.string.stations_languages_empty),
            errorText = stringResource(R.string.stations_languages_error),
            onRetry = model::retryLanguages,
            modifier = Modifier.fillMaxWidth(),
        ) { languages ->
            Choices(
                choices = languages,
                selected = state.filters.language,
                key = { it.code },
                label = { languageName(it, locale) },
                onSelect = model::setLanguage,
            )
        }
    }
}

/** The genres, under [title]: Any, then the page's own list. */
@Composable
private fun GenreChoices(title: String, state: StationsState, model: StationsViewModel) {
    ChoicesPage(title, model) {
        Choices(
            choices = Genre.entries,
            selected = state.filters.genre,
            key = { it.name },
            label = { stringResource(it.label) },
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
 * Any, then [choices], as one group of radio buttons with [selected] checked (Any when it is null).
 * Choosing one calls [onSelect] with it, or with null for Any.
 */
@Composable
private fun <T : Any> Choices(
    choices: List<T>,
    selected: T?,
    key: (T) -> Any,
    label: @Composable (T) -> String,
    onSelect: (T?) -> Unit,
) {
    LazyColumn(Modifier.selectableGroup()) {
        item(key = ANY) {
            ChoiceRow(
                stringResource(R.string.stations_filter_any),
                selected == null,
                onClick = { onSelect(null) },
            )
        }
        items(choices, key = key) { choice ->
            ChoiceRow(label(choice), choice == selected, onClick = { onSelect(choice) })
        }
    }
}

/** The key of Any in a list of choices. */
private const val ANY = "any"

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

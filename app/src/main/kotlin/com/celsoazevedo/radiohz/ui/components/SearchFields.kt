package com.celsoazevedo.radiohz.ui.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.ui.format.countriesByName
import com.celsoazevedo.radiohz.ui.format.namesHolding
import com.celsoazevedo.radiohz.ui.theme.CrossfadeContent
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.FadeThroughContent
import com.celsoazevedo.radiohz.ui.theme.fieldFocusRing

/**
 * The search bar, the one of every search in the app (Stations, its filters' Country and Language,
 * Settings › Country): Material's filled field as a tonal pill, the search icon, the [state]'s text
 * or the [placeholder], Clear search while it has text, then the [trailing] action, if any, at its
 * end. One line, the page's width less its margins, with 8 dp under it. The [keyboardOptions] and
 * [onKeyboardAction] are the field's; without them the keyboard's key is Done, which closes the
 * keyboard. Whether Clear search has the focus goes to [onClearFocus]. [modifier] is the field's.
 */
@Composable
fun SearchBar(
    state: TextFieldState,
    placeholder: String,
    modifier: Modifier = Modifier,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onKeyboardAction: KeyboardActionHandler? = null,
    onClearFocus: (Boolean) -> Unit = {},
    trailing: @Composable (() -> Unit)? = null,
) {
    val colours = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    TextField(
        state = state,
        interactionSource = interactions,
        // One line, as the text is. The field's label, below, gives screen readers the words once.
        placeholder = {
            Text(
                placeholder,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clearAndSetSemantics {},
            )
        },
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
        trailingIcon = {
            Row {
                ClearSearchButton(state, Modifier.onFocusChanged { onClearFocus(it.hasFocus) })
                trailing?.invoke()
            }
        },
        lineLimits = TextFieldLineLimits.SingleLine,
        keyboardOptions = keyboardOptions,
        onKeyboardAction = onKeyboardAction,
        shape = CircleShape,
        colors =
            TextFieldDefaults.colors(
                focusedContainerColor = colours.surfaceContainerHigh,
                unfocusedContainerColor = colours.surfaceContainerHigh,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
        textStyle = MaterialTheme.typography.bodyLarge,
        // The field's label: the placeholder is not one, so the empty field would have none.
        // Material's own search field labels itself the same way.
        modifier =
            modifier
                .fillMaxWidth()
                .padding(start = Dimens.pageMargin, end = Dimens.pageMargin, bottom = 8.dp)
                .fieldFocusRing(interactions, CircleShape)
                .semantics { contentDescription = placeholder },
    )
}

/**
 * Clear search, at the end of the search bar: shown while [search] has text, it empties it, and the
 * focus stays in the field, so that the keyboard stays up for the next search. A tap leaves the
 * focus where it is, in the field; with a keyboard the button has the focus, which would go with
 * it, so it goes back to the field first. The button keeps its room while nothing is typed, so that
 * the field's text does not move as it comes and goes; it cross-fades in that room.
 */
@Composable
private fun ClearSearchButton(search: TextFieldState, modifier: Modifier = Modifier) {
    val focus = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    CrossfadeContent(
        search.text.isNotEmpty(),
        modifier.minimumInteractiveComponentSize(),
    ) { typed ->
        if (typed) {
            IconButton(
                onClick = {
                    if (focused) focus.moveFocus(FocusDirection.Previous)
                    search.clearText()
                },
                shapes = IconButtonDefaults.shapes(),
                modifier = Modifier.onFocusChanged { focused = it.isFocused },
            ) {
                Icon(painterResource(R.drawable.ic_close), stringResource(R.string.clear_search))
            }
        }
    }
}

/**
 * A search of [countries], each named in the phone's language and sorted by that name:
 * [explanation] over the search bar, given what is searched, then the bar, then [rows] of the
 * countries whose names hold what is searched, or all with nothing searched, or "No country has
 * that name" in place of them ([NameMatches]). The list, or the message, keeps [bottom] clear of
 * the system bars. Settings › Country, Stations' Countries page and the Country page of its
 * filters.
 */
@Composable
fun CountrySearch(
    countries: List<Country>,
    bottom: Dp,
    modifier: Modifier = Modifier,
    explanation: @Composable ColumnScope.(query: String) -> Unit = {},
    rows: @Composable (searched: String, shown: List<Pair<Country, String>>) -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    val named = remember(countries, locale) { countriesByName(countries, locale) }
    NameSearch(stringResource(R.string.country_search), modifier, explanation) { query ->
        NameMatches(
            named,
            query,
            stringResource(R.string.country_no_match),
            bottom,
            Modifier.fillMaxSize().testTag(COUNTRIES_TAG),
            rows,
        )
    }
}

/**
 * A search by name: [explanation] over the search bar, given what is searched, then the bar, read
 * by [placeholder], then [content] for what is searched, which fills the rest. The bar's text is
 * kept with the page's saved state. Every search of names: [CountrySearch], and the Language page
 * of Stations' filters, whose list states stand between the bar and its [NameMatches].
 */
@Composable
fun NameSearch(
    placeholder: String,
    modifier: Modifier = Modifier,
    explanation: @Composable ColumnScope.(query: String) -> Unit = {},
    content: @Composable (query: String) -> Unit,
) {
    val search = rememberTextFieldState()
    val query = search.text.toString()
    Column(modifier) {
        explanation(query)
        // Over the list, as a page's header is over what scrolls: a row cut by the list's top edge
        // would otherwise take the bar's lower part from what screen readers get as its bounds, its
        // touch bounds reaching up over the bar.
        SearchBar(search, placeholder, Modifier.zIndex(1f))
        content(query)
    }
}

/**
 * Of [named] things, each with its name, the [rows] of those whose names hold [query]
 * ([namesHolding]), or all with nothing searched, or [noMatch] in place of them. One search's rows
 * replace another's at once, from their top, and the rows and the message replace one another by
 * fade-through, each shown with the search it was for while it fades out. The message keeps
 * [bottom] clear of the system bars, as the rows do.
 */
@Composable
fun <T> NameMatches(
    named: List<Pair<T, String>>,
    query: String,
    noMatch: String,
    bottom: Dp,
    modifier: Modifier = Modifier,
    rows: @Composable (searched: String, shown: List<Pair<T, String>>) -> Unit,
) {
    val shown = remember(named, query) { namesHolding(named, query) }
    FadeThroughContent(
        query to shown,
        modifier,
        contentKey = { (_, matches) -> matches.isEmpty() },
    ) { (searched, matches) ->
        if (matches.isEmpty()) {
            EmptyState(noMatch, Modifier.fillMaxSize().padding(bottom = bottom))
        } else {
            // Each search's rows are their own, so none moves from where it was in the last.
            key(searched) { rows(searched, matches) }
        }
    }
}

/** The test tag of [CountrySearch]'s list of countries, or of the message in its place. */
const val COUNTRIES_TAG = "countries"

package com.celsoazevedo.radiohz.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.CountryChoice
import com.celsoazevedo.radiohz.ui.components.ChoiceRow
import com.celsoazevedo.radiohz.ui.components.CountrySearch
import com.celsoazevedo.radiohz.ui.components.GroupItem
import com.celsoazevedo.radiohz.ui.components.GroupPlace
import com.celsoazevedo.radiohz.ui.components.SnackbarMessage
import com.celsoazevedo.radiohz.ui.components.SubPage
import com.celsoazevedo.radiohz.ui.components.rememberKeyboardUp
import com.celsoazevedo.radiohz.ui.components.withoutBottom
import com.celsoazevedo.radiohz.ui.format.countryName
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.Motion

/**
 * Settings › Country (docs/features/settings-and-menu.md, country): a line saying what the country
 * is for, the search bar, then Automatic, showing the country it gives, and every country the phone
 * knows, named in the phone's language and sorted by that name. Choosing one applies it at once;
 * the page stays open.
 */
@Composable
fun CountryScreen(model: CountryViewModel, navigator: Navigator) {
    val state by model.state.collectAsStateWithLifecycle()
    val locale = LocalConfiguration.current.locales[0]
    val keyboard by rememberKeyboardUp()
    SnackbarMessage(state.message?.let { stringResource(it) }, model::messageShown)
    SubPage(
        Destination.Country,
        stringResource(R.string.settings_country),
        navigator::back,
    ) { padding ->
        val choice = state.choice ?: return@SubPage
        val bottom = padding.calculateBottomPadding()
        CountrySearch(
            state.countries,
            bottom,
            Modifier.fillMaxSize().padding(padding.withoutBottom()),
            explanation = { query ->
                // What the page is for, while nothing is searched. As the keyboard rises or text is
                // typed, it goes up under the header, giving its room to the search and its
                // results,
                // which at large text or on a short window would otherwise have little room above
                // the
                // keyboard; it comes back once the field is empty and the keyboard is down.
                AnimatedVisibility(
                    query.isEmpty() && !keyboard,
                    enter = Motion.expand,
                    exit = Motion.collapse,
                ) {
                    Text(
                        stringResource(R.string.country_explained),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier =
                            Modifier.fillMaxWidth()
                                .padding(
                                    start = Dimens.pageMargin,
                                    end = Dimens.pageMargin,
                                    bottom = 12.dp,
                                ),
                    )
                }
            },
        ) { searched, shown ->
            CountryList(
                searched,
                shown,
                choice,
                automatic = state.automatic?.let { countryName(it, locale) },
                bottom = bottom,
                onChoose = model::choose,
            )
        }
    }
}

/**
 * The [countries] the search [searched] finds, each a choice, in one group, after Automatic, in a
 * group of its own, showing the country it gives ([automatic]), when nothing is searched. [choice]
 * is selected, and highlighted in its group. The list ends [bottom] clear of the system bars.
 */
@Composable
private fun CountryList(
    searched: String,
    countries: List<Pair<Country, String>>,
    choice: CountryChoice,
    automatic: String?,
    bottom: Dp,
    onChoose: (CountryChoice) -> Unit,
) {
    LazyColumn(
        contentPadding = PaddingValues(bottom = bottom),
        modifier = Modifier.fillMaxSize().selectableGroup(),
    ) {
        if (searched.isBlank()) {
            item(key = AUTOMATIC_KEY) {
                GroupItem(GroupPlace.Alone, Modifier.padding(bottom = AutomaticGap)) {
                    ChoiceRow(
                        label = stringResource(R.string.country_automatic),
                        detail = automatic ?: stringResource(R.string.country_automatic_detail),
                        selected = choice == CountryChoice.Automatic,
                        onClick = { onChoose(CountryChoice.Automatic) },
                        detailChanges = true,
                    )
                }
            }
        }
        itemsIndexed(countries, key = { _, (country, _) -> country.code }) { index, (country, name)
            ->
            GroupItem(GroupPlace.of(index, countries.size)) {
                ChoiceRow(
                    label = name,
                    selected = (choice as? CountryChoice.Chosen)?.country == country,
                    onClick = { onChoose(CountryChoice.Chosen(country)) },
                )
            }
        }
    }
}

/** The space between Automatic's group and the other choices', on Country and Language. */
internal val AutomaticGap = 8.dp

/** The key of the Automatic row, which no country code can be. */
private const val AUTOMATIC_KEY = "automatic"

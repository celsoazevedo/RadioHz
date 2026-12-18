package com.celsoazevedo.radiohz.ui.stations

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.ui.format.countryName
import com.celsoazevedo.radiohz.ui.format.languageInSentence

/**
 * The Stations page's own genres (docs/features/stations.md, genres), in the order the home page's
 * genres, the Genres page and the genre filter show them. Each is one exact, lower-case
 * radio-browser [tag], which is sent as it is and never translated; its [label] is what the page
 * shows.
 */
enum class Genre(val tag: String, @StringRes val label: Int) {
    Pop("pop", R.string.stations_genre_pop),
    Rock("rock", R.string.stations_genre_rock),
    News("news", R.string.stations_genre_news),
    Talk("talk", R.string.stations_genre_talk),
    Dance("dance", R.string.stations_genre_dance),
    Oldies("oldies", R.string.stations_genre_oldies),
    Classical("classical", R.string.stations_genre_classical),
    Jazz("jazz", R.string.stations_genre_jazz),
    Electronic("electronic", R.string.stations_genre_electronic),
    CountryMusic("country", R.string.stations_genre_country);

    /** The genre's full list. */
    val list: ListKey.Genre
        get() = ListKey.Genre(tag)

    companion object {
        /** The genre whose tag is [tag], or null for a tag that is not in the list. */
        fun ofTag(tag: String): Genre? = entries.firstOrNull { it.tag == tag }
    }
}

/**
 * The home page's sections, in order: "Popular in <country>" when the stations country is known,
 * "Popular worldwide", "Popular in <language>" when the app's language is one of radio-browser's
 * ([language]), "Most voted", then "New stations".
 */
fun homeSections(country: Country?, language: Language?): List<ListKey> =
    listOfNotNull(
        country?.let(ListKey::PopularInCountry),
        ListKey.PopularWorldwide,
        language?.let(ListKey::PopularInLanguage),
        ListKey.MostVoted,
        ListKey.NewStations,
    )

/**
 * What a section header and a full list's title call [list]: "Popular in Portugal", "Popular
 * worldwide", "Popular in Portuguese", "Most voted", "New stations", "Jazz". A genre tag that is
 * not in the list, as a saved back stack from an older list could hold, is shown as the tag itself.
 */
@Composable
fun listTitle(list: ListKey): String =
    when (list) {
        is ListKey.PopularInCountry ->
            stringResource(
                R.string.stations_popular_in,
                countryName(list.country, LocalConfiguration.current.locales[0]),
            )
        ListKey.PopularWorldwide -> stringResource(R.string.stations_popular_worldwide)
        is ListKey.PopularInLanguage ->
            stringResource(
                R.string.stations_popular_in_language,
                languageInSentence(list.language, LocalConfiguration.current.locales[0]),
            )
        ListKey.MostVoted -> stringResource(R.string.stations_most_voted)
        ListKey.NewStations -> stringResource(R.string.stations_new)
        is ListKey.Genre -> Genre.ofTag(list.tag)?.let { stringResource(it.label) } ?: list.tag
        // Search results show under the search bar, with no title of their own.
        is ListKey.Search -> error("A search has no title")
    }

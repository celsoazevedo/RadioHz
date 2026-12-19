package com.celsoazevedo.radiohz.ui.format

import android.text.TextUtils
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.validation.plainText
import java.text.Collator
import java.util.Locale

/**
 * The name of [country] in [locale], the phone's language: "Portugal", "Royaume-Uni". Empty for a
 * missing or malformed code. The station row's place uses it too.
 */
fun countryName(country: Country, locale: Locale): String = runCatching {
    Locale.Builder().setRegion(country.code).build().getDisplayCountry(locale)
}
    .getOrDefault("")

/**
 * [countries], each with the name [countryName] shows in [locale], sorted by it in that language's
 * alphabetical order, leaving out any the phone cannot name: Stations' country filter and Countries
 * page, and Settings › Country.
 */
fun countriesByName(countries: List<Country>, locale: Locale): List<Pair<Country, String>> {
    val collator = Collator.getInstance(locale)
    return countries
        .map { it to countryName(it, locale) }
        .filter { (country, name) -> name.isNotBlank() && name != country.code }
        .sortedWith { a, b -> collator.compare(a.second, b.second) }
}

/**
 * The flag of [country], from its code: the two regional indicator symbols of its letters, which
 * the device's emoji font draws as the flag, or as the two letters where it has none. A picture
 * only: the country's name goes with it.
 */
fun flag(country: Country): String = buildString {
    country.code.uppercase(Locale.ROOT).forEach {
        appendCodePoint(REGIONAL_INDICATOR_A + (it - 'A'))
    }
}

/** The regional indicator symbol of the letter A; the other letters follow it in order. */
private const val REGIONAL_INDICATOR_A = 0x1F1E6

/**
 * Of [named] things, countries or languages, each with its name, those whose names hold [query],
 * ignoring case and accents, as the app's searches match text; all of them when the query has
 * nothing to match: Settings › Country, Stations' Countries page and the Country and Language pages
 * of its filters.
 */
fun <T> namesHolding(named: List<Pair<T, String>>, query: String): List<Pair<T, String>> {
    val wanted = plainText(query)
    return if (wanted.isEmpty()) named else named.filter { (_, name) -> wanted in plainText(name) }
}

/**
 * The name of [language] in [locale], the phone's language, from its ISO 639 code, with a capital
 * first letter by that language's rules, as it stands alone in a list: "Portuguese", "Portugais",
 * "İtalyanca". When the phone does not know the code, radio-browser's own name for it, which is
 * English, with an English capital: "Italian dialect" in every language.
 */
fun languageName(language: Language, locale: Locale): String =
    shownLanguage(language, locale)?.replaceFirstChar { it.titlecase(locale) }
        ?: englishName(language)

/**
 * The name of [language] in [locale] as it goes into a sentence, such as "Popular in %1$s": as the
 * phone gives it, which is the form that language uses within a sentence, "Portuguese",
 * "portugais", "português". When the phone does not know the code, radio-browser's own name, with
 * an English capital, as [languageName] gives it.
 */
fun languageInSentence(language: Language, locale: Locale): String =
    shownLanguage(language, locale) ?: englishName(language)

/** The phone's name for [language] in [locale], or null when it does not know the code. */
private fun shownLanguage(language: Language, locale: Locale): String? =
    Locale.forLanguageTag(language.code).getDisplayLanguage(locale).takeUnless {
        it.isBlank() || it.equals(language.code, ignoreCase = true)
    }

/** radio-browser's own name for [language], which is English, with an English capital. */
private fun englishName(language: Language): String =
    language.name.replaceFirstChar { it.titlecase(Locale.ENGLISH) }

/**
 * [name], a station's, a song's or a file's, as it goes into a sentence through a string
 * placeholder in [locale], the phone's, or a part from a station or a song, as it is joined into a
 * line with others, such as a tag in "Bristol · jazz · swing" (docs/text.md, Translation): between
 * the Unicode isolates FSI and PDI, so that it keeps its own direction and leaves the sentence's or
 * the line's alone. Without them, "Radio 1!" in a right-to-left sentence shows its "!" before
 * "Radio", an Arabic name or part that starts an English line turns the whole line right to left,
 * two Arabic parts in an English line swap places, and an English line on an Arabic page reads from
 * the left. Left as it is where none of this can happen, a name with no right-to-left character in
 * a left-to-right language, so that English text and what screen readers read stay plain.
 */
fun isolated(name: String, locale: Locale): String =
    if (
        TextUtils.getLayoutDirectionFromLocale(locale) == View.LAYOUT_DIRECTION_LTR &&
            name.codePoints().noneMatch(::isRightToLeft)
    ) {
        name
    } else {
        "$FIRST_STRONG_ISOLATE$name$POP_DIRECTIONAL_ISOLATE"
    }

/** [isolated] for the phone's locale: a name or a part in a screen's text or label. */
@Composable
fun isolated(name: String): String = isolated(name, LocalConfiguration.current.locales[0])

/** A letter or digit of a right-to-left script: Arabic, Hebrew, Syriac, Thaana and others. */
private fun isRightToLeft(codePoint: Int): Boolean =
    when (Character.getDirectionality(codePoint)) {
        Character.DIRECTIONALITY_RIGHT_TO_LEFT,
        Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC,
        Character.DIRECTIONALITY_ARABIC_NUMBER -> true
        else -> false
    }

/** Starts an isolate whose direction is that of its first strong letter. */
private const val FIRST_STRONG_ISOLATE = '\u2068'

/** Ends an isolate. */
private const val POP_DIRECTIONAL_ISOLATE = '\u2069'

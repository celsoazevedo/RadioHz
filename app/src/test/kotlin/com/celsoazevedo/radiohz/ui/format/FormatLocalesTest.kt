package com.celsoazevedo.radiohz.ui.format

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.validation.plainText
import java.text.DecimalFormatSymbols
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What the formatters write themselves follows the phone's locale in every language, the
 * pseudo-locales included: digits, separators, the order of a date and the place of the 12-hour
 * marker. The text from resources is the locale's translation, or English where there is none.
 */
@RunWith(AndroidJUnit4::class)
class FormatLocalesTest {
    private val locales =
        listOf(
                "en-GB",
                "en-US",
                "pt-PT",
                "de-DE",
                "fr-FR",
                "ar",
                "ar-EG",
                "ar-EG-u-nu-latn",
                "fa-IR",
                "ja-JP",
                "tr-TR",
                "en-XA",
                "ar-XB",
            )
            .map(Locale::forLanguageTag)

    private fun resources(locale: Locale): Resources {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val configuration =
            Configuration(context.resources.configuration).apply { setLocale(locale) }
        return context.createConfigurationContext(configuration).resources
    }

    private fun times(locale: Locale, is24Hour: Boolean) =
        TimeFormats(resources(locale), locale, ZoneOffset.UTC, is24Hour, LocalDate.of(2026, 12, 6))

    private val evening = Instant.parse("2026-12-06T18:20:00Z")
    private val thursday = Instant.parse("2026-12-03T10:00:00Z")
    private val lastYear = Instant.parse("2025-12-29T10:00:00Z")

    @Test
    fun everyNumberAFormatterWritesIsInTheLocalesDigits() {
        locales.forEach { locale ->
            val resources = resources(locale)
            val zero = DecimalFormatSymbols.getInstance(locale).zeroDigit
            val written =
                listOf(true, false).flatMap { is24Hour ->
                    val times = times(locale, is24Hour)
                    listOf(times.time(evening), times.day(lastYear))
                } +
                    listOf(
                        formatDuration(resources, 2.hours + 45.minutes),
                        formatClock(1.hours + 2.minutes, locale),
                        formatSize(resources, 1_250_300_000_000),
                        formatCount(resources, R.plurals.files, 1250),
                        bitrateLabel(resources, 128)!!,
                    )
            written.forEach { text ->
                val digits = text.filter(Char::isDigit)
                assertTrue("$locale: $text", digits.isNotEmpty())
                assertTrue("$locale: $text", digits.all { it in zero..zero + 9 })
            }
        }
    }

    @Test
    fun theTwelveHourMarkerStandsWhereTheLocalePutsIt() {
        // locale, 12-hour time
        listOf(
                "en-GB" to "6:20 pm",
                "en-US" to "6:20 PM",
                "pt-PT" to "6:20 da tarde",
                "ja-JP" to "午後6:20",
                "tr-TR" to "ÖS 6:20",
                "ar-EG" to "٦:٢٠ م",
            )
            .forEach { (tag, expected) ->
                val locale = Locale.forLanguageTag(tag)
                assertEquals(tag, expected, normalize(times(locale, false).time(evening)))
            }
    }

    @Test
    fun daysFollowTheLocalesOrderAndNames() {
        // locale, a day this year, a day in another year
        listOf(
                Triple("pt-PT", "quinta, 3/12", "segunda, 29/12/2025"),
                Triple("fr-FR", "jeu. 3 déc.", "lun. 29 déc. 2025"),
                Triple("ja-JP", "12月3日(木)", "2025年12月29日(月)"),
                Triple("ar-EG", "الخميس، ٣ ديسمبر", "الاثنين، ٢٩ ديسمبر ٢٠٢٥"),
                Triple("ar-EG-u-nu-latn", "الخميس، 3 ديسمبر", "الاثنين، 29 ديسمبر 2025"),
            )
            .forEach { (tag, thisYear, otherYear) ->
                val times = times(Locale.forLanguageTag(tag), true)
                assertEquals(tag, thisYear, normalize(times.day(thursday)))
                assertEquals(tag, otherYear, normalize(times.day(lastYear)))
            }
    }

    @Test
    fun sizesUseTheLocalesDecimalAndGroupingSeparators() {
        // locale, 12.3 MB, 1,250 GB
        listOf(
                Triple("pt-PT", "12,3 MB", "1 250 GB"),
                Triple("fr-FR", "12,3 Mo", "1 250 Go"),
                Triple("de-DE", "12,3 MB", "1.250 GB"),
                Triple("ar-EG", "١٢٫٣ ميغابايت", "١٬٢٥٠ غيغابايت"),
                Triple("ar", "12.3 ميغابايت", "1,250 غيغابايت"),
                Triple("ja-JP", "12.3 MB", "1,250 GB"),
            )
            .forEach { (tag, megabytes, gigabytes) ->
                val resources = resources(Locale.forLanguageTag(tag))
                assertEquals(tag, megabytes, normalize(formatSize(resources, 12_300_000)))
                assertEquals(tag, gigabytes, normalize(formatSize(resources, 1_250_000_000_000)))
            }
    }

    /**
     * A compact size keeps the locale's digits and decimal separator, in its narrow unit, with a
     * space only where the locale puts one, and that a no-break space: Arabic keeps its unit apart
     * from its number, "١٫٢ م.ب", not "١٫٢ميغابايت".
     */
    @Test
    fun compactSizesKeepTheLocalesNumbersAndSpace() {
        // locale, 1.2 MB, 23 MB
        listOf(
                Triple("pt-PT", "1,2\u00A0MB", "23\u00A0MB"),
                Triple("fr-FR", "1,2Mo", "23Mo"),
                Triple("ar-EG", "١٫٢\u00A0م.ب", "٢٣\u00A0م.ب"),
                Triple("ja-JP", "1.2MB", "23MB"),
            )
            .forEach { (tag, small, large) ->
                val resources = resources(Locale.forLanguageTag(tag))
                assertEquals(tag, small, formatSize(resources, 1_200_000, compact = true))
                assertEquals(tag, large, formatSize(resources, 23_160_000, compact = true))
            }
    }

    @Test
    fun sizesRoundUpToTheNextUnitAtTheBoundary() {
        val resources = resources(Locale.UK)
        // bytes, size
        listOf(
                999_499L to "999 kB",
                999_500L to "1 MB",
                999_950L to "1 MB",
                99_949L to "99.9 kB",
                99_950L to "100 kB",
                999_499_999L to "999 MB",
                999_500_000L to "1 GB",
                -5L to "0 B",
            )
            .forEach { (bytes, size) -> assertEquals("$bytes", size, formatSize(resources, bytes)) }
    }

    @Test
    fun countriesSortInTheLocalesAlphabet() {
        val countries = listOf("DE", "AT", "EG", "GB", "ES", "IS", "TR", "JP", "SE").map(::Country)
        // locale, codes in the order of their names
        listOf(
                // Almanya, Avusturya, Birleşik Krallık, İspanya, İsveç, İzlanda, Japonya, Mısır.
                "tr-TR" to "DE AT GB ES SE IS JP EG TR",
                // The names in kana, in the order of the syllabary, then the one in kanji, 日本.
                "ja-JP" to "IS GB EG AT SE ES DE TR JP",
                "fr-FR" to "DE AT EG ES IS JP GB SE TR",
            )
            .forEach { (tag, codes) ->
                assertEquals(
                    tag,
                    codes,
                    countriesByName(countries, Locale.forLanguageTag(tag)).joinToString(" ") {
                        it.first.code
                    },
                )
            }
    }

    @Test
    fun languagesAreNamedInTheLocalesOwnScript() {
        val italian = Language("it", "italian")
        assertEquals("イタリア語", languageName(italian, Locale.JAPAN))
        assertEquals("الإيطالية", languageName(italian, Locale.forLanguageTag("ar-EG")))
        assertEquals("Italien", languageName(italian, Locale.FRANCE))
    }

    @Test
    fun searchingIgnoresTheTurkishDotAndArabicVowelMarks() {
        assertEquals(plainText("Istanbul"), plainText("İSTANBUL"))
        assertEquals("العربية", plainText("الْعَرَبِيَّة"))
    }

    @Test
    fun searchingIgnoresTheGreekFinalSigmaAndTheTurkishDotlessI() {
        // Lower case makes a final capital sigma the final form, which a whole word has not.
        assertEquals(plainText("Ρωσία"), plainText("ΡΩΣ") + "ια")
        assertEquals(plainText("Ελλάς"), plainText("ελλασ"))
        // "Irak" in Turkish small letters is "ırak", with a dotless i.
        assertEquals(plainText("Irak"), plainText("ırak"))
    }

    /** Replaces the narrow and ordinary no-break spaces some locales use with spaces. */
    private fun normalize(text: String) = text.replace('\u202F', ' ').replace('\u00A0', ' ')
}

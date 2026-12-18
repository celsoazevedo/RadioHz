package com.celsoazevedo.radiohz.ui.format

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.icu.text.MeasureFormat.FormatWidth.NARROW
import android.icu.text.MeasureFormat.FormatWidth.SHORT
import android.icu.text.MeasureFormat.FormatWidth.WIDE
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.data.validation.plainText
import com.celsoazevedo.radiohz.testing.SampleData
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The formatters, table by table, in several locales and with the 12 and 24-hour settings. The text
 * is English (the only language so far); numbers, dates and times follow the locale.
 */
@RunWith(AndroidJUnit4::class)
class FormatTest {
    private val uk = Locale.UK
    private val us = Locale.US
    private val german = Locale.GERMANY
    private val arabic = Locale.forLanguageTag("ar-EG")

    private fun resources(locale: Locale): Resources {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val configuration =
            Configuration(context.resources.configuration).apply { setLocale(locale) }
        return context.createConfigurationContext(configuration).resources
    }

    private fun times(locale: Locale, is24Hour: Boolean, zone: ZoneId = ZoneOffset.UTC) =
        TimeFormats(resources(locale), locale, zone, is24Hour, LocalDate.of(2026, 12, 6))

    private val evening = Instant.parse("2026-12-06T18:20:00Z")
    private val later = Instant.parse("2026-12-06T19:05:00Z")

    @Test
    fun timesFollowTheLocaleAndThe12Or24HourSetting() {
        // locale, 24-hour, expected
        val table =
            listOf(
                Triple(uk, true, "18:20"),
                Triple(uk, false, "6:20 pm"),
                Triple(us, true, "18:20"),
                Triple(us, false, "6:20 PM"),
                Triple(german, true, "18:20"),
                Triple(arabic, true, "١٨:٢٠"),
            )
        table.forEach { (locale, is24Hour, expected) ->
            assertEquals(
                "$locale $is24Hour",
                expected,
                normalize(times(locale, is24Hour).time(evening)),
            )
        }
    }

    @Test
    fun timesAreInTheClocksZone() {
        assertEquals(
            "19:20",
            times(uk, true, ZoneId.of("Europe/Lisbon")).time(Instant.parse("2026-07-01T18:20:00Z")),
        )
    }

    @Test
    fun dayHeadingsAreTodayYesterdayThenTheDate() {
        // instant, locale, expected
        val table =
            listOf(
                Triple(evening, uk, "Today"),
                Triple(Instant.parse("2026-12-06T00:00:00Z"), uk, "Today"),
                Triple(Instant.parse("2026-12-05T23:59:00Z"), uk, "Yesterday"),
                Triple(Instant.parse("2026-12-03T10:00:00Z"), uk, "Thu 3 Dec"),
                Triple(Instant.parse("2026-12-03T10:00:00Z"), us, "Thu, Dec 3"),
                Triple(Instant.parse("2026-12-03T10:00:00Z"), german, "Do., 3. Dez."),
                Triple(Instant.parse("2025-12-29T10:00:00Z"), uk, "Mon, 29 Dec 2025"),
            )
        table.forEach { (instant, locale, expected) ->
            assertEquals("$instant $locale", expected, normalize(times(locale, true).day(instant)))
        }
    }

    @Test
    fun rangesUseAPlainHyphenAndNowForOneGoingOn() {
        val uk24 = times(uk, true)
        assertEquals("18:20 - 19:05", uk24.range(evening, later))
        assertEquals("18:20 - now", uk24.range(evening, null))
        assertEquals("Today, 18:20 - 19:05", uk24.dayAndRange(evening, later))
        assertEquals("Today, 18:20", uk24.dayAndTime(evening))
        assertEquals("6:20 PM - 7:05 PM", normalize(times(us, false).range(evening, later)))
    }

    @Test
    fun durationsInWordsAndAsAClock() {
        // duration, words, clock
        val table =
            listOf(
                Triple(Duration.ZERO, "0\u00A0secs", "0:00"),
                Triple(10.seconds, "10\u00A0secs", "0:10"),
                Triple(59.seconds + 999.milliseconds, "59\u00A0secs", "0:59"),
                Triple(45.minutes, "45\u00A0mins", "45:00"),
                Triple(12.minutes + 48.seconds, "12\u00A0mins", "12:48"),
                Triple(1.hours, "1\u00A0hr", "1:00:00"),
                Triple(2.hours + 45.minutes + 30.seconds, "2\u00A0hrs, 45\u00A0mins", "2:45:30"),
                Triple(133.minutes + 2.seconds, "2\u00A0hrs, 13\u00A0mins", "2:13:02"),
            )
        val resources = resources(uk)
        table.forEach { (duration, words, clock) ->
            assertEquals("$duration", words, formatDuration(resources, duration))
            assertEquals("$duration", clock, formatClock(duration, uk))
        }
        assertEquals("١٢:٤٨", formatClock(12.minutes + 48.seconds, arabic))
    }

    @Test
    fun clocksUseTheLocalesSeparatorAndDigits() {
        // locale, 12 min 48 s, 1 h 2 min 3 s
        val table =
            listOf(
                Triple(uk, "12:48", "1:02:03"),
                Triple(Locale.JAPAN, "12:48", "1:02:03"),
                Triple(Locale.forLanguageTag("fi-FI"), "12.48", "1.02.03"),
                Triple(arabic, "١٢:٤٨", "١:٠٢:٠٣"),
                Triple(Locale.forLanguageTag("ar-EG-u-nu-latn"), "12:48", "1:02:03"),
            )
        table.forEach { (locale, short, long) ->
            assertEquals("$locale", short, formatClock(12.minutes + 48.seconds, locale))
            assertEquals("$locale", long, formatClock(1.hours + 2.minutes + 3.seconds, locale))
        }
        assertEquals("100:00:09", formatClock(100.hours + 9.seconds, uk))
        assertEquals("0:00", formatClock((-5).seconds, uk))
    }

    /** Lengths in whole words, as screen readers read the sleep timer's lengths. */
    @Test
    fun durationsInFull() {
        val table =
            listOf(
                45.minutes to "45\u00A0minutes",
                1.hours to "1\u00A0hour",
                1.hours + 30.minutes to "1\u00A0hour, 30\u00A0minutes",
                2.hours + 59.seconds to "2\u00A0hours",
                1.minutes to "1\u00A0minute",
                30.seconds to "30\u00A0seconds",
                (-5).minutes to "0\u00A0seconds",
            )
        val resources = resources(uk)
        table.forEach { (duration, words) ->
            assertEquals("$duration", words, formatDuration(resources, duration, WIDE))
        }
        assertEquals("45\u00A0Minuten", formatDuration(resources(german), 45.minutes, WIDE))
    }

    /**
     * The three widths, as ICU writes them in British English on Android 16 (the JVM tests' API
     * level) and Android 10 (the app's least): the sleep timer's tiles take the widest that fits.
     */
    @Test fun durationsAtEachWidth() = assertDurationsAtEachWidth()

    @Test @Config(sdk = [29]) fun durationsAtEachWidthOnAndroid10() = assertDurationsAtEachWidth()

    private fun assertDurationsAtEachWidth() {
        val resources = resources(uk)
        val length = 1.hours + 30.minutes
        assertEquals("1\u00A0hour, 30\u00A0minutes", formatDuration(resources, length, WIDE))
        assertEquals("1\u00A0hr, 30\u00A0mins", formatDuration(resources, length, SHORT))
        assertEquals("1h 30m", formatDuration(resources, length, NARROW))
        assertEquals("2\u00A0hrs", formatDuration(resources, 2.hours, SHORT))
        assertEquals("45m", formatDuration(resources, 45.minutes, NARROW))
    }

    /**
     * Japanese writes a length without the spaces ICU puts in it, "1 時間 30 分", each number joined
     * to its unit by a word joiner, so that the short form fits the sleep timer's tiles; on Android
     * 10 as on 16.
     */
    @Test fun japaneseDurationsHaveNoSpaces() = assertJapaneseDurationsHaveNoSpaces()

    @Test
    @Config(sdk = [29])
    fun japaneseDurationsHaveNoSpacesOnAndroid10() = assertJapaneseDurationsHaveNoSpaces()

    private fun assertJapaneseDurationsHaveNoSpaces() {
        val resources = resources(Locale.JAPAN)
        val length = 1.hours + 30.minutes
        assertEquals("1\u2060時間30\u2060分", formatDuration(resources, length, WIDE))
        assertEquals("1\u2060時間30\u2060分", formatDuration(resources, length, SHORT))
        assertEquals("15\u2060分", formatDuration(resources, 15.minutes))
    }

    /**
     * In every locale and width, a number is never parted from its unit at the end of a line: no
     * space a line may break at follows a figure. ICU's forms differ between Android versions, so
     * this holds on both.
     */
    @Test fun aNumberKeepsToItsUnit() = assertANumberKeepsToItsUnit()

    @Test @Config(sdk = [29]) fun aNumberKeepsToItsUnitOnAndroid10() = assertANumberKeepsToItsUnit()

    private fun assertANumberKeepsToItsUnit() {
        val locales = listOf("en-GB", "en-US", "pt-PT", "pt-BR", "de-DE", "fr-FR", "ja-JP", "ar-EG")
        val lengths = listOf(15.minutes, 1.hours, 1.hours + 30.minutes, 2.hours, 10.seconds)
        for (tag in locales) {
            val resources = resources(Locale.forLanguageTag(tag))
            for (width in listOf(WIDE, SHORT, NARROW)) {
                for (length in lengths) {
                    val text = formatDuration(resources, length, width)
                    assertNull("$tag $width \"$text\"", BREAK_AFTER_FIGURE.find(text)?.value)
                }
            }
        }
    }

    @Test
    fun aDurationBelowZeroReadsAsZero() {
        assertEquals("0\u00A0secs", formatDuration(resources(uk), (-5).seconds))
        assertEquals("0\u00A0secs", formatDuration(resources(uk), (-2).hours))
    }

    @Test
    fun sizesInDecimalUnits() {
        // bytes, UK, German
        val table =
            listOf(
                Triple(0L, "0 B", "0 B"),
                Triple(999L, "999 B", "999 B"),
                Triple(1_000L, "1 kB", "1 kB"),
                Triple(12_300_000L, "12.3 MB", "12,3 MB"),
                Triple(46_340_000L, "46.3 MB", "46,3 MB"),
                Triple(99_960_000L, "100 MB", "100 MB"),
                Triple(232_000_000L, "232 MB", "232 MB"),
                Triple(999_600_000L, "1 GB", "1 GB"),
                Triple(41_000_000_000L, "41 GB", "41 GB"),
                Triple(1_250_000_000_000L, "1,250 GB", "1.250 GB"),
            )
        table.forEach { (bytes, inUk, inGerman) ->
            assertEquals("$bytes", inUk, formatSize(resources(uk), bytes))
            assertEquals("$bytes", inGerman, formatSize(resources(german), bytes))
        }
    }

    /**
     * A recording's row: one decimal only below 10 of a unit, in the locale's narrow units, with a
     * space only where the locale puts one, a no-break space, so that the size never breaks across
     * lines (docs/features/recordings.md, what it shows): none in English, one in German and in
     * Arabic, whose unit would otherwise touch its number.
     */
    @Test
    fun compactSizesKeepADecimalOnlyBelowTenAndTheLocalesSpace() {
        // bytes, UK, German
        val table =
            listOf(
                Triple(999L, "999B", "999\u00A0B"),
                Triple(80_000L, "80kB", "80\u00A0kB"),
                Triple(1_200_000L, "1.2MB", "1,2\u00A0MB"),
                Triple(9_940_000L, "9.9MB", "9,9\u00A0MB"),
                Triple(9_960_000L, "10MB", "10\u00A0MB"),
                Triple(12_300_000L, "12MB", "12\u00A0MB"),
                Triple(23_160_000L, "23MB", "23\u00A0MB"),
                Triple(232_000_000L, "232MB", "232\u00A0MB"),
                Triple(1_200_000_000L, "1.2GB", "1,2\u00A0GB"),
            )
        table.forEach { (bytes, inUk, inGerman) ->
            assertEquals("$bytes", inUk, formatSize(resources(uk), bytes, compact = true))
            assertEquals("$bytes", inGerman, formatSize(resources(german), bytes, compact = true))
        }
        val arabic = resources(Locale.forLanguageTag("ar-EG"))
        assertEquals("\u0665\u0669\u00A0\u0643.\u0628", formatSize(arabic, 59_000, compact = true))
        listOf("ar-EG", "fa-IR", "iw-IL", "ja-JP", "ru-RU", "fr-FR").forEach { tag ->
            val size = formatSize(resources(Locale.forLanguageTag(tag)), 59_000, compact = true)
            assertEquals(tag, false, size.contains(' '))
        }
    }

    /**
     * The parts of a line are separated by a middle dot, but in the Arabic script by a bullet,
     * since a middle dot reads there as the zero, "٠" (docs/text.md, other marks).
     */
    @Test
    fun theSeparatorIsNeverReadAsADigit() {
        listOf("ar", "ar-EG", "ar-MA", "fa-IR").forEach {
            assertEquals(it, " \u2022 ", separator(Locale.forLanguageTag(it)))
        }
        listOf("en-GB", "de-DE", "iw-IL", "he-IL", "ja-JP", "hi-IN").forEach {
            assertEquals(it, " \u00B7 ", separator(Locale.forLanguageTag(it)))
        }
        val egypt = resources(Locale.forLanguageTag("ar-EG"))
        assertTrue(stationDetails(egypt, SampleData.harbourJazz, null).contains(" \u2022 "))
        listOf(R.string.files_and_duration, R.string.recordings_when_length_size).forEach {
            assertTrue(egypt.getString(it, "a", "b", "c").contains(" \u2022 "))
        }
    }

    @Test
    fun countsUsePluralsAndTheLocalesDigits() {
        // count, UK, German
        val table =
            listOf(
                Triple(1, "1 file", "1 Datei"),
                Triple(5, "5 files", "5 Dateien"),
                Triple(1250, "1,250 files", "1.250 Dateien"),
            )
        table.forEach { (count, inUk, inGerman) ->
            assertEquals(inUk, formatCount(resources(uk), R.plurals.files, count))
            assertEquals(inGerman, formatCount(resources(german), R.plurals.files, count))
        }
    }

    @Test
    fun placeAndTagsLine() {
        // station, expected in the UK, expected in German
        val table =
            listOf(
                Triple(SampleData.harbourJazz, "Bristol · jazz · swing", "Bristol · jazz · swing"),
                Triple(SampleData.meadowTalk, "Ireland · talk · news", "Irland · talk · news"),
                Triple(SampleData.nowherePop, "pop", "pop"),
                Triple(
                    SampleData.rightToLeft,
                    "Egypt · arabic · music",
                    "Ägypten · arabic · music",
                ),
                Triple(
                    SampleData.harbourJazz.copy(state = "", tags = "", countryCode = ""),
                    "",
                    "",
                ),
                // A state that is just the country's name gives the country, named in the locale.
                Triple(
                    SampleData.meadowTalk.copy(state = "IRELAND"),
                    "Ireland · talk · news",
                    "Irland · talk · news",
                ),
                Triple(
                    SampleData.riversideClassical.copy(state = "Portugal", countryCode = "PT"),
                    "Portugal · classical",
                    "Portugal · classical",
                ),
                // Empty tags, symbol-only tags, repeats and tags equal to the place or country go.
                Triple(
                    SampleData.harbourJazz.copy(
                        tags = " , ###, bristol, united kingdom, Jazz, jazz, swing, bebop",
                    ),
                    "Bristol · Jazz · swing",
                    "Bristol · Jazz · swing",
                ),
                Triple(
                    SampleData.harbourJazz.copy(countryCode = "X1", state = ""),
                    "jazz · swing",
                    "jazz · swing",
                ),
            )
        table.forEach { (station, inUk, inGerman) ->
            assertEquals(station.name, inUk, placeAndTags(station, uk))
            assertEquals(station.name, inGerman, placeAndTags(station, german))
        }
    }

    @Test
    fun formatAndBitrateLabels() {
        val resources = resources(uk)
        // codec, label
        listOf(
                "MP3" to "MP3",
                "AAC+" to "AAC+",
                "AAC,H.264" to "AAC",
                "UNKNOWN" to null,
                "unknown" to null,
                "" to null,
            )
            .forEach { (codec, label) -> assertEquals(codec, label, formatLabel(codec)) }
        // bitrate, label
        listOf(
                128 to "128 kbps",
                0 to null,
                128_000 to "128 kbps",
                8_000 to "8 kbps",
                7_999 to "7,999 kbps",
            )
            .forEach { (bitrate, label) ->
                assertEquals("$bitrate", label, bitrateLabel(resources, bitrate))
            }
        assertEquals("AAC 64 kbps", formatAndBitrate(resources, SampleData.meadowTalk, null))
        assertNull(formatAndBitrate(resources, SampleData.riversideClassical, null))
        assertEquals(
            "128 kbps",
            formatAndBitrate(resources, SampleData.harbourJazz.copy(codec = ""), null),
        )
    }

    /** docs/features/player.md, item 3: "place · format bitrate", a part not known left out. */
    @Test
    fun stationDetailsArePlaceThenFormatAndBitrate() {
        val resources = resources(uk)
        assertEquals(
            "Bristol · MP3 128 kbps",
            stationDetails(resources, SampleData.harbourJazz, null),
        )
        assertEquals(
            "Ireland · AAC 64 kbps",
            stationDetails(resources, SampleData.meadowTalk, null),
        )
        assertEquals("AAC+ 48 kbps", stationDetails(resources, SampleData.nowherePop, null))
        assertEquals("Porto", stationDetails(resources, SampleData.riversideClassical, null))
        assertEquals(
            "",
            stationDetails(
                resources,
                SampleData.riversideClassical.copy(state = "", countryCode = ""),
                null,
            ),
        )
    }

    /**
     * docs/features/stations.md, station row: a saved station's label; none for radio-browser's.
     */
    @Test
    fun aSavedStationsSourceHasALabel() {
        val resources = resources(uk)
        val station = SampleData.harbourJazz

        assertNull(sourceLabel(resources, station))
        assertEquals(
            "Your station",
            sourceLabel(resources, station.copy(source = StationSource.Own)),
        )
        assertEquals(
            "Icecast",
            sourceLabel(resources, station.copy(source = StationSource.Icecast)),
        )
    }

    @Test
    fun formatAndBitrateAreOneStringThatTranslatorsCanOrder() {
        // The pseudo-locale marks each whole string: the line is one, not two joined in code.
        val accented = resources(Locale.forLanguageTag("en-XA"))
        val line = formatAndBitrate(accented, SampleData.meadowTalk, null)!!
        assertEquals(
            accented.getString(R.string.format_and_bitrate, "AAC", bitrateLabel(accented, 64)),
            line,
        )
        assertTrue(line, line.startsWith("[") && line.endsWith("]"))
    }

    @Test
    fun songLineIsArtistThenTitleOrTheOriginalText() {
        val resources = resources(uk)
        assertEquals(
            "Blue Pier Quartet · Low Tide",
            songLine(
                resources,
                Song("Blue Pier Quartet - Low Tide", "Blue Pier Quartet", "Low Tide"),
            ),
        )
        assertEquals(
            "Station identification",
            songLine(resources, Song("Station identification", null, null)),
        )
    }

    @Test
    fun songTitleIsTheTitleOrTheOriginalText() {
        assertEquals(
            "Low Tide",
            songTitle(Song("Blue Pier Quartet - Low Tide", "Blue Pier Quartet", "Low Tide")),
        )
        assertEquals(
            "Station identification",
            songTitle(Song("Station identification", null, null)),
        )
    }

    @Test
    fun copyTextIsTitleThenArtistOrTheOriginalText() {
        assertEquals(
            "Low Tide - Blue Pier Quartet",
            copyText(Song("Blue Pier Quartet - Low Tide", "Blue Pier Quartet", "Low Tide")),
        )
        assertEquals(
            "Station identification",
            copyText(Song("Station identification", null, null)),
        )
    }

    @Test
    fun countriesAreNamedInThePhonesLanguage() {
        assertEquals("Portugal", countryName(Country("PT"), uk))
        assertEquals("Royaume-Uni", countryName(Country("GB"), Locale.FRANCE))
        assertEquals("", countryName(Country(""), uk))
        assertEquals("", countryName(Country("G1"), uk))
    }

    @Test
    fun namesCompareWithoutCaseAccentsOrSpaceAround() {
        assertEquals("cote d'ivoire", plainText("  Côte d'Ivoire "))
        assertEquals(plainText("Mexico"), plainText("MÉXICO"))
        assertEquals("osterreich", plainText("Österreich"))
        assertEquals("", plainText("   "))
    }

    @Test
    fun theStationsPlaceUsesTheSameCountryName() {
        val station = SampleData.harbourJazz.copy(state = "")
        assertEquals(countryName(Country("GB"), german), place(station, german))
    }

    @Test
    fun countriesSortByTheNameShownInThePhonesAlphabet() {
        val countries = listOf("DE", "AT", "EG", "GB", "ES").map(::Country)

        // In German: Ägypten sorts with A, before Deutschland; Österreich sorts with O.
        assertEquals(
            listOf("EG", "DE", "AT", "ES", "GB"),
            countriesByName(countries, german).map { it.first.code },
        )
        assertEquals(
            listOf("AT", "EG", "DE", "ES", "GB"),
            countriesByName(countries, uk).map { it.first.code },
        )
    }

    @Test
    fun languagesAreNamedFromTheirCodeWithACapital() {
        assertEquals("Portuguese", languageName(Language("pt", "portuguese"), uk))
        assertEquals("Portugais", languageName(Language("pt", "portuguese"), Locale.FRANCE))
        // A code the phone does not know: radio-browser's own name.
        assertEquals("Klingon tlhIngan", languageName(Language("zz", "klingon tlhIngan"), uk))
    }

    @Test
    fun aLanguageNamedByThePhoneTakesItsCapitalAndRadioBrowsersNameAnEnglishOne() {
        val turkish = Locale.forLanguageTag("tr-TR")
        // The phone's name follows Turkish rules, where the capital of i is the dotted İ.
        assertEquals("İtalyanca", languageName(Language("it", "italian"), turkish))
        // radio-browser's names are English, so their capital is the English one.
        assertEquals("Italian dialect", languageName(Language("zz", "italian dialect"), turkish))
    }

    /**
     * In a sentence, such as "Popular in %1$s", a language is named as the phone gives it, in the
     * form that language uses within a sentence; one the phone does not know by radio-browser's own
     * name with an English capital, as [languageName] gives it.
     */
    @Test
    fun aLanguageInASentenceIsNamedAsThePhoneGivesIt() {
        val portuguese = Language("pt", "portuguese")
        assertEquals("Portuguese", languageInSentence(portuguese, uk))
        assertEquals("portugais", languageInSentence(portuguese, Locale.FRANCE))
        assertEquals("português", languageInSentence(portuguese, Locale.forLanguageTag("pt-PT")))
        assertEquals("Deutsch", languageInSentence(Language("de", "german"), Locale.GERMANY))
        val unknown = Language("zz", "italian dialect")
        assertEquals("Italian dialect", languageInSentence(unknown, Locale.FRANCE))
        assertEquals(
            languageName(unknown, Locale.FRANCE),
            languageInSentence(unknown, Locale.FRANCE),
        )
    }

    /** Replaces the narrow and ordinary no-break spaces some locales put in times with spaces. */

    /** A figure followed by a space that a line may break at. */
    private val BREAK_AFTER_FIGURE = Regex("\\p{Nd}[\\s\\u2009]")

    private fun normalize(text: String) = text.replace(' ', ' ').replace(' ', ' ')
}

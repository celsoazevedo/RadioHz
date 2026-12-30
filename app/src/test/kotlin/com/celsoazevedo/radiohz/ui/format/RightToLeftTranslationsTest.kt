package com.celsoazevedo.radiohz.ui.format

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.icu.text.Bidi
import android.icu.text.DecimalFormatSymbols
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.rules.SourceTree
import com.celsoazevedo.radiohz.rules.TranslationRuleTest
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The right-to-left translations as Android's bidirectional algorithm lays them out in a
 * right-to-left paragraph, as their pages show them (docs/text.md, other marks and translation): an
 * address's prefix keeps its marks after its letters, the path mark points the reading way without
 * being mirrored, which not every font does, numbers are in the locale's digits, and one song reads
 * in words.
 */
@RunWith(AndroidJUnit4::class)
class RightToLeftTranslationsTest {
    private val languages = listOf("ar-EG", "fa-IR", "iw-IL", "ur-PK").map(Locale::forLanguageTag)

    private fun resources(locale: Locale): Resources {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val configuration =
            Configuration(context.resources.configuration).apply { setLocale(locale) }
        return context.createConfigurationContext(configuration).resources
    }

    /** [text] laid out in a right-to-left paragraph. */
    private fun bidi(text: String) = Bidi().apply { setPara(text, Bidi.RTL, null) }

    @Test
    fun theAddressPrefixesKeepTheirMarksAfterTheirLetters() {
        languages.forEach { locale ->
            val resources = resources(locale)
            listOf(R.string.station_form_stream_detail, R.string.station_form_address_wrong)
                .forEach {
                    val shown =
                        bidi(resources.getString(it))
                            .writeReordered(Bidi.REMOVE_BIDI_CONTROLS.toInt())
                    // Shown from left to right, a prefix reads as written, not "//:https".
                    assertTrue("$locale: $shown", shown.contains("https://"))
                    assertTrue("$locale: $shown", shown.contains("http://"))
                }
        }
    }

    /** Of the strings with a path, those translated: the others show in English until they are. */
    @Test
    fun thePathMarkPointsTheReadingWayUnmirrored() {
        val untranslated =
            TranslationRuleTest.untranslatedOf(
                SourceTree.read(TranslationRuleTest.UNTRANSLATED),
            )
        val context = ApplicationProvider.getApplicationContext<Context>()
        val paths =
            listOf(
                    R.string.help_stations,
                    R.string.help_more_stations,
                    R.string.help_sound_stops,
                    R.string.help_history,
                    R.string.help_recording,
                    R.string.help_backup,
                )
                .filter { context.resources.getResourceEntryName(it) !in untranslated }
        languages.forEach { locale ->
            val resources = resources(locale)
            paths.forEach { id ->
                val text = resources.getString(id)
                val bidi = bidi(text)
                val marks = text.indices.filter { text[it] == '‹' || text[it] == '›' }
                assertTrue("$locale: $text", marks.isNotEmpty())
                marks.forEach {
                    // Left-pointing, at an even level, so no font mirrors it.
                    assertEquals("$locale: $text", '‹', text[it])
                    assertEquals("$locale: $text", 0, bidi.getLevelAt(it) % 2)
                }
            }
        }
    }

    /** Bengali is here too, the one other translation whose numbers have digits of their own. */
    @Test
    fun numbersTypedAreInTheLocalesDigits() {
        val strings =
            listOf(
                R.string.keep_six_months,
                R.string.keep_three_months,
                R.string.settings_keep_recordings_six_months,
                R.string.settings_keep_recordings_three_months,
                R.string.recording_limit_6_hours,
                R.string.recording_limit_48_hours,
                R.string.message_stopped_after_12_hours,
                R.string.recording_back_10,
                R.string.playback_keep_trying_10_minutes,
                R.string.sources_icecast_detail,
            )
        listOf("ar-EG", "fa-IR", "ur-PK", "bn-BD").map(Locale::forLanguageTag).forEach { locale ->
            val resources = resources(locale)
            val zero = DecimalFormatSymbols.getInstance(locale).zeroDigit
            strings.forEach { id ->
                val text = resources.getString(id)
                val digits = text.filter(Character::isDigit)
                assertTrue("$locale: $text", digits.isNotEmpty())
                assertTrue("$locale: $text", digits.all { it - zero in 0..9 })
            }
        }
    }

    @Test
    fun oneInArabicIsWrittenInWords() {
        val arabic = resources(Locale.forLanguageTag("ar-EG"))
        listOf(R.plurals.files, R.plurals.favourites_stations, R.plurals.history_songs).forEach {
            val one = arabic.getQuantityString(it, 1, "١")
            assertFalse(one, one.any(Character::isDigit))
        }
        assertEquals("أغنية واحدة", arabic.getQuantityString(R.plurals.history_songs, 1, "١"))
    }
}

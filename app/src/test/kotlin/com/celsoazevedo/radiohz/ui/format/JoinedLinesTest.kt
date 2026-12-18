package com.celsoazevedo.radiohz.ui.format

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.icu.text.Bidi
import android.text.TextDirectionHeuristics
import android.text.TextUtils
import android.view.View
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.testing.SampleData
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A line joined from parts, such as a station's place and tags, keeps its parts in the order they
 * are written and takes the page's direction, whatever the script of each part: on an English page
 * an Arabic part first does not turn the line right to left, and on an Arabic page an English line
 * still reads from the right. Each case is in a real right-to-left locale, ar-EG: the pseudo-locale
 * ar-XB marks every resource right to left, which would hide a fault in the parts.
 */
@RunWith(AndroidJUnit4::class)
class JoinedLinesTest {
    private val arabic = Locale.forLanguageTag("ar-EG")
    private val uk = Locale.UK

    /** A line as a page in [locale] shows it: its direction, and its [parts] from left to right. */
    private data class Shown(val rightToLeft: Boolean, val leftToRight: List<String>)

    /**
     * [line] laid out on a page in [locale]: as Compose's text and Android's, it takes the
     * direction of its first strong letter outside any isolate, or the page's when it has none, and
     * ICU's bidirectional algorithm, which Android's layout uses, orders its characters on the
     * screen.
     */
    private fun shown(line: String, locale: Locale, parts: List<String>): Shown {
        val page = TextUtils.getLayoutDirectionFromLocale(locale)
        val heuristic =
            if (page == View.LAYOUT_DIRECTION_RTL) TextDirectionHeuristics.FIRSTSTRONG_RTL
            else TextDirectionHeuristics.FIRSTSTRONG_LTR
        val rightToLeft = heuristic.isRtl(line, 0, line.length)
        val bidi =
            Bidi(
                line,
                if (rightToLeft) Bidi.DIRECTION_RIGHT_TO_LEFT else Bidi.DIRECTION_LEFT_TO_RIGHT,
            )
        val order = parts.sortedBy { part ->
            val start = line.indexOf(part)
            check(start >= 0) { "\"$part\" is not in \"$line\"" }
            (start until start + part.length).minOf { bidi.getVisualIndex(it) }
        }
        return Shown(rightToLeft, order)
    }

    private fun resources(locale: Locale): Resources {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val configuration =
            Configuration(context.resources.configuration).apply { setLocale(locale) }
        return context.createConfigurationContext(configuration).resources
    }

    // The station row's place and tags.

    @Test
    fun onAnEnglishPageAnArabicPlaceStaysFirstAndTheLineLeftToRight() {
        val station = SampleData.harbourJazz.copy(state = CAIRO, tags = "jazz,swing")

        val line = placeAndTags(station, uk)

        assertEquals(
            Shown(rightToLeft = false, leftToRight = listOf(CAIRO, "jazz", "swing")),
            shown(line, uk, listOf(CAIRO, "jazz", "swing")),
        )
    }

    @Test
    fun onAnEnglishPageTwoArabicTagsKeepTheirOrder() {
        val station = SampleData.harbourJazz.copy(tags = "$TARAB,$JAZZ")

        val line = placeAndTags(station, uk)

        assertEquals(
            Shown(rightToLeft = false, leftToRight = listOf("Bristol", TARAB, JAZZ)),
            shown(line, uk, listOf("Bristol", TARAB, JAZZ)),
        )
    }

    @Test
    fun onAnArabicPageAnEnglishLineReadsFromTheRight() {
        val line = placeAndTags(SampleData.harbourJazz, arabic)

        assertEquals(
            Shown(rightToLeft = true, leftToRight = listOf("swing", "jazz", "Bristol")),
            shown(line, arabic, listOf("Bristol", "jazz", "swing")),
        )
    }

    @Test
    fun anEnglishLineOnAnEnglishPageIsLeftAsItIs() {
        assertEquals("Bristol · jazz · swing", placeAndTags(SampleData.harbourJazz, uk))
    }

    // The song line, "Artist · Title".

    @Test
    fun theSongLineKeepsTheArtistFirstBothWays() {
        val english = Song("Blue Pier Quartet - Low Tide", "Blue Pier Quartet", "Low Tide")
        val mixed = Song("$SINGER - Low Tide", SINGER, "Low Tide")

        assertEquals(
            Shown(rightToLeft = true, leftToRight = listOf("Low Tide", "Blue Pier Quartet")),
            shown(
                songLine(resources(arabic), english),
                arabic,
                listOf("Blue Pier Quartet", "Low Tide"),
            ),
        )
        assertEquals(
            Shown(rightToLeft = false, leftToRight = listOf(SINGER, "Low Tide")),
            shown(songLine(resources(uk), mixed), uk, listOf(SINGER, "Low Tide")),
        )
    }

    // The format and the bitrate.

    @Test
    fun theFormatGoesIntoTheFormatAndBitrateSetApart() {
        val resources = resources(arabic)

        assertEquals(
            resources.getString(
                R.string.format_and_bitrate,
                isolated("AAC+", arabic),
                bitrateLabel(resources, 48),
            ),
            formatAndBitrate(resources, SampleData.nowherePop, null),
        )
        assertEquals("AAC+ 48 kbps", formatAndBitrate(resources(uk), SampleData.nowherePop, null))
    }

    private companion object {
        const val CAIRO = "القاهرة"
        const val TARAB = "طرب"
        const val JAZZ = "جاز"
        const val SINGER = "عمرو دياب"
    }
}

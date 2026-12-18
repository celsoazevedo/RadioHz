package com.celsoazevedo.radiohz.ui.format

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.icu.text.Bidi
import android.text.TextDirectionHeuristics
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Song
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A station's or song's name put into a sentence keeps its own direction and leaves the sentence's
 * alone, in a right-to-left language and in a left-to-right one. What the eye sees is worked out
 * with ICU's bidirectional algorithm, which Android's text layout uses too.
 */
@RunWith(AndroidJUnit4::class)
class NamesInSentencesTest {
    private val arabic = Locale.forLanguageTag("ar-EG")
    private val uk = Locale.UK

    /** "Add %1$s to favourites", as an Arabic translation would put it. */
    private val arabicSentence = "أضف %1\$s إلى المفضلة"

    /** [text] as it shows on the screen, from left to right, in a right-to-left paragraph. */
    private fun shownRightToLeft(text: String): String =
        Bidi(text, Bidi.DIRECTION_RIGHT_TO_LEFT)
            .writeReordered(Bidi.REMOVE_BIDI_CONTROLS.toInt() or Bidi.DO_MIRRORING.toInt())

    private fun resources(locale: Locale): Resources {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val configuration =
            Configuration(context.resources.configuration).apply { setLocale(locale) }
        return context.createConfigurationContext(configuration).resources
    }

    @Test
    fun aNameEndingInPunctuationKeepsItInPlaceInARightToLeftSentence() {
        for (name in listOf("Radio 1!", "KEXP (Seattle)", "101.5 FM")) {
            val sentence = arabicSentence.format(isolated(name, arabic))

            assertTrue(shownRightToLeft(sentence), shownRightToLeft(sentence).contains(name))
        }
    }

    @Test
    fun anArabicNameLeavesAnEnglishSentenceLeftToRight() {
        val sentence = "%1\$s removed from favourites".format(isolated("راديو المدينة!", uk))

        // Compose lays out a text by the direction of its first strong letter, as Android does.
        assertFalse(TextDirectionHeuristics.FIRSTSTRONG_LTR.isRtl(sentence, 0, sentence.length))
        assertTrue(
            Bidi(sentence, Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT)
                .writeReordered(Bidi.REMOVE_BIDI_CONTROLS.toInt())
                .endsWith("removed from favourites"),
        )
    }

    @Test
    fun aNameThatCannotUpsetASentenceIsLeftAsItIs() {
        // Screen readers and English text get it unchanged.
        assertEquals("Harbour Jazz", isolated("Harbour Jazz", uk))
        assertEquals("Radio 1!", isolated("Radio 1!", Locale.forLanguageTag("ja-JP")))
    }

    @Test
    fun theArtistAndTitleOfASongLineAreEachSetApart() {
        val song =
            Song("Blue Pier Quartet - Low Tide (Live)", "Blue Pier Quartet", "Low Tide (Live)")
        val line = songLine(resources(arabic), song)

        assertEquals(
            "${isolated("Blue Pier Quartet", arabic)} • ${isolated("Low Tide (Live)", arabic)}",
            line,
        )
        assertTrue(shownRightToLeft(line), shownRightToLeft(line).contains("Low Tide (Live)"))
        assertEquals(
            "Blue Pier Quartet · Low Tide (Live)",
            songLine(resources(uk), song),
        )
    }
}

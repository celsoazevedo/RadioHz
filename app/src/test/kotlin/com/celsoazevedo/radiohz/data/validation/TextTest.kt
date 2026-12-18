package com.celsoazevedo.radiohz.data.validation

import android.icu.lang.UCharacter
import android.icu.lang.UProperty
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The text check for untrusted data (docs/data.md, untidy data; docs/quality.md, security). Runs
 * with Robolectric for Android's ICU, which knows Unicode's Default_Ignorable_Code_Point property.
 */
@RunWith(AndroidJUnit4::class)
class TextTest {
    @Test
    fun cleansHostileText() {
        val cases =
            listOf(
                // Direction overrides and isolates that would show "exe.mp3" as "3pm.exe".
                "Radio \u202Eexe.mp3" to "Radio exe.mp3",
                "Radio \u2067evil\u2069 FM" to "Radio evil FM",
                "\u202A\u202B\u202C\u202D\u2066\u2068\u200E\u200F\u061CJazz" to "Jazz",
                // Control characters vanish; white space between words stays one space.
                "Rock\u0000\u0007\u001B[31mFM\u007F\u0085" to "Rock[31mFM",
                "Rock\tand\r\nRoll" to "Rock and Roll",
                "  >>   TOP   100  <<  " to ">> TOP 100 <<",
                "\u00A0Café\u2003\u3000Paris\u2028" to "Café Paris",
                // A lone surrogate, as a JSON "\ud800" escape gives.
                "Bad\uD800Surrogate" to "BadSurrogate",
                // Legitimate text is kept: accents, other scripts, emoji with joiners.
                "São Paulo Радио רדיו \uD83D\uDC69\u200D\uD83D\uDCBB" to
                    "São Paulo Радио רדיו \uD83D\uDC69\u200D\uD83D\uDCBB",
            )
        for ((raw, expected) in cases) {
            assertEquals(raw, expected, cleanText(raw, TextCap.StationName))
        }
    }

    /** Characters that only hide cannot make a name or a song invisible, or carry hidden text. */
    @Test
    fun removesCharactersThatOnlyHide() {
        val cases =
            listOf(
                "Radio\u200B\u2060\uFEFF FM" to "Radio FM",
                "Ja\u00ADzz \u3164\u115F\u1160\uFFA0Rock" to "Jazz Rock",
                "Rock\u034F\u17B4\u2061\u2064\u206A\u206F\uFFF0 FM" to "Rock FM",
                "Rock\uD82F\uDCA0\uD834\uDD73 FM" to "Rock FM",
                // Tag characters spelling hidden text, and the language tag.
                "Radio" + tags("ignore this") + "\uDB40\uDC01" to "Radio",
                // The interlinear annotation characters, which plain text should not carry.
                "\uFFF9Ra\uFFFAdio\uFFFB FM" to "Radio FM",
            )
        for ((raw, expected) in cases) {
            assertEquals(escaped(raw), expected, cleanText(raw, TextCap.StationName))
        }
    }

    /**
     * Besides control characters and the interlinear annotation characters, the removed characters
     * are exactly Unicode's Default_Ignorable_Code_Point ones, as Android's ICU has them, less the
     * joiners and variation selectors that text needs. White space and NEL, which become a space,
     * are left out here.
     */
    @Test
    fun theCharactersRemovedAreTheDefaultIgnorablesTextDoesNotNeed() {
        for (c in 0..0x10FFFF) {
            val space = Character.isWhitespace(c) || Character.isSpaceChar(c) || c == 0x85
            if (c in 0xD800..0xDFFF || space) continue
            val ignorable = UCharacter.hasBinaryProperty(c, UProperty.DEFAULT_IGNORABLE_CODE_POINT)
            val control = Character.getType(c) == Character.CONTROL.toInt()
            val removed = (ignorable && c !in KEPT_IGNORABLES) || control || c in 0xFFF9..0xFFFB
            val raw = "a" + String(Character.toChars(c))
            assertEquals("U+%04X".format(c), if (removed) "a" else raw, stripUnsafe(raw))
        }
    }

    @Test
    fun keepsJoinersAndSelectorsWhereTextNeedsThem() {
        val texts =
            listOf(
                // Persian with a zero-width non-joiner, Hindi with a joiner for a half form.
                "\u0645\u06CC\u200C\u062E\u0648\u0627\u0647\u0645",
                "\u0915\u094D\u200D\u0937",
                // Emoji: a heart, a keycap, a rainbow flag, a man with a skin tone and a beard.
                "\u2764\uFE0F",
                "#\uFE0F\u20E3",
                "\uD83C\uDFF3\uFE0F\u200D\uD83C\uDF08",
                "\uD83E\uDDD4\uD83C\uDFFB\u200D\u2642\uFE0F",
                // The flags of England and Scotland: a black flag, tag characters and a cancel tag.
                ENGLAND,
                BLACK_FLAG + tags("gbsct") + CANCEL_TAG,
                // A Chinese character with an ideographic variation selector.
                "\u845B\uDB40\uDD00",
                // Mongolian with a free variation selector and a vowel separator.
                "\u1820\u180B\u1828\u180E\u1820",
            )
        for (text in texts) {
            assertEquals(escaped(text), text, cleanText(text, TextCap.StationName))
        }
    }

    /**
     * A joiner is kept only after a character it can join, and a variation selector only directly
     * after a character it can vary; tag characters only in a flag. Otherwise they only hide.
     */
    @Test
    fun dropsJoinersSelectorsAndTagsWithNothingToAttachTo() {
        val cases =
            listOf(
                "\uFE0FRadio" to "Radio",
                "\u200DRadio\u200D\u200D \u200C\u180EFM" to "Radio\u200D FM",
                "a\uFE0F\uFE0F" to "a\uFE0F",
                "a \uFE0Fb" to "a b",
                "a\u0301\uFE0F" to "a\u0301",
                "a\u200D\uFE0F" to "a\u200D",
                "a" + tags("gbeng") + CANCEL_TAG to "a",
                // A flag's tags are digits or small letters, at most 7, ending in a cancel tag.
                BLACK_FLAG + tags("gbeng") to BLACK_FLAG,
                BLACK_FLAG + tags("gbengland") + CANCEL_TAG to BLACK_FLAG,
                BLACK_FLAG + tags("GB-ENG") + CANCEL_TAG to BLACK_FLAG,
                BLACK_FLAG + CANCEL_TAG to BLACK_FLAG,
                ENGLAND + tags("gbeng") + CANCEL_TAG to ENGLAND,
            )
        for ((raw, expected) in cases) {
            assertEquals(escaped(raw), expected, cleanText(raw, TextCap.StationName))
        }
    }

    /**
     * Spaces, joiners, selectors, marks and characters whose glyph is blank, with no letter, show
     * nothing: the text is empty.
     */
    @Test
    fun textWithNothingVisibleIsEmpty() {
        val invisible =
            listOf(
                "\u200B",
                "\u200B\u2060\uFEFF\u00AD",
                tags("hidden"),
                "\u3164",
                "\u115F\u1160 \uFFA0",
                "\u0301\u0302",
                "\u0301\u200D\u200C",
                " \u0301 \u20DD ",
                // The Braille blank, the musical null notehead and the Egyptian blanks.
                "\u2800",
                "\u2800 \u2800\u2800\u0301",
                "\u2800\uFE0F\u200D",
                "\uD834\uDD59",
                "\uD80D\uDC41 \uD80D\uDC42",
                // The Khitan small script filler, a combining mark.
                "\uD81B\uDFE4",
                // The interlinear annotation characters, alone and with a blank.
                "\uFFF9\uFFFA\uFFFB",
                "\uFFF9\u2800\uFFFA \uFFFB",
            )
        for (raw in invisible) {
            assertEquals(escaped(raw), "", cleanText(raw, TextCap.Song))
        }
    }

    /**
     * At most 8 combining marks follow one character, so none can draw far outside its row. The
     * scripts that stack the most marks need fewer: in [SAMPLES], Vietnamese and Thai have 2,
     * Devanagari 3, Hebrew with points and cantillation 4, and a Tibetan stack 6.
     */
    @Test
    fun atMostEightCombiningMarksFollowOneCharacter() {
        val acute = "\u0301"
        val cases =
            listOf(
                "a" + acute.repeat(9) to "a" + acute.repeat(8),
                "a" + acute.repeat(20) + " b" + acute.repeat(20) to
                    "a" + acute.repeat(8) + " b" + acute.repeat(8),
                // Joiners and removed characters between the marks do not start a new count.
                "a" + acute.repeat(4) + "\u200D" + acute.repeat(4) + "\u200B" + acute.repeat(4) to
                    "a" + acute.repeat(4) + "\u200D" + acute.repeat(4),
                // Spacing marks (Devanagari's vowel sign aa) and enclosing marks count too.
                "\u0915" + "\u093E".repeat(12) to "\u0915" + "\u093E".repeat(8),
                "x" + "\u20DD".repeat(12) to "x" + "\u20DD".repeat(8),
                // Marks with no letter before them count from the start.
                acute.repeat(12) + "a" to acute.repeat(8) + "a",
            )
        for ((raw, expected) in cases) {
            assertEquals(escaped(raw), expected, cleanText(raw, TextCap.StationName))
        }
    }

    /**
     * Text in every script the other tests use comes out as it went in, and so does text in the
     * scripts that stack the most marks or need joiners ([SAMPLES]).
     */
    @Test
    fun legitimateTextInManyScriptsIsUnchanged() {
        for (text in SAMPLES) {
            assertEquals(escaped(text), text, cleanText(text, TextCap.StationName))
        }
    }

    @Test
    fun emptyAndBlankBecomeEmpty() {
        for (raw in listOf(null, "", " ", "\t\n", "\u202E\u0000", "\u00A0\u3000")) {
            assertEquals("", cleanText(raw, TextCap.Song))
        }
    }

    @Test
    fun eachCapIsAsDecided() {
        assertEquals(
            mapOf(
                TextCap.StationName to 400,
                TextCap.Tags to 800,
                TextCap.Format to 32,
                TextCap.State to 100,
                TextCap.Song to 500,
                TextCap.Language to 100,
            ),
            TextCap.entries.associateWith { it.maxLength },
        )
    }

    @Test
    fun cutsToTheCapInCharacters() {
        for (cap in TextCap.entries) {
            val atCap = "a".repeat(cap.maxLength)
            assertEquals(atCap, cleanText(atCap, cap))
            assertEquals(atCap, cleanText(atCap + "b", cap))
        }
        // Counted in code points, as radio-browser counts: 400 emoji fit in a station name.
        val emoji = "\uD83C\uDFB5".repeat(400)
        assertEquals(emoji, cleanText(emoji, TextCap.StationName))
    }

    @Test
    fun veryLongInputIsCut() {
        val raw = "x\u202E ".repeat(1_000_000)
        val cleaned = cleanText(raw, TextCap.Song)
        assertTrue(cleaned.codePointCount(0, cleaned.length) <= TextCap.Song.maxLength)
        assertTrue(cleaned.startsWith("x x x"))
    }

    @Test
    fun neverSplitsACharacterAtTheCap() {
        val max = TextCap.Format.maxLength
        val cases =
            listOf(
                // A base letter with combining accents straddling the cap is dropped whole.
                "a".repeat(max - 1) + "e\u0301\u0302" to "a".repeat(max - 1),
                "a".repeat(max - 2) + "e\u0301" to "a".repeat(max - 2) + "e\u0301",
                // A surrogate pair is never cut in half.
                "a".repeat(max - 1) + "\uD83C\uDFB5" to "a".repeat(max - 1) + "\uD83C\uDFB5",
                // An emoji joined sequence straddling the cap is dropped whole.
                "a".repeat(max - 2) + "\uD83D\uDC69\u200D\uD83D\uDCBB" to "a".repeat(max - 2),
                // A flag (two regional indicators) straddling the cap is dropped whole.
                "a".repeat(max - 1) + "\uD83C\uDDF5\uD83C\uDDF9" to "a".repeat(max - 1),
                // No trailing space is left after a cut.
                "a".repeat(max - 1) + " bcd" to "a".repeat(max - 1),
            )
        for ((raw, expected) in cases) {
            assertEquals(raw, expected, cleanText(raw, TextCap.Format))
        }
    }

    private fun tags(text: String) =
        text.map { String(Character.toChars(TAG_BASE + it.code)) }.joinToString("")

    private fun escaped(text: String) =
        text.codePoints().toArray().joinToString("") {
            if (it in 0x20..0x7E) it.toChar().toString() else "U+%04X ".format(it)
        }

    private companion object {
        const val TAG_BASE = 0xE0000
        const val BLACK_FLAG = "\uD83C\uDFF4"
        const val CANCEL_TAG = "\uDB40\uDC7F"
        const val ENGLAND =
            "\uD83C\uDFF4\uDB40\uDC67\uDB40\uDC62\uDB40\uDC65\uDB40\uDC6E\uDB40\uDC67\uDB40\uDC7F"

        /** The joiners and variation selectors that text needs: the default-ignorables kept. */
        val KEPT_IGNORABLES =
            setOf(0x180E, 0x200C, 0x200D) +
                (0x180B..0x180D) +
                0x180F +
                (0xFE00..0xFE0F) +
                (0xE0100..0xE01EF)

        val SAMPLES =
            listOf(
                // The texts the other tests use: Latin, Cyrillic, Hebrew, Arabic, Japanese, emoji.
                "São Paulo Радио רדיו \uD83D\uDC69\u200D\uD83D\uDCBB",
                "Rádio Comercial 🎵",
                "راديو المدينة",
                "日本のラジオ",
                "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67\u200D\uD83D\uDC66",
                "\uD83D\uDC4B\uD83C\uDFFD",
                "\uD83C\uDDF5\uD83C\uDDF9",
                ENGLAND,
                // Greek and Chinese, as in the saved responses from radio-browser.
                "Ελληνικό Ραδιόφωνο 中国之声",
                // Vietnamese, composed and decomposed: e with a dot below and a circumflex.
                "Đài Tiếng nói Việt Nam",
                "Vie\u0323\u0302t",
                // Thai: consonants with a vowel below, a vowel above and a tone mark.
                "\u0E27\u0E34\u0E17\u0E22\u0E38 \u0E01\u0E39\u0E48 \u0E19\u0E49\u0E33",
                // Devanagari: a nukta, vowel signs, an anusvara, a virama and a candrabindu.
                "\u0930\u0947\u0921\u093F\u092F\u094B \u091C\u093C\u093F\u0902\u0926\u0917\u0940" +
                    " \u0915\u093C\u094D\u0937\u0901",
                // Hebrew with points and cantillation: four marks on shin.
                "\u05D1\u05BC\u05B0\u05E8\u05B5\u05D0\u05E9\u05C1\u05B4\u0596\u05BD\u05D9\u05EA",
                // Tibetan: om, and a Sanskrit syllable stacking six marks on one letter.
                "\u0F68\u0F7C\u0F7E \u0F40\u0FB5\u0FA8\u0FB1\u0F71\u0F74\u0F7E",
                // Korean, and Arabic with its vowel marks.
                "한국 라디오 \u0631\u064E\u0627\u062F\u0650\u064A\u0648",
                // Braille, "radio fm", with the Braille blank as its space; and a blank between
                // words of another script.
                "\u2817\u2801\u2819\u280A\u2815\u2800\u280B\u280D",
                "Radio\u2800FM",
            )
    }
}

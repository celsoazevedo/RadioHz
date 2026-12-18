package com.celsoazevedo.radiohz.data.validation

import java.text.BreakIterator
import java.text.Normalizer
import java.util.Locale

/**
 * The longest each kind of untrusted text may be, in characters (Unicode code points, as
 * radio-browser counts them). The station fields' caps are above the longest values radio-browser
 * holds today.
 */
enum class TextCap(val maxLength: Int) {
    StationName(400),
    Tags(800),
    Format(32),
    State(100),
    Song(500),
    Language(100);

    /**
     * How much of a text [cleanText] reads, in UTF-16 units: 16 for each character of the cap and
     * of two characters more. So a huge text, such as a title of megabytes in a stream's ID3 tag,
     * costs memory and time by the cap, not by its length, and what follows is never read.
     *
     * A text that keeps at least one unit in eight of these, after what the cleaning removes and
     * collapses, keeps at least two code points more than the cap, since a code point takes one or
     * two units. After the one space at the end that the trim may remove, one is left beyond the
     * cap: it tells a text that must be cut from one that ends at the cap, and decides whether the
     * cut falls within a character, since a character boundary depends only on the characters
     * before it and the one after it (Unicode's text segmentation, UAX #29). So such a text is
     * cleaned exactly as if it had been read whole. Only a text that is nearly all removed, such as
     * a flood of hidden characters, combining marks or white space, is cleaned from its start
     * alone, and is then as safe as any other.
     */
    internal val readLength: Int
        get() = 16 * (maxLength + 2)
}

/**
 * Cleans one piece of untrusted text (from the API, a playlist, stream metadata or a backup) for
 * storing and showing as plain text: removes what [stripUnsafe] removes; turns every run of white
 * space into one space; trims; and cuts it to [cap]'s length without splitting a character (a
 * letter and its accents, an emoji sequence). Reads only the start of a long text
 * ([TextCap.readLength]). Returns an empty string for null or empty input and for text that shows
 * nothing ([emptyIfInvisible]).
 */
fun cleanText(raw: String?, cap: TextCap): String {
    val kept = stripUnsafe(raw.orEmpty(), maxRead = cap.readLength)
    return emptyIfInvisible(cutToLength(collapseWhiteSpace(kept), cap.maxLength))
}

/**
 * Removes, in one pass, what can hide, reorder or overflow text:
 * - control characters and lone surrogates;
 * - Unicode's default-ignorable characters ([isDefaultIgnorable]), which show nothing, the
 *   direction controls and tag characters among them. Kept are the tags that write an emoji flag
 *   ([tagSequenceEnd]), and the joiners and variation selectors that scripts and emoji need, where
 *   they attach: a joiner ([isJoiner]) after a character, a mark or a selector, and a variation
 *   selector ([isSelector]) directly after a character that is not a space, mark, joiner or
 *   selector;
 * - the interlinear annotation characters ([isAnnotation]);
 * - combining marks beyond [MAX_MARKS] after one character. Joiners and removed characters between
 *   marks do not start a new count, so that none can be used to stack more.
 *
 * White space becomes a space, kept for the caller to collapse, so that a tab or a line break
 * between two words still separates them.
 *
 * Reads the first [maxRead] UTF-16 units of [text], and a surrogate pair or a flag's tags that
 * start within them; what follows is never read.
 */
internal fun stripUnsafe(text: String, maxRead: Int = text.length): String = buildString {
    var last = Kept.Start
    var marks = 0
    var i = 0
    val end = minOf(text.length, maxRead)
    while (i < end) {
        val c = text.codePointAt(i)
        i += Character.charCount(c)
        when {
            Character.isWhitespace(c) || Character.isSpaceChar(c) || c == NEXT_LINE -> {
                append(' ')
                last = Kept.Space
                marks = 0
            }
            isJoiner(c) ->
                if (last != Kept.Start && last != Kept.Space && last != Kept.Joiner) {
                    appendCodePoint(c)
                    last = Kept.Joiner
                }
            isSelector(c) ->
                if (last == Kept.Base) {
                    appendCodePoint(c)
                    last = Kept.Selector
                }
            isHidden(c) -> {}
            isMark(c) ->
                if (marks < MAX_MARKS) {
                    appendCodePoint(c)
                    last = Kept.Mark
                    marks++
                }
            else -> {
                appendCodePoint(c)
                last = Kept.Base
                marks = 0
                if (c == BLACK_FLAG) {
                    val end = tagSequenceEnd(text, i)
                    append(text, i, end)
                    i = end
                }
            }
        }
    }
}

/**
 * [text], or empty when it shows nothing: when it has only spaces, combining marks, joiners and
 * variation selectors, which draw nothing without a character to attach to, and characters whose
 * glyph is blank ([isBlankGlyph]). So a station with such a name has none, and such song
 * information is no song.
 */
internal fun emptyIfInvisible(text: String): String {
    var i = 0
    while (i < text.length) {
        val c = text.codePointAt(i)
        if (c != ' '.code && !isJoiner(c) && !isSelector(c) && !isMark(c) && !isBlankGlyph(c)) {
            return text
        }
        i += Character.charCount(c)
    }
    return ""
}

/** What [stripUnsafe] kept last, which decides whether a joiner or a selector may follow. */
private enum class Kept {
    Start,
    Space,
    Base,
    Mark,
    Joiner,
    Selector,
}

/** NEL, a line break that Java counts as a control character rather than white space. */
private const val NEXT_LINE = 0x85

/**
 * The most combining marks kept after one character. Scripts that stack marks need fewer: 2 in
 * Vietnamese and Thai, 3 in Devanagari, 4 in Hebrew with points and cantillation, about 6 in
 * Tibetan's Sanskrit stacks. More only draw outside the row, as "Zalgo" text does.
 */
private const val MAX_MARKS = 8

/**
 * Combining marks: non-spacing (Mn), enclosing (Me) and spacing (Mc). Spacing marks are counted
 * too, since they also attach to the character before them and lengthen it.
 */
internal fun isMark(c: Int): Boolean {
    val type = Character.getType(c)
    return type == Character.NON_SPACING_MARK.toInt() ||
        type == Character.ENCLOSING_MARK.toInt() ||
        type == Character.COMBINING_SPACING_MARK.toInt()
}

/**
 * Control characters, lone surrogates, the default-ignorables not kept and the interlinear
 * annotation characters.
 */
private fun isHidden(c: Int): Boolean =
    Character.getType(c) == Character.CONTROL.toInt() ||
        c in 0xD800..0xDFFF ||
        isDefaultIgnorable(c) ||
        isAnnotation(c)

/**
 * The interlinear annotation anchor, separator and terminator, which mark ruby (a reading above
 * some text) in plain text. They are format characters, not default-ignorable, but plain text shown
 * as plain text has no use for them: Unicode discourages them without an agreement between sender
 * and receiver. They draw nothing, so in a word they only hide a break, and alone they make text
 * that shows nothing. The text between them is kept, as it is shown.
 */
private fun isAnnotation(c: Int): Boolean = c in 0xFFF9..0xFFFB

/**
 * Characters whose glyph is blank by definition, though they are neither white space nor
 * default-ignorable: the Braille blank, the musical null notehead and the Egyptian full and half
 * blanks. They are kept in text that shows something, where they are used: Braille writes its blank
 * as a space.
 */
private fun isBlankGlyph(c: Int): Boolean =
    c == 0x2800 || c == 0x1D159 || c == 0x13441 || c == 0x13442

/**
 * The joiners that scripts and emoji need: the zero-width non-joiner (Persian, Indic scripts) and
 * joiner (Indic half forms, emoji sequences), and the Mongolian vowel separator.
 */
private fun isJoiner(c: Int): Boolean = c == 0x200C || c == 0x200D || c == 0x180E

/**
 * Variation selectors, which choose a form of the character before them: emoji or text style,
 * Chinese characters' variants, Mongolian's free variation selectors.
 */
private fun isSelector(c: Int): Boolean =
    c in 0xFE00..0xFE0F || c in 0xE0100..0xE01EF || c in 0x180B..0x180D || c == 0x180F

/**
 * Unicode's Default_Ignorable_Code_Point property, from DerivedCoreProperties.txt of Unicode 16.0
 * (unchanged in 17.0 and 18.0): characters that show nothing unless a font knows them, such as the
 * zero-width space, the word joiner, the byte order mark, Hangul fillers and the tag characters.
 * Java's Character has no such property, and Android's ICU, which has, is missing from the plain
 * JVM tests that run this code. TextTest checks this list against Android's ICU.
 */
private fun isDefaultIgnorable(c: Int): Boolean =
    when {
        c < 0x00AD -> false
        c < 0x2000 ->
            c == 0x00AD ||
                c == 0x034F ||
                c == 0x061C ||
                c in 0x115F..0x1160 ||
                c in 0x17B4..0x17B5 ||
                c in 0x180B..0x180F
        c < 0x10000 ->
            c in 0x200B..0x200F ||
                c in 0x202A..0x202E ||
                c in 0x2060..0x206F ||
                c == 0x3164 ||
                c in 0xFE00..0xFE0F ||
                c == 0xFEFF ||
                c == 0xFFA0 ||
                c in 0xFFF0..0xFFF8
        else -> c in 0x1BCA0..0x1BCA3 || c in 0x1D173..0x1D17A || c in 0xE0000..0xE0FFF
    }

private const val BLACK_FLAG = 0x1F3F4
private const val CANCEL_TAG = 0xE007F

/** The longest region code in a flag: CLDR's subdivision codes, such as `gbeng`, are 3 to 7. */
private const val MAX_FLAG_TAGS = 7

/**
 * Where the tag characters after a black flag end, when they write the flag of a region such as
 * England, Scotland or Wales (Unicode's emoji tag sequences): 1 to [MAX_FLAG_TAGS] tag digits or
 * small letters, then a cancel tag. [from], the index after the flag, when they do not, so that
 * they are removed as tags that only hide. Reads at most 8 characters.
 */
private fun tagSequenceEnd(text: String, from: Int): Int {
    var i = from
    var tags = 0
    while (i < text.length) {
        val c = text.codePointAt(i)
        i += Character.charCount(c)
        when {
            c == CANCEL_TAG -> return if (tags > 0) i else from
            tags < MAX_FLAG_TAGS && (c in 0xE0030..0xE0039 || c in 0xE0061..0xE007A) -> tags++
            else -> return from
        }
    }
    return from
}

/** Turns every run of spaces into one and trims the ends. */
internal fun collapseWhiteSpace(text: String): String = text.trim().replace(SPACES, " ")

private val SPACES = Regex(" {2,}")

/**
 * Cuts [text] to at most [maxCodePoints] code points, backing off to the last character boundary
 * (an extended grapheme cluster) so that no accent, emoji sequence or surrogate pair is split.
 */
internal fun cutToLength(text: String, maxCodePoints: Int): String {
    if (text.codePointCount(0, text.length) <= maxCodePoints) return text
    return cutAtBoundary(text, text.offsetByCodePoints(0, maxCodePoints))
}

/** Cuts [text] at [end], or at the last character boundary before it. Trims what is left. */
internal fun cutAtBoundary(text: String, end: Int): String {
    val characters = BreakIterator.getCharacterInstance()
    characters.setText(text)
    val boundary = if (characters.isBoundary(end)) end else characters.preceding(end)
    return text.substring(0, boundary.coerceAtLeast(0)).trimEnd()
}

/**
 * [text] as names are compared and searched: trimmed, without accents and in lower case, so that
 * "cote" finds "Côte d'Ivoire" and "Mexico" matches "México". The same for every language. The
 * Greek final sigma is the sigma, since lower case gives a capital one at the end of a word that
 * form, so that "ΡΩΣ" finds "Ρωσία"; and the Turkish dotless i is the i, so that "ırak" finds
 * "Irak", as "İ" without its dot already does.
 */
fun plainText(text: String): String =
    Normalizer.normalize(text.trim(), Normalizer.Form.NFD)
        .replace(MARKS, "")
        .lowercase(Locale.ROOT)
        .replace('ς', 'σ')
        .replace('ı', 'i')

/** The combining marks that NFD splits from accented letters. */
private val MARKS = Regex("\\p{M}+")

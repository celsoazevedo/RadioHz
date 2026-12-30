package com.celsoazevedo.radiohz.data.validation

import com.celsoazevedo.radiohz.data.withinProcessorTime
import java.lang.management.ManagementFactory
import java.text.BreakIterator
import java.text.Normalizer
import java.time.LocalDateTime
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The text check and the file name check against hostile text (docs/quality.md, untrusted data;
 * docs/playback.md, file name): random strings drawn from the characters that cause trouble, with
 * fixed seeds so that a failure repeats, and the invariants each check promises.
 */
class HostileTextTest {
    @Test
    fun cleanedTextKeepsItsPromisesForAnyInput() {
        for (seed in SEEDS) {
            val random = Random(seed)
            repeat(RUNS) {
                val raw = hostileText(random)
                for (cap in TextCap.entries) {
                    val cleaned = cleanText(raw, cap)
                    val context = "seed $seed, cap $cap: ${escaped(raw)}"
                    assertSafe(cleaned, context)
                    assertTrue(context, cleaned.codePointCount(0, cleaned.length) <= cap.maxLength)
                    assertFalse(context, cleaned.startsWith(" ") || cleaned.endsWith(" "))
                    assertFalse(context, "  " in cleaned)
                    assertEquals(context, cleaned, cleanText(cleaned, cap))
                    // A text that keeps more than its cap from what is read is cleaned as if it
                    // had been read whole.
                    val uncut = collapseWhiteSpace(stripUnsafe(raw, cap.readLength))
                    if (uncut.codePointCount(0, uncut.length) > cap.maxLength) {
                        val whole = collapseWhiteSpace(stripUnsafe(raw))
                        val expected = emptyIfInvisible(cutToLength(whole, cap.maxLength))
                        assertEquals(context, expected, cleaned)
                    }
                    if (showsSomething(cutToLength(uncut, cap.maxLength))) {
                        assertLongestPrefix(uncut, cleaned, cap, context)
                    } else {
                        assertEquals(context, "", cleaned)
                    }
                }
            }
        }
    }

    /**
     * docs/playback.md, recovery and missing files: a recording's name is read back, with or
     * without the number Android adds to a name that clashes; any other name is not a recording's.
     */
    @Test
    fun aRecordingsFileNameIsReadBack() {
        val start = LocalDateTime.of(2026, 12, 6, 21, 14, 5)
        val name = recordingFileName(start, "KEXP 90.3 (FM)", "aac")

        val expected = RecordingFileName(start, "aac", name)
        assertEquals(expected, recordingFileNameOrNull(name))
        assertEquals(expected, recordingFileNameOrNull(name.replace(".aac", " (2).aac")))
        assertTrue(expected.isOf("KEXP 90.3 (FM)"))
        assertFalse(expected.isOf("KEXP"))
        assertEquals(
            RecordingFileName(start, "mp3", "20261206-211405.mp3"),
            recordingFileNameOrNull("20261206-211405.mp3"),
        )
        val others =
            listOf(
                "Song.mp3",
                "20261306-211405_A.mp3",
                "20261206-211405_A",
                "20261206-211465_A.mp3",
                "20261206-21140_A.mp3",
                "20261206-2114055_A.mp3",
                ".hidden",
            )
        for (other in others) {
            assertEquals(other, null, recordingFileNameOrNull(other))
        }
    }

    /**
     * A recording made by a version up to 0.5.1 has its time to the minute: its name is still a
     * recording's, and its station is still found by it.
     */
    @Test
    fun aRecordingNamedToTheMinuteIsReadBack() {
        val minute = LocalDateTime.of(2026, 12, 6, 21, 14)
        val name = "20261206-2114_KEXP_90.3_(FM).aac"

        val expected = RecordingFileName(minute, "aac", name)
        assertEquals(expected, recordingFileNameOrNull(name))
        assertEquals(expected, recordingFileNameOrNull(name.replace(".aac", " (1).aac")))
        assertTrue(expected.isOf("KEXP 90.3 (FM)"))
        assertFalse(expected.isOf("KEXP"))
        assertEquals(
            RecordingFileName(minute, "mp3", "20261206-2114.mp3"),
            recordingFileNameOrNull("20261206-2114.mp3"),
        )
        // The longest name of that form, two bytes longer than one to the second, is found too.
        val long = "20261206-2114_" + "a".repeat(217) + ".aac"
        assertTrue(recordingFileNameOrNull(long)!!.isOf("a".repeat(300)))
    }

    @Test
    fun recordingFileNamesKeepTheirPromisesForAnyStationName() {
        val start = LocalDateTime.of(2026, 12, 6, 21, 14)
        for (seed in SEEDS) {
            val random = Random(seed)
            repeat(RUNS) {
                // Without underscores of its own, every underscore in the name stands for spaces.
                val raw = hostileText(random).replace('_', '-')
                for (extension in listOf("aac", "mp3")) {
                    val name = recordingFileName(start, raw, extension)
                    val context = "seed $seed: ${escaped(raw)} gave ${escaped(name)}"
                    // Each underscore stands for a space, as the joiner and selector rules see it.
                    assertSafe(name.replace('_', ' '), context)
                    assertTrue(context, Normalizer.isNormalized(name, Normalizer.Form.NFC))
                    assertTrue(context, utf8Bytes(name) <= MAX_FILE_NAME_BYTES)
                    assertTrue(context, name.startsWith("20261206-211400"))
                    assertTrue(context, name.endsWith(".$extension"))
                    assertFalse(context, name.endsWith("_.$extension") || "__" in name)
                    assertTrue(context, name.none { it in "\"*/:<>?\\| " })
                    assertEquals(context, name, String(name.toByteArray(), Charsets.UTF_8))
                }
                val part = fileNamePart(raw, 100)
                assertTrue(utf8Bytes(part) <= 100)
                assertTrue(escaped(raw), part.isEmpty() || showsSomething(part))
                assertEquals(escaped(raw), part, fileNamePart(part, 100))
            }
        }
    }

    @Test
    fun everyKindOfLineBreakSeparatesWords() {
        for (separator in
            listOf("\n", "\r", "\r\n", "\u000B", "\u000C", "\u0085", "\u2028", "\u2029")) {
            assertEquals(
                escaped(separator),
                "Rock FM",
                cleanText("Rock${separator}FM", TextCap.Song),
            )
        }
    }

    @Test
    fun whiteSpaceOfAnyKindAloneIsEmpty() {
        val spaces = (0..0xFFFF).filter { Character.isWhitespace(it) || Character.isSpaceChar(it) }
        assertEquals("", cleanText(String(spaces.toIntArray(), 0, spaces.size), TextCap.Song))
        val name = recordingFileName(LocalDateTime.of(2026, 12, 6, 21, 14), "\u2003\u3000", "aac")
        assertEquals("20261206-211400.aac", name)
    }

    /** One letter carrying 10,000 accents keeps 8 of them. */
    @Test
    fun aCombiningMarkFloodIsCutToEightMarks() {
        val flood = "x" + "\u0301".repeat(10_000)
        val eight = "x" + "\u0301".repeat(8)
        assertEquals(eight, cleanText(flood, TextCap.StationName))
        assertEquals("Radio $eight", cleanText("Radio $flood", TextCap.StationName))
        assertEquals(
            "20261206-211400_Radio_$eight.aac",
            recordingFileName(LocalDateTime.of(2026, 12, 6, 21, 14), "Radio $flood", "aac"),
        )
    }

    @Test
    fun anEmojiSequenceAtTheCapIsKeptOrDroppedWhole() {
        val max = TextCap.Format.maxLength
        val sequences =
            listOf(
                // A family: four people joined by three zero-width joiners.
                "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67\u200D\uD83D\uDC66",
                // A person with a skin tone.
                "\uD83D\uDC4B\uD83C\uDFFD",
                // The flag of England: a black flag and tag characters.
                "\uD83C\uDFF4\uDB40\uDC67\uDB40\uDC62\uDB40\uDC65" +
                    "\uDB40\uDC6E\uDB40\uDC67\uDB40\uDC7F",
                // A heart with the emoji variation selector.
                "\u2764\uFE0F",
            )
        for (sequence in sequences) {
            val length = sequence.codePointCount(0, sequence.length)
            for (before in max - length - 1..max) {
                val raw = "a".repeat(before) + sequence
                val expected =
                    if (before + length <= max) raw else "a".repeat(before.coerceAtMost(max))
                assertEquals(escaped(raw), expected, cleanText(raw, TextCap.Format))
            }
        }
    }

    /**
     * Each check reads the input once, and its one regular expression (runs of spaces) cannot
     * backtrack, so hostile input of the largest size that can arrive (a 2 MB API response) takes
     * well under a second of processor time.
     */
    @Test
    fun hostileInputOfTheLargestSizeIsQuick() {
        val size = 2 * 1024 * 1024
        val inputs =
            listOf(
                "a" + "\u0301".repeat(size),
                " ".repeat(size) + "x",
                " \u202E".repeat(size / 2),
                "a ".repeat(size / 2),
                "\uD800".repeat(size),
                "\uD83D\uDC69\u200D".repeat(size / 3),
                "/.".repeat(size / 2),
                "x - ".repeat(size / 4),
                "\uD83C\uDFF4\uDB40\uDC67".repeat(size / 4),
                "\u200B\uFE0F\u200D".repeat(size / 3),
            )
        for (input in inputs) {
            withinProcessorTime(PROCESSOR_SECONDS) {
                cleanText(input, TextCap.Tags)
                recordingFileName(LocalDateTime.of(2026, 12, 6, 21, 14), input, "aac")
                stationIdOrNull(input)
            }
        }
    }

    /**
     * A text of 12 MB, such as a title in a stream's ID3 tag (docs/data.md, caps and time-outs), is
     * read only as far as its cap needs, whatever it holds: cleaning it takes memory and processor
     * time by the cap, not by its length, on the main thread where song information arrives. A text
     * that is nearly all removed is cleaned from its start alone. The bytes this thread allocates
     * are counted after a short text has loaded the classes the cleaning uses.
     */
    @Test
    fun aHugeTextIsReadOnlyAsFarAsItsCapNeeds() {
        val size = 12 * 1024 * 1024
        val inputs =
            listOf(
                "a".repeat(size),
                "ab ".repeat(size / 3),
                "a" + "\u0301".repeat(size),
                "\u200B".repeat(size) + "Radio",
                " ".repeat(size) + "Radio",
            )
        val threads = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        cleanText("Radio \u0301 FM", TextCap.Song)
        for (input in inputs) {
            withinProcessorTime(HUGE_TEXT_SECONDS) {
                val before = threads.currentThreadAllocatedBytes
                cleanText(input, TextCap.Song)
                val allocated = threads.currentThreadAllocatedBytes - before
                assertTrue(
                    "Cleaning ${escaped(input.take(4))}... of ${input.length} units " +
                        "allocated $allocated bytes",
                    allocated < HUGE_TEXT_BYTES,
                )
            }
        }
        assertEquals("", cleanText("\u200B".repeat(size) + "Radio", TextCap.Song))
    }

    /**
     * No control character, direction control, broken surrogate pair, interlinear annotation
     * character or other character that only hides; a joiner only after a character it can join, a
     * variation selector only directly after a character it can vary, tag characters only after a
     * black flag; at most 8 marks on one character; and something to show, unless the text is
     * empty.
     */
    private fun assertSafe(text: String, context: String) {
        val codePoints = text.codePoints().toArray()
        var marks = 0
        for ((index, c) in codePoints.withIndex()) {
            val before = codePoints.getOrNull(index - 1)
            assertFalse("control $c, $context", Character.getType(c) == Character.CONTROL.toInt())
            assertFalse("direction control $c, $context", c in BIDI_CONTROLS)
            assertFalse("lone surrogate $c, $context", c in 0xD800..0xDFFF)
            assertFalse("annotation $c, $context", c in ANNOTATIONS)
            assertTrue(
                "white space $c, $context",
                c == ' '.code || !(Character.isWhitespace(c) || Character.isSpaceChar(c)),
            )
            val inFlag = c in TAGS && (before == BLACK_FLAG || before in TAGS)
            assertFalse(
                "hidden $c, $context",
                DEFAULT_IGNORABLES.any { c in it } && c !in JOINERS && c !in SELECTORS && !inFlag,
            )
            if (c in SELECTORS) assertTrue("selector, $context", before != null && isBase(before))
            if (c in JOINERS) {
                assertTrue("joiner, $context", before != null && before != ' '.code)
                assertFalse("joiner, $context", before in JOINERS)
            }
            when {
                c in JOINERS || c in SELECTORS -> {}
                isMark(c) -> marks++
                else -> marks = 0
            }
            assertTrue("marks, $context", marks <= 8)
        }
        assertTrue("nothing to show, $context", text.isEmpty() || showsSomething(text))
    }

    /**
     * True when [text] has a character that is not a space, a mark, a joiner, a selector or a
     * character whose glyph is blank.
     */
    private fun showsSomething(text: String) =
        text.codePoints().anyMatch { isBase(it) && it !in BLANKS }

    private fun isBase(c: Int) = c != ' '.code && !isMark(c) && c !in JOINERS && c !in SELECTORS

    private fun isMark(c: Int) = Character.getType(c) in MARK_TYPES

    /**
     * [cleaned] is [uncut] cut at a character boundary and trimmed, as long as [cap] allows: the
     * next character of [uncut] that is not a space would not fit. The trimmed space can end a
     * character, after a prepended mark such as U+0602.
     */
    private fun assertLongestPrefix(uncut: String, cleaned: String, cap: TextCap, context: String) {
        assertTrue(context, uncut.startsWith(cleaned))
        if (uncut == cleaned) return
        val characters = BreakIterator.getCharacterInstance()
        characters.setText(uncut)
        val cut =
            if (characters.isBoundary(cleaned.length)) cleaned.length
            else characters.following(cleaned.length)
        assertEquals(context, cleaned, uncut.substring(0, cut).trimEnd())
        var next = characters.following(cut)
        if (uncut.substring(0, next).trimEnd() == cleaned) next = characters.following(next)
        assertTrue(context, uncut.codePointCount(0, next) > cap.maxLength)
    }

    /**
     * A string of up to 1,200 pieces, each a code point from one of the pools of trouble below, or
     * a lone surrogate. Sometimes a long run of one piece, as a flood would be.
     */
    private fun hostileText(random: Random): String = buildString {
        val pieces = if (random.nextInt(10) == 0) random.nextInt(1200) else random.nextInt(120)
        repeat(pieces) {
            val pool = POOLS[random.nextInt(POOLS.size)]
            val range = pool[random.nextInt(pool.size)]
            val c = random.nextInt(range.first, range.last + 1)
            val times = if (random.nextInt(50) == 0) random.nextInt(1, 600) else 1
            repeat(times) { if (c in 0xD800..0xDFFF) append(c.toChar()) else appendCodePoint(c) }
        }
    }

    private fun utf8Bytes(text: String) = text.toByteArray(Charsets.UTF_8).size

    private fun escaped(text: String) =
        text
            .take(200)
            .map { if (it.code in 0x20..0x7E) "$it" else "\\u%04X".format(it.code) }
            .joinToString("")

    private companion object {
        val SEEDS = listOf(1L, 42L, 20261206L)
        const val RUNS = 1500

        /**
         * The bound on each hostile input's checks, in processor time: the slowest takes under a
         * fifth of a second on a recent Mac, and a regular expression that backtracked over 2 MB
         * would take far longer (docs/testing.md, limits on time).
         */
        const val PROCESSOR_SECONDS = 5.0

        /**
         * The bounds on cleaning a 12 MB text: each takes at most about 0.3 MB and a millisecond of
         * processor time on a recent Mac, so these are over ten times that.
         */
        const val HUGE_TEXT_BYTES = 4L * 1024 * 1024
        const val HUGE_TEXT_SECONDS = 0.05

        /** Unicode's Bidi_Control characters. */
        val BIDI_CONTROLS = setOf(0x061C, 0x200E, 0x200F) + (0x202A..0x202E) + (0x2066..0x2069)

        /** Unicode 16.0's Default_Ignorable_Code_Point characters (DerivedCoreProperties.txt). */
        val DEFAULT_IGNORABLES =
            listOf(
                0x00AD..0x00AD,
                0x034F..0x034F,
                0x061C..0x061C,
                0x115F..0x1160,
                0x17B4..0x17B5,
                0x180B..0x180F,
                0x200B..0x200F,
                0x202A..0x202E,
                0x2060..0x206F,
                0x3164..0x3164,
                0xFE00..0xFE0F,
                0xFEFF..0xFEFF,
                0xFFA0..0xFFA0,
                0xFFF0..0xFFF8,
                0x1BCA0..0x1BCA3,
                0x1D173..0x1D17A,
                0xE0000..0xE0FFF,
            )

        val JOINERS = setOf(0x180E, 0x200C, 0x200D)
        val SELECTORS = ((0x180B..0x180D) + 0x180F + (0xFE00..0xFE0F) + (0xE0100..0xE01EF)).toSet()
        val TAGS = 0xE0020..0xE007F

        /** Unicode's interlinear annotation anchor, separator and terminator. */
        val ANNOTATIONS = 0xFFF9..0xFFFB

        /**
         * Characters whose glyph is blank: the Braille blank, the musical null notehead and the
         * Egyptian full and half blanks.
         */
        val BLANKS = setOf(0x2800, 0x1D159, 0x13441, 0x13442)
        const val BLACK_FLAG = 0x1F3F4
        val MARK_TYPES =
            setOf(
                    Character.NON_SPACING_MARK,
                    Character.ENCLOSING_MARK,
                    Character.COMBINING_SPACING_MARK,
                )
                .map { it.toInt() }

        val POOLS: List<List<IntRange>> =
            listOf(
                // C0 and C1 controls, NUL and DEL.
                listOf(0x00..0x1F, 0x7F..0x9F),
                // Line and paragraph separators.
                listOf(0x0A..0x0D, 0x85..0x85, 0x2028..0x2029),
                // White space of every kind.
                listOf(
                    0x20..0x20,
                    0x09..0x09,
                    0xA0..0xA0,
                    0x1680..0x1680,
                    0x2000..0x200A,
                    0x202F..0x202F,
                    0x205F..0x205F,
                    0x3000..0x3000,
                ),
                // Direction controls.
                listOf(0x061C..0x061C, 0x200E..0x200F, 0x202A..0x202E, 0x2066..0x2069),
                // Zero-width characters and the byte order mark.
                listOf(0x200B..0x200D, 0x2060..0x2060, 0xFEFF..0xFEFF),
                // Other characters that only hide, joiners and selectors, and the black flag.
                listOf(
                    0x00AD..0x00AD,
                    0x034F..0x034F,
                    0x115F..0x1160,
                    0x17B4..0x17B5,
                    0x180B..0x180F,
                    0x2061..0x206F,
                    0x3164..0x3164,
                    0xFFA0..0xFFA0,
                    0xFFF0..0xFFF8,
                    0x1BCA0..0x1BCA3,
                    0x1D173..0x1D17A,
                    0xE0080..0xE0FFF,
                    0x1F3F4..0x1F3F4,
                ),
                // Combining marks: non-spacing, enclosing and spacing.
                listOf(0x0300..0x036F, 0x20D0..0x20FF, 0x093A..0x094F, 0x0F71..0x0F84),
                // Characters that draw nothing but are neither white space nor default-ignorable,
                // the Khitan small script filler (a combining mark) and other format characters.
                listOf(
                    0x2800..0x2800,
                    0x1D159..0x1D159,
                    0x13441..0x13442,
                    0xFFF9..0xFFFB,
                    0x16FE4..0x16FE4,
                    0x0600..0x0605,
                    0x13430..0x1343F,
                ),
                // Variation selectors and tag characters.
                listOf(0xFE00..0xFE0F, 0xE0100..0xE01EF, 0xE0000..0xE007F),
                // Lone surrogates.
                listOf(0xD800..0xDFFF),
                // Unassigned code points, private use and non-characters.
                listOf(
                    0x0378..0x0379,
                    0xE000..0xF8FF,
                    0xF0000..0xFFFFD,
                    0xFDD0..0xFDEF,
                    0xFFFE..0xFFFF,
                    0x10FFFE..0x10FFFF,
                ),
                // Letters of several scripts, digits and punctuation.
                listOf(0x21..0x7E, 0x0600..0x06FF, 0x0900..0x097F, 0x4E00..0x4FFF, 0x05D0..0x05EA),
                // Emoji, regional indicators and skin tones.
                listOf(0x1F300..0x1F64F, 0x1F1E6..0x1F1FF, 0x1F3FB..0x1F3FF),
                // What file systems refuse, and dots.
                listOf(
                    0x22..0x22,
                    0x2A..0x2A,
                    0x2E..0x2F,
                    0x3A..0x3A,
                    0x3C..0x3C,
                    0x3E..0x3F,
                    0x5C..0x5C,
                    0x7C..0x7C,
                ),
            )
    }
}

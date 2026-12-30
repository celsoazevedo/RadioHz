package com.celsoazevedo.radiohz.rules

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The translations into right-to-left languages read in their own direction (docs/text.md, other
 * marks and translation): Latin text that ends in marks is isolated, the path mark points the
 * reading way without the font's mirroring, and in the Arabic script numbers are written in the
 * digits the app formats them in and a line's parts are separated by a mark that is no digit. The
 * fixtures below show each check failing.
 */
class RightToLeftTranslationRuleTest {
    private val files =
        SourceTree.files.filter { path ->
            RES_FILE.matchEntire(path)?.groupValues?.get(1) in RIGHT_TO_LEFT
        }

    private fun violations(check: (String, String) -> List<Violation>) = files.flatMap {
        check(it, SourceTree.read(it))
    }

    @Test
    fun theTranslationsAreFound() {
        assertEquals(RIGHT_TO_LEFT, files.map { RES_FILE.matchEntire(it)!!.groupValues[1] }.toSet())
    }

    @Test
    fun theAddressPrefixesAreIsolated() {
        assertNoViolations(
            rule =
                "In a right-to-left translation, http:// and https:// stand between the " +
                    "left-to-right isolate and the pop directional isolate, so that their marks " +
                    "stay after the letters.",
            fix = "Write &#x2066;https://&#x2069;.",
            violations = violations(::prefixesNotIsolated),
        )
    }

    @Test
    fun thePathMarkPointsTheReadingWay() {
        assertNoViolations(
            rule =
                "In a right-to-left translation, the path mark is the left-pointing mark, U+2039, " +
                    "in a left-to-right isolate, so that it points the reading way whether or " +
                    "not the font mirrors it.",
            fix = "Write the steps of a path as الإعدادات &#x2066;‹&#x2069; المصادر.",
            violations = violations(::pathMarksNotLeftPointing),
        )
    }

    @Test
    fun theArabicScriptWritesItsOwnDigits() {
        assertNoViolations(
            rule =
                "In a translation in the Arabic script a number typed in the text is in the " +
                    "digits the app formats numbers in there: Arabic-Indic in Arabic, extended " +
                    "Arabic-Indic in Persian, Western in Urdu.",
            fix = "Write six as ٦ (Arabic), ۶ (Persian) or 6 (Urdu).",
            violations =
                files
                    .filter { ARABIC_SCRIPT.containsMatchIn(it) }
                    .flatMap {
                        otherDigits(it, SourceTree.read(it))
                    },
        )
    }

    @Test
    fun theArabicScriptSeparatesWithABullet() {
        assertNoViolations(
            rule =
                "In a translation in the Arabic script the parts of a line are separated by a " +
                    "bullet, since a middle dot reads as the zero there.",
            fix = "Write • (U+2022) for ·.",
            violations =
                files
                    .filter { ARABIC_SCRIPT.containsMatchIn(it) }
                    .flatMap {
                        middleDots(it, SourceTree.read(it))
                    },
        )
    }

    @Test
    fun paragraphsStartInTheirOwnDirection() {
        assertNoViolations(
            rule =
                "In a right-to-left translation, a Latin word that starts a paragraph stands " +
                    "between the left-to-right isolate and the pop directional isolate: a " +
                    "paragraph takes the direction of its first letter outside them.",
            fix = "Write &#x2066;Android&#x2069; at the start of the paragraph.",
            violations = violations(::paragraphsStartingInLatin),
        )
    }

    @Test
    fun theChecksFindTheirFaults() {
        val path = "app/src/main/res/values-ar/strings.xml"
        val text =
            """
            <resources>
                <!-- Not checked: http:// › 6 · -->
                <string name="a">يبدأ بـ http:// أو &#x2066;https://&#x2069;</string>
                <string name="b">الإعدادات › المصادر، الإعدادات ‹ المصادر</string>
                <string name="c">الإعدادات &#x2066;‹&#x2069; المصادر</string>
                <string name="d">%1${'$'}s بعد 6 ساعات، ٦ ساعات &#x2066;</string>
                <string name="e">%1${'$'}s · %2${'$'}s</string>
                <string name="f">المصادر\n\nIcecast: المصادر</string>
                <string name="g">%1${'$'}s المصادر\n\n&#x2066;Icecast&#x2069;: المصادر\n\nIcecast</string>
            </resources>
            """
                .trimIndent()
        assertEquals(listOf(3), prefixesNotIsolated(path, text).map { it.line })
        assertEquals(listOf(4), pathMarksNotLeftPointing(path, text).map { it.line })
        assertEquals(listOf(6), otherDigits(path, text).map { it.line })
        val urdu = "app/src/main/res/values-ur/strings.xml"
        assertEquals(listOf(6), otherDigits(urdu, text).map { it.line })
        assertEquals(
            emptyList<Violation>(),
            otherDigits(urdu, text.replace("٦", "6")),
        )
        assertEquals(listOf(7), middleDots(path, text).map { it.line })
        assertEquals(listOf(8), paragraphsStartingInLatin(path, text).map { it.line })
    }

    companion object {
        /** A values file of a resource folder, its language in the first group. */
        private val RES_FILE =
            Regex("""app/src/main/res/values-([a-z]{2})(?:-r[A-Z]{2})?/[^/]+\.xml""")

        /** The right-to-left languages the app is translated into, by their folders' codes. */
        private val RIGHT_TO_LEFT = setOf("ar", "fa", "iw", "ur")

        /** The folders of the languages written in the Arabic script. */
        private val ARABIC_SCRIPT = Regex("""/values-(ar|fa|ur)[-/]""")

        /** The zero of the digits the app formats numbers in, by the language's folder. */
        private val ZEROS = mapOf("ar" to '٠', "fa" to '۰', "ur" to '0')

        private const val LRI = "&#x2066;"
        private const val PDI = "&#x2069;"

        /** A string's or a plural item's text, on one line: what the checks read. */
        private val ITEM = Regex("""<(string|item)\b[^>]*>(.*)</(string|item)>""")

        /**
         * The placeholders and character references of a string, which hold digits of their own.
         */
        private val NOT_TEXT = Regex("""%\d+\$[a-z]|%[a-z%]|&#x?[0-9a-fA-F]+;""")

        /** Text between the left-to-right isolate and its pop. */
        private val ISOLATED = Regex("$LRI.*?$PDI")

        private fun itemLines(path: String, text: String, fault: (String) -> Boolean) =
            text.lines().mapIndexedNotNull { index, line ->
                val item = ITEM.find(line)?.groupValues?.get(2) ?: return@mapIndexedNotNull null
                if (fault(item)) Violation(path, index + 1, line) else null
            }

        fun prefixesNotIsolated(path: String, text: String): List<Violation> =
            itemLines(path, text) { item ->
                Regex("""https?://""").findAll(item).any {
                    !item.startsWith(LRI, it.range.first - LRI.length) ||
                        !item.startsWith(PDI, it.range.last + 1)
                }
            }

        fun pathMarksNotLeftPointing(path: String, text: String): List<Violation> =
            itemLines(path, text) { item ->
                '›' in item || item.replace("$LRI‹$PDI", "").contains('‹')
            }

        /** Paragraphs with right-to-left letters whose first letter outside an isolate is Latin. */
        fun paragraphsStartingInLatin(path: String, text: String): List<Violation> =
            itemLines(path, text) { item ->
                item.replace(ISOLATED, "").replace(NOT_TEXT, "").split("\\n").any { paragraph ->
                    paragraph.any(::isRightToLeft) &&
                        paragraph.first { it.isLetter() }.let { !isRightToLeft(it) }
                }
            }

        private fun isRightToLeft(char: Char) =
            char.directionality == CharDirectionality.RIGHT_TO_LEFT ||
                char.directionality == CharDirectionality.RIGHT_TO_LEFT_ARABIC

        /** Digits typed in the text that are not those of the language of [path]. */
        fun otherDigits(path: String, text: String): List<Violation> {
            val zero = ZEROS.getValue(ARABIC_SCRIPT.find(path)!!.groupValues[1])
            return itemLines(path, text) { item ->
                item.replace(NOT_TEXT, "").any { it.isDigit() && it !in zero..zero + 9 }
            }
        }

        fun middleDots(path: String, text: String): List<Violation> =
            itemLines(path, text) { item -> '·' in item }
    }
}

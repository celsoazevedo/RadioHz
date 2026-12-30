package com.celsoazevedo.radiohz.rules

import java.io.File
import org.junit.Test

/**
 * The repository uses plain hyphens (-) and straight quotes (' and ") only: no other dash, hyphen
 * or minus character and no curly quote, nor a character that stands in for an apostrophe, in any
 * text file, whether written as the character itself, as an XML or HTML entity (decimal,
 * hexadecimal or named) or as a Unicode escape in Kotlin, Java or Android resources. The single
 * right-pointing angle quotation mark (U+203A) and the middle dot (U+00B7) are allowed.
 *
 * Text in the app uses no contractions ("could not", not "couldn't"), which is checked in the
 * English string resources, outside their comments. Possessives ("the station's website") are
 * allowed. Contractions are a rule of English: other languages write an apostrophe where the check
 * would see one (Dutch "Zet 'm aan"), so translations are held only to the hyphens and quotes.
 *
 * Text the user reads, in the string resources, the store listing, the privacy policy and the
 * README, calls the device "device", never "phone", and the station directory "Radio Browser",
 * writing "radio-browser.info" only as its address (docs/text.md).
 *
 * This file builds the forbidden forms from their code points, so that it does not match itself.
 */
class TypographyRuleTest {
    @Test
    fun textFilesUsePlainHyphensAndStraightQuotesOnly() {
        val violations =
            SourceTree.files
                .filterNot { isExcluded(it) }
                .filter { isText(it) }
                .flatMap { path -> forbiddenTypography(path, SourceTree.read(path)) }

        assertNoViolations(
            rule =
                "Only the plain hyphen (-) may be used as a dash or minus sign, and only straight " +
                    "quotes (' and \") as quotation marks and apostrophes.",
            fix =
                "Replace each marked form with '-', ' or \". Text that must stay verbatim belongs " +
                    "in TypographyRuleTest.EXCLUDED_PATHS.",
            violations = violations,
        )
    }

    @Test
    fun textInTheAppHasNoContractions() {
        assertNoViolations(
            rule = "Text in the app uses no contractions.",
            fix = "Write the words in full: \"could not\", \"cannot\", \"is not\", \"it is\".",
            violations =
                SourceTree.files
                    .filter { isEnglishValuesFile(it) }
                    .flatMap { contractions(it, SourceTree.read(it)) },
        )
    }

    @Test
    fun textForUsersNamesTheDeviceAndRadioBrowser() {
        assertNoViolations(
            rule =
                "Text the user reads says \"device\", not \"phone\", and \"Radio Browser\", " +
                    "not \"radio-browser\", other than in its address, radio-browser.info.",
            fix = "Write \"the device\" or \"this device\", and \"Radio Browser\".",
            violations =
                SourceTree.files
                    .filter { isTextForUsers(it) }
                    .flatMap { wrongNames(it, SourceTree.read(it)) },
        )
    }

    private fun isText(path: String): Boolean {
        val bytes = File(SourceTree.root, path).inputStream().use { it.readNBytes(8192) }
        return bytes.none { it == 0.toByte() }
    }

    companion object {
        /**
         * Hyphen, non-breaking hyphen, figure dash, en dash, em dash, horizontal bar, minus sign,
         * and the curly quotes: left and right single, left and right double. Then what stands in
         * for them: the low and reversed quotes, the acute accent and the modifier letter
         * apostrophe written as an apostrophe, the hyphen bullet, the two- and three-em dashes, and
         * the small and fullwidth forms of the dash and hyphen-minus. The soft hyphen is not one:
         * tests write it, as text the app strips from what radio-browser sends.
         */
        val FORBIDDEN_CODE_POINTS: List<Int> =
            (0x2010..0x2015) +
                listOf(0x2212, 0x2018, 0x2019, 0x201C, 0x201D) +
                listOf(0x201A, 0x201B, 0x201E, 0x201F, 0x00B4, 0x02BC, 0x2043) +
                listOf(0x2E3A, 0x2E3B, 0xFE58, 0xFE63, 0xFF0D)

        /** The HTML names of the forbidden characters, which Markdown also renders. */
        private val ENTITY_NAMES =
            listOf(
                "hyphen",
                "dash",
                "ndash",
                "mdash",
                "horbar",
                "minus",
                "lsquo",
                "rsquo",
                "rsquor",
                "OpenCurlyQuote",
                "CloseCurlyQuote",
                "ldquo",
                "rdquo",
                "rdquor",
                "OpenCurlyDoubleQuote",
                "CloseCurlyDoubleQuote",
                "sbquo",
                "lsquor",
                "bdquo",
                "ldquor",
                "acute",
                "DiacriticalAcute",
                "hybull",
            )

        /** A forbidden character, entity or escape. */
        private val FORBIDDEN: Regex = run {
            val hex = FORBIDDEN_CODE_POINTS.joinToString("|") { "%04x".format(it) }
            val decimal = FORBIDDEN_CODE_POINTS.joinToString("|")
            val characters = FORBIDDEN_CODE_POINTS.joinToString("") { "\\x{%x}".format(it) }
            Regex(
                listOf(
                        "[$characters]",
                        "&#0*($decimal);",
                        "&#[xX]0*(?i:$hex);",
                        "&(${ENTITY_NAMES.joinToString("|")});",
                        // A backslash, one or more u (Java allows several), four hex digits.
                        "\\\\u+(?i:$hex)",
                    )
                    .joinToString("|"),
            )
        }

        /** Each line of [text], the contents of [path], with a forbidden form, each one marked. */
        fun forbiddenTypography(path: String, text: String): List<Violation> =
            text.lines().mapIndexedNotNull { index, line ->
                if (FORBIDDEN.containsMatchIn(line)) {
                    Violation(path, index + 1, line.replace(FORBIDDEN) { mark(it.value) })
                } else {
                    null
                }
            }

        /**
         * A values file of the app, and its folder: its strings, plurals and string arrays may be
         * in any file of the folder.
         */
        private val VALUES_FILE = Regex("""app/src/main/res/(values[^/]*)/[^/]+\.xml""")

        fun isValuesFile(path: String) = VALUES_FILE.matches(path)

        /**
         * Whether [path] is a values file in English: in values/, in a values folder with no
         * language (values-night, values-v31), or in one whose language is English (values-en-rUS).
         */
        fun isEnglishValuesFile(path: String): Boolean {
            val folder = VALUES_FILE.matchEntire(path)?.groupValues?.get(1) ?: return false
            val language = TranslationRuleTest.localeOf(folder)?.language
            return language == null || language == "en"
        }

        /** An apostrophe as a strings file writes it: escaped or not, or as an entity. */
        private const val APOSTROPHE = """(?:\\?'|&apos;|&#0*39;|&#[xX]0*27;)"""

        /**
         * A contraction: "n't", "'re", "'ll", "'ve", "'d", "'m", or "'s" after a pronoun or a word
         * that asks.
         */
        private val CONTRACTION =
            Regex(
                "(?i)(?:n${APOSTROPHE}t\\b|$APOSTROPHE(?:re|ll|ve|d|m)\\b|" +
                    "\\b(?:it|that|there|what|who|let|here|where|he|she|nothing|something|" +
                    "everything|how|why|when)${APOSTROPHE}s\\b)",
            )

        /** An XML comment, which may span lines. */
        private val COMMENT = Regex("""<!--[\s\S]*?-->""")

        /** Each line of [text], the strings file at [path], with a contraction outside comments. */
        fun contractions(path: String, text: String): List<Violation> {
            val lines = text.lines()
            val content = text.replace(COMMENT, ::blank)
            return content.lines().mapIndexedNotNull { index, line ->
                if (CONTRACTION.containsMatchIn(line)) Violation(path, index + 1, lines[index])
                else null
            }
        }

        /** The store listing's text, in any language. */
        private val STORE_TEXT = Regex("""fastlane/metadata/android/[^/]+/.+\.txt""")

        /**
         * Whether [path] is text the user reads: the app's values files, the store listing, the
         * privacy policy or the README.
         */
        fun isTextForUsers(path: String): Boolean =
            isValuesFile(path) ||
                STORE_TEXT.matches(path) ||
                path in setOf("PRIVACY.md", "README.md")

        /**
         * "phone" or "phone's", but not "phones", the kind of device beside tablets; and
         * "radio-browser" other than in its address.
         */
        private val WRONG_NAME = Regex("""(?i)\bphone\b|\bradio-browser\b(?!\.info)""")

        /** An XML tag, whose names and attributes the user does not read. */
        private val TAG = Regex("""<[^>]*>""")

        /**
         * Each line of [text], the contents of [path], that names the device "phone" or the
         * directory "radio-browser"; in a values file, outside comments and tags.
         */
        fun wrongNames(path: String, text: String): List<Violation> {
            val lines = text.lines()
            val content =
                if (isValuesFile(path)) {
                    text.replace(COMMENT, ::blank).replace(TAG, ::blank)
                } else {
                    text
                }
            return content.lines().mapIndexedNotNull { index, line ->
                if (WRONG_NAME.containsMatchIn(line)) Violation(path, index + 1, lines[index])
                else null
            }
        }

        /** [match] as spaces, its line breaks kept, so that line numbers stay true. */
        private fun blank(match: MatchResult): String = match.value.replace(Regex("[^\n]"), " ")

        /** Shows a forbidden character as its code point, and an entity or escape as written. */
        private fun mark(form: String): String =
            if (form.length == 1) "[U+%04X]".format(form[0].code) else "[$form]"

        /**
         * Files or folders (ending in "/") whose text must stay verbatim: licence texts, saved API
         * responses and saved song information, where real names contain dashes and curly quotes.
         */
        val EXCLUDED_PATHS =
            setOf(
                "LICENSE",
                "app/src/main/assets/licences/",
                "app/src/test/resources/radio-browser/",
                "app/src/test/resources/stream-metadata/",
            )

        /**
         * Whether [path] is skipped: it is in [EXCLUDED_PATHS] and not Markdown, which is written
         * by hand, as the notes beside the saved responses are.
         */
        fun isExcluded(path: String): Boolean =
            !path.endsWith(".md") && EXCLUDED_PATHS.any { path == it || path.startsWith(it) }
    }
}

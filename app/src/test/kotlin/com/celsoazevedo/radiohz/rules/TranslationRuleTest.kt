package com.celsoazevedo.radiohz.rules

import android.icu.text.PluralRules
import android.icu.util.ULocale
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.res.android.ConfigDescription
import org.robolectric.res.android.ResTable_config
import org.w3c.dom.Comment
import org.w3c.dom.Element
import org.xml.sax.InputSource

/**
 * Every translation, a folder app/src/main/res/values-<language>/ (the pseudo-locales excepted),
 * holds the English of values/ to its word: every string, no extras, the same placeholders, every
 * plural quantity its language uses, and the names the English notes keep; and the UK English of
 * each string US English changes is where English outside the United States finds it (docs/text.md,
 * Translation). The strings left for the translation pass, listed in [UNTRANSLATED], are not yet
 * required. Dashes and quotes in translations are held by [TypographyRuleTest], as in every file.
 *
 * It runs under Robolectric for Android's own ICU: its plural rules give the quantities
 * Resources.getQuantityString chooses among, and its likely scripts the folders Android falls back
 * to. On a tree with no translation the checks of the real tree pass with nothing to check; the
 * fixtures below show each one failing.
 */
@RunWith(AndroidJUnit4::class)
class TranslationRuleTest {
    private val untranslated by lazy { untranslatedOf(SourceTree.read(UNTRANSLATED)) }

    @Test
    fun translationsHoldEveryString() {
        assertNoViolations(
            rule =
                "A translation into a language holds every translatable string and plural of the " +
                    "English. Only a folder that Android falls back from to one of the same " +
                    "language and script (values/ for English) may hold some. A string not yet " +
                    "translated is listed in $UNTRANSLATED, a list that only shrinks and is " +
                    "empty for a release.",
            fix =
                "Translate each string named, in the folder named, in the file of its name. Add " +
                    "a new string to $UNTRANSLATED only to leave it for the translation pass.",
            violations = missing(tree, untranslated),
        )
    }

    @Test
    fun theStringsLeftUntranslatedAreStillUntranslated() {
        assertNoViolations(
            rule =
                "$UNTRANSLATED lists, once each and in alphabetical order, translatable strings " +
                    "and plurals of the English that a translation still lacks.",
            fix =
                "Remove from $UNTRANSLATED each name every translation now holds, or that the " +
                    "English no longer has.",
            violations = untranslatedFaults(tree, untranslated),
        )
    }

    /** Lint's missing translations are warnings only while strings are left untranslated. */
    @Test
    fun lintFindsMissingTranslationsOnceAllAreTranslated() {
        val build = "app/build.gradle.kts"
        assertNoViolations(
            rule =
                "With $UNTRANSLATED empty, lint's MissingTranslation keeps its own severity, an " +
                    "error.",
            fix = "Remove MissingTranslation from the lint block of $build.",
            violations =
                if (untranslated.isEmpty() && "MissingTranslation" in SourceTree.read(build))
                    listOf(Violation(build, 1, "MissingTranslation is lowered"))
                else emptyList(),
        )
    }

    @Test
    fun translationsHoldNothingTheEnglishLacks() {
        assertNoViolations(
            rule =
                "A translation holds only what the English has, of the same kind, and nothing " +
                    "the English marks translatable=\"false\".",
            fix = "Remove the resource, or give it the English's kind and name.",
            violations = extras(tree),
        )
    }

    @Test
    fun translationsKeepThePlaceholders() {
        assertNoViolations(
            rule =
                "A translation has the English's placeholders, numbered as the English numbers " +
                    "them and of the same type. A plural's items other than \"other\" may leave " +
                    "one out, but add none.",
            fix = "Write each placeholder as the English does, for example %1\$s.",
            violations = placeholderFaults(tree),
        )
    }

    @Test
    fun pluralsHaveEveryQuantityOfTheirLanguage() {
        assertNoViolations(
            rule =
                "A plural in a translation has every quantity Android's plural rules use for the " +
                    "folder's language.",
            fix = "Add an item for each quantity named.",
            violations = quantityFaults(tree),
        )
    }

    @Test
    fun namesStayAsTheyAre() {
        assertNoViolations(
            rule =
                "A name the English notes say is not translated appears in the translation as is.",
            fix = "Write the name as the English does.",
            violations = nameFaults(tree),
        )
    }

    @Test
    fun ukEnglishHoldsWhatUsEnglishChanges() {
        assertNoViolations(
            rule =
                "Android takes a string from any English folder before values/ for English " +
                    "outside the United States, and Android 16 counts Canada as near it, so each " +
                    "string values-en-rUS has is in ${UK_COPIES.joinToString(" and ")}, as values/ has it.",
            fix = "Copy each string named from values/ into the folder named, unchanged.",
            violations = ukEnglishFaults(tree),
        )
    }

    @Test
    fun everyNoteOnANameIsUnderstood() {
        assertNoViolations(
            rule =
                "A note that says a name is not translated quotes the name (\"RadioHz\" is the " +
                    "app's name and is not translated), or lists names before \"are names\".",
            fix = "Write the note in one of the two forms, so that the name is checked.",
            violations = notesNotUnderstood(tree.english),
        )
    }

    @Test
    fun theNotesOfTheEnglishNameTheirNames() {
        val english = tree.english.resources.associateBy { it.name }
        assertEquals(
            listOf("Radio Browser"),
            untranslatedNames(english.getValue("help_add_station").notes),
        )
        assertEquals(
            listOf("Icecast"),
            untranslatedNames(english.getValue("help_more_stations").notes),
        )
        assertEquals(
            listOf("RadioHz"),
            untranslatedNames(english.getValue("settings_import_not_a_backup").notes),
        )
        assertEquals(
            listOf("Music/RadioHz"),
            untranslatedNames(english.getValue("help_recording").notes),
        )
        assertEquals(
            listOf("Radio Browser"),
            untranslatedNames(english.getValue("sources_radio_browser").notes),
        )
        // A tab's name is translated; its note says nothing of names kept.
        assertEquals(emptyList<String>(), untranslatedNames(english.getValue("help_history").notes))
        // An example value of a placeholder is not in the text, so no translation needs it.
        val library = english.getValue("licences_library")
        assertEquals(listOf("androidx.activity:activity:1.13.0"), untranslatedNames(library.notes))
        assertEquals(emptyList<String>(), requiredNames(library))
    }

    @Test
    fun foldersAreReadAsAapt2ReadsThem() {
        val expected =
            mapOf(
                "values" to null,
                "values-night" to null,
                "values-v31" to null,
                "values-ldrtl" to null,
                "values-sw600dp" to null,
                "values-car" to null,
                "values-pt" to FolderLocale("pt"),
                "values-pt-rBR" to FolderLocale("pt", region = "BR"),
                "values-zh-rTW" to FolderLocale("zh", region = "TW"),
                "values-b+es+419" to FolderLocale("es", region = "419"),
                "values-b+sr+Latn" to FolderLocale("sr", script = "Latn"),
                "values-b+sr+Latn+RS" to FolderLocale("sr", script = "Latn", region = "RS"),
                "values-mcc310-mnc004-fr" to FolderLocale("fr", more = false),
                "values-mcc310-night" to null,
                "values-fr-night" to FolderLocale("fr", more = true),
                "values-fr-rCA-v31" to FolderLocale("fr", region = "CA", more = true),
                "values-en-rXA" to FolderLocale("en", region = "XA"),
            )
        expected.forEach { (folder, locale) -> assertEquals(folder, locale, localeOf(folder)) }
    }

    @Test
    fun aMissingStringIsFoundUnlessTheFolderFallsBack() {
        val partial = strings("""<string name="about">À propos de RadioHz</string>""")
        val faults =
            describe(
                missing(
                    fixture(
                        "values-pt" to
                            TRANSLATED.replace(Regex("""<string name="station">.*"""), ""),
                        "values-pt-rBR" to partial,
                        "values-fr" to TRANSLATED,
                        "values-fr-rCA" to partial,
                        "values-fr-night" to partial,
                        "values-en-rUS" to partial,
                        "values-b+es+419" to partial,
                        "values-zh-rCN" to TRANSLATED,
                        "values-zh-rTW" to partial,
                        "values-sr" to TRANSLATED,
                        "values-b+sr+Latn" to partial,
                        "values-en-rXA" to partial,
                    ),
                ),
            )
        val noBase = "which has no translation of its language and script to fall back to"
        assertEquals(
            listOf(
                "values/strings.xml: station: missing from values-pt",
                "values/strings.xml: station: missing from values-b+es+419, $noBase",
                "values/strings.xml: volume: missing from values-b+es+419, $noBase",
                "values/strings.xml: songs: missing from values-b+es+419, $noBase",
                "values/strings.xml: station: missing from values-zh-rTW, $noBase",
                "values/strings.xml: volume: missing from values-zh-rTW, $noBase",
                "values/strings.xml: songs: missing from values-zh-rTW, $noBase",
                "values/strings.xml: station: missing from values-b+sr+Latn, $noBase",
                "values/strings.xml: volume: missing from values-b+sr+Latn, $noBase",
                "values/strings.xml: songs: missing from values-b+sr+Latn, $noBase",
            ),
            faults,
        )
    }

    @Test
    fun aStringListedAsUntranslatedIsNotMissing() {
        val faults =
            describe(
                missing(
                    fixture(
                        "values-fr" to
                            TRANSLATED.replace(Regex("""<string name="(station|volume)">.*"""), ""),
                    ),
                    untranslatedOf("# Not yet translated.\nstation\n"),
                ),
            )
        assertEquals(listOf("values/strings.xml: volume: missing from values-fr"), faults)
    }

    @Test
    fun aListedStringThatNeedsNoTranslationIsFound() {
        val translations =
            fixture(
                "values-fr" to TRANSLATED.replace(Regex("""<string name="station">.*"""), ""),
                "values-de" to TRANSLATED,
                "values-fr-rCA" to TRANSLATED.replace(Regex("""<string name="volume">.*"""), ""),
            )
        val faults =
            untranslatedFaults(
                    translations,
                    listOf("volume", "station", "gone", "app_name", "gone"),
                )
                .map { it.text }
        assertEquals(
            listOf(
                "volume: every translation holds it",
                "gone: not a translatable string of the English",
                "app_name: not a translatable string of the English",
                "gone: listed twice",
                "the list is not in alphabetical order",
            ),
            faults,
        )
    }

    @Test
    fun anExtraStringIsFound() {
        val faults =
            describe(
                extras(
                    fixture(
                        "values-fr" to
                            TRANSLATED.replace(
                                "</resources>",
                                """
                                <string name="unknown">Inconnu</string>
                                <string name="app_name">RadioHz</string>
                                <plurals name="about">
                                    <item quantity="other">À propos</item>
                                </plurals>
                                <string-array name="station"><item>Une</item></string-array>
                                </resources>
                                """,
                            ),
                    ),
                ),
            )
        assertEquals(
            listOf(
                "values-fr/strings.xml: unknown: not in the English",
                "values-fr/strings.xml: app_name: the English marks it translatable=\"false\"",
                "values-fr/strings.xml: about: a plural where the English has a string",
                "values-fr/strings.xml: station: a string array where the English has a string",
            ),
            faults,
        )
        assertEquals(emptyList<String>(), describe(extras(fixture("values-fr" to TRANSLATED))))
    }

    @Test
    fun aChangedPlaceholderIsFound() {
        val faults =
            describe(
                placeholderFaults(
                    fixture(
                        "values-fr" to
                            TRANSLATED.replace("%1\$s de %2\$s", "%1\$d de %2\$s")
                                .replace("Volume %1\$d %%", "Volume %1\$d %"),
                        "values-de" to TRANSLATED.replace("%1\$s de %2\$s", "%s aus %2\$s"),
                        "values-it" to TRANSLATED.replace("%1\$s de %2\$s", "%1\$s"),
                        "values-ar" to
                            ARABIC.replace(
                                """<item quantity="few">%1${'$'}s""",
                                """<item quantity="few">%1${'$'}s %2${'$'}s""",
                            ),
                        "values-pl" to POLISH.replace("""other">%1${'$'}s""", """other">"""),
                    ),
                ),
            )
        assertEquals(
            listOf(
                "values-fr/strings.xml: station: has %1\$d, %2\$s where the English has " +
                    "%1\$s, %2\$s",
                "values-fr/strings.xml: volume: has %, %1\$d where the English has %1\$d",
                "values-de/strings.xml: station: has %2\$s, %s where the English has %1\$s, %2\$s",
                "values-it/strings.xml: station: has %1\$s where the English has %1\$s, %2\$s",
                "values-ar/strings.xml: songs: item few has %2\$s, which the English other item " +
                    "does not have",
                "values-pl/strings.xml: songs: item other has none where the English has %1\$s",
            ),
            faults,
        )
        // Arabic's one and two name the number in words, without the placeholder.
        val accepted =
            fixture(
                "values-fr" to TRANSLATED,
                "values-ar" to ARABIC,
                "values-pl" to POLISH,
                "values-ja" to JAPANESE,
            )
        assertEquals(emptyList<String>(), describe(placeholderFaults(accepted)))
    }

    @Test
    fun aMissingPluralQuantityIsFound() {
        val faults =
            describe(
                quantityFaults(
                    fixture(
                        "values-ar" to ARABIC.replace(Regex("""<item quantity="few">.*"""), ""),
                        "values-fr" to
                            TRANSLATED.replace(Regex("""<item quantity="many">.*"""), ""),
                        "values-pl" to POLISH,
                        "values-ja" to JAPANESE,
                        "values-pt-rBR" to TRANSLATED,
                    ),
                ),
            )
        assertEquals(
            listOf(
                "values-ar/strings.xml: songs: lacks few, which ar uses (it has zero, one, two, " +
                    "many, other)",
                "values-fr/strings.xml: songs: lacks many, which fr uses (it has one, other)",
            ),
            faults,
        )
    }

    @Test
    fun aNameTranslatedIsFound() {
        val faults =
            describe(
                nameFaults(
                    fixture(
                        "values-fr" to TRANSLATED,
                        "values-ru" to
                            TRANSLATED.replace("À propos de RadioHz", "О программе РадиоГц"),
                    ),
                ),
            )
        assertEquals(
            listOf(
                "values-ru/strings.xml: about: lacks \"RadioHz\", which the English notes say is " +
                    "not translated",
            ),
            faults,
        )
    }

    @Test
    fun aNoteWithoutItsNameQuotedIsFound() {
        val english =
            Translations.of(
                    mapOf(
                        "values/strings.xml" to
                            strings(
                                """
                                <!-- RadioHz is the app's name and is not translated. -->
                                <string name="about">About RadioHz</string>
                                <!-- MP3 and AAC are names of formats and are not translated. -->
                                <string name="formats">MP3 or AAC</string>
                                <!-- "Tracks" is the name of a tab. -->
                                <string name="tracks">Tracks</string>
                                """,
                            ),
                    ),
                )
                .english
        assertEquals(
            listOf(
                "values/strings.xml: about: no name found in the note \"RadioHz is the app's " +
                    "name and is not translated.\"",
            ),
            describe(notesNotUnderstood(english)),
        )
        assertEquals(listOf("MP3", "AAC"), untranslatedNames(english.named("formats")!!.notes))
    }

    @Test
    fun aUsEnglishStringWithoutItsUkCopyIsFound() {
        val us = strings("""<string name="about">About RadioHz, US</string>""")
        val uk = strings("""<string name="about">About RadioHz</string>""")
        val faults =
            describe(
                ukEnglishFaults(
                    fixture(
                        "values-en-rUS" to us,
                        "values-en-rGB" to
                            uk.replace(
                                "</resources>",
                                "<string name=\"volume\">x</string>\n</resources>",
                            ),
                        "values-en-rCA" to uk.replace("About RadioHz", "About the app"),
                    ),
                ),
            )
        assertEquals(
            listOf(
                "values-en-rGB/strings.xml: volume: values-en-rUS does not have it",
                "values-en-rCA/strings.xml: about: differs from values/",
            ),
            faults,
        )
        assertEquals(
            listOf("values-en-rUS/strings.xml: about: missing from values-en-rCA"),
            describe(ukEnglishFaults(fixture("values-en-rUS" to us, "values-en-rGB" to uk))),
        )
        val whole = fixture("values-en-rUS" to us, "values-en-rGB" to uk, "values-en-rCA" to uk)
        assertEquals(emptyList<String>(), describe(ukEnglishFaults(whole)))
        assertEquals(
            emptyList<String>(),
            describe(ukEnglishFaults(fixture("values-fr" to TRANSLATED))),
        )
    }

    /**
     * The folders serve the phone's languages as Android picks a resource, here in Robolectric's
     * port of the framework's ResTable_config, the same as Android 10 and 16 do on a device: a
     * region falls back to its language's base, Latin American Spanish serves Mexico, Argentina and
     * the United States, Traditional Chinese serves Hong Kong and does not fall back to Simplified,
     * and Hebrew and Indonesian are served by the old codes Android looks them up by (ResourcesImpl
     * gives AssetManager "iw" for "he" and "in" for "id"). Serbian goes by script, Montenegro's
     * being in Latin letters, and neither serves the other; nor does Bokmål serve Nynorsk. With US
     * English alone, English of the United Kingdom, Australia and Canada is served by it, not
     * values/. One difference: the port's tables, like Android 10's, count Canadian English as
     * International English, so values-en-rGB would serve it, while Android 16 counts it as near US
     * English and serves it values-en-rUS, which is why Canada has a folder of its own
     * ([UK_COPIES]).
     */
    @Test
    fun theFoldersServeThePhonesLanguages() {
        val folders =
            listOf(
                "values",
                "values-en-rUS",
                "values-pt",
                "values-pt-rBR",
                "values-es",
                "values-b+es+419",
                "values-fr",
                "values-fr-rCA",
                "values-zh-rCN",
                "values-zh-rTW",
                "values-iw",
                "values-in",
                "values-sr",
                "values-b+sr+Latn",
                "values-nb",
                "values-fil",
            )
        val usEnglishAlone =
            listOf("en-US", "en-GB", "en-AU", "en-CA").associateWith {
                "values-en-rUS"
            }
        val withUkCopies = folders + UK_COPIES
        val served =
            mapOf(
                "en-US" to "values-en-rUS",
                "en-GB" to "values-en-rGB",
                "en-AU" to "values-en-rGB",
                "en-IN" to "values-en-rGB",
                "en-CA" to "values-en-rCA",
                "pt-BR" to "values-pt-rBR",
                "pt-PT" to "values-pt",
                "pt-AO" to "values-pt",
                "es-MX" to "values-b+es+419",
                "es-AR" to "values-b+es+419",
                "es-US" to "values-b+es+419",
                "es-ES" to "values-es",
                "fr-CA" to "values-fr-rCA",
                "fr-BE" to "values-fr",
                "zh-CN" to "values-zh-rCN",
                "zh-Hans-SG" to "values-zh-rCN",
                "zh-TW" to "values-zh-rTW",
                "zh-HK" to "values-zh-rTW",
                "he-IL" to "values-iw",
                "id-ID" to "values-in",
                "sr-RS" to "values-sr",
                "sr-Cyrl-ME" to "values-sr",
                "sr-Latn-RS" to "values-b+sr+Latn",
                "sr-ME" to "values-b+sr+Latn",
                "nb-NO" to "values-nb",
                "nn-NO" to "values",
                "fil-PH" to "values-fil",
            )
        usEnglishAlone.forEach { (phone, folder) ->
            assertEquals(phone, folder, servingFolder(phone, folders))
        }
        served.forEach { (phone, folder) ->
            assertEquals(phone, folder, servingFolder(phone, withUkCopies))
        }
        // A Traditional Chinese string missing from values-zh-rTW is not taken from Simplified.
        assertEquals("values", servingFolder("zh-TW", folders - "values-zh-rTW"))
        // Nor is a Serbian string missing from one script's folder taken from the other's.
        assertEquals("values", servingFolder("sr-ME", folders - "values-b+sr+Latn"))
        assertEquals("values", servingFolder("sr-RS", folders - "values-sr"))
        // Hebrew and Indonesian under their new codes serve nothing.
        assertEquals("values", servingFolder("he-IL", listOf("values", "values-he")))
        assertEquals("values", servingFolder("id-ID", listOf("values", "values-id")))
    }

    @Test
    fun aFaultNamesTheLineOfItsResource() {
        val faults = extras(fixture("values-fr" to TRANSLATED.replace("\"about\"", "\"abut\"")))
        assertEquals(
            listOf("app/src/main/res/values-fr/strings.xml:3"),
            faults.map { "${it.path}:${it.line}" },
        )
    }

    companion object {
        /** The resource folders, relative to the repository's root. */
        const val RES = "app/src/main/res/"

        /** A file of a values folder, relative to [RES]. */
        private val VALUES_FILE = Regex("""values[^/]*/[^/]+\.xml""")

        /** The real tree, read once for every test. */
        private val tree by lazy {
            Translations.of(
                SourceTree.files
                    .filter { it.startsWith(RES) && VALUES_FILE.matches(it.removePrefix(RES)) }
                    .associate { it.removePrefix(RES) to SourceTree.read(it) },
            )
        }

        /**
         * The regions of Android's pseudo-locales, en-XA, ar-XB and en-XC, which are not
         * translations.
         */
        private val PSEUDO_REGIONS = setOf("XA", "XB", "XC")

        /** The kinds of resource a translation holds, by their element's name. */
        private val KINDS =
            mapOf("string" to "string", "plurals" to "plural", "string-array" to "string array")

        /** The plural quantities, in the order CLDR gives them. */
        private val QUANTITIES = listOf("zero", "one", "two", "few", "many", "other")

        /**
         * A resource folder's locale, as aapt2 reads it from the qualifiers: a language, and a
         * script and region if they are given. [more] says that other qualifiers follow
         * (values-fr-night), which makes the folder no longer the language's base.
         */
        data class FolderLocale(
            val language: String,
            val script: String? = null,
            val region: String? = null,
            val more: Boolean = false,
        ) {
            /**
             * A language and nothing else: the folder Android falls back to within the language.
             */
            val isBase: Boolean
                get() = script == null && region == null && !more
        }

        private val MCC = Regex("""mcc\d+""")
        private val MNC = Regex("""mnc\d+""")
        private val LANGUAGE = Regex("""[a-zA-Z]{2,3}""")
        private val REGION = Regex("""r[a-zA-Z]{2}""")
        private val SCRIPT = Regex("""[a-zA-Z]{4}""")
        private val BCP47_REGION = Regex("""[a-zA-Z]{2}|\d{3}""")

        /**
         * The locale of the resource folder [folder] ("values-pt-rBR", "values-b+sr+Latn"), or null
         * if its qualifiers give no language ("values", "values-night"). Read as aapt2 reads it:
         * the network codes mcc and mnc first, then a language of two or three letters (not the UI
         * mode "car") and an optional rXX region, or the BCP 47 form b+language+Script+REGION.
         */
        fun localeOf(folder: String): FolderLocale? {
            val parts = folder.split('-')
            var i = 1
            if (parts.getOrNull(i)?.matches(MCC) == true) i++
            if (parts.getOrNull(i)?.matches(MNC) == true) i++
            val part = parts.getOrNull(i) ?: return null
            if (part.startsWith("b+")) {
                val tags = part.removePrefix("b+").split('+')
                val language = tags.first().takeIf { it.matches(LANGUAGE) } ?: return null
                val rest = tags.drop(1)
                return FolderLocale(
                    language = language.lowercase(),
                    script =
                        rest
                            .firstOrNull { it.matches(SCRIPT) }
                            ?.lowercase()
                            ?.replaceFirstChar { it.uppercase() },
                    region = rest.firstOrNull { it.matches(BCP47_REGION) }?.uppercase(),
                    more = i + 1 < parts.size,
                )
            }
            if (!part.matches(LANGUAGE) || part.equals("car", ignoreCase = true)) return null
            val region = parts.getOrNull(i + 1)?.takeIf { it.matches(REGION) }?.substring(1)
            val next = i + if (region == null) 1 else 2
            return FolderLocale(
                part.lowercase(),
                region = region?.uppercase(),
                more = next < parts.size,
            )
        }

        /**
         * A string, plural or string array of a values folder. [text] is a string's text; [items]
         * are a plural's by quantity, or an array's by index. [notes] are the comments since the
         * element before it, and for a plural those inside it too.
         */
        data class Resource(
            val element: String,
            val name: String,
            val path: String,
            val line: Int,
            val translatable: Boolean,
            val text: String,
            val items: Map<String, String>,
            val notes: String,
        ) {
            val kind: String
                get() = KINDS.getValue(element)
        }

        /** A values folder: its name, its locale if it has a language, and its resources. */
        data class ValuesFolder(
            val name: String,
            val locale: FolderLocale?,
            val resources: List<Resource>,
        ) {
            /** The resource of the same kind and name as [other], if the folder has one. */
            fun counterpart(other: Resource): Resource? = resources.firstOrNull {
                it.element == other.element && it.name == other.name
            }

            /** The resource named [name], of whatever kind. */
            fun named(name: String): Resource? = resources.firstOrNull { it.name == name }
        }

        /** The English, values/, and every translation beside it. */
        data class Translations(val english: ValuesFolder, val translations: List<ValuesFolder>) {
            companion object {
                /**
                 * Reads [files], the text of each file by its path relative to [RES]
                 * ("values-fr/strings.xml"), the real tree and the fixtures alike.
                 */
                fun of(files: Map<String, String>): Translations {
                    val folders =
                        files.entries
                            .groupBy { it.key.substringBefore('/') }
                            .map { (folder, entries) ->
                                ValuesFolder(
                                    name = folder,
                                    locale = localeOf(folder),
                                    resources =
                                        entries.flatMap { resources("$RES${it.key}", it.value) },
                                )
                            }
                    return Translations(
                        english =
                            folders.firstOrNull { it.name == "values" }
                                ?: ValuesFolder("values", null, emptyList()),
                        translations =
                            folders.filter {
                                it.locale != null && it.locale.region !in PSEUDO_REGIONS
                            },
                    )
                }
            }
        }

        /** The strings, plurals and string arrays in [text], the values file at [path]. */
        fun resources(path: String, text: String): List<Resource> {
            val root =
                DocumentBuilderFactory.newInstance()
                    .newDocumentBuilder()
                    .parse(InputSource(StringReader(text)))
                    .documentElement
            val notes = mutableListOf<String>()
            val found = mutableListOf<Resource>()
            for (index in 0 until root.childNodes.length) {
                when (val node = root.childNodes.item(index)) {
                    is Comment -> notes += node.data
                    is Element -> {
                        if (node.tagName in KINDS) {
                            val items = node.childElements("item")
                            node.childNodes.forEachComment { notes += it }
                            found +=
                                Resource(
                                    element = node.tagName,
                                    name = node.getAttribute("name"),
                                    path = path,
                                    line = lineOf(text, node.tagName, node.getAttribute("name")),
                                    translatable = node.getAttribute("translatable") != "false",
                                    text = if (node.tagName == "string") node.textContent else "",
                                    items =
                                        items
                                            .mapIndexed { i, item ->
                                                (item.getAttribute("quantity").ifEmpty { "$i" }) to
                                                    item.textContent
                                            }
                                            .toMap(),
                                    notes = notes.joinToString("\n"),
                                )
                        }
                        notes.clear()
                    }
                }
            }
            return found
        }

        private fun Element.childElements(tag: String): List<Element> =
            (0 until childNodes.length)
                .map { childNodes.item(it) }
                .filterIsInstance<Element>()
                .filter {
                    it.tagName == tag
                }

        private fun org.w3c.dom.NodeList.forEachComment(action: (String) -> Unit) {
            for (i in 0 until length) (item(i) as? Comment)?.let { action(it.data) }
        }

        /** The line in [text] where the [element] named [name] starts, or 1 if it is not found. */
        private fun lineOf(text: String, element: String, name: String): Int {
            val start =
                Regex("""<${Regex.escape(element)}\b[^>]*\bname\s*=\s*"${Regex.escape(name)}"""")
                    .find(text)
                    ?.range
                    ?.first ?: return 1
            return text.substring(0, start).count { it == '\n' } + 1
        }

        private fun uLocaleOf(locale: FolderLocale): ULocale =
            ULocale.Builder()
                .setLanguage(locale.language)
                .apply {
                    locale.script?.let { setScript(it) }
                    locale.region?.let { setRegion(it) }
                }
                .build()

        /** The script of [locale]: given, or the likely one for its language and region. */
        private fun likelyScript(locale: FolderLocale): String =
            locale.script ?: ULocale.addLikelySubtags(uLocaleOf(locale)).script

        /**
         * Whether Android finds what [folder] lacks in a folder of the same language and script:
         * values/ for English (en-GB, res/resources.properties), else values-<language> if it
         * exists with the same likely script. So values-pt-rBR falls back to values-pt, while
         * values-zh-rTW (Traditional) does not fall back to values-zh-rCN (Simplified), nor
         * values-b+sr+Latn to a Cyrillic values-sr.
         */
        private fun fallsBack(folder: ValuesFolder, translations: Translations): Boolean {
            val locale = checkNotNull(folder.locale)
            if (locale.language == "en") return true
            if (locale.isBase) return false
            val base =
                translations.translations.firstOrNull {
                    it.locale!!.isBase && it.locale.language == locale.language
                } ?: return false
            return likelyScript(base.locale!!) == likelyScript(locale)
        }

        /**
         * Check a: each translatable English resource missing from a folder that does not fall
         * back.
         */
        fun missing(
            translations: Translations,
            untranslated: List<String> = emptyList(),
        ): List<Violation> =
            translations.translations.flatMap { folder ->
                if (fallsBack(folder, translations)) return@flatMap emptyList()
                val why =
                    if (folder.locale!!.isBase) ""
                    else ", which has no translation of its language and script to fall back to"
                translations.english.resources
                    .filter {
                        it.translatable &&
                            it.name !in untranslated &&
                            folder.counterpart(it) == null
                    }
                    .map {
                        Violation(it.path, it.line, "${it.name}: missing from ${folder.name}$why")
                    }
            }

        /**
         * The English strings and plurals not yet translated, relative to the repository's root:
         * one name a line, in alphabetical order, a line that starts with "#" being a comment. It
         * lets the English gain strings ahead of a translation pass, which empties it; it only
         * shrinks, and is empty for a release (docs/text.md).
         */
        const val UNTRANSLATED = "app/src/test/resources/translation/untranslated.txt"

        /** The names in [text], a list in the form of [UNTRANSLATED]. */
        fun untranslatedOf(text: String): List<String> =
            text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }

        /**
         * Each fault of [untranslated], the names of [UNTRANSLATED]: a name that is not a
         * translatable resource of the English, one that every folder which must hold the English
         * (see [missing]) holds, one listed twice, and a list out of alphabetical order.
         */
        fun untranslatedFaults(
            translations: Translations,
            untranslated: List<String>,
        ): List<Violation> {
            val mustHold = translations.translations.filterNot { fallsBack(it, translations) }
            val faults =
                untranslated.distinct().mapNotNull { name ->
                    val english = translations.english.named(name)
                    when {
                        english == null || !english.translatable ->
                            "$name: not a translatable string of the English"
                        mustHold.all { it.counterpart(english) != null } ->
                            "$name: every translation holds it"
                        else -> null
                    }
                } +
                    untranslated
                        .groupingBy { it }
                        .eachCount()
                        .filterValues { it > 1 }
                        .keys
                        .map { "$it: listed twice" } +
                    listOfNotNull(
                        "the list is not in alphabetical order"
                            .takeIf {
                                untranslated != untranslated.sorted()
                            },
                    )
            return faults.map { Violation(UNTRANSLATED, 1, it) }
        }

        /**
         * Check b: each resource of a translation that the English lacks, has as another kind, or
         * marks translatable="false".
         */
        fun extras(translations: Translations): List<Violation> =
            translations.translations.flatMap { folder ->
                folder.resources.mapNotNull { resource ->
                    val english =
                        translations.english.counterpart(resource)
                            ?: translations.english.named(resource.name)
                    val fault =
                        when {
                            english == null -> "not in the English"
                            english.element != resource.element ->
                                "a ${resource.kind} where the English has a ${english.kind}"
                            !english.translatable -> "the English marks it translatable=\"false\""
                            else -> null
                        }
                    fault?.let { Violation(resource.path, resource.line, "${resource.name}: $it") }
                }
            }

        /**
         * A format specifier: an optional index, flags, width and precision, and its conversion.
         */
        private val SPECIFIER = Regex("""%(?:(\d+)\$)?[-#+ 0,(<]*\d*(?:\.\d+)?([a-zA-Z%]?)""")

        /**
         * The placeholders of [text], each as its index and conversion ("%1$s"), or its conversion
         * alone if it has no index ("%s"), sorted. A "%%" or "%n" is text, not a placeholder; a
         * lone "%" is kept, as Android's formatter fails on it.
         */
        fun placeholders(text: String): List<String> =
            SPECIFIER.findAll(text)
                .filter { it.groupValues[2] != "%" && it.groupValues[2] != "n" }
                .map { match ->
                    val index = match.groupValues[1]
                    val conversion = match.groupValues[2]
                    if (index.isEmpty()) "%$conversion" else "%$index\$$conversion"
                }
                .distinct()
                .sorted()
                .toList()

        private fun List<String>.listed() = if (isEmpty()) "none" else joinToString(", ")

        /**
         * Check c: each translated string whose placeholders are not the English's, and each plural
         * whose "other" item's are not the English "other" item's, or whose other items have one
         * the English "other" item has not.
         */
        fun placeholderFaults(translations: Translations): List<Violation> =
            translations.translations.flatMap { folder ->
                folder.resources.flatMap { resource ->
                    val english =
                        translations.english.counterpart(resource) ?: return@flatMap emptyList()
                    fun fault(text: String) =
                        Violation(resource.path, resource.line, "${resource.name}: $text")
                    when (resource.element) {
                        "string" -> {
                            val expected = placeholders(english.text)
                            val found = placeholders(resource.text)
                            if (found == expected) emptyList()
                            else
                                listOf(
                                    fault(
                                        "has ${found.listed()} where the English has " +
                                            expected.listed(),
                                    ),
                                )
                        }
                        "plurals" -> {
                            val expected = placeholders(english.items["other"] ?: "")
                            resource.items.mapNotNull { (quantity, text) ->
                                val found = placeholders(text)
                                when {
                                    quantity == "other" && found != expected ->
                                        fault(
                                            "item other has ${found.listed()} where the English " +
                                                "has ${expected.listed()}",
                                        )
                                    quantity != "other" && !expected.containsAll(found) ->
                                        fault(
                                            "item $quantity has " +
                                                "${(found - expected.toSet()).listed()}, which " +
                                                "the English other item does not have",
                                        )
                                    else -> null
                                }
                            }
                        }
                        else -> emptyList()
                    }
                }
            }

        /**
         * Check d: each plural of a translation that lacks a quantity of the plural rules of its
         * folder's locale, which are what Resources.getQuantityString chooses among.
         */
        fun quantityFaults(translations: Translations): List<Violation> =
            translations.translations.flatMap { folder ->
                val locale = uLocaleOf(folder.locale!!)
                val needed = PluralRules.forLocale(locale).keywords
                folder.resources
                    .filter { it.element == "plurals" }
                    .mapNotNull { plural ->
                        val lacking = QUANTITIES.filter { it in needed && it !in plural.items }
                        if (lacking.isEmpty()) null
                        else {
                            val has = QUANTITIES.filter { it in plural.items }
                            Violation(
                                plural.path,
                                plural.line,
                                "${plural.name}: lacks ${lacking.listed()}, which " +
                                    "${locale.toLanguageTag()} uses (it has ${has.listed()})",
                            )
                        }
                    }
            }

        /** A sentence of a note that says something is not translated. */
        private val NOT_TRANSLATED = Regex("""(?i)\bnot translated\b|\bdo not translate\b""")
        private val QUOTED = Regex(""""([^"]+)"""")
        private val LISTED = Regex("""^(.+?)\s+(?:are names|is a name)\b""")
        private val LIST_SEPARATOR = Regex(""",\s*(?:and\s+|or\s+)?|\s+and\s+|\s+or\s+""")

        /** The sentences of [notes] that say something is not translated. */
        private fun untranslatedSentences(notes: String): List<String> =
            notes.replace(Regex("""\s+"""), " ").trim().split(Regex("""(?<=[.!?])\s+""")).filter {
                NOT_TRANSLATED.containsMatchIn(it)
            }

        /** The names in [sentence]: those it quotes, or else those it lists before "are names". */
        private fun namesIn(sentence: String): List<String> {
            val quoted = QUOTED.findAll(sentence).map { it.groupValues[1] }.toList()
            if (quoted.isNotEmpty()) return quoted
            val listed = LISTED.find(sentence)?.groupValues?.get(1) ?: return emptyList()
            return listed.split(LIST_SEPARATOR).map { it.trim() }.filter { it.isNotEmpty() }
        }

        /**
         * The names [notes] say are not translated, in two forms: quoted in a sentence that says so
         * ("RadioHz" is the app's name and is not translated), or listed before "are names" (MP3,
         * AAC and FLAC are names of audio formats and are not translated).
         */
        fun untranslatedNames(notes: String): List<String> =
            untranslatedSentences(notes).flatMap { namesIn(it) }.distinct()

        /**
         * The names a translation of [english] must keep: those its notes say are not translated
         * that its text has. A note may quote an example of a placeholder's value, which is not.
         */
        fun requiredNames(english: Resource): List<String> {
            val text =
                if (english.element == "string") english.text else english.items["other"] ?: ""
            return untranslatedNames(english.notes).filter { it in text }
        }

        /** Check e: each translated text that lacks a name the English notes keep. */
        fun nameFaults(translations: Translations): List<Violation> =
            translations.translations.flatMap { folder ->
                folder.resources.flatMap { resource ->
                    val english =
                        translations.english.counterpart(resource) ?: return@flatMap emptyList()
                    val names = requiredNames(english)
                    val texts =
                        if (resource.element == "string") mapOf("" to resource.text)
                        else resource.items.mapKeys { "item ${it.key} " }
                    texts.flatMap { (item, text) ->
                        names
                            .filter { it !in text }
                            .map {
                                Violation(
                                    resource.path,
                                    resource.line,
                                    "${resource.name}: ${item}lacks \"$it\", which the " +
                                        "English notes say is not translated",
                                )
                            }
                    }
                }
            }

        /** The US English folder, which holds only the strings in which US English differs. */
        private const val US_ENGLISH = "values-en-rUS"

        /**
         * The folders that hold the UK English of each string [US_ENGLISH] has. Android prefers any
         * folder of a language to values/, which has none, except for English of the United States
         * and of the regions it counts as near it (ResTable_config::isLocaleBetterThan,
         * localeDataIsCloseToUsEnglish), so with US English alone the phone in English of the
         * United Kingdom, Australia or India shows it. values-en-rGB serves English of every region
         * whose English descends from International English (en-001), and Android 16 counts Canada
         * as near the United States, so it has a folder of its own.
         */
        val UK_COPIES = listOf("values-en-rGB", "values-en-rCA")

        /**
         * Check f: each string of [US_ENGLISH] that a folder of [UK_COPIES] lacks, and each string
         * of those folders that [US_ENGLISH] lacks or whose text is not values/'s.
         */
        fun ukEnglishFaults(translations: Translations): List<Violation> {
            val folders = translations.translations.associateBy { it.name }
            val us = folders[US_ENGLISH]?.resources.orEmpty()
            return UK_COPIES.flatMap { name ->
                val copy = folders[name]
                val missing =
                    us.filter { copy?.counterpart(it) == null }
                        .map { Violation(it.path, it.line, "${it.name}: missing from $name") }
                val wrong =
                    copy?.resources.orEmpty().mapNotNull { resource ->
                        val english = translations.english.counterpart(resource)
                        val fault =
                            when {
                                us.none {
                                    it.element == resource.element && it.name == resource.name
                                } -> "$US_ENGLISH does not have it"
                                english == null -> null
                                english.text != resource.text || english.items != resource.items ->
                                    "differs from values/"
                                else -> null
                            }
                        fault?.let {
                            Violation(resource.path, resource.line, "${resource.name}: $it")
                        }
                    }
                missing + wrong
            }
        }

        /**
         * Each sentence of a note on a translatable resource of [english] that says something is
         * not translated but names nothing the name check can read.
         */
        fun notesNotUnderstood(english: ValuesFolder): List<Violation> =
            english.resources
                .filter { it.translatable }
                .flatMap { resource ->
                    untranslatedSentences(resource.notes)
                        .filter { namesIn(it).isEmpty() }
                        .map {
                            Violation(
                                resource.path,
                                resource.line,
                                "${resource.name}: no name found in the note \"$it\"",
                            )
                        }
                }

        /** The old codes Android's Locale and resources keep for three languages. */
        private val OLD_CODES = mapOf("he" to "iw", "id" to "in", "yi" to "ji")

        /**
         * The one of [folders] Android takes a string from, with the phone in [phone], if each has
         * it: the best that matches, as AssetManager picks, with the language code Android looks it
         * up by (ResourcesImpl.adjustLanguageTag: "he" as "iw", "id" as "in").
         */
        private fun servingFolder(phone: String, folders: List<String>): String {
            val language = phone.substringBefore('-')
            val requested = ResTable_config()
            requested.setBcp47Locale(
                (OLD_CODES[language] ?: language) + phone.removePrefix(language),
            )
            var best: Pair<String, ResTable_config>? = null
            for (folder in folders) {
                val config = ResTable_config()
                val qualifiers = folder.removePrefix("values").removePrefix("-")
                if (qualifiers.isNotEmpty())
                    check(ConfigDescription.parse(qualifiers, config)) { folder }
                if (!config.match(requested)) continue
                if (best == null || config.isBetterThan(best.second, requested))
                    best = folder to config
            }
            return checkNotNull(best).first
        }

        /** Each fault as its path relative to [RES] and its text, without the line. */
        private fun describe(faults: List<Violation>) = faults.map {
            "${it.path.removePrefix(RES)}: ${it.text.trim()}"
        }

        /** A strings file with [body] in it. */
        private fun strings(body: String) =
            "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources>\n$body\n</resources>\n"

        /** The English of the fixtures: a name kept, two placeholders, a literal "%%", a plural. */
        private val ENGLISH =
            strings(
                """
                <string name="app_name" translatable="false">RadioHz</string>
                <!-- At the top of About. "RadioHz" is the app's name and is not translated. -->
                <string name="about">About RadioHz</string>
                <!-- %1${'$'}s: the station's name. %2${'$'}s: its place. -->
                <string name="station">%1${'$'}s from %2${'$'}s</string>
                <!-- %1${'$'}d: the volume as a percentage, then a literal per cent sign. -->
                <string name="volume">Volume %1${'$'}d%%</string>
                <plurals name="songs">
                    <!-- %1${'$'}s: the number of songs. -->
                    <item quantity="one">%1${'$'}s song</item>
                    <item quantity="other">%1${'$'}s songs</item>
                </plurals>
                """
                    .trimIndent(),
            )

        /** A whole and correct translation, in French: one, many and other. */
        private val TRANSLATED =
            strings(
                """
                <string name="about">À propos de RadioHz</string>
                <string name="station">%1${'$'}s de %2${'$'}s</string>
                <string name="volume">Volume %1${'$'}d %%</string>
                <plurals name="songs">
                    <item quantity="one">%1${'$'}s chanson</item>
                    <item quantity="many">%1${'$'}s de chansons</item>
                    <item quantity="other">%1${'$'}s chansons</item>
                </plurals>
                """
                    .trimIndent(),
            )

        /** [TRANSLATED] with [plural] in place of its plural. */
        private fun withPlural(plural: String) =
            TRANSLATED.substringBefore("<plurals") +
                plural +
                TRANSLATED.substringAfter("</plurals>")

        /** Arabic's six quantities; one and two name the number in words. */
        private val ARABIC =
            withPlural(
                """
                <plurals name="songs">
                    <item quantity="zero">%1${'$'}s أغنية</item>
                    <item quantity="one">أغنية واحدة</item>
                    <item quantity="two">أغنيتان</item>
                    <item quantity="few">%1${'$'}s أغانٍ</item>
                    <item quantity="many">%1${'$'}s أغنية</item>
                    <item quantity="other">%1${'$'}s أغنية</item>
                </plurals>
                """
                    .trimIndent(),
            )

        /** Polish: one, few, many and other. */
        private val POLISH =
            withPlural(
                """
                <plurals name="songs">
                    <item quantity="one">%1${'$'}s piosenka</item>
                    <item quantity="few">%1${'$'}s piosenki</item>
                    <item quantity="many">%1${'$'}s piosenek</item>
                    <item quantity="other">%1${'$'}s piosenki</item>
                </plurals>
                """
                    .trimIndent(),
            )

        /** Japanese: other alone. */
        private val JAPANESE =
            withPlural(
                """<plurals name="songs"><item quantity="other">%1${'$'}s 曲</item></plurals>""",
            )

        /** The English beside each of [folders], a folder's name and its strings.xml. */
        private fun fixture(vararg folders: Pair<String, String>): Translations =
            Translations.of(
                mapOf("values/strings.xml" to ENGLISH) +
                    folders.associate { (folder, text) -> "$folder/strings.xml" to text },
            )
    }
}

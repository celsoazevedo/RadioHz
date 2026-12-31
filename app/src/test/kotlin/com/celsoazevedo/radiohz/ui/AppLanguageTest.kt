package com.celsoazevedo.radiohz.ui

import android.app.LocaleManager
import android.content.res.Configuration
import android.os.LocaleList
import android.util.LayoutDirection.LTR
import android.util.LayoutDirection.RTL
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import java.io.File
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Settings › Language (docs/settings.md, Language): the choice applies at once and is kept, through
 * Android's per-app language from Android 13 and by the app itself before; Automatic follows the
 * device; the list is the app's languages, the device's first, each named in itself. The app's
 * languages here are the debug build's, from its generated locale configuration: UK English and the
 * pseudo-locales en-XA and ar-XB, which stands for a right-to-left translation.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = AppStartTest.App::class, qualifiers = "en-rGB")
class AppLanguageTest {
    private val app = ApplicationProvider.getApplicationContext<AppStartTest.App>()

    @After
    fun stopTheGraph() {
        runBlocking { app.graph.stopBackgroundWork() }
        app.database.close()
    }

    @Test
    fun theAppsLanguagesAreThoseOfItsLocaleConfiguration() {
        assertEquals(
            locales(
                "en-GB",
                "ar",
                "es-419",
                "sr-Latn",
                "bg",
                "bn",
                "ca",
                "cs",
                "da",
                "de",
                "el",
                "en-CA",
                "en-US",
                "es",
                "fa",
                "fi",
                "fil",
                "fr",
                "fr-CA",
                "hi",
                "hr",
                "hu",
                "id",
                "it",
                "he",
                "ja",
                "ko",
                "nb",
                "nl",
                "pl",
                "pt",
                "pt-BR",
                "ro",
                "ru",
                "sk",
                "sr",
                "sv",
                "th",
                "tr",
                "uk",
                "ur",
                "vi",
                "zh-CN",
                "zh-TW",
                "en-XA",
                "ar-XB",
            ),
            translations(app.resources),
        )
    }

    /** Before Android 13 the app keeps the choice and applies it itself. */
    @Test
    @Config(sdk = [31])
    fun aLanguageChosenOnAndroid12AppliesAndIsKept() {
        assertTheChoiceAppliesAndIsKept()
        // Kept by the app, in its no-backup folder; Automatic forgets it.
        assertFalse(File(app.noBackupFilesDir, LANGUAGE_FILE).exists())
    }

    @Test
    @Config(sdk = [29])
    fun aLanguageChosenOnAndroid10AppliesAndIsKept() {
        assertTheChoiceAppliesAndIsKept()
    }

    /**
     * From Android 13 the file that kept the choice before it, left by a phone updated to 13 or
     * later, is never read, so the app's start deletes it (docs/data.md, what is stored).
     */
    @Test
    fun theFileThatKeptTheLanguageBeforeAndroid13IsDeletedFromIt() {
        val file = File(app.noBackupFilesDir, LANGUAGE_FILE)
        file.writeText("ar-XB")

        app.followChosenLanguage()

        assertFalse(file.exists())
    }

    /** Before Android 13 the start keeps the file, which holds the choice. */
    @Test
    @Config(sdk = [31])
    fun theFileThatKeepsTheLanguageStaysBeforeAndroid13() {
        val file = File(app.noBackupFilesDir, LANGUAGE_FILE)
        file.writeText("ar-XB")

        app.followChosenLanguage()

        assertTrue(file.exists())
        file.delete()
    }

    /**
     * From Android 13 the choice is Android's per-app language, which Android keeps, and applies by
     * creating the activity again in it, as the layout direction tests show for any list of
     * languages the activity is given.
     */
    @Test
    fun aLanguageChosenFromAndroid13IsAndroidsPerAppLanguage() {
        val manager = app.getSystemService(LocaleManager::class.java)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { chooseLanguage(it, locale("ar-XB")) }
            assertEquals(LocaleList(locale("ar-XB")), manager.applicationLocales)
            assertEquals(locale("ar-XB"), chosenLanguage(app, translations(app.resources)))
            // Android applies it; the app keeps nothing of its own, and adds nothing.
            assertNull(chosenLocales(app, app.resources))
            assertFalse(File(app.noBackupFilesDir, LANGUAGE_FILE).exists())

            scenario.onActivity { chooseLanguage(it, null) }
            assertTrue(manager.applicationLocales.isEmpty)
            assertNull(chosenLanguage(app, translations(app.resources)))
        }
    }

    /** Before Android 13 each of the two Serbian translations is chosen, shown and kept. */
    @Test
    @Config(sdk = [29, 31])
    fun eachSerbianChosenBeforeAndroid13AppliesAndIsKept() {
        SERBIAN.forEach { (tag, stations) ->
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { chooseLanguage(it, locale(tag)) }
                scenario.onActivity { assertEquals(stations, it.getString(R.string.tab_stations)) }
            }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { assertEquals(stations, it.getString(R.string.tab_stations)) }
            }
            assertEquals(stations, app.getString(R.string.tab_stations))
            assertEquals(locale(tag), chosenLanguage(app, translations(app.resources)))
        }
    }

    /** From Android 13 each is Android's per-app language, and read back as the one chosen. */
    @Test
    fun eachSerbianChosenFromAndroid13IsAndroidsPerAppLanguage() {
        val manager = app.getSystemService(LocaleManager::class.java)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            SERBIAN.keys.forEach { tag ->
                scenario.onActivity { chooseLanguage(it, locale(tag)) }
                assertEquals(LocaleList(locale(tag)), manager.applicationLocales)
                assertEquals(locale(tag), chosenLanguage(app, translations(app.resources)))
            }
        }
    }

    /**
     * A device in Serbian is shown the app in its script, Montenegro's own being Latin, and
     * Automatic names that translation. The text comes from the app's own resources.
     */
    @Test
    @Config(sdk = [29, 36])
    fun aDeviceInSerbianIsShownItsScript() {
        val translations = translations(app.resources)
        mapOf(
                "sr-RS" to "sr",
                "sr-Cyrl-ME" to "sr",
                "sr-Latn-RS" to "sr-Latn",
                "sr-ME" to "sr-Latn",
            )
            .forEach { (device, translation) ->
                val configuration = Configuration(app.resources.configuration)
                configuration.setLocale(locale(device))
                val resources = app.createConfigurationContext(configuration).resources
                assertEquals(
                    device,
                    SERBIAN[translation],
                    resources.getString(R.string.tab_stations),
                )
                assertEquals(
                    device,
                    locale(translation),
                    shownLanguage(locale(device), translations),
                )
            }
    }

    /**
     * A language Android's own per-app setting gives that the app lists only by another region is
     * the translation shown for it; one the app does not have is Automatic.
     */
    @Test
    fun aLanguageFromAndroidsOwnSettingIsTheTranslationThatServesIt() {
        val manager = app.getSystemService(LocaleManager::class.java)
        val translations = locales("en-GB", "fr", "ar-XB")

        manager.applicationLocales = LocaleList.forLanguageTags("en-AU")
        assertEquals(locale("en-GB"), chosenLanguage(app, translations))
        manager.applicationLocales = LocaleList.forLanguageTags("fr-CA")
        assertEquals(locale("fr"), chosenLanguage(app, translations))
        manager.applicationLocales = LocaleList.forLanguageTags("ja-JP")
        assertNull(chosenLanguage(app, translations))
        // Spanish of Spain is Spanish, not Latin American Spanish, which comes first in the list.
        manager.applicationLocales = LocaleList.forLanguageTags("es-ES")
        assertEquals(locale("es"), chosenLanguage(app, translations(app.resources)))
    }

    /**
     * Automatic is shown in, and named by, the translation Android takes the text from for the
     * device's language and region: a region's own where the app has one, Latin American Spanish
     * for Mexico, and the language with no region for Spain.
     */
    @Test
    fun automaticIsTheTranslationAndroidShowsForTheRegion() {
        val translations = translations(app.resources)
        mapOf(
                "en-US" to "en-US",
                "es-ES" to "es",
                "pt-BR" to "pt-BR",
                "es-MX" to "es-419",
                "fr-CA" to "fr-CA",
            )
            .forEach { (device, translation) ->
                assertEquals(
                    device,
                    locale(translation),
                    shownLanguage(locale(device), translations),
                )
            }
    }

    @Test
    fun theDevicesLanguageComesFirstThenTheOthersByName() {
        val translations = locales("en-GB", "ja", "fr", "de")

        assertEquals(
            locales("fr", "de", "en-GB", "ja"),
            languageChoices(translations, locale("fr-CA"), locale("en-GB")),
        )
        // The device in a language the app does not have: all by name.
        assertEquals(
            locales("de", "en-GB", "fr", "ja"),
            languageChoices(translations, locale("pt-BR"), locale("en-GB")),
        )
        // English of another region is served by UK English, which comes first.
        assertEquals(
            locales("en-GB", "de", "fr", "ja"),
            languageChoices(translations, locale("en-US"), locale("en-GB")),
        )
        // Of two Spanish translations, the one Android shows for the device's region comes first.
        val spanish = locales("en-GB", "es-419", "es")
        assertEquals(
            locales("es", "en-GB", "es-419"),
            languageChoices(spanish, locale("es-ES"), locale("en-GB")),
        )
        assertEquals(
            locales("es-419", "en-GB", "es"),
            languageChoices(spanish, locale("es-MX"), locale("en-GB")),
        )
    }

    @Test
    fun eachLanguageIsNamedInItselfWithItsRegionOnlyWhenNeeded() {
        val translations = locales("en-GB", "en-US", "pt", "pt-BR", "de", "fr", "ja")

        assertEquals("Deutsch", appLanguageName(locale("de"), translations))
        assertEquals("Français", appLanguageName(locale("fr"), translations))
        assertEquals("日本語", appLanguageName(locale("ja"), translations))
        assertEquals("English (United Kingdom)", appLanguageName(locale("en-GB"), translations))
        assertEquals("Português (Brasil)", appLanguageName(locale("pt-BR"), translations))
        assertEquals("Português", appLanguageName(locale("pt"), translations))
        // With English alone, no region.
        assertEquals("English", appLanguageName(locale("en-GB"), locales("en-GB", "fr")))
        // A pseudo-locale is named with its region, so it does not pass for its language.
        assertTrue(appLanguageName(locale("ar-XB"), translations).startsWith("العربية ("))
    }

    /**
     * Every language the app has, by the name its speakers use for it: Android's own name but for
     * Indonesian, which Android names by its country, and Chinese, which it names by region where
     * the translations are by script.
     */
    @Test
    fun everyLanguageOfTheAppTakesTheNameItsSpeakersUse() {
        val translations = translations(app.resources).filterNot { it.toLanguageTag() in PSEUDO }

        assertEquals(
            listOf(
                "English (United Kingdom)",
                "العربية",
                "Español (Latinoamérica)",
                "Srpski (latinica)",
                "Български",
                "বাংলা",
                "Català",
                "Čeština",
                "Dansk",
                "Deutsch",
                "Ελληνικά",
                "English (Canada)",
                "English (United States)",
                "Español",
                "فارسی",
                "Suomi",
                "Filipino",
                "Français",
                "Français (Canada)",
                "हिन्दी",
                "Hrvatski",
                "Magyar",
                "Bahasa Indonesia",
                "Italiano",
                "עברית",
                "日本語",
                "한국어",
                "Norsk bokmål",
                "Nederlands",
                "Polski",
                "Português",
                "Português (Brasil)",
                "Română",
                "Русский",
                "Slovenčina",
                "Српски",
                "Svenska",
                "ไทย",
                "Türkçe",
                "Українська",
                "اردو",
                "Tiếng Việt",
                "简体中文",
                "繁體中文",
            ),
            translations.map { appLanguageName(it, translations) },
        )
    }

    @Test
    fun theRowIsOfferedOnlyWithTwoLanguagesOrMore() {
        assertFalse(offersLanguages(locales("en-GB")))
        assertTrue(offersLanguages(locales("en-GB", "fr")))
    }

    /**
     * Chooses the right-to-left ar-XB in the running app: the activity is created again in it, laid
     * out right to left, and the application's resources, which the playback service's text comes
     * from, follow; an activity started afterwards takes it too, from what the app kept. Then
     * Automatic gives the device's English back, left to right.
     */
    private fun assertTheChoiceAppliesAndIsKept() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertShown(scenario, "en-GB", LTR)

            scenario.onActivity { chooseLanguage(it, locale("ar-XB")) }
            assertShown(scenario, "ar-XB", RTL)
            assertEquals(locale("ar-XB"), app.resources.configuration.locales[0])
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertShown(scenario, "ar-XB", RTL)

            scenario.onActivity { chooseLanguage(it, null) }
            assertShown(scenario, "en-GB", LTR)
            assertEquals(locale("en-GB"), app.resources.configuration.locales[0])
            assertNull(chosenLanguage(app, translations(app.resources)))
        }
    }

    private fun assertShown(scenario: ActivityScenario<MainActivity>, tag: String, direction: Int) {
        scenario.onActivity {
            assertEquals(locale(tag), it.resources.configuration.locales[0])
            assertEquals(tag == "en-GB", it.getString(R.string.tab_stations) == "Stations")
            assertEquals(direction, it.resources.configuration.layoutDirection)
            assertEquals(direction, it.window.decorView.layoutDirection)
        }
    }

    private companion object {
        /** The debug build's pseudo-locales. */
        val PSEUDO = setOf("en-XA", "ar-XB")

        /** The two Serbian translations, each with its name for the Stations tab. */
        val SERBIAN = mapOf("sr-Latn" to "Stanice", "sr" to "Станице")
    }

    private fun locale(tag: String) = Locale.forLanguageTag(tag)

    private fun locales(vararg tags: String) = tags.map(::locale)
}

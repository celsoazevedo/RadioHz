package com.celsoazevedo.radiohz.ui

import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import android.text.TextUtils
import android.util.LayoutDirection.LTR
import android.util.LayoutDirection.RTL
import android.view.View
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.ui.AppStartTest.Companion.FIRST_PAGE_GUARD
import com.celsoazevedo.radiohz.ui.navigation.Destination
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/**
 * The app is laid out in the direction of the language it is shown in, not the phone's
 * (docs/text.md, Translation): while it has no translation for the phone's language it shows
 * English, laid out left to right, and a translation into a right-to-left language lays it out
 * right to left. The debug build's pseudo-locale ar-XB, which Android takes as a translation, is
 * that case here. Each check reads the direction where the app's windows take it: the activity's
 * configuration, its window, and the Compose content, whose dialogs, menus and sheets take the
 * content's direction. The app runs with its real activity and graph, as [AppStartTest] starts it.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = AppStartTest.App::class)
class LayoutDirectionTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<AppStartTest.App>()

    @After
    fun stopTheGraph() {
        runBlocking { app.graph.stopBackgroundWork() }
        app.database.close()
    }

    @Test
    @Config(qualifiers = "en-rGB")
    fun englishIsLeftToRight() {
        assertShownIn(LTR, english = true)
    }

    @Test
    @Config(qualifiers = "ur-rPK")
    fun urduIsRightToLeft() {
        assertShownIn(RTL, english = false)
    }

    /** Dhivehi, which nothing in the app has text in. */
    @Test
    @Config(qualifiers = "dv-rMV")
    fun dhivehiWithoutATranslationIsEnglishLeftToRight() {
        assertShownIn(LTR, english = true)
    }

    @Test
    @Config(qualifiers = "ar-rXB")
    fun theRightToLeftPseudoLocaleIsRightToLeft() {
        assertShownIn(RTL, english = false)
    }

    @Test
    @Config(qualifiers = "en-rXA")
    fun theLongTextPseudoLocaleIsLeftToRight() {
        assertShownIn(LTR, english = false)
    }

    /**
     * With a list of languages, the phone's or the per-app setting's, Android shows the app's text
     * in the first of them its resources serve, the libraries' included, and puts that one first.
     * Nothing serves Central Kurdish, AndroidX serves Afrikaans, and the app has its text in
     * neither, so it shows English, left to right. AndroidX serves no right-to-left language that
     * the app has no translation into.
     */
    @Test
    fun aListWhoseLanguageServedIsALibrarysIsEnglishLeftToRight() {
        languages("ckb-IQ", "af-ZA")
        assertShownIn(LTR, english = true)
    }

    /**
     * The same on Android 10, whose ResourcesImpl tells whether the language it serves best is
     * already first by identity, not by equality.
     */
    @Test
    @Config(sdk = [29])
    fun aListWhoseLanguageServedIsALibrarysIsEnglishLeftToRightOnAndroid10() {
        languages("ckb-IQ", "af-ZA")
        assertShownIn(LTR, english = true)
    }

    /** Dhivehi, then Central Kurdish: nothing serves either, so Android leaves Dhivehi first. */
    @Test
    fun aListOfRightToLeftLanguagesNoneOfThemTheAppsIsEnglishLeftToRight() {
        languages("dv-MV", "ckb-IQ")
        assertShownIn(LTR, english = true)
    }

    /** A translation further down the list is the one shown, and lays the app out its way. */
    @Test
    fun aRightToLeftTranslationFurtherDownTheListIsRightToLeft() {
        languages("ckb-IQ", "ur-PK")
        assertShownIn(RTL, english = false)
    }

    /** English before a right-to-left translation is the language shown. */
    @Test
    fun englishFurtherDownTheListIsLeftToRight() {
        languages("ckb-IQ", "en-GB", "ur-PK")
        assertShownIn(LTR, english = true)
    }

    /**
     * A change of the phone's language while the app runs recreates the activity, which takes the
     * new language's direction each time.
     */
    @Test
    @Config(qualifiers = "en-rGB")
    fun aChangeOfLanguageWhileTheAppRunsTakesTheNewDirection() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertDirection(scenario, LTR, "en-GB")

            RuntimeEnvironment.setQualifiers("ar-rXB")
            scenario.recreate()
            assertDirection(scenario, RTL, "ar-XB")

            RuntimeEnvironment.setQualifiers("dv-rMV")
            scenario.recreate()
            assertDirection(scenario, LTR, "dv-MV")
        }
    }

    /**
     * A translation added is all it takes: an Arabic one serves the phone in Arabic of any region,
     * and lays the app out right to left.
     */
    @Test
    fun anArabicTranslationAddedIsShownRightToLeft() {
        val shown = shownLanguage(locale("ar-EG"), locales("en-GB", "ar"))

        assertEquals(locale("ar"), shown)
        assertEquals(View.LAYOUT_DIRECTION_RTL, TextUtils.getLayoutDirectionFromLocale(shown))
    }

    /**
     * A translation serves its language in the same script, whatever the region, as Android's own
     * resources match: English of any region is UK English, Portuguese serves Brazil, and
     * Traditional Chinese does not serve Simplified, nor Serbian in Latin letters Serbian in
     * Cyrillic.
     */
    @Test
    fun aTranslationServesItsLanguageInTheSameScript() {
        val translations = locales("en-GB", "pt-PT", "zh-TW", "sr-Latn")

        assertEquals(locale("en-GB"), shownLanguage(locale("en-US"), translations))
        assertEquals(locale("pt-PT"), shownLanguage(locale("pt-BR"), translations))
        assertEquals(locale("zh-TW"), shownLanguage(locale("zh-HK"), translations))
        assertEquals(Locale.UK, shownLanguage(locale("zh-CN"), translations))
        assertEquals(locale("sr-Latn"), shownLanguage(locale("sr-Latn-RS"), translations))
        assertEquals(Locale.UK, shownLanguage(locale("sr-RS"), translations))
    }

    /**
     * With the app's languages as the build lists them from its folders, in its order (aapt2 keeps
     * a folder's codes: values-iw is "iw", values-in "in", values-b+es+419 "es-419"), each phone's
     * language finds the translation Android shows: Hebrew and Indonesian under the old codes,
     * which Android's Locale gives the phone's language too, Chinese by script, a region by its own
     * folder where the app has one, Latin American Spanish for the countries whose Spanish it is,
     * and otherwise the language's folder with no region. Hebrew, Arabic, Persian and Urdu lay the
     * app out right to left. Serbian is there in Cyrillic, so in Latin letters, as Montenegro
     * writes it, it finds none.
     */
    @Test
    fun eachPhoneLanguageFindsItsTranslation() {
        assertEachPhoneLanguageFindsItsTranslation()
    }

    /** The same on Android 10, whose ICU gives the likely scripts. */
    @Test
    @Config(sdk = [29])
    fun eachPhoneLanguageFindsItsTranslationOnAndroid10() {
        assertEachPhoneLanguageFindsItsTranslation()
    }

    private fun assertEachPhoneLanguageFindsItsTranslation() {
        val translations =
            locales(
                "en-GB",
                "es-419",
                "zh-CN",
                "zh-TW",
                "en-CA",
                "en-US",
                "es",
                "fr",
                "fr-CA",
                "pt",
                "pt-BR",
                "iw",
                "in",
                "ar",
                "fa",
                "ur",
                "sr",
                "nb",
                "fil",
            )
        // The translation Android shows the app's text from for the phone's language.
        val shown =
            mapOf(
                "en-US" to "en-US",
                "en-AU" to "en-GB",
                "en-CA" to "en-CA",
                "pt-BR" to "pt-BR",
                "pt-PT" to "pt",
                "pt-AO" to "pt",
                "es-MX" to "es-419",
                "es-AR" to "es-419",
                "es-US" to "es-419",
                "es-ES" to "es",
                "fr-CA" to "fr-CA",
                "fr-BE" to "fr",
                "zh-CN" to "zh-CN",
                "zh-Hans-SG" to "zh-CN",
                "zh-TW" to "zh-TW",
                "zh-HK" to "zh-TW",
                "he-IL" to "iw",
                "id-ID" to "in",
                "ar-EG" to "ar",
                "fa-IR" to "fa",
                "ur-PK" to "ur",
                "ur-IN" to "ur",
                "sr-RS" to "sr",
                "nb-NO" to "nb",
                "fil-PH" to "fil",
            )
        val rightToLeft = locales("iw", "ar", "fa", "ur")
        shown.forEach { (phone, translation) ->
            assertEquals(phone, locale(translation), shownLanguage(locale(phone), translations))
            assertEquals(
                phone,
                if (locale(translation) in rightToLeft) RTL else LTR,
                TextUtils.getLayoutDirectionFromLocale(locale(translation)),
            )
        }
        listOf("sr-Latn-RS", "sr-ME").forEach { phone ->
            assertEquals(phone, Locale.UK, shownLanguage(locale(phone), translations))
        }
    }

    /** A pseudo-locale serves only itself, and only itself is served by it, as on Android. */
    @Test
    fun aPseudoLocaleServesOnlyItself() {
        assertEquals(Locale.UK, shownLanguage(locale("ar-EG"), locales("en-GB", "ar-XB")))
        assertEquals(Locale.UK, shownLanguage(locale("ar-XB"), locales("en-GB", "ar")))
        assertEquals(locale("ar-XB"), shownLanguage(locale("ar-XB"), locales("en-GB", "ar-XB")))
        assertEquals(locale("en-GB"), shownLanguage(locale("en-US"), locales("en-XA", "en-GB")))
    }

    /**
     * Puts the phone in the list of languages [tags], first to last, as Android gives an app its
     * configuration: the process's, which the activity's resources are built from
     * (ResourcesManager, whose API is hidden and whose method was named for its lock up to Android
     * 10), the system's and the application's. Robolectric's qualifiers hold one language only;
     * RuntimeEnvironment.setQualifiers applies them the same way.
     */
    private fun languages(vararg tags: String) {
        val list = LocaleList.forLanguageTags(tags.joinToString(","))
        val configuration = Configuration(Resources.getSystem().configuration)
        configuration.setLocales(list)
        LocaleList.setDefault(list)
        val manager =
            ReflectionHelpers.callStaticMethod<Any>(
                Class.forName("android.app.ResourcesManager"),
                "getInstance",
            )
        val apply =
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q) {
                "applyConfigurationToResourcesLocked"
            } else {
                "applyConfigurationToResources"
            }
        ReflectionHelpers.callInstanceMethod<Boolean>(
            manager,
            apply,
            ClassParameter.from(Configuration::class.java, configuration),
            ClassParameter.from(Class.forName("android.content.res.CompatibilityInfo"), null),
        )
        val metrics = Resources.getSystem().displayMetrics
        @Suppress("DEPRECATION") Resources.getSystem().updateConfiguration(configuration, metrics)
        @Suppress("DEPRECATION") app.resources.updateConfiguration(configuration, metrics)
    }

    private fun locale(tag: String) = Locale.forLanguageTag(tag)

    private fun locales(vararg tags: String) = tags.map(::locale)

    /**
     * Starts the app and checks that it shows English or a translation, as [english] says, laid out
     * in [direction].
     */
    private fun assertShownIn(direction: Int, english: Boolean) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            var language = ""
            scenario.onActivity {
                language = it.resources.configuration.locales[0].toLanguageTag()
                assertEquals(
                    "Whether the app shows its English text in $language",
                    english,
                    it.getString(R.string.tab_stations) == "Stations",
                )
            }
            assertDirection(scenario, direction, language)
        }
    }

    private fun assertDirection(
        scenario: ActivityScenario<MainActivity>,
        direction: Int,
        language: String,
    ) {
        val name = if (direction == RTL) "right to left" else "left to right"
        scenario.onActivity {
            assertEquals(
                "The activity's configuration in $language is not $name",
                direction,
                it.resources.configuration.layoutDirection,
            )
            assertEquals(
                "The window in $language is not laid out $name",
                direction,
                it.window.decorView.layoutDirection,
            )
        }
        // The frame draws once the settings are read, which happens off the main thread.
        val firstPage = Destination.Stations.toString()
        compose.waitUntil(FIRST_PAGE_GUARD) {
            compose.onAllNodesWithTag(firstPage).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(
            "The Compose content in $language is not laid out $name",
            if (direction == RTL) LayoutDirection.Rtl else LayoutDirection.Ltr,
            compose.onNodeWithTag(firstPage).fetchSemanticsNode().layoutInfo.layoutDirection,
        )
    }
}

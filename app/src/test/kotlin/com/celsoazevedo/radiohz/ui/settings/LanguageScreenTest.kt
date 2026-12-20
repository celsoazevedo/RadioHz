package com.celsoazevedo.radiohz.ui.settings

import android.app.LocaleManager
import android.os.LocaleList
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.intl.LocaleList as TextLocaleList
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.ui.appLanguageName
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.translations
import java.text.Collator
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Settings › Language (docs/features/settings-and-menu.md, language; docs/settings.md, Language):
 * Automatic, then the app's languages, the device's first, each named in itself and marked as text
 * in its language; a choice is Android's per-app language at once, and the page stays open. The
 * languages are the debug build's: the translations and the pseudo-locales en-XA and ar-XB. The
 * window is tall enough for every row, so that the whole list is laid out and none is cut by its
 * edge.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h2400dp-xhdpi")
class LanguageScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val navigator = RecordingNavigator()

    private val translations
        get() = translations(compose.activity.resources)

    private val manager
        get() = compose.activity.getSystemService(LocaleManager::class.java)

    private fun show() = compose.showSettingsPage(TestAppGraph(), Destination.Language, navigator)

    private val isRadioButton =
        SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)

    private fun choice(text: String) =
        compose.onNode(hasText(text, substring = true) and hasClickAction() and isRadioButton)

    private fun name(tag: String) = appLanguageName(Locale.forLanguageTag(tag), translations)

    @Test
    fun automaticFirstThenTheDevicesLanguageThenTheOthersByName() {
        show()

        compose.onNode(hasText("Language") and isHeading()).assertIsDisplayed()
        val rows =
            compose.onAllNodes(hasClickAction() and isRadioButton).fetchSemanticsNodes().map {
                it.config[SemanticsProperties.Text].first().text
            }
        // The device's language first (the tests run in en-GB), then the rest by name.
        assertEquals(
            listOf("Automatic", "English (United Kingdom)") +
                translations
                    .filterNot { it == Locale.UK }
                    .map { appLanguageName(it, translations) }
                    .sortedWith(Collator.getInstance(Locale.UK)),
            rows,
        )
        compose
            .onNodeWithText("The device's language, or English if the app does not have it")
            .assertIsDisplayed()
        choice("Automatic").assertIsSelected()
        choice("English (United Kingdom)").assertIsNotSelected()
        compose.assertAccessible()
    }

    /**
     * Each language's name is marked as text in its language, for TalkBack's voice, and Automatic,
     * in the app's language, is not.
     */
    @Test
    fun eachLanguageIsMarkedAsTextInItsLanguage() {
        show()

        translations.forEach { language ->
            val text =
                compose
                    .onNodeWithText(appLanguageName(language, translations), useUnmergedTree = true)
                    .fetchSemanticsNode()
                    .config[SemanticsProperties.Text]
                    .single()
            val span = text.spanStyles.single()
            assertEquals(0, span.start)
            assertEquals(text.length, span.end)
            assertEquals(TextLocaleList(language.toLanguageTag()), span.item.localeList)
        }
        val automatic =
            compose
                .onNodeWithText("Automatic", useUnmergedTree = true)
                .fetchSemanticsNode()
                .config[SemanticsProperties.Text]
                .single()
        assertTrue(automatic.spanStyles.isEmpty())
    }

    /** A choice applies at once and the page stays open, as Settings › Country does. */
    @Test
    fun aChoiceIsAndroidsPerAppLanguageAndThePageStaysOpen() {
        show()

        choice(name("ja")).performClick()
        compose.waitForIdle()

        assertEquals(LocaleList.forLanguageTags("ja"), manager.applicationLocales)
        assertEquals(emptyList<Any>(), navigator.calls)
    }

    @Test
    fun theLanguageChosenIsSelectedAndAutomaticGoesBackToTheDevice() {
        manager.applicationLocales = LocaleList.forLanguageTags("ar-XB")
        show()

        choice(name("ar-XB")).assertIsSelected()
        choice("Automatic").assertIsNotSelected()

        choice("Automatic").performClick()
        compose.waitForIdle()

        assertTrue(manager.applicationLocales.isEmpty)
    }

    /**
     * The device's own language, chosen, leaves the activity's configuration as it was, so Android
     * does not create the activity again, as with Automatic after it: the page shows each choice
     * itself, and Automatic still goes back to the device.
     */
    @Test
    fun theDevicesOwnLanguageChosenThenAutomaticGoesBackToTheDevice() {
        show()

        choice("English (United Kingdom)").performClick()
        compose.waitForIdle()

        assertEquals(LocaleList.forLanguageTags("en-GB"), manager.applicationLocales)
        choice("English (United Kingdom)").assertIsSelected()
        choice("Automatic").assertIsNotSelected()

        choice("Automatic").performClick()
        compose.waitForIdle()

        assertTrue(manager.applicationLocales.isEmpty)
        choice("Automatic").assertIsSelected()
        choice("English (United Kingdom)").assertIsNotSelected()
    }

    @Test
    fun backReturnsToSettings() {
        show()

        compose.onNodeWithContentDescription("Back").performClick()

        assertEquals(listOf<Any>(RecordingNavigator.BACK), navigator.calls)
    }
}

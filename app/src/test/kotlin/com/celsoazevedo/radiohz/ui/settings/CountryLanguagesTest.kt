package com.celsoazevedo.radiohz.ui.settings

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.testing.string
import com.celsoazevedo.radiohz.ui.navigation.Destination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Settings › Country in other languages and scripts (docs/features/settings-and-menu.md, country):
 * the countries are named in the phone's language and searched in its script, ignoring case and
 * accents, and the page mirrors right to left.
 */
@RunWith(AndroidJUnit4::class)
class CountryLanguagesTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph()

    private fun show() = compose.showSettingsPage(graph, Destination.Country)

    private val search
        get() = compose.onNode(hasSetTextAction())

    private fun choice(text: String) =
        compose.onNode(
            hasText(text, substring = true) and
                hasClickAction() and
                SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton),
        )

    /** Every choice's text, in the order of the list. */
    private fun rows(): List<String> =
        compose
            .onAllNodes(
                hasClickAction() and
                    SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton),
            )
            .fetchSemanticsNodes()
            .map { node -> node.config[SemanticsProperties.Text].joinToString(" ") { it.text } }

    /** Searches for [text] and checks that the list is [expected], whole. */
    private fun searchFinds(text: String, vararg expected: String) {
        search.performTextReplacement(text)
        assertEquals(expected.toList(), rows())
    }

    @Test
    @Config(qualifiers = "el-rGR-w411dp-h891dp-xhdpi")
    fun inGreekTheCountriesAreGreekAndSearchedInGreek() {
        show()

        // The app has no Greek strings yet; the country Automatic gives is named in Greek.
        choice("Automatic").assert(hasText("Ηνωμένο Βασίλειο"))
        // Without the accent, and in capitals.
        searchFinds("ελλαδα", "Ελλάδα")
        searchFinds("ΚΎΠΡΟΣ", "Κύπρος")
        searchFinds("πορτογ", "Πορτογαλία")
    }

    @Test
    @Config(qualifiers = "el-rGR-w411dp-h891dp-xhdpi")
    fun inGreekASearchInCapitalsEndingInSigmaFindsTheCountry() {
        show()

        // Lower case makes a final Σ the final form ς, which "Ρωσία" has not. Belarus holds
        // "ρωσ" too.
        searchFinds("ΡΩΣ", "Λευκορωσία", "Ρωσία")
    }

    @Test
    @Config(qualifiers = "tr-rTR-w411dp-h891dp-xhdpi")
    fun inTurkishADotlessISearchFindsTheCountry() {
        show()

        // "Irak" in Turkish small letters is "ırak", with a dotless ı.
        searchFinds("ırak", "Irak")
    }

    @Test
    @Config(qualifiers = "ru-rRU-w411dp-h891dp-xhdpi")
    fun inRussianTheCountriesAreRussianAndSearchedInCyrillic() {
        show()

        searchFinds("РОССИ", "Россия")
        // Й is И with a breve: searched with or without it.
        searchFinds("Йемен", "Йемен")
        searchFinds("иемен", "Йемен")
    }

    @Test
    @Config(qualifiers = "ja-rJP-w411dp-h891dp-xhdpi")
    fun inJapaneseTheCountriesAreJapaneseAndSearchedInJapanese() {
        show()

        searchFinds("日本", "日本")
        searchFinds("ポルトガル", "ポルトガル")
    }

    @Test
    @Config(qualifiers = "ar-w411dp-h891dp-xhdpi")
    fun inArabicTheCountriesAreArabicSearchedInArabicAndThePageIsMirrored() {
        show()

        searchFinds("مصر", "مصر")
        // The hamza under the alif of "الإمارات" is a mark: found with a plain alif too.
        searchFinds("الامارات", "الإمارات العربية المتحدة")
        theRowsAndTheFieldAreMirrored()
    }

    @Test
    @Config(qualifiers = "ar-rXB-w411dp-h891dp-xhdpi")
    fun rightToLeftThePageIsMirrored() {
        graph.references.countries = listOf("PT", "IE", "JP", "BR").map(::Country)
        show()

        compose.assertNoTextCutOff()
        compose.assertAccessible()
        search.performTextInput("ا")
        theRowsAndTheFieldAreMirrored()
    }

    /**
     * Right to left, each row's text stands at its right, after the radio button, nearer the row's
     * right edge than its left; and the field's clear button is at the field's left end.
     */
    private fun theRowsAndTheFieldAreMirrored() {
        assertTrue(rows().isNotEmpty())
        rows().forEach { name ->
            val node = choice(name).fetchSemanticsNode()
            val text =
                compose
                    .onNode(
                        hasText(name.substringBefore(" "), substring = true) and
                            SemanticsMatcher("inside the row") { it.parent?.id == node.id },
                        useUnmergedTree = true,
                    )
                    .fetchSemanticsNode()
            val row = node.boundsInRoot
            val words = text.boundsInRoot
            assertTrue("$name: $words in $row", row.right - words.right < words.left - row.left)
        }
        val field = search.fetchSemanticsNode().boundsInRoot
        val clear = compose.onNodeWithContentDescription(string(R.string.clear_search))
        clear.assertIsDisplayed()
        assertTrue(clear.fetchSemanticsNode().boundsInRoot.center.x < field.center.x)
    }
}

package com.celsoazevedo.radiohz.ui.settings

import android.content.Context
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.SettingsRepository
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.CountryChoice
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.testing.assertNoWordBroken
import com.celsoazevedo.radiohz.testing.assertScrollsClear
import com.celsoazevedo.radiohz.testing.focusedLabel
import com.celsoazevedo.radiohz.testing.keyboardPansTheWindow
import com.celsoazevedo.radiohz.testing.screenReaderStops
import com.celsoazevedo.radiohz.testing.useKeyboard
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.format.countriesByName
import com.celsoazevedo.radiohz.ui.navigation.Destination
import java.io.IOException
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Each state and action of Settings › Country (docs/features/settings-and-menu.md). */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class CountryScreenTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph()

    private val navigator = RecordingNavigator()

    private fun show() = compose.showSettingsPage(graph, Destination.Country, navigator)

    private val isRadioButton =
        SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)

    /** The choice whose row's text includes [text], read as a radio button. */
    private fun choice(text: String) =
        compose.onNode(hasText(text, substring = true) and hasClickAction() and isRadioButton)

    private val search
        get() = compose.onNode(hasSetTextAction())

    private val list
        get() = compose.onNode(hasScrollToIndexAction())

    @Test
    fun automaticIsChosenAndShowsTheCountryItGives() {
        // Few enough to fit, so no row is cut by the window's edge: the accessibility check counts
        // the part of a row scrolled out of view against its touch target.
        graph.references.countries = FEW
        show()

        compose.onNodeWithText("Country").assertIsDisplayed()
        choice("Automatic").assertIsSelected()
        compose.onNodeWithText("United Kingdom").assertIsDisplayed()
        compose.assertAccessible()
    }

    @Test
    fun automaticThatFindsNoCountrySaysWhereItLooks() {
        graph.settings.automaticCountry.value = null
        show()

        compose
            .onNodeWithText("From the SIM, the network or the device's region")
            .assertIsDisplayed()
    }

    @Test
    fun theCountriesFollowAutomaticSortedByName() {
        show()

        val rows = compose.onAllNodes(hasClickAction() and isRadioButton).fetchSemanticsNodes()
        val names = rows.map { node ->
            node.config[SemanticsProperties.Text].joinToString(" ") { it.text }
        }
        assertEquals("Automatic United Kingdom", names[0])
        assertEquals(listOf("Afghanistan", "Åland Islands", "Albania"), names.subList(1, 4))
    }

    @Test
    fun choosingACountryAppliesItAndStays() {
        show()

        list.performScrollToNode(hasText("Portugal"))
        choice("Portugal").performClick()

        assertEquals(
            CountryChoice.Chosen(Country("PT")),
            graph.settings.settings.value.country,
        )
        choice("Portugal").assertIsSelected()
        list.performScrollToNode(hasText("Automatic", substring = true))
        choice("Automatic").assertIsNotSelected()
        assertEquals(emptyList<Any>(), navigator.calls)
    }

    @Test
    fun aChoiceOrACountryForAutomaticChangedElsewhereShowsAtOnce() {
        graph.references.countries = FEW
        show()

        // As an imported backup changes the choice, and a new SIM the country Automatic gives.
        graph.settings.settings.value = Settings(country = CountryChoice.Chosen(Country("JP")))
        graph.settings.automaticCountry.value = Country("IE")
        compose.waitForIdle()

        choice("Japan").assertIsSelected()
        choice("Automatic").assertIsNotSelected().assert(hasText("Ireland"))
    }

    @Test
    fun choosingAutomaticAgainAppliesIt() {
        graph.settings.settings.value = Settings(country = CountryChoice.Chosen(Country("PT")))
        show()

        choice("Automatic").assertIsNotSelected()
        choice("Automatic").assert(hasText("United Kingdom"))
        choice("Automatic").performClick()

        assertEquals(CountryChoice.Automatic, graph.settings.settings.value.country)
    }

    @Test
    fun searchNarrowsTheListByName() {
        show()

        search.performTextInput("portu")

        choice("Portugal").assertIsDisplayed()
        choice("Portugal").assertIsNotSelected()
        choice("Automatic").assertDoesNotExist()
        choice("Albania").assertDoesNotExist()
        compose.assertAccessible()
    }

    /** A search's list starts at its top, wherever the last list was scrolled to. */
    @Test
    fun aSearchShowsItsListFromTheTop() {
        show()
        list.performScrollToNode(hasText("Portugal"))

        search.performTextInput("an")

        choice("Afghanistan").assertIsDisplayed()
    }

    @Test
    fun searchIgnoresCaseAndAccents() {
        show()

        search.performTextInput("COTE D")

        choice("Côte d").assertIsDisplayed()
    }

    @Test
    fun aSearchWithNoMatchSaysSoAndClearSearchBringsTheListBack() {
        show()

        search.performTextInput("xyzzy")
        compose.onNodeWithText("No country has that name").assertIsDisplayed()
        compose.assertAccessible()

        compose.onNodeWithContentDescription("Clear search").performClick()
        choice("Automatic").assertIsDisplayed()
    }

    @Test
    fun backReturns() {
        show()

        compose.onNodeWithContentDescription("Back").performClick()

        assertEquals(listOf<Any>(RecordingNavigator.BACK), navigator.calls)
    }

    @Test
    fun aFailedChoiceSaysTheChangeCouldNotBeMade() {
        val failing =
            object : SettingsRepository by graph.settings {
                override suspend fun update(transform: (Settings) -> Settings) = throw IOException()
            }
        graph.references.countries = FEW
        compose.showComponents(player = graph.player, logos = graph.logoStore) {
            CountryScreen(viewModel { CountryViewModel(failing, graph.references) }, navigator)
        }

        choice("Portugal").performClick()

        compose.onNodeWithText("Could not make the change. Please try again.").assertIsDisplayed()
        choice("Automatic").assertIsSelected()
    }

    @Test
    fun theRowsAreOneGroupThatScreenReadersCount() {
        show()

        list.assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup))
        // Automatic and every country, so TalkBack can say where in the list a row is.
        val rows = countriesByName(graph.references.countries, Locale.UK).size + 1
        list.assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.CollectionInfo,
                CollectionInfo(rows, 1),
            ),
        )
        search.assert(hasContentDescription("Search countries"))
    }

    /** Under the title, before the search bar, the line says what the country is for. */
    @Test
    fun theLineBetweenTheTitleAndTheSearchBarSaysWhatTheCountryIsFor() {
        graph.references.countries = FEW
        show()

        compose.onNodeWithText(LINE).assertIsDisplayed()
        val stops = compose.screenReaderStops()
        val title = stops.indexOfFirst { it.startsWith("Country") }
        assertTrue(stops.toString(), "heading" in stops[title])
        assertEquals(stops.toString(), LINE, stops[title + 1])
        assertTrue(stops.toString(), stops[title + 2].startsWith("Search countries"))
        assertTrue(
            "The line is not between the title and the search bar",
            compose.onNodeWithText(LINE).bounds().bottom <= search.bounds().top,
        )
        compose.assertAccessible()
    }

    /**
     * The line goes while text is typed, the search bar taking its place under the header, and
     * comes back once Clear search empties the bar (here with no keyboard on screen: a hardware
     * keyboard's, or after the phone's keyboard has gone down).
     */
    @Test
    fun theLineGoesWhileSearchingAndComesBackOnceTheBarIsEmpty() {
        show()
        val line = compose.onNodeWithText(LINE).bounds()

        search.performTextInput("portu")

        compose.onNodeWithText(LINE).assertDoesNotExist()
        assertEquals(line.top, search.bounds().top)
        compose.onNodeWithContentDescription("Clear search").performClick()
        compose.onNodeWithText(LINE).assertIsDisplayed()
        choice("Automatic").assertIsDisplayed()
    }

    /** The line goes as the phone's keyboard rises, before anything is typed, and comes back. */
    @Test
    fun theLineGoesWhileTheKeyboardIsUp() {
        show()
        val line = compose.onNodeWithText(LINE).bounds()

        keyboardUp(true)
        compose.onNodeWithText(LINE).assertDoesNotExist()
        assertEquals(line.top, search.bounds().top)

        keyboardUp(false)
        compose.onNodeWithText(LINE).assertIsDisplayed()
    }

    /**
     * On Android 10 too, where Android pans the window over the keyboard: the window gets no inset
     * for it, only a visible frame the keyboard cuts, and is laid out again.
     */
    @Test
    @Config(sdk = [29])
    fun theLineGoesWhileTheKeyboardIsUpOnAndroid10() {
        show()

        compose.keyboardPansTheWindow(true)
        compose.onNodeWithText(LINE).assertDoesNotExist()

        compose.keyboardPansTheWindow(false)
        compose.onNodeWithText(LINE).assertIsDisplayed()
    }

    @Test
    fun automaticThatFindsNoCountrySaysWhereItLooksAlsoWhileACountryIsChosen() {
        graph.settings.settings.value = Settings(country = CountryChoice.Chosen(Country("PT")))
        graph.settings.automaticCountry.value = null
        show()

        choice("Automatic")
            .assert(hasText("From the SIM, the network or the device's region"))
            .assertIsNotSelected()
    }

    @Test
    fun theSearchFieldsKeyboardActionIsDoneAndClosesTheKeyboard() {
        show()
        search.performClick()
        search.performTextInput("ir")
        val keyboard = shadowOf(context().getSystemService(InputMethodManager::class.java))
        assertTrue(keyboard.isSoftInputVisible)

        // What the field asks of the phone's keyboard, as the keyboard reads it.
        val view = (compose.onRoot().fetchSemanticsNode().root as ViewRootForTest).view
        val editor = EditorInfo()
        lateinit var connection: InputConnection
        compose.runOnUiThread { connection = view.onCreateInputConnection(editor)!! }
        assertEquals(EditorInfo.IME_ACTION_DONE, editor.imeOptions and EditorInfo.IME_MASK_ACTION)

        compose.runOnUiThread { connection.performEditorAction(EditorInfo.IME_ACTION_DONE) }
        compose.waitForIdle()

        assertFalse(keyboard.isSoftInputVisible)
        search.assert(hasText("ir"))
    }

    @Test
    fun tabGoesFromTheSearchIntoTheListAndTheSearchKeepsItsText() {
        show()
        compose.useKeyboard()
        search.performClick()
        search.performTextInput("ir")
        val found =
            countriesByName(graph.references.countries, Locale.UK)
                .map { it.second }
                .filter { "ir" in it.lowercase() }

        tab()
        assertEquals("Clear search", compose.focusedLabel())
        tab()
        assertEquals(found[0], compose.focusedLabel())
        tab()
        assertEquals(found[1], compose.focusedLabel())
        search.assert(hasText("ir"))
    }

    /** Enter on Clear search empties the field and puts the focus back in it, as Stations' does. */
    @Test
    fun enterOnClearSearchEmptiesTheFieldAndFocusesIt() {
        show()
        compose.useKeyboard()
        search.performClick()
        search.performTextInput("ir")
        tab()
        assertEquals("Clear search", compose.focusedLabel())

        press(Key.Enter)

        search.assert(hasText("")).assertIsFocused()
        choice("Automatic").assertIsDisplayed()
    }

    @Test
    fun theArrowKeysMoveDownTheWholeListAndEnterOrTheCentreKeyChooses() {
        show()
        compose.useKeyboard()
        choice("Automatic").requestFocus()
        val (countries, names) = countriesByName(graph.references.countries, Locale.UK).unzip()

        // Past the rows on screen, which the list brings into view as the focus reaches them.
        repeat(30) { press(Key.DirectionDown) }
        assertEquals(names[29], compose.focusedLabel())
        choice(names[29]).assertIsDisplayed()

        press(Key.Enter)
        assertEquals(CountryChoice.Chosen(countries[29]), graph.settings.settings.value.country)
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        assertEquals(CountryChoice.Chosen(countries[30]), graph.settings.settings.value.country)
        choice(names[30]).assertIsSelected()
    }

    @Test
    fun theFocusShows() {
        graph.references.countries = FEW
        show()
        compose.useKeyboard()

        listOf(choice("Automatic"), choice("Portugal")).forEach {
            val unfocused = it.pixels()
            it.requestFocus().assertIsFocused()
            compose.waitForIdle()
            assertTrue(it.pixels() != unfocused)
        }
    }

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp-xhdpi")
    fun fitsANarrowPhone() {
        show()

        checkTheWindow()
        search.performTextInput("xyzzy")
        compose.assertNoTextCutOff()
        compose.assertNoWordBroken()
    }

    @Test
    @Config(qualifiers = "en-rGB-w891dp-h411dp-xhdpi")
    fun fitsAPhoneHeldSideways() {
        show()

        checkTheWindow()
    }

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp-xhdpi", fontScale = 2f)
    fun aSearchWithNoMatchFitsANarrowPhoneAtTheLargestText() {
        show()

        search.performTextInput("xyzzy")

        compose.onNodeWithText("No country has that name").assertIsDisplayed()
        compose.assertNoTextCutOff()
        compose.assertNoWordBroken()
        compose.assertAccessible()
    }

    /** The whole list, from its start and scrolled, with nothing cut off or out of reach. */
    private fun checkTheWindow() {
        compose.assertNoTextCutOff()
        compose.assertNoWordBroken()
        compose.assertAccessible()
        compose.assertScrollsClear()
        compose.assertNoTextCutOff()
        compose.assertAccessible()
    }

    private fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    private fun tab() = press(Key.Tab)

    private fun SemanticsNodeInteraction.bounds() = fetchSemanticsNode().boundsInRoot

    /** The keyboard's room, as Android gives it to the window: shown or not. */
    private fun keyboardUp(up: Boolean) {
        val view = (compose.onRoot().fetchSemanticsNode().root as ViewRootForTest).view
        val insets =
            WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, if (up) 800 else 0))
                .setVisible(WindowInsetsCompat.Type.ime(), up)
                .build()
        compose.runOnUiThread { ViewCompat.dispatchApplyWindowInsets(view, insets) }
        compose.waitForIdle()
    }

    private fun context() = ApplicationProvider.getApplicationContext<Context>()

    private companion object {
        val FEW = listOf("PT", "IE", "JP", "BR").map(::Country)

        const val LINE =
            "Sets the country the \"Stations\" tab puts first, and its \"Popular in\" section. " +
                "\"Automatic\" takes it from the SIM, the network or the device's region."
    }
}

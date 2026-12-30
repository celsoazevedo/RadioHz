package com.celsoazevedo.radiohz.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.data.model.StationEdit
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.screenReaderStops
import com.celsoazevedo.radiohz.testing.throughAParcel
import com.celsoazevedo.radiohz.testing.useKeyboard
import com.celsoazevedo.radiohz.ui.components.LocalSnackbarHostState
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.theme.RadioHzTheme
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The Edit station page of a station from Radio Browser or the Icecast directory
 * (docs/features/settings-and-menu.md, edit station).
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class StationEditScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph()
    private val navigator = RecordingNavigator()

    private fun show(stationId: String = RIVERSIDE.id, style: SchemeStyle = SchemeStyle.Light) {
        graph.stations.put(RIVERSIDE, NIGHT_OWL)
        compose.showSettingsPage(
            graph,
            Destination.EditStation(stationId),
            navigator = navigator,
            style = style,
        )
    }

    /** Riverside with its name and logo edited, as the design's. */
    private fun edited() {
        graph.stationEdits.put(RIVERSIDE_EDIT)
    }

    private fun field(label: String) = compose.onNode(hasSetTextAction() and hasText(label))

    /** A button or a row, by its text. */
    private fun tappable(label: String) = compose.onNode(hasClickAction() and hasText(label))

    private fun edit() = graph.stationEdits.edits.value[RIVERSIDE.id]

    @Test
    fun showsTheStationAsItsSourceHasIt() {
        show()

        compose.onNodeWithText("Edit station").assert(isHeading())
        compose
            .onNodeWithText(
                "From Radio Browser. Your changes stay on this device; Radio Browser's entry is " +
                    "not changed.",
            )
            .assertIsDisplayed()
        compose.onNodeWithText("Station").assert(isHeading())
        field("Riverside FM 96.4 - Best Hits!").assertIsDisplayed()
        field("https://riverside.example/").assertIsDisplayed()
        field("Stream address").assertDoesNotExist()
        compose.onNodeWithText("Radio Browser has none for this station.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Use Radio Browser's name").assertDoesNotExist()
        compose.onNodeWithContentDescription("Use Radio Browser's logo").assertDoesNotExist()
        compose.onNodeWithContentDescription("Remove logo").assertDoesNotExist()
        tappable("Save").performScrollTo().assertIsDisplayed()
        tappable("Use Radio Browser's details").assertDoesNotExist()
        compose.assertAccessible()
    }

    /**
     * Back, the title, the source's line, the Station heading, each field, the Logo heading, the
     * logo's card as one item, its two rows, each saying a tap opens, and Save.
     */
    @Test
    @Config(qualifiers = "en-rGB-w411dp-h2000dp-xhdpi")
    fun readsInOrder() {
        show()

        assertEquals(
            listOf(
                "Back [button] {click}",
                "Edit station [heading]",
                "From Radio Browser. Your changes stay on this device; Radio Browser's entry is " +
                    "not changed.",
                "Station [heading]",
                "Name {click, long click}",
                "Website (optional) {click, long click}",
                "Logo (optional) [heading]",
                "Logo, Radio Browser has none for this station.",
                "From this device {click: Open}",
                "From the web {click: Open}",
                "Save [button] {click}",
            ),
            compose.screenReaderStops(),
        )
    }

    /**
     * An edited field reads the source's value with its label, then its reset button; the logo's
     * card is followed by its own; Use Radio Browser's details comes after Save.
     */
    @Test
    @Config(qualifiers = "en-rGB-w411dp-h2000dp-xhdpi")
    fun anEditedStationReadsEachResetAfterItsField() {
        edited()
        show()

        val stops = compose.screenReaderStops()
        assertEquals(
            listOf(
                "Name, Radio Browser: Riverside FM 96.4 - Best Hits! {click, long click}",
                "Use Radio Browser's name [button] {click}",
                "Website (optional) {click, long click}",
                "Logo (optional) [heading]",
                "Logo, https://riverside.example/logo.png",
                "Use Radio Browser's logo [button] {click}",
                "From this device {click: Open}",
                "From the web {click: Open}",
                "Save [button] {click}",
                "Use Radio Browser's details [button] {click}",
            ),
            stops.subList(stops.indexOf("Station [heading]") + 1, stops.size),
        )
        compose.assertAccessible()
    }

    /** Tab goes from each field to its reset button, then on through the page, as TalkBack. */
    @Test
    @Config(qualifiers = "en-rGB-w411dp-h2000dp-xhdpi")
    fun theKeyboardGoesThroughThePageInOrder() {
        edited()
        show()
        compose.useKeyboard()
        field("Riverside").requestFocus()

        val reached =
            List(7) {
                compose.onNode(isFocused()).performKeyInput { pressKey(Key.Tab) }
                val focused = compose.onNode(isFocused()).fetchSemanticsNode().config
                focused.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
                    ?: focused.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text
            }

        assertEquals(
            listOf(
                "Use Radio Browser's name",
                "Website (optional)",
                "Use Radio Browser's logo",
                "From this device",
                "From the web",
                "Save",
                "Use Radio Browser's details",
            ),
            reached,
        )
    }

    /**
     * The source's line and the reset button follow what is typed; the reset button puts the
     * source's name back, and they go.
     */
    @Test
    fun theSourcesLineAndResetFollowTheField() {
        show()

        field("Riverside FM 96.4 - Best Hits!").performTextReplacement("Riverside")

        compose.onNodeWithText("Radio Browser: Riverside FM 96.4 - Best Hits!").assertIsDisplayed()
        compose.onNodeWithContentDescription("Use Radio Browser's name").performClick()

        field("Riverside FM 96.4 - Best Hits!").assertIsDisplayed()
        compose.onNodeWithText("Radio Browser: ", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("Use Radio Browser's name").assertDoesNotExist()
    }

    /** A website taken away says the source's, and its reset puts it back. */
    @Test
    fun aWebsiteClearedShowsTheSourcesAndPutsItBack() {
        show()

        field("https://riverside.example/").performTextReplacement("")

        compose.onNodeWithText("Radio Browser: https://riverside.example/").assertIsDisplayed()
        compose.onNodeWithContentDescription("Use Radio Browser's website").performClick()
        field("https://riverside.example/").assertIsDisplayed()
    }

    /** The logo's reset button puts the source's back: here none. */
    @Test
    fun theLogosResetPutsTheSourcesBack() {
        edited()
        show()

        compose.onNodeWithContentDescription("Use Radio Browser's logo").performClick()

        compose.onNodeWithText("Radio Browser has none for this station.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Use Radio Browser's logo").assertDoesNotExist()
    }

    /** Save stores the edit, and only the page closes; the frame says "Changes saved". */
    @Test
    fun saveStoresTheEditAndCloses() {
        show()
        field("Riverside FM 96.4 - Best Hits!").performTextReplacement("Riverside")

        tappable("Save").performScrollTo().performClick()
        compose.waitForIdle()

        assertEquals(StationEdit(RIVERSIDE.id, name = "Riverside"), edit())
        assertEquals(listOf<Any>(RecordingNavigator.BACK), navigator.calls)
    }

    @Test
    fun aWebsiteThatIsNotAnAddressSaysSo() {
        show()
        field("https://riverside.example/").performTextReplacement("riverside.example")

        tappable("Save").performScrollTo().performClick()

        field("riverside.example")
            .assert(hasText("Enter an address that starts with http:// or https://."))
        assertEquals(emptyList<Any>(), navigator.calls)
        assertNull(edit())
    }

    /**
     * Use Radio Browser's details removes every edit at once, keeps the page open with the source's
     * values, and says so with Undo, which puts the edit back.
     */
    @Test
    fun useRadioBrowsersDetailsRemovesTheEditWithUndo() {
        edited()
        show()

        tappable("Use Radio Browser's details").performScrollTo().performClick()

        compose.onNodeWithText("Your changes were removed").assertIsDisplayed()
        assertNull(edit())
        field("Riverside FM 96.4 - Best Hits!").assertIsDisplayed()
        tappable("Use Radio Browser's details").assertDoesNotExist()
        assertEquals(emptyList<Any>(), navigator.calls)

        tappable("Undo").performClick()
        compose.waitForIdle()

        assertEquals(RIVERSIDE_EDIT, edit())
        field("Riverside").assertIsDisplayed()
        tappable("Use Radio Browser's details").performScrollTo().assertIsDisplayed()
    }

    /** A station from the Icecast directory names the directory in each of the page's words. */
    @Test
    @Config(qualifiers = "en-rGB-w411dp-h2000dp-xhdpi")
    fun anIcecastStationNamesTheDirectory() {
        graph.stationEdits.put(NIGHT_OWL_EDIT)
        show(NIGHT_OWL.id)

        val stops = compose.screenReaderStops()
        assertEquals(
            listOf(
                "From the Icecast directory. Your changes stay on this device; the directory's " +
                    "entry is not changed.",
                "Station [heading]",
                "Name, Icecast directory: nightowl_128_mp3 {click, long click}",
                "Use the directory's name [button] {click}",
                "Website (optional), Icecast directory: none {click, long click}",
                "Use the directory's website [button] {click}",
                "Logo (optional) [heading]",
                "Logo, https://nightowl.example/owl.png",
                "Use the directory's logo [button] {click}",
                "From this device {click: Open}",
                "From the web {click: Open}",
                "Save [button] {click}",
                "Use the directory's details [button] {click}",
            ),
            stops.subList(stops.indexOf("Edit station [heading]") + 1, stops.size),
        )
        compose.assertAccessible()
    }

    /** A station the phone does not have, or one the user added, shows the error state. */
    @Test
    fun aStationNotStoredShowsTheErrorState() {
        show("missing")

        compose.onNodeWithText("Could not read this station").assertIsDisplayed()
        tappable("Retry").assertIsDisplayed()
        compose.assertAccessible()
    }

    @Test
    fun aStationTheUserAddedShowsTheErrorState() {
        graph.stations.put(SampleData.harbourJazz.copy(id = "own", source = StationSource.Own))
        show("own")

        compose.onNodeWithText("Could not read this station").assertIsDisplayed()
    }

    @Test
    fun isAccessibleInDark() {
        edited()
        show(style = SchemeStyle.Dark)
        compose.assertAccessible()
    }

    @Test
    @Config(fontScale = 2f)
    fun isAccessibleAtLargeText() {
        show()
        compose.assertAccessible()
    }

    @Test
    @Config(fontScale = 2f)
    fun anEditedStationIsAccessibleAtLargeText() {
        edited()
        show()
        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun isAccessibleRightToLeft() {
        show()
        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun anEditedStationIsAccessibleRightToLeft() {
        edited()
        show()
        compose.assertAccessible()
    }

    /** After Android ended the app in the background, or a rotation, the fields come back. */
    @Test
    fun theFieldsComeBack() {
        graph.stations.put(RIVERSIDE)
        var saved = SavedStateHandle()
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            RadioHzTheme(mode = Mode.Light) {
                CompositionLocalProvider(LocalSnackbarHostState provides SnackbarHostState()) {
                    Surface {
                        StationEditScreen(
                            // A new view model on each restore, from the saved state, as after
                            // the end of the process.
                            remember {
                                saved = throughAParcel(saved)
                                StationEditViewModel(
                                    RIVERSIDE.id,
                                    graph.stationEdits,
                                    graph.ownStations,
                                    saved,
                                )
                            },
                            Destination.EditStation(RIVERSIDE.id),
                            navigator,
                        )
                    }
                }
            }
        }
        field("Riverside FM 96.4 - Best Hits!").performTextReplacement("Riverside")

        restoration.emulateSavedInstanceStateRestore()

        field("Riverside").assertIsDisplayed()
        compose.onNodeWithText("Radio Browser: Riverside FM 96.4 - Best Hits!").assertIsDisplayed()
    }

    companion object {
        /** A station from Radio Browser with no logo, as the design's. */
        val RIVERSIDE =
            SampleData.meadowTalk.copy(
                name = "Riverside FM 96.4 - Best Hits!",
                homepage = "https://riverside.example/",
            )

        /** Riverside's name and logo edited, as the design's. */
        val RIVERSIDE_EDIT =
            StationEdit(
                RIVERSIDE.id,
                name = "Riverside",
                favicon = "https://riverside.example/logo.png",
            )

        /** A station from the Icecast directory, with no website and no logo. */
        val NIGHT_OWL =
            SampleData.harbourJazz.copy(
                id = "c0ffee00-0000-4000-8000-00000000000b",
                name = "nightowl_128_mp3",
                homepage = "",
                favicon = "",
                source = StationSource.Icecast,
            )

        /** Every field of Night Owl edited, as the design's last phone. */
        val NIGHT_OWL_EDIT =
            StationEdit(
                NIGHT_OWL.id,
                name = "Night Owl Radio",
                favicon = "https://nightowl.example/owl.png",
                homepage = "https://nightowl.example/",
            )
    }
}

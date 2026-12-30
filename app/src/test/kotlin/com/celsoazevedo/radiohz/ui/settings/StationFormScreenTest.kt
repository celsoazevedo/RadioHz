package com.celsoazevedo.radiohz.ui.settings

import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.playback.StreamCheck
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.screenReaderStops
import com.celsoazevedo.radiohz.testing.throughAParcel
import com.celsoazevedo.radiohz.testing.useKeyboard
import com.celsoazevedo.radiohz.ui.components.LocalSnackbarHostState
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.theme.RadioHzTheme
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The form of a station the user adds (docs/features/settings-and-menu.md, add a station). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class StationFormScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph()
    private val navigator = RecordingNavigator()

    private fun show(
        page: Destination.StationForm = Destination.StationForm(),
        style: SchemeStyle = SchemeStyle.Light,
    ) {
        compose.showSettingsPage(graph, page, navigator = navigator, style = style)
    }

    /** A station the user added, with an image from the device as its logo; returns its ID. */
    private fun withAnImage(): String = runBlocking {
        graph.ownStations.add(
            "Harbour Jazz",
            "https://jazz.example/live",
            "own-logo:" + "0".repeat(64),
            "",
        )
    }

    /** A station the user added, with a web address as its logo; returns its ID. */
    private fun withAWebLogo(): String = runBlocking {
        graph.ownStations.add(
            "Harbour Jazz",
            "https://jazz.example/live",
            "https://jazz.example/logo.png",
            "",
        )
    }

    private fun field(label: String) = compose.onNode(hasSetTextAction() and hasText(label))

    /** A button or a row, by its text. */
    private fun tappable(label: String) = compose.onNode(hasClickAction() and hasText(label))

    private fun save(label: String = "Save station") =
        tappable(label).performScrollTo().performClick()

    private fun savedFavicon() = runBlocking { graph.ownStations.stations.first() }.single().favicon

    /** The field of the window From the web opens. */
    private fun windowField() = compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog()))

    private fun windowButton(label: String) =
        compose.onNode(hasClickAction() and hasText(label) and hasAnyAncestor(isDialog()))

    private fun openFromTheWeb() = tappable("From the web").performScrollTo().performClick()

    @Test
    fun showsItsFields() {
        show()

        compose.onNodeWithText("Add a station").assert(isHeading())
        compose.onNodeWithText("Station").assert(isHeading())
        field("Name").assertIsDisplayed()
        field("Stream address").assertIsDisplayed()
        field("Website (optional)").assertIsDisplayed()
        compose
            .onNodeWithText("The link that plays the station, starting with http:// or https://")
            .assertIsDisplayed()
        compose.onNodeWithText("Logo (optional)").assert(isHeading())
        compose.onNodeWithText("Shown in lists and on \"Now playing\".").assertIsDisplayed()
        tappable("From this device").performScrollTo().assertIsDisplayed()
        tappable("From the web").assertIsDisplayed()
        tappable("Save station").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Remove logo").assertDoesNotExist()
        compose.assertAccessible()
    }

    /**
     * Back, the title, the Station heading, each field with its label, the stream address's line,
     * the Logo heading, the logo's card as one item, its two rows, each saying a tap opens, and
     * Save.
     */
    @Test
    @Config(qualifiers = "en-rGB-w411dp-h2000dp-xhdpi")
    fun readsInOrder() {
        show()

        assertEquals(
            listOf(
                "Back [button] {click}",
                "Add a station [heading]",
                "Station [heading]",
                "Name {click, long click}",
                "Stream address {click, long click}",
                "Website (optional) {click, long click}",
                "The link that plays the station, starting with http:// or https://",
                "Logo (optional) [heading]",
                "Logo, Shown in lists and on \"Now playing\".",
                "From this device {click: Open}",
                "From the web {click: Open}",
                "Save station [button] {click}",
            ),
            compose.screenReaderStops(),
        )
    }

    /** After Save with fields wrong, each field reads its error with its label. */
    @Test
    @Config(qualifiers = "en-rGB-w411dp-h2000dp-xhdpi")
    fun readsEachErrorWithItsField() {
        show()
        field("Website (optional)").performTextInput("jazz.example")

        save()

        assertEquals(
            listOf(
                "Back [button] {click}",
                "Add a station [heading]",
                "Station [heading]",
                "Name, Enter a name. {click, long click}",
                "Stream address, Enter an address that starts with http:// or https://. " +
                    "{click, long click}",
                "Website (optional), Enter an address that starts with http:// or https://. " +
                    "{click, long click}",
                "The link that plays the station, starting with http:// or https://",
                "Logo (optional) [heading]",
                "Logo, Shown in lists and on \"Now playing\".",
                "From this device {click: Open}",
                "From the web {click: Open}",
                "Save station [button] {click}",
            ),
            compose.screenReaderStops(),
        )
    }

    /**
     * With an image from the device as the logo, the card says so and ends in Remove logo, read
     * after it, before the two rows; Remove logo leaves the station without a logo.
     */
    @Test
    @Config(qualifiers = "en-rGB-w411dp-h2000dp-xhdpi")
    fun anImageFromTheDeviceShowsInTheCardWithRemove() {
        show(Destination.StationForm(withAnImage()))

        val stops = compose.screenReaderStops()
        assertEquals(
            listOf(
                "Logo, Image from this device",
                "Remove logo [button] {click}",
                "From this device {click: Open}",
                "From the web {click: Open}",
                "Save [button] {click}",
            ),
            stops.subList(stops.indexOf("Logo (optional) [heading]") + 1, stops.size),
        )
        compose.assertAccessible()

        compose.onNodeWithContentDescription("Remove logo").performClick()

        compose.onNodeWithContentDescription("Remove logo").assertDoesNotExist()
        compose.onNodeWithText("Shown in lists and on \"Now playing\".").assertIsDisplayed()
        save("Save")
        compose.waitForIdle()
        assertEquals("", savedFavicon())
    }

    /** Tab goes from field to field, then to Remove logo, the logo's two rows and Save. */
    @Test
    @Config(qualifiers = "en-rGB-w411dp-h2000dp-xhdpi")
    fun theKeyboardGoesThroughTheFormInOrder() {
        show(Destination.StationForm(withAWebLogo()))
        compose.useKeyboard()
        field("Name").requestFocus()

        val reached =
            List(6) {
                compose.onNode(isFocused()).performKeyInput { pressKey(Key.Tab) }
                val focused = compose.onNode(isFocused()).fetchSemanticsNode().config
                focused.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
                    ?: focused.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text
            }

        assertEquals(
            listOf(
                "Stream address",
                "Website (optional)",
                "Remove logo",
                "From this device",
                "From the web",
                "Save",
            ),
            reached,
        )
    }

    /**
     * Letters that come faster than the page follows, as from a keyboard that sends words at once,
     * are all kept, in order: the page drawn late, for an earlier letter, does not put the text
     * back as it was then. The view model's own work waits here for the test, one letter behind.
     */
    @Test
    fun lettersTypedFasterThanThePageFollowsAreKeptInOrder() {
        val main = StandardTestDispatcher()
        Dispatchers.setMain(main)
        try {
            show()
            compose.waitUntil {
                main.scheduler.runCurrent()
                compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty()
            }
            listOf("Name", "Stream address", "Website (optional)").forEach { label ->
                field(label).performClick()
                val insert =
                    checkNotNull(
                        field(label)
                            .fetchSemanticsNode()
                            .config[SemanticsActions.InsertTextAtCursor]
                            .action,
                    )
                "Harbour Jazz"
                    .forEach { letter ->
                        main.scheduler.runCurrent()
                        compose.runOnUiThread { insert(AnnotatedString(letter.toString())) }
                        compose.waitForIdle()
                    }
                main.scheduler.runCurrent()
                compose.waitForIdle()
                assertEquals(
                    "Harbour Jazz",
                    field(label).fetchSemanticsNode().config[SemanticsProperties.EditableText].text,
                )
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    /** From this device, a row of the logo's group, opens the photo picker for an image. */
    @Test
    fun fromThisDeviceOpensThePhotoPicker() {
        show()

        tappable("From this device").performScrollTo().performClick()

        val picker = checkNotNull(shadowOf(compose.activity).nextStartedActivityForResult).intent
        assertEquals(MediaStore.ACTION_PICK_IMAGES, picker.action)
        assertEquals("image/*", picker.type)
    }

    /** A web address as the logo: the card shows it, and Remove logo takes it away. */
    @Test
    fun aWebLogoShowsInTheCardWithRemove() {
        show(Destination.StationForm(withAWebLogo()))

        compose.onNodeWithText("https://jazz.example/logo.png").assertIsDisplayed()
        compose.assertAccessible()
        compose.onNodeWithContentDescription("Remove logo").performClick()

        compose.onNodeWithText("https://jazz.example/logo.png").assertDoesNotExist()
        compose.onNodeWithText("Shown in lists and on \"Now playing\".").assertIsDisplayed()
    }

    /**
     * From the web opens its window: the title, a heading, and the field, empty. Use checks the
     * address, and says what is wrong under the field, read with it, until the text changes; an
     * address it accepts becomes the logo, in its canonical form, in place of an image from the
     * device, and the card shows it.
     */
    @Test
    fun fromTheWebTakesAnAddressAndChecksIt() {
        show(Destination.StationForm(withAnImage()))

        openFromTheWeb()

        compose.onNodeWithText("Logo from the web").assert(isHeading())
        windowField().assert(hasText("Logo address"))
        windowButton("Use").performClick()
        windowField().assert(hasText("Enter an address that starts with http:// or https://."))
        windowField().performTextInput("logo.png")
        compose.onNodeWithText("Enter an address", substring = true).assertDoesNotExist()
        windowButton("Use").performClick()
        windowField().assert(hasText("Enter an address that starts with http:// or https://."))
        compose.assertAccessible()

        windowField().performTextReplacement("HTTPS://Jazz.example/logo.png")
        compose.onNodeWithText("Enter an address", substring = true).assertDoesNotExist()
        windowButton("Use").performClick()

        compose.onNode(isDialog()).assertDoesNotExist()
        compose.onNodeWithText("https://jazz.example/logo.png").assertIsDisplayed()
        compose.onNodeWithText("Image from this device").assertDoesNotExist()
        save("Save")
        compose.waitForIdle()
        assertEquals("https://jazz.example/logo.png", savedFavicon())
    }

    /** The window opens with the logo's address in it; Cancel leaves the logo as it was. */
    @Test
    fun fromTheWebShowsTheAddressAndCancelKeepsIt() {
        show(Destination.StationForm(withAWebLogo()))

        openFromTheWeb()
        windowField().assert(hasText("https://jazz.example/logo.png"))
        windowField().performTextReplacement("https://other.example/logo.png")
        windowButton("Cancel").performClick()

        compose.onNode(isDialog()).assertDoesNotExist()
        compose.onNodeWithText("https://jazz.example/logo.png").assertIsDisplayed()
    }

    @Test
    fun isAccessibleInDark() {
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
    fun fromTheWebIsAccessibleAtLargeText() {
        show()
        openFromTheWeb()
        compose.assertAccessible()
    }

    /** A station loaded, so that the fields hold left-to-right text in a right-to-left page. */
    @Test
    @Config(qualifiers = "+ldrtl")
    fun aStationIsAccessibleRightToLeft() {
        show(Destination.StationForm(withAWebLogo()))
        compose.assertAccessible()
    }

    @Test
    fun saveWithoutTheRequiredFieldsSaysWhatIsMissing() {
        show()

        save()

        compose.onNodeWithText("Enter a name.").assertIsDisplayed()
        compose
            .onNodeWithText("Enter an address that starts with http:// or https://.")
            .assertIsDisplayed()
        assertEquals(emptyList<Any>(), navigator.calls)
    }

    /** While the address is tried, Save gives way to "Trying the address", read as it appears. */
    @Test
    fun saveShowsTheAddressBeingTried() {
        compose.showComponents {
            StationFormScreen(
                viewModel {
                    StationFormViewModel(
                        null,
                        graph.ownStations,
                        StreamCheck { awaitCancellation() },
                    )
                },
                Destination.StationForm(),
                navigator,
            )
        }
        field("Name").performTextInput("Harbour Jazz")
        field("Stream address").performTextInput("https://jazz.example/live")

        save()

        compose
            .onNodeWithText("Trying the address")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion))
        tappable("Save station").assertDoesNotExist()
    }

    /** The page closes, and Add a station under it, which it was opened from, with it. */
    @Test
    fun aStationThatPlaysIsSavedAndThePageClosesWithAddAStation() {
        show()
        field("Name").performTextInput("Harbour Jazz")
        field("Stream address").performTextInput("https://jazz.example/live")

        save()
        compose.waitForIdle()

        assertEquals(listOf<Any>(RecordingNavigator.BACK, RecordingNavigator.BACK), navigator.calls)
        assertEquals(
            "Harbour Jazz",
            runBlocking { graph.ownStations.stations.first() }.single().name,
        )
    }

    @Test
    fun anAddressThatDoesNotPlayIsAskedAbout() {
        graph.playable["https://jazz.example/live"] = false
        show()
        field("Name").performTextInput("Harbour Jazz")
        field("Stream address").performTextInput("https://jazz.example/live")

        save()

        compose.onNodeWithText("Could not play this address").assert(isHeading())
        compose
            .onNodeWithText("It may be off the air, or the address may be wrong.")
            .assertIsDisplayed()
        compose.onNode(hasClickAction() and hasText("Edit")).assertIsDisplayed()
        compose.onNode(hasClickAction() and hasText("Save anyway")).performClick()
        compose.waitForIdle()

        assertEquals(listOf<Any>(RecordingNavigator.BACK, RecordingNavigator.BACK), navigator.calls)
    }

    /** The form of a station to edit, opened from Sources, closes alone. */
    @Test
    fun aStationEditedIsSavedAndOnlyItsPageCloses() {
        val id = runBlocking {
            graph.ownStations.add("Harbour Jazz", "https://jazz.example/live", "", "")
        }
        show(Destination.StationForm(id))
        field("Name").performTextReplacement("Harbour Jazz FM")

        save("Save")
        compose.waitForIdle()

        assertEquals(listOf<Any>(RecordingNavigator.BACK), navigator.calls)
    }

    @Test
    fun editingShowsTheStationUnderItsOwnTitle() {
        val id = runBlocking {
            graph.ownStations.add(
                "Harbour Jazz",
                "https://jazz.example/live",
                "",
                "https://jazz.example",
            )
        }
        show(Destination.StationForm(id))

        compose.onNodeWithText("Edit station").assert(isHeading())
        compose.onNodeWithText("Harbour Jazz").assertIsDisplayed()
        compose.onNodeWithText("https://jazz.example/live").assertIsDisplayed()
    }

    /**
     * After Android ended the app in the background, or a rotation, the form comes back as it was:
     * what was typed, the image chosen, and From the web's window with what was typed in it.
     */
    @Test
    fun theFormAndTheWindowComeBack() {
        val id = withAnImage()
        var saved = SavedStateHandle()
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            RadioHzTheme(mode = Mode.Light) {
                CompositionLocalProvider(LocalSnackbarHostState provides SnackbarHostState()) {
                    Surface {
                        StationFormScreen(
                            // A new view model on each restore, from the saved state, as after
                            // the end of the process.
                            remember {
                                saved = throughAParcel(saved)
                                StationFormViewModel(
                                    id,
                                    graph.ownStations,
                                    graph.streamCheck,
                                    saved,
                                )
                            },
                            Destination.StationForm(id),
                            navigator,
                        )
                    }
                }
            }
        }
        field("Harbour Jazz").performTextReplacement("Harbour Jazz FM")
        openFromTheWeb()
        windowField().performTextReplacement("https://jazz.example/lo")

        restoration.emulateSavedInstanceStateRestore()

        windowField().assert(hasText("https://jazz.example/lo"))
        windowButton("Cancel").performClick()
        field("Harbour Jazz FM").assertIsDisplayed()
        compose.onNodeWithText("Image from this device").assertIsDisplayed()
    }
}

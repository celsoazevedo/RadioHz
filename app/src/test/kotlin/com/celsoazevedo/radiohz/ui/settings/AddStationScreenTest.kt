package com.celsoazevedo.radiohz.ui.settings

import android.app.Application
import android.content.Intent
import android.text.Spanned
import android.text.style.ClickableSpan
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performFirstLinkClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.screenReaderStops
import com.celsoazevedo.radiohz.testing.serviceInfo
import com.celsoazevedo.radiohz.testing.useKeyboard
import com.celsoazevedo.radiohz.ui.components.RecordedMenuActions
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Add a station, the page (docs/features/settings-and-menu.md, add a station): what it shows, how a
 * screen reader and the keyboard go through it, and what each of its two ways and its note's link
 * does.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class AddStationScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph()

    private val navigator = RecordingNavigator()

    private val menu = RecordedMenuActions()

    private fun show(style: SchemeStyle = SchemeStyle.Light) {
        compose.showSettingsPage(
            graph,
            Destination.AddStation,
            navigator,
            style = style,
            menu = menu.actions,
        )
    }

    private fun row(text: String) = compose.onNode(hasClickAction() and hasText(text))

    @Test
    fun showsItsTwoWaysAndTheSuggestion() {
        show()

        compose.onNodeWithText("Add a station").assert(isHeading())
        compose.onNodeWithText("Find it in online radio directories.").assertExists()
        compose
            .onNodeWithText("Add it with its stream address, the link that plays the station.")
            .assertExists()
        compose.onNodeWithText(NOTE).assertExists()
    }

    /** Back, the title as a heading, each way one item that says what a tap does, the note. */
    @Test
    fun readsInOrder() {
        show()

        assertEquals(
            listOf(
                "Back [button] {click}",
                "Add a station [heading]",
                "Search the directory, Find it in online radio directories. {click: Open}",
                "Enter its address, Add it with its stream address, the link that plays the " +
                    "station. {click: Open}",
                "$NOTE {link: $LINK}",
            ),
            compose.screenReaderStops(),
        )
    }

    @Test
    fun isAccessible() {
        show()

        compose.assertAccessible()
    }

    @Test
    fun isAccessibleInPureBlack() {
        show(SchemeStyle.Black)

        compose.assertAccessible()
    }

    @Test
    @Config(fontScale = 2f)
    fun isAccessibleAtLargeText() {
        show()

        compose.assertAccessible()
    }

    @Test
    fun searchTheDirectoryAsksTheFrameForTheSearch() {
        show()

        row("Search the directory").performClick()

        assertEquals(listOf("search directory"), menu.calls)
        assertEquals(emptyList<Any>(), navigator.calls)
    }

    @Test
    fun enterItsAddressOpensTheFormOfAStationToAdd() {
        show()

        row("Enter its address").performClick()

        assertEquals(listOf<Any>(Destination.StationForm()), navigator.calls)
        assertEquals(emptyList<String>(), menu.calls)
    }

    @Test
    fun backGoesBack() {
        show()

        compose.onNodeWithContentDescription("Back").performClick()

        assertEquals(listOf<Any>(RecordingNavigator.BACK), navigator.calls)
    }

    /** The note's last words are a link that opens Radio Browser's page for adding a station. */
    @Test
    fun theLinkOpensRadioBrowsersAddPage() {
        show()

        compose.onNodeWithText(NOTE).performFirstLinkClick()

        assertEquals("https://www.radio-browser.info/add", openedPage())
        assertEquals(emptyList<Any>(), navigator.calls)
        assertEquals(emptyList<String>(), menu.calls)
    }

    /**
     * A touch 10 dp under the link's line, outside its words, still opens it: the link keeps a
     * touch target of 48 dp around its line.
     */
    @Test
    fun aTouchJustUnderTheLinkOpensIt() {
        show()

        val link =
            compose
                .onNode(
                    SemanticsMatcher.keyIsDefined(SemanticsProperties.LinkTestMarker),
                    useUnmergedTree = true,
                )
                .fetchSemanticsNode()
                .boundsInRoot
        val under = with(compose.density) { 10.dp.toPx() }
        compose.onRoot().performTouchInput { click(Offset(link.center.x, link.bottom + under)) }

        assertEquals("https://www.radio-browser.info/add", openedPage())
    }

    /** On a device with no browser, the link says so in the snackbar. */
    @Test
    fun theLinkOnADeviceWithNoBrowserSaysSo() {
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).checkActivities(true)
        show()

        compose.onNodeWithText(NOTE).performFirstLinkClick()

        compose.onNodeWithText("This device has no app for opening web pages").assertIsDisplayed()
        assertEquals(emptyList<Any>(), navigator.calls)
    }

    /**
     * Accessibility services get the note with its link as a link: a clickable span over the link's
     * words alone, which TalkBack offers from the note (Compose gives them no node for the link
     * itself).
     */
    @Test
    fun theLinkReadsAsALink() {
        show()

        val spanned = compose.onNodeWithText(NOTE).serviceInfo().text as Spanned
        val spans = spanned.getSpans(0, spanned.length, ClickableSpan::class.java)
        assertEquals(1, spans.size)
        assertEquals(
            "add them to Radio Browser",
            spanned.substring(spanned.getSpanStart(spans[0]), spanned.getSpanEnd(spans[0])),
        )
    }

    /**
     * Tab goes from Back down the two ways, then the note's link, and round again; Enter does what
     * a tap does.
     */
    @Test
    fun theKeyboardReachesEachWayInOrderAndEnterChoosesIt() {
        show()
        compose.useKeyboard()

        val reached =
            List(4) {
                compose.onRoot().performKeyInput { pressKey(Key.Tab) }
                focusedLabel()
            }
        assertEquals(
            listOf("Search the directory", "Enter its address", "link: $LINK", "Back"),
            reached,
        )

        row("Enter its address").requestFocus()
        row("Enter its address").performKeyInput { pressKey(Key.Enter) }
        assertEquals(listOf<Any>(Destination.StationForm()), navigator.calls)
    }

    /** Enter on the note's link, reached with Tab, opens Radio Browser's add page. */
    @Test
    fun enterOnTheLinkOpensRadioBrowsersAddPage() {
        show()
        compose.useKeyboard()

        repeat(3) { compose.onRoot().performKeyInput { pressKey(Key.Tab) } }
        assertEquals("link: $LINK", focusedLabel())
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.Enter) }

        assertEquals("https://www.radio-browser.info/add", openedPage())
    }

    /**
     * The focused node's label: for a link in a text, "link: " and its words; otherwise its
     * description, or the first of its texts.
     */
    private fun focusedLabel(): String {
        val node = compose.onNode(isFocused()).fetchSemanticsNode()
        if (node.config.contains(SemanticsProperties.LinkTestMarker)) {
            val text = node.parent!!.config[SemanticsProperties.Text].single()
            val link = text.getLinkAnnotations(0, text.length).single()
            return "link: " + text.text.substring(link.start, link.end)
        }
        return node.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
            ?: node.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text
            ?: error("The focused node has no label")
    }

    /** The web page the app last asked the browser to open. */
    private fun openedPage(): String? {
        val intent =
            shadowOf(ApplicationProvider.getApplicationContext<Application>()).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, intent.action)
        return intent.dataString
    }

    private companion object {
        const val NOTE =
            "Stations you add are saved only on this device. To help others find them, add " +
                "them to Radio Browser."
        const val LINK = "add them to Radio Browser"
    }
}

package com.celsoazevedo.radiohz.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.BufferBeforePlaying
import com.celsoazevedo.radiohz.data.model.KeepTrying
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Each state and action of Settings › Playback (docs/features/settings-and-menu.md, playback):
 * Buffer before playing and Keep trying for, each a row with its value opening the shared window of
 * its choices, each choice applying at once; and Settings' row that opens the page.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class PlaybackScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph().withSampleData()

    private val navigator = RecordingNavigator()

    private fun show(style: SchemeStyle = SchemeStyle.Light) =
        compose.showSettingsPage(graph, Destination.Playback, navigator, style = style)

    /** The row named [name], which says its value under it. */
    private fun row(name: String) = compose.onNode(hasClickAction() and hasText(name))

    /** The choice [text] in the window open, a radio button. */
    private fun choice(text: String) =
        compose.onNode(hasText(text) and isSelectable() and hasAnyAncestor(isDialog()))

    private fun inWindow(text: String) =
        compose.onNode(hasText(text) and hasAnyAncestor(isDialog()))

    @Test
    fun showsEachSettingWithItsValue() {
        show()

        compose.onNodeWithText("Playback").assert(isHeading())
        row("Buffer before playing").assert(hasText("Standard")).assertIsDisplayed()
        row("Keep trying for").assert(hasText("2 minutes")).assertIsDisplayed()
        compose.assertAccessible()
    }

    /** Settings' General group opens the page, its row saying what the page is for. */
    @Test
    fun settingsRowOpensThePage() {
        compose.showSettingsPage(graph, navigator = navigator)

        row("Playback").assert(hasText("Buffering and reconnecting")).performClick()

        assertEquals(listOf<Any>(Destination.Playback), navigator.calls)
    }

    /**
     * Buffer before playing opens its window: what the setting does over the choices, each with its
     * upside and downside; a choice applies at once and closes the window.
     */
    @Test
    fun bufferBeforePlayingOffersItsThreeChoicesWithWhatEachMeans() {
        show()

        row("Buffer before playing").performClick()
        compose.onNode(hasText("Buffer before playing") and isHeading()).assertIsDisplayed()
        inWindow(NOTE).assertIsDisplayed()
        choice("Standard").assertIsSelected()
        listOf(
                "Shorter" to "Starts quickest, but may cut out on a weak connection.",
                "Standard" to "Starts quickly and rarely cuts out.",
                "Longer" to "Takes a few seconds longer to start, but cuts out least.",
            )
            .forEach { (name, detail) -> choice(name).assert(hasText(detail)) }
        compose.assertAccessible()

        choice("Longer").performClick()

        compose.onNode(isDialog()).assertDoesNotExist()
        assertEquals(BufferBeforePlaying.Longer, graph.settings.settings.value.bufferBeforePlaying)
        row("Buffer before playing").assert(hasText("Longer"))
    }

    @Test
    fun keepTryingForOffersItsThreeChoices() {
        show()

        row("Keep trying for").performClick()
        inWindow("If a station stops, how long to keep reconnecting before giving up.")
            .assertIsDisplayed()
        choice("2 minutes").assertIsSelected()
        choice("10 minutes").assertIsDisplayed()
        choice("Until you stop it")
            .assert(
                hasText(
                    "After 2 minutes, it tries only while the device is awake, to save battery.",
                ),
            )
        compose.assertAccessible()

        choice("Until you stop it").performClick()

        compose.onNode(isDialog()).assertDoesNotExist()
        assertEquals(KeepTrying.UntilStopped, graph.settings.settings.value.keepTrying)
        row("Keep trying for").assert(hasText("Until you stop it"))
    }

    /** A choice already stored shows as the page opens, and as the selected one in its window. */
    @Test
    fun showsTheStoredChoices() {
        graph.settings.settings.value =
            graph.settings.settings.value.copy(
                bufferBeforePlaying = BufferBeforePlaying.Shorter,
                keepTrying = KeepTrying.TenMinutes,
            )
        show(SchemeStyle.Dark)

        row("Buffer before playing").assert(hasText("Shorter"))
        row("Keep trying for").assert(hasText("10 minutes")).performClick()
        choice("10 minutes").assertIsSelected()
        compose.assertAccessible()
    }

    @Test
    fun backReturns() {
        show()

        compose.onNodeWithContentDescription("Back").performClick()

        assertEquals(listOf(RecordingNavigator.BACK), navigator.calls)
    }

    private companion object {
        const val NOTE =
            "How much of a station is loaded before it plays. More takes longer to start, " +
                "but cuts out less when the connection is weak or changes."
    }
}

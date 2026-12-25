package com.celsoazevedo.radiohz.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.SettingsRepository
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.playback.cast.FakeCastOutput
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.testing.assertNoWordBroken
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Settings › Cast (docs/features/settings-and-menu.md, cast): Play through this device, with what
 * it does in full, what is true of DLNA, and Settings' row that opens the page.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class CastScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph().withSampleData()

    private val navigator = RecordingNavigator()

    private fun show(style: SchemeStyle = SchemeStyle.Light) =
        compose.showSettingsPage(graph, Destination.Cast, navigator, style = style)

    private fun throughPhone() =
        compose.onNode(isToggleable() and hasText("Play through this device"))

    @Test
    fun showsTheSwitchWithWhatItDoesAndWhatIsTrueOfDlna() {
        show()

        compose.onNodeWithText("Cast").assert(isHeading())
        throughPhone().assertIsOff().assert(hasText(EXPLAINED))
        compose.onNodeWithText("DLNA").assert(isHeading())
        compose.onNodeWithText("Connections are not encrypted").assertIsDisplayed()
        compose.assertAccessible()
    }

    @Test
    fun theSwitchAppliesAtOnce() {
        show(SchemeStyle.Dark)

        throughPhone().performClick()

        throughPhone().assertIsOn()
        assertTrue(graph.settings.settings.value.castThroughPhone)
        compose.assertAccessible()
    }

    /** A recording made while casting is of what this device receives: switched off, it ends. */
    @Test
    fun switchingItOffAsksFirstOnlyWhenARecordingWouldEnd() {
        val cast = FakeCastOutput()
        graph.player.cast = cast
        graph.player.state.value = SampleData.recording
        graph.settings.settings.value = graph.settings.settings.value.copy(castThroughPhone = true)
        show()
        throughPhone().performClick()
        throughPhone().assertIsOff()
        throughPhone().performClick()

        cast.choose(FakeCastOutput.TELEVISION)
        throughPhone().performClick()
        compose.onNodeWithText("Stop the recording?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        throughPhone().assertIsOn()

        throughPhone().performClick()
        compose.onNodeWithText("Turn off").performClick()
        throughPhone().assertIsOff()
    }

    /** A write that fails says so, and the switch stays as it was. */
    @Test
    fun aChangeThatCannotBeWrittenSaysSo() {
        val failing =
            object : SettingsRepository by graph.settings {
                override suspend fun update(transform: (Settings) -> Settings) =
                    throw IOException("No space left")
            }
        compose.showComponents {
            CastScreen(viewModel { CastViewModel(failing, graph.player) }, navigator)
        }

        throughPhone().performClick()

        compose.onNodeWithText("Could not make the change. Please try again.").assertIsDisplayed()
        throughPhone().assertIsOff()
    }

    @Test
    fun settingsRowOpensThePage() {
        compose.showSettingsPage(graph, navigator = navigator)

        compose
            .onNode(hasClickAction() and hasText("Cast"))
            .assert(hasText("Playing on other devices"))
            .performScrollTo()
            .performClick()

        assertEquals(listOf<Any>(Destination.Cast), navigator.calls)
    }

    @Test
    fun backReturns() {
        show()

        compose.onNodeWithContentDescription("Back").performClick()

        assertEquals(listOf(RecordingNavigator.BACK), navigator.calls)
    }

    @Test
    @Config(qualifiers = "en-rGB-w360dp-h640dp-xhdpi", fontScale = 2f)
    fun largeTextIsWhole() {
        show()

        compose.assertNoTextCutOff()
        compose.assertNoWordBroken()
    }

    private companion object {
        const val EXPLAINED =
            "When off, the device you cast to plays the station directly from the internet. When " +
                "on, this device receives the station, converts it and sends it on. Use it for " +
                "stations the other device cannot play, or when this device uses a VPN, which " +
                "the other device does not share. It uses more battery."
    }
}

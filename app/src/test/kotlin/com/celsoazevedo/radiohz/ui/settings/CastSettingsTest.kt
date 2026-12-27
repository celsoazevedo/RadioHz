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
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.SettingsRepository
import com.celsoazevedo.radiohz.data.model.CastFormat
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.playback.cast.FakeCastOutput
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.testing.assertNoWordBroken
import com.celsoazevedo.radiohz.ui.components.DeleteHistoryViewModel
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Settings' Cast section (docs/features/settings-and-menu.md, cast): Play through this device, and
 * the audio format and bitrate it sends while it is on.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class CastSettingsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph().withSampleData()

    private val navigator = RecordingNavigator()

    private fun show(style: SchemeStyle = SchemeStyle.Light) =
        compose.showSettingsPage(graph, navigator = navigator, style = style)

    private fun throughPhone() =
        compose.onNode(isToggleable() and hasText("Play through this device")).performScrollTo()

    private fun row(name: String) = compose.onNode(hasClickAction() and hasText(name))

    @Test
    fun showsTheSwitchWithWhatItDoes() {
        show()

        compose.onNode(isHeading() and hasText("Cast")).performScrollTo().assertIsDisplayed()
        throughPhone().assertIsOff().assert(hasText(DETAIL))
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

    /**
     * What is sent shows while the switch is on, and the bitrate for a format that has one, each
     * format its own.
     */
    @Test
    fun whatIsSentIsChosenWhileTheSwitchIsOn() {
        show()
        row("Audio format").assertDoesNotExist()

        throughPhone().performClick()
        row("Bitrate").assertDoesNotExist()
        row("Audio format").performScrollTo().assert(hasText("Automatic")).performClick()
        compose.assertAccessible()
        compose.onNodeWithText("Opus").performClick()
        row("Audio format").assert(hasText("Opus"))
        assertEquals(CastFormat.Opus, graph.settings.settings.value.castFormat)

        row("Bitrate").performScrollTo().assert(hasText("160 kbps")).performClick()
        compose.onNodeWithText("256 kbps").performClick()
        row("Bitrate").assert(hasText("256 kbps"))
        assertEquals(256, graph.settings.settings.value.castOpusBitrate)

        // AAC has its own bitrate, and Opus keeps the one chosen for it.
        row("Audio format").performScrollTo().performClick()
        compose.onNodeWithText("AAC").performClick()
        row("Bitrate").performScrollTo().assert(hasText("256 kbps")).performClick()
        compose.onNodeWithText("320 kbps").performClick()
        row("Bitrate").assert(hasText("320 kbps"))
        assertEquals(320, graph.settings.settings.value.castAacBitrate)
        row("Audio format").performScrollTo().performClick()
        compose.onNodeWithText("Opus").performClick()
        row("Bitrate").performScrollTo().assert(hasText("256 kbps"))

        row("Audio format").performScrollTo().performClick()
        compose.onNodeWithText("FLAC").performClick()
        row("Bitrate").assertDoesNotExist()
        compose.assertAccessible()

        throughPhone().performClick()
        row("Audio format").assertDoesNotExist()
    }

    /**
     * Switched off while recording, the recording goes on through this device: nothing is asked.
     */
    @Test
    fun switchingItOffWhileRecordingAsksNothing() {
        val cast = FakeCastOutput()
        graph.player.cast = cast
        graph.player.state.value = SampleData.recording
        graph.settings.settings.value = graph.settings.settings.value.copy(castThroughPhone = true)
        cast.choose(FakeCastOutput.TELEVISION)
        show()

        throughPhone().performClick()

        compose.onNodeWithText("Stop the recording?").assertDoesNotExist()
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
        compose.showComponents(player = graph.player) {
            val model = viewModel {
                SettingsViewModel(
                    failing,
                    graph.favourites,
                    graph.cache,
                    graph.icecast,
                    graph.backup,
                    graph.recordings,
                    graph.player,
                )
            }
            val deleteHistory = viewModel {
                DeleteHistoryViewModel(graph.history, graph.recordings, graph.player)
            }
            SettingsScreen(model, deleteHistory, navigator)
        }

        throughPhone().performClick()

        compose.onNodeWithText("Could not make the change. Please try again.").assertIsDisplayed()
        throughPhone().assertIsOff()
    }

    @Test
    @Config(qualifiers = "en-rGB-w360dp-h640dp-xhdpi", fontScale = 2f)
    fun largeTextIsWhole() {
        graph.settings.settings.value = Settings(castThroughPhone = true)
        show()

        compose.assertNoTextCutOff()
        compose.assertNoWordBroken()
    }

    private companion object {
        const val DETAIL =
            "For stations the device you cast to cannot play. Always used while recording. Uses " +
                "more battery."
    }
}

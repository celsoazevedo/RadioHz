package com.celsoazevedo.radiohz.ui.settings

import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.CastFormat
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.testing.PHONE_SYSTEM_BARS
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.SystemBars
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.testing.assertNoWordBroken
import com.celsoazevedo.radiohz.testing.assertScrollsClear
import com.celsoazevedo.radiohz.testing.laidOutAgain
import com.celsoazevedo.radiohz.testing.setContentUnder
import com.celsoazevedo.radiohz.testing.textLayouts
import com.celsoazevedo.radiohz.ui.FrameTags
import com.celsoazevedo.radiohz.ui.RadioHzApp
import com.celsoazevedo.radiohz.ui.navigation.Destination
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The Settings page and its questions, and Settings › Recording options and Settings › Cast options
 * and their windows, on the windows where room runs short (docs/features/settings-and-menu.md,
 * window sizes): beside the Now playing pane, the narrowest window with the pane; a phone 320 dp
 * wide, at 100% and 200% text; a phone held sideways; and in the pseudo-locales, long accented text
 * and right to left. In the whole frame, with something playing, no text is cut off, no text in a
 * window stops at a line limit, no word is broken, and the page keeps clear of its header and the
 * bars where it scrolls. The page alone, in the room the frame gives it, also passes the
 * accessibility checks.
 */
@RunWith(AndroidJUnit4::class)
class SettingsPageWindowsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph().withSampleData()

    @Test
    @Config(qualifiers = "en-rGB-w1200dp-h800dp-xhdpi")
    fun besideTheNowPlayingPane() {
        showTheApp()
        compose.onNode(hasTestTag(FrameTags.PANE)).assertExists()
        checkThePageAndItsQuestions(scrolls = false)
        checkRecordingOptions(scrolls = false)
        checkCastOptions()
    }

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp-xhdpi")
    fun onANarrowPhone() {
        showTheApp()
        checkThePageAndItsQuestions(scrolls = true)
        // Recording options fits this window whole: nothing on it scrolls.
        checkRecordingOptions(scrolls = false)
        checkCastOptions()
    }

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp-xhdpi", fontScale = 2f)
    fun onANarrowPhoneWithLargeText() {
        showTheApp()
        checkThePageAndItsQuestions(scrolls = true)
        checkRecordingOptions(scrolls = true)
        checkCastOptions()
    }

    /** Gesture navigation's bar stays at the bottom of a phone held sideways. */
    @Test
    @Config(qualifiers = "en-rGB-w891dp-h411dp-xhdpi")
    fun onAPhoneHeldSideways() {
        showTheApp(SystemBars(statusBar = 24.dp, navigationBar = 24.dp))
        checkThePageAndItsQuestions(scrolls = true)
        checkRecordingOptions(scrolls = true)
        checkCastOptions()
    }

    @Test
    @Config(qualifiers = "en-rXA-w360dp-h640dp-xhdpi")
    fun inLongAccentedText() {
        showTheApp()
        checkThePageAndItsQuestions(scrolls = true)
        // Recording options fits this window whole: nothing on it scrolls.
        checkRecordingOptions(scrolls = false)
        checkCastOptions()
    }

    @Test
    @Config(qualifiers = "ar-rXB-w360dp-h640dp-xhdpi")
    fun rightToLeft() {
        showTheApp()
        checkThePageAndItsQuestions(scrolls = true)
        // Recording options fits this window whole: nothing on it scrolls.
        checkRecordingOptions(scrolls = false)
        checkCastOptions()
    }

    @Test
    @Config(qualifiers = "en-rGB-w1200dp-h800dp-xhdpi")
    fun isAccessibleInTheWholeFrame() {
        accessible = true
        showTheApp()
        checkThePageAndItsQuestions(scrolls = false)
        checkRecordingOptions(scrolls = false)
        checkCastOptions()
    }

    /** The page as wide as the frame leaves it beside the pane at 1,200 dp. */
    @Test
    @Config(qualifiers = "en-rGB-w712dp-h800dp-xhdpi")
    fun aloneBesideThePaneIsAccessible() = checkThePageAlone()

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp-xhdpi")
    fun aloneOnANarrowPhoneIsAccessible() = checkThePageAlone()

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp-xhdpi", fontScale = 2f)
    fun aloneOnANarrowPhoneWithLargeTextIsAccessible() = checkThePageAlone()

    @Test
    @Config(qualifiers = "en-rGB-w891dp-h411dp-xhdpi")
    fun aloneOnAPhoneHeldSidewaysIsAccessible() = checkThePageAlone()

    @Test
    @Config(qualifiers = "en-rXA-w360dp-h640dp-xhdpi")
    fun aloneInLongAccentedTextIsAccessible() = checkThePageAlone()

    @Test
    // At xxhdpi: at xhdpi the framework reads the Delete history window's choices, thin text on the
    // group's colour, in a pale grey of their edges (docs/testing.md, the app's own accessibility
    // assertions).
    @Config(qualifiers = "ar-rXB-w360dp-h640dp-xxhdpi")
    fun aloneRightToLeftIsAccessible() = checkThePageAlone()

    @Test
    @Config(qualifiers = "en-rGB-w712dp-h800dp-xhdpi")
    fun recordingOptionsAloneBesideThePaneIsAccessible() = checkRecordingOptionsAlone()

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp-xhdpi", fontScale = 2f)
    fun recordingOptionsAloneOnANarrowPhoneWithLargeTextIsAccessible() =
        checkRecordingOptionsAlone()

    @Test
    @Config(qualifiers = "ar-rXB-w360dp-h640dp-xxhdpi")
    fun recordingOptionsAloneRightToLeftIsAccessible() = checkRecordingOptionsAlone()

    @Test
    @Config(qualifiers = "en-rGB-w712dp-h800dp-xhdpi")
    fun castOptionsAloneBesideThePaneIsAccessible() = checkCastOptionsAlone()

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp-xhdpi", fontScale = 2f)
    fun castOptionsAloneOnANarrowPhoneWithLargeTextIsAccessible() = checkCastOptionsAlone()

    @Test
    @Config(qualifiers = "ar-rXB-w360dp-h640dp-xxhdpi")
    fun castOptionsAloneRightToLeftIsAccessible() = checkCastOptionsAlone()

    private var bars = PHONE_SYSTEM_BARS

    /** Whether each state is also given the accessibility checks. */
    private var accessible = false

    /** Plays a station, shows the app under [bars] and opens Settings from the app menu. */
    private fun showTheApp(bars: SystemBars = PHONE_SYSTEM_BARS) {
        this.bars = bars
        graph.player.state.value = SampleData.playing
        graph.logoStore.usedBytes.value = 12_300_000
        compose.setContentUnder(bars) { RadioHzApp(graph) }
        compose
            .onAllNodesWithContentDescription(text(R.string.more_options))
            .onFirst()
            .performClick()
        compose.onNode(hasText(text(R.string.menu_settings)) and hasClickAction()).performClick()
        compose.waitForIdle()
        compose.onNode(hasTestTag(Destination.Settings.toString())).assertExists()
    }

    private fun checkThePageAlone() {
        accessible = true
        graph.logoStore.usedBytes.value = 12_300_000
        compose.showSettingsPage(graph)
        checkThePageAndItsQuestions(scrolls = false)
    }

    private fun checkRecordingOptionsAlone() {
        accessible = true
        compose.showSettingsPage(graph, Destination.RecordingOptions)
        checkRecordingOptionsAndItsWindows(scrolls = false, page = Destination.RecordingOptions)
    }

    /** Opens Recording options from Settings, in the whole frame, and checks it and its windows. */
    private fun checkRecordingOptions(scrolls: Boolean) {
        item(R.string.settings_recording_options).performClick()
        compose.waitForIdle()
        compose.onNode(hasTestTag(Destination.RecordingOptions.toString())).assertExists()
        checkRecordingOptionsAndItsWindows(scrolls, Destination.RecordingOptions)
    }

    private fun checkRecordingOptionsAndItsWindows(scrolls: Boolean, page: Destination) {
        check("Recording options", scrolls, page)

        item(R.string.settings_recording_place).performClick()
        check("the Save recordings to window")
        cancel()

        item(R.string.settings_recording_limit).performClick()
        check("the Recording limit window")
        cancel()

        item(R.string.settings_recording_format).performClick()
        check("the Recording format window")
        cancel()

        item(R.string.settings_converted_format).performClick()
        check("the Converted format window")
        cancel()

        if (problems.isNotEmpty()) throw AssertionError(problems.joinToString("\n"))
    }

    private fun checkCastOptionsAlone() {
        accessible = true
        graph.settings.settings.value = castingThroughThisDevice
        compose.showSettingsPage(graph, Destination.CastOptions)
        checkCastOptionsAndItsWindows()
    }

    /** Opens Cast options from Settings, in the whole frame, and checks it and its windows. */
    private fun checkCastOptions() {
        compose.onNode(hasContentDescription(text(R.string.back))).performClick()
        graph.settings.settings.value = castingThroughThisDevice
        compose.waitForIdle()
        item(R.string.settings_cast_options).performClick()
        compose.waitForIdle()
        compose.onNode(hasTestTag(Destination.CastOptions.toString())).assertExists()
        checkCastOptionsAndItsWindows()
    }

    private fun checkCastOptionsAndItsWindows() {
        check("Cast options", page = Destination.CastOptions)

        item(R.string.cast_format).performClick()
        check("the Audio format window")
        cancel()

        item(R.string.settings_bitrate).performClick()
        check("the Bitrate window")
        cancel()

        if (problems.isNotEmpty()) throw AssertionError(problems.joinToString("\n"))
    }

    /** With every row of Cast options shown. */
    private val castingThroughThisDevice =
        Settings(castThroughPhone = true, castFormat = CastFormat.Opus)

    private fun text(@StringRes id: Int) = compose.activity.getString(id)

    private fun item(@StringRes id: Int) =
        compose.onNode(hasClickAction() and hasText(text(id))).performScrollTo()

    /** What the page and its questions lack, so that one test reports every state. */
    private val problems = mutableListOf<String>()

    private fun check(
        state: String,
        scrolls: Boolean = false,
        page: Destination = Destination.Settings,
    ) {
        fun check(assertion: () -> Unit) {
            try {
                assertion()
            } catch (e: AssertionError) {
                problems += "On $state: ${e.message}"
            }
        }
        check { compose.assertNoTextCutOff() }
        check { assertWindowTextWhole() }
        check { compose.assertNoWordBroken() }
        if (accessible) check { compose.assertAccessible() }
        if (scrolls) {
            check {
                compose.assertScrollsClear(hasTestTag(page.toString()), bars)
            }
        }
    }

    /**
     * No text in an open window stops at a line limit, even with an ellipsis: a window's text, its
     * choices' details among it, shows whole (docs/design-system.md, text length).
     */
    private fun assertWindowTextWhole() {
        val cut =
            compose
                .onAllNodes(hasAnyAncestor(isDialog()), useUnmergedTree = true)
                .fetchSemanticsNodes()
                .flatMap { textLayouts(it) }
                .filter { laidOutAgain(it).didExceedMaxLines }
                .map { it.layoutInput.text }
        if (cut.isNotEmpty()) throw AssertionError("Stopped at a line limit: $cut")
    }

    private fun checkThePageAndItsQuestions(scrolls: Boolean) {
        check("the page", scrolls)

        item(R.string.settings_start_page).performClick()
        check("the Start page window")
        cancel()

        item(R.string.delete_history).performClick()
        check("the Delete history window")
        cancel()

        item(R.string.settings_delete_recordings).performClick()
        check("the Delete recordings question")
        cancel()

        if (problems.isNotEmpty()) throw AssertionError(problems.joinToString("\n"))
    }

    private fun cancel() {
        compose.onNode(hasText(text(R.string.cancel)) and hasClickAction()).performClick()
        compose.waitForIdle()
    }
}

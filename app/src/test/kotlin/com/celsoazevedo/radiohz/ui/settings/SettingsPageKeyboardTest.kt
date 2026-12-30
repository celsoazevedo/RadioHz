package com.celsoazevedo.radiohz.ui.settings

import android.content.Intent
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.paging.testing.asSnapshot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.CastFormat
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.useKeyboard
import com.celsoazevedo.radiohz.ui.navigation.Destination
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The Settings page with a keyboard (docs/quality.md, accessibility): Tab reaches the back button
 * and every item in the order they show, focus is visible, Enter opens what an item opens, and Tab
 * moves into a question, which Escape and Back close. Recording options too: Tab reaches its rows
 * in order, and Enter opens a row's window; Cast options and Playback the same; and About, where
 * Enter switches the debug log and opens the file picker.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class SettingsPageKeyboardTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph().withSampleData()

    private val navigator = RecordingNavigator()

    private fun show(page: Destination = Destination.Settings) {
        graph.logoStore.usedBytes.value = 12_300_000
        compose.showSettingsPage(graph, page, navigator = navigator)
        compose.useKeyboard()
    }

    private fun item(text: String) = compose.onNode(hasClickAction() and hasText(text))

    /**
     * The label of the focused node that [matcher] also matches: its text, or its description when
     * it has none.
     */
    private fun focused(matcher: SemanticsMatcher = isFocused()): String {
        val node = compose.onNode(isFocused() and matcher).fetchSemanticsNode()
        return node.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text
            ?: node.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
            ?: error("The focused node has no label")
    }

    /**
     * Leaving touch mode puts focus on the back button, the first control from the top; Tab then
     * goes down the items, and from the last back to the first.
     */
    @Test
    fun tabFollowsTheOrderOnScreen() {
        show()

        val reached =
            listOf(focused()) +
                ITEMS.map {
                    compose.onRoot().performKeyInput { pressKey(Key.Tab) }
                    focused()
                }

        assertEquals(ITEMS + ITEMS.first(), reached)
    }

    @Test
    fun onRecordingOptionsTabFollowsTheOrderOnScreenAndEnterOpensAWindow() {
        show(Destination.RecordingOptions)

        val reached =
            listOf(focused()) +
                RECORDING_OPTIONS.map {
                    compose.onRoot().performKeyInput { pressKey(Key.Tab) }
                    focused()
                }
        assertEquals(RECORDING_OPTIONS + RECORDING_OPTIONS.first(), reached)

        item("Converted format").requestFocus()
        item("Converted format").performKeyInput { pressKey(Key.Enter) }
        compose.onNode(hasText("Converted format") and hasAnyAncestor(isDialog())).assertExists()
    }

    @Test
    fun onCastOptionsTabFollowsTheOrderOnScreenAndEnterOpensAWindow() {
        graph.settings.settings.value =
            Settings(castThroughPhone = true, castFormat = CastFormat.Opus)
        show(Destination.CastOptions)

        val reached =
            listOf(focused()) +
                CAST_OPTIONS.map {
                    compose.onRoot().performKeyInput { pressKey(Key.Tab) }
                    focused()
                }
        assertEquals(CAST_OPTIONS + CAST_OPTIONS.first(), reached)

        item("Audio format").requestFocus()
        item("Audio format").performKeyInput { pressKey(Key.Enter) }
        compose.onNode(hasText("Audio format") and hasAnyAncestor(isDialog())).assertExists()
    }

    @Test
    fun onPlaybackTabFollowsTheOrderOnScreenAndEnterOpensAWindow() {
        graph.settings.settings.value = Settings(songArtwork = true)
        show(Destination.Playback)

        val reached =
            listOf(focused()) +
                PLAYBACK.map {
                    compose.onRoot().performKeyInput { pressKey(Key.Tab) }
                    focused()
                }
        assertEquals(PLAYBACK + PLAYBACK.first(), reached)

        item("Keep trying for").requestFocus()
        item("Keep trying for").performKeyInput { pressKey(Key.Enter) }
        compose.onNode(hasText("Until you stop it") and hasAnyAncestor(isDialog())).assertExists()
    }

    @Test
    fun onAboutTabFollowsTheOrderOnScreenAndEnterExportsAndSwitchesTheDebugLogOff() {
        graph.settings.debugLog.value = true
        show(Destination.About)

        val reached =
            listOf(focused()) +
                ABOUT.map {
                    compose.onRoot().performKeyInput { pressKey(Key.Tab) }
                    focused()
                }
        assertEquals(ABOUT + ABOUT.first(), reached)

        item("Export debug log").requestFocus()
        item("Export debug log").performKeyInput { pressKey(Key.Enter) }
        assertEquals(
            Intent.ACTION_CREATE_DOCUMENT,
            shadowOf(compose.activity).nextStartedActivityForResult.intent.action,
        )

        item("Debug log").requestFocus()
        item("Debug log").performKeyInput { pressKey(Key.Enter) }
        item("Export debug log").assertDoesNotExist()
    }

    @Test
    fun focusIsVisible() {
        show()
        val row = item("Delete history")
        val before = row.captureToImage().asAndroidBitmap()

        row.requestFocus()
        compose.waitForIdle()
        val after = row.captureToImage().asAndroidBitmap()

        assertFalse("A focused row looks the same as before", before.sameAs(after))
    }

    @Test
    fun enterOpensWhatAnItemOpens() {
        show()

        item("Appearance").requestFocus()
        item("Appearance").performKeyInput { pressKey(Key.Enter) }
        item("Delete history").requestFocus()
        item("Delete history").performKeyInput { pressKey(Key.Enter) }

        assertEquals(listOf(Destination.Appearance), navigator.calls)
        compose.onNode(hasText("Delete history") and hasAnyAncestor(isDialog())).assertExists()
    }

    @Test
    fun tabMovesIntoAQuestion() {
        show()
        item("Delete history").requestFocus()
        item("Delete history").performKeyInput { pressKey(Key.Enter) }
        val dialog = compose.onNode(isDialog())
        compose.useKeyboard(dialog)

        val reached =
            (1..5).map {
                dialog.performKeyInput { pressKey(Key.Tab) }
                focused(hasAnyAncestor(isDialog()))
            }

        // The first choice has the focus as the window opens; then the other choices, then the
        // buttons: Material's dialog puts its confirming button first for Tab, though it shows it
        // last.
        assertEquals(
            listOf("Tracks", "Recordings", "Delete", "Cancel", "Listening history"),
            reached,
        )
    }

    @Test
    fun escapeClosesAQuestion() {
        show()
        item("Delete history").requestFocus()
        item("Delete history").performKeyInput { pressKey(Key.Enter) }
        compose.onNode(hasText("Delete history") and hasAnyAncestor(isDialog())).assertExists()

        pressInTheDialog(KeyEvent.KEYCODE_ESCAPE)

        compose.onNode(isDialog()).assertDoesNotExist()
        assertEquals(4, runBlocking { graph.history.sessions().asSnapshot().size })
    }

    @Test
    fun backClosesAQuestion() {
        show()
        item("Delete history").requestFocus()
        item("Delete history").performKeyInput { pressKey(Key.Enter) }
        compose.onNode(hasText("Delete history") and hasAnyAncestor(isDialog())).assertExists()

        pressInTheDialog(KeyEvent.KEYCODE_BACK)

        compose.onNode(isDialog()).assertDoesNotExist()
    }

    /**
     * Presses [keyCode] in the open dialog's window, as a keyboard does: through its window, so
     * that the dialog sees a key its content does not use.
     */
    private fun pressInTheDialog(keyCode: Int) {
        val root = compose.onNode(isDialog()).fetchSemanticsNode().root as ViewRootForTest
        val window = root.view.rootView
        compose.runOnUiThread {
            window.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            window.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        }
        compose.waitForIdle()
    }

    private companion object {
        /** The page's controls, in the order they show from the top. */
        val ITEMS =
            listOf(
                "Back",
                "Appearance",
                "Language",
                "Country",
                "Start page",
                "Sources",
                "Playback",
                "History",
                "Keep history",
                "Delete history",
                "Recording",
                "Recording options",
                "Delete recordings",
                "Alarms",
                "Alarms tab",
                "Alarm defaults",
                "Cast",
                "Cast options",
                "Clear cache",
                "Export backup",
                "Import backup",
            )

        /** Cast options' controls, all of them shown, in the order they show from the top. */
        val CAST_OPTIONS = listOf("Back", "Play through this device", "Audio format", "Bitrate")

        /** About's controls with the debug log on, in the order they show from the top. */
        val ABOUT =
            listOf(
                "Back",
                "Source code",
                "Report a problem",
                "Privacy policy",
                "Licence",
                "Debug log",
                "Export debug log",
                "Radio Browser",
                "Icecast directory",
                "Open-source licences",
            )

        /** Playback's controls with Song artwork on, in the order they show from the top. */
        val PLAYBACK =
            listOf(
                "Back",
                "Buffer before playing",
                "Keep trying for",
                "Song artwork",
                "Only on Wi-Fi",
            )

        /** Recording options' controls, in the order they show from the top. */
        val RECORDING_OPTIONS =
            listOf(
                "Back",
                "Keep recordings",
                "Save recordings to",
                "Recording limit",
                "Continue after a pause",
                "Recording format",
                "Converted format",
                "Bitrate",
            )
    }
}

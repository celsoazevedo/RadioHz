package com.celsoazevedo.radiohz.ui.settings

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.DebugLog
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.serviceInfo
import com.celsoazevedo.radiohz.ui.navigation.Destination
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * About's Debug log and Export debug log (docs/features/settings-and-menu.md, about): the switch,
 * the row that shows while it is on, and the file it saves through the system file picker.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class AboutDebugLogTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val folder = TemporaryFolder()

    private val graph = TestAppGraph()

    private val documents = FakeDocuments()

    private val file by lazy { File(folder.root, "debug_log.txt") }

    @After
    fun switchTheLogOff() {
        DebugLog.keep(false, file)
    }

    private fun show() = compose.showSettingsPage(graph, Destination.About, documents = documents)

    private fun row(label: String) = compose.onNode(hasClickAction() and hasText(label))

    private fun exportRow() = row("Export debug log")

    /** The picker answers with [address], or is closed without a document when it is null. */
    private fun answer(address: String?) {
        val picker = shadowOf(compose.activity).nextStartedActivityForResult
        compose.runOnUiThread {
            shadowOf(compose.activity)
                .receiveResult(
                    picker.intent,
                    if (address == null) Activity.RESULT_CANCELED else Activity.RESULT_OK,
                    address?.let { Intent().setData(Uri.parse(it)) },
                )
        }
        compose.waitForIdle()
    }

    /** The switch writes the setting, and Export debug log shows only while it is on. */
    @Test
    fun theSwitchTurnsTheLogOnAndShowsExportDebugLog() {
        show()
        exportRow().assertDoesNotExist()

        row("Debug log").performScrollTo().performClick()

        assertEquals(true, runBlocking { graph.settings.debugLog.first() })
        exportRow().performScrollTo().assertIsDisplayed()
        compose.assertAccessible()

        row("Debug log").performScrollTo().performClick()

        assertEquals(false, runBlocking { graph.settings.debugLog.first() })
        exportRow().assertDoesNotExist()
    }

    /** TalkBack reads what a tap on Export debug log does after the row: "double-tap to save". */
    @Test
    fun exportDebugLogSaysATapSavesIt() {
        graph.settings.debugLog.value = true
        show()

        val label =
            exportRow()
                .performScrollTo()
                .serviceInfo()
                .actionList
                .single { it.id == AccessibilityNodeInfo.ACTION_CLICK }
                .label
                ?.toString()

        assertEquals("Save", label)
    }

    /**
     * Export debug log opens the picker for a plain-text file named for the day, then writes the
     * header, the lines kept and Android's log to the file chosen, and says so.
     */
    @Test
    fun exportDebugLogWritesTheLogToTheFileChosen() {
        graph.settings.debugLog.value = true
        DebugLog.keep(true, file)
        DebugLog.add("player: Playing")
        show()

        exportRow().performScrollTo().performClick()
        val picker = shadowOf(compose.activity).peekNextStartedActivityForResult()
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, picker.intent.action)
        assertEquals("text/plain", picker.intent.type)
        // The test clock is at SampleData.NOW, 18:30 on 6 December 2026, in UTC.
        assertEquals(
            "RadioHz_Log_20261206-183000.txt",
            picker.intent.getStringExtra(Intent.EXTRA_TITLE),
        )
        answer(LOG)

        compose.onNodeWithText("Debug log saved").assertIsDisplayed()
        val saved = documents.files.getValue(LOG).decodeToString()
        assertTrue(saved, saved.startsWith("Header\n"))
        assertTrue(saved, saved.contains(" player: Playing\n"))
        assertTrue(saved, saved.contains("--- Android's log of the app, its last 2,000 lines ---"))
    }

    /** The document the picker made is not left empty when the page is left at once. */
    @Test
    fun aSaveRunsToItsEndOnceThePageIsLeft() {
        documents.pickerMade(LOG)
        val io = StandardTestDispatcher()
        val model = AboutViewModel(graph.settings, documents, { "Header" }, io)

        compose.runOnUiThread {
            model.save(LOG)
            ViewModelStore().apply { put("page", model) }.clear()
        }
        io.scheduler.runCurrent()

        val saved = documents.files.getValue(LOG).decodeToString()
        assertTrue(saved, saved.startsWith("Header\n"))
    }

    @Test
    fun aPickerClosedWithoutADocumentDoesNothing() {
        graph.settings.debugLog.value = true
        show()

        exportRow().performScrollTo().performClick()
        answer(null)

        assertEquals(emptyMap<String, ByteArray>(), documents.files)
        compose.onNodeWithText("Debug log saved").assertDoesNotExist()
    }

    @Test
    fun aFailedSaveSaysSoAndDeletesTheFileThePickerMade() {
        graph.settings.debugLog.value = true
        documents.pickerMade(LOG)
        documents.breaking += LOG
        show()

        exportRow().performScrollTo().performClick()
        answer(LOG)

        compose
            .onNodeWithText("Could not save the debug log. Please try again.")
            .assertIsDisplayed()
        assertEquals(listOf(LOG), documents.deleted)
    }

    @Test
    fun aDeviceWithNoFilePickerSaysSo() {
        graph.settings.debugLog.value = true
        shadowOf(compose.activity.application).checkActivities(true)
        show()

        exportRow().performScrollTo().performClick()

        compose.onNodeWithText("This device has no app for choosing files").assertIsDisplayed()
        assertNull(shadowOf(compose.activity).peekNextStartedActivityForResult())
    }

    private companion object {
        const val LOG = "content://documents/RadioHz_Log_20261206-183000.txt"
    }
}

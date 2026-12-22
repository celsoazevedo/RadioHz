package com.celsoazevedo.radiohz.ui.settings

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.BackupType
import com.celsoazevedo.radiohz.data.ImportResult
import com.celsoazevedo.radiohz.data.TransferOutcome
import com.celsoazevedo.radiohz.data.export
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.Theme
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.ui.components.TRANSFER_PROGRESS_TAG
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Each state and action of Settings › Import backup (docs/features/settings-and-menu.md, import
 * backup).
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class ImportBackupScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph().withSampleData()

    private val documents = FakeDocuments()

    private fun show(style: SchemeStyle = SchemeStyle.Light) =
        compose.showSettingsPage(
            graph,
            Destination.ImportBackup,
            documents = documents,
            style = style,
        )

    private fun clickable(label: String) = compose.onNode(hasClickAction() and hasText(label))

    private fun importButton() =
        compose.onNode(hasClickAction() and hasText("Import") and !hasAnyAncestor(isDialog()))

    /** Chooses [address] with the file picker, which Robolectric holds rather than opens. */
    private fun choose(address: String?) {
        val another =
            compose
                .onAllNodes(hasClickAction() and hasText("Choose another file"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        clickable(if (another) "Choose another file" else "Choose a file")
            .performScrollTo()
            .performClick()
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

    /**
     * A backup of the graph as it is now, of [types], as the fake backup writes it. Made outside
     * the page, so its outcome is not one to tell.
     */
    private fun exported(types: Set<BackupType> = BackupType.entries.toSet()): ByteArray =
        runBlocking {
            val out = ByteArrayOutputStream()
            graph.backup.export(types) { out }
            graph.backup.outcomeShown(TransferOutcome.Exported)
            out.toByteArray()
        }

    /** First the line about the file to choose and Choose a file; nothing else. */
    @Test
    fun startsWithALineAndChooseAFile() {
        show()

        compose
            .onNodeWithText("Choose a backup file made with RadioHz, on this device or another.")
            .assertIsDisplayed()
        clickable("Choose a file").assertIsDisplayed()
        importButton().assertDoesNotExist()
        compose.assertAccessible()
    }

    @Test
    fun chooseAFileOpensThePickerForAnyFile() {
        show()

        clickable("Choose a file").performClick()

        val picker = shadowOf(compose.activity).nextStartedActivityForResult
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, picker.intent.action)
        // Every file, since some providers do not report a JSON file as JSON.
        assertEquals(
            listOf("*/*"),
            picker.intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.toList(),
        )
    }

    /**
     * Once read, the file's name heads what it holds, each type a ticked checkbox with its count; a
     * type the file does not hold is not shown; then Import.
     */
    @Test
    fun aFileChosenShowsWhatItHoldsUnderItsName() {
        documents.files[BACKUP] = exported(setOf(BackupType.Favourites, BackupType.Settings))
        show()

        choose(BACKUP)

        compose.onNodeWithText("backup.json").assert(isHeading())
        clickable("Favourites")
            .assert(hasText("${SampleData.favourites.size} stations"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.ToggleableState,
                    ToggleableState.On,
                ),
            )
        clickable("Settings").assertIsDisplayed()
        compose.onNodeWithText("Tracks").assertDoesNotExist()
        compose.onNodeWithText("Listening history").assertDoesNotExist()
        clickable("Choose another file").assertIsDisplayed()
        importButton().performScrollTo().assertIsEnabled()
        compose.assertAccessible()
    }

    /** The user's edits of stations, in a file that holds them, say what they hold. */
    @Test
    fun theEditsOfStationsSayWhatTheyHold() {
        documents.files[BACKUP] = exported(setOf(BackupType.StationEdits))
        show()

        choose(BACKUP)

        clickable("Station edits")
            .assert(hasText("Names, logos and websites you changed"))
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.ToggleableState,
                    ToggleableState.On,
                ),
            )
        importButton().performScrollTo().assertIsEnabled()
    }

    @Test
    fun isAccessibleInDarkWithAFileChosen() {
        documents.files[BACKUP] = exported()
        show(SchemeStyle.Dark)
        choose(BACKUP)
        compose.assertAccessible()
    }

    @Test
    fun aFileWithNoNameIsHeadedBackupFile() {
        documents.files[BACKUP] = exported()
        documents.unnamed += BACKUP
        show()

        choose(BACKUP)

        compose.onNodeWithText("Backup file").assert(isHeading())
    }

    /** With nothing ticked, Import is unavailable. */
    @Test
    fun nothingTickedLeavesImportUnavailable() {
        documents.files[BACKUP] = exported(setOf(BackupType.Favourites, BackupType.Settings))
        show()
        choose(BACKUP)

        clickable("Favourites").performClick()
        clickable("Settings").performClick()

        importButton().performScrollTo().assertIsNotEnabled()
    }

    /**
     * Import asks first, in words that say what the types ticked do; then imports them alone and
     * shows the page as before a file was chosen.
     */
    @Test
    fun importAsksThenImportsTheTypesTicked() {
        documents.files[BACKUP] = exported()
        graph.favourites.put(emptyList())
        graph.settings.settings.value = Settings(theme = Theme.Graphite)
        show()
        choose(BACKUP)
        clickable("Settings").performScrollTo().performClick()

        importButton().performScrollTo().performClick()
        compose.onNodeWithText("Import this backup?").assertIsDisplayed()
        compose
            .onNodeWithText(
                "Stations you added that are in the backup will be added to yours, and " +
                    "everything else you ticked will be replaced by what is in the backup. This " +
                    "cannot be undone. Recordings will not be changed, and playback will continue.",
            )
            .assertIsDisplayed()
        compose.assertAccessible()
        compose.onNode(hasText("Import") and hasAnyAncestor(isDialog())).performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Backup imported").assertIsDisplayed()
        assertEquals(BackupType.entries.toSet() - BackupType.Settings, graph.backup.lastTypes)
        assertEquals(SampleData.favourites.size, graph.favourites.current.size)
        assertEquals(Theme.Graphite, graph.settings.settings.value.theme)
        importButton().assertDoesNotExist()
        clickable("Choose a file").assertIsDisplayed()
    }

    /** The question's words follow what is ticked: replaced, added, or both. */
    @Test
    fun theQuestionSaysWhatTheTypesTickedDo() {
        documents.files[BACKUP] = exported()
        show()
        choose(BACKUP)
        val replaces =
            "What you ticked will be replaced by what is in the backup. This cannot be undone. " +
                "Recordings will not be changed, and playback will continue."
        val adds =
            "Stations you added that are in the backup will be added to yours. Recordings will " +
                "not be changed, and playback will continue."

        clickable("Stations you added").performScrollTo().performClick()
        importButton().performScrollTo().performClick()
        compose.onNodeWithText(replaces).assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()

        clickable("Stations you added").performScrollTo().performClick()
        listOf("Favourites", "Station edits", "Alarms", "Listening history", "Tracks", "Settings")
            .forEach {
                clickable(it).performScrollTo().performClick()
            }
        importButton().performScrollTo().performClick()
        compose.onNodeWithText(adds).assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()

        compose.onNodeWithText("Import this backup?").assertDoesNotExist()
        assertEquals(0, graph.backup.imports)
    }

    /** Each file refused gives its own message, and the page shows nothing more. */
    @Test
    fun eachFileRefusedHasItsOwnMessage() {
        documents.files[OTHER] = "Not a backup".toByteArray()
        show()

        for ((result, message) in
            listOf(
                null to "This file is not a RadioHz backup, or it is damaged. Nothing was changed.",
                ImportResult.TooLarge to "This file is too large to import. Nothing was changed.",
                ImportResult.NewerVersion to
                    "This backup comes from a newer version of RadioHz. Update the app to import " +
                        "it. Nothing was changed.",
                ImportResult.NotEnoughSpace to
                    "There is not enough free space on this device to import this backup. " +
                        "Nothing was changed.",
            )) {
            graph.backup.importResult = result
            choose(OTHER)
            compose.onNodeWithText(message).assertIsDisplayed()
            importButton().assertDoesNotExist()
            compose.mainClock.advanceTimeBy(15_000)
            compose.waitForIdle()
        }
        graph.backup.importResult = null
        choose(MISSING)
        compose.onNodeWithText("Could not open the file. Nothing was changed.").assertIsDisplayed()
    }

    @Test
    fun aPickerClosedWithoutAFileDoesNothing() {
        show()

        choose(null)

        assertEquals(0, graph.backup.reads)
        importButton().assertDoesNotExist()
    }

    @Test
    fun aDeviceWithNoFilePickerSaysSo() {
        shadowOf(compose.activity.application).checkActivities(true)
        show()

        clickable("Choose a file").performClick()

        compose.onNodeWithText("This device has no app for choosing files").assertIsDisplayed()
        assertNull(shadowOf(compose.activity).peekNextStartedActivityForResult())
    }

    /**
     * While the file is read, what that does and how far it has gone take Choose a file's place,
     * over a progress indicator; while it is imported, Import's.
     */
    @Test
    fun theProgressTakesTheButtonsPlace() {
        documents.files[BACKUP] = exported()
        val hold = CompletableDeferred<Unit>()
        graph.backup.hold = hold
        show()

        choose(BACKUP)
        compose.onNodeWithText("Reading the file · 0%").assertIsDisplayed()
        compose.onNodeWithTag(TRANSFER_PROGRESS_TAG, useUnmergedTree = true).assertIsDisplayed()
        clickable("Choose a file").assertDoesNotExist()
        graph.backup.progress(45, 100)
        compose.onNodeWithText("Reading the file · 45%").assertIsDisplayed()
        compose.assertAccessible()
        hold.complete(Unit)
        compose.waitForIdle()

        val importing = CompletableDeferred<Unit>()
        graph.backup.hold = importing
        importButton().performScrollTo().performClick()
        compose.onNode(hasText("Import") and hasAnyAncestor(isDialog())).performClick()
        compose.onNodeWithText("Importing · 0%").performScrollTo().assertIsDisplayed()
        clickable("Choose another file").assertIsNotEnabled()
        clickable("Favourites").assertIsNotEnabled()
        importing.complete(Unit)
        compose.waitForIdle()
        compose.onNodeWithText("Backup imported").assertIsDisplayed()
    }

    /** Without the file's size the share read is not known: "Reading the file" alone. */
    @Test
    fun aFileOfNoKnownSizeSaysReadingTheFile() {
        documents.files[BACKUP] = exported()
        documents.unsized += BACKUP
        val hold = CompletableDeferred<Unit>()
        graph.backup.hold = hold
        show()

        choose(BACKUP)

        compose.onNode(hasText("Reading the file", substring = false)).assertIsDisplayed()
        compose.onNodeWithTag(TRANSFER_PROGRESS_TAG, useUnmergedTree = true).assertIsDisplayed()
        hold.complete(Unit)
    }

    /**
     * Importing while a station plays and records: the page says the backup is imported and sends
     * the player nothing; recordings are never touched.
     */
    @Test
    fun importWhileRecording() {
        documents.files[BACKUP] = exported()
        graph.player.state.value = SampleData.recording
        val recordings = graph.recordingIndex.current
        show()
        choose(BACKUP)

        importButton().performScrollTo().performClick()
        compose.onNode(hasText("Import") and hasAnyAncestor(isDialog())).performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Backup imported").assertIsDisplayed()
        assertEquals(emptyList<Any>(), graph.player.commands)
        assertEquals(recordings, graph.recordingIndex.current)
    }

    /** The import failed for a reason other than the file. */
    @Test
    fun aFailedImportSaysTheChangeCouldNotBeMade() {
        documents.files[BACKUP] = exported()
        graph.backup.importFailure = IOException()
        show()
        choose(BACKUP)

        importButton().performScrollTo().performClick()
        compose.onNode(hasText("Import") and hasAnyAncestor(isDialog())).performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Could not make the change. Please try again.").assertIsDisplayed()
    }

    private companion object {
        const val BACKUP = "content://documents/backup.json"
        const val OTHER = "content://documents/other.json"
        const val MISSING = "content://documents/missing.json"
    }
}

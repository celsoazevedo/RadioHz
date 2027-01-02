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
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.BackupType
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.ui.components.TRANSFER_PROGRESS_TAG
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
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
 * Each state and action of Settings › Export backup (docs/features/settings-and-menu.md, export
 * backup).
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class ExportBackupScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph =
        TestAppGraph().withSampleData().apply {
            backup.phoneCounts =
                mapOf(
                    BackupType.Favourites to 12,
                    BackupType.OwnStations to 1,
                    BackupType.StationEdits to 2,
                    BackupType.Alarms to 1,
                    BackupType.History to 340,
                    BackupType.Tracks to 1_200,
                )
        }

    private val documents = FakeDocuments()

    private fun show(style: SchemeStyle = SchemeStyle.Light) =
        compose.showSettingsPage(
            graph,
            Destination.ExportBackup,
            documents = documents,
            style = style,
        )

    private fun row(label: String) = compose.onNode(hasClickAction() and hasText(label))

    private fun button() = compose.onNode(hasClickAction() and hasText("Export backup"))

    /** The file picker the page last asked for, which Robolectric holds rather than opens. */
    private fun picker() = shadowOf(compose.activity).nextStartedActivityForResult

    /** The picker answers with [address], or is closed without a document when it is null. */
    private fun answer(address: String?) {
        val picker = picker()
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
     * Each type a backup can hold, read as a ticked checkbox with its count, under a heading; the
     * user's edits of stations say what they hold instead.
     */
    @Test
    fun showsEachTypeTickedWithItsCount() {
        show()

        compose.onNodeWithText("What to back up").assert(isHeading())
        for ((label, count) in
            listOf(
                "Favourites" to "12 stations",
                "Stations you added" to "1 station",
                "Station edits" to "Names, logos and websites you changed",
                "Alarms" to "1 alarm",
                "Listening history" to "340 items",
                "Tracks" to "1,200 songs",
            )) {
            row(label)
                .performScrollTo()
                .assert(hasText(count))
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
                .assert(
                    SemanticsMatcher.expectValue(
                        SemanticsProperties.ToggleableState,
                        ToggleableState.On,
                    ),
                )
        }
        row("Settings").performScrollTo().assertIsDisplayed()
        button().performScrollTo().assertIsEnabled()
        compose.assertAccessible()
    }

    /** Now playing's pane, beside the page, can change the favourites while the page shows. */
    @Test
    fun aFavouriteAddedWhileThePageShowsIsCounted() {
        show()
        row("Favourites").assert(hasText("12 stations"))

        graph.backup.phoneCounts += BackupType.Favourites to 13
        runBlocking { graph.favourites.add(SampleData.quietHours.id) }

        compose.waitForIdle()
        row("Favourites").assert(hasText("13 stations"))
    }

    /** History grows while the file picker, or another app, is over the page. */
    @Test
    fun theCountsAreReadAgainWhenTheAppComesBack() {
        show()
        row("Tracks").performScrollTo().assert(hasText("1,200 songs"))

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        graph.backup.phoneCounts += BackupType.Tracks to 1_201
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

        compose.waitForIdle()
        row("Tracks").assert(hasText("1,201 songs"))
    }

    @Test
    fun isAccessibleInDark() {
        show(SchemeStyle.Dark)
        compose.assertAccessible()
    }

    /** A row ticks and unticks its type; with nothing ticked, Export backup is unavailable. */
    @Test
    fun nothingTickedLeavesExportBackupUnavailable() {
        show()

        row("Tracks").performScrollTo().performClick()
        row("Tracks")
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.ToggleableState,
                    ToggleableState.Off,
                ),
            )
        listOf(
                "Favourites",
                "Stations you added",
                "Station edits",
                "Alarms",
                "Listening history",
                "Settings",
            )
            .forEach { row(it).performScrollTo().performClick() }

        button().performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun exportOpensThePickerWithTheSuggestedNameThenWritesTheTypesTicked() {
        show()
        row("Listening history").performScrollTo().performClick()

        button().performScrollTo().performClick()
        val picker = shadowOf(compose.activity).peekNextStartedActivityForResult()
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, picker.intent.action)
        assertEquals("application/json", picker.intent.type)
        // The test clock is at SampleData.NOW, 18:30 on 6 December 2026, in UTC.
        assertEquals(
            "RadioHz_Backup_20261206-183000.json",
            picker.intent.getStringExtra(Intent.EXTRA_TITLE),
        )
        answer(BACKUP)

        compose.onNodeWithText("Backup saved").assertIsDisplayed()
        assertEquals(BackupType.entries.toSet() - BackupType.History, graph.backup.lastTypes)
        assertEquals(setOf(BACKUP), documents.files.keys)
    }

    @Test
    fun aPickerClosedWithoutADocumentDoesNothing() {
        show()

        button().performScrollTo().performClick()
        answer(null)

        assertEquals(0, graph.backup.exports)
        compose.onNodeWithText("Backup saved").assertDoesNotExist()
    }

    @Test
    fun aFailedExportSaysSoAndDeletesTheFileThePickerMade() {
        documents.pickerMade(BACKUP)
        documents.unopenable += BACKUP
        show()

        button().performScrollTo().performClick()
        answer(BACKUP)

        compose.onNodeWithText("Could not save the backup. Please try again.").assertIsDisplayed()
        assertEquals(listOf(BACKUP), documents.deleted)
    }

    @Test
    fun aDeviceWithNoFilePickerSaysSo() {
        shadowOf(compose.activity.application).checkActivities(true)
        show()

        button().performScrollTo().performClick()

        compose.onNodeWithText("This device has no app for choosing files").assertIsDisplayed()
        assertNull(shadowOf(compose.activity).peekNextStartedActivityForResult())
    }

    /**
     * While the export runs, what it does and how far it has gone take Export backup's place, over
     * a determinate progress indicator, and the rows cannot be changed; once it ends, the button
     * comes back.
     */
    @Test
    fun anExportInProgressShowsHowFarItHasGoneInTheButtonsPlace() {
        val hold = CompletableDeferred<Unit>()
        graph.backup.hold = hold
        show()

        button().performScrollTo().performClick()
        answer(BACKUP)

        compose.onNodeWithText("Exporting · 0%").assertIsDisplayed()
        compose.onNodeWithTag(TRANSFER_PROGRESS_TAG, useUnmergedTree = true).assertIsDisplayed()
        button().assertDoesNotExist()
        row("Tracks").assertIsNotEnabled()
        compose.assertAccessible()
        graph.backup.progress(45, 100)
        compose.onNodeWithText("Exporting · 45%").assertIsDisplayed()

        hold.complete(Unit)
        compose.waitForIdle()
        compose.onNodeWithText("Backup saved").assertIsDisplayed()
        button().assertIsEnabled()
        row("Tracks").assertIsEnabled()
    }

    /** A failure the backup keeps is told by the frame; the page is ready again. */
    @Test
    fun anExportThatCannotBeMadeSaysSo() {
        graph.backup.exportFailure = IOException()
        show()

        button().performScrollTo().performClick()
        answer(BACKUP)

        compose.onNodeWithText("Could not save the backup. Please try again.").assertIsDisplayed()
        button().assertIsEnabled()
    }

    private companion object {
        const val BACKUP = "content://documents/backup.json"
    }
}

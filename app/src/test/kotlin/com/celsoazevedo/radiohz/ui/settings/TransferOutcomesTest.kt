package com.celsoazevedo.radiohz.ui.settings

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.ImportResult
import com.celsoazevedo.radiohz.data.TransferOutcome
import com.celsoazevedo.radiohz.data.export
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.ui.FrameTags
import com.celsoazevedo.radiohz.ui.RadioHzApp
import com.celsoazevedo.radiohz.ui.components.TRANSFER_LINE_TAG
import com.celsoazevedo.radiohz.ui.navigation.Destination
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The outcome of a backup transfer is told once, in the app's snackbar, on whichever page is open
 * when it ends (docs/features/settings-and-menu.md, backup transfers): the Settings page left
 * during an import and opened again before it ends, or after; never opened again; the app off
 * screen when it ends; and a failure. After the process ends part-way nothing is owed:
 * SettingsPageComingBackTest. While a transfer runs, the frame shows its line on every page
 * (docs/features/frame-and-navigation.md, states).
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class TransferOutcomesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph().withSampleData()

    /** Holds the import, once confirmed, until the test lets it end ([endTransfer]). */
    private val hold = CompletableDeferred<Unit>()

    @After
    fun releaseTheImport() {
        hold.complete(Unit)
    }

    /** The backup at [BACKUP] is [file]. */
    private fun givenFile(file: ByteArray) {
        shadowOf(compose.activity.contentResolver)
            .registerInputStream(Uri.parse(BACKUP), ByteArrayInputStream(file))
    }

    /** A backup of the graph, made outside the page, so its outcome is not one to tell. */
    private fun aBackup(): ByteArray = runBlocking {
        ByteArrayOutputStream()
            .also { graph.backup.export { it } }
            .toByteArray()
            .also { graph.backup.outcomeShown(TransferOutcome.Exported) }
    }

    /**
     * Opens the app on Stations, unless [opened], then Settings and Import backup, chooses the file
     * at [BACKUP], and starts importing it, held until [endTransfer].
     */
    private fun startImport(opened: Boolean = false) {
        if (!opened) {
            graph.opensOnStations()
            compose.setContent { RadioHzApp(graph) }
        }
        openSettings()
        compose
            .onNode(hasClickAction() and hasText("Import backup"))
            .performScrollTo()
            .performClick()
        compose.onNode(hasClickAction() and hasText("Choose a file")).performClick()
        val picker = shadowOf(compose.activity).nextStartedActivityForResult
        compose.runOnUiThread {
            shadowOf(compose.activity)
                .receiveResult(
                    picker.intent,
                    Activity.RESULT_OK,
                    Intent().setData(Uri.parse(BACKUP)),
                )
        }
        // The file is read off the main thread, which waiting for idle does not wait for.
        val import = hasClickAction() and hasText("Import") and !hasAnyAncestor(isDialog())
        compose.waitUntilAtLeastOneExists(import, WAIT_SECONDS * 1_000)
        graph.backup.hold = hold
        compose.onNode(import).performScrollTo().performClick()
        compose.onNode(hasText("Import") and hasAnyAncestor(isDialog())).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Importing · 0%").performScrollTo().assertIsDisplayed()
    }

    /** Back from the Import backup page and from Settings, to the page under them. */
    private fun leaveSettings() {
        repeat(2) {
            compose.onNodeWithContentDescription("Back").performClick()
            compose.waitForIdle()
        }
        compose.onNode(hasTestTag(Destination.Settings.toString())).assertDoesNotExist()
    }

    private fun openSettings() {
        compose.onAllNodesWithContentDescription("More options").onFirst().performClick()
        compose.onNode(hasText("Settings") and hasClickAction()).performClick()
        compose.waitForIdle()
        compose.onNode(hasTestTag(Destination.Settings.toString())).assertExists()
    }

    /** Lets the transfer end, and waits until the app is idle again. */
    private fun endTransfer() {
        hold.complete(Unit)
        compose.waitUntil(WAIT_SECONDS * 1_000) { graph.backup.transfer.value == null }
        compose.waitForIdle()
    }

    /** Lets the snackbar showing go, and waits until the app is idle again. */
    private fun letTheSnackbarGo() {
        compose.mainClock.advanceTimeBy(15_000)
        compose.waitForIdle()
    }

    private fun assertShownOnce(message: String) {
        compose.onNodeWithText(message).assertIsDisplayed()
        letTheSnackbarGo()
        compose.onNodeWithText(message).assertDoesNotExist()
        assertEquals(0, compose.onAllNodesWithText(message).fetchSemanticsNodes().size)
    }

    @Test
    fun leftDuringAnImportAndOpenedAgainBeforeItEndsTheOutcomeShows() {
        givenFile(aBackup())
        startImport()
        leaveSettings()
        openSettings()
        compose.onNodeWithText("Importing · 0%").performScrollTo().assertIsDisplayed()

        endTransfer()

        assertShownOnce("Backup imported")
    }

    @Test
    fun leftDuringAnImportTheOutcomeShowsOnThePageOpenAndNotAgainOnSettings() {
        givenFile(aBackup())
        startImport()
        leaveSettings()

        endTransfer()

        compose.onNode(hasTestTag(Destination.Stations.toString())).assertExists()
        assertShownOnce("Backup imported")
        openSettings()
        compose.onNodeWithText("Backup imported").assertDoesNotExist()
    }

    @Test
    fun anImportEndingWhileTheAppIsOffScreenShowsWhenItIsBack() {
        givenFile(aBackup())
        startImport()
        leaveSettings()
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)

        endTransfer()
        assertEquals(
            listOf(TransferOutcome.Import(ImportResult.Imported)),
            graph.backup.outcomes.value,
        )
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()

        assertShownOnce("Backup imported")
        assertEquals(emptyList<TransferOutcome>(), graph.backup.outcomes.value)
    }

    /**
     * docs/features/frame-and-navigation.md: while a transfer runs, its line shows on every page,
     * along the bottom bar's top edge, and screen readers hear "Importing backup" once: the line is
     * a polite live region, there before the import, whose words do not change while it runs.
     */
    @Test
    fun whileAnImportRunsItsLineShowsOnThePageOpenAndIsAnnouncedOnce() {
        val line = compose.onNodeWithTag(TRANSFER_LINE_TAG)
        val bar = compose.onNodeWithTag(FrameTags.BOTTOM_BAR)
        givenFile(aBackup())
        compose.setContent { RadioHzApp(graph) }
        line.assert(isPoliteLiveRegion).assert(saysNothing)

        startImport(opened = true)
        leaveSettings()

        line.assertContentDescriptionEquals("Importing backup").assert(isPoliteLiveRegion)
        line.assertIsDisplayed()
        assertEquals(
            bar.fetchSemanticsNode().boundsInRoot.top,
            line.fetchSemanticsNode().boundsInRoot.top,
        )
        graph.backup.progress(45, 100)
        compose.waitForIdle()
        line.assertContentDescriptionEquals("Importing backup")
        endTransfer()
        line.assert(saysNothing)
    }

    /** Beside a rail, where there is no bottom bar, the line is at the top of the pages. */
    @Test
    @Config(qualifiers = "en-rGB-w891dp-h411dp-xhdpi")
    fun besideTheRailTheLineIsAtTheTopOfThePages() {
        val line = compose.onNodeWithTag(TRANSFER_LINE_TAG)
        givenFile(aBackup())

        startImport()
        leaveSettings()

        line.assertContentDescriptionEquals("Importing backup").assertIsDisplayed()
        compose.onNodeWithTag(FrameTags.BOTTOM_BAR).assertDoesNotExist()
        val pages = compose.onNodeWithTag(FrameTags.PAGES).fetchSemanticsNode().boundsInRoot
        val top = line.fetchSemanticsNode().boundsInRoot.top
        assertTrue("$top in $pages", top >= pages.top && top < pages.top + pages.height / 4)
        endTransfer()
    }

    @Test
    fun aFailureEndingAfterSettingsWasLeftShows() {
        givenFile(aBackup())
        graph.backup.importFailure = IOException()
        startImport()
        leaveSettings()

        endTransfer()

        assertShownOnce("Could not make the change. Please try again.")
    }

    /** A file refused as it is read is told at once, on the Import backup page. */
    @Test
    fun aFileRefusedAsItIsReadIsToldAtOnce() {
        givenFile("Not a backup".toByteArray())
        graph.opensOnStations()
        compose.setContent { RadioHzApp(graph) }
        openSettings()
        compose
            .onNode(hasClickAction() and hasText("Import backup"))
            .performScrollTo()
            .performClick()
        compose.onNode(hasClickAction() and hasText("Choose a file")).performClick()
        val picker = shadowOf(compose.activity).nextStartedActivityForResult
        compose.runOnUiThread {
            shadowOf(compose.activity)
                .receiveResult(
                    picker.intent,
                    Activity.RESULT_OK,
                    Intent().setData(Uri.parse(BACKUP)),
                )
        }
        val refused = "This file is not a RadioHz backup, or it is damaged. Nothing was changed."
        compose.waitUntilAtLeastOneExists(hasText(refused), WAIT_SECONDS * 1_000)

        compose.onNode(hasTestTag(Destination.ImportBackup.toString())).assertExists()
        assertShownOnce(refused)
    }

    private companion object {
        val isPoliteLiveRegion =
            SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        val saysNothing = SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription)

        const val BACKUP = "content://documents/backup.json"
        const val WAIT_SECONDS = 5L
    }
}

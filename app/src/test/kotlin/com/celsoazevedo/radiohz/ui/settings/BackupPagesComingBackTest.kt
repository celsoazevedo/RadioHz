package com.celsoazevedo.radiohz.ui.settings

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.BackupRepository
import com.celsoazevedo.radiohz.data.BackupType
import com.celsoazevedo.radiohz.data.FakeBackupRepository
import com.celsoazevedo.radiohz.data.TransferOutcome
import com.celsoazevedo.radiohz.data.export
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.ui.FrameTags
import com.celsoazevedo.radiohz.ui.RadioHzApp
import com.celsoazevedo.radiohz.ui.components.LocalSnackbarHostState
import com.celsoazevedo.radiohz.ui.components.TEST_CLOCK
import com.celsoazevedo.radiohz.ui.format.LocalClock
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.player.NOW_PLAYING_TAG
import com.celsoazevedo.radiohz.ui.theme.RadioHzTheme
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Leaving the backup pages and coming back (docs/features/settings-and-menu.md, export backup and
 * import backup): after rotation, which keeps the view model, the file chosen and the question
 * about it come back, and a transfer in progress shows again; after Android ends the process, which
 * keeps only the saved state, the file read has gone with its copy, and the pages are ready again;
 * and a transfer still running when a page is opened again shows as running.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class BackupPagesComingBackTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph().withSampleData()

    private val documents = FakeDocuments()

    /**
     * Shows [page] through a [StateRestorationTester], built with the view model [model] gives, the
     * same one across a restore when [keepModel], as after rotation, or a new one otherwise, as
     * after Android ended the process; with the frame's messages from [backup].
     */
    private fun <M> show(
        keepModel: Boolean,
        model: () -> M,
        backup: () -> BackupRepository = { graph.backup },
        page: @Composable (M) -> Unit,
    ): StateRestorationTester {
        val kept = if (keepModel) model() else null
        val snackbars = SnackbarHostState()
        val tester = StateRestorationTester(compose)
        tester.setContent {
            RadioHzTheme(mode = Mode.Light, pureBlack = false) {
                CompositionLocalProvider(
                    LocalClock provides TEST_CLOCK,
                    LocalSnackbarHostState provides snackbars,
                ) {
                    TransferMessages(remember { backup() }, snackbars)
                    Surface {
                        Box {
                            page(kept ?: remember { model() })
                            SnackbarHost(snackbars, Modifier.align(Alignment.BottomCenter))
                        }
                    }
                }
            }
        }
        return tester
    }

    private fun clickable(text: String) = compose.onNode(hasClickAction() and hasText(text))

    /** The picker the page last opened answers with [address]. */
    private fun answer(address: String) {
        val picker = shadowOf(compose.activity).nextStartedActivityForResult
        compose.runOnUiThread {
            shadowOf(compose.activity)
                .receiveResult(
                    picker.intent,
                    Activity.RESULT_OK,
                    Intent().setData(Uri.parse(address)),
                )
        }
        compose.waitForIdle()
    }

    private fun givenABackup() {
        documents.files[BACKUP] = runBlocking {
            ByteArrayOutputStream().also { graph.backup.export { it } }.toByteArray()
        }
        // Made outside the page: its outcome is not one to tell.
        graph.backup.outcomeShown(TransferOutcome.Exported)
    }

    @Test
    fun theFileChosenAndTheQuestionComeBackAfterRotation() {
        givenABackup()
        graph.favourites.put(emptyList())
        val tester =
            show(true, { ImportBackupViewModel(graph.backup, documents, TEST_IO) }) {
                ImportBackupScreen(it, RecordingNavigator())
            }
        clickable("Choose a file").performClick()
        answer(BACKUP)
        clickable("Import").performScrollTo().performClick()

        tester.emulateSavedInstanceStateRestore()

        compose.onNodeWithText("Import this backup?").assertIsDisplayed()
        compose.onNode(hasText("Import") and hasAnyAncestor(isDialog())).performClick()
        compose.onNodeWithText("Backup imported").assertIsDisplayed()
        assertEquals(SampleData.favourites.size, graph.favourites.current.size)
    }

    /** The file read went with the process, and the question about it: Choose a file again. */
    @Test
    fun afterTheProcessEndsTheFileIsChosenAgain() {
        givenABackup()
        val tester =
            show(false, { ImportBackupViewModel(graph.backup, documents, TEST_IO) }) {
                ImportBackupScreen(it, RecordingNavigator())
            }
        clickable("Choose a file").performClick()
        answer(BACKUP)
        clickable("Import").performScrollTo().performClick()

        tester.emulateSavedInstanceStateRestore()

        compose.onNodeWithText("Import this backup?").assertDoesNotExist()
        clickable("Choose a file").assertIsDisplayed()
        compose.onNodeWithText("backup.json").assertDoesNotExist()
    }

    @Test
    fun anExportInProgressStillShowsAfterRotation() {
        val hold = CompletableDeferred<Unit>()
        graph.backup.hold = hold
        val tester =
            show(
                true,
                { ExportBackupViewModel(graph.backup, graph.favourites, documents, TEST_IO) },
            ) {
                ExportBackupScreen(it, RecordingNavigator())
            }
        clickable("Export backup").performScrollTo().performClick()
        answer(BACKUP)
        compose.onNodeWithText("Exporting · 0%").assertIsDisplayed()

        tester.emulateSavedInstanceStateRestore()

        compose.onNodeWithText("Exporting · 0%").assertIsDisplayed()
        hold.complete(Unit)
        compose.waitForIdle()
        compose.onNodeWithText("Backup saved").assertIsDisplayed()
        clickable("Export backup").assertHasClickAction()
    }

    /**
     * After Android ends the process the transfer has gone with it, and so have its view model and
     * its outcome: the page comes back ready, and no message, since nothing is owed.
     */
    @Test
    fun afterTheProcessEndsDuringAnExportThePageIsReadyAgain() {
        val hold = CompletableDeferred<Unit>()
        var backup: BackupRepository =
            FakeBackupRepository(graph.settings, graph.favourites).apply { this.hold = hold }
        val tester =
            show(
                false,
                { ExportBackupViewModel(backup, graph.favourites, documents, TEST_IO) },
                { backup },
            ) {
                ExportBackupScreen(it, RecordingNavigator())
            }
        clickable("Export backup").performScrollTo().performClick()
        answer(BACKUP)
        compose.onNodeWithText("Exporting · 0%").assertIsDisplayed()

        // The process took its backup repository with it: the page comes back over a new one.
        backup = FakeBackupRepository(graph.settings, graph.favourites)
        tester.emulateSavedInstanceStateRestore()

        compose.onNodeWithText("Exporting · 0%").assertDoesNotExist()
        clickable("Export backup").assertHasClickAction()
        assertEquals(emptyList<Any>(), backup.outcomes.value)
        compose.onNodeWithText("Backup saved").assertDoesNotExist()
        hold.complete(Unit)
    }

    /**
     * An export runs on when its page is left: Settings shows it under its item, and the page
     * opened again shows it in its button's place, as the backup says; when it ends, the frame says
     * how it went, once.
     */
    @Test
    fun anExportStillRunningShowsWhenThePageIsOpenedAgain() {
        val writing = CountDownLatch(1)
        val release = CountDownLatch(1)
        val held =
            object : OutputStream() {
                override fun write(b: Int) {
                    writing.countDown()
                    release.await(WAIT_SECONDS, TimeUnit.SECONDS)
                }
            }
        shadowOf(compose.activity.contentResolver).registerOutputStream(Uri.parse(BACKUP), held)
        try {
            compose.setContent { RadioHzApp(graph) }
            openSettings()
            clickable("Export backup").performScrollTo().performClick()
            clickable("Export backup").performScrollTo().performClick()
            answer(BACKUP)
            writing.await(WAIT_SECONDS, TimeUnit.SECONDS)
            compose.onNodeWithText("Exporting · 0%").performScrollTo().assertIsDisplayed()

            compose.onNodeWithContentDescription("Back").performClick()
            compose.waitForIdle()
            compose.onNode(hasTestTag(Destination.Settings.toString())).assertExists()
            compose.onNodeWithText("Exporting · 0%").performScrollTo().assertIsDisplayed()
            clickable("Export backup").performClick()
            compose.onNodeWithText("Exporting · 0%").performScrollTo().assertIsDisplayed()

            release.countDown()
            compose.waitUntil(WAIT_SECONDS * 1_000) { graph.backup.transfer.value == null }
            compose.waitForIdle()
            clickable("Export backup").assertHasClickAction()
            compose.onNodeWithText("Backup saved").assertIsDisplayed()
            compose.mainClock.advanceTimeBy(15_000)
            compose.waitForIdle()
            compose.onNodeWithText("Backup saved").assertDoesNotExist()
            assertEquals(emptyList<Any>(), graph.backup.outcomes.value)
        } finally {
            release.countDown()
        }
    }

    /**
     * The songs heard while Now playing was over the page are counted when the page comes back.
     * They alone change: a favourite added there would have every count read again by itself.
     */
    @Test
    fun theCountsAreCurrentWhenThePageComesBackFromNowPlaying() {
        graph.backup.phoneCounts = mapOf(BackupType.Tracks to 20)
        graph.player.state.value = SampleData.playing
        compose.setContent { RadioHzApp(graph) }
        openSettings()
        clickable("Export backup").performScrollTo().performClick()
        compose.onNodeWithText("20 songs").assertExists()

        compose.onNodeWithTag(FrameTags.MINI_PLAYER).performClick()
        compose.onNodeWithTag(NOW_PLAYING_TAG).assertIsDisplayed()
        graph.backup.phoneCounts = mapOf(BackupType.Tracks to 21)
        compose.onNodeWithContentDescription("Close player").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("21 songs").assertExists()
    }

    private fun openSettings() {
        compose.onAllNodesWithContentDescription("More options").onFirst().performClick()
        compose.onNode(hasText("Settings") and hasClickAction()).performClick()
        compose.waitForIdle()
        compose.onNode(hasTestTag(Destination.Settings.toString())).assertExists()
    }

    private companion object {
        const val BACKUP = "content://documents/backup.json"
        const val WAIT_SECONDS = 5L
    }
}

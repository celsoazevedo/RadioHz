package com.celsoazevedo.radiohz.ui.settings

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.celsoazevedo.radiohz.data.TransferOutcome
import com.celsoazevedo.radiohz.data.export
import com.celsoazevedo.radiohz.data.model.CastFormat
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.ui.navigation.Destination
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The rule these tests show a page with. */
private typealias PageRule =
    AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity>

/** One state of a page of this feature: how to arrange it and show it. */
class PageState(private val name: String, val show: PageRule.(TestAppGraph) -> Unit) {
    override fun toString() = name
}

/**
 * Every state of every page of Settings and the menu passes the accessibility checks at 200% text
 * (labels, 48 dp targets, no text cut off, Roborazzi's checks), with its questions open; at the
 * default size each page's screen test checks them. The window is tall, so that a whole page fits:
 * the check counts a row scrolled out of view as having no touch target. The country list is a
 * short one for the same reason.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(qualifiers = "en-rGB-w411dp-h4000dp-xhdpi", fontScale = 2f)
class SettingsLargeTextTest(private val state: PageState) {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val graph = TestAppGraph().withSampleData()

    @Test
    fun isAccessible() {
        graph.references.countries = listOf("PT", "IE", "JP", "BR").map(::Country)
        state.show(compose, graph)

        compose.assertAccessible()
    }

    companion object {
        private fun PageRule.item(text: String) = onNode(hasClickAction() and hasText(text))

        /** The file picker the page opened answers with the backup's address. */
        private fun PageRule.answerPicker() {
            val picker = shadowOf(activity).nextStartedActivityForResult
            runOnUiThread {
                shadowOf(activity)
                    .receiveResult(
                        picker.intent,
                        Activity.RESULT_OK,
                        Intent().setData(Uri.parse(BACKUP)),
                    )
            }
            waitForIdle()
        }

        /** Import backup, with a backup of every type of [graph] chosen and read. */
        private fun PageRule.chooseABackup(graph: TestAppGraph) {
            val documents = FakeDocuments()
            documents.files[BACKUP] = runBlocking {
                ByteArrayOutputStream().also { graph.backup.export { it } }.toByteArray()
            }
            graph.backup.outcomeShown(TransferOutcome.Exported)
            showSettingsPage(graph, Destination.ImportBackup, documents = documents)
            item("Choose a file").performClick()
            answerPicker()
        }

        private const val BACKUP = "content://documents/backup.json"

        @JvmStatic
        @Parameters(name = "{0}")
        fun states(): List<Array<Any>> =
            listOf(
                    PageState("settings") { showSettingsPage(it) },
                    PageState("settings, delete history window") {
                        showSettingsPage(it)
                        item("Delete history").performClick()
                    },
                    PageState("settings, delete history question") {
                        showSettingsPage(it)
                        item("Delete history").performClick()
                        onNode(
                                hasText("Delete") and
                                    hasClickAction() and
                                    hasAnyAncestor(isDialog()),
                            )
                            .performClick()
                    },
                    PageState("export backup") { showSettingsPage(it, Destination.ExportBackup) },
                    PageState("export backup, in progress") {
                        // An export that never ends, so that the page stays in progress.
                        it.backup.hold = CompletableDeferred()
                        showSettingsPage(it, Destination.ExportBackup)
                        item("Export backup").performScrollTo().performClick()
                        answerPicker()
                        onNode(hasText("Exporting · 0%")).assertExists()
                    },
                    PageState("import backup") { showSettingsPage(it, Destination.ImportBackup) },
                    PageState("import backup, a file chosen") { chooseABackup(it) },
                    PageState("import backup, question") {
                        chooseABackup(it)
                        onNode(
                                hasClickAction() and
                                    hasText("Import") and
                                    !hasAnyAncestor(isDialog()),
                            )
                            .performScrollTo()
                            .performClick()
                    },
                    PageState("settings, cache cleared") {
                        showSettingsPage(it)
                        item("Clear cache").performScrollTo().performClick()
                    },
                    PageState("settings, a transfer in progress") {
                        // An export that never ends, so that the page stays in progress.
                        showSettingsPage(it)
                        it.backup.runningExport(CoroutineScope(SupervisorJob()), 0)
                        waitForIdle()
                        onNode(hasText("Exporting · 0%")).assertExists()
                    },
                    PageState("settings, delete recordings question") {
                        showSettingsPage(it)
                        item("Delete recordings").performScrollTo().performClick()
                    },
                    PageState("recording options") {
                        showSettingsPage(it, Destination.RecordingOptions)
                    },
                    PageState("recording options, places window") {
                        showSettingsPage(it, Destination.RecordingOptions)
                        item("Save recordings to").performClick()
                    },
                    PageState("recording options, recording limit window") {
                        showSettingsPage(it, Destination.RecordingOptions)
                        item("Recording limit").performClick()
                    },
                    PageState("recording options, converted format window") {
                        showSettingsPage(it, Destination.RecordingOptions)
                        item("Converted format").performClick()
                    },
                    PageState("recording options, keep recordings question") {
                        showSettingsPage(it, Destination.RecordingOptions)
                        item("Keep recordings").performClick()
                        onNode(hasText("1 month") and hasAnyAncestor(isDialog())).performClick()
                    },
                    PageState("cast options") {
                        it.settings.settings.value =
                            Settings(castThroughPhone = true, castFormat = CastFormat.Opus)
                        showSettingsPage(it, Destination.CastOptions)
                    },
                    PageState("cast options, audio format window") {
                        it.settings.settings.value = Settings(castThroughPhone = true)
                        showSettingsPage(it, Destination.CastOptions)
                        item("Audio format").performClick()
                    },
                    PageState("playback, Song artwork on") {
                        it.settings.settings.value = Settings(songArtwork = true)
                        showSettingsPage(it, Destination.Playback)
                    },
                    PageState("appearance") { showSettingsPage(it, Destination.Appearance) },
                    PageState("language") { showSettingsPage(it, Destination.Language) },
                    PageState("country") { showSettingsPage(it, Destination.Country) },
                    PageState("country, no match") {
                        showSettingsPage(it, Destination.Country)
                        onNode(hasSetTextAction()).performTextInput("xyzzy")
                    },
                    PageState("help") { showSettingsPage(it, Destination.Help) },
                    PageState("about") { showSettingsPage(it, Destination.About) },
                    PageState("about, debug log on") {
                        it.settings.debugLog.value = true
                        showSettingsPage(it, Destination.About)
                    },
                    PageState("licences") { showSettingsPage(it, Destination.Licences) },
                    PageState("licences, loading") {
                        showSettingsPage(it, Destination.Licences, io = StandardTestDispatcher())
                    },
                    PageState("licences, error") {
                        showSettingsPage(
                            it,
                            Destination.Licences,
                            licences = { throw FileNotFoundException() },
                        )
                    },
                    PageState("licences, empty") {
                        showSettingsPage(
                            it,
                            Destination.Licences,
                            licences = { "[]".byteInputStream() },
                        )
                    },
                    PageState("licence text") {
                        showSettingsPage(it, Destination.LicenceText("Apache-2.0"))
                    },
                    PageState("licence text, loading") {
                        showSettingsPage(
                            it,
                            Destination.LicenceText("Apache-2.0"),
                            io = StandardTestDispatcher(),
                        )
                    },
                    PageState("licence text, error") {
                        showSettingsPage(
                            it,
                            Destination.LicenceText("Apache-2.0"),
                            licenceText = { throw FileNotFoundException() },
                        )
                    },
                    PageState("licence text, empty") {
                        showSettingsPage(
                            it,
                            Destination.LicenceText("Apache-2.0"),
                            licenceText = { "".byteInputStream() },
                        )
                    },
                )
                .map { arrayOf(it) }
    }
}

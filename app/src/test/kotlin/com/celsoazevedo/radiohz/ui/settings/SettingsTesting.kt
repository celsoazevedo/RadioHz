package com.celsoazevedo.radiohz.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.celsoazevedo.radiohz.data.BackupRepository
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.ui.components.AppMenuActions
import com.celsoazevedo.radiohz.ui.components.DeleteHistoryViewModel
import com.celsoazevedo.radiohz.ui.components.LocalWindowLayout
import com.celsoazevedo.radiohz.ui.components.RecordedMenuActions
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import java.io.InputStream
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/**
 * Shows [page], one of the pages this feature builds, as its entry does, over [graph]'s fakes,
 * framed as the app frame would frame it, with the backup's messages, in [layout]. [documents]
 * stands in for the file picker's documents, [backup] for the graph's backup, [licences] opens the
 * list of libraries and [licenceText] a licence's text. Files are read and written on [io]. [menu]
 * is the app menu's actions.
 */
fun ComposeContentTestRule.showSettingsPage(
    graph: TestAppGraph,
    page: Destination = Destination.Settings,
    navigator: Navigator = RecordingNavigator(),
    layout: WindowLayout = WindowLayout(),
    style: SchemeStyle = SchemeStyle.Light,
    snackbars: SnackbarHostState = SnackbarHostState(),
    documents: Documents = FakeDocuments(),
    backup: BackupRepository = graph.backup,
    licences: () -> InputStream = { SAMPLE_LIBRARIES.byteInputStream() },
    licenceText: () -> InputStream = { SAMPLE_LICENCE.byteInputStream() },
    io: CoroutineDispatcher = TEST_IO,
    menu: AppMenuActions = RecordedMenuActions().actions,
) {
    showComponents(
        style,
        graph.logoStore,
        menu = menu,
        snackbars = snackbars,
        player = graph.player,
    ) {
        // As the frame does, so the page's transfers say how they went.
        TransferMessages(backup, snackbars)
        CompositionLocalProvider(LocalWindowLayout provides layout) {
            when (page) {
                Destination.Settings -> {
                    val model = viewModel {
                        SettingsViewModel(
                            graph.settings,
                            graph.favourites,
                            graph.cache,
                            graph.icecast,
                            backup,
                            graph.recordings,
                            graph.player,
                        )
                    }
                    val deleteHistory = viewModel {
                        DeleteHistoryViewModel(graph.history, graph.recordings, graph.player)
                    }
                    SettingsScreen(model, deleteHistory, navigator)
                }
                Destination.Appearance ->
                    AppearanceScreen(viewModel { AppearanceViewModel(graph.settings) }, navigator)
                Destination.Language -> LanguageScreen(navigator)
                Destination.Country ->
                    CountryScreen(
                        viewModel { CountryViewModel(graph.settings, graph.references) },
                        navigator,
                    )
                Destination.Sources ->
                    SourcesScreen(
                        viewModel {
                            SourcesViewModel(
                                graph.ownStations,
                                graph.settings,
                                graph.icecast,
                                graph.alarms,
                            )
                        },
                        navigator,
                    )
                Destination.Playback ->
                    PlaybackScreen(viewModel { PlaybackViewModel(graph.settings) }, navigator)
                Destination.RecordingOptions ->
                    RecordingOptionsScreen(
                        viewModel {
                            RecordingOptionsViewModel(
                                graph.settings,
                                graph.recordings,
                                graph.player,
                            )
                        },
                        navigator,
                    )
                Destination.AlarmDefaults ->
                    AlarmDefaultsScreen(
                        viewModel { AlarmDefaultsViewModel(graph.settings) },
                        navigator,
                    )
                Destination.CastOptions ->
                    CastOptionsScreen(viewModel { CastOptionsViewModel(graph.settings) }, navigator)
                Destination.ExportBackup ->
                    ExportBackupScreen(
                        viewModel {
                            ExportBackupViewModel(backup, graph.favourites, documents, io)
                        },
                        navigator,
                    )
                Destination.ImportBackup ->
                    ImportBackupScreen(
                        viewModel { ImportBackupViewModel(backup, documents, io) },
                        navigator,
                    )
                Destination.AddStation -> AddStationScreen(navigator)
                is Destination.StationForm ->
                    StationFormScreen(
                        viewModel {
                            StationFormViewModel(
                                page.stationId,
                                graph.ownStations,
                                graph.streamCheck,
                            )
                        },
                        page,
                        navigator,
                    )
                is Destination.EditStation ->
                    StationEditScreen(
                        viewModel {
                            StationEditViewModel(
                                page.stationId,
                                graph.stationEdits,
                                graph.ownStations,
                            )
                        },
                        page,
                        navigator,
                    )
                Destination.Help -> HelpScreen(navigator)
                Destination.About ->
                    AboutScreen(
                        viewModel { AboutViewModel(graph.settings, documents, { "Header" }, io) },
                        navigator,
                    )
                Destination.Licences ->
                    LicencesScreen(
                        viewModel { ReadingViewModel({ readLibraries(licences()) }, io) },
                        navigator,
                    )
                is Destination.LicenceText ->
                    LicenceTextScreen(
                        page.licence,
                        viewModel { ReadingViewModel({ readParagraphs(licenceText()) }, io) },
                        navigator,
                    )
                else -> error("$page is not a page of Settings and the menu")
            }
        }
    }
}

/** Leaves the app, as another app opens over it, does [meanwhile], and comes back to the page. */
fun AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity>
    .leaveTheAppAndComeBack(meanwhile: () -> Unit) {
    activityRule.scenario.moveToState(Lifecycle.State.CREATED)
    meanwhile()
    activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
    waitForIdle()
}

/**
 * Where screen tests read and write files: the main thread, which Robolectric runs and waitForIdle
 * waits for, so a test sees the result of a transfer as soon as the screen is idle.
 */
val TEST_IO = Dispatchers.Main

/**
 * Three libraries as the build's licence check lists them, out of order: two taken from the real
 * list, among them its one library under BSD-3-Clause, and kotlinx-coroutines-core without the name
 * the real list gives it, as the check lists a library whose metadata names none.
 */
val SAMPLE_LIBRARIES =
    """
    [
        {
            "groupId": "androidx.datastore",
            "artifactId": "datastore-preferences-external-protobuf",
            "version": "1.3.0",
            "name": "Preferences External Protobuf",
            "spdxLicenses": [{"identifier": "BSD-3-Clause", "name": "BSD 3-Clause \"New\" or \"Revised\" License", "url": "https://opensource.org/licenses/BSD-3-Clause"}],
            "scm": {"url": "https://cs.android.com/androidx/platform/frameworks/support"}
        },
        {
            "groupId": "org.jetbrains.kotlinx",
            "artifactId": "kotlinx-coroutines-core",
            "version": "1.11.0",
            "spdxLicenses": [{"identifier": "Apache-2.0", "name": "Apache License 2.0", "url": "https://www.apache.org/licenses/LICENSE-2.0"}]
        },
        {
            "groupId": "androidx.activity",
            "artifactId": "activity",
            "version": "1.13.0",
            "name": "Activity",
            "spdxLicenses": [{"identifier": "Apache-2.0", "name": "Apache License 2.0", "url": "https://www.apache.org/licenses/LICENSE-2.0"}],
            "scm": {"url": "https://cs.android.com/androidx/platform/frameworks/support"}
        }
    ]
    """
        .trimIndent()

/** The name the licence check gives BSD-3-Clause, the licence of one library in the real list. */
const val BSD_LICENCE_NAME = "BSD 3-Clause \"New\" or \"Revised\" License"

/**
 * A short licence text laid out as licence files are: a centred heading over two lines, indented
 * paragraphs wrapped by hand, and blank lines between them.
 */
val SAMPLE_LICENCE =
    """
                                  Sample Licence
                            Version 1.0, January 2026

    1. Definitions.

       "Licence" means these terms, written across
       several lines as licence files are.

    2. Grant. Anyone may use the work.
    """
        .trimIndent()

/** [SAMPLE_LICENCE] as its page shows it: a paragraph each, flowing. */
val SAMPLE_LICENCE_PARAGRAPHS =
    listOf(
        "Sample Licence Version 1.0, January 2026",
        "1. Definitions.",
        "\"Licence\" means these terms, written across several lines as licence files are.",
        "2. Grant. Anyone may use the work.",
    )

/** The pixels [this] node draws, to tell two of its states apart. */
fun SemanticsNodeInteraction.pixels(): List<Int> {
    val image = captureToImage().asAndroidBitmap()
    val pixels = IntArray(image.width * image.height)
    image.getPixels(pixels, 0, image.width, 0, 0, image.width, image.height)
    return pixels.toList()
}

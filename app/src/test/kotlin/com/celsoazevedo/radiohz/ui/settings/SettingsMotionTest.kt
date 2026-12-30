package com.celsoazevedo.radiohz.ui.settings

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.SettingsRepository
import com.celsoazevedo.radiohz.data.TransferOutcome
import com.celsoazevedo.radiohz.data.export
import com.celsoazevedo.radiohz.data.model.CastFormat
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.CountryChoice
import com.celsoazevedo.radiohz.data.model.IcecastStatus
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.testing.AnimationsRemoved
import com.celsoazevedo.radiohz.testing.MotionRule
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.assertInstant
import com.celsoazevedo.radiohz.testing.assertMotion
import com.celsoazevedo.radiohz.ui.RadioHzApp
import com.celsoazevedo.radiohz.ui.components.COUNTRIES_TAG
import com.celsoazevedo.radiohz.ui.components.DeleteHistoryViewModel
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.navigation.Destination
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Every change of state on Settings and its pages keeps the motion rules (docs/design-system.md,
 * motion; docs/features/settings-and-menu.md, motion), each walked in the real screen with its view
 * model over the app graph's fakes: on Settings, the items arriving with the settings, a value
 * changing in its row (also to one of another height at large text), the cache's size after Clear
 * cache, a backup export or import starting and ending, the questions, and Delete history leaving
 * no saved recording; on Recording options, its rows arriving, a value changing in place, Continue
 * after a pause switched, and Bitrate going and coming with FLAC; on Cast options, its rows coming
 * and going with Play through this device; on About, Export debug log coming and going with Debug
 * log; on Appearance, in the whole app, a theme, a mode, Pure black and the wallpaper colours
 * applying; on Country, a choice, the search narrowing the list, "No country has that name" and the
 * list replacing one another, and Automatic's country changing; and the licences' and a licence's
 * text's states. [SettingsMotionTest] checks each with the motion check;
 * [SettingsMotionWithoutAnimationsTest] checks that each is instant with animations removed.
 *
 * Each change is made by the test: the fakes answer on the main thread, and files are read on a
 * dispatcher the test runs, so a change lands on the first frames after the test makes it, never by
 * real time. Menus, the questions and the snackbar are Material's own and move as Material moves
 * them; the walks check that nothing behind them moves.
 */
abstract class SettingsWalks {
    protected abstract val compose: AndroidComposeTestRule<*, ComponentActivity>

    /**
     * Runs [change] and checks it against [rule], with the motion check; or, with animations
     * removed, checks that the screen, and the pixels of [area] if given, are as they settle three
     * frames after the last of [frames] frames the change takes to reach the screen.
     */
    protected abstract fun check(
        rule: MotionRule,
        area: SemanticsMatcher?,
        frames: Int,
        change: () -> Unit,
    )

    private val graph = TestAppGraph().withSampleData()

    private val documents = FakeDocuments()

    /** Where the licences are read: the test runs it with [read]. */
    private val io = StandardTestDispatcher()

    /**
     * Checks [change], named [what] in a failure. A view model's state reaches the screen through
     * work the main thread runs between frames, which the test's stopped clock leaves until the
     * next frame has drawn; it runs here, with the change, so that the screen composes the change
     * on its first frame, as a phone does.
     */
    private fun walk(
        what: String,
        rule: MotionRule,
        area: SemanticsMatcher? = rule.replacedArea,
        frames: Int = 1,
        change: () -> Unit,
    ) {
        try {
            check(rule, area, frames) {
                change()
                compose.waitForIdle()
            }
        } catch (failure: AssertionError) {
            throw AssertionError("$what: ${failure.message}", failure)
        }
    }

    // ---------------------------------------------------------------------------------------
    // Settings.
    // ---------------------------------------------------------------------------------------

    private fun showSettings() {
        graph.logoStore.usedBytes.value = 12_300_000
        graph.logoStore.keptBytes = 1_200_000
        compose.showSettingsPage(graph, documents = documents)
        compose.waitForIdle()
    }

    /** The items show at once, in their places, once the settings are read. */
    @Test
    fun theSettingsItemsComeAtOnceWhenRead() {
        val (settings, read) = heldSettings()
        compose.showComponents(logos = graph.logoStore, player = graph.player) {
            val model = viewModel {
                SettingsViewModel(
                    settings,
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
            SettingsScreen(model, deleteHistory, RecordingNavigator())
        }
        compose.waitForIdle()

        walk("The items read", MotionRule(AT_ONCE)) { read.value = true }
    }

    /**
     * Appearance's and Country's values change in place while the page shows, as when a backup is
     * imported, and Country's when Automatic finds a country and loses it. (A page that comes back
     * shows a value changed while it was away from its first frame: `PageComesBackCurrentTest`.)
     */
    @Test
    fun aValueChangesInPlace() {
        graph.settings.automaticCountry.value = null
        showSettings()

        walk("Appearance", fadeThrough(row("Appearance"))) {
            update { it.copy(wallpaperColours = true, mode = Mode.Dark) }
        }
        // The country joins "Automatic" on the line: no ink is the line's before alone, to compare.
        // At 200% the line takes a second line beside the row's icon, and the rows below move.
        val belowCountry = below(item("Country")) or hasAnyAncestor(row("Country"))
        walk(
            "Automatic finding a country",
            MotionRule(FADE_THROUGH_MILLIS, mayMove = belowCountry),
        ) {
            graph.settings.automaticCountry.value = Country("GB")
        }
        // At 200% the line goes back to one line: the row changes its height, and no area holds
        // the value replaced and keeps its size.
        val chosen =
            if (compose.density.fontScale > 1f) {
                MotionRule(VALUE_ROOM_MILLIS, mayMove = belowCountry)
            } else {
                fadeThrough(row("Country"))
            }
        walk("A country chosen", chosen) {
            update { it.copy(country = CountryChoice.Chosen(Country("PT"))) }
        }
    }

    /**
     * At large text a value can take another number of lines: its row changes its room smoothly,
     * and the rows below move with it.
     */
    @Test
    @Config(fontScale = 2f)
    fun aValueOfAnotherHeightChangesItsRoomSmoothly() {
        graph.settings.automaticCountry.value = Country("VC")
        showSettings()
        // The rows below, and the row's own icon, which moves steadily to its new centre.
        val belowCountry = below(item("Country")) or hasAnyAncestor(row("Country"))

        // The row changes its height: no area holds the value replaced and keeps its size.
        walk("A country chosen", MotionRule(VALUE_ROOM_MILLIS, mayMove = belowCountry)) {
            update { it.copy(country = CountryChoice.Chosen(Country("PT"))) }
        }
        walk("Automatic chosen", MotionRule(VALUE_ROOM_MILLIS, mayMove = belowCountry)) {
            update { it.copy(country = CountryChoice.Automatic) }
        }
    }

    /**
     * History switched off and on: Keep history closes its room under the switch and opens it
     * again, the rows below moving with its edge; the switch moves as Material's does. Recording's
     * switch does the same with Recording options, and Cast's with Cast options.
     */
    @Test
    fun aSwitchClosesAndOpensTheRowUnderIt() {
        showSettings()
        val moving = switch or below(item("History"))

        walk("History off", MotionRule(SWITCHED_ROW_MILLIS, mayMove = moving)) {
            item("History").tap()
        }
        walk("History on", MotionRule(SWITCHED_ROW_MILLIS, mayMove = moving)) {
            item("History").tap()
        }

        item("Recording").performScrollTo()
        val belowRecording = switch or below(item("Recording"))
        walk("Recording off", MotionRule(SWITCHED_ROW_MILLIS, mayMove = belowRecording)) {
            item("Recording").tap()
        }
        walk("Recording on", MotionRule(SWITCHED_ROW_MILLIS, mayMove = belowRecording)) {
            item("Recording").tap()
        }

        item("Cast").performScrollTo()
        val belowCast = switch or below(item("Cast"))
        walk("Cast off", MotionRule(SWITCHED_ROW_MILLIS, mayMove = belowCast)) {
            item("Cast").tap()
        }
        walk("Cast on", MotionRule(SWITCHED_ROW_MILLIS, mayMove = belowCast)) {
            item("Cast").tap()
        }
    }

    /** Clear cache: the space used changes in place, and the snackbar says what was cleared. */
    // Tall enough that the snackbar leaves Clear cache clear at every text size, as for a transfer.
    @Test
    @Config(qualifiers = "+h3000dp")
    fun theCacheSizeChangesInPlace() {
        showSettings()

        // The value's room narrows with it, which the check would take for the row's text sliding:
        // the row cannot be compared as a replaced area.
        walk("Clear cache", MotionRule(FADE_THROUGH_MILLIS, mayMove = snackbar), frames = MESSAGE) {
            item("Clear cache").performClick()
        }
    }

    /**
     * An export, from its page: "Exporting · 0%" and its progress indicator open their room under
     * Export backup, which moves up steadily in its row as the row's lines take their room; the
     * share done goes up in place; the room closes again when the export ends, and the snackbar
     * says how it went.
     */
    // Tall enough that the snackbar, which comes at the bottom of the window, leaves the row clear
    // at every text size: the page's last rows lie under it once scrolled to.
    @Test
    @Config(qualifiers = "+h3000dp")
    fun anExportInProgressOpensAndClosesItsLine() {
        lateinit var hold: CompletableDeferred<Unit>
        // Let go, the export ends at once, on this thread: another thread could be frames late.
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        showSettings()
        item("Export backup").performScrollTo()
        val transfers = fromTheTopOf(item("Export backup"))

        walk("Export starting", MotionRule(IN_PROGRESS_MILLIS, mayMove = transfers)) {
            hold = graph.backup.runningExport(scope, 0)
        }
        walk("Export going on", MotionRule(AT_ONCE)) { graph.backup.progress(45, 100) }
        walk(
            "Export ending",
            MotionRule(IN_PROGRESS_END_MILLIS, mayMove = transfers or snackbar, textArea = page),
            frames = MESSAGE,
        ) {
            hold.complete(Unit)
        }
    }

    /**
     * Import backup: the file read, what it holds opening its room under Choose a file and fading
     * in, as the Icecast directory's rows do; the question over the page; then, once the import
     * ends, that room closing again, and the snackbar saying how it went.
     */
    // Tall enough that the snackbar, which comes at the bottom of the window, leaves the rows clear
    // at every text size.
    @Test
    @Config(qualifiers = "+h1400dp")
    fun aFileReadOpensWhatItHoldsAndAnImportClosesIt() {
        documents.files[BACKUP] = runBlocking {
            java.io.ByteArrayOutputStream().also { graph.backup.export { it } }.toByteArray()
        }
        graph.backup.outcomeShown(TransferOutcome.Exported)
        compose.showSettingsPage(graph, Destination.ImportBackup, documents = documents)
        compose.waitForIdle()
        val choose = compose.onNode(hasClickAction() and hasText("Choose a file"))
        val belowChoose = below(choose)
        choose.performClick()

        walk("The file read", MotionRule(ROWS_OPEN_MILLIS, mayMove = belowChoose)) {
            answer(BACKUP)
        }
        walk("The question", MotionRule(AT_ONCE)) {
            compose
                .onNode(hasClickAction() and hasText("Import") and !hasAnyAncestor(isDialog()))
                .performScrollTo()
                .performClick()
        }
        walk(
            "Imported",
            MotionRule(ROWS_CLOSE_MILLIS, mayMove = belowChoose or snackbar, textArea = page),
            frames = MESSAGE,
        ) {
            compose.onNode(hasText("Import") and hasAnyAncestor(isDialog())).performClick()
        }
    }

    /**
     * Delete history: the window over the page, its question, then the snackbar. With the saved
     * recordings deleted, Delete recordings says there are none, its line opening its room under
     * its name, which moves up steadily, and the rows below moving with it.
     */
    // Tall enough that the snackbar leaves Delete recordings clear at every text size.
    @Test
    @Config(qualifiers = "+h1400dp")
    fun deletingHistoryAsksAndSaysSo() {
        showSettings()
        val deleteRecordings =
            hasAnyAncestor(row("Delete recordings")) or below(item("Delete recordings"))

        walk("The window", MotionRule(AT_ONCE)) { item("Delete history").performClick() }
        walk("The question", MotionRule(AT_ONCE)) {
            compose
                .onNode(hasText("Delete") and hasClickAction() and hasAnyAncestor(isDialog()))
                .performClick()
        }
        walk(
            "Deleted",
            MotionRule(IN_PROGRESS_MILLIS, mayMove = snackbar or deleteRecordings),
            frames = MESSAGE,
        ) {
            compose
                .onNode(hasText("Delete") and hasClickAction() and hasAnyAncestor(isDialog()))
                .performClick()
        }
    }

    // ---------------------------------------------------------------------------------------
    // Recording options.
    // ---------------------------------------------------------------------------------------

    private fun showRecordingOptions() {
        compose.showSettingsPage(graph, Destination.RecordingOptions)
        compose.waitForIdle()
    }

    /** The rows show at once, in their places, once the settings are read. */
    @Test
    fun recordingOptionsComeAtOnceWhenRead() {
        val (settings, read) = heldSettings()
        compose.showComponents(logos = graph.logoStore, player = graph.player) {
            RecordingOptionsScreen(
                viewModel { RecordingOptionsViewModel(settings, graph.recordings, graph.player) },
                RecordingNavigator(),
            )
        }
        compose.waitForIdle()

        walk("The rows read", MotionRule(AT_ONCE)) { read.value = true }
    }

    /** A choice made in its window: the window goes as Material's, the value fades through. */
    @Test
    fun aRecordingOptionChosenChangesInPlace() {
        showRecordingOptions()

        walk("The window", MotionRule(AT_ONCE)) { item("Recording format").tap() }
        walk("Always convert", MotionRule(FADE_THROUGH_MILLIS)) { item("Always convert").tap() }
    }

    /** Continue after a pause switched on and off: only the switch moves, as Material's does. */
    @Test
    fun continueAfterAPauseSwitchesInPlace() {
        showRecordingOptions()

        walk("On", MotionRule(SWITCH_MILLIS, mayMove = switch)) {
            item("Continue after a pause").tap()
        }
        walk("Off", MotionRule(SWITCH_MILLIS, mayMove = switch)) {
            item("Continue after a pause").tap()
        }
    }

    /**
     * FLAC chosen: Bitrate fades out as its room closes, under Converted format, whose value fades
     * through; Opus chosen again, it opens its room and fades in.
     */
    @Test
    fun bitrateGoesAndComesWithFlac() {
        showRecordingOptions()
        val belowFormat = below(item("Converted format"))

        item("Converted format").tap()
        compose.waitForIdle()
        walk("FLAC", MotionRule(ROWS_CLOSE_MILLIS, mayMove = belowFormat)) {
            item("FLAC").tap()
        }
        item("Converted format").tap()
        compose.waitForIdle()
        walk("Opus", MotionRule(ROWS_OPEN_MILLIS, mayMove = belowFormat)) { item("Opus").tap() }
    }

    // ---------------------------------------------------------------------------------------
    // Playback.
    // ---------------------------------------------------------------------------------------

    /**
     * Only on Wi-Fi opens its room under the switch, and closes it again: with its line under its
     * name it is, at 200% text, as tall as several rows, so it has their time.
     */
    @Test
    fun onlyOnWifiComesAndGoesWithSongArtwork() {
        compose.showSettingsPage(graph, Destination.Playback)
        compose.waitForIdle()
        val moving = switch or below(item("Song artwork"))

        walk("On", MotionRule(ROWS_OPEN_MILLIS, mayMove = moving)) {
            item("Song artwork").tap()
        }
        walk("Off", MotionRule(ROWS_CLOSE_MILLIS, mayMove = moving)) {
            item("Song artwork").tap()
        }
    }

    // ---------------------------------------------------------------------------------------
    // Cast options.
    // ---------------------------------------------------------------------------------------

    /** Audio format and Bitrate open their room under the switch, and close it again. */
    @Test
    fun whatIsSentComesAndGoesWithPlayThroughThisDevice() {
        update { it.copy(castFormat = CastFormat.Opus) }
        compose.showSettingsPage(graph, Destination.CastOptions)
        compose.waitForIdle()
        val moving = switch or below(item("Play through this device"))

        walk("On", MotionRule(SWITCHED_ROW_MILLIS, mayMove = moving)) {
            item("Play through this device").tap()
        }
        walk("Off", MotionRule(SWITCHED_ROW_MILLIS, mayMove = moving)) {
            item("Play through this device").tap()
        }
    }

    // ---------------------------------------------------------------------------------------
    // About.
    // ---------------------------------------------------------------------------------------

    /** Export debug log opens its room under the switch, and closes it again. */
    @Test
    fun exportDebugLogComesAndGoesWithDebugLog() {
        compose.showSettingsPage(graph, Destination.About)
        item("Debug log").performScrollTo()
        compose.waitForIdle()
        val moving = switch or below(item("Debug log"))

        walk("On", MotionRule(SWITCHED_ROW_MILLIS, mayMove = moving)) { item("Debug log").tap() }
        walk("Off", MotionRule(SWITCHED_ROW_MILLIS, mayMove = moving)) { item("Debug log").tap() }
    }

    // ---------------------------------------------------------------------------------------
    // Appearance, in the whole app, whose colours follow it.
    // ---------------------------------------------------------------------------------------

    private fun showAppearanceInTheApp() {
        compose.setContent { RadioHzApp(graph) }
        compose.onAllNodesWithContentDescription("More options").onFirst().performClick()
        compose.onNodeWithText("Settings").performClick()
        compose.onNode(hasText("Appearance") and hasClickAction()).performClick()
        compose.waitForIdle()
    }

    /** The page, tagged as the frame tags it. */
    private val appearancePage = hasTestTag(Destination.Appearance.toString())

    /** The page shows at once, in its place, once the settings are read. */
    @Test
    fun appearanceComesAtOnceWhenRead() {
        val (settings, read) = heldSettings()
        compose.showComponents(logos = graph.logoStore, player = graph.player) {
            AppearanceScreen(viewModel { AppearanceViewModel(settings) }, RecordingNavigator())
        }
        compose.waitForIdle()

        walk("The page read", MotionRule(AT_ONCE)) { read.value = true }
    }

    /**
     * A theme applies to the whole window at once, the swatches' ring and tick going to the one
     * chosen by a cross-fade, and nothing moves. The check sees colours only as pixels, so with
     * animations removed it checks that the page's pixels are as they settle.
     */
    @Test
    fun aThemeAppliesAtOnceAndMovesNothing() {
        showAppearanceInTheApp()

        walk("Pink", MotionRule(CROSSFADE_MILLIS), area = appearancePage) {
            swatch("Pink").tap()
        }
        walk("Graphite", MotionRule(CROSSFADE_MILLIS), area = appearancePage) {
            swatch("Graphite").tap()
        }
    }

    /**
     * A mode applies to the whole window at once and moves nothing: the buttons keep their shapes,
     * the one chosen and the one left changing only their colours, at the fast effects spring.
     */
    @Test
    fun aModeAppliesAtOnce() {
        showAppearanceInTheApp()

        walk("Dark", MotionRule(CROSSFADE_MILLIS), area = appearancePage) { item("Dark").tap() }
        walk("Light", MotionRule(CROSSFADE_MILLIS), area = appearancePage) { item("Light").tap() }
    }

    /** Pure black applies to the whole window at once; the switch moves as Material's does. */
    @Test
    fun pureBlackAppliesAtOnce() {
        update { it.copy(mode = Mode.Dark) }
        showAppearanceInTheApp()

        walk("On", MotionRule(SWITCH_MILLIS, mayMove = switch), area = appearancePage) {
            item("Pure black").tap()
        }
        walk("Off", MotionRule(SWITCH_MILLIS, mayMove = switch), area = appearancePage) {
            item("Pure black").tap()
        }
    }

    /**
     * Wallpaper colours switched on: the whole window takes the phone's colours at once, and the
     * swatches dim at once with them, moving nothing; off, the theme kept is back as at once. The
     * switch moves as Material's does.
     */
    @Test
    fun wallpaperColoursApplyAtOnceAndDimTheSwatchesInPlace() {
        showAppearanceInTheApp()

        walk("On", MotionRule(SWITCH_MILLIS, mayMove = switch), area = appearancePage) {
            item("Wallpaper colours").tap()
        }
        walk("Off", MotionRule(SWITCH_MILLIS, mayMove = switch), area = appearancePage) {
            item("Wallpaper colours").tap()
        }
    }

    // ---------------------------------------------------------------------------------------
    // Sources.
    // ---------------------------------------------------------------------------------------

    private fun showSources() {
        compose.showSettingsPage(graph, Destination.Sources)
        compose.waitForIdle()
    }

    /**
     * The Icecast directory switched on: its rows open their room under its switch and fade in, the
     * rows below moving down steadily; switched off, they fade out as their room closes. The switch
     * moves as Material's does.
     */
    @Test
    fun theIcecastDirectorysRowsOpenAndCloseTheirRoom() {
        showSources()
        val belowSwitch = below(item("Icecast directory"))

        walk("On", MotionRule(ROWS_OPEN_MILLIS, mayMove = belowSwitch or switch)) {
            item("Icecast directory").tap()
        }
        walk("Off", MotionRule(ROWS_CLOSE_MILLIS, mayMove = belowSwitch or switch)) {
            item("Icecast directory").tap()
        }
    }

    /**
     * The interval: its window over the page, then the one chosen fading through in place under
     * Update the list.
     */
    @Test
    fun anIntervalChosenChangesInPlace() {
        update { it.copy(icecastDirectory = true) }
        showSources()

        walk("The window", MotionRule(AT_ONCE)) { item("Update the list").tap() }
        walk("Every month", MotionRule(FADE_THROUGH_MILLIS)) { item("Every month").tap() }
    }

    /**
     * An update: "Updating" fades through in place under Last updated, and the Update button's word
     * cross-fades into the progress indicator, which turns by itself; as an update that fails ends,
     * "Not yet" fades through in place and the word comes back. As one that stores the list ends,
     * the time fades through in place and the button, still showing the progress indicator, fades
     * out in its place, its room kept. Nothing moves.
     */
    @Test
    fun anUpdateChangesLastUpdatedAndTheButtonInPlace() {
        update { it.copy(icecastDirectory = true) }
        showSources()
        val spinner = hasTestTag(ICECAST_SPINNER_TAG)

        walk("Update starting", MotionRule(FADE_THROUGH_MILLIS, movesByItself = spinner)) {
            graph.icecast.status.value = IcecastStatus(updating = true)
        }
        walk("Update failing", MotionRule(FADE_THROUGH_MILLIS, movesByItself = spinner)) {
            graph.icecast.status.value = IcecastStatus()
        }
        walk("Update starting again", MotionRule(FADE_THROUGH_MILLIS, movesByItself = spinner)) {
            graph.icecast.status.value = IcecastStatus(updating = true)
        }
        walk("Update storing the list", MotionRule(FADE_THROUGH_MILLIS, movesByItself = spinner)) {
            graph.icecast.status.value = IcecastStatus(updatedAt = SampleData.NOW)
        }
    }

    // ---------------------------------------------------------------------------------------
    // Country.
    // ---------------------------------------------------------------------------------------

    private fun showCountry() {
        compose.showSettingsPage(graph, Destination.Country)
        compose.waitForIdle()
    }

    private val search
        get() = compose.onNode(hasSetTextAction())

    /** The page shows at once, in its place, once the settings are read. */
    @Test
    fun countryComesAtOnceWhenRead() {
        val (settings, read) = heldSettings()
        compose.showComponents(logos = graph.logoStore, player = graph.player) {
            CountryScreen(
                viewModel { CountryViewModel(settings, graph.references) },
                RecordingNavigator(),
            )
        }
        compose.waitForIdle()

        walk("The page read", MotionRule(AT_ONCE)) { read.value = true }
    }

    /** A choice moves nothing: the radio buttons move as Material's do. */
    @Test
    fun aChoiceMovesNothing() {
        showCountry()

        walk("Albania", MotionRule(CHOICE_MILLIS)) { item("Albania").performClick() }
        walk("Automatic", MotionRule(CHOICE_MILLIS)) { item("Automatic").performClick() }
    }

    /**
     * Typing narrows the list at once, each search's list in place of the last, from its top, as
     * clearing the search brings the whole list back; Clear search cross-fades in the bar's room.
     * The first letter takes the line away, closing its room upwards, the bar and the list moving
     * up steadily with its edge; the bar emptied brings it back, opening its room as they move down
     * (with no keyboard up, as with a hardware keyboard).
     */
    @Test
    fun theSearchReplacesTheListInPlaceAndTheLineGoesAndComesBack() {
        graph.references.countries = WHOLE_LIST
        showCountry()
        val belowTheLine = below(compose.onNodeWithText(LINE))

        walk("Typing", MotionRule(LINE_GOES_MILLIS, mayMove = belowTheLine)) {
            search.performTextInput("al")
        }
        walk("Typing more", MotionRule(AT_ONCE)) { search.performTextInput("b") }
        val fromTheBar = fromTheTopOf(search)
        walk("Clearing", MotionRule(LINE_COMES_MILLIS, mayMove = fromTheBar)) {
            compose.onNodeWithContentDescription("Clear search").performClick()
        }
    }

    /**
     * The phone's keyboard rising takes the line away before anything is typed, and its going down
     * brings it back, the bar and the list moving with the line's edge.
     */
    @Test
    fun theLineGoesAsTheKeyboardRisesAndComesBackAsItGoesDown() {
        graph.references.countries = WHOLE_LIST
        showCountry()
        val belowTheLine = below(compose.onNodeWithText(LINE))

        walk("Keyboard up", MotionRule(LINE_GOES_MILLIS, mayMove = belowTheLine)) {
            keyboardUp(true)
        }
        val fromTheBar = fromTheTopOf(search)
        walk("Keyboard down", MotionRule(LINE_COMES_MILLIS, mayMove = fromTheBar)) {
            keyboardUp(false)
        }
    }

    /** The keyboard's room, as Android gives it to the window: shown or not. */
    private fun keyboardUp(up: Boolean) {
        val view = (compose.onRoot().fetchSemanticsNode().root as ViewRootForTest).view
        val insets =
            WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, if (up) 800 else 0))
                .setVisible(WindowInsetsCompat.Type.ime(), up)
                .build()
        compose.runOnUiThread { ViewCompat.dispatchApplyWindowInsets(view, insets) }
    }

    /**
     * "No country has that name" and the list replace one another in place, by fade-through, under
     * the field, which shows what is typed at once.
     */
    @Test
    fun noMatchAndTheListReplaceOneAnotherInPlace() {
        showCountry()
        search.performTextInput("x")
        compose.waitForIdle()
        val countries = hasTestTag(COUNTRIES_TAG)

        walk("No match", fadeThrough(countries)) { search.performTextInput("x") }
        walk("A match again", fadeThrough(countries)) { search.performTextReplacement("x") }
    }

    /**
     * Automatic's country found or lost changes its second line in place, the row changing its room
     * smoothly and the rows below moving with it: at large text, where the line saying where
     * Automatic looks takes more lines than a country's name.
     */
    @Test
    @Config(fontScale = 2f)
    fun automaticsCountryChangesInPlace() {
        graph.references.countries = WHOLE_LIST
        showCountry()
        val belowAutomatic = below(item("Automatic"))

        // The row changes its height: no area holds the value replaced and keeps its size.
        walk("Lost", MotionRule(VALUE_ROOM_MILLIS, mayMove = belowAutomatic)) {
            graph.settings.automaticCountry.value = null
        }
        walk("Found", MotionRule(VALUE_ROOM_MILLIS, mayMove = belowAutomatic)) {
            graph.settings.automaticCountry.value = Country("GB")
        }
    }

    // ---------------------------------------------------------------------------------------
    // The licences.
    // ---------------------------------------------------------------------------------------

    private var unreadable = false

    private fun showLicences() {
        compose.showSettingsPage(
            graph,
            Destination.Licences,
            licences = {
                if (unreadable) throw IOException("Unreadable")
                SAMPLE_LIBRARIES.byteInputStream()
            },
            io = io,
        )
        compose.waitForIdle()
    }

    /** Reads what is waiting to be read. */
    private fun read() = io.scheduler.advanceUntilIdle()

    private val licencesPage = hasTestTag(Destination.Licences.toString())

    /** The list replaces its loading indicator in place. */
    @Test
    fun theLicencesReplaceTheIndicatorInPlace() {
        showLicences()

        walk("Read", fadeThrough(licencesPage)) { read() }
    }

    /**
     * The error replaces the indicator, the indicator the error on Retry, and the list the
     * indicator, each in place. The indicator draws too little for the pages' check to compare.
     */
    @Test
    fun theErrorAndRetryReplaceOneAnotherInPlace() {
        unreadable = true
        showLicences()

        walk("Error", MotionRule(FADE_THROUGH_MILLIS), area = licencesPage) { read() }
        unreadable = false
        walk("Retry", MotionRule(FADE_THROUGH_MILLIS)) { item("Retry").performClick() }
        walk("Read again", MotionRule(FADE_THROUGH_MILLIS), area = licencesPage) { read() }
    }

    /** A licence's text replaces its loading indicator in place. */
    @Test
    fun aLicencesTextReplacesTheIndicatorInPlace() {
        val page = Destination.LicenceText("Apache-2.0")
        compose.showSettingsPage(graph, page, io = io)
        compose.waitForIdle()

        walk("Read", fadeThrough(hasTestTag(page.toString()))) { read() }
    }

    /**
     * A licence's text: the error replaces the indicator, the indicator the error on Retry, and the
     * text the indicator, each in place. The indicator draws too little for the pages' check to
     * compare.
     */
    @Test
    fun aLicencesTextErrorAndRetryReplaceOneAnotherInPlace() {
        val page = Destination.LicenceText("Apache-2.0")
        unreadable = true
        compose.showSettingsPage(
            graph,
            page,
            licenceText = {
                if (unreadable) throw IOException("Unreadable")
                SAMPLE_LICENCE.byteInputStream()
            },
            io = io,
        )
        compose.waitForIdle()
        val area = hasTestTag(page.toString())

        walk("Error", MotionRule(FADE_THROUGH_MILLIS), area = area) { read() }
        unreadable = false
        walk("Retry", MotionRule(FADE_THROUGH_MILLIS)) { item("Retry").performClick() }
        walk("Read again", MotionRule(FADE_THROUGH_MILLIS), area = area) { read() }
    }

    // ---------------------------------------------------------------------------------------

    /** The settings' fake, its settings read only once the flag it returns is set. */
    private fun heldSettings(): Pair<SettingsRepository, MutableStateFlow<Boolean>> {
        val read = MutableStateFlow(false)
        val settings =
            object : SettingsRepository by graph.settings {
                override val settings: Flow<Settings> =
                    combine(read.filter { it }, graph.settings.settings) { _, settings -> settings }
            }
        return settings to read
    }

    private fun update(transform: (Settings) -> Settings) {
        graph.settings.settings.value = transform(graph.settings.settings.value)
    }

    private fun fadeThrough(page: SemanticsMatcher) =
        MotionRule(FADE_THROUGH_MILLIS, replacedArea = page)

    private fun item(text: String): SemanticsNodeInteraction =
        compose.onNode(hasClickAction() and hasText(text))

    /** The row of the item [text], with all it holds, as the check finds nodes. */
    private fun row(text: String) = hasClickAction() and hasAnyDescendant(hasText(text))

    private fun swatch(name: String) =
        compose.onNode(hasContentDescription(name) and hasClickAction() and radio)

    /**
     * Taps the node by its click action, as a screen reader does: with no touch, so that no ripple
     * is drawn, which Android animates by itself, outside Compose's clock, so that a page's pixels
     * could not be compared.
     */
    private fun SemanticsNodeInteraction.tap() = performSemanticsAction(SemanticsActions.OnClick)

    /** Nodes that start below [node]'s lower edge. */
    private fun below(node: SemanticsNodeInteraction): SemanticsMatcher {
        val edge = node.fetchSemanticsNode().boundsInRoot.bottom
        // By position, not by bounds, which are empty for a row scrolled out of view.
        return SemanticsMatcher("below $edge") { it.positionInRoot.y >= edge }
    }

    /** [node] and the nodes that start below its upper edge. */
    private fun fromTheTopOf(node: SemanticsNodeInteraction): SemanticsMatcher {
        val edge = node.fetchSemanticsNode().boundsInRoot.top
        return SemanticsMatcher("from $edge") { it.positionInRoot.y >= edge }
    }

    /** The file picker, which Robolectric holds rather than opens, answers with [address]. */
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
    }

    private companion object {
        const val BACKUP = "content://documents/backup.json"

        /**
         * Countries few enough for Country's whole list to fit the window at every density and text
         * size the walks run at: a row pushed past the list's end leaves the semantics tree as it
         * passes the edge, so the check would see only the first frames of its move and take them
         * for a jump.
         */
        val WHOLE_LIST = listOf("AL", "DZ", "IE", "JP", "PT").map(::Country)

        /** Country's line, saying what the country is for. */
        const val LINE =
            "Sets the country the \"Stations\" tab puts first, and its \"Popular in\" section. " +
                "\"Automatic\" takes it from the SIM, the network or the device's region."

        val radio = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)

        /**
         * Pure black's, Wallpaper colours' and Continue after a pause's rows, whose switches move
         * as Material's do.
         */
        val switch = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)

        /** The snackbar, which comes and goes by Material's own motion. */
        val snackbar = SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss)

        /**
         * The page's own texts, without the snackbar's: at large text the Recording group lies
         * under the snackbar, which fades in over it as Material's does.
         */
        val page = hasScrollAction()

        /**
         * The frames a message takes to reach the snackbar after the change that causes it: the
         * page's state, then the snackbar's.
         */
        const val MESSAGE = 2

        // Each limit is the smallest, on the test clock's 16 ms frames, by which the change has
        // ended at every density and text size the walks run at; the check adds the frames before
        // an animation starts.

        /** A change with no animation: over by the first frame an animation would start on. */
        const val AT_ONCE = 0L

        /** Material's fade-through. */
        const val FADE_THROUGH_MILLIS = 300L

        /** A value of another height fading through as its row's room changes. */
        const val VALUE_ROOM_MILLIS = 336L

        /**
         * How far a transfer has gone, with its progress indicator, opening its room in its row and
         * fading in, the row's lines moving to their new centre.
         */
        const val IN_PROGRESS_MILLIS = 304L

        /** How far a transfer has gone closing its room, and the snackbar coming. */
        const val IN_PROGRESS_END_MILLIS = 304L

        /** The snackbar coming, by Material's own motion, after the frames its message takes. */
        const val SNACKBAR_MILLIS = 144L

        /**
         * A control cross-fading at the fast effects spring: a swatch's marks, the mode buttons'
         * colours, Clear search.
         */
        const val CROSSFADE_MILLIS = 96L

        /** Material's radio buttons, the one chosen filling its dot and the other emptying it. */
        const val CHOICE_MILLIS = 224L

        /** Material's switch moving its thumb. */
        const val SWITCH_MILLIS = 256L

        /** A row under a switch closing or opening its room, with the switch's thumb moving. */
        const val SWITCHED_ROW_MILLIS = 320L

        /** Country's line closing its room as it fades out, the bar and the list moving up. */
        const val LINE_GOES_MILLIS = 336L

        /**
         * Country's line opening its room as it fades in, the bar and the list moving down, as
         * Clear search fades out.
         */
        const val LINE_COMES_MILLIS = 304L

        /** The Icecast directory's rows opening their room under its switch and fading in. */
        const val ROWS_OPEN_MILLIS = 368L

        /** The Icecast directory's rows fading out as their room closes. */
        const val ROWS_CLOSE_MILLIS = 400L
    }
}

/** The walks with the motion check. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
open class SettingsMotionTest : SettingsWalks() {
    private val rule = createAndroidComposeRule<ComponentActivity>()

    override val compose: AndroidComposeTestRule<*, ComponentActivity> = rule

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(rule)

    override fun check(
        rule: MotionRule,
        area: SemanticsMatcher?,
        frames: Int,
        change: () -> Unit,
    ) = compose.assertMotion(rule, change)
}

/**
 * The walks at 420dpi, where a dp is not a whole number of pixels, so that rooms and lines round
 * unlike at xhdpi.
 */
@Config(qualifiers = "en-rGB-w411dp-h891dp-420dpi")
class SettingsMotionAt420dpiTest : SettingsMotionTest()

/** The walks with text at 200%, where values and labels take more lines. */
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi", fontScale = 2f)
class SettingsMotionAtLargeTextTest : SettingsMotionTest()

/**
 * The same walks with Android's Remove animations setting on (docs/quality.md): each change is
 * instant, pixels too where the walk names an area: the page's, as its colours change.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class SettingsMotionWithoutAnimationsTest : SettingsWalks() {
    private val rule =
        createAndroidComposeRule<ComponentActivity>(
            ComposeUiTestConfig(effectContext = AnimationsRemoved),
        )

    override val compose: AndroidComposeTestRule<*, ComponentActivity> = rule

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(rule)

    override fun check(
        rule: MotionRule,
        area: SemanticsMatcher?,
        frames: Int,
        change: () -> Unit,
    ) {
        if (frames == 1) return compose.assertInstant(area, change)
        // A change that reaches the screen over several frames: the check counts its three frames
        // from the last. The clock stays stopped until the check has taken its shot before.
        compose.mainClock.autoAdvance = false
        change()
        repeat(frames - 1) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }
        compose.assertInstant(area) {}
    }
}

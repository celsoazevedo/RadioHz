package com.celsoazevedo.radiohz.ui.recordings

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Theme
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer.Command
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerProgress
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.RadioPlayer
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.focusedLabel
import com.celsoazevedo.radiohz.testing.isScrolledToTheTop
import com.celsoazevedo.radiohz.testing.screenReaderStops
import com.celsoazevedo.radiohz.testing.useKeyboard
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.format.isolated
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Tab
import com.celsoazevedo.radiohz.ui.theme.ContrastLevel
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import com.celsoazevedo.radiohz.ui.theme.themeColorScheme
import java.io.IOException
import java.util.Locale
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The Recordings tab (docs/features/recordings.md): each state and action, accessible at the
 * default text size and at 200%. Times are 24-hour (en-GB) at SampleData.NOW in UTC. The tab is the
 * same single list at every window size, so one size is tested. The density is a phone's: at mdpi
 * the Accessibility Test Framework estimates the colour of small text from its blurred edges and
 * reports a contrast lower than the colours give.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xxhdpi")
class RecordingsScreenTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph().withSampleData()
    private val app = ApplicationProvider.getApplicationContext<Application>()

    private val aac = SampleData.recordingAac
    private val aacWhen = "Today, 16:30"
    private val aacLine = "$aacWhen · 32:10 · 23MB"
    private val aacName = SampleData.rightToLeft.name

    /** The station's name as the labels and the question give it. */
    private val aacLabel = isolated(aacName, Locale.UK)
    private val longLine = "Thu 3 Dec, 18:30 · 2:13:02 · 191MB"

    private fun show(player: RadioPlayer = graph.player) {
        graph.player.progress.value = SampleData.recordingProgress
        compose.showRecordings(graph, player = player)
    }

    private fun text(text: String) = compose.onNodeWithText(text)

    /**
     * docs/features/recordings.md, actions: the third tab tapped while History shows Recordings
     * takes the list back to its top, the open player staying open; another tab's does nothing.
     */
    @Test
    fun theTabTappedAgainScrollsTheListToItsTopAndLeavesThePlayerOpen() {
        val many = Array(30) { aac.copy(id = 100L + it, uri = "content://media/$it") }
        graph.recordingIndex.put(*many)
        graph.player.progress.value = SampleData.recordingProgress
        val reselections = MutableSharedFlow<Tab>(extraBufferCapacity = 1)
        compose.showRecordings(graph, reselections = reselections)
        val list = compose.onNode(hasScrollToIndexAction())
        compose.onAllNodesWithText(aacLine).onFirst().performClick()
        slider().assertIsDisplayed()
        list.performScrollToIndex(25)

        reselections.tryEmit(Tab.Favourites)
        compose.waitForIdle()
        list.assert(!isScrolledToTheTop())
        reselections.tryEmit(Tab.History)
        compose.waitForIdle()

        list.assert(isScrolledToTheTop())
        slider().assertIsDisplayed()
    }

    private fun label(label: String) = compose.onNodeWithContentDescription(label)

    private fun openAac() {
        text(aacLine).performClick()
        compose.waitForIdle()
    }

    private fun slider() = label("Position")

    private fun hasState(state: String) =
        SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, state)

    private fun hasClickLabel(label: String) =
        SemanticsMatcher("click label $label") {
            it.config.getOrNull(SemanticsActions.OnClick)?.label == label
        }

    // States

    @Test
    fun loadingShowsALoadingIndicator() {
        graph.recordingIndex.reads.value = Reads.Hang
        show()

        label("Loading").assertIsDisplayed()
        compose.assertAccessible()
    }

    @Test
    fun withNoRecordingsItSaysHowToMakeOne() {
        val graph = TestAppGraph()
        compose.showRecordings(graph)

        text("No recordings yet").assertIsDisplayed()
        text("To record a station, play it and press the record button in the player.")
            .assertIsDisplayed()
        compose.assertAccessible()
    }

    @Test
    fun aReadThatFailsSaysSoAndRetryReadsAgain() {
        graph.recordingIndex.reads.value = Reads.Fail
        show()

        text("Could not read your recordings").assertIsDisplayed()
        compose.assertAccessible()

        graph.recordingIndex.reads.value = Reads.Answer
        text("Retry").performClick()

        text(aacLine).assertIsDisplayed()
    }

    @Test
    fun theListShowsTheTotalTheRecordingInProgressThenTheSavedOnes() {
        show()

        text("226MB").assertIsDisplayed()
        text("3 files · 2\u00A0hrs, 58\u00A0mins").assertIsDisplayed()
        text("Music/RadioHz").assertIsDisplayed()
        text("41GB free").assertIsDisplayed()
        text("Recording · 12:48").assertIsDisplayed()
        label("Stop recording").assertIsDisplayed()
        text("Saved").assertIsDisplayed()
        text(aacName).assertIsDisplayed()
        text(aacLine).assertIsDisplayed()
        text(longLine).assertIsDisplayed()
        label("More options for the recording of $aacLabel from $aacWhen").assertIsDisplayed()
        compose.assertAccessible()
    }

    // Names in right-to-left text (docs/text.md, translation)

    /** An Arabic station's name leaves the English labels and question left to right. */
    @Test
    fun anArabicStationsNameIsIsolatedInTheLabelsAndTheQuestion() {
        show()
        label("More options for the recording of $aacLabel from $aacWhen").performClick()
        text("Delete").performClick()
        text(
                "The recording of $aacLabel from $aacWhen will be deleted from this device. " +
                    "This cannot be undone.",
            )
            .assertIsDisplayed()
    }

    /**
     * In a right-to-left language every station's name in a label is set apart, an English one too.
     * Dhivehi, which the app has no translation into, keeps the labels in English.
     */
    @Test
    @Config(qualifiers = "dv-rMV-w411dp-h891dp-xxhdpi")
    fun inDhivehiAnEnglishStationsNameIsIsolatedInTheLabelsAndTheQuestion() {
        show()
        val name = isolated(SampleData.longName.name, Locale.forLanguageTag("dv-MV"))
        fun labelled(start: String) = compose.onNode(hasContentDescription(start, substring = true))

        labelled("More options for the recording of $name from ").performClick()
        text("Delete").performClick()
        compose
            .onNode(hasText("The recording of $name from ", substring = true))
            .assertIsDisplayed()
    }

    /**
     * A screen reader reads a saved recording, then says a tap opens its player; then its three-dot
     * button.
     */
    @Test
    fun aSavedRecordingSaysATapOpensItsPlayer() {
        show()

        val stops = compose.screenReaderStops()
        val name = SampleData.longName.name
        val row = stops.indexOf("$name, $longLine {click: Open the player, long click: Select}")
        assertTrue(stops.joinToString("\n"), row >= 0)
        assertEquals(
            "More options for the recording of $name from Thu 3 Dec, 18:30 [button] {click}",
            stops[row + 1],
        )
    }

    /**
     * A screen reader reads the total as one item, then the folder with the free space as one
     * button, and says a tap opens the folder.
     */
    @Test
    fun theTotalCardReadsTheTotalThenTheFolderAsAButton() {
        show()

        val stops = compose.screenReaderStops()
        assertEquals(
            listOf(
                "226MB, 3 files · 2\u00A0hrs, 58\u00A0mins",
                "Music/RadioHz, 41GB free [button] {click: Open the folder}",
            ),
            stops.take(2),
        )
    }

    @Test
    fun theFolderCardOpensTheFolderInTheFilesApp() {
        val snackbars = SnackbarHostState()
        graph.player.progress.value = SampleData.recordingProgress
        compose.showRecordings(graph, snackbars = snackbars)

        text("Music/RadioHz").performClick()
        compose.waitForIdle()

        val view = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, view.action)
        assertEquals(
            Uri.parse(
                "content://com.android.externalstorage.documents/document/primary%3AMusic%2FRadioHz",
            ),
            view.data,
        )
        assertEquals("vnd.android.document/directory", view.type)
        assertNull(snackbars.currentSnackbarData)
    }

    /**
     * With no app that opens a folder by its address, the Files app opens at the top of the shared
     * storage, and the snackbar says where to go.
     */
    @Test
    fun withNoAppForTheFolderItOpensTheFilesAppAtTheTopAndSaysWhereToGo() {
        shadowOf(app).checkActivities(true)
        val files = ComponentName("com.example.files", "com.example.files.FilesActivity")
        shadowOf(app.packageManager).run {
            addActivityIfNotPresent(files)
            addIntentFilterForActivity(
                files,
                IntentFilter(Intent.ACTION_VIEW).apply {
                    addCategory(Intent.CATEGORY_DEFAULT)
                    addDataType("vnd.android.document/root")
                },
            )
        }
        val snackbars = SnackbarHostState()
        graph.player.progress.value = SampleData.recordingProgress
        compose.showRecordings(graph, snackbars = snackbars)

        text("Music/RadioHz").performClick()
        compose.waitForIdle()

        val view = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, view.action)
        assertEquals(
            Uri.parse("content://com.android.externalstorage.documents/root/primary"),
            view.data,
        )
        assertEquals("vnd.android.document/root", view.type)
        assertNull(shadowOf(app).nextStartedActivity)
        assertEquals(
            "Open the Files app and go to Music/RadioHz",
            snackbars.currentSnackbarData?.visuals?.message,
        )
    }

    /** With no file manager at all, the snackbar still says where to go. */
    @Test
    fun withNoFileManagerItSaysWhereToGo() {
        shadowOf(app).checkActivities(true)
        val snackbars = SnackbarHostState()
        graph.player.progress.value = SampleData.recordingProgress
        compose.showRecordings(graph, snackbars = snackbars)

        text("Music/RadioHz").performClick()
        compose.waitForIdle()

        assertNull(shadowOf(app).nextStartedActivity)
        assertEquals(
            "Open the Files app and go to Music/RadioHz",
            snackbars.currentSnackbarData?.visuals?.message,
        )
    }

    @Test
    fun withNothingInProgressThereIsNoRecordingCard() {
        val graph = TestAppGraph()
        graph.recordingIndex.put(aac, SampleData.recordingLongName)
        compose.showRecordings(graph)

        compose.onNode(hasText("Recording", substring = true)).assertDoesNotExist()
        label("Stop recording").assertDoesNotExist()
        text("2 files · 2\u00A0hrs, 45\u00A0mins").assertIsDisplayed()
    }

    /**
     * One recording alone: the total writes its size as its row does, in one form, without a space
     * (docs/text.md, text in the app).
     */
    @Test
    fun theTotalWritesASizeAsTheRowDoes() {
        val graph = TestAppGraph()
        graph.recordingIndex.put(aac)
        compose.showRecordings(graph)

        text(aacLine).assertIsDisplayed()
        text("23MB").assertIsDisplayed()
    }

    @Test
    fun theRecordingInProgressAndTheTotalCountOnceASecond() {
        show()

        graph.player.progress.value =
            PlayerProgress(recorded = 14.minutes, recordedBytes = 14_000_000)

        text("Recording · 14:00").assertIsDisplayed()
        text("228MB").assertIsDisplayed()
        text("3 files · 2\u00A0hrs, 59\u00A0mins").assertIsDisplayed()
    }

    @Test
    fun theRecordingInProgressReadsAsOneItemWithTheDotAndTheWord() {
        show()

        val node = text("Recording · 12:48").fetchSemanticsNode()
        val texts = node.config[SemanticsProperties.Text].map { it.text }
        assertEquals(listOf(SampleData.harbourJazz.name, "Recording · 12:48"), texts)
    }

    // Actions

    @Test
    fun openingTheTabDropsRecordingsWhoseFileHasGone() {
        graph.player.missingRecordings += SampleData.recordingLongName.id
        show()

        text(longLine).assertDoesNotExist()
        assertTrue(Command.RemoveMissingRecordings in graph.player.commands)
    }

    @Test
    fun showingTheTabAgainInTheSameHistoryChecksTheFilesOnce() {
        var shown by mutableStateOf(true)
        compose.showComponents(logos = graph.logoStore, player = graph.player) {
            // The view model outlives the tab's content, as it lives in History's entry while the
            // user switches between History's tabs.
            val model = viewModel { RecordingsViewModel(graph.recordings, graph.player) }
            if (shown) RecordingsScreen(model, RecordingNavigator())
        }
        compose.waitForIdle()

        shown = false
        compose.waitForIdle()
        shown = true
        compose.waitForIdle()

        text(aacLine).assertIsDisplayed()
        assertEquals(1, graph.player.commands.count { it == Command.RemoveMissingRecordings })
    }

    /** docs/features/recordings.md, actions: Stop asks first, and Cancel leaves it recording. */
    @Test
    fun stopAsksFirstThenStopsTheRecording() {
        graph.player.state.value = SampleData.recording
        show()

        label("Stop recording").performClick()
        text("Stop the recording?").assertIsDisplayed()
        text("Cancel").performClick()
        assertTrue(Command.StopRecording !in graph.player.commands)
        label("Stop recording").performClick()
        text("Stop").performClick()

        assertTrue(Command.StopRecording in graph.player.commands)
        text("Stop the recording?").assertDoesNotExist()
    }

    @Test
    fun tappingASavedRecordingOpensTheInlinePlayerUnderItsRow() {
        show()

        openAac()

        text(aacName).assertIsDisplayed()
        text(aacLine).assertIsDisplayed()
        slider().assertIsDisplayed().assertIsNotEnabled().assert(hasState("0:00 of 32:10"))
        label("Back 10 seconds").assertIsNotEnabled()
        label("Play").assertIsEnabled()
        label("Forward 10 seconds").assertIsNotEnabled()
        label("More options for the recording of $aacLabel from $aacWhen").assertIsDisplayed()
        compose.assertAccessible()
    }

    @Test
    fun tappingTheOpenRecordingsRowClosesThePlayer() {
        show()
        openAac()
        compose.onNode(hasText(aacLine) and hasClickLabel("Close the player")).assertIsDisplayed()

        text(aacLine).performClick()
        compose.waitForIdle()

        slider().assertDoesNotExist()
        label("More options for the recording of $aacLabel from $aacWhen").assertIsDisplayed()
        compose.onNode(hasText(aacLine) and hasClickLabel("Open the player")).assertIsDisplayed()
        openAac()
        slider().assertIsDisplayed()
    }

    /**
     * A screen reader reads the open recording's row as one item, then says a tap closes the
     * player; then its three-dot button, then the player.
     */
    @Test
    fun theOpenRecordingsRowSaysATapClosesThePlayer() {
        show()
        openAac()

        val stops = compose.screenReaderStops()
        val row = stops.indexOf("$aacName, $aacLine {click: Close the player, long click: Select}")
        assertTrue(stops.joinToString("\n"), row >= 0)
        assertEquals(
            "More options for the recording of $aacLabel from $aacWhen [button] {click}",
            stops[row + 1],
        )
        assertTrue(stops[row + 2], stops[row + 2].startsWith("Position"))
    }

    // On a window with the Now playing pane, the pane is the player.

    /** A window with the pane: a tablet held sideways. */
    private val paneWindow = WindowLayout(width = WidthClass.Expanded, large = true)

    private fun showBesideThePane() {
        graph.player.progress.value = SampleData.recordingProgress
        compose.showRecordings(graph, layout = paneWindow)
    }

    @Test
    @Config(qualifiers = "en-rGB-w1184dp-h800dp-xxhdpi")
    fun besideThePaneATapPlaysTheRecordingAndOpensNoPlayer() {
        showBesideThePane()
        compose.onNode(hasText(aacLine) and hasClickLabel("Play")).assertIsDisplayed()

        openAac()

        slider().assertDoesNotExist()
        assertEquals(Command.PlayRecording(aac.id), graph.player.commands.last())
        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "en-rGB-w1184dp-h800dp-xxhdpi")
    fun besideThePaneTheRecordingPlayingIsMarkedAsPlayingAndATapPausesIt() {
        graph.player.state.value = SampleData.playingRecording
        showBesideThePane()

        text(aacLine).assertDoesNotExist()
        val row = compose.onNode(hasText(aacName) and hasClickLabel("Pause"))
        row.assert(hasText("Playing now"))
        val scheme = themeColorScheme(Theme.Blue, ContrastLevel.Standard, SchemeStyle.Light)
        val pixels = row.captureToImage().toPixelMap()
        assertEquals(scheme.primaryContainer, pixels[4, pixels.height / 2])
        slider().assertDoesNotExist()
        compose.assertAccessible()

        row.performClick()

        assertEquals(Command.Pause, graph.player.commands.last())
    }

    /** Paused, the recording loaded is a row as any other, and a tap plays it on. */
    @Test
    @Config(qualifiers = "en-rGB-w1184dp-h800dp-xxhdpi")
    fun besideThePaneTheRecordingPausedIsNotMarkedAndATapPlaysItOn() {
        graph.player.state.value = SampleData.playingRecording.copy(status = PlayerStatus.Paused)
        showBesideThePane()

        text("Playing now").assertDoesNotExist()
        openAac()

        slider().assertDoesNotExist()
        assertEquals(Command.Play, graph.player.commands.last())
    }

    @Test
    fun tappingAnotherRecordingMovesThePlayerThere() {
        show()
        openAac()

        text(longLine).performClick()

        compose.onAllNodes(hasContentDescription("Position")).assertCountEquals(1)
        slider().assert(hasState("0:00 of 2:13:02"))
    }

    @Test
    fun playPlaysTheRecordingThroughTheSharedAction() {
        show()
        openAac()

        label("Play").performClick()

        assertEquals(Command.PlayRecording(aac.id), graph.player.commands.last())
    }

    @Test
    fun playWhileRecordingAsksFirst() {
        graph.player.state.value = SampleData.recording
        show()
        openAac()

        label("Play").performClick()
        text("Stop the recording?").assertIsDisplayed()
        compose.assertAccessible()
        assertTrue(graph.player.commands.none { it is Command.PlayRecording })

        text("Play").performClick()

        assertEquals(Command.PlayRecording(aac.id), graph.player.commands.last())
    }

    @Test
    fun theRecordingLoadedShowsItsPositionAndPauses() {
        graph.player.state.value = SampleData.playingRecording
        show()
        graph.player.progress.value = PlayerProgress(position = 16.minutes + 42.seconds)
        openAac()

        slider().assertIsEnabled().assert(hasState("16:42 of 32:10"))
        label("Pause").performClick()

        assertEquals(Command.Pause, graph.player.commands.last())
        compose.assertAccessible()
    }

    @Test
    fun theRecordingLoadedAndPausedPlaysOn() {
        graph.player.state.value = SampleData.playingRecording.copy(status = PlayerStatus.Paused)
        show()
        openAac()

        label("Play").performClick()

        assertEquals(Command.Play, graph.player.commands.last())
    }

    @Test
    fun aRecordingThatCannotBePlayedSaysSoOnce() {
        graph.player.state.value = SampleData.playingRecording
        show()
        openAac()
        // There before it says anything, as a live region is read when it changes.
        val line = statusLine()

        graph.player.state.value = SampleData.playingRecording.copy(status = PlayerStatus.Error)
        compose.waitForIdle()

        val now = statusLine()
        assertEquals(line.id, now.id)
        // What it holds, as services read it: the line's kept room is laid out but never placed.
        val texts =
            now.children
                .filter { it.layoutInfo.isPlaced }
                .flatMap { it.config[SemanticsProperties.Text] }
                .map { it.text }
        assertEquals(listOf("Could not play this recording"), texts)
        text("Could not play this recording").assertIsDisplayed()
        label("Play").assertIsDisplayed()
        compose.assertAccessible()
    }

    @Test
    fun anotherRecordingThatCannotBePlayedIsNotShownOnTheOneOpen() {
        val other = SampleData.playingRecording.item as PlayerItem.SavedRecording
        graph.player.state.value =
            SampleData.playingRecording.copy(
                item = PlayerItem.SavedRecording(other.recording.copy(id = 999)),
                status = PlayerStatus.Error,
            )
        show()
        openAac()

        text("Could not play this recording").assertDoesNotExist()
    }

    /**
     * After an error the slider and the 10-second buttons still move the recording: they choose
     * where Play tries again from.
     */
    @Test
    fun afterAnErrorTheSliderAndTheButtonsStillSeek() {
        graph.player.state.value = SampleData.playingRecording.copy(status = PlayerStatus.Error)
        show()
        graph.player.progress.value = PlayerProgress(position = 16.minutes + 42.seconds)
        openAac()
        text("Could not play this recording").assertIsDisplayed()

        slider().assertIsEnabled()
        label("Forward 10 seconds").assertIsEnabled().performClick()
        slider().performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(600f)) }

        assertEquals(
            listOf(Command.SeekTo(16.minutes + 52.seconds), Command.SeekTo(10.minutes)),
            graph.player.commands.filterIsInstance<Command.SeekTo>(),
        )
    }

    /**
     * Opened on the recording the player has loaded, the slider and its times start where the
     * recording is, on the first frame they are drawn, not at the start.
     */
    @Test
    fun openedOnTheRecordingLoadedTheSliderStartsWhereItIs() {
        graph.player.state.value = SampleData.playingRecording
        show()
        graph.player.progress.value = PlayerProgress(position = 16.minutes + 42.seconds)

        // Frame by frame with the clock stopped, up to the first on which the slider shows.
        compose.mainClock.autoAdvance = false
        text(aacLine).performClick()
        var first: String? = null
        repeat(10) {
            if (first != null) return@repeat
            compose.mainClock.advanceTimeByFrame()
            first =
                compose
                    .onAllNodes(hasContentDescription("Position"))
                    .fetchSemanticsNodes()
                    .singleOrNull()
                    ?.config
                    ?.get(SemanticsProperties.StateDescription)
        }
        compose.mainClock.autoAdvance = true

        assertEquals(
            "The slider's first frame did not read where the recording is",
            "16:42 of 32:10",
            first,
        )
    }

    /** The open player's status line: the one polite live region that is not a button. */
    private fun statusLine() =
        compose
            .onAllNodes(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.LiveRegion,
                    LiveRegionMode.Polite,
                ) and !hasClickAction(),
            )
            .fetchSemanticsNodes()
            .single()

    @Test
    fun thePositionFollowsThePlayer() {
        graph.player.state.value = SampleData.playingRecording
        show()
        openAac()

        graph.player.progress.value = PlayerProgress(position = 20.minutes)

        slider().assert(hasState("20:00 of 32:10"))
    }

    @Test
    fun theSliderMovesToTheTimeChosen() {
        graph.player.state.value = SampleData.playingRecording
        show()
        openAac()

        slider().performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(600f)) }

        assertEquals(Command.SeekTo(10.minutes), graph.player.commands.last())
    }

    @Test
    fun theTenSecondButtonsMoveBackAndForward() {
        graph.player.state.value = SampleData.playingRecording
        show()
        graph.player.progress.value = PlayerProgress(position = 16.minutes + 42.seconds)
        openAac()

        label("Back 10 seconds").performClick()
        label("Forward 10 seconds").performClick()

        assertEquals(
            listOf(
                Command.SeekTo(16.minutes + 32.seconds),
                Command.SeekTo(16.minutes + 52.seconds),
            ),
            graph.player.commands.filterIsInstance<Command.SeekTo>(),
        )
    }

    @Test
    fun shareOnARowSendsTheFileWithAReadGrant() {
        show()

        openMenu()
        text("Share").performClick()

        val send = chosen(Intent.ACTION_SEND)
        assertEquals("audio/aac", send.type)
        @Suppress("DEPRECATION")
        assertEquals(Uri.parse(aac.uri), send.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
        assertEquals(Uri.parse(aac.uri), send.clipData?.getItemAt(0)?.uri)
        assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
    }

    @Test
    fun shareAndOpenGrantReadAccessToTheOneFileAlone() {
        show()
        openMenu()
        text("Share").performClick()
        openMenu()
        text("Open with another app").performClick()

        val others =
            Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
        repeat(2) {
            // The chooser passes its clip data and grant on to the app chosen.
            val chooser = shadowOf(app).nextStartedActivity
            assertEquals(1, chooser.clipData?.itemCount)
            assertEquals(Uri.parse(aac.uri), chooser.clipData?.getItemAt(0)?.uri)
            assertTrue(chooser.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
            assertEquals(0, chooser.flags and others)
            @Suppress("DEPRECATION")
            val target = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
            assertEquals(0, target.flags and others)
        }
    }

    /** The menu is the same while the player is open under the row. */
    @Test
    fun shareWithThePlayerOpenSendsTheMp3File() {
        show()
        text(longLine).performClick()

        label("More options for the recording of ${SampleData.longName.name} from Thu 3 Dec, 18:30")
            .performClick()
        text("Share").performClick()

        val send = chosen(Intent.ACTION_SEND)
        assertEquals("audio/mpeg", send.type)
        assertEquals(Uri.parse(SampleData.recordingLongName.uri), send.clipData?.getItemAt(0)?.uri)
    }

    @Test
    fun openWithAnotherAppOpensTheFileWithAReadGrant() {
        show()
        openAac()

        openMenu()
        text("Open with another app").performClick()

        val view = chosen(Intent.ACTION_VIEW)
        assertEquals(Uri.parse(aac.uri), view.data)
        assertEquals("audio/aac", view.type)
        assertTrue(view.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
    }

    @Test
    fun withNoAppToTakeTheFileTheAppAddsNoMessageOfItsOwn() {
        // On a phone Android's chooser always opens, and says itself when no app can take the
        // file. Here the test runtime refuses to start the chooser, which the app shrugs off.
        shadowOf(app).checkActivities(true)
        val snackbars = SnackbarHostState()
        graph.player.progress.value = SampleData.recordingProgress
        compose.showRecordings(graph, snackbars = snackbars)

        openMenu()
        text("Share").performClick()
        openMenu()
        text("Open with another app").performClick()
        compose.waitForIdle()

        assertNull(snackbars.currentSnackbarData)
    }

    @Test
    fun theMenuOffersShareOpenWithAnotherAppDetailsAndDelete() {
        show()

        openMenu()

        text("Share").assertIsDisplayed()
        text("Open with another app").assertIsDisplayed()
        text("Details").assertIsDisplayed()
        text("Delete").assertIsDisplayed()
        compose.assertAccessible()
    }

    @Test
    fun detailsOpensTheRecordingsDetails() {
        val navigator = RecordingNavigator()
        compose.showRecordings(graph, navigator = navigator)

        openMenu()
        text("Details").performClick()

        assertEquals(listOf(Destination.RecordingDetails(aac.id)), navigator.calls)
    }

    @Test
    fun deleteAsksFirstThenDeletesThroughThePlayer() {
        show()
        openAac()

        openMenu()
        text("Delete").performClick()
        text("Delete this recording?").assertIsDisplayed()
        text(
                "The recording of $aacLabel from $aacWhen will be deleted from this device. " +
                    "This cannot be undone.",
            )
            .assertIsDisplayed()
        compose.assertAccessible()
        text("Delete").performClick()
        compose.waitForIdle()

        assertTrue(Command.DeleteRecording(aac.id) in graph.player.commands)
        text(aacLine).assertDoesNotExist()
        text("2 files · 2\u00A0hrs, 25\u00A0mins").assertIsDisplayed()
        text("Recording deleted").assertIsDisplayed()
    }

    @Test
    fun cancellingDeleteKeepsTheRecording() {
        show()
        openAac()

        openMenu()
        text("Delete").performClick()
        text("Cancel").performClick()

        text("Delete this recording?").assertDoesNotExist()
        assertTrue(graph.player.commands.none { it is Command.DeleteRecording })
        text(aacLine).assertIsDisplayed()
        text("Recording deleted").assertDoesNotExist()
    }

    @Test
    fun aFailedDeleteSaysSo() {
        val player =
            object : RadioPlayer by graph.player {
                override suspend fun deleteRecording(recordingId: Long) = throw IOException()
            }
        show(player)
        openAac()

        openMenu()
        text("Delete").performClick()
        text("Delete").performClick()

        text("Could not make the change. Please try again.").assertIsDisplayed()
        text(aacLine).assertIsDisplayed()
        text("Recording deleted").assertDoesNotExist()
    }

    // Keyboard and screen readers

    /** The position the slider seeks to after [action] on it, the recording loaded at 16:42. */
    private fun seekAfter(action: () -> Unit): Duration {
        graph.player.state.value = SampleData.playingRecording
        show()
        graph.player.progress.value = PlayerProgress(position = 16.minutes + 42.seconds)
        openAac()
        action()
        compose.waitForIdle()
        return graph.player.commands.filterIsInstance<Command.SeekTo>().single().position
    }

    @Test
    fun theArrowKeysMoveTheSliderByAHundredthOfTheLength() {
        // 32:10 is 1,930 seconds: a hundredth is 19.3 seconds, on from 16:42 (1,002 seconds).
        val position = seekAfter {
            compose.useKeyboard()
            slider().requestFocus().performKeyInput { pressKey(Key.DirectionRight) }
        }

        assertEquals(1021L, position.inWholeSeconds)
    }

    @Test
    fun tabMovesThroughTheInlinePlayerInTheOrderShown() {
        graph.player.state.value = SampleData.playingRecording
        show()
        openAac()
        compose.useKeyboard()
        text(aacLine).requestFocus()

        val order =
            List(7) {
                compose.onRoot().performKeyInput { pressKey(Key.Tab) }
                compose.focusedLabel()
            }

        assertEquals(
            listOf(
                "More options for the recording of $aacLabel from $aacWhen",
                "Position",
                "Back 10 seconds",
                "Pause",
                "Forward 10 seconds",
                "${SampleData.longName.name}, $longLine",
                "More options for the recording of ${SampleData.longName.name} from Thu 3 Dec, 18:30",
            ),
            order,
        )
    }

    @Test
    fun aScreenReadersAdjustMovesTheSliderByATwentiethOfTheLength() {
        // As TalkBack's volume keys or swipe up do: 1,930 seconds over 20 is 96.5, from 1,002.
        val position = seekAfter {
            val node = slider().fetchSemanticsNode()
            val view = (node.root as ViewRootForTest).view
            val provider = view.accessibilityNodeProvider!!
            assertTrue(provider.performAction(node.id, ACTION_SCROLL_FORWARD, null))
        }

        assertEquals(1098L, position.inWholeSeconds)
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun theMediaControlsAreNotMirroredRightToLeft() {
        // Media controls follow the direction of the recording played, not of the language:
        // back on the left, forward on the right, the slider filling from the left.
        val position = seekAfter {
            val back = label("Back 10 seconds").fetchSemanticsNode().boundsInRoot
            val play = label("Pause").fetchSemanticsNode().boundsInRoot
            val forward = label("Forward 10 seconds").fetchSemanticsNode().boundsInRoot
            assertTrue("$back, $play, $forward", back.right <= play.left)
            assertTrue("$back, $play, $forward", play.right <= forward.left)
            compose.useKeyboard()
            slider().requestFocus().performKeyInput { pressKey(Key.DirectionRight) }
        }

        assertEquals(1021L, position.inWholeSeconds)
    }

    // At 200% text

    @Test
    @Config(fontScale = 2f)
    fun isAccessibleAtLargeText() {
        show()
        compose.assertAccessible()
    }

    @Test
    @Config(fontScale = 2f)
    fun theInlinePlayerIsAccessibleAtLargeText() {
        graph.player.state.value = SampleData.playingRecording
        show()
        openAac()
        compose.assertAccessible()
    }

    @Test
    @Config(fontScale = 2f)
    fun theDeleteQuestionIsAccessibleAtLargeText() {
        show()
        openAac()
        openMenu()
        text("Delete").performClick()
        compose.assertAccessible()
    }

    @Test
    @Config(fontScale = 2f)
    fun theEmptyStateIsAccessibleAtLargeText() {
        compose.showRecordings(TestAppGraph())
        compose.assertAccessible()
    }

    private fun openMenu() {
        label("More options for the recording of $aacLabel from $aacWhen").performClick()
        compose.waitForIdle()
    }

    /** The intent Android's chooser was asked to offer, checked to be [action]. */
    private fun chosen(action: String): Intent {
        val chooser = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION")
        val target = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertNotNull(target)
        assertEquals(action, target!!.action)
        return target
    }
}

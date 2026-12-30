package com.celsoazevedo.radiohz.ui.player

import android.app.Application
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.LiveRegionMode.Companion.Polite
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.FavouriteRepository
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer.Command
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerProgress
import com.celsoazevedo.radiohz.playback.PlayerState
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.SongState
import com.celsoazevedo.radiohz.playback.StreamCodec
import com.celsoazevedo.radiohz.playback.StreamFormat
import com.celsoazevedo.radiohz.playback.cast.FakeCastOutput
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.answerRemoveQuestion
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.assertNoRemoveQuestion
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.testing.assertRemoveQuestion
import com.celsoazevedo.radiohz.testing.screenReaderStops
import com.celsoazevedo.radiohz.testing.string
import com.celsoazevedo.radiohz.ui.components.LOADING_RING_TAG
import com.celsoazevedo.radiohz.ui.components.RecordedMenuActions
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.format.isolated
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Features
import com.celsoazevedo.radiohz.ui.navigation.HistoryTab
import java.io.IOException
import java.util.Locale
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Now playing (docs/features/player.md): each state and action, the menu, the pane, and the layouts
 * of each window size, accessible at the default text size and at 200%.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class NowPlayingScreenTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph().withSampleData()
    private val navigator = RecordingNavigator()
    private val app = ApplicationProvider.getApplicationContext<Application>()

    private fun show(
        state: PlayerState = SampleData.playing,
        progress: PlayerProgress = PlayerProgress(),
        layout: WindowLayout = WindowLayout(),
        pane: Boolean = false,
        menu: RecordedMenuActions = RecordedMenuActions(),
        features: Features = Features(),
    ) {
        graph.player.state.value = state
        graph.player.progress.value = progress
        compose.showNowPlaying(
            graph,
            navigator,
            layout,
            pane,
            menu = menu.actions,
            features = features,
        )
    }

    private fun text(text: String) = compose.onNodeWithText(text)

    private fun label(label: String) = compose.onNodeWithContentDescription(label)

    /** The loading ring in the status line, which shows while the player loads its station. */
    private fun statusRing() =
        compose.onNode(
            hasTestTag(LOADING_RING_TAG) and hasAnyAncestor(hasTestTag(PLAYER_STATUS_TAG)),
            useUnmergedTree = true,
        )

    /** Opens the menu of the button labelled [label]. */
    private fun openMenu(label: String) {
        label(label).performClick()
        compose.waitForIdle()
    }

    // States

    @Test
    fun playingShowsTheStationTheSongAndTheControls() {
        show()

        text("Harbour Jazz").assertIsDisplayed()
        text("Bristol · MP3 128 kbps").assertIsDisplayed()
        text("Low Tide").assertIsDisplayed()
        text("Blue Pier Quartet").assertIsDisplayed()
        label("Remove from favourites").assertIsDisplayed()
        label("Sleep timer").assertIsDisplayed()
        label("Pause").assertIsDisplayed()
        label("Record").assertIsEnabled()
        compose.onNode(hasText("Recording", substring = true)).assertDoesNotExist()
        // A station has no position.
        label("Position").assertDoesNotExist()
        label("Back 10 seconds").assertDoesNotExist()
        label("Forward 10 seconds").assertDoesNotExist()
        compose.assertAccessible()
    }

    @Test
    fun theStationLineShowsWhatIsKnown() {
        show(SampleData.playing.copy(item = PlayerItem.LiveStation(SampleData.riversideClassical)))
        text("Porto").assertIsDisplayed()
    }

    /**
     * Item 3: a saved station's line, the user's own or an Icecast copy, has no label of where it
     * came from, as radio-browser's stations' have none.
     */
    @Test
    fun aSavedStationsLineHasNoLabel() {
        val mine = SampleData.harbourJazz.copy(source = StationSource.Own)
        show(SampleData.playing.copy(item = PlayerItem.LiveStation(mine)))
        text("Bristol · MP3 128 kbps").assertIsDisplayed()
        compose.onNodeWithText("Your station", substring = true).assertDoesNotExist()

        val copy = mine.copy(source = StationSource.Icecast)
        graph.player.state.value = SampleData.playing.copy(item = PlayerItem.LiveStation(copy))
        compose.waitForIdle()
        text("Bristol · MP3 128 kbps").assertIsDisplayed()
        compose.onNodeWithText("Icecast", substring = true).assertDoesNotExist()
    }

    /**
     * Item 3: radio-browser's format and bitrate until the player has read the stream's, then the
     * stream's, in one change, in place: the listing never comes back, nor shows with the stream's.
     */
    @Test
    fun theStationLineTakesTheStreamsFormatOnceKnown() {
        val connecting = SampleData.playing.copy(status = PlayerStatus.Connecting)
        show(connecting)
        text("Bristol · MP3 128 kbps").assertIsDisplayed()

        graph.player.state.value = connecting.copy(streamFormat = StreamFormat(StreamCodec.Aac, 0))
        compose.waitForIdle()
        text("Bristol · AAC 128 kbps").assertIsDisplayed()
        text("Bristol · MP3 128 kbps").assertDoesNotExist()

        graph.player.state.value =
            SampleData.playing.copy(streamFormat = StreamFormat(StreamCodec.Aac, 96_000))
        compose.waitForIdle()
        text("Bristol · AAC 96 kbps").assertIsDisplayed()
        text("Bristol · MP3 128 kbps").assertDoesNotExist()
    }

    /**
     * The line keeps its room while nothing is known of the station's place, format and bitrate, so
     * that the name stays where it is when the stream's format comes.
     */
    @Test
    fun theNameKeepsItsPlaceWhenTheStreamsFormatComes() {
        val unknown =
            SampleData.riversideClassical.copy(
                state = "",
                countryCode = "",
                codec = "",
                bitrate = 0,
            )
        val connecting =
            SampleData.playing.copy(
                item = PlayerItem.LiveStation(unknown),
                status = PlayerStatus.Connecting,
            )
        show(connecting)
        val before = text(unknown.name).getUnclippedBoundsInRoot()

        graph.player.state.value = connecting.copy(streamFormat = StreamFormat(StreamCodec.Aac, 0))
        compose.waitForIdle()

        text("AAC").assertIsDisplayed()
        assertEquals(before, text(unknown.name).getUnclippedBoundsInRoot())
    }

    @Test
    fun connectingShowsALoadingIndicatorAndWaitsForTheFormat() {
        show(SampleData.connecting)

        text("Connecting").assertIsDisplayed()
        statusRing().assertIsDisplayed()
        label("Pause").assertIsDisplayed()
        label("Record").assertIsNotEnabled()
        text("This station's format cannot be recorded").assertDoesNotExist()
        compose.assertAccessible()
    }

    @Test
    fun reconnectingShowsALoadingIndicator() {
        show(SampleData.playing.copy(status = PlayerStatus.Reconnecting))

        text("Reconnecting").assertIsDisplayed()
        statusRing().assertIsDisplayed()
        label("Pause").assertIsDisplayed()
    }

    @Test
    fun pausedOffersPlay() {
        show(SampleData.playing.copy(status = PlayerStatus.Paused))

        label("Play").assertIsDisplayed()
        label("Pause").assertDoesNotExist()
        text("Low Tide").assertIsDisplayed()
        statusRing().assertDoesNotExist()
    }

    @Test
    fun waitingForTheNetworkIsNotAnError() {
        show(SampleData.playing.copy(status = PlayerStatus.WaitingForNetwork))

        text("Waiting for network").assertIsDisplayed()
        statusRing().assertIsDisplayed()
        text("Could not play this station").assertDoesNotExist()
        label("Pause").assertIsDisplayed()
    }

    @Test
    fun anErrorSaysSoAndRetryIsPlay() {
        show(SampleData.playing.copy(status = PlayerStatus.Error))

        text("Could not play this station").assertIsDisplayed()
        label("Play").assertIsDisplayed()
        // It names the station, as a page beside the pane can show a Retry of its own.
        label("Retry Harbour Jazz").assert(hasText("Retry")).performClick()

        assertEquals(listOf(Command.Play), graph.player.commands)
        compose.assertAccessible()
    }

    @Test
    fun aSongNotKnownYetShowsNothing() {
        show(SampleData.connecting.copy(status = PlayerStatus.Playing))

        text("No song info").assertDoesNotExist()
        compose.onNode(hasText("Low Tide") or hasText("Blue Pier Quartet")).assertDoesNotExist()
    }

    @Test
    fun aStationThatSendsNoSongInformationSaysSo() {
        show(SampleData.playingNoSongInfo)

        text("No song info").assertIsDisplayed()
    }

    @Test
    fun aSongThatCouldNotBeSplitShowsTheStationsText() {
        val text = "Station identification and evening news headlines"
        show(SampleData.playing.copy(song = SongState.Known(Song(text, null, null))))

        text(text).assertIsDisplayed()
    }

    @Test
    fun recordingShowsStopAndTheTimeAndSize() {
        show(SampleData.recording, SampleData.recordingProgress)

        label("Stop recording").assertIsDisplayed()
        label("Record").assertDoesNotExist()
        text("Recording · 12:48 · 12MB").assertIsDisplayed()
        compose.assertAccessible()
    }

    @Test
    fun theRecordingLineCountsOnceASecond() {
        show(SampleData.recording, SampleData.recordingProgress)

        graph.player.progress.value =
            PlayerProgress(recorded = 12.minutes + 49.seconds, recordedBytes = 12_316_000)

        text("Recording · 12:49 · 12MB").assertIsDisplayed()
    }

    @Test
    fun aFormatThatCannotBeRecordedDisablesRecordWithTheReason() {
        show(SampleData.playingNoSongInfo)

        label("Record").assertIsNotEnabled()
        text("This station's format cannot be recorded").assertIsDisplayed()
        compose.assertAccessible()
    }

    @Test
    fun aSavedRecordingShowsItsStationDateAndPositionWithoutAStationsControls() {
        show(SampleData.playingRecording, PlayerProgress(position = 16.minutes + 42.seconds))

        text("راديو المدينة").assertIsDisplayed()
        text("Saved recording · Today, 16:30").assertIsDisplayed()
        label("Position")
            .assertIsDisplayed()
            .assertIsEnabled()
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.StateDescription,
                    "16:42 of 32:10",
                ),
            )
        label("Back 10 seconds").assertIsDisplayed()
        label("Forward 10 seconds").assertIsDisplayed()
        label("Pause").performClick()
        label("Record").assertDoesNotExist()
        label("Sleep timer").assertDoesNotExist()
        label("Add to favourites").assertDoesNotExist()
        label("Remove from favourites").assertDoesNotExist()
        compose.onNode(hasText("Show songs played", substring = true)).assertDoesNotExist()
        assertEquals(listOf(Command.Pause), graph.player.commands)
        compose.assertAccessible()
    }

    @Test
    fun aSavedRecordingThatCannotBePlayedSaysSoOnceAndPlayTriesAgain() {
        show(SampleData.playingRecording.copy(status = PlayerStatus.Error))

        // One line, in a polite live region, so screen readers hear it once as it appears.
        compose
            .onAllNodes(hasText("Could not play this recording"))
            .assertCountEquals(1)
            .onFirst()
            .assertIsDisplayed()
            .assert(
                hasAnyAncestor(
                    SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, Polite),
                ),
            )
        compose.onNode(hasText("Retry", substring = true)).assertDoesNotExist()
        label("Play").performClick()

        assertEquals(listOf(Command.Play), graph.player.commands)
        compose.assertAccessible()
    }

    /**
     * The error takes about the room of the playing line and a button, so a small phone shows it,
     * as it shows the playing state, without scrolling: 360 by 640 dp less the status bar, the
     * bottom bar and the navigation bar.
     */
    @Test
    @Config(qualifiers = "w360dp-h512dp-xhdpi")
    fun onASmallPhoneTheErrorFitsWithoutScrolling() {
        show(SampleData.playing.copy(status = PlayerStatus.Error))

        val ranges =
            compose
                .onAllNodes(
                    SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange),
                )
                .fetchSemanticsNodes()
                .map { it.config[SemanticsProperties.VerticalScrollAxisRange].maxValue() }
        assertEquals(listOf(0f), ranges)
        compose.assertAccessible()
    }

    @Test
    fun favouritesThatCannotBeReadHideOnlyTheHeart() {
        graph.favourites.reads.value = Reads.Fail
        show()

        text("Harbour Jazz").assertIsDisplayed()
        label("Add to favourites").assertDoesNotExist()
        label("Remove from favourites").assertDoesNotExist()
        label("Pause").assertIsDisplayed()
        compose.assertAccessible()
    }

    @Test
    fun withNothingLoadedThePageSaysSoAndCloses() {
        show(PlayerState())

        text("Nothing is playing").assertIsDisplayed()
        text("Choose a station to start listening.").assertIsDisplayed()
        label("Close player").performClick()

        assertEquals(listOf<Any>(RecordingNavigator.BACK), navigator.calls)
        compose.assertAccessible()
    }

    @Test
    fun aPhoneCallShowsPausedAndPlayIsLeftToThePlayer() {
        // During a call the player reports paused and ignores Play until the call ends.
        show(SampleData.playing.copy(status = PlayerStatus.Paused))

        label("Play").performClick()

        assertEquals(listOf(Command.Play), graph.player.commands)
        text("Could not play this station").assertDoesNotExist()
    }

    // Actions

    @Test
    fun closeReturnsToThePageUnderneath() {
        show()

        label("Close player").performClick()

        assertEquals(listOf<Any>(RecordingNavigator.BACK), navigator.calls)
    }

    @Test
    fun theHeartAsksBeforeARemovalAndCancelKeepsTheFavourite() {
        show()

        label("Remove from favourites").performClick()

        compose.assertRemoveQuestion("Harbour Jazz")
        compose.assertAccessible()
        compose.answerRemoveQuestion(remove = false)
        compose.assertNoRemoveQuestion()
        label("Remove from favourites").assertIsDisplayed()
        assertEquals(SampleData.favourites, graph.favourites.current)
    }

    @Test
    fun removeRemovesTheFavouriteAndUndoPutsItBackInItsPlace() {
        show()

        label("Remove from favourites").performClick()
        compose.answerRemoveQuestion()

        text("Harbour Jazz removed from favourites").assertIsDisplayed()
        label("Add to favourites").assertIsDisplayed()
        assertTrue(graph.favourites.current.none { it.station == SampleData.harbourJazz })

        text("Undo").performClick()
        label("Remove from favourites").assertIsDisplayed()
        assertEquals(SampleData.favourites, graph.favourites.current)
    }

    @Test
    fun theHeartAddsWithAMessageAndUndoRemovesItAgain() {
        graph.favourites.put(SampleData.favourites.drop(1))
        show()

        label("Add to favourites").performClick()

        compose.assertNoRemoveQuestion()
        text("Harbour Jazz added to favourites").assertIsDisplayed()
        label("Remove from favourites").assertIsDisplayed()
        assertTrue(graph.favourites.current.any { it.station == SampleData.harbourJazz })

        text("Undo").performClick()
        label("Add to favourites").assertIsDisplayed()
        assertTrue(graph.favourites.current.none { it.station == SampleData.harbourJazz })
    }

    @Test
    fun aSecondChangeReplacesTheFirstMessage() {
        show()

        label("Remove from favourites").performClick()
        compose.answerRemoveQuestion()
        label("Add to favourites").performClick()

        text("Harbour Jazz removed from favourites").assertDoesNotExist()
        text("Harbour Jazz added to favourites").assertIsDisplayed()
        text("Undo").performClick()
        assertTrue(graph.favourites.current.none { it.station == SampleData.harbourJazz })
    }

    @Test
    fun aFailedFavouriteChangeShowsTheMessage() {
        val failing =
            object : FavouriteRepository by graph.favourites {
                override suspend fun remove(stationId: String) = throw IOException()
            }
        graph.player.state.value = SampleData.playing
        compose.showNowPlaying(graph, navigator, favourites = failing)

        label("Remove from favourites").performClick()
        compose.answerRemoveQuestion()

        text("Could not make the change. Please try again.").assertIsDisplayed()
        text("Harbour Jazz removed from favourites").assertDoesNotExist()
        label("Remove from favourites").assertIsDisplayed()
    }

    @Test
    fun theSongOpensTracksForTheStation() {
        show()

        text("Low Tide").performClick()

        assertEquals(
            listOf(Destination.History(HistoryTab.Tracks, SampleData.harbourJazz.id)),
            navigator.calls,
        )
    }

    @Test
    fun theSongReadsAsOneItemThatSaysWhereItLeads() {
        show()

        val song = compose.onNode(hasText("Low Tide") and hasClickAction()).fetchSemanticsNode()

        assertEquals(
            listOf("Low Tide", "Blue Pier Quartet"),
            song.config.getOrNull(SemanticsProperties.Text)?.map { it.text },
        )
        assertEquals(
            "Show songs played on Harbour Jazz",
            song.config.getOrNull(SemanticsActions.OnClick)?.label,
        )
    }

    /** The button opens the sleep timer's sheet (SleepTimerSheetTest). */
    @Test
    fun theSleepTimerButtonOpensItsSheet() {
        show()

        label("Sleep timer").performClick()
        compose.waitForIdle()

        compose.onNode(isDialog()).assertExists()
        text("After").assertIsDisplayed()
        assertEquals(emptyList<Command>(), graph.player.commands)
    }

    @Test
    fun theSleepTimerButtonShowsTheTimeLeft() {
        show(
            SampleData.playing.copy(sleepTimerSet = true),
            PlayerProgress(sleepTimerLeft = 29.minutes + 59.seconds),
        )

        label("Sleep timer: 29:59 left").assertIsDisplayed()
        graph.player.progress.value = PlayerProgress(sleepTimerLeft = 29.minutes + 58.seconds)
        label("Sleep timer: 29:58 left").assertIsDisplayed()
        label("Sleep timer: 29:58 left").performClick()
        compose.waitForIdle()
        text("Turn off").assertIsDisplayed()
    }

    @Test
    fun playOrPausePausesAndPlays() {
        show()
        label("Pause").performClick()
        graph.player.state.value = SampleData.playing.copy(status = PlayerStatus.Paused)
        label("Play").performClick()

        assertEquals(listOf(Command.Pause, Command.Play), graph.player.commands)
    }

    /**
     * docs/playback.md, ending a recording: Pause never asks, though it ends the recording unless
     * Continue after a pause is on.
     */
    @Test
    fun pauseWhileRecordingAsksNothing() {
        show(SampleData.recording, SampleData.recordingProgress)

        label("Pause").performClick()

        compose.onNode(isDialog()).assertDoesNotExist()
        assertEquals(listOf(Command.Pause), graph.player.commands)
    }

    /** docs/features/player.md, actions: Record and Stop each ask first; Cancel does nothing. */
    @Test
    fun recordAndStopAskFirst() {
        show()
        label("Record").performClick()
        text("Start recording?").assertIsDisplayed()
        text("Harbour Jazz will be recorded until you stop the recording.").assertIsDisplayed()
        compose.assertAccessible()
        inDialog("Cancel").performClick()
        label("Record").performClick()
        inDialog("Record").performClick()
        assertEquals(listOf(Command.StartRecording), graph.player.commands)

        graph.player.state.value = SampleData.recording
        label("Stop recording").performClick()
        text("Stop the recording?").assertIsDisplayed()
        compose.assertAccessible()
        inDialog("Cancel").performClick()
        label("Stop recording").performClick()
        inDialog("Stop").performClick()

        assertEquals(listOf(Command.StartRecording, Command.StopRecording), graph.player.commands)
        text("Stop the recording?").assertDoesNotExist()
    }

    /** The button of the dialog on screen labelled [text]. */
    private fun inDialog(text: String) =
        compose.onNode(hasText(text) and hasClickAction() and hasAnyAncestor(isDialog()))

    // The pane and the window sizes

    @Test
    @Config(qualifiers = "w400dp-h800dp-xhdpi")
    fun thePaneIsHeadedNowPlayingWithTheMenuAndNoCloseButton() {
        show(SampleData.recording, SampleData.recordingProgress, pane = true)

        text("Now playing").assertIsDisplayed()
        label("More options for Now playing").assertIsDisplayed()
        label("Close player").assertDoesNotExist()
        text("Harbour Jazz").assertIsDisplayed()
        label("Stop recording").assertIsDisplayed()
        text("Recording · 12:48 · 12MB").assertIsDisplayed()
        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "w400dp-h800dp-xhdpi")
    fun thePaneWithNothingPlayingShowsTheEmptyState() {
        show(PlayerState(), pane = true)

        text("Now playing").assertIsDisplayed()
        text("Nothing is playing").assertIsDisplayed()
        text("Choose a station to start listening.").assertIsDisplayed()
        compose.assertAccessible()
        openMenu("More options for Now playing")
        text("Station details").assertDoesNotExist()
        text("Edit station").assertDoesNotExist()
        text("Recording details").assertDoesNotExist()
        text("Settings").assertIsDisplayed()
        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "w700dp-h1000dp-xhdpi")
    fun mediumWindowsShowACentredColumn() {
        show(layout = WindowLayout(width = WidthClass.Medium))

        val name = bounds("Harbour Jazz")
        val play = bounds("Pause", byLabel = true)
        assertTrue("$name", name.left >= 130f)
        assertEquals(350f, (play.left + play.right) / 2, 1f)
        compose.assertAccessible()
    }

    /**
     * Where the artwork, the station and the controls stand on a page [layout] shows: the room
     * between the top bar and the artwork, between the artwork and the station's name, and between
     * Play or Pause and the page's bottom, in dp.
     */
    private fun gaps(layout: WindowLayout, pane: Boolean = false): Triple<Float, Float, Float> {
        show(layout = layout, pane = pane)
        val node = compose.onNode(hasTestTag(ARTWORK_TAG)).fetchSemanticsNode()
        val density = node.layoutInfo.density.density
        val artwork = node.boundsInRoot
        val top = if (pane) bounds("Now playing").bottom else bounds("Close player", true).bottom
        val bottom = compose.onRoot().getBoundsInRoot().bottom.value - if (pane) 8f else 0f
        return Triple(
            artwork.top / density - top,
            bounds("Harbour Jazz").top - artwork.bottom / density,
            bottom - bounds("Pause", byLabel = true).bottom,
        )
    }

    /** The bounds of the node tagged [tag], in dp. */
    private fun dpBounds(tag: String): Rect {
        val node = compose.onNode(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNode()
        val density = node.layoutInfo.density.density
        val px = node.boundsInRoot
        return Rect(px.topLeft / density, px.size / density)
    }

    /**
     * On a page of medium width taller than the artwork at its largest needs, as a tablet held
     * upright, the artwork, the station and the controls stand together in the middle of the room
     * under the top bar, with no band between the artwork and the station.
     */
    @Test
    @Config(qualifiers = "w704dp-h1280dp-xhdpi")
    fun aTallMediumPageCentresTheArtworkAndTheRestAsOneGroup() {
        val (above, between, below) = gaps(WindowLayout(width = WidthClass.Medium))

        // The artwork's gap and the room over the name's first line.
        assertTrue("$between", between < 24f)
        assertTrue("$above, $below", above > 200f && below > 200f)
        assertEquals(above - ABOVE_THE_ARTWORK, below - BELOW_THE_CONTROLS, 1f)
        compose.assertAccessible()
    }

    /**
     * Centred, the controls still keep their place as the song takes more lines: the text grows
     * upwards and the artwork moves.
     */
    @Test
    @Config(qualifiers = "w704dp-h1280dp-xhdpi")
    fun onATallMediumPageTheControlsKeepTheirPlaceAsTheSongTakesMoreLines() {
        show(layout = WindowLayout(width = WidthClass.Medium))
        val pause = bounds("Pause", byLabel = true)
        val name = bounds("Harbour Jazz")

        val long =
            "A song with a title long enough to take three lines or more on this page, " +
                "and then some more words to be sure that it does"
        graph.player.state.value =
            SampleData.playing.copy(song = SongState.Known(Song(long, "Blue Pier Quartet", null)))
        compose.waitForIdle()

        assertEquals(pause, bounds("Pause", byLabel = true))
        assertTrue(bounds("Harbour Jazz").top < name.top - 20f)
    }

    /** A phone's artwork is centred in the room left, and the controls keep to the bottom. */
    @Test
    fun aPhoneKeepsTheControlsAtTheBottom() {
        val (above, between, below) = gaps(WindowLayout())

        assertTrue("$above, $between", above > 100f && between > 100f)
        assertEquals(BELOW_THE_CONTROLS, below, 2f)
    }

    /** The pane keeps its controls at its bottom too. */
    @Test
    @Config(qualifiers = "w1200dp-h800dp-xhdpi")
    fun thePaneKeepsTheControlsAtTheBottom() {
        val (_, _, below) =
            gaps(WindowLayout(width = WidthClass.Expanded, large = true), pane = true)

        assertEquals(BELOW_THE_CONTROLS, below, 2f)
    }

    /**
     * In the pane the artwork starts where the header ends and is as wide as the text under it: the
     * pane's 384 dp less its margins.
     */
    @Test
    @Config(qualifiers = "w400dp-h800dp-xhdpi")
    fun thePanesArtworkIsAsWideAsItsText() {
        show(pane = true)

        val artwork = dpBounds(ARTWORK_TAG)
        assertEquals(8f + 56f, artwork.top, 1f)
        assertEquals(8f + 16f, artwork.left, 1f)
        assertEquals(352f, artwork.width, 1f)
        assertEquals(artwork.left, dpBounds(PLAYER_DETAILS_TAG).left, 1f)
    }

    /** At large text the artwork gives way, still under the header and centred, not the text. */
    @Test
    @Config(qualifiers = "w400dp-h800dp-xhdpi", fontScale = 2f)
    fun atLargeTextThePanesArtworkGivesWay() {
        show(SampleData.recording, SampleData.recordingProgress, pane = true)

        val artwork = dpBounds(ARTWORK_TAG)
        assertTrue("$artwork", artwork.width in 96f..300f)
        assertEquals(200f, artwork.center.x, 1f)
        text("Harbour Jazz").assertIsDisplayed()
        label("Stop recording").assertIsDisplayed()
        compose.assertNoTextCutOff()
        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "w640dp-h340dp-xhdpi")
    fun shortWindowsShowTheArtworkBesideTheRest() {
        show(SampleData.recording, SampleData.recordingProgress, WindowLayout(short = true))

        // The artwork, 212 dp at most, is at the start; the station and controls beside it.
        assertTrue(bounds("Harbour Jazz").left >= 200f)
        assertTrue(bounds("Close player", byLabel = true).left >= 200f)
        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "w819dp-h412dp-xhdpi")
    fun aPhoneHeldSidewaysWideEnoughToBeExpandedShowsThePageInTwoColumns() {
        // 915 dp wide less the rail; the frame shows no pane on a short window.
        show(
            SampleData.recording,
            SampleData.recordingProgress,
            WindowLayout(width = WidthClass.Expanded, short = true),
        )

        assertTrue(bounds("Harbour Jazz").left >= 200f)
        assertTrue(bounds("Close player", byLabel = true).left >= 200f)
        compose.assertAccessible()
        compose.assertNoTextCutOff()
    }

    @Test
    fun theTabletopPostureSplitsAtTheFold() {
        show(SampleData.recording, SampleData.recordingProgress, WindowLayout(tabletop = true))

        val half = compose.onRoot().getBoundsInRoot().bottom.value / 2f
        assertTrue(bounds("Low Tide").bottom <= half)
        assertTrue(bounds("Pause", byLabel = true).top >= half)
        assertTrue(bounds("Songs played on Harbour Jazz").top >= half)
        compose.assertAccessible()
    }

    @Test
    fun theTabletopLinkOpensTheSongsPlayed() {
        show(layout = WindowLayout(tabletop = true))

        text("Songs played on Harbour Jazz").performClick()

        assertEquals(
            listOf(Destination.History(HistoryTab.Tracks, SampleData.harbourJazz.id)),
            navigator.calls,
        )
    }

    /**
     * docs/features/player.md, what it shows: with Recording off, Record is hidden, nor is the
     * reason a format cannot be recorded shown, and Play or Pause keeps its place in the middle.
     */
    @Test
    fun recordingOffHidesRecordAndPlayKeepsItsPlace() {
        show(SampleData.playing, features = Features(recording = false))

        label("Record").assertDoesNotExist()
        label("Stop recording").assertDoesNotExist()
        val width = compose.onRoot().getBoundsInRoot().right.value
        val pause = bounds("Pause", byLabel = true)
        assertEquals(width / 2f, (pause.left + pause.right) / 2f, 2f)
        label("Sleep timer").assertIsDisplayed()
        compose.assertAccessible()
    }

    /** docs/features/player.md, casting: with Cast off, nothing on Now playing leads to it. */
    @Test
    fun castOffHidesTheCastButton() {
        show(features = Features(cast = false))

        label("Cast").assertDoesNotExist()
        label("More options for Now playing").assertIsDisplayed()
        compose.assertAccessible()
    }

    /** A device chosen elsewhere is not named for the moment until the player leaves it. */
    @Test
    fun castOffHidesTheChipOfADeviceChosen() {
        graph.player.cast.choose(FakeCastOutput.TELEVISION)
        show(features = Features(cast = false))

        text("Television").assertDoesNotExist()
        compose.onNode(hasContentDescription("Casting to", substring = true)).assertDoesNotExist()
        text("Harbour Jazz").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun castOffHidesTheCastButtonOnThePane() {
        show(pane = true, features = Features(cast = false))

        label("Cast").assertDoesNotExist()
        text("Harbour Jazz").assertIsDisplayed()
    }

    @Test
    fun castOffHidesTheCastButtonOnATabletop() {
        show(layout = WindowLayout(tabletop = true), features = Features(cast = false))

        label("Cast").assertDoesNotExist()
        text("Harbour Jazz").assertIsDisplayed()
    }

    @Test
    fun recordingOffShowsNoReasonAFormatCannotBeRecorded() {
        show(
            SampleData.playing.copy(recording = RecordingState.UnsupportedFormat),
            features = Features(recording = false),
        )

        text("This station's format cannot be recorded").assertDoesNotExist()
    }

    /**
     * docs/features/player.md, what it shows: with History off, which hides Tracks, the song is the
     * title and artist alone and opens nothing; on a tabletop, no link to the songs played.
     */
    @Test
    fun historyOffTheSongOpensNothing() {
        show(features = Features(history = false))

        text("Low Tide").assertIsDisplayed()
        compose.onNode(hasText("Low Tide") and hasClickAction()).assertDoesNotExist()
        compose.assertAccessible()
    }

    @Test
    fun historyOffTheTabletopHasNoLinkToTheSongsPlayed() {
        show(layout = WindowLayout(tabletop = true), features = Features(history = false))

        compose.onNode(hasText("Songs played", substring = true)).assertDoesNotExist()
    }

    @Test
    fun theTabletopLinkIsNotShownForASavedRecording() {
        show(SampleData.playingRecording, layout = WindowLayout(tabletop = true))

        compose.onNode(hasText("Songs played", substring = true)).assertDoesNotExist()
    }

    // 200% text

    @Test
    @Config(fontScale = 2f)
    fun isAccessibleAtLargeTextWithEveryControl() {
        show(
            SampleData.recording.copy(sleepTimerSet = true),
            SampleData.recordingProgress.copy(sleepTimerLeft = 89.minutes + 59.seconds),
        )

        compose.assertAccessible()
        openMenu("More options for Now playing")
        compose.assertAccessible()
    }

    @Test
    @Config(fontScale = 2f)
    fun aLongNameAndSongStopAtThreeLinesAtLargeText() {
        show(
            SampleData.playing.copy(
                item = PlayerItem.LiveStation(SampleData.longName),
                song =
                    SampleData.tracks
                        .getValue(SampleData.sessionWithSongs)[1]
                        .song
                        .let(
                            SongState::Known,
                        ),
            ),
        )

        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "w400dp-h800dp-xhdpi", fontScale = 2f)
    fun thePaneIsAccessibleAtLargeText() {
        show(SampleData.recording, SampleData.recordingProgress, pane = true)

        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "w640dp-h340dp-xhdpi", fontScale = 2f)
    fun shortWindowsAreAccessibleAtLargeText() {
        show(SampleData.recording, SampleData.recordingProgress, WindowLayout(short = true))

        compose.assertAccessible()
    }

    @Test
    @Config(fontScale = 2f)
    fun theTabletopPostureIsAccessibleAtLargeText() {
        show(SampleData.recording, SampleData.recordingProgress, WindowLayout(tabletop = true))

        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "w700dp-h1000dp-xhdpi", fontScale = 2f)
    fun theCentredColumnIsAccessibleAtLargeText() {
        show(
            SampleData.recording,
            SampleData.recordingProgress,
            WindowLayout(width = WidthClass.Medium),
        )

        compose.assertAccessible()
    }

    // A small phone

    @Test
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    fun aSmallPhoneShowsEverything() {
        show(SampleData.recording.copy(status = PlayerStatus.Error), SampleData.recordingProgress)

        label("Play").assertIsDisplayed()
        text("Recording · 12:48 · 12MB").assertIsDisplayed()
        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 2f)
    fun aSmallPhoneScrollsToEveryControlAtLargeText() {
        show(
            SampleData.recording.copy(
                item = PlayerItem.LiveStation(SampleData.longName),
                sleepTimerSet = true,
            ),
            SampleData.recordingProgress.copy(sleepTimerLeft = 89.minutes + 59.seconds),
        )

        compose.assertAccessible()
        listOf("Sleep timer: 1:29:59 left", "Pause", "Stop recording").forEach {
            label(it).performScrollTo().assertIsDisplayed()
        }
        text("Recording · 12:48 · 12MB").performScrollTo().assertIsDisplayed()
    }

    /** The bounds of the node with [text], or with [text] as its label, in dp. */
    private fun bounds(text: String, byLabel: Boolean = false): androidx.compose.ui.geometry.Rect {
        val node = (if (byLabel) label(text) else text(text)).fetchSemanticsNode()
        val density = node.layoutInfo.density.density
        val r = node.boundsInRoot
        return androidx.compose.ui.geometry.Rect(
            r.left / density,
            r.top / density,
            r.right / density,
            r.bottom / density,
        )
    }

    // The menu

    @Test
    fun theMenuHasTheStationsItemsThenTheAppMenu() {
        val menu = RecordedMenuActions()
        show(menu = menu)

        openMenu("More options for Now playing")
        listOf("Station details", "Settings", "Help", "About", "Exit").forEach {
            text(it).assertIsDisplayed()
        }
        compose.assertAccessible()
        text("Settings").performClick()

        assertEquals(listOf("settings"), menu.calls)
    }

    /**
     * Station details, then Edit station, in the player's own section, then the app menu's; no
     * Visit website, as Station details shows the website with a copy button, no View on Radio
     * Browser, which Station details holds, no Share station, and no Recording details for a live
     * station.
     */
    @Test
    fun theMenuHasStationDetailsThenEditStationAndNoWebsiteOrShareStation() {
        show()

        openMenu("More options for Now playing")

        val details = text("Station details").fetchSemanticsNode().boundsInRoot
        val edit = text("Edit station").fetchSemanticsNode().boundsInRoot
        val addStation = text("Add a station").fetchSemanticsNode().boundsInRoot
        text("Visit website").assertDoesNotExist()
        assertTrue("Edit station after Station details", edit.top >= details.bottom)
        text("View on Radio Browser").assertDoesNotExist()
        assertTrue("before the app menu", addStation.top >= edit.bottom)
        text("Share station").assertDoesNotExist()
        text("Recording details").assertDoesNotExist()
    }

    /** Station details is there for every live station, whatever its source, and opens its page. */
    @Test
    fun stationDetailsOpensTheLiveStationsDetailsWhateverItsSource() {
        show()
        for (source in StationSource.entries) {
            val station = SampleData.harbourJazz.copy(source = source)
            graph.player.state.value =
                SampleData.playing.copy(item = PlayerItem.LiveStation(station))
            compose.waitForIdle()

            openMenu("More options for Now playing")
            text("Station details").performClick()
            compose.waitForIdle()

            text("Station details").assertDoesNotExist()
        }

        assertEquals(
            List(StationSource.entries.size) {
                Destination.StationDetails(SampleData.harbourJazz.id)
            },
            navigator.calls,
        )
    }

    /**
     * Edit station opens the station's own form for one the user added, and the Edit station page
     * for one from radio-browser or the Icecast directory.
     */
    @Test
    fun editStationOpensTheFormOrTheEditPageBySource() {
        show()
        for (source in StationSource.entries) {
            val station = SampleData.harbourJazz.copy(source = source)
            graph.player.state.value =
                SampleData.playing.copy(item = PlayerItem.LiveStation(station))
            compose.waitForIdle()

            openMenu("More options for Now playing")
            text("Edit station").performClick()
            compose.waitForIdle()

            text("Edit station").assertDoesNotExist()
        }

        val id = SampleData.harbourJazz.id
        assertEquals(
            StationSource.entries.map {
                if (it == StationSource.Own) Destination.StationForm(id)
                else Destination.EditStation(id)
            },
            navigator.calls,
        )
    }

    /**
     * While a saved recording is loaded the menu holds Recording details in place of Station
     * details, after the station's items, and it opens the recording's details. A recording is not
     * edited: Edit station is not there.
     */
    @Test
    fun aSavedRecordingsMenuHasRecordingDetailsInPlaceOfStationDetails() {
        show(SampleData.playingRecording)

        openMenu("More options for Now playing")

        text("Station details").assertDoesNotExist()
        text("Edit station").assertDoesNotExist()
        val details = text("Recording details").fetchSemanticsNode().boundsInRoot
        val addStation = text("Add a station").fetchSemanticsNode().boundsInRoot
        assertTrue("before the app menu", addStation.top >= details.bottom)
        compose.assertAccessible()
        text("Recording details").performClick()

        assertEquals(
            listOf(Destination.RecordingDetails(SampleData.recordingAac.id)),
            navigator.calls,
        )
    }

    /** The pane's menu offers the same details items. */
    @Test
    @Config(qualifiers = "w400dp-h800dp-xhdpi")
    fun thePanesMenuOpensTheDetailsToo() {
        show(pane = true)
        openMenu("More options for Now playing")
        text("Station details").performClick()
        compose.waitForIdle()

        graph.player.state.value = SampleData.playingRecording
        compose.waitForIdle()
        openMenu("More options for Now playing")
        text("Station details").assertDoesNotExist()
        text("Recording details").performClick()

        assertEquals(
            listOf(
                Destination.StationDetails(SampleData.harbourJazz.id),
                Destination.RecordingDetails(SampleData.recordingAac.id),
            ),
            navigator.calls,
        )
    }

    // Names and parts in right-to-left text (docs/text.md, translation)

    /** Shows [station] playing, in the [status] given, in [layout]. */
    private fun showStation(
        station: Station,
        status: PlayerStatus = PlayerStatus.Playing,
        layout: WindowLayout = WindowLayout(),
    ) =
        show(
            SampleData.playing.copy(item = PlayerItem.LiveStation(station), status = status),
            layout = layout,
        )

    /** What a tap on the song does, as screen readers say it. */
    private fun songClickLabel(): String? =
        compose
            .onNode(hasText("Low Tide") and hasClickAction())
            .fetchSemanticsNode()
            .config[SemanticsActions.OnClick]
            .label

    /**
     * An Arabic name and place in an English player keep their own direction, and leave the line's
     * and the sentence's alone.
     */
    @Test
    fun anArabicStationsNameAndPlaceAreIsolated() {
        showStation(
            SampleData.harbourJazz.copy(name = ARABIC_NAME, state = ARABIC_PLACE),
            PlayerStatus.Error,
        )

        val uk = Locale.UK
        text("${isolated(ARABIC_PLACE, uk)} · MP3 128 kbps").assertIsDisplayed()
        assertEquals("Show songs played on ${isolated(ARABIC_NAME, uk)}", songClickLabel())
        label("Retry ${isolated(ARABIC_NAME, uk)}").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "en-rGB-w891dp-h841dp-xhdpi")
    fun theTabletopsLinkIsolatesTheStationsName() {
        showStation(
            SampleData.harbourJazz.copy(name = ARABIC_NAME),
            layout = WindowLayout(tabletop = true),
        )

        text("Songs played on ${isolated(ARABIC_NAME, Locale.UK)}").assertIsDisplayed()
    }

    /**
     * In Arabic every part of the line is isolated, so that the line reads right to left whatever
     * the parts' scripts; the format and bitrate also when only the format is known.
     */
    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w411dp-h891dp-xhdpi")
    fun inArabicEachPartOfTheLineIsIsolated() {
        showStation(SampleData.harbourJazz.copy(bitrate = 0))

        val arabic = Locale.forLanguageTag("ar-EG")
        text("${isolated("Bristol", arabic)} • ${isolated("MP3", arabic)}").assertIsDisplayed()
        assertEquals(
            string(R.string.player_show_songs_played, isolated("Harbour Jazz", arabic)),
            songClickLabel(),
        )
    }

    // Reading order

    @Test
    fun screenReadersReadThePartsInTheirVisualOrder() {
        show(SampleData.recording, SampleData.recordingProgress)

        val stops = compose.screenReaderStops()

        val order =
            listOf(
                "Close player",
                "More options for Now playing",
                "Harbour Jazz",
                "Remove from favourites",
                "Low Tide",
                "Stop recording",
                "Pause",
                "Sleep timer",
                "Recording · 12:48 · 12MB",
            )
        val positions = order.map { wanted -> stops.indexOfFirst { it.startsWith(wanted) } }
        assertTrue("$order in $stops", positions.none { it < 0 })
        assertEquals(positions.sorted(), positions)
    }

    private companion object {
        /**
         * The room under Play or Pause on the page, in dp: the recording line's, kept while nothing
         * records, and the page's padding.
         */
        const val BELOW_THE_CONTROLS = 46f

        /**
         * The room over the artwork that is not the free room, in dp: the top bar's under its close
         * button, and the artwork's gap.
         */
        const val ABOVE_THE_ARTWORK = 12f

        /** A station's name and a place in Arabic script. */
        const val ARABIC_NAME = "راديو المدينة"
        const val ARABIC_PLACE = "الإسكندرية"
    }
}

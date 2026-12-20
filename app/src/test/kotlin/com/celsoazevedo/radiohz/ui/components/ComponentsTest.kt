package com.celsoazevedo.radiohz.ui.components

import android.content.Context
import android.view.KeyEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasParent
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.size.Size
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.image.FakeLogoStore
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.Theme
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerProgress
import com.celsoazevedo.radiohz.playback.PlayerState
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.SongState
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.ui.format.flag
import com.celsoazevedo.radiohz.ui.theme.ContrastLevel
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.RadioHzTheme
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import com.celsoazevedo.radiohz.ui.theme.themeColorScheme
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowUiAutomation

/** What each shared component shows and does, state by state. Times are 24-hour (en-GB). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-xhdpi")
class ComponentsTest {
    @get:Rule val compose = createComposeRule()

    private val calls = mutableListOf<String>()

    @Test
    fun stationRowReadsAsOneItemWithItsPlaceTagsAndLabels() {
        compose.showComponents {
            StationRow(SampleData.harbourJazz, false, { calls += "play" }, { calls += "heart" })
        }

        compose
            .onNode(hasClickAction() and hasText("Harbour Jazz"))
            .assert(hasText("Bristol · jazz · swing"))
            .assert(hasText("MP3"))
            .assert(hasText("128 kbps"))
            .performClick()
        compose.onNodeWithContentDescription("Add Harbour Jazz to favourites").performClick()
        assertEquals(listOf("play", "heart"), calls)
    }

    @Test
    fun stationRowHidesUnknownLabelsAndAMissingPlace() {
        compose.showComponents {
            StationRow(SampleData.riversideClassical, true, {}, {})
            StationRow(SampleData.nowherePop, true, {}, {})
        }

        compose.onNodeWithText("Porto · classical").assertIsDisplayed()
        compose.onNodeWithText("UNKNOWN").assertDoesNotExist()
        compose.onNodeWithText("0 kbps").assertDoesNotExist()
        compose.onNodeWithText("pop").assertIsDisplayed()
        compose
            .onNodeWithContentDescription("Remove Riverside Classical from favourites")
            .assertExists()
        compose.onNodeWithContentDescription("Remove Nowhere Pop from favourites").assertExists()
    }

    @Test
    fun stationRowWhilePlayingSaysPlayingNowInsteadOfThePlace() {
        compose.showComponents {
            StationRow(SampleData.harbourJazz, true, {}, {}, showLabels = false, playing = true)
        }

        compose.onNodeWithText("Playing now").assertIsDisplayed()
        compose.onNodeWithText("Bristol · jazz · swing").assertDoesNotExist()
        compose.onNodeWithText("MP3").assertDoesNotExist()
    }

    @Test
    fun rightClickActsAsPressAndHoldAndDoesNotPlay() {
        compose.showComponents {
            StationRow(
                SampleData.harbourJazz,
                true,
                onClick = { calls += "play" },
                onFavouriteClick = {},
                onLongClick = { calls += "menu" },
                onLongClickLabel = "Open menu",
            )
        }

        val row = compose.onNode(hasClickAction() and hasText("Harbour Jazz"))
        row.performMouseInput { rightClick() }
        row.performTouchInput { longClick() }
        assertEquals(listOf("menu", "menu"), calls)
        row.assert(
            SemanticsMatcher("long click labelled") {
                it.config.getOrNull(SemanticsActions.OnLongClick)?.label == "Open menu"
            },
        )
    }

    @Test
    fun listRowReadsAsOneItemAndMarksTheSelectedOne() {
        compose.showComponents {
            ListRow(
                "FIP",
                supporting = "18:20 - 19:05",
                selected = true,
                onClick = { calls += "open" },
            )
            ListRow("KEXP", supporting = "21:00 - now", accent = true, onClick = {})
        }

        compose
            .onNode(hasText("FIP"))
            .assert(hasText("18:20 - 19:05"))
            .assertIsSelected()
            .performClick()
        compose
            .onNode(hasText("KEXP"))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
        assertEquals(listOf("open"), calls)
    }

    @Test
    fun tileReadsTheNameAndPlayingNow() {
        compose.showComponents {
            StationTile(SampleData.harbourJazz, onClick = { calls += "play" }, playing = true)
        }

        compose
            .onNode(hasClickAction() and hasText("Harbour Jazz"))
            .assert(
                SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Playing now"),
            )
            .performClick()
        assertEquals(listOf("play"), calls)
    }

    @Test
    fun logoAsksTheLogoStoreForTheStation() {
        val logos = FakeLogoStore()
        compose.showComponents(logos = logos) {
            StationLogo(SampleData.harbourJazz, Modifier.size(40.dp))
        }

        compose.waitForIdle()
        assertEquals(listOf(SampleData.harbourJazz), logos.requested)
    }

    @Test
    fun aRowAsksForItsLogoAtTheSizeShown() {
        // So the stored logo, larger than a row shows it, is decoded at the size of the row's logo.
        val logos = FakeLogoStore()
        compose.showComponents(logos = logos) {
            StationRow(SampleData.harbourJazz, false, {}, {})
        }

        compose.waitForIdle()
        val side = with(compose.density) { Dimens.stationRowLogo.roundToPx() }
        assertEquals(listOf(Size(side, side)), logos.requestedSizes)
    }

    @Test
    fun logoOfAStationWithNoLogoAddressAsksForNothing() {
        // Each time a row with no logo comes into a list, a request would fail, and only then
        // would the radio icon replace the empty logo, recomposing the row.
        val logos = FakeLogoStore()
        compose.showComponents(logos = logos) {
            StationLogo(SampleData.meadowTalk, Modifier.size(40.dp))
        }

        compose.waitForIdle()
        assertEquals(emptyList<Station>(), logos.requested)
    }

    @Test
    fun miniPlayerShowsTheStationSongAndTimerAndOffersPause() {
        compose.showComponents {
            val state = SampleData.recording
            MiniPlayer(
                state.item!!,
                state.status,
                state.song,
                12.minutes + 48.seconds,
                onClick = { calls += "open" },
                onPlayPause = { calls += "pause" },
            )
        }

        compose
            .onNode(hasClickAction() and hasText("Harbour Jazz"))
            .assert(hasText("Blue Pier Quartet · Low Tide"))
            .performClick()
        compose.onNodeWithContentDescription("Recording · 12:48").assertIsDisplayed()
        compose.onNodeWithContentDescription("Pause").performClick()
        assertEquals(listOf("open", "pause"), calls)
    }

    @Test
    fun miniPlayerOffersPlayWhenPausedOrInError() {
        PlayerStatus.entries.forEach { status ->
            assertEquals(
                status.name,
                status != PlayerStatus.Paused && status != PlayerStatus.Error,
                status.offersPause,
            )
        }
        compose.showComponents {
            val state = SampleData.playingNoSongInfo
            MiniPlayer(state.item!!, PlayerStatus.Error, state.song, null, {}, {})
        }

        compose.onNodeWithContentDescription("Play").assertIsDisplayed()
        compose.onNodeWithText("No song info").assertIsDisplayed()
    }

    @Test
    fun miniPlayerShowsNothingInTheSongLineUntilTheSongIsKnown() {
        compose.showComponents {
            val state = SampleData.connecting
            MiniPlayer(state.item!!, state.status, SongState.NotKnownYet, null, {}, {})
        }

        compose
            .onNode(hasClickAction() and hasText("Meadow Talk"))
            .assert(
                SemanticsMatcher("one line") {
                    it.config.getOrNull(SemanticsProperties.Text)?.size == 1
                },
            )
        compose.onNodeWithContentDescription("Pause").assertIsDisplayed()
    }

    @Test
    fun miniPlayerShowsASavedRecordingWithItsDate() {
        compose.showComponents {
            val state = SampleData.playingRecording
            MiniPlayer(state.item!!, state.status, state.song, null, {}, {})
        }

        compose.onNodeWithText("Saved recording · Today, 16:30").assertIsDisplayed()
    }

    @Test
    fun playOrPauseFollowsTheStatusAndNeedsSomethingLoaded() {
        val player = FakeRadioPlayer()
        player.playOrPause()
        player.state.value = SampleData.playing
        player.playOrPause()
        player.state.value = SampleData.playing.copy(status = PlayerStatus.Paused)
        player.playOrPause()
        player.state.value = SampleData.playing.copy(status = PlayerStatus.Error)
        player.playOrPause()
        player.state.value = PlayerState()
        player.playOrPause()

        assertEquals(
            listOf(
                FakeRadioPlayer.Command.Pause,
                FakeRadioPlayer.Command.Play,
                FakeRadioPlayer.Command.Play,
            ),
            player.commands,
        )
    }

    @Test
    fun playingLineHasNoProgressForTalkBack() {
        compose.showComponents { PlayingLine(playing = true) }

        compose
            .onRoot()
            .assert(
                SemanticsMatcher("no progress anywhere") { root ->
                    fun walk(node: androidx.compose.ui.semantics.SemanticsNode): Boolean =
                        node.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo) == null &&
                            node.children.all(::walk)
                    walk(root)
                },
            )
    }

    @Test
    fun pageHeaderIsAHeadingWithTheAppMenu() {
        val menu = RecordedMenuActions()
        compose.showComponents(menu = menu.actions) { PageHeader("Stations") }

        compose.onNodeWithText("Stations").assert(isHeading())
        listOf("Add a station", "Settings", "Help", "About", "Exit").forEach {
            compose.onNodeWithContentDescription("More options").performClick()
            compose.onNodeWithText(it).performClick()
            compose.onNodeWithText(it).assertDoesNotExist()
        }
        assertEquals(listOf("add station", "settings", "help", "about", "exit"), menu.calls)
    }

    @Test
    fun subPageHeaderGoesBack() {
        compose.showComponents { SubPageHeader("Appearance", onBack = { calls += "back" }) }

        compose.onNodeWithText("Appearance").assert(isHeading())
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(listOf("back"), calls)
    }

    /**
     * A sub-page's actions come after its title, at the header's end, an icon button there as far
     * in from the end as Back is from the start.
     */
    @Test
    fun subPageHeaderEndsWithItsActions() {
        compose.showComponents {
            SubPageHeader(
                "Riverside",
                onBack = {},
                actions = {
                    IconButton(onClick = { calls += "edit" }) {
                        Icon(painterResource(R.drawable.ic_edit), "Edit station")
                    }
                },
            )
        }

        val root = compose.onRoot().getBoundsInRoot()
        val back = compose.onNodeWithContentDescription("Back").getBoundsInRoot()
        val edit = compose.onNodeWithContentDescription("Edit station").getBoundsInRoot()
        val title = compose.onNodeWithText("Riverside").getBoundsInRoot()
        assertEquals((back.left - root.left).value, (root.right - edit.right).value, 0.5f)
        assertTrue(edit.left >= title.right)
        compose.onNodeWithContentDescription("Edit station").performClick()
        assertEquals(listOf("edit"), calls)
    }

    /** A row with no second line still shows what is given to show under it. */
    @Test
    fun listRowShowsWhatIsBelowWithoutASecondLine() {
        compose.showComponents {
            ListRow("Website · Edited", below = { Text("Radio Browser: https://fip.example") })
        }

        compose
            .onNode(hasText("Website · Edited"))
            .assert(hasText("Radio Browser: https://fip.example"))
            .assertIsDisplayed()
    }

    @Test
    fun aRowsThreeDotButtonNamesItsItemAndOpensItsOwnMenu() {
        compose.showComponents {
            MoreOptionsButton(contentDescription = "More options for Low Tide") { close ->
                listOf(
                    listOf(
                        MenuEntry("Delete", R.drawable.ic_delete, destructive = true) {
                            close()
                            calls += "delete"
                        },
                    ),
                )
            }
        }

        compose.onNodeWithContentDescription("More options").assertDoesNotExist()
        compose.onNodeWithContentDescription("More options for Low Tide").performClick()
        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithText("Delete").assertDoesNotExist()
        assertEquals(listOf("delete"), calls)
    }

    @Test
    fun sectionHeaderIsAHeadingThatOpensTheList() {
        compose.showComponents { SectionHeader("Jazz", onClick = { calls += "open" }) }

        compose.onNodeWithText("Jazz").assert(isHeading()).performClick()
        assertEquals(listOf("open"), calls)
    }

    @Test
    fun groupHeaderIsAHeading() {
        compose.showComponents { GroupHeader("Today") }

        compose.onNodeWithText("Today").assert(isHeading())
    }

    @Test
    fun shortcutsAndChipsReadTheirStateAndAction() {
        compose.showComponents {
            Shortcut("Portugal", onClick = { calls += "portugal" }, leading = flag(Country("PT")))
            Shortcut("Jazz", onClick = { calls += "jazz" })
            RemovableChip("Harbour Jazz", onRemove = { calls += "clear" })
        }

        // A shortcut is a button named by its label alone, its flag a picture only, with no
        // checked state.
        val aButton =
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button) and
                SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected) and
                SemanticsMatcher.keyNotDefined(SemanticsProperties.ToggleableState) and
                SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription)
        compose.onNode(hasText("Portugal", substring = false)).assert(aButton)
        compose
            .onNode(hasText("Portugal") and hasClickAction())
            .assert(
                SemanticsMatcher("reads only its name") {
                    it.config.getOrNull(SemanticsProperties.Text)?.map { text -> text.text } ==
                        listOf("Portugal")
                },
            )
            .performClick()
        compose.onNode(hasText("Jazz") and hasClickAction()).assert(aButton).performClick()
        compose
            .onNodeWithText("Harbour Jazz")
            .assert(
                SemanticsMatcher("clear labelled") {
                    it.config.getOrNull(SemanticsActions.OnClick)?.label == "Clear filter"
                },
            )
            .performClick()
        assertEquals(listOf("portugal", "jazz", "clear"), calls)
    }

    @Test
    fun tabsSelectByIndex() {
        compose.showComponents {
            PageTabs(listOf("Listening", "Tracks"), selected = 0, onSelect = { calls += "$it" })
        }

        compose.onNodeWithText("Listening").assertIsSelected()
        compose.onNodeWithText("Tracks").assertIsNotSelected().performClick()
        assertEquals(listOf("1"), calls)
    }

    @Test
    fun sortLineShowsTheSortAndChoosesAnother() {
        compose.showComponents {
            SortLine(
                listOf("Your order", "Name"),
                selected = 0,
                onSort = { calls += "$it" },
                count = "12 stations",
            )
        }

        compose.onNodeWithText("12 stations").assertIsDisplayed()
        compose.onNodeWithContentDescription("Sort: Your order").performClick()
        compose.onNodeWithText("Name").performClick()
        assertEquals(listOf("1"), calls)
    }

    @Test
    fun sortMenuReadsAsOneGroupWithTheCurrentSortSelected() {
        compose.showComponents {
            SortLine(listOf("Your order", "Name"), selected = 1, onSort = {}, count = "12 stations")
        }

        compose
            .onNodeWithContentDescription("Sort: Name")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .performClick()

        val group = hasParent(SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup))
        compose.onNode(sortChoice("Name")).assertIsSelected().assert(group)
        compose.onNode(sortChoice("Your order")).assertIsNotSelected().assert(group)
        compose.assertAccessible()
    }

    /**
     * In a menu of choices the one made is filled in `secondary`, its text and tick in
     * `onSecondary`, and the others stay on the menu's fill.
     */
    @Test
    fun theChosenSortIsFilledInSecondaryAndTheOthersStayOnTheMenusFill() {
        lateinit var scheme: ColorScheme
        compose.showComponents {
            scheme = MaterialTheme.colorScheme
            SortLine(listOf("Your order", "Name"), selected = 1, onSort = {}, count = "12 stations")
        }
        compose.onNodeWithContentDescription("Sort: Name").performClick()

        val chosen = compose.onNode(sortChoice("Name")).captureToImage().toPixelMap()
        val other = compose.onNode(sortChoice("Your order")).captureToImage().toPixelMap()
        // The colour at each item's end, past its text and tick, which only its fill covers.
        assertEquals(scheme.secondary, chosen[chosen.width - 4, chosen.height / 2])
        assertEquals(menuFill(scheme), other[other.width - 4, other.height / 2])
        assertTrue(
            "the chosen item's text and tick are in onSecondary",
            (0 until chosen.width).any { x ->
                (0 until chosen.height).any { y -> chosen[x, y] == scheme.onSecondary }
            },
        )
    }

    @Test
    fun switchRowTogglesFromTheWholeRow() {
        compose.showComponents {
            SwitchRow("Pure black", checked = false, onCheckedChange = { calls += "$it" })
        }

        compose.onNodeWithText("Pure black").assertIsOff().performClick()
        assertEquals(listOf("true"), calls)
    }

    @Test
    fun choiceRowsReadAsRadioButtonsAndChooseFromTheWholeRow() {
        compose.showComponents {
            Column(Modifier.selectableGroup()) {
                ChoiceRow("Automatic", selected = true, onClick = {}, detail = "Portugal")
                ChoiceRow("France", selected = false, onClick = { calls += "France" })
            }
        }

        val radioButton = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)
        compose
            .onNode(hasText("Automatic") and hasText("Portugal"))
            .assertIsSelected()
            .assert(radioButton)
        compose.onNodeWithText("France").assertIsNotSelected().assert(radioButton).performClick()
        assertEquals(listOf("France"), calls)
        compose.assertAccessible()
    }

    @Test
    fun choiceButtonGroupMarksTheSelectedOne() {
        compose.showComponents {
            ChoiceButtonGroup(listOf("System", "Light", "Dark"), 0, onSelect = { calls += "$it" })
        }

        compose
            .onNodeWithText("System")
            .assertIsSelected()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
        compose.onNodeWithText("Dark").assertIsNotSelected().performClick()
        assertEquals(listOf("2"), calls)
    }

    /** The tiles read as radio buttons by their descriptions, the selected one marked, or none. */
    @Test
    fun choiceTilesReadByTheirDescriptionsAsRadioButtons() {
        var selected: Int? by mutableStateOf(0)
        compose.showComponents {
            ChoiceTiles(
                listOf(listOf("15 min", "1 h 30 min")),
                listOf("15 minutes", "1 hour, 30 minutes"),
                selected,
                onSelect = { calls += "$it" },
            )
        }
        val radioButton = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)

        compose
            .onNode(hasText("15 min") and hasContentDescription("15 minutes"))
            .assertIsSelected()
            .assert(radioButton)
        compose
            .onNode(hasText("1 h 30 min") and hasContentDescription("1 hour, 30 minutes"))
            .assertIsNotSelected()
            .assert(radioButton)
            .performClick()
        assertEquals(listOf("1"), calls)
        selected = null
        compose.waitForIdle()
        compose.onNodeWithText("15 min").assertIsNotSelected()
        compose.assertAccessible()
    }

    /**
     * A tile not chosen has its label centred. The chosen one has a tick before its label, so that
     * the choice is not shown by colour alone, the tick and the label centred together, as in
     * Material's filter chip. Choosing a tile changes no tile's size or place.
     */
    @Test
    @Config(qualifiers = "w360dp-xhdpi")
    fun aTileCentresItsLabelAndTheChosenOneItsTickWithIt() {
        val labels = listOf("15 min", "30 min", "45 min", "1 h", "1 h 30 min", "2 h")
        var selected: Int? by mutableStateOf(null)
        compose.showComponents { ChoiceTiles(listOf(labels), labels, selected, onSelect = {}) }
        val scheme = themeColorScheme(Theme.Blue, ContrastLevel.Standard, SchemeStyle.Light)
        // The tick, 20 dp, and its gap to the label, 8 dp, in pixels at xhdpi.
        val tickRoom = 56f
        fun tile(label: String) = compose.onNode(hasText(label) and hasClickAction())
        fun tiles() = labels.map { tile(it).fetchSemanticsNode().boundsInRoot }
        /**
         * The label's bounds in pixels: the one shown, not those laid out and not drawn, to fit the
         * tiles or to keep a tile's room, which are under a node that clears their semantics.
         */
        fun label(label: String) =
            compose
                .onAllNodes(hasText(label), useUnmergedTree = true)
                .fetchSemanticsNodes()
                .single { node ->
                    generateSequence(node.parent) { it.parent }
                        .none { it.config.isClearingSemantics }
                }
                .boundsInRoot
        /** How much further the label is from its tile's start than from its end, in pixels. */
        fun offset(label: String): Float {
            val bounds = tile(label).fetchSemanticsNode().boundsInRoot
            val text = label(label)
            return (text.left - bounds.left) - (bounds.right - text.right)
        }
        /** The pixels of the tick's colour in the tile before its label. */
        fun tickPixels(label: String): Int {
            val image = tile(label).captureToImage().toPixelMap()
            val before = (label(label).left - tile(label).fetchSemanticsNode().boundsInRoot.left)
            return (0 until before.toInt()).sumOf { x ->
                (0 until image.height).count { y -> image[x, y] == scheme.onPrimary }
            }
        }

        val unchosen = tiles()
        labels.forEach {
            assertEquals(it, 0f, offset(it), 1f)
            assertEquals(it, 0, tickPixels(it))
        }
        labels.forEachIndexed { chosen, chosenLabel ->
            selected = chosen
            compose.waitForIdle()
            assertEquals(unchosen, tiles())
            labels.forEach {
                assertEquals(it, if (it == chosenLabel) tickRoom else 0f, offset(it), 1f)
            }
            assertTrue(chosenLabel, tickPixels(chosenLabel) > 0)
        }
    }

    /**
     * Three to a row, each at least 56 dp tall, those of a row as tall as each other; one per row
     * when a word would not fit a third of the width.
     */
    @Test
    @Config(qualifiers = "w360dp-xhdpi")
    fun choiceTilesAreThreeToARowOrOneWhenAWordWouldBreak() {
        var labels by mutableStateOf(listOf("15 min", "30 min", "45 min", "1 h", "1 h 30 min"))
        compose.showComponents { ChoiceTiles(listOf(labels), labels, 0, onSelect = {}) }
        fun bounds() = labels.map { compose.onNodeWithText(it).getBoundsInRoot() }

        val rows = bounds()
        assertEquals(1, rows.take(3).map { it.top }.distinct().size)
        assertEquals(1, rows.drop(3).map { it.top }.distinct().size)
        assertTrue("$rows", rows[3].top > rows[0].bottom)
        assertEquals(rows[3].height, rows[4].height)
        rows.forEach { assertTrue("$it", it.height >= 56.dp) }

        labels = listOf("15 min", "Unbreakablewords", "45 min")
        compose.waitForIdle()
        val stacked = bounds()
        assertEquals(1, stacked.map { it.left }.distinct().size)
        stacked.zipWithNext().forEach { (above, below) -> assertTrue(below.top > above.bottom) }
        compose.onNodeWithText("Unbreakablewords").assert(isOnOneLine())
    }

    /**
     * The buttons are Material's connected group: the group's two ends fully round, the corners
     * beside each 2 dp gap small; the chosen one in the accent colour and fully round, Material's
     * checked shape, so that the choice is not shown by colour alone, the others tonal; and none
     * changes its shape when pressed.
     */
    @Test
    @Config(qualifiers = "w360dp-xhdpi")
    fun choiceButtonsShowTheChoiceByColourAndShape() {
        var selected by mutableStateOf(0)
        compose.showComponents {
            ChoiceButtonGroup(
                listOf("System", "Light", "Dark"),
                selected,
                onSelect = { selected = it },
                modifier = Modifier.testTag("group"),
            )
        }
        val group = compose.onNodeWithTag("group")
        val scheme = themeColorScheme(Theme.Blue, ContrastLevel.Standard, SchemeStyle.Light)
        val dp = compose.density.density

        for (chosen in 0..2) {
            selected = chosen
            compose.waitForIdle()
            val buttons = ButtonRuns(group.captureToImage().toPixelMap())
            buttons.containers().forEachIndexed { index, colour ->
                val expected = if (index == chosen) scheme.primary else scheme.secondaryContainer
                assertEquals("$chosen, button $index", expected, colour)
            }
            // 6 dp below the top, a fully round end (radius 20 dp) is about 5.7 dp in from the
            // button's side, a small corner (radius 8 dp) about 0.3 dp.
            val ends = buttons.insets(6 * dp)
            assertEquals(3, ends.size)
            ends.forEachIndexed { index, (start, end) ->
                val roundStart = index == 0 || index == chosen
                val roundEnd = index == 2 || index == chosen
                assertTrue("$chosen, $ends", if (roundStart) start > 4 * dp else start < dp)
                assertTrue("$chosen, $ends", if (roundEnd) end > 4 * dp else end < dp)
            }
            // The gaps between the buttons are Material's 2 dp.
            buttons.gaps().forEach { assertEquals(2 * dp, it.toFloat(), 1f) }
        }

        // Pressed, Light, not chosen, and Dark, chosen, keep their shapes.
        val still = ButtonRuns(group.captureToImage().toPixelMap())
        for (label in listOf("Light", "Dark")) {
            compose.onNodeWithText(label).performTouchInput { down(center) }
            compose.waitForIdle()
            assertTrue(label, still.sameShapeAs(ButtonRuns(group.captureToImage().toPixelMap())))
            compose.onNodeWithText(label).performTouchInput { cancel() }
            compose.waitForIdle()
        }
    }

    @Test
    @Config(qualifiers = "w360dp-xhdpi", fontScale = 2f)
    fun tabsAndModeButtonsKeepWholeWordsAt200Percent() {
        val tabs = listOf("Listening", "Tracks", "Recordings")
        val modes = listOf("System", "Light", "Dark")
        compose.showComponents {
            PageTabs(tabs, selected = 0, onSelect = {})
            ChoiceButtonGroup(modes, selected = 0, onSelect = {})
        }

        (tabs + modes).forEach { compose.onNodeWithText(it).assert(isOnOneLine()) }
        // The tabs scroll rather than squeeze; the mode buttons stack, one per line, 2 dp apart.
        compose.onNode(hasScrollAction() and hasAnyDescendant(hasText("Recordings"))).assertExists()
        val system = compose.onNodeWithText("System").getBoundsInRoot()
        val light = compose.onNodeWithText("Light").getBoundsInRoot()
        val dark = compose.onNodeWithText("Dark").getBoundsInRoot()
        assertEquals(2f, (light.top - system.bottom).value, 0.5f)
        assertEquals(2f, (dark.top - light.bottom).value, 0.5f)
        compose.assertAccessible()
    }

    @Test
    @Config(qualifiers = "w360dp-xhdpi")
    fun tabsAndModeButtonsShareTheWidthWhenTheyFit() {
        compose.showComponents {
            PageTabs(listOf("Listening", "Tracks"), selected = 0, onSelect = {})
            ChoiceButtonGroup(listOf("System", "Light", "Dark"), selected = 0, onSelect = {})
        }

        compose.onNode(hasScrollAction()).assertDoesNotExist()
        val system = compose.onNodeWithText("System").getBoundsInRoot()
        val light = compose.onNodeWithText("Light").getBoundsInRoot()
        assertEquals(system.top, light.top)
    }

    @Test
    @Config(qualifiers = "h1000dp-xhdpi", fontScale = 2f)
    fun longTextStopsAtItsLineLimitWithTheFullTextForScreenReaders() {
        val name = SampleData.longName.name
        compose.showComponents {
            StationRow(
                SampleData.longName,
                isFavourite = false,
                onClick = {},
                onFavouriteClick = {},
            )
            StationTile(SampleData.longName, onClick = {}, modifier = Modifier.width(120.dp))
            MiniPlayer(
                PlayerItem.LiveStation(SampleData.longName),
                PlayerStatus.Playing,
                SongState.None,
                null,
                {},
                {},
            )
        }

        val limits = listOf(2, 2, 1)
        compose
            .onAllNodesWithText(name, useUnmergedTree = true)
            .fetchSemanticsNodes()
            .forEachIndexed { i, node ->
                val layout = textLayout(node)!!
                assertEquals(limits[i], layout.lineCount)
                assertTrue(layout.isLineEllipsized(layout.lineCount - 1))
            }
        // Each item, read as one, gives screen readers the full name.
        compose.onAllNodes(hasClickAction() and hasText(name)).assertCountEquals(3)
        compose.assertNoTextCutOff()
    }

    @Test
    fun favouriteButtonIsLabelledWithItsAction() {
        compose.showComponents {
            FavouriteButton(isFavourite = true, onClick = { calls += "remove" })
            FavouriteButton(isFavourite = false, onClick = { calls += "add" })
        }

        compose.onNodeWithContentDescription("Remove from favourites").performClick()
        compose.onNodeWithContentDescription("Add to favourites").performClick()
        assertEquals(listOf("remove", "add"), calls)
    }

    @Test
    fun favouriteButtonOnARowNamesTheStation() {
        compose.showComponents {
            FavouriteButton(isFavourite = true, onClick = {}, stationName = "FIP")
            FavouriteButton(isFavourite = false, onClick = {}, stationName = "KEXP")
        }

        compose.onNodeWithContentDescription("Remove FIP from favourites").assertIsDisplayed()
        compose.onNodeWithContentDescription("Add KEXP to favourites").assertIsDisplayed()
    }

    @Test
    fun copyButtonCopiesShowsATickForTwoSecondsAndNoSnackbarOnAndroid13AndLater() {
        val snackbars = SnackbarHostState()
        compose.showComponents(snackbars = snackbars) {
            CopyButton("Blue Pier Quartet - Low Tide", contentDescription = "Copy Low Tide")
        }

        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription("Copy Low Tide").performClick()
        compose.mainClock.advanceTimeBy(100)
        assertEquals("Blue Pier Quartet - Low Tide", clipboardText())
        assertNull(snackbars.currentSnackbarData)
        compose.onNodeWithContentDescription("Copy Low Tide").assert(showsIcon(copied = true))
        compose.mainClock.advanceTimeBy(2100)
        compose.onNodeWithContentDescription("Copy Low Tide").assert(showsIcon(copied = false))
    }

    @Test
    @Config(sdk = [29])
    fun copyButtonConfirmsInASnackbarOnAndroid10To12() {
        compose.showComponents {
            CopyButton("Low Tide", contentDescription = "Copy Low Tide")
        }

        compose.onNodeWithContentDescription("Copy Low Tide").performClick()
        compose.onNodeWithText("Copied").assertIsDisplayed()
        assertEquals("Low Tide", clipboardText())
    }

    @Test
    fun listStateContentShowsEachState() {
        val states =
            listOf(
                ListState.Loading,
                ListState.Empty,
                ListState.Error,
                ListState.Showing("the items"),
                ListState.Showing("the items", refreshFailed = true),
            )
        var state by mutableStateOf<ListState<String>>(ListState.Loading)
        compose.showComponents {
            ListStateContent(state, "Nothing here", "It failed", onRetry = { calls += "retry" }) {
                Text(it)
            }
        }

        states.forEach { next ->
            state = next
            compose.waitForIdle()
            when (next) {
                ListState.Loading ->
                    compose.onNodeWithContentDescription("Loading").assertIsDisplayed()
                ListState.Empty -> compose.onNodeWithText("Nothing here").assertIsDisplayed()
                ListState.Error -> {
                    compose.onNodeWithText("It failed").assertIsDisplayed()
                    compose.onNodeWithText("Retry").performClick()
                }
                is ListState.Showing -> {
                    compose.onNodeWithText("the items").assertIsDisplayed()
                    if (next.refreshFailed) {
                        compose.onNodeWithText("Could not update").assertIsDisplayed()
                        compose.onNodeWithText("Retry").performClick()
                    } else {
                        compose.onNodeWithText("Could not update").assertDoesNotExist()
                    }
                }
            }
        }
        assertEquals(listOf("retry", "retry"), calls)
    }

    @Test
    fun aRetryThatNamesWhatItRetriesStillShowsRetry() {
        var state by mutableStateOf<ListState<String>>(ListState.Error)
        compose.showComponents {
            ListStateContent(
                state,
                "Nothing here",
                "It failed",
                onRetry = { calls += "retry" },
                retryLabel = "Retry Jazz",
            ) {
                Text(it)
            }
        }

        compose.onNodeWithContentDescription("Retry Jazz").assert(hasText("Retry")).performClick()
        state = ListState.Showing("the items", refreshFailed = true)
        compose.onNodeWithContentDescription("Retry Jazz").assert(hasText("Retry")).performClick()
        assertEquals(listOf("retry", "retry"), calls)
        compose.assertAccessible()
    }

    @Test
    fun listStateContentShowsTheEmptyMessageWithItsDetail() {
        compose.showComponents {
            ListStateContent(
                ListState.Empty,
                "Nothing here",
                "It failed",
                onRetry = {},
                emptyDetail = "Add something.",
            ) {}
        }

        compose.onNodeWithText("Nothing here").assertIsDisplayed()
        compose.onNodeWithText("Add something.").assertIsDisplayed()
    }

    @Test
    fun totalCardReadsTheTotalAsOneItemAndTheFolderAsOneButton() {
        var opened = 0
        compose.showComponents {
            TotalCard(
                232_000_000,
                5,
                2.hours + 45.minutes,
                41_000_000_000,
                "Music/RadioHz",
                onOpenFolder = { opened++ },
            )
        }

        compose
            .onNode(hasText("232MB"))
            .assert(hasText("5 files · 2\u00A0hrs, 45\u00A0mins"))
            .assert(hasClickAction().not())
        compose
            .onNode(hasText("Music/RadioHz"))
            .assert(hasText("41GB free"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assert(
                SemanticsMatcher("says a tap opens the folder") {
                    it.config.getOrNull(SemanticsActions.OnClick)?.label == "Open the folder"
                },
            )
            .performClick()
        assertEquals(1, opened)
    }

    @Test
    fun totalCardLeavesOutTheFreeSpaceWhenNotKnown() {
        compose.showComponents { TotalCard(12_300_000, 1, 12.minutes, null, "Music/RadioHz", {}) }

        compose.onNode(hasText("Music/RadioHz")).assert(hasText("free", substring = true).not())
    }

    @Test
    fun endRecordingDialogConfirmsOrCancels() {
        var open by mutableStateOf(true)
        compose.showComponents {
            if (open) {
                EndRecordingDialog(
                    "Exit",
                    onConfirm = {
                        calls += "exit"
                        open = false
                    },
                    onDismiss = {
                        calls += "cancel"
                        open = false
                    },
                )
            }
        }

        compose.onNodeWithText("Stop the recording?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        open = true
        compose.onNodeWithText("Exit").performClick()
        assertEquals(listOf("cancel", "exit"), calls)
    }

    @Test
    fun aScreensMessageShowsInTheSnackbarThenIsCleared() {
        var message by mutableStateOf<String?>(null)
        compose.showComponents { SnackbarMessage(message, onShown = { message = null }) }

        message = "Could not make the change. Please try again."
        compose.onNodeWithText("Could not make the change. Please try again.").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(10_000)
        compose.waitForIdle()

        assertNull(message)
        compose.onNodeWithText("Could not make the change", substring = true).assertDoesNotExist()
    }

    @Test
    fun playingAStationWithNothingRecordingPlaysAtOnce() {
        val player = FakeRadioPlayer().apply { state.value = SampleData.playing }
        compose.showComponents(player = player) { PlayButtons() }

        compose.onNodeWithText("Play another station").performClick()

        compose.onNodeWithText("Stop the recording?").assertDoesNotExist()
        assertEquals(
            listOf(FakeRadioPlayer.Command.PlayStation(SampleData.meadowTalk.id)),
            player.commands,
        )
    }

    @Test
    fun playingAnotherStationWhileRecordingAsksFirst() {
        val player = FakeRadioPlayer().apply { state.value = SampleData.recording }
        compose.showComponents(player = player) { PlayButtons() }

        compose.onNodeWithText("Play another station").performClick()
        compose.onNodeWithText("Stop the recording?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Stop the recording?").assertDoesNotExist()
        assertEquals(emptyList<FakeRadioPlayer.Command>(), player.commands)

        compose.onNodeWithText("Play another station").performClick()
        compose.onNodeWithText("Play").performClick()
        assertEquals(
            listOf(FakeRadioPlayer.Command.PlayStation(SampleData.meadowTalk.id)),
            player.commands,
        )
    }

    @Test
    fun playingTheStationBeingRecordedDoesNotAsk() {
        val player = FakeRadioPlayer().apply { state.value = SampleData.recording }
        compose.showComponents(player = player) { PlayButtons() }

        compose.onNodeWithText("Play the same station").performClick()

        compose.onNodeWithText("Stop the recording?").assertDoesNotExist()
        assertEquals(
            listOf(FakeRadioPlayer.Command.PlayStation(SampleData.harbourJazz.id)),
            player.commands,
        )
    }

    @Test
    fun playingASavedRecordingOrExitingWhileRecordingAsksFirst() {
        val player = FakeRadioPlayer().apply { state.value = SampleData.recording }
        compose.showComponents(player = player) { PlayButtons() }

        compose.onNodeWithText("Play a recording").performClick()
        compose.onNodeWithText("Play").performClick()
        compose.onNodeWithText("Leave").performClick()
        compose.onNodeWithText("Exit").performClick()

        assertEquals(
            listOf(
                FakeRadioPlayer.Command.PlayRecording(SampleData.recordingAac.id),
                FakeRadioPlayer.Command.Exit,
            ),
            player.commands,
        )
    }

    @Test
    fun theQuestionIsStillAskedAfterRotation() {
        val player = FakeRadioPlayer().apply { state.value = SampleData.recording }
        val restoration = StateRestorationTester(compose)
        restoration.setContent { RadioHzTheme { ProvidePlayerActions(player) { PlayButtons() } } }

        compose.onNodeWithText("Play a recording").performClick()
        restoration.emulateSavedInstanceStateRestore()

        compose.onNodeWithText("Stop the recording?").assertIsDisplayed()
        compose.onNodeWithText("Play").performClick()
        assertEquals(
            listOf(FakeRadioPlayer.Command.PlayRecording(SampleData.recordingAac.id)),
            player.commands,
        )
    }

    @Test
    fun theQuestionGoesWhenTheRecordingEndsWhileItIsOpen() {
        val player = FakeRadioPlayer().apply { state.value = SampleData.recording }
        compose.showComponents(player = player) { PlayButtons() }

        compose.onNodeWithText("Leave").performClick()
        compose.onNodeWithText("Stop the recording?").assertIsDisplayed()
        // The sleep timer, low space or the notification's Stop recording ends it.
        player.state.value = SampleData.playing

        compose.onNodeWithText("Stop the recording?").assertDoesNotExist()
        assertEquals(emptyList<FakeRadioPlayer.Command>(), player.commands)
        compose.onNodeWithText("Leave").performClick()
        compose.onNodeWithText("Stop the recording?").assertDoesNotExist()
        assertEquals(listOf(FakeRadioPlayer.Command.Exit), player.commands)
    }

    @Test
    fun theQuestionDoesNotComeBackAfterTheProcessEnds() {
        var player = FakeRadioPlayer().apply { state.value = SampleData.recording }
        val restoration = StateRestorationTester(compose)
        restoration.setContent { RadioHzTheme { ProvidePlayerActions(player) { PlayButtons() } } }

        compose.onNodeWithText("Play a recording").performClick()
        // A new process has a new player, with nothing loaded and so nothing recording.
        player = FakeRadioPlayer()
        restoration.emulateSavedInstanceStateRestore()

        compose.onNodeWithText("Stop the recording?").assertDoesNotExist()
        player.state.value = SampleData.recording
        compose.onNodeWithText("Stop the recording?").assertDoesNotExist()
        assertEquals(emptyList<FakeRadioPlayer.Command>(), player.commands)
    }

    @Test
    fun anOpenMenuIsStillOpenAfterRotation() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            RadioHzTheme {
                CompositionLocalProvider(
                    LocalAppMenuActions provides RecordedMenuActions().actions,
                ) {
                    Column {
                        MoreOptionsButton()
                        SortLine(listOf("Your order", "Name"), 0, onSort = {}, count = "2 stations")
                    }
                }
            }
        }

        compose.onNodeWithContentDescription("More options").performClick()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Settings").assertIsDisplayed()
        compose.onNodeWithText("Settings").performClick()

        compose.onNodeWithContentDescription("Sort: Your order").performClick()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Name").assertIsDisplayed()
    }

    @Test
    fun thePlayingMarkerIsOnTheLoadedStationWhileSoundIsExpected() = runTest {
        val player = FakeRadioPlayer()
        val seen = mutableListOf<String?>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            player.playingStationId().collect { seen += it }
        }
        val station = SampleData.harbourJazz.id

        for (status in PlayerStatus.entries) {
            player.state.value = SampleData.playing.copy(status = status)
        }
        player.state.value = SampleData.playingRecording
        player.state.value = SampleData.recording
        player.state.value = PlayerState()

        // Connecting, Playing; Paused; Waiting for network, Reconnecting; Error; a saved recording;
        // recording; nothing loaded. Each value is given only when it changes.
        assertEquals(listOf(null, station, null, station, null, station, null), seen)
    }

    @Test
    fun theRecordedSoFarIsTheRecordingPartOfTheProgressGivenWhenItChanges() = runTest {
        val player = FakeRadioPlayer()
        val seen = mutableListOf<RecordedSoFar>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            player.recordedSoFar().collect { seen += it }
        }

        player.progress.value = PlayerProgress(recorded = 1.seconds, recordedBytes = 16_000)
        player.progress.value =
            PlayerProgress(recorded = 1.seconds, recordedBytes = 16_000, position = 5.seconds)
        player.progress.value = PlayerProgress(recorded = 2.seconds, recordedBytes = 32_000)

        assertEquals(
            listOf(
                RecordedSoFar(0.seconds, 0),
                RecordedSoFar(1.seconds, 16_000),
                RecordedSoFar(2.seconds, 32_000),
            ),
            seen,
        )
    }

    @Test
    fun aMessageCutShortWhenTheScreenLeavesShowsAgainWhenItReturns() {
        val text = "Could not make the change. Please try again."
        var message by mutableStateOf<String?>(text)
        var onScreen by mutableStateOf(true)
        compose.showComponents {
            if (onScreen) SnackbarMessage(message, onShown = { message = null })
        }

        compose.onNodeWithText(text).assertIsDisplayed()
        onScreen = false
        compose.onNodeWithText(text).assertDoesNotExist()
        assertEquals(text, message)
        onScreen = true
        compose.onNodeWithText(text).assertIsDisplayed()
    }

    @Test
    fun theKeyboardReachesEveryControlInOrderAndEnterOrTheCentreKeyActivatesIt() {
        lateinit var inputModes: InputModeManager
        compose.showComponents {
            inputModes = LocalInputModeManager.current
            StationRow(
                SampleData.harbourJazz,
                false,
                onClick = { calls += "row" },
                onFavouriteClick = { calls += "heart" },
                onLongClick = {},
            )
            SectionHeader("Jazz", onClick = { calls += "section" })
            Shortcut("Jazz", onClick = { calls += "shortcut" })
            RemovableChip("FIP", onRemove = { calls += "clear" })
            SwitchRow("Pure black", false, onCheckedChange = { calls += "switch" })
            CouldNotUpdate(onRetry = { calls += "retry" }, retryLabel = "Retry Jazz")
            val state = SampleData.playing
            MiniPlayer(
                state.item!!,
                state.status,
                state.song,
                null,
                onClick = { calls += "mini player" },
                onPlayPause = { calls += "pause" },
            )
        }
        val controls =
            listOf(
                "row",
                "heart",
                "section",
                "shortcut",
                "clear",
                "switch",
                "retry",
                "mini player",
                "pause",
            )

        // A keyboard takes the window out of touch mode, where controls take focus.
        compose.runOnUiThread { inputModes.requestInputMode(InputMode.Keyboard) }
        compose.onAllNodes(hasClickAction())[0].requestFocus()
        controls.indices.forEach { index ->
            if (index > 0) pressKey(KeyEvent.KEYCODE_TAB)
            pressKey(if (index % 2 == 0) KeyEvent.KEYCODE_ENTER else KeyEvent.KEYCODE_DPAD_CENTER)
        }
        assertEquals(controls, calls)
    }

    @Test
    fun arrowsMirrorRightToLeftAndMediaControlsDoNot() {
        val resources = ApplicationProvider.getApplicationContext<Context>().resources
        fun mirrors(icon: Int) = ImageVector.vectorResource(null, resources, icon).autoMirror

        listOf(R.drawable.ic_arrow_back, R.drawable.ic_arrow_forward, R.drawable.ic_chevron_right)
            .forEach { assertTrue(resources.getResourceEntryName(it), mirrors(it)) }
        listOf(
                R.drawable.ic_play_arrow_filled,
                R.drawable.ic_pause_filled,
                R.drawable.ic_stop_filled,
                R.drawable.ic_replay_10,
                R.drawable.ic_forward_10,
                R.drawable.ic_fiber_manual_record_filled,
                R.drawable.ic_graphic_eq,
            )
            .forEach { assertFalse(resources.getResourceEntryName(it), mirrors(it)) }
    }

    /**
     * Copy, which Material Symbols does not mirror, and Recording format's two arrows, which point
     * both ways, stay as they are right to left.
     */
    @Test
    fun iconsThatPointNeitherWayDoNotMirror() {
        val resources = ApplicationProvider.getApplicationContext<Context>().resources
        listOf(R.drawable.ic_content_copy, R.drawable.ic_sync_alt).forEach {
            assertFalse(
                resources.getResourceEntryName(it),
                ImageVector.vectorResource(null, resources, it).autoMirror,
            )
        }
    }

    @Test
    fun thePlayingLineMovesWhilePlaying() {
        assertTrue(playingLineMoves(playing = true))
    }

    @Test
    fun thePlayingLineIsStillWhenPaused() {
        assertFalse(playingLineMoves(playing = false))
    }

    @Test
    fun thePlayingLineIsStillWhenAnimationsAreRemoved() {
        ShadowUiAutomation.setAnimationScaleCompat(0f)

        assertFalse(playingLineMoves(playing = true))
    }

    /**
     * The playing line is Material's wavy line with the values docs/design-system.md gives: half
     * its wave's height, a wave 1.6 times as long, and one wave in 3 seconds. Drawn beside
     * Material's line given those values, it matches it on every frame looked at, and it differs
     * from the same line moving at Material's speed, a wave a second.
     */
    @Test
    fun thePlayingLineIsMaterialsLineAtHalfItsHeightALongerWaveAndAThirdOfItsSpeed() {
        val wavelength = WavyProgressIndicatorDefaults.LinearDeterminateWavelength * 1.6f
        compose.mainClock.autoAdvance = false
        compose.showComponents {
            Column {
                PlayingLine(playing = true, Modifier.width(200.dp))
                // In a box as the playing line's own is, so that both are measured alike.
                Box(Modifier.width(200.dp).testTag(DOCUMENTED_LINE)) {
                    LinearWavyProgressIndicator(
                        progress = { 1f },
                        amplitude = { 0.5f },
                        wavelength = wavelength,
                        waveSpeed = wavelength / 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Box(Modifier.width(200.dp).testTag(MATERIALS_SPEED)) {
                    LinearWavyProgressIndicator(
                        progress = { 1f },
                        amplitude = { 0.5f },
                        wavelength = wavelength,
                        waveSpeed = wavelength,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        fun image(tag: String) = compose.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
        listOf(100L, 400L, 1_000L).forEach {
            compose.mainClock.advanceTimeBy(it)
            val line = image(PLAYING_LINE_TAG)
            assertTrue(
                "at ${compose.mainClock.currentTime} ms",
                line.sameAs(image(DOCUMENTED_LINE)),
            )
            assertFalse(
                "at ${compose.mainClock.currentTime} ms",
                line.sameAs(image(MATERIALS_SPEED)),
            )
        }
    }

    /**
     * Presses the key with [code] on the window, as a keyboard does: it goes to whatever has focus,
     * which may have no semantics of its own to send it to.
     */
    private fun pressKey(code: Int) {
        val view = (compose.onRoot().fetchSemanticsNode().root as ViewRootForTest).view
        compose.runOnUiThread {
            view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
        compose.waitForIdle()
    }

    /** Whether the playing line looks different half a second on. */
    private fun playingLineMoves(playing: Boolean): Boolean {
        compose.mainClock.autoAdvance = false
        compose.showComponents { PlayingLine(playing, Modifier.width(200.dp)) }
        compose.mainClock.advanceTimeBy(100)
        val before = compose.onRoot().captureToImage().asAndroidBitmap()
        compose.mainClock.advanceTimeBy(500)
        val after = compose.onRoot().captureToImage().asAndroidBitmap()
        return !before.sameAs(after)
    }

    /** Buttons that play through the player actions they are shown with. */
    @Composable
    private fun PlayButtons() {
        val actions = LocalPlayerActions.current
        Column {
            TextButton(onClick = { actions.playStation(SampleData.meadowTalk.id) }) {
                Text("Play another station")
            }
            TextButton(onClick = { actions.playStation(SampleData.harbourJazz.id) }) {
                Text("Play the same station")
            }
            TextButton(onClick = { actions.playRecording(SampleData.recordingAac.id) }) {
                Text("Play a recording")
            }
            TextButton(onClick = actions::exit) { Text("Leave") }
        }
    }

    /** A sort in the sort line's menu. */
    private fun sortChoice(name: String) =
        hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)

    /** The text layout of [node], or null if it has no text laid out. */
    private fun textLayout(node: SemanticsNode): TextLayoutResult? {
        val layouts = mutableListOf<TextLayoutResult>()
        val laidOut =
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
        return if (laidOut == true) layouts.single() else null
    }

    /** Whether a text is laid out on one line, so no word in it is broken. */
    /**
     * The buttons of a group drawn side by side in [image], found as the pixels that differ from
     * the background, the corner pixel of the image, where the first button's round end leaves it.
     */
    private class ButtonRuns(private val image: PixelMap) {
        private val background = image[0, 0]

        private val rows = (0 until image.height).filter { y -> runs(y).isNotEmpty() }

        private val middle = (rows.first() + rows.last()) / 2

        private fun differs(colour: Color) =
            listOf(
                    colour.red - background.red,
                    colour.green - background.green,
                    colour.blue - background.blue,
                )
                .any { abs(it) > 0.01f }

        /**
         * The runs of drawn pixels across the row [y], each from its first to its last. A pixel or
         * two of a white label as light as the background does not break a run; the 2 dp gap
         * between buttons, 4 pixels at xhdpi, does.
         */
        private fun runs(y: Int): List<IntRange> {
            val runs = mutableListOf<IntRange>()
            var start = -1
            var end = -1
            for (x in 0 until image.width) {
                if (!differs(image[x, y])) continue
                if (start >= 0 && x - end > 3) {
                    runs += start..end
                    start = -1
                }
                if (start < 0) start = x
                end = x
            }
            if (start >= 0) runs += start..end
            return runs
        }

        /** Each button's colour 4 dp in from its start, at its middle, away from its text. */
        fun containers(): List<Color> = runs(middle).map { image[it.first + 8, middle] }

        /**
         * How far in from each button's start and end its edge is, [below] pixels under the top of
         * the buttons, against the middle.
         */
        fun insets(below: Float): List<Pair<Int, Int>> {
            val sides = runs(middle)
            val near = runs(rows.first() + below.roundToInt())
            return sides.zip(near) { side, edge ->
                (edge.first - side.first) to (side.last - edge.last)
            }
        }

        /**
         * The buttons' outline: on each row of pixels from their top to their middle, where each
         * button starts and ends. A light button's anti-aliased edge can be a pixel lighter than a
         * dark one's, which [sameShapeAs] allows.
         */
        private val outline: List<List<IntRange>> = (rows.first()..middle).map { runs(it) }

        /** Whether [other] draws the same buttons, to within a pixel at each edge. */
        fun sameShapeAs(other: ButtonRuns): Boolean =
            outline.size == other.outline.size &&
                outline.zip(other.outline).all { (row, others) ->
                    row.size == others.size &&
                        row.zip(others).all { (a, b) ->
                            abs(a.first - b.first) <= 1 && abs(a.last - b.last) <= 1
                        }
                }

        /** The width of each gap between neighbouring buttons, at the middle. */
        fun gaps(): List<Int> = runs(middle).zipWithNext { a, b -> b.first - a.last - 1 }
    }

    private fun isOnOneLine() = SemanticsMatcher("on one line") { textLayout(it)?.lineCount == 1 }

    /** Whether the copy button reads "Copied", as it does while it shows its tick. */
    private fun showsIcon(copied: Boolean) =
        if (copied) SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Copied")
        else SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription)
}

/** The test tag of Material's line given the playing line's documented values. */
private const val DOCUMENTED_LINE = "documented_line"

/** The test tag of Material's line with the playing line's wave, moving at a wave a second. */
private const val MATERIALS_SPEED = "materials_speed"

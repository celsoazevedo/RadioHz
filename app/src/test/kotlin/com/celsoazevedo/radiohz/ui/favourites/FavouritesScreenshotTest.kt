package com.celsoazevedo.radiohz.ui.favourites

import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.rightClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.FavouritesView
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.answerRemoveQuestion
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.testing.assertRemoveQuestion
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The key screens of Favourites (docs/testing.md, screenshots), on a phone in light unless named
 * otherwise, with the sample favourites. Baselines live in src/test/screenshots/favourites.
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-mdpi")
class FavouritesScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph().withSampleData()

    private fun show(
        style: SchemeStyle = SchemeStyle.Light,
        grid: Boolean = false,
        layout: WindowLayout = WindowLayout(),
        playing: Boolean = false,
        connecting: Boolean = false,
    ) {
        if (grid) graph.settings.settings.value = Settings(favouritesView = FavouritesView.Grid)
        if (playing) graph.player.state.value = SampleData.playing
        if (connecting) {
            graph.player.state.value = SampleData.playing.copy(status = PlayerStatus.Connecting)
        }
        compose.showFavourites(graph, layout, style)
    }

    private fun capture(name: String) {
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("favourites/$name.png")
        compose.assertNoTextCutOff()
    }

    @Test
    fun listPlaying() {
        show(playing = true)
        capture("list_playing")
    }

    @Test
    fun gridPlaying() {
        show(grid = true, playing = true)
        capture("grid_playing")
    }

    /** The playing station connecting: the loading ring in place of its playing icon. */
    @Test
    fun listConnecting() {
        show(connecting = true)
        capture("list_connecting")
    }

    @Test
    fun listConnectingDark() {
        show(SchemeStyle.Dark, connecting = true)
        capture("list_connecting_dark")
    }

    @Test
    @Config(fontScale = 2f)
    fun listConnectingLargeText() {
        show(connecting = true)
        capture("list_connecting_200")
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun listConnectingRightToLeft() {
        show(connecting = true)
        capture("list_connecting_rtl")
    }

    @Test
    fun gridConnecting() {
        show(grid = true, connecting = true)
        capture("grid_connecting")
    }

    @Test
    fun gridConnectingDark() {
        show(SchemeStyle.Dark, grid = true, connecting = true)
        capture("grid_connecting_dark")
    }

    @Test
    fun loading() {
        graph.favourites.reads.value = Reads.Hang
        show()
        capture("list_loading")
    }

    @Test
    fun empty() {
        graph.favourites.put(emptyList())
        show()
        capture("list_empty")
    }

    @Test
    fun emptyDark() {
        graph.favourites.put(emptyList())
        show(SchemeStyle.Dark)
        capture("list_empty_dark")
    }

    @Test
    @Config(fontScale = 2f)
    fun emptyLargeText() {
        graph.favourites.put(emptyList())
        show()
        capture("list_empty_200")
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun emptyRightToLeft() {
        graph.favourites.put(emptyList())
        show()
        capture("list_empty_rtl")
    }

    @Test
    fun error() {
        graph.favourites.reads.value = Reads.Fail
        show()
        capture("list_error")
    }

    @Test
    fun reorderMode() {
        show()
        compose.onNode(favourite(SampleData.nowherePop)).performTouchInput { longClick() }
        compose.onNodeWithText("Reorder").performClick()
        compose.onNodeWithText("Done").assertExists()
        compose.onNodeWithText("Reorder").assertDoesNotExist()
        capture("list_reorder")
    }

    @Test
    fun pressAndHoldMenu() {
        show(grid = true, playing = true)
        compose.onNode(favourite(SampleData.nowherePop)).performMouseInput { rightClick() }
        compose.onNodeWithText("Reorder").assertExists()
        compose.waitForIdle()
        captureScreenRoboImage("favourites/grid_menu.png")
        compose.assertNoTextCutOff()
    }

    /** Opens the sort menu over the page and captures it: the sort chosen in `secondary`. */
    private fun captureSortMenu(name: String, style: SchemeStyle = SchemeStyle.Light) {
        show(style)
        compose.onNodeWithContentDescription("Sort:", substring = true).performClick()
        compose.onNode(isPopup()).assertExists()
        compose.waitForIdle()
        captureScreenRoboImage("favourites/$name.png")
        compose.assertNoTextCutOff()
    }

    @Test fun sortMenu() = captureSortMenu("list_sort_menu")

    @Test fun sortMenuDark() = captureSortMenu("list_sort_menu_dark", SchemeStyle.Dark)

    @Test fun sortMenuPureBlack() = captureSortMenu("list_sort_menu_black", SchemeStyle.Black)

    @Test @Config(fontScale = 2f) fun sortMenuLargeText() = captureSortMenu("list_sort_menu_200")

    /** Removes Nowhere Pop by its heart, answering the question with Remove. */
    private fun removeNowherePop() {
        compose.onNodeWithContentDescription("Remove Nowhere Pop from favourites").performClick()
        compose.answerRemoveQuestion()
        compose.onNodeWithText("Undo").assertExists()
    }

    /** Asks to remove Nowhere Pop by its heart, and captures the question over the page. */
    private fun captureQuestion(name: String) {
        compose.onNodeWithContentDescription("Remove Nowhere Pop from favourites").performClick()
        compose.assertRemoveQuestion("Nowhere Pop")
        compose.waitForIdle()
        captureScreenRoboImage("favourites/$name.png")
        compose.assertNoTextCutOff()
    }

    @Test
    fun undoSnackbar() {
        show(playing = true)
        removeNowherePop()
        capture("list_undo")
    }

    @Test
    fun undoSnackbarDark() {
        show(SchemeStyle.Dark, playing = true)
        removeNowherePop()
        capture("list_undo_dark")
    }

    @Test
    @Config(fontScale = 2f)
    fun undoSnackbarLargeText() {
        show(playing = true)
        removeNowherePop()
        capture("list_undo_200")
    }

    @Test
    fun removeQuestion() {
        show(playing = true)
        captureQuestion("list_remove_question")
    }

    @Test
    fun removeQuestionDark() {
        show(SchemeStyle.Dark, playing = true)
        captureQuestion("list_remove_question_dark")
    }

    @Test
    @Config(fontScale = 2f)
    fun removeQuestionLargeText() {
        show(playing = true)
        captureQuestion("list_remove_question_200")
    }

    @Test
    fun listDark() {
        show(SchemeStyle.Dark, playing = true)
        capture("list_dark")
    }

    @Test
    fun gridPureBlack() {
        show(SchemeStyle.Black, grid = true, playing = true)
        capture("grid_black")
    }

    @Test
    @Config(fontScale = 2f)
    fun listLargeText() {
        show(playing = true)
        capture("list_200")
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun listRightToLeft() {
        show(playing = true)
        capture("list_rtl")
    }

    /** The content beside the rail of a 700 dp window: four across. */
    @Test
    @Config(qualifiers = "en-rGB-w604dp-h1000dp")
    fun gridMedium() {
        show(grid = true, layout = WindowLayout(WidthClass.Medium), playing = true)
        capture("grid_medium")
    }

    /** The content between the rail and the Now playing pane of a 1280 dp window: five across. */
    @Test
    @Config(qualifiers = "en-rGB-w776dp-h800dp")
    fun gridExpanded() {
        show(grid = true, layout = WindowLayout(WidthClass.Expanded), playing = true)
        capture("grid_expanded")
    }

    /** Selects Harbour Jazz from its menu, then Nowhere Pop by a tap. */
    private fun selectTwo() {
        compose.onNode(favourite(SampleData.harbourJazz)).performTouchInput { longClick() }
        compose.onNodeWithText("Select").performClick()
        compose.onNode(favourite(SampleData.nowherePop)).performClick()
        compose.onNodeWithText("2 selected").assertExists()
    }

    @Test
    fun listSelecting() {
        show(playing = true)
        selectTwo()
        capture("list_selecting")
    }

    @Test
    fun gridSelecting() {
        show(grid = true, playing = true)
        selectTwo()
        capture("grid_selecting")
    }

    @Test
    fun listSelectingDark() {
        show(SchemeStyle.Dark, playing = true)
        selectTwo()
        capture("list_selecting_dark")
    }

    @Test
    @Config(fontScale = 2f)
    fun listSelectingLargeText() {
        show(playing = true)
        selectTwo()
        capture("list_selecting_200")
    }

    @Test
    @Config(qualifiers = "+ldrtl")
    fun listSelectingRightToLeft() {
        show(playing = true)
        selectTwo()
        capture("list_selecting_rtl")
    }

    @Test
    fun removeSelectedQuestion() {
        show(playing = true)
        selectTwo()
        compose.onNodeWithContentDescription("Remove from favourites").performClick()
        compose.onNodeWithText("Remove 2 stations from favourites?").assertExists()
        compose.waitForIdle()
        captureScreenRoboImage("favourites/list_remove_selected_question.png")
        compose.assertNoTextCutOff()
    }
}

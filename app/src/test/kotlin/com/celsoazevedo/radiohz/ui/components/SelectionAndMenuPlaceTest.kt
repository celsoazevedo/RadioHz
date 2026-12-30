package com.celsoazevedo.radiohz.ui.components

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.testing.useKeyboard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The selection bar and the header it stands in, the rows and tiles while selecting, and where a
 * press-and-hold menu opens (docs/design-system.md, pages, rows and tiles).
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class SelectionAndMenuPlaceTest {
    @get:Rule val compose = createComposeRule()

    private val calls = mutableListOf<String>()

    private fun selected(on: Boolean) =
        SemanticsMatcher.expectValue(SemanticsProperties.Selected, on)

    private fun clickLabelled(label: String) =
        SemanticsMatcher("click labelled $label") {
            it.config.getOrNull(SemanticsActions.OnClick)?.label == label
        }

    private fun button(label: String) =
        compose.onNode(hasContentDescription(label) and hasClickAction())

    // The selection bar.

    @Test
    fun theHeaderShowsTheSelectionBarWhileSelectingAndItsButtonsAct() {
        var count by mutableStateOf(0)
        compose.showComponents {
            PageHeader(
                "Favourites",
                selection =
                    if (count == 0) null
                    else
                        Selection(
                            count,
                            onClose = { calls += "close" },
                            onSelectAll = { calls += "all" },
                            actionLabel = "Remove from favourites",
                            onAction = { calls += "remove" },
                        ),
            )
        }
        compose.onNodeWithText("Favourites").assertIsDisplayed()

        count = 3
        compose.waitForIdle()

        compose.onNodeWithText("Favourites").assertDoesNotExist()
        compose.onNodeWithText("3 selected").assertIsDisplayed()
        button("Close selection").performClick()
        button("Select all").performClick()
        button("Remove from favourites").performClick()
        assertEquals(listOf("close", "all", "remove"), calls)
        compose.assertAccessible()

        count = 1
        compose.waitForIdle()
        compose.onNodeWithText("1 selected").assertIsDisplayed()
        count = 0
        compose.waitForIdle()
        compose.onNodeWithText("Favourites").assertIsDisplayed()
        compose.onNodeWithText("1 selected").assertDoesNotExist()
    }

    /** The header keeps the room of both, so that what is under it does not move. */
    @Test
    @Config(fontScale = 2f)
    fun theHeaderKeepsItsHeightAsTheSelectionBarComesAndGoes() {
        var selecting by mutableStateOf(false)
        compose.showComponents {
            PageHeader(
                "History",
                modifier = Modifier.testTag(HEADER),
                selection = if (!selecting) null else Selection(12, {}, {}, "Delete") {},
            )
        }
        val before = compose.onNodeWithTag(HEADER).fetchSemanticsNode().size

        selecting = true
        compose.waitForIdle()

        assertEquals(before, compose.onNodeWithTag(HEADER).fetchSemanticsNode().size)
        compose.assertNoTextCutOff()
    }

    // Rows and tiles while selecting.

    @Test
    fun aListRowWhileSelectingShowsItsTickInPlaceOfItsButtonAndReadsItsState() {
        var ticked by mutableStateOf<Boolean?>(null)
        compose.showComponents {
            ListRow(
                "FIP",
                supporting = "18:20 - 19:05",
                trailing = { CopyButton("FIP", contentDescription = "Copy FIP") },
                onClick = { calls += "tap" },
                onClickLabel = if (ticked == null) "Show songs" else "Select",
                ticked = ticked,
            )
        }
        val row = compose.onNode(hasText("FIP") and hasClickAction())
        row.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
        button("Copy FIP").assertIsDisplayed()

        ticked = false
        compose.waitForIdle()
        row.assert(selected(false)).assert(clickLabelled("Select"))
        button("Copy FIP").assertDoesNotExist()

        ticked = true
        compose.waitForIdle()
        row.assert(selected(true))
        compose.assertAccessible()
    }

    @Test
    fun aStationRowAndATileWhileSelectingReadWhetherTheyAreSelected() {
        compose.showComponents {
            Box {
                StationRow(
                    SampleData.harbourJazz,
                    isFavourite = true,
                    onClick = {},
                    onFavouriteClick = {},
                    ticked = true,
                    onClickLabel = "Deselect",
                )
            }
            Box(Modifier.padding(16.dp)) {
                StationTile(
                    SampleData.nowherePop,
                    onClick = {},
                    ticked = false,
                    onClickLabel = "Select",
                )
            }
        }

        compose
            .onNode(hasText(SampleData.harbourJazz.name) and hasClickAction())
            .assert(selected(true))
            .assert(clickLabelled("Deselect"))
        compose
            .onNode(hasContentDescription(SampleData.nowherePop.name) and hasClickAction())
            .assert(selected(false))
            .assert(clickLabelled("Select"))
        button("Remove ${SampleData.harbourJazz.name} from favourites").assertDoesNotExist()
        compose.assertAccessible()
    }

    /** A row a tap does nothing on, as a song in Tracks, responds to press and hold alone. */
    @Test
    fun aRowWithPressAndHoldAloneHasNoClickAndTakesTheMenuKey() {
        compose.showComponents {
            ListRow(
                "Low Tide",
                onLongClick = { calls += "hold" },
                onLongClickLabel = "Select",
            )
        }
        val row = compose.onNode(hasText("Low Tide"))
        row.assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))

        row.performTouchInput { longClick() }
        row.performMouseInput { rightClick() }
        row.performSemanticsAction(SemanticsActions.OnLongClick)
        compose.useKeyboard()
        row.performSemanticsAction(SemanticsActions.RequestFocus)
        row.performKeyInput { pressKey(Key.Menu) }

        assertEquals(listOf("hold", "hold", "hold", "hold"), calls)
    }

    // Where a press-and-hold menu opens.

    /** An item in the middle of the page, with its menu, its place given to it as the app does. */
    private fun showItem(layoutDirection: LayoutDirection = LayoutDirection.Ltr) {
        compose.showComponents {
            CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                val place = rememberMenuPlace()
                var open by remember { mutableStateOf(false) }
                Box(
                    Modifier.padding(top = 200.dp)
                        .fillMaxWidth()
                        .height(72.dp)
                        .testTag(ITEM)
                        .menuPlace(place) { open = true },
                ) {
                    Box(
                        Modifier.fillMaxWidth()
                            .height(72.dp)
                            .focusable()
                            .itemClickable(
                                onClick = {},
                                onLongClick = {
                                    place.takePress()
                                    open = true
                                },
                            ),
                    )
                    ItemMenu(
                        expanded = open,
                        onDismissRequest = { open = false },
                        place = place,
                        sections =
                            listOf(listOf(MenuEntry("Select", R.drawable.ic_check_circle) {})),
                    )
                }
            }
        }
    }

    /** Where a node is on the screen: the menu is in a window of its own. */
    private fun SemanticsNode.onScreen() = Rect(positionOnScreen, size.toSize())

    private fun itemBounds() = compose.onNodeWithTag(ITEM).fetchSemanticsNode().onScreen()

    private fun menuItemBounds() =
        compose.onNode(hasText("Select") and hasClickAction()).fetchSemanticsNode().onScreen()

    private val density
        get() = compose.density.density

    @Test
    fun pressAndHoldOpensTheMenuAtTheFinger() {
        showItem()
        val at = Offset(300f, 40f)

        compose.onNodeWithTag(ITEM).performTouchInput { longClick(at) }

        val item = itemBounds()
        val menu = menuItemBounds()
        assertEquals(item.left + at.x, menu.left, 1f)
        // The item sits under the menu's own padding at its top.
        assertTrue("$menu at ${item.top + at.y}", menu.top - (item.top + at.y) in 0f..(9 * density))
    }

    /**
     * The menu's window holds room for the groups' shadow above and below them, inside the scroll
     * whose clip would otherwise cut the shadow there. The tests above check that the groups stay
     * where Material places them, at the finger.
     */
    @Test
    fun theMenuKeepsRoomForItsShadowAboveAndBelowItsGroups() {
        showItem()

        compose.onNodeWithTag(ITEM).performTouchInput { longClick(Offset(300f, 40f)) }

        val window = compose.onNode(isPopup()).fetchSemanticsNode().onScreen()
        val menu = menuItemBounds()
        val room = MenuShadowRoom.value * density
        assertTrue("$menu in $window", menu.top - window.top >= room)
        assertTrue("$menu in $window", window.bottom - menu.bottom >= room)
    }

    @Test
    fun aRightClickOpensTheMenuAtThePointer() {
        showItem()
        val at = Offset(120f, 20f)

        compose.onNodeWithTag(ITEM).performMouseInput { rightClick(at) }

        val item = itemBounds()
        val menu = menuItemBounds()
        assertEquals(item.left + at.x, menu.left, 1f)
        assertTrue(menu.top - (item.top + at.y) in 0f..(9 * density))
    }

    /** Pressed near the window's end, the menu opens on the finger's other side, in the window. */
    @Test
    fun nearTheEndTheMenuTurnsToStayInTheWindow() {
        showItem()
        val item = itemBounds()
        val at = Offset(item.width - 4f, 40f)

        compose.onNodeWithTag(ITEM).performTouchInput { longClick(at) }

        val menu = menuItemBounds()
        assertEquals(item.left + at.x, menu.right, 1f)
    }

    @Test
    fun theMenuKeyOpensTheMenuAtTheItemsStartUnderIt() {
        showItem()
        val row = compose.onNodeWithTag(ITEM)
        compose.onNode(hasClickAction()).performSemanticsAction(SemanticsActions.RequestFocus)

        row.performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.F10) } }

        val item = itemBounds()
        val menu = menuItemBounds()
        assertEquals(item.left, menu.left, 1f)
        assertTrue("$menu under $item", menu.top >= item.bottom)
    }

    /** A screen reader's long click opens it at the item's start too: nothing presses it. */
    @Test
    fun aScreenReadersLongClickOpensTheMenuAtTheItemsStart() {
        showItem()

        compose.onNode(hasClickAction()).performSemanticsAction(SemanticsActions.OnLongClick)

        assertEquals(itemBounds().left, menuItemBounds().left, 1f)
    }

    @Test
    fun rightToLeftTheMenuOpensFromTheFingerTowardsTheStart() {
        showItem(LayoutDirection.Rtl)
        val at = Offset(300f, 40f)

        compose.onNodeWithTag(ITEM).performTouchInput { longClick(at) }

        assertEquals(itemBounds().left + at.x, menuItemBounds().right, 1f)
    }

    private companion object {
        const val ITEM = "item"
        const val HEADER = "header"
    }
}

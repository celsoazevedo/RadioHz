package com.celsoazevedo.radiohz.ui.components

import android.app.Application
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.testing.assertNoWordBroken
import com.celsoazevedo.radiohz.testing.screenReaderStops
import com.celsoazevedo.radiohz.testing.textLayouts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The shared rows, tiles, headers and links where they meet screen readers, large text, right to
 * left and a phone without a browser (docs/design-system.md, shared components).
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w360dp-h800dp-xhdpi")
class RowsHeadersAndLinksTest {
    @get:Rule val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()

    /** The node info an accessibility service gets for the node [matcher] finds. */
    private fun infoOf(matcher: SemanticsMatcher, useUnmergedTree: Boolean = false) =
        infoOf(compose.onNode(matcher, useUnmergedTree).fetchSemanticsNode())

    private fun infoOf(node: SemanticsNode): AccessibilityNodeInfo? =
        (node.root as ViewRootForTest)
            .view
            .accessibilityNodeProvider
            ?.createAccessibilityNodeInfo(node.id)

    /** The label a service gets for the action [id] of [info]: what TalkBack says it does. */
    private fun actionLabel(info: AccessibilityNodeInfo?, id: Int): String? =
        checkNotNull(info).actionList.single { it.id == id }.label?.toString()

    @Test
    fun aRowsTapAndPressAndHoldSayWhatTheyDo() {
        compose.showComponents {
            ListRow(
                "FIP",
                supporting = "18:20 - 19:05 · 7 songs",
                onClick = {},
                onClickLabel = "Show songs",
                onLongClick = {},
                onLongClickLabel = "Open the menu",
            )
        }

        val row = infoOf(hasText("FIP") and hasClickAction())
        assertEquals("Show songs", actionLabel(row, AccessibilityNodeInfo.ACTION_CLICK))
        assertEquals("Open the menu", actionLabel(row, AccessibilityNodeInfo.ACTION_LONG_CLICK))
    }

    @Test
    fun aStationRowAndATileSayThatATapPlays() {
        compose.showComponents {
            StationRow(SampleData.harbourJazz, true, onClick = {}, onFavouriteClick = {})
            StationTile(SampleData.riversideClassical, onClick = {})
        }

        listOf(SampleData.harbourJazz, SampleData.riversideClassical).forEach {
            val item = infoOf(hasText(it.name, substring = true) and hasClickAction())
            assertEquals(it.name, "Play", actionLabel(item, AccessibilityNodeInfo.ACTION_CLICK))
        }
    }

    @Test
    fun aSectionHeaderSaysThatATapShowsTheWholeList() {
        compose.showComponents { SectionHeader("Popular worldwide", onClick = {}) }

        val header = infoOf(hasText("Popular worldwide") and hasClickAction())
        assertEquals("Show all", actionLabel(header, AccessibilityNodeInfo.ACTION_CLICK))
    }

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h800dp-xhdpi", fontScale = 2f)
    fun aRowShowsItsSecondLineWholeUnlessItSumsUpAnItemOfAList() {
        val credit = "Station data from radio-browser.info, a free directory run by volunteers"
        compose.showComponents {
            ListRow("Kept", supporting = "$credit, kept whole")
            ListRow("Shortened", supporting = "$credit, shortened", summary = true)
        }

        assertFalse("the whole line", exceedsItsLines("$credit, kept whole"))
        assertTrue("the line in a list", exceedsItsLines("$credit, shortened"))
        compose.assertNoTextCutOff()
    }

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h800dp-xhdpi", fontScale = 2f)
    fun aChoicesLongDetailShowsWholeInAWindowAndInAGroup() {
        val detail = "Lossless, so files are large, and no better than what the station sends"
        compose.showComponents {
            Group { item { ChoiceRow("In a group", true, onClick = {}, detail = "$detail.") } }
            ChoiceDialog(
                "Converted format",
                listOf("In a window"),
                selected = 0,
                onSelect = {},
                onDismiss = {},
                details = listOf("$detail!"),
            )
        }

        assertFalse("in the group", exceedsItsLines("$detail."))
        assertFalse("in the window", exceedsItsLines("$detail!"))
        compose.assertNoTextCutOff()
    }

    /** Whether the text [text] stops at a line limit, ending in an ellipsis. */
    private fun exceedsItsLines(text: String) =
        textLayouts(compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode())
            .single()
            .multiParagraph
            .didExceedMaxLines

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h800dp-xhdpi", fontScale = 2f)
    fun aPageTitleKeepsItsWordsWholeBesideItsButtonsAt320Dp() = checkPageTitle()

    @Test
    @Config(qualifiers = "en-rGB-w360dp-h800dp-xhdpi", fontScale = 2f)
    fun aPageTitleKeepsItsWordsWholeBesideItsButtonsAt360Dp() = checkPageTitle()

    @Test
    @Config(qualifiers = "en-rXA-w320dp-h800dp-xhdpi")
    fun aPageTitleKeepsItsWordsWholeBesideItsButtonsInLongText() = checkPageTitle()

    @Test
    @Config(qualifiers = "en-rXA-w320dp-h800dp-xhdpi", fontScale = 2f)
    fun aPageTitleKeepsItsWordsWholeBesideItsButtonsInLongTextAt200Percent() = checkPageTitle()

    /**
     * Favourites' header while reordering, whose Done button leaves the title the least room: no
     * word broken, nothing cut off, and read in the order shown.
     */
    private fun checkPageTitle() {
        var title = ""
        var done = ""
        compose.showComponents {
            title = stringResource(R.string.tab_favourites)
            done = stringResource(R.string.favourites_done)
            PageHeader(title) { TextButton(onClick = {}) { Text(done) } }
        }

        compose.assertNoWordBroken()
        compose.assertNoTextCutOff()
        assertEquals(
            listOf(
                "$title [heading]",
                "$done [button] {click}",
                "${app.getString(R.string.more_options)} [button] {click}",
            ),
            compose.screenReaderStops(),
        )
    }

    @Test
    @Config(qualifiers = "ar-rXB-w411dp-h891dp-xhdpi")
    fun aLeftToRightTitleStandsBesideTheBackButtonInARightToLeftPage() {
        compose.showComponents { SubPageHeader("Apache-2.0", onBack = {}) }

        val title = compose.onNodeWithText("Apache-2.0").fetchSemanticsNode()
        val back =
            compose
                .onNodeWithContentDescription(app.getString(R.string.back))
                .fetchSemanticsNode()
                .boundsInRoot
        val drawnRight = title.boundsInRoot.left + textLayouts(title).single().getLineRight(0)
        assertTrue(
            "${back.left - drawnRight} px from the back button",
            back.left - drawnRight < 48f,
        )
    }

    @Test
    fun aTileCutByAScrollingGridsEdgeKeepsItsNameForScreenReaders() {
        val stations = listOf(SampleData.harbourJazz, SampleData.meadowTalk, SampleData.nowherePop)
        compose.showComponents {
            // Shorter than a tile's logo, so the grid's lower edge crosses the logos and hides
            // the names under them.
            LazyVerticalGrid(GridCells.Fixed(3), Modifier.height(50.dp)) {
                items(stations, key = { it.id }) { StationTile(it, onClick = {}) }
            }
        }

        stations.forEach { station ->
            assertTrue(station.name, checkNotNull(infoOf(favouriteTile(station))).isVisibleToUser)
            // Compose gives services the name's text, out of view, but marks it not visible
            // (Compose UI 1.13, isAccessibilityShouldIncludeOffscreenChildrenEnabled), and the
            // accessibility checks count only text that is.
            val name = infoOf(hasText(station.name) and hasClickAction().not(), true)
            assertFalse(station.name, checkNotNull(name).isVisibleToUser)
        }
        // Each tile still has a label a screen reader can speak (SpeakableTextPresentCheck).
        compose.assertAccessible()
    }

    private fun favouriteTile(station: Station) = hasText(station.name) and hasClickAction()

    @Test
    fun aWebPageWithNoBrowserToOpenItIsSaidInTheSnackbar() {
        shadowOf(app).checkActivities(true)
        compose.showComponents {
            val openPage = rememberWebPageOpener()
            TextButton(onClick = { openPage("https://stations.example/fip") }) {
                Text("Visit website")
            }
        }

        compose.onNodeWithText("Visit website").performClick()

        compose.onNodeWithText(app.getString(R.string.no_browser)).assertIsDisplayed()
        assertEquals(null, shadowOf(app).nextStartedActivity)
    }

    @Test
    fun aWebPageThatOpensSaysNothing() {
        compose.showComponents {
            val openPage = rememberWebPageOpener()
            TextButton(onClick = { openPage("https://stations.example/fip") }) {
                Text("Visit website")
            }
        }

        compose.onNodeWithText("Visit website").performClick()

        assertEquals("https://stations.example/fip", shadowOf(app).nextStartedActivity.dataString)
        compose.onNodeWithText(app.getString(R.string.no_browser)).assertDoesNotExist()
    }
}

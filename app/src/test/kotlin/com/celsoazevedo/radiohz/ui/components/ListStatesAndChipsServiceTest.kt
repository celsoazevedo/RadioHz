package com.celsoazevedo.radiohz.ui.components

import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.testing.announcedWhile
import com.celsoazevedo.radiohz.testing.screenReaderOn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The removable chip, the named Retry and the list states' messages as accessibility services get
 * them: the node info Compose's accessibility node provider gives, and the events it sends.
 * TalkBack reads a merged control's own node and the parts Compose gives it as children, each by
 * its content description or else its text; and it announces a content change only when the node
 * the event comes from is a live region, reading what that node holds (TalkBack's
 * `EventTypeWindowContentChangedFeedbackRule`).
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w360dp-h800dp-xhdpi")
class ListStatesAndChipsServiceTest {
    @get:Rule val compose = createComposeRule()

    private fun root(): SemanticsNode =
        compose.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes().first()

    private fun provider() =
        checkNotNull((root().root as ViewRootForTest).view.accessibilityNodeProvider)

    private fun info(id: Int): AccessibilityNodeInfo =
        checkNotNull(provider().createAccessibilityNodeInfo(id))

    /**
     * The node infos of the node [id]'s children, as a service walks them. `getChildId` is hidden;
     * its upper 32 bits are the child's virtual view ID, Compose's semantics ID.
     */
    private fun children(id: Int): List<AccessibilityNodeInfo> {
        val parent = info(id)
        val childId = AccessibilityNodeInfo::class.java.getMethod("getChildId", Int::class.java)
        return (0 until parent.childCount).map { index ->
            info(((childId.invoke(parent, index) as Long) shr 32).toInt())
        }
    }

    /** What a service reads for the control [id]: its own node and its parts, in order. */
    private fun words(id: Int): List<String> =
        (listOf(info(id)) + children(id)).mapNotNull {
            (it.contentDescription ?: it.text)?.toString()
        }

    private fun clickable(text: String): Int =
        compose.onNode(hasText(text) and hasClickAction()).fetchSemanticsNode().id

    // The removable chip.

    @Test
    @Suppress("DEPRECATION") // isChecked: what services read on every API level.
    fun theRemovableChipIsAButtonNamedByItsLabelThatClearsTheFilter() {
        compose.showComponents { RemovableChip("Harbour Jazz", onRemove = {}) }

        val chip = clickable("Harbour Jazz")
        val node = info(chip)

        assertEquals("android.widget.Button", node.className.toString())
        assertEquals(listOf("Harbour Jazz"), words(chip))
        assertFalse("checkable", node.isCheckable)
        assertFalse("checked", node.isChecked)
        assertFalse("selected", node.isSelected)
        assertNull(node.stateDescription)
        assertEquals(
            "Clear filter",
            node.actionList.single { it.id == AccessibilityNodeInfo.ACTION_CLICK }.label.toString(),
        )
        children(chip).forEach { assertFalse(it.className.toString(), it.isCheckable) }
    }

    // A Retry that names what it retries.

    @Test
    fun aNamedRetryReadsItsNameInPlaceOfTheWord() {
        compose.showComponents {
            ErrorState(
                "Could not load stations",
                onRetry = {},
                retryLabel = "Retry Popular in Portugal",
            )
            CouldNotUpdate(onRetry = {}, retryLabel = "Retry Jazz")
        }

        val retries =
            compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().map { words(it.id) }

        assertEquals(listOf(listOf("Retry Popular in Portugal"), listOf("Retry Jazz")), retries)
    }

    // The list states' messages.

    private var listState: ListState<List<String>> by mutableStateOf(ListState.Loading)
    private var emptyText by mutableStateOf("No stations found")

    /** Changes nothing a service gets, but makes the list states compose again. */
    private var recompositions by mutableIntStateOf(0)

    /** The width the list states are given. */
    private var width by mutableStateOf(360.dp)

    private fun showList() {
        compose.showComponents {
            recompositions.let {}
            ListStateContent(
                listState,
                emptyText = emptyText,
                errorText = "Could not load stations",
                onRetry = {},
                modifier = Modifier.width(width).height(400.dp),
            ) { items ->
                items.forEach { Text(it) }
            }
        }
    }

    @Test
    fun theMessageIsAPoliteLiveRegion() {
        listState = ListState.Empty
        showList()

        val message = compose.onNode(hasText("No stations found")).fetchSemanticsNode().id

        assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, info(message).liveRegion)
    }

    @Test
    fun anEmptyMessageThatTakesThePlaceOfTheLoadingIndicatorIsAnnouncedOnce() {
        screenReaderOn()
        showList()

        val heard = compose.announcedWhile { listState = ListState.Empty }

        assertEquals(listOf(listOf("No stations found")), heard)
    }

    @Test
    fun anErrorThatTakesThePlaceOfTheListOrAnotherMessageIsAnnounced() {
        screenReaderOn()
        listState = ListState.Showing(listOf("Harbour Jazz"))
        showList()

        assertEquals(
            listOf(listOf("Could not load stations")),
            compose.announcedWhile { listState = ListState.Error },
        )
        assertEquals(
            listOf(listOf("No stations found")),
            compose.announcedWhile { listState = ListState.Empty },
        )
    }

    @Test
    fun aMessageWhoseTextChangesIsAnnouncedAgain() {
        screenReaderOn()
        listState = ListState.Empty
        showList()

        val heard = compose.announcedWhile { emptyText = "No countries found" }

        assertEquals(listOf(listOf("No countries found")), heard)
    }

    /**
     * Compose sends a content change from a node when it is first laid out, which is how a new
     * message is announced, and when it is laid out again at another size, as when the window is
     * resized; not when it is composed again or only moved.
     */
    @Test
    fun aMessageIsNotAnnouncedAgainWhenTheScreenComposesAgainOrMovesIt() {
        screenReaderOn()
        showList()
        compose.announcedWhile { listState = ListState.Empty }
        val bounds = compose.onNode(hasText("No stations found")).fetchSemanticsNode().boundsInRoot

        assertEquals(emptyList<List<String>>(), compose.announcedWhile { recompositions++ })
        assertEquals(emptyList<List<String>>(), compose.announcedWhile { width = 300.dp })
        val moved = compose.onNode(hasText("No stations found")).fetchSemanticsNode().boundsInRoot
        assertNotEquals(bounds.left, moved.left)
        assertEquals(bounds.size, moved.size)
    }

    /** The limit of the live region: wrapped onto more lines, the message is read again. */
    @Test
    fun aMessageLaidOutAtAnotherSizeIsReadAgain() {
        screenReaderOn()
        showList()
        compose.announcedWhile { listState = ListState.Empty }

        assertEquals(listOf(listOf("No stations found")), compose.announcedWhile { width = 80.dp })
    }

    @Test
    fun theLoadingIndicatorTheListAndCouldNotUpdateAreNotAnnounced() {
        screenReaderOn()
        listState = ListState.Empty
        showList()

        assertEquals(
            emptyList<List<String>>(),
            compose.announcedWhile { listState = ListState.Loading } +
                compose.announcedWhile { listState = ListState.Showing(listOf("Harbour Jazz")) } +
                compose.announcedWhile {
                    listState = ListState.Showing(listOf("Harbour Jazz"), refreshFailed = true)
                },
        )
    }

    /**
     * A page that opens on its message announces it once, as it is laid out: the page's one piece
     * of news, read after what the screen reader says of the page itself, since it is polite.
     */
    @Test
    fun aPageThatOpensOnItsMessageAnnouncesItOnce() {
        screenReaderOn()

        val heard = compose.announcedWhile {
            listState = ListState.Empty
            showList()
        }

        assertEquals(listOf(listOf("No stations found")), heard)
    }

    /**
     * A message among the items of a list that scrolls, as a Stations home section's is, is not
     * read again as it scrolls back into view.
     */
    @Test
    fun aMessageInAListThatScrollsIsNotReadAgainAsItScrollsBackIntoView() {
        screenReaderOn()
        compose.showComponents {
            LazyColumn(Modifier.height(400.dp)) {
                item { ErrorState("Could not load stations", onRetry = {}) }
                items(50) { Text("Station $it", Modifier.height(48.dp)) }
            }
        }
        val list = compose.onNode(hasScrollToIndexAction())

        assertEquals(
            emptyList<List<String>>(),
            compose.announcedWhile { list.performScrollToIndex(40) },
        )
        compose.onNode(hasText("Could not load stations")).assertDoesNotExist()
        assertEquals(
            emptyList<List<String>>(),
            compose.announcedWhile { list.performScrollToIndex(0) },
        )
        compose.onNode(hasText("Could not load stations")).assertExists()
    }
}

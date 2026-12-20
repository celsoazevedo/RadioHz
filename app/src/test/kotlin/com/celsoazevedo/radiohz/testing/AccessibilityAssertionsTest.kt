package com.celsoazevedo.radiohz.testing

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.google.android.apps.common.testing.accessibility.framework.integrations.espresso.AccessibilityViewCheckException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Proves that assertAccessible() and assertNoTextCutOff() fail on the problems they look for, and
 * pass what accessibility services and the Accessibility Test Framework accept. At xhdpi, the
 * lowest density assertAccessible() runs at.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "xhdpi")
class AccessibilityAssertionsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun failsOnAClickableWithoutALabel() {
        show { Box(Modifier.size(64.dp).clickable {}) }

        val error = assertThrows(AssertionError::class.java) { compose.assertAccessible() }
        assertTrue(error.message, error.message!!.contains("has no label"))
    }

    /**
     * Two small clickables close together: Compose widens each one's touch bounds to 48 dp, and the
     * later one takes the space they share, so accessibility services get less than 48 dp of each.
     */
    @Test
    fun failsOnCrowdedSmallTouchTargets() {
        show {
            Box(Modifier.size(200.dp), contentAlignment = Alignment.Center) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    SmallClickable(TEST_LABEL)
                    SmallClickable(OTHER_LABEL)
                }
            }
        }

        val error = assertThrows(AssertionError::class.java) { compose.assertAccessible() }
        assertTrue(error.message, error.message!!.contains("touch target"))
    }

    /**
     * Material's controls draw smaller than 48 dp but keep 48 dp of layout around them, which their
     * touch bounds fill, so used directly they pass; so does a small clickable with room around it.
     */
    @Test
    fun passesMaterialControlsUsedDirectlyAndASmallClickableWithRoom() {
        show {
            Surface {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IconButton(onClick = {}) {
                        Icon(painterResource(R.drawable.ic_share), contentDescription = TEST_LABEL)
                    }
                    FilterChip(selected = false, onClick = {}, label = { Text(OTHER_LABEL) })
                    TextButton(onClick = {}) { Text(THIRD_LABEL) }
                    Box(Modifier.padding(24.dp)) { SmallClickable(FOURTH_LABEL) }
                }
            }
        }

        compose.assertAccessible()
    }

    /**
     * Targets that the edge of a scrolling row cuts, or that lie beyond it, are measured whole or
     * not at all, as the Accessibility Test Framework measures them: scrolling brings them into
     * view.
     */
    @Test
    fun passesTargetsThatTheEdgeOfAScrollingRowCuts() {
        show {
            Box(Modifier.width(120.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState())) { FourTargets() }
            }
        }

        compose.assertAccessible()
    }

    /**
     * Inside a scrolling row, small targets crowded together, and not cut by its edge, still fail.
     */
    @Test
    fun failsCrowdedSmallTargetsInsideAScrollingRow() {
        show {
            Box(Modifier.size(200.dp), contentAlignment = Alignment.Center) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(24.dp),
                ) {
                    SmallClickable(TEST_LABEL)
                    SmallClickable(OTHER_LABEL)
                }
            }
        }

        val error = assertThrows(AssertionError::class.java) { compose.assertAccessible() }
        assertTrue(error.message, error.message!!.contains("touch target"))
    }

    /** The same targets cut by a container that does not scroll cannot be reached whole. */
    @Test
    fun failsTargetsThatAContainerCutsWithoutScrolling() {
        show {
            Box(Modifier.width(120.dp).clipToBounds()) {
                Row(Modifier.wrapContentWidth(Alignment.Start, unbounded = true)) { FourTargets() }
            }
        }

        val error = assertThrows(AssertionError::class.java) { compose.assertAccessible() }
        assertTrue(error.message, error.message!!.contains("touch target"))
    }

    /**
     * Four targets in a container half their width that clips them and does not scroll: the third
     * and fourth are hidden whole, and nothing brings them into view to be tapped.
     */
    @Test
    fun failsTargetsThatAContainerHidesWithoutScrolling() {
        show {
            Box(Modifier.width(96.dp).clipToBounds()) {
                Row(Modifier.wrapContentWidth(Alignment.Start, unbounded = true)) { FourTargets() }
            }
        }

        val error = assertThrows(AssertionError::class.java) { compose.assertAccessible() }
        assertTrue(error.message, error.message!!.contains("(\"$THIRD_LABEL\") cannot be reached"))
        assertTrue(error.message, error.message!!.contains("(\"$FOURTH_LABEL\") cannot be reached"))
    }

    /**
     * Two small targets crowded together in a scrolling column, scrolled so that its top edge cuts
     * the upper one: once scrolled into view, the lower one's touch bounds would still take all but
     * 24 dp of the upper one's.
     */
    @Test
    fun failsCrowdedSmallTargetsThatTheTopEdgeOfAScrollingColumnCuts() {
        show {
            val scroll = rememberScrollState()
            Box(Modifier.height(120.dp).verticalScroll(scroll)) {
                Column(Modifier.padding(horizontal = 24.dp)) {
                    Spacer(Modifier.height(24.dp))
                    SmallClickable(TEST_LABEL)
                    SmallClickable(OTHER_LABEL)
                    Spacer(Modifier.height(240.dp))
                }
            }
            val pixels = with(LocalDensity.current) { 34.dp.roundToPx() }
            LaunchedEffect(Unit) { scroll.scrollTo(pixels) }
        }

        val error = assertThrows(AssertionError::class.java) { compose.assertAccessible() }
        assertTrue(error.message, error.message!!.contains("(\"$TEST_LABEL\") has a 48 x 24 dp"))
    }

    /**
     * A target 40 dp tall, whole at the bottom of a scrolling column, whose 48 dp touch bounds
     * reach 4 dp past its edge: scrolling brings the rest of them into view.
     */
    @Test
    fun passesATargetWhoseTouchBoundsTheEdgeOfAScrollingColumnCuts() {
        show {
            Column(Modifier.height(120.dp).verticalScroll(rememberScrollState())) {
                Spacer(Modifier.height(80.dp))
                LowTarget(TEST_LABEL)
                Spacer(Modifier.height(240.dp))
            }
        }

        compose.assertAccessible()
    }

    /** The same target at the end of the column: nothing brings the rest into view. */
    @Test
    fun failsATargetWhoseTouchBoundsTheEndOfAScrollingColumnCuts() {
        show {
            val scroll = rememberScrollState()
            Column(Modifier.height(120.dp).verticalScroll(scroll)) {
                Spacer(Modifier.height(240.dp))
                LowTarget(TEST_LABEL)
            }
            LaunchedEffect(Unit) { scroll.scrollTo(scroll.maxValue) }
        }

        val error = assertThrows(AssertionError::class.java) { compose.assertAccessible() }
        assertTrue(error.message, error.message!!.contains("(\"$TEST_LABEL\") has a 96 x 44 dp"))
    }

    /** The same target in a container that clips it and does not scroll. */
    @Test
    fun failsATargetWhoseTouchBoundsAContainerCutsWithoutScrolling() {
        show {
            Column(Modifier.height(120.dp).clipToBounds()) {
                Spacer(Modifier.height(80.dp))
                LowTarget(TEST_LABEL)
            }
        }

        val error = assertThrows(AssertionError::class.java) { compose.assertAccessible() }
        assertTrue(error.message, error.message!!.contains("(\"$TEST_LABEL\") has a 96 x 44 dp"))
    }

    /** The same target at the bottom of the window, with nothing to scroll. */
    @Test
    fun failsATargetWhoseTouchBoundsTheWindowCuts() {
        show {
            Box(Modifier.fillMaxSize()) {
                LowTarget(TEST_LABEL, Modifier.align(Alignment.BottomCenter))
            }
        }

        val error = assertThrows(AssertionError::class.java) { compose.assertAccessible() }
        assertTrue(error.message, error.message!!.contains("(\"$TEST_LABEL\") has a 96 x 44 dp"))
    }

    /**
     * Two small targets crowded together at the bottom of a scrolling column, whose touch bounds
     * its edge cuts: once scrolled into view, each still takes part of the other's width.
     */
    @Test
    fun failsCrowdedSmallTargetsWhoseTouchBoundsTheEdgeOfAScrollingColumnCuts() {
        show {
            Column(Modifier.height(120.dp).verticalScroll(rememberScrollState())) {
                Spacer(Modifier.height(96.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 24.dp),
                ) {
                    SmallClickable(TEST_LABEL)
                    SmallClickable(OTHER_LABEL)
                }
                Spacer(Modifier.height(240.dp))
            }
        }

        val error = assertThrows(AssertionError::class.java) { compose.assertAccessible() }
        assertTrue(error.message, error.message!!.contains("(\"$TEST_LABEL\") has a 28 x 48 dp"))
    }

    /**
     * A target composed and measured but not placed, as a lazy list composes its next item ahead of
     * scrolling: accessibility services do not get it, and it is not a target until placed.
     */
    @Test
    fun passesATargetComposedButNotPlaced() {
        show {
            Layout(content = { SmallClickable(TEST_LABEL) }) { measurables, constraints ->
                measurables.forEach { it.measure(constraints) }
                layout(constraints.minWidth, constraints.minHeight) {}
            }
        }

        compose.assertAccessible()
    }

    /**
     * A link in a text is not a target of its own to accessibility services, which get it as a span
     * of the text and offer it from there, so its node, which has no label, is not checked.
     */
    @Test
    fun passesALinkInAText() {
        show {
            Text(
                buildAnnotatedString {
                    append("Stations stay here. ")
                    withLink(LinkAnnotation.Clickable("add") {}) { append("Add them there") }
                    append(".")
                },
            )
        }

        compose.assertAccessible()
    }

    /** A heading is not a control: a button may read the same. */
    @Test
    fun passesAHeadingAndAControlThatReadTheSame() {
        show {
            Column {
                Text(TEST_LABEL, Modifier.semantics { heading() })
                TextButton(onClick = {}) { Text(TEST_LABEL) }
            }
        }

        compose.assertAccessible()
    }

    /** Two controls that read the same cannot be told apart. */
    @Test
    fun failsTwoControlsThatReadTheSame() {
        show {
            Column {
                TextButton(onClick = {}) { Text(TEST_LABEL) }
                TextButton(onClick = {}) { Text(TEST_LABEL) }
            }
        }

        val error =
            assertThrows(AccessibilityViewCheckException::class.java) {
                compose.assertAccessible()
            }
        assertTrue(error.message, error.message!!.contains("speakable text: \"$TEST_LABEL\""))
    }

    @Test
    fun checksEveryWindow() {
        show { Dialog(onDismissRequest = {}) { Box(Modifier.size(64.dp).clickable {}) } }

        val error = assertThrows(AssertionError::class.java) { compose.assertAccessible() }
        assertTrue(error.message, error.message!!.contains("has no label"))
    }

    /**
     * A menu opened from a button in the middle of a page is judged by its own pixels: its text
     * passes on its own surface, whatever the page shows at the window's corner or under the menu.
     */
    @Test
    fun judgesTheContrastOfAMenuByItsOwnPixels() {
        show {
            Surface(Modifier.fillMaxSize()) {
                FaintSquares()
                Box(contentAlignment = Alignment.Center) {
                    var open by remember { mutableStateOf(false) }
                    Box {
                        TextButton(onClick = { open = true }) { Text(TEST_LABEL) }
                        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                            DropdownMenuItem(text = { Text(OTHER_LABEL) }, onClick = {})
                            DropdownMenuItem(text = { Text(THIRD_LABEL) }, onClick = {})
                        }
                    }
                }
            }
        }
        compose.onNodeWithText(TEST_LABEL).performClick()
        compose.onNodeWithText(OTHER_LABEL).assertIsDisplayed()

        compose.assertAccessible()
    }

    /** The same for a dialog: its text is judged on its own surface. */
    @Test
    fun judgesTheContrastOfADialogByItsOwnPixels() {
        show {
            Surface(Modifier.fillMaxSize()) {
                FaintSquares()
                AlertDialog(
                    onDismissRequest = {},
                    confirmButton = { TextButton(onClick = {}) { Text(TEST_LABEL) } },
                    text = { Text(LONG_TEXT) },
                )
            }
        }

        compose.assertAccessible()
    }

    /** The same for a bottom sheet. */
    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun judgesTheContrastOfABottomSheetByItsOwnPixels() {
        show {
            Surface(Modifier.fillMaxSize()) {
                FaintSquares()
                ModalBottomSheet(onDismissRequest = {}) {
                    Text(LONG_TEXT, Modifier.padding(24.dp))
                    TextButton(onClick = {}, Modifier.padding(24.dp)) { Text(TEST_LABEL) }
                }
            }
        }

        compose.assertAccessible()
    }

    /** Text that is too faint is still found in a menu. */
    @Test
    fun failsFaintTextInAMenu() {
        show {
            Box {
                DropdownMenu(expanded = true, onDismissRequest = {}) {
                    DropdownMenuItem(
                        text = { Text(OTHER_LABEL, color = FAINT) },
                        onClick = {},
                    )
                }
            }
        }

        val error =
            assertThrows(AccessibilityViewCheckException::class.java) {
                compose.assertAccessible()
            }
        assertTrue(error.message, error.message!!.contains("contrast"))
    }

    /**
     * At mdpi the framework's contrast check reads the smallest text paler than it is: this text,
     * which passes at xhdpi with 4.6 to 1, would fail. The assertion refuses to run there.
     */
    @Test
    @Config(qualifiers = "mdpi")
    fun refusesToRunAtMdpi() {
        show { SmallestTexts(PASSING_GREY) }

        val error = assertThrows(IllegalStateException::class.java) { compose.assertAccessible() }
        assertTrue(error.message, error.message!!.contains("needs xhdpi or above"))
    }

    /** At hdpi it reads some labels paler than they are (AppearanceScreenTest), so it refuses. */
    @Test
    @Config(qualifiers = "hdpi")
    fun refusesToRunAtHdpi() {
        show { SmallestTexts(PASSING_GREY) }

        val error = assertThrows(IllegalStateException::class.java) { compose.assertAccessible() }
        assertTrue(error.message, error.message!!.contains("needs xhdpi or above"))
    }

    /** At xhdpi the smallest text is judged by its own colour: 4.6 to 1 passes. */
    @Test
    fun passesTheSmallestTextWithEnoughContrast() {
        show { SmallestTexts(PASSING_GREY) }

        compose.assertAccessible()
    }

    /** At xhdpi the smallest text is judged by its own colour: 4.3 to 1 fails, at 4.29. */
    @Test
    fun failsTheSmallestTextWithTooLittleContrast() {
        show { SmallestTexts(FAILING_GREY) }

        val error =
            assertThrows(AccessibilityViewCheckException::class.java) {
                compose.assertAccessible()
            }
        assertTrue(error.message, error.message!!.contains("contrast ratio is 4.29"))
    }

    /**
     * A short right-to-left line narrower than its column, such as About's "Licences for what we
     * use" in the pseudo-locale ar-XB: Compose gives its characters boxes beyond the text as drawn,
     * clipped to a column a pixel wide at its edge, and the framework, which judges a text by the
     * pixels inside its characters' boxes, read the edge of a letter there as a pale foreground.
     */
    @Test
    @Config(qualifiers = "w411dp-xhdpi")
    fun passesAShortRightToLeftLineWhoseCharacterBoxesMissTheText() {
        show { ShortRightToLeftLine(PASSING_GREY) }

        compose.assertAccessible()
    }

    /**
     * The same line drawn faint, as wide as its column, so that its characters' boxes cover it,
     * fails: a right-to-left text is still judged by its own pixels.
     */
    @Test
    @Config(qualifiers = "w411dp-xhdpi")
    fun failsAFaintRightToLeftLine() {
        show { ShortRightToLeftLine(FAINT, Modifier.fillMaxWidth()) }

        val error =
            assertThrows(AccessibilityViewCheckException::class.java) {
                compose.assertAccessible()
            }
        assertTrue(error.message, error.message!!.contains("contrast ratio"))
    }

    /**
     * A text field right to left, with left-to-right text, on an item with rounded corners, as Edit
     * station's: Compose gives its characters' boxes at the field's top left corner, where the
     * framework reads the page through the item's corner as the text's colour, 1.11 to 1.
     */
    @Test
    @Config(qualifiers = "w411dp-xhdpi")
    fun passesARightToLeftFieldWhoseCharacterBoxesAreAtItsCorner() {
        show { FieldOnAnItem() }

        compose.assertAccessible()
    }

    /**
     * The same field with a faint icon at its start, where the boxes are, fails: only the page's
     * colour at the corner is left out, and anything else drawn there is judged.
     */
    @Test
    @Config(qualifiers = "w411dp-xhdpi")
    fun failsAFaintIconAtARightToLeftFieldsCorner() {
        show { FieldOnAnItem(trailingIcon = FAINT) }

        val error =
            assertThrows(AccessibilityViewCheckException::class.java) {
                compose.assertAccessible()
            }
        assertTrue(error.message, error.message!!.contains("contrast ratio"))
    }

    @Test
    @Config(fontScale = 2f)
    fun failsOnTextClippedAtMaxLinesWithoutAnEllipsis() {
        show { Box(Modifier.width(160.dp)) { Text(LONG_TEXT, maxLines = 1) } }

        val error = assertThrows(AssertionError::class.java) { compose.assertNoTextCutOff() }
        assertTrue(error.message, error.message!!.contains("clipped without an ellipsis"))
    }

    @Test
    fun failsOnTextClippedInWidthWithoutAnEllipsis() {
        show { Box(Modifier.width(40.dp)) { Text(LONG_TEXT, softWrap = false) } }

        val error = assertThrows(AssertionError::class.java) { compose.assertNoTextCutOff() }
        assertTrue(error.message, error.message!!.contains("clipped without an ellipsis"))
    }

    @Test
    @Config(fontScale = 2f)
    fun passesTextEndingInAnEllipsisWithItsFullTextForScreenReaders() {
        show {
            Box(Modifier.width(160.dp)) {
                Text(LONG_TEXT, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }

        compose.assertNoTextCutOff()
    }

    @Test
    @Config(fontScale = 2f)
    fun failsOnAnEllipsisWhenScreenReadersDoNotGetTheFullText() {
        show {
            Box(Modifier.width(160.dp)) {
                Text(
                    LONG_TEXT,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { text = AnnotatedString(TEST_LABEL) },
                )
            }
        }

        val error = assertThrows(AssertionError::class.java) { compose.assertNoTextCutOff() }
        assertTrue(error.message, error.message!!.contains("do not get its full text"))
    }

    @Test
    @Config(fontScale = 2f)
    fun failsOnTextTallerThanItsBounds() {
        show { Box(Modifier.width(320.dp).height(16.dp)) { Text(TEST_LABEL) } }

        val error = assertThrows(AssertionError::class.java) { compose.assertNoTextCutOff() }
        val height = with(compose.density) { 16.dp.roundToPx() }
        assertTrue(error.message, error.message!!.contains("px of height and has $height"))
    }

    @Test
    fun assertAccessibleFindsTextCutOff() {
        show { Box(Modifier.width(320.dp).height(4.dp)) { Text(TEST_LABEL) } }

        val error = assertThrows(AssertionError::class.java) { compose.assertAccessible() }
        assertTrue(error.message, error.message!!.contains("is cut off"))
    }

    @Test
    fun assertNoTextCutOffChecksEveryWindow() {
        show { Dialog(onDismissRequest = {}) { Box(Modifier.height(4.dp)) { Text(TEST_LABEL) } } }

        val error = assertThrows(AssertionError::class.java) { compose.assertNoTextCutOff() }
        assertTrue(error.message, error.message!!.contains("is cut off"))
    }

    /** Without a theme's font size, Compose's semantics layout ignores the font scale. */
    @Test
    fun refusesTextWithoutAFontSize() {
        compose.setContent { Text(TEST_LABEL) }

        val error = assertThrows(AssertionError::class.java) { compose.assertNoTextCutOff() }
        assertTrue(error.message, error.message!!.contains("show it inside the app's theme"))
    }

    @Test
    @Config(fontScale = 2f)
    fun passesWhenLongTextWrapsAt200Percent() {
        var fontScale = 0f
        show {
            fontScale = LocalDensity.current.fontScale
            Box(Modifier.width(160.dp)) { Text(LONG_TEXT) }
        }

        compose.assertNoTextCutOff()
        assertEquals(2f, fontScale)
    }

    /** A 24 dp clickable labelled [label]. */
    @Composable
    private fun SmallClickable(label: String) {
        Box(Modifier.size(24.dp).semantics { contentDescription = label }.clickable {})
    }

    /**
     * A clickable 96 dp wide and 40 dp tall labelled [label]: its touch bounds reach 4 dp above and
     * below.
     */
    @Composable
    private fun LowTarget(label: String, modifier: Modifier = Modifier) {
        Box(modifier.size(96.dp, 40.dp).semantics { contentDescription = label }.clickable {})
    }

    /** Four 48 dp clickables side by side, 192 dp in all. */
    @Composable
    private fun FourTargets() {
        listOf(TEST_LABEL, OTHER_LABEL, THIRD_LABEL, FOURTH_LABEL).forEach {
            Box(Modifier.size(48.dp).semantics { contentDescription = it }.clickable {})
        }
    }

    /**
     * A checkerboard of faint squares over the top left of the page, where nothing is to be read:
     * text judged against it would fail.
     */
    @Composable
    private fun FaintSquares() {
        Column {
            repeat(10) { row ->
                Row {
                    repeat(10) { column ->
                        val colour = if ((row + column) % 2 == 0) FAINT else Color.Transparent
                        Box(Modifier.size(16.dp).background(colour))
                    }
                }
            }
        }
    }

    /** The theme's smallest text, bodySmall and labelSmall, in [colour] on white. */
    @Composable
    private fun SmallestTexts(colour: Color) {
        Surface(color = Color.White) {
            Column(Modifier.padding(8.dp)) {
                Text(TIMES, color = colour, style = MaterialTheme.typography.bodySmall)
                Text(TIMES, color = colour, style = MaterialTheme.typography.labelSmall)
            }
        }
    }

    /**
     * A short line in a right-to-left layout, in [colour] on white, as the pseudo-locale ar-XB
     * writes it: each word between a right-to-left override and its pop. Its column, 323 dp, is
     * just under twice the line's width, so that Compose's boxes for it collapse to a pixel at its
     * edge, unless [modifier] makes the text as wide as the column.
     */
    @Composable
    private fun ShortRightToLeftLine(colour: Color, modifier: Modifier = Modifier) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Surface(color = Color.White) {
                Column(Modifier.width(323.dp)) {
                    Text(
                        SHORT_RIGHT_TO_LEFT,
                        modifier,
                        color = colour,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }

    /**
     * A text field in a right-to-left layout holding a web address, left to right, on an item with
     * rounded corners on a page of another colour, the scheme's surfaceContainer on its background,
     * as Edit station's fields are; with a [trailingIcon] colour, an icon at the field's start.
     */
    @Composable
    private fun FieldOnAnItem(trailingIcon: Color? = null) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Surface(color = PAGE) {
                Box(
                    Modifier.padding(12.dp).clip(RoundedCornerShape(16.dp)).background(ITEM),
                ) {
                    TextField(
                        value = ADDRESS,
                        onValueChange = {},
                        label = { Text(LABEL) },
                        leadingIcon = {
                            Icon(painterResource(R.drawable.ic_share), contentDescription = null)
                        },
                        trailingIcon =
                            trailingIcon?.let {
                                {
                                    Icon(
                                        painterResource(R.drawable.ic_share),
                                        contentDescription = null,
                                        tint = it,
                                    )
                                }
                            },
                        // Its direction from its first letter, as the app's type takes it.
                        textStyle =
                            MaterialTheme.typography.bodyLarge.copy(
                                textDirection = TextDirection.Content,
                            ),
                        singleLine = true,
                        colors =
                            TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                            ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }

    /** Shows [content] in a theme, as every screen is, so that text has a font size. */
    private fun show(content: @Composable () -> Unit) {
        compose.setContent { MaterialTheme(content = content) }
    }

    private companion object {
        // Test-only text; the hard-coded text rule covers main code only.
        const val TEST_LABEL = "Play"
        const val OTHER_LABEL = "Jazz"
        const val THIRD_LABEL = "Retry"
        const val FOURTH_LABEL = "Share"
        const val LONG_TEXT = "Radio Paradise Main Mix, eclectic online radio from California"
        const val TIMES = "Today, 13:30 - 14:30"
        const val SHORT_RIGHT_TO_LEFT =
            "\u200F\u202ELicences\u202C\u200F \u200F\u202Efor\u202C\u200F " +
                "\u200F\u202Ewhat\u202C\u200F \u200F\u202Ewe\u202C\u200F " +
                "\u200F\u202Euse\u202C\u200F"

        const val ADDRESS = "https://jazz.example/live"
        const val LABEL = "Stream address"

        /** The light Blue scheme's background, the page. */
        val PAGE = Color(0xFFF8F9FF)

        /** The light Blue scheme's surfaceContainer, an item of a group. */
        val ITEM = Color(0xFFE9EEFA)

        /** A grey with too little contrast for text on Material's light surface: about 2.5 to 1. */
        val FAINT = Color(0xFF9E9E9E)

        /** A grey with just enough contrast for text on white: 4.6 to 1. */
        val PASSING_GREY = Color(0xFF757575)

        /** A grey with just too little contrast for text on white: 4.3 to 1. */
        val FAILING_GREY = Color(0xFF7A7A7A)
    }
}

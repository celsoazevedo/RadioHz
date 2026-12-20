package com.celsoazevedo.radiohz.testing

import android.graphics.Rect
import android.os.Build
import android.view.View
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect as ComposeRect
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.text.MultiParagraph
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.toSize
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.matcher.RootMatchers.withDecorView
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityCheckOptions
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityChecker
import com.github.takahirom.roborazzi.checkRoboAccessibility
import com.github.takahirom.roborazzi.fetchImage
import com.github.takahirom.roborazzi.provideRoborazziContext
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityViewCheckResult
import com.google.android.apps.common.testing.accessibility.framework.ViewHierarchyElementUtils
import com.google.android.apps.common.testing.accessibility.framework.checks.DuplicateSpeakableTextCheck
import com.google.android.apps.common.testing.accessibility.framework.checks.TextContrastCheck
import com.google.android.apps.common.testing.accessibility.framework.checks.TouchTargetSizeCheck
import com.google.android.apps.common.testing.accessibility.framework.uielement.ViewHierarchyElement
import kotlin.math.ceil
import kotlin.math.roundToInt
import org.hamcrest.CoreMatchers.anyOf
import org.hamcrest.CoreMatchers.sameInstance
import org.hamcrest.Description
import org.hamcrest.TypeSafeMatcher
import org.robolectric.annotation.GraphicsMode
import org.robolectric.config.ConfigurationRegistry

/** The smallest touch target allowed, in both directions. */
val MIN_TOUCH_TARGET = 48.dp

/** The lowest density at which [assertAccessible] runs: xhdpi, 2 pixels to the dp. */
private const val MIN_DENSITY = 2f

/**
 * Checks the accessibility of what [this] rule shows, on the JVM, in every window it shows (a
 * dialog or a menu is a window of its own):
 * 1. every placed node that reacts to a click or long click has a label (text or content
 *    description);
 * 2. every such node gives accessibility services bounds at least [MIN_TOUCH_TARGET] wide and tall;
 * 3. no text is cut off ([assertNoTextCutOff]);
 * 4. the Accessibility Test Framework's checks, through Roborazzi, find no errors or warnings, with
 *    duplicate speakable text counted only between controls ([SameTextAsNoOtherControl]).
 *
 * Compose's own enable-checks function does nothing under Robolectric, so JVM tests use this. Run
 * it at the default font scale and at 200% (`@Config(fontScale = 2f)`), at xhdpi or above.
 */
@OptIn(ExperimentalRoborazziApi::class)
fun ComposeTestRule.assertAccessible() {
    // The framework's contrast check estimates the colour of text from the pixels drawn. At mdpi,
    // the strokes of the theme's smallest text (bodySmall, 12 sp at weight 400) are about a pixel
    // wide and blurred at their edges, so it reads a paler colour than the text has and reports too
    // low a contrast; at hdpi it still does for the mode buttons' labels in AppearanceScreenTest.
    // From xhdpi up it reads each text's own colour (AccessibilityAssertionsTest).
    check(density.density >= MIN_DENSITY) {
        "assertAccessible() needs xhdpi or above, and this test runs at ${density.density}x: " +
            "below it, the framework's contrast check reads small text paler than it is. Add " +
            "xhdpi or above to the test's qualifiers, such as \"en-rGB-w411dp-h891dp-xhdpi\"."
    }
    waitForIdle()
    // The app's snackbars, which Material makes dismissable by screen readers.
    val snackbarNodes =
        roots().flatMap(::descendants).filter { it.config.contains(SemanticsActions.Dismiss) }
    val snackbars = snackbarNodes.map { it.boundsInRoot }
    val underASnackbar =
        TouchTargetUnderASnackbar(
            snackbarNodes.map {
                it.boundsInRoot.translate(it.positionOnScreen - it.positionInRoot)
            },
        )
    val problems =
        roots().flatMap { root -> clickableNodes(root).flatMap { problemsOf(it, snackbars) } } +
            roots(useUnmergedTree = true).flatMap { cutOffTexts(it) }
    if (problems.isNotEmpty()) {
        throw AssertionError("Accessibility problems:\n" + problems.joinToString("\n") { "  $it" })
    }

    // Roborazzi skips its checks, with only a log line, below API 34 or without native graphics.
    check(Build.VERSION.SDK_INT >= 34) {
        "Roborazzi's accessibility checks need API 34 or later; this test runs on ${Build.VERSION.SDK_INT}."
    }
    check(ConfigurationRegistry.get(GraphicsMode.Mode::class.java) == GraphicsMode.Mode.NATIVE) {
        "Roborazzi's accessibility checks need Robolectric's native graphics mode."
    }
    // Each window's Compose view is checked as a view, whose capture is of its own window. Checked
    // as a semantics node, a popup's root is captured from the activity's window instead, so the
    // framework would judge a menu's colours by the page at the window's corner, where its bounds
    // start under Robolectric (SemanticsNode.fetchImage and View.fetchImage, roborazzi 1.81.0).
    val windows = roots()
    windows.forEachIndexed { index, root ->
        val view = (root.root as ViewRootForTest).view
        // A window under another, as the page under a dialog, is judged whole in its own state.
        val under = index < windows.lastIndex
        val fieldCorners = TextFieldBoxesAtItsCorner(view)
        onView(sameInstance(view))
            .inRoot(withDecorView(sameInstance(view.rootView)))
            .checkRoboAccessibility(
                RoborazziATFAccessibilityCheckOptions(
                    checker =
                        RoborazziATFAccessibilityChecker(
                            suppressions =
                                if (under) {
                                    anyOf(
                                        SameTextAsNoOtherControl,
                                        TextAtAScrollingEdge,
                                        TextBoxesMissingTheText,
                                        fieldCorners,
                                        TextUnderAWindow,
                                        underASnackbar,
                                    )
                                } else {
                                    anyOf(
                                        SameTextAsNoOtherControl,
                                        TextAtAScrollingEdge,
                                        TextBoxesMissingTheText,
                                        fieldCorners,
                                        underASnackbar,
                                    )
                                },
                        ),
                    failureLevel = RoborazziATFAccessibilityChecker.CheckLevel.Warning,
                ),
            )
    }
}

/**
 * The framework's estimates of text contrast for a text that the edge of a scrolling list or page
 * cuts, which the framework itself marks (`KEY_IS_AGAINST_SCROLLABLE_EDGE`, Accessibility Test
 * Framework 4.1.1): it estimates the text's colours from the pixels that show, and a sliver of a
 * line a few pixels tall shows only the blurred edges of its letters, as the next row of Settings
 * at the bottom of a phone held sideways. The same text is judged whole where it shows whole, in
 * the screen's other tests and sizes; its colours are pairings, which ThemeContrastTest checks.
 */
private object TextAtAScrollingEdge : TypeSafeMatcher<AccessibilityViewCheckResult>() {
    override fun describeTo(description: Description) {
        description.appendText("text contrast estimated from a text a scrolling edge cuts")
    }

    override fun matchesSafely(result: AccessibilityViewCheckResult): Boolean =
        result.sourceCheckClass == TextContrastCheck::class.java &&
            result.metadata?.getBoolean(TextContrastCheck.KEY_IS_AGAINST_SCROLLABLE_EDGE, false) ==
                true
}

/**
 * The framework's estimates of text contrast for a text whose characters' boxes miss the text as
 * drawn: no box is wider than a pixel. The framework judges a text by the pixels inside the union
 * of its characters' boxes, when there are any (TextContrastCheck.attemptHeavyweightEval,
 * Accessibility Test Framework 4.1.1). For a short right-to-left line in a wider column, Compose's
 * getBoundingBox places the boxes beyond the text as drawn, by the room left in the column; clipped
 * to the text's bounds, those of a line about half the column's width collapse to a column a pixel
 * wide at its edge, as About's "Licences for what we use" in the pseudo-locale ar-XB, where the
 * framework reads the blurred edge of a letter as a pale foreground. A box of a pixel or less holds
 * no letter, so the estimate is of no text. Any box wider, even boxes that cover only part of the
 * line, is judged as the framework gives it.
 */
private object TextBoxesMissingTheText : TypeSafeMatcher<AccessibilityViewCheckResult>() {
    override fun describeTo(description: Description) {
        description.appendText("text contrast estimated from character boxes that miss the text")
    }

    override fun matchesSafely(result: AccessibilityViewCheckResult): Boolean {
        if (result.sourceCheckClass != TextContrastCheck::class.java) return false
        val boxes = result.element?.textCharacterLocations.orEmpty()
        return boxes.isNotEmpty() && boxes.all { it.width <= 1 }
    }
}

/**
 * The framework's estimates of text contrast for a text field, in [view]'s window, that take for
 * the text's colour the page showing through the field's rounded corner, where its characters'
 * boxes are but its text is not. Compose moves the boxes of a text field's layout by the position
 * of the node that holds the field's semantics (getBoundingBoxes in
 * AndroidComposeViewAccessibilityDelegateCompat, Compose UI 1.13). For Material's text fields that
 * node is the whole field, its label and icons with it, while the text is laid out and drawn in the
 * field's inner part, after its padding and leading icon and under its label (CoreTextField in
 * foundation 1.13: the semantics are on the decoration box). So a text laid out from its left, as
 * the app's type lays out any left-to-right text, gets boxes from the field's own top left corner,
 * not where it is drawn. The framework judges a text by the pixels inside its characters' boxes
 * (TextContrastCheck, Accessibility Test Framework 4.1.1), so it judges what lies at that corner.
 * Left to right, that is the leading icon and the label, which pass. Right to left, with
 * left-to-right text such as a web address, the leading icon is at the other end, and the corner
 * holds only the item's colour, which the framework takes as the background, and the page through
 * the item's rounded corner, which it takes as the text's: 1.11 to 1 on Edit station's fields. Only
 * that estimate is left out: on an editable element whose boxes start at its own top left corner, a
 * foreground that is the colour of that corner's pixel in the window's capture. Any other colour
 * the framework reads there, such as an icon's, is judged as it gives it.
 */
@OptIn(ExperimentalRoborazziApi::class)
private class TextFieldBoxesAtItsCorner(private val view: View) :
    TypeSafeMatcher<AccessibilityViewCheckResult>() {
    /** The window as the framework sees it, captured only when a result needs it. */
    private val capture by lazy { view.fetchImage(provideRoborazziContext().options.recordOptions) }

    override fun describeTo(description: Description) {
        description.appendText("text contrast estimated from a text field's corner, not its text")
    }

    override fun matchesSafely(result: AccessibilityViewCheckResult): Boolean {
        val element = result.element
        if (result.sourceCheckClass != TextContrastCheck::class.java || element == null) {
            return false
        }
        val boxes = element.textCharacterLocations
        val bounds = element.boundsInScreen
        if (
            element.isEditable != true ||
                boxes.isEmpty() ||
                boxes.minOf { it.left } != bounds.left ||
                boxes.minOf { it.top } != bounds.top
        ) {
            return false
        }
        val metadata = result.metadata ?: return false
        if (!metadata.containsKey(TextContrastCheck.KEY_FOREGROUND_COLOR)) return false
        val image = capture ?: return false
        if (bounds.left !in 0 until image.width || bounds.top !in 0 until image.height) return false
        return metadata.getInt(TextContrastCheck.KEY_FOREGROUND_COLOR) ==
            image.getPixel(bounds.left, bounds.top)
    }
}

/**
 * The framework's touch target warnings for a target outside the [snackbars], given on screen, that
 * one of them covers in part: the bounds the framework gets stop at the snackbar's edge, so a
 * target that meets one is taken as covered, as [assertAccessible]'s own measure takes it. The
 * snackbar's own buttons, which lie inside it, are measured.
 */
private class TouchTargetUnderASnackbar(private val snackbars: List<ComposeRect>) :
    TypeSafeMatcher<AccessibilityViewCheckResult>() {
    override fun describeTo(description: Description) {
        description.appendText("a touch target that a snackbar covers in part")
    }

    override fun matchesSafely(result: AccessibilityViewCheckResult): Boolean {
        val element = result.element ?: return false
        if (result.sourceCheckClass != TouchTargetSizeCheck::class.java) return false
        val bounds = element.boundsInScreen
        val target =
            ComposeRect(
                bounds.left.toFloat(),
                bounds.top.toFloat(),
                bounds.right.toFloat(),
                bounds.bottom.toFloat(),
            )
        return snackbars.any { snackbar ->
            // Met at its edge or overlapped, and not inside it.
            snackbar.inflate(1f).overlaps(target) && snackbar.intersect(target) != target
        }
    }
}

/**
 * The framework's estimates of text contrast for a text it marks as perhaps covered
 * (`KEY_IS_POTENTIALLY_OBSCURED`), in a window under another, as the page under a dialog: the
 * window in front covers it, and the page is judged in the state where it shows alone.
 */
private object TextUnderAWindow : TypeSafeMatcher<AccessibilityViewCheckResult>() {
    override fun describeTo(description: Description) {
        description.appendText("text contrast estimated from a text under another window")
    }

    override fun matchesSafely(result: AccessibilityViewCheckResult): Boolean =
        result.sourceCheckClass == TextContrastCheck::class.java &&
            result.metadata?.getBoolean(TextContrastCheck.KEY_IS_POTENTIALLY_OBSCURED, false) ==
                true
}

/**
 * The framework's warnings of duplicate speakable text where fewer than two of the elements that
 * read the same are controls, such as a tab that reads the same as a heading. The framework warns
 * on the first clickable element whose speakable text any other element reads too, control or not
 * (DuplicateSpeakableTextCheck, Accessibility Test Framework 4.1.1). A user picks a control by what
 * it reads, so only controls that read the same are mistaken for each other. Controls are elements
 * that can be clicked, long clicked, checked or edited. The text is compared as the check does: the
 * speakable text of each element a screen reader stops at, trimmed.
 */
private object SameTextAsNoOtherControl : TypeSafeMatcher<AccessibilityViewCheckResult>() {
    override fun describeTo(description: Description) {
        description.appendText("duplicate speakable text that fewer than two controls read")
    }

    override fun matchesSafely(result: AccessibilityViewCheckResult): Boolean {
        val element = result.element
        if (
            result.sourceCheckClass != DuplicateSpeakableTextCheck::class.java ||
                result.resultId !=
                    DuplicateSpeakableTextCheck.RESULT_ID_CLICKABLE_SAME_SPEAKABLE_TEXT ||
                element == null
        ) {
            return false
        }
        val window = element.window
        val locale = window.accessibilityHierarchy.deviceState.locale
        fun speakable(it: ViewHierarchyElement) =
            ViewHierarchyElementUtils.getSpeakableTextForElement(it, locale).toString().trim()
        val text = speakable(element)
        val controls =
            window.allViews.count {
                ViewHierarchyElementUtils.shouldFocusView(it) &&
                    (it.isClickable ||
                        it.isLongClickable ||
                        it.isCheckable == true ||
                        it.isEditable == true) &&
                    speakable(it) == text
            }
        return controls < 2
    }
}

/**
 * Checks that no text [this] rule shows, in any window, is cut off (docs/design-system.md, text
 * length). Laid out again at the width it was given, a text may stop at its line limit only with an
 * ellipsis and with its full text in its semantics, for screen readers; it must not be clipped at
 * the limit without an ellipsis, and it must fit the height and width it was given. Text that a
 * parent clips without constraining it (for example, scrolled out of view) is not seen.
 */
fun ComposeTestRule.assertNoTextCutOff() {
    waitForIdle()
    val problems = roots(useUnmergedTree = true).flatMap { cutOffTexts(it) }
    if (problems.isNotEmpty()) {
        throw AssertionError("Text cut off:\n" + problems.joinToString("\n") { "  $it" })
    }
}

/** The root of each window: the content, and any dialog or popup open over it. */
internal fun ComposeTestRule.roots(useUnmergedTree: Boolean = false): List<SemanticsNode> =
    onAllNodes(isRoot(), useUnmergedTree).fetchSemanticsNodes()

/** Texts under [root] that are cut off. Give it the unmerged tree, whose texts keep layouts. */
private fun cutOffTexts(root: SemanticsNode): List<String> =
    descendants(root).flatMap { node ->
        val texts = node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        textLayouts(node).mapNotNull { layout ->
            cutOff(layout, texts)?.let {
                "node ${node.id} (\"${layout.layoutInput.text}\") is cut off: $it"
            }
        }
    }

/** The text layouts of [node]: none if it has no text laid out. Use the unmerged tree. */
internal fun textLayouts(node: SemanticsNode): List<TextLayoutResult> {
    val layouts = mutableListOf<TextLayoutResult>()
    val getLayouts = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action
    // The action returns false when the node has no text laid out.
    return if (getLayouts?.invoke(layouts) == true) layouts else emptyList()
}

/**
 * [layout]'s text laid out again at the width it was given, its line limit and its overflow.
 *
 * The layout semantics give cannot be used as it is: for plain strings, Compose rebuilds it at the
 * maximum width allowed rather than the width used
 * (ParagraphLayoutCache.slowCreateTextLayoutResultOrNull in foundation 1.13), so short text would
 * look wider than its bounds, and its overflow flags with it. Laid out again, it matches the real
 * layout only when the style sets a font size (with none, it ignores the font scale), which the
 * theme always does.
 */
internal fun laidOutAgain(layout: TextLayoutResult): MultiParagraph {
    val input = layout.layoutInput
    check(input.style.fontSize.isSpecified) {
        "\"${input.text}\" has no font size, so it cannot be checked; show it inside the app's theme"
    }
    val intrinsics = layout.multiParagraph.intrinsics
    // Text that does not wrap is laid out on one line, however wide.
    val width =
        if (input.softWrap) layout.size.width
        else maxOf(layout.size.width, ceil(intrinsics.maxIntrinsicWidth).toInt())
    return MultiParagraph(intrinsics, Constraints(maxWidth = width), input.maxLines, input.overflow)
}

/**
 * How [layout]'s text is cut off, or null if it is not. [texts] are the texts its node gives screen
 * readers. Text without a font size is reported, since it cannot be laid out again as it is shown.
 */
private fun cutOff(layout: TextLayoutResult, texts: List<String>): String? {
    val input = layout.layoutInput
    if (!input.style.fontSize.isSpecified) {
        return "it has no font size, so it cannot be checked; show it inside the app's theme"
    }
    val size = layout.size
    val needed = laidOutAgain(layout)
    val neededHeight = ceil(needed.height).toInt()
    val neededWidth = ceil(layout.multiParagraph.intrinsics.maxIntrinsicWidth).toInt()
    val ellipsis = input.overflow in ELLIPSES
    val shortened = needed.didExceedMaxLines || (!input.softWrap && neededWidth > size.width)
    return when {
        neededHeight > size.height -> "it needs $neededHeight px of height and has ${size.height}"
        shortened && !ellipsis -> "it is clipped without an ellipsis"
        shortened && input.text.text !in texts ->
            "it ends in an ellipsis, but screen readers do not get its full text"
        else -> null
    }
}

/** The overflows that show an ellipsis where text is shortened. */
private val ELLIPSES =
    setOf(TextOverflow.Ellipsis, TextOverflow.StartEllipsis, TextOverflow.MiddleEllipsis)

/**
 * The nodes under [root] that react to a click or long click and are placed. A node composed but
 * not placed, such as the next item a lazy list composes ahead of scrolling, or under a parent not
 * placed, is not given to accessibility services until it is placed
 * (getAllUncoveredSemanticsNodesToIntObjectMap in SemanticsOwner.kt, Compose UI 1.13). Nor is a
 * link in a text, which services get as a span of the text, and offer from it
 * (isAccessibilityIgnoredLink in SemanticsNode.android.kt, Compose UI 1.13).
 */
private fun clickableNodes(root: SemanticsNode): List<SemanticsNode> =
    descendants(root).filter { node ->
        (node.config.getOrNull(SemanticsActions.OnClick) != null ||
            node.config.getOrNull(SemanticsActions.OnLongClick) != null) &&
            !node.config.contains(SemanticsProperties.LinkTestMarker) &&
            generateSequence(node) { it.parent }.all { it.layoutInfo.isPlaced }
    }

/** [root] and every node under it. */
internal fun descendants(root: SemanticsNode): List<SemanticsNode> {
    val all = mutableListOf<SemanticsNode>()
    fun walk(node: SemanticsNode) {
        all += node
        node.children.forEach(::walk)
    }
    walk(root)
    return all
}

private fun problemsOf(node: SemanticsNode, snackbars: List<ComposeRect>): List<String> {
    val problems = mutableListOf<String>()
    val text = node.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString("")
    val description =
        node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().joinToString("")
    val name = "node ${node.id} (\"$text$description\")"
    if (text.isBlank() && description.isBlank()) {
        problems += "$name at ${node.boundsInRoot} is clickable but has no label"
    }
    val view = (node.root as ViewRootForTest).view
    val density = view.resources.displayMetrics.density
    // The bounds an accessibility service receives, which the Accessibility Test Framework's touch
    // target check measures: Compose reports a clickable's touch bounds, which reach 48 dp around a
    // smaller layout, less any part a later sibling's touch bounds take or the window clips
    // (getAllUncoveredSemanticsNodesToIntObjectMap in SemanticsOwner.kt, Compose UI 1.13). A node
    // they cover entirely gets no node info. Rounded to whole dp, as the framework's check rounds.
    val info = view.accessibilityNodeProvider?.createAccessibilityNodeInfo(node.id)
    if (info == null) {
        problems += "$name is clickable but hidden from accessibility services"
        return problems
    }
    val bounds = Rect().also(info::getBoundsInScreen)
    val layout = ComposeRect(node.positionInRoot, node.size.toSize())
    // A node that is clipped or covered whole gets node info that is empty and not visible. As the
    // framework's touch target check does, a target that a scrolling list or row hides, such as its
    // next item laid out ahead of scrolling, is not checked: scrolling brings it into view
    // (TouchTargetSizeCheck, Accessibility Test Framework 4.1.1: not visible). Hidden any other
    // way, nothing can bring it into view.
    if (!info.isVisibleToUser || bounds.isEmpty) {
        if (!node.sidesScrollingBrings(layout).any) {
            problems += "$name cannot be reached: it is clipped or covered whole, not scrolled away"
        }
        return problems
    }
    // The touch bounds reach at least 48 dp around the layout, as Compose gives them. A side of
    // them that the edge of a scrolling list or row cuts is measured where scrolling brings it,
    // whole, whether that edge cuts the layout too or only the touch bounds around it. The other
    // sides are as accessibility services get them, less any part a later sibling's touch bounds
    // take, or a clip or the window's edge.
    val minimum = MIN_TOUCH_TARGET.value * density
    val widen = Offset(maxOf(minimum - layout.width, 0f), maxOf(minimum - layout.height, 0f)) / 2f
    val touch = ComposeRect(layout.topLeft - widen, layout.bottomRight + widen)
    // A target whose touch bounds a snackbar covers in part is taken as covered: what the user's
    // own action brought may cover it (WCAG 2.2, 2.4.11, note), and it goes by itself. The
    // snackbar's own buttons are measured as any other.
    val inSnackbar =
        generateSequence(node) { it.parent }.any { it.config.contains(SemanticsActions.Dismiss) }
    if (!inSnackbar && snackbars.any { it.overlaps(touch) }) return problems
    val brought = node.sidesScrollingBrings(touch)
    val whole = touch.translate(node.positionOnScreen - node.positionInRoot)
    val measured =
        ComposeRect(
            if (brought.left) whole.left else bounds.left.toFloat(),
            if (brought.top) whole.top else bounds.top.toFloat(),
            if (brought.right) whole.right else bounds.right.toFloat(),
            if (brought.bottom) whole.bottom else bounds.bottom.toFloat(),
        )
    val widthDp = (measured.width / density).roundToInt()
    val heightDp = (measured.height / density).roundToInt()
    if (widthDp < MIN_TOUCH_TARGET.value || heightDp < MIN_TOUCH_TARGET.value) {
        problems +=
            "$name has a $widthDp x $heightDp dp touch target; the minimum is $MIN_TOUCH_TARGET"
    }
    return problems
}

/** Which of a rectangle's sides something holds for. */
private data class Sides(
    val left: Boolean,
    val top: Boolean,
    val right: Boolean,
    val bottom: Boolean,
) {
    val any = left || top || right || bottom
}

/**
 * The sides of [area], in root coordinates, that the edge of a scrolling list or row above this
 * node cuts where that list or row can scroll on, so that scrolling brings what lies beyond the
 * edge into view. None when no scrolling edge cuts it, or only edges past which nothing scrolls.
 */
private fun SemanticsNode.sidesScrollingBrings(area: ComposeRect): Sides =
    generateSequence(parent) { it.parent }
        .filter { it.config.getOrNull(SemanticsActions.ScrollBy) != null }
        .fold(Sides(left = false, top = false, right = false, bottom = false)) { sides, list ->
            val edges = list.boundsInRoot
            val across = list.config.getOrNull(SemanticsProperties.HorizontalScrollAxisRange)
            val down = list.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)
            // A row's end, which scrolling forward brings, is on the left when right to left.
            val rightToLeft = list.layoutInfo.layoutDirection == LayoutDirection.Rtl
            Sides(
                left = sides.left || area.left < edges.left && across.canScroll(rightToLeft),
                top = sides.top || area.top < edges.top && down.canScroll(forward = false),
                right = sides.right || area.right > edges.right && across.canScroll(!rightToLeft),
                bottom =
                    sides.bottom || area.bottom > edges.bottom && down.canScroll(forward = true),
            )
        }

/**
 * Whether a list or row with this range can scroll [forward], towards its bottom or end, or back,
 * as Compose tells accessibility services (AndroidComposeViewAccessibilityDelegateCompat, Compose
 * UI 1.13). False without a range.
 */
private fun ScrollAxisRange?.canScroll(forward: Boolean): Boolean =
    when {
        this == null -> false
        forward != reverseScrolling -> value() < maxValue()
        else -> value() > 0f
    }

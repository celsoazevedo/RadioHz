package com.celsoazevedo.radiohz.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.celsoazevedo.radiohz.ui.theme.Dimens

/**
 * A row of [Shortcut]s, the [content], that scrolls sideways: Stations' genres and countries. It
 * starts and ends in line with a group's items, the shortcuts [ShortcutGap] apart. When they do not
 * all fit, one is always cut by the row's end, at least [PeekShown] of it showing and at least
 * [PeekHidden] of it beyond the edge, so that the row is seen to go on: each shortcut is drawn as
 * much wider than its own width as that needs ([peekExtra]), at any width and text size. Right to
 * left the row is mirrored, and the shortcut cut is at its left. The row is as tall as its tallest
 * shortcut, each centred in it, its text on one line. Screen readers and the keyboard go through
 * the row as one group; its scroll is kept with the page's saved state.
 */
@Composable
fun ShortcutRow(
    modifier: Modifier = Modifier,
    state: ScrollState = rememberScrollState(),
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val viewport = constraints.maxWidth
        Layout(
            content = content,
            modifier =
                Modifier.semantics { isTraversalGroup = true }.focusGroup().horizontalScroll(state),
        ) { measurables, constraints ->
            val start = Dimens.groupMargin.roundToPx()
            val gap = ShortcutGap.roundToPx()
            val natural = measurables.map { it.maxIntrinsicWidth(Constraints.Infinity) }
            val extra =
                peekExtra(
                    natural,
                    start = start,
                    gap = gap,
                    viewport = viewport,
                    shown = PeekShown.roundToPx(),
                    hidden = PeekHidden.roundToPx(),
                )
            val widths = natural.map { it + extra }
            val height =
                measurables.indices.maxOfOrNull { measurables[it].maxIntrinsicHeight(widths[it]) }
                    ?: 0
            // Each at its width, and at its own height within the row's, centred: held to the
            // row's height, a surface would be drawn as tall as its touch target.
            val placeables = measurables.mapIndexed { index, measurable ->
                measurable.measure(
                    Constraints(widths[index], widths[index], 0, height.coerceAtLeast(0)),
                )
            }
            val width = start * 2 + widths.sum() + gap * (widths.size - 1).coerceAtLeast(0)
            layout(width.coerceAtLeast(constraints.minWidth), height) {
                var x = start
                placeables.forEach {
                    it.placeRelative(x, (height - it.height) / 2)
                    x += it.width + gap
                }
            }
        }
    }
}

/**
 * How much wider than its own width each of the items [widths] is drawn so that, laid out from
 * [start] with [gap] between them in a row [viewport] wide, one of them is cut by the row's end, at
 * least [shown] of it before the end and at least [hidden] beyond it. 0 when one is already, or
 * when every item shows whole, so that nothing follows to be seen. All in pixels.
 */
internal fun peekExtra(
    widths: List<Int>,
    start: Int,
    gap: Int,
    viewport: Int,
    shown: Int,
    hidden: Int,
): Int {
    val whole = start + widths.sum() + gap * (widths.size - 1).coerceAtLeast(0)
    if (whole <= viewport || viewport < start + shown) return 0
    fun peeks(extra: Int): Boolean {
        var left = start
        for (width in widths) {
            if (left > viewport - shown) return false
            val right = left + width + extra
            if (right >= viewport + hidden) return true
            left = right + gap
        }
        return false
    }
    // Each step widens every item before the edge by a pixel, so the first item alone reaches it
    // within the viewport's width.
    var extra = 0
    while (!peeks(extra)) extra++
    return extra
}

/**
 * One shortcut of a [ShortcutRow]: [label] on a tonal rectangle with rounded corners, after
 * [leading], such as a country's flag, a picture only. A button to accessibility services, named by
 * [label]; [onClick] opens what it names.
 */
@Composable
fun Shortcut(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leading: String? = null,
) {
    // Material's surface keeps the touch target at 48 dp round a rectangle drawn 44 dp tall.
    Surface(
        onClick = onClick,
        modifier = modifier.semantics { role = Role.Button },
        shape = RoundedCornerShape(ShortcutCorner),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.heightIn(min = ShortcutHeight).padding(horizontal = 14.dp),
        ) {
            if (leading != null) {
                Text(
                    leading,
                    Modifier.clearAndSetSemantics {},
                    style = MaterialTheme.typography.labelLarge,
                    softWrap = false,
                    maxLines = 1,
                )
            }
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                softWrap = false,
                maxLines = 1,
            )
        }
    }
}

/** The space between two shortcuts of a row. */
internal val ShortcutGap = 8.dp

/** The least part of the shortcut cut by a row's end that shows. */
internal val PeekShown = 24.dp

/** The least part of the shortcut cut by a row's end that lies beyond it. */
internal val PeekHidden = 24.dp

/** A shortcut's least height, as drawn; its touch target is 48 dp. */
private val ShortcutHeight = 44.dp

/** A shortcut's corners. */
private val ShortcutCorner = 12.dp

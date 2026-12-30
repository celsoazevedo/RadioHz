package com.celsoazevedo.radiohz.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.Motion
import com.celsoazevedo.radiohz.ui.theme.rememberRingShape

/**
 * Where an item stands in its group, which gives its corners (docs/design-system.md, the grouped
 * list): the first item's top corners and the last item's bottom corners are large, the others
 * small, and an item alone has all four large. And the [column] its group is, of the page's
 * [columns], each as wide as the others, which gives its margins ([GroupItem]).
 */
data class GroupPlace(
    val first: Boolean,
    val last: Boolean,
    val column: Int = 0,
    val columns: Int = 1,
) {
    companion object {
        val Alone = GroupPlace(first = true, last = true)
        val First = GroupPlace(first = true, last = false)
        val Middle = GroupPlace(first = false, last = false)
        val Last = GroupPlace(first = false, last = true)

        /** The place of an item that is [first] and [last] in its group, or either, or neither. */
        fun of(first: Boolean, last: Boolean): GroupPlace =
            when {
                first && last -> Alone
                first -> First
                last -> Last
                else -> Middle
            }

        /**
         * The place of the item at [index] of a group of [count] items, from those two numbers
         * alone, so that a paged list gives each row its place without reading other rows.
         */
        fun of(index: Int, count: Int): GroupPlace = of(index == 0, index == count - 1)

        /**
         * The place of the item at [index] of a group of [count] items laid out in [columns]
         * columns, row by row: each column is drawn as a group of its own, so an item is first on
         * the first row and last when no item is under it.
         */
        fun inColumns(index: Int, count: Int, columns: Int): GroupPlace =
            GroupPlace(index < columns, index + columns >= count, index % columns, columns)
    }
}

/**
 * Whether what is drawn is an item of a group. A row highlighted there, as the selected row or the
 * playing station, fills the whole item, its edges being the group's (docs/design-system.md, the
 * grouped list).
 */
internal val LocalInGroup = staticCompositionLocalOf { false }

/**
 * The shape of the group item drawn in, which changes as its corners round to a new place: for a
 * row that outlines its item, as History's session shown beside the list. Not static, so that only
 * what reads it follows its corners as they change.
 */
internal val LocalGroupItemShape = compositionLocalOf<Shape> { RectangleShape }

/**
 * One item of a group, at its [place]: [content] on the group's colour (`surfaceContainer`) in the
 * item's rounded shape, inset from the page's sides, with a small gap under it. The gap is the same
 * at every place, the last too, so that an item's height never rests on its place: a paged list
 * knows whether a row ends its group only once the row after has loaded, and a lazy list gives an
 * item drawn for one place to another as it scrolls; either changes only its corners, and moves
 * nothing. When its place changes, as an item before or after it comes or goes, its corners change
 * steadily (docs/design-system.md, motion). Rows in it fill it with their highlight, and the ring
 * of the keyboard's focus on one is in its shape, at the edge that cuts what it holds. [margin] is
 * its inset from the page's sides, and in columns the gap between them too: each column's items
 * share it, so that every column is as wide as the others and the page's sides stay in line; none
 * inside a window, whose own padding insets it. An item that goes to another column takes that
 * column's margins on its way there. [colour] is the item's own, for a group on a card of the
 * group's colour.
 */
@Composable
fun GroupItem(
    place: GroupPlace,
    modifier: Modifier = Modifier,
    margin: Dp = LocalWindowLayout.current.groupMargin,
    colour: Color = MaterialTheme.colorScheme.surfaceContainer,
    content: @Composable () -> Unit,
) {
    // How round each end is, from 0 to 1: a share of the way rather than a size, so that the spring
    // rounds off to its end within its usual time, not chasing a hundredth of a dp.
    val top by animateFloatAsState(if (place.first) 1f else 0f, Motion.spatial())
    val bottom by animateFloatAsState(if (place.last) 1f else 0f, Motion.spatial())
    // The share of the margin before the item; the rest of its column's margins is after it.
    val columns = place.columns.toFloat()
    val before by animateFloatAsState((columns - place.column) / columns, Motion.spatial())
    val shape =
        RoundedCornerShape(
            lerp(InnerCorner, OuterCorner, top),
            lerp(InnerCorner, OuterCorner, top),
            lerp(InnerCorner, OuterCorner, bottom),
            lerp(InnerCorner, OuterCorner, bottom),
        )
    Box(
        modifier
            .padding(
                start = margin * before,
                end = margin * (1 + 1 / columns - before),
                bottom = ListItemDefaults.SegmentedGap,
            )
            .clip(shape)
            .background(colour),
    ) {
        CompositionLocalProvider(
            LocalInGroup provides true,
            LocalGroupItemShape provides shape,
            LocalIndication provides ripple(focusRingShape = rememberRingShape(shape)),
            content = content,
        )
    }
}

/** The large corners of a group's ends, as a card's (`largeIncreased`). */
private val OuterCorner = 20.dp

/** The small corners between two items of a group (`extraSmall`). */
private val InnerCorner = 4.dp

/** The items of a [Group], each with whether it shows. */
class GroupScope internal constructor() {
    internal val items = mutableListOf<GroupEntry>()

    /**
     * An item of the group. With [visible] given, it comes and goes with it, opening and closing
     * its room, and the items beside it take their new places as it does.
     */
    fun item(visible: Boolean? = null, content: @Composable () -> Unit) {
        items += GroupEntry(visible, content)
    }
}

internal class GroupEntry(val visible: Boolean?, val content: @Composable () -> Unit) {
    val shown: Boolean
        get() = visible != false
}

/**
 * A group of items in a column, under its [heading] when given: the items of [content], each a
 * [GroupItem] at its place among those shown. An item that goes keeps its place while it closes its
 * room. Settings and its pages, the choices inside a window, which gives a [margin] of none, and
 * the choices of an alarm, on its card, with a [colour] of their own.
 */
@Composable
fun Group(
    modifier: Modifier = Modifier,
    heading: String? = null,
    margin: Dp = LocalWindowLayout.current.groupMargin,
    colour: Color = MaterialTheme.colorScheme.surfaceContainer,
    content: GroupScope.() -> Unit,
) {
    val entries = GroupScope().apply(content).items
    Column(modifier.padding(top = if (heading == null) GroupTop else 0.dp)) {
        if (heading != null) GroupHeader(heading, overGroup = true)
        entries.forEach { entry ->
            // Among the items shown, and this one, so that an item going keeps its place.
            val among = entries.filter { it.shown || it === entry }
            val place = GroupPlace.of(among.indexOf(entry), among.size)
            if (entry.visible == null) {
                GroupItem(place, margin = margin, colour = colour, content = entry.content)
            } else {
                AnimatedVisibility(entry.visible, enter = Motion.expand, exit = Motion.collapse) {
                    GroupItem(place, margin = margin, colour = colour, content = entry.content)
                }
            }
        }
    }
}

/** The space over a group with no heading. */
private val GroupTop = 8.dp

/**
 * An item's leading icon in a tonal circle, as the items of Settings and About show: [icon] in the
 * tonal colours (`onSecondaryContainer` on `secondaryContainer`), 40 dp. A picture only: the item's
 * text names it.
 */
@Composable
fun TonalIcon(@DrawableRes icon: Int, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(Dimens.listRowLogo)
            .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}

package com.celsoazevedo.radiohz.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.ui.unit.LayoutDirection
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.scene.Scene
import androidx.navigationevent.NavigationEvent
import com.celsoazevedo.radiohz.ui.theme.Motion

/**
 * The move between two pages (docs/design-system.md, motion), for the frame's
 * [androidx.navigation3.ui.NavDisplay]: going to a page opened from the one shown, as Settings from
 * Favourites, is Material's shared X axis forward, and returning to it the same backwards; any
 * other change, as choosing another tab, is Material's fade-through. A destination's own
 * transition, in its entry's metadata, takes the place of either (Now playing rises and sinks).
 * Each page's tab is in its entry's metadata ([withTab]); [distance] is how far the shared axis
 * slides, in pixels, towards the end of [layoutDirection].
 */
fun <T : Any> pageTransition(
    distance: Int,
    layoutDirection: LayoutDirection,
): AnimatedContentTransitionScope<Scene<T>>.() -> ContentTransform = {
    // The slide is in screen pixels, which right to left does not mirror: its end is on the left.
    val towardsEnd = if (layoutDirection == LayoutDirection.Rtl) -distance else distance
    when (pageMove(initialState, targetState)) {
        PageMove.Forward -> Motion.sharedAxisX(forward = true, towardsEnd)
        PageMove.Back -> Motion.sharedAxisX(forward = false, towardsEnd)
        PageMove.Across -> Motion.fadeThrough()
    }
}

/**
 * Android's back gesture's preview of the page it returns to, for the frame's
 * [androidx.navigation3.ui.NavDisplay] (docs/design-system.md, motion): the page being left shrinks
 * and moves away from the edge the gesture began at ([swipeEdge]), keeping [margin] pixels from the
 * window's edge, over the page beneath ([Motion.backPreview]); the frame rounds its corners and
 * dims the page beneath. A destination's own preview, in its entry's metadata, takes its place (Now
 * playing moves down with the gesture).
 */
fun <T : Any> pagePreview(
    margin: Int,
): AnimatedContentTransitionScope<Scene<T>>.(swipeEdge: Int) -> ContentTransform = { swipeEdge ->
    val away =
        when (swipeEdge) {
            NavigationEvent.EDGE_LEFT -> 1
            NavigationEvent.EDGE_RIGHT -> -1
            else -> 0
        }
    Motion.backPreview(shiftTowards = away, margin = margin)
}

/**
 * How the page [initial] shows gives way to the page [target] shows ([pageMove] of their back
 * stacks), by the tabs in their entries' metadata ([withTab]).
 */
fun pageMove(initial: Scene<*>, target: Scene<*>): PageMove {
    val tabs =
        (initial.previousEntries + initial.entries + target.previousEntries + target.entries)
            .associate { it.contentKey to it.metadata[TAB] as? Tab }
    return pageMove(initial.stack(), target.stack()) { tabs[it] }
}

/** The content keys of the back stack a scene shows: those under its page, then its page's. */
private fun Scene<*>.stack(): List<Any> = (previousEntries + entries).map { it.contentKey }

/** The key of a page's tab in its entry's metadata. */
private const val TAB = "com.celsoazevedo.radiohz.tab"

/**
 * This entry, for [key], with [tab], the tab its page belongs to, in its metadata, for
 * [pageTransition]; the entry as it is for a page that belongs to none.
 */
fun <T : Any> NavEntry<T>.withTab(key: T, tab: Tab?): NavEntry<T> {
    tab ?: return this
    val entry = this
    return NavEntry(key, contentKey, metadata + (TAB to tab)) { entry.Content() }
}

/** How one page replaces another. */
enum class PageMove {
    /** Into a page opened from the one shown. */
    Forward,

    /** Back to a page the one shown was opened from. */
    Back,

    /** Anything else: another tab, or a page reached by way of another tab. */
    Across,
}

/**
 * How the page on top of [from] gives way to the page on top of [to], back stacks of any keys:
 * forward when [to] is [from] with pages added; back when it is [from] with pages taken away from
 * the top; forward again when it is [from] with one of its pages brought to the top, which is then
 * opened from the page shown, and perhaps with some of the pages that were above it taken away,
 * which were not on screen (the pages opened from it); unless the two pages belong to different
 * tabs by [tabOf], as Favourites added on top of Stations by its tab; across otherwise.
 */
fun <K : Any> pageMove(from: List<K>, to: List<K>, tabOf: (K) -> Tab?): PageMove {
    val fromTab = from.lastOrNull()?.let(tabOf)
    val toTab = to.lastOrNull()?.let(tabOf)
    return when {
        fromTab != null && toTab != null && fromTab != toTab -> PageMove.Across
        to.size > from.size && to.subList(0, from.size) == from -> PageMove.Forward
        to.size < from.size && from.subList(0, to.size) == to -> PageMove.Back
        to.isNotEmpty() && from.isNotEmpty() && to.last() != from.last() && to.last() in from -> {
            val under = to.dropLast(1)
            if (from.filter { it in under } == under) PageMove.Forward else PageMove.Across
        }
        else -> PageMove.Across
    }
}

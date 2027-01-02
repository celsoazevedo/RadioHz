package com.celsoazevedo.radiohz.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey

/**
 * A page's place on the frame's back stack (docs/features/frame-and-navigation.md, how it is
 * built). [onTop] is read from the back stack each time it is asked, so it changes with the back
 * stack itself: in the same frame as a tap that opens a page over this one, before the move between
 * the pages has begun. A page shown outside the frame, as in a screen's own tests, is on top.
 */
@Stable
class PagePlace
private constructor(
    private val backStack: List<NavKey>?,
    private val key: NavKey?,
    private val frameBack: () -> Unit,
) {
    /** Whether the page is the top of the back stack: the page the user is on. */
    val onTop: Boolean
        get() = backStack == null || backStack.lastOrNull() == key

    internal fun back() = frameBack()

    companion object {
        /** A page shown outside the frame: always on top. */
        internal val Alone = PagePlace(null, null) {}

        /**
         * [entry], which shows the page of [key], told its place on [backStack] through
         * [LocalPagePlace]; [back] is the frame's own Back.
         */
        fun onBackStack(
            entry: NavEntry<NavKey>,
            key: NavKey,
            backStack: List<NavKey>,
            back: () -> Unit,
        ): NavEntry<NavKey> {
            val place = PagePlace(backStack, key, back)
            return NavEntry(key, entry.contentKey, entry.metadata) {
                CompositionLocalProvider(LocalPagePlace provides place) { entry.Content() }
            }
        }
    }
}

/** The place of the page being composed, provided by the frame around each page. */
val LocalPagePlace = staticCompositionLocalOf { PagePlace.Alone }

/**
 * Holds Back for the page while [enabled] and the page is the top of the back stack
 * ([LocalPagePlace]), and gives it to [onBack]. Once a page is opened over this one, Back is that
 * page's at once, though this one is still composed under it until the move ends. A Back that comes
 * before the frame has composed again since that page was opened, while this handler is still on,
 * is the frame's own Back, which leaves the page on top.
 */
@Composable
fun PageBackHandler(enabled: Boolean, onBack: () -> Unit) {
    val place = LocalPagePlace.current
    BackHandler(enabled && place.onTop) { if (place.onTop) onBack() else place.back() }
}

/**
 * Closes the page by itself, with [close], for a page that calls this once it has nothing more to
 * show: at once while it is the top of the back stack ([LocalPagePlace]), or as it comes back to
 * the top from under another page. Once the page has been left it closes nothing, though it is
 * still composed until the move ends: [close] would go back from the page the user is on.
 */
@Composable
fun ClosePage(close: () -> Unit) {
    val place = LocalPagePlace.current
    // Asked again as the effect runs: a page can be left in the frame that composed it on top.
    if (place.onTop) LaunchedEffect(Unit) { if (place.onTop) close() }
}

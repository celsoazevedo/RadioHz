package com.celsoazevedo.radiohz.testing

import androidx.annotation.StringRes
import androidx.compose.material3.adaptive.Posture
import androidx.compose.material3.adaptive.WindowAdaptiveInfo
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.window.core.layout.WindowSizeClass
import androidx.window.core.layout.computeWindowSizeClass
import androidx.window.layout.WindowMetricsCalculator
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.ui.FrameTags
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.WindowLayout
import com.celsoazevedo.radiohz.ui.navigation.Destination
import org.junit.Assume.assumeTrue

/*
 * Helpers that let one whole-app test run on every window (docs/testing.md, every window): a phone
 * upright or sideways, a tablet upright or sideways, a foldable folded or open. They read the window
 * by the frame's own rule (docs/design-system.md, adaptive layout) and reach the player where the
 * window has it: the mini player and the Now playing page, or the Now playing pane.
 */

/**
 * The layout the frame gives the app's window on screen, by the frame's own rule
 * ([WindowLayout.of]), from the window's size; with [turned], the layout of the window the screen
 * turned the other way would give. The emulators cannot take the tabletop posture.
 */
fun WholeApp.windowLayout(turned: Boolean = false): WindowLayout {
    val activity = checkNotNull(resumedActivity()) { "The app is not on screen" }
    val bounds = onMain {
        WindowMetricsCalculator.getOrCreate().computeCurrentWindowMetrics(activity).bounds
    }
    val density = activity.resources.displayMetrics.density
    val width = bounds.width() / density
    val height = bounds.height() / density
    val sizeClass =
        if (turned) WindowSizeClass.BREAKPOINTS_V2.computeWindowSizeClass(height, width)
        else WindowSizeClass.BREAKPOINTS_V2.computeWindowSizeClass(width, height)
    return WindowLayout.of(WindowAdaptiveInfo(sizeClass, Posture()))
}

/**
 * Whether the window has the Now playing pane, always open beside the pages, in place of the mini
 * player and the Now playing page.
 */
fun WholeApp.hasPane(): Boolean = windowLayout().pane

/**
 * Skips the test, saying [why], unless the window on screen holds [holds]: for a test of what only
 * one kind of window has, such as Now playing as a page. With [turned], for a test that turns the
 * screen, the window turned the other way must hold it too.
 */
fun WholeApp.assumeWindow(why: String, turned: Boolean = false, holds: (WindowLayout) -> Boolean) {
    val layouts = listOfNotNull(windowLayout(), windowLayout(turned = true).takeIf { turned })
    assumeTrue("$why; not on this window: $layouts", layouts.all(holds))
}

/**
 * Skips the test unless Now playing is a page, opened from the mini player, as on every window
 * without the pane; with [turned], on the window turned the other way too.
 */
fun WholeApp.assumeNowPlayingPage(turned: Boolean = false) =
    assumeWindow("Now playing is a page only on a window without the pane", turned) { !it.pane }

/**
 * Skips the test unless a session's songs open on a page of their own, as on compact and medium
 * windows; on expanded and large ones they show beside the sessions (docs/features/history.md,
 * window sizes).
 */
fun WholeApp.assumeSessionPages() =
    assumeWindow("A session's songs have a page of their own only on compact and medium windows") {
        it.width != WidthClass.Expanded
    }

/**
 * Skips the test unless a saved recording's row opens a player of its own under it, as on every
 * window without the pane; beside the pane, the pane is the player (docs/features/recordings.md).
 */
fun WholeApp.assumeInlinePlayer() =
    assumeWindow("A recording opens a player under its row only on a window without the pane") {
        !it.pane
    }

/** Inside the player the frame shows: the mini player, or the pane. A window never has both. */
fun inPlayer(): SemanticsMatcher =
    hasAnyAncestor(hasTestTag(FrameTags.MINI_PLAYER) or hasTestTag(FrameTags.PANE))

/** The player showing [stationName], in the mini player or the pane. */
fun playerShowing(stationName: String): SemanticsMatcher = hasText(stationName) and inPlayer()

/**
 * The player's Play or Pause button, labelled with [action], `R.string.play` or `pause`: the mini
 * player's, or the pane's.
 */
fun playerButton(app: WholeApp, @StringRes action: Int): SemanticsMatcher =
    hasContentDescription(app.string(action)) and inPlayer()

/**
 * Opens Now playing, showing [stationName], and waits for it: the mini player opens it as a page;
 * the pane has it open already.
 */
fun ComposeTestRule.openNowPlaying(app: WholeApp, stationName: String) {
    if (app.hasPane()) {
        waitForNode(hasText(stationName) and hasAnyAncestor(hasTestTag(FrameTags.PANE)))
    } else {
        tapWhenShown(hasText(stationName) and hasAnyAncestor(hasTestTag(FrameTags.MINI_PLAYER)))
    }
    showsPage(Destination.NowPlaying)
}

/**
 * Closes Now playing with its down arrow, back to the page underneath; the pane, which stays open,
 * has nothing to close.
 */
fun ComposeTestRule.closeNowPlaying(app: WholeApp) {
    if (app.hasPane()) return
    tapWhenShown(hasContentDescription(app.string(R.string.player_close)))
    waitForNoNode(hasTestTag(Destination.NowPlaying.toString()))
}

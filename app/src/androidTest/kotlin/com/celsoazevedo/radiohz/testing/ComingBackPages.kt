package com.celsoazevedo.radiohz.testing

import android.app.Activity
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.db.StationEntity
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.ui.FrameTags
import com.celsoazevedo.radiohz.ui.MainActivity
import com.celsoazevedo.radiohz.ui.navigation.Destination
import java.util.concurrent.TimeoutException

/*
 * Helpers for the whole-app tests of the frame and of leaving the app and coming back: the selected
 * tab, the app menu, the frame's parts, Stations' search and full lists, History's pages, and the
 * app opened, turned, resized, left and ended in the background as the user and Android do.
 */

/** Inside the frame's bottom bar or rail. */
fun inNavigation(): SemanticsMatcher =
    hasAnyAncestor(hasTestTag(FrameTags.BOTTOM_BAR) or hasTestTag(FrameTags.RAIL))

/** Checks that the tab labelled [label] is selected and the others are not, in the bar or rail. */
fun ComposeTestRule.assertTabSelected(app: WholeApp, @StringRes label: Int) {
    TAB_LABELS.forEach {
        val tab = onNode(hasText(app.string(it)) and inNavigation())
        if (it == label) tab.assertIsSelected() else tab.assertIsNotSelected()
    }
}

/**
 * Opens the app menu of the page on screen and chooses [item]: `R.string.menu_settings`,
 * `menu_help`, `menu_about` or `menu_exit`.
 */
fun ComposeTestRule.chooseFromMenu(app: WholeApp, @StringRes item: Int) {
    tapWhenShown(hasContentDescription(app.string(R.string.more_options)))
    tapWhenShown(hasText(app.string(item)) and hasClickAction() and hasAnyAncestor(isPopup()))
}

/** Which of the frame's parts show, of the bottom bar, the rail, the mini player and the pane. */
fun ComposeTestRule.frameParts(): List<String> =
    listOf(FrameTags.BOTTOM_BAR, FrameTags.RAIL, FrameTags.MINI_PLAYER, FrameTags.PANE).filter {
        onAllNodes(hasTestTag(it)).fetchSemanticsNodes().isNotEmpty()
    }

/** Waits for the frame to show exactly [parts], as [frameParts] names them. */
fun ComposeTestRule.waitForFrameParts(vararg parts: String) {
    waitUntil(10_000) { frameParts() == parts.toList() }
}

/** A node whose click action is labelled [label]. */
fun onClickLabelled(label: String): SemanticsMatcher =
    SemanticsMatcher("click labelled $label") {
        it.config.getOrNull(SemanticsActions.OnClick)?.label == label
    }

/** The History page, whichever tab and filter its key names: its test tag starts with its name. */
fun historyPage(): SemanticsMatcher =
    SemanticsMatcher("the History page") {
        it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("History(") == true
    }

/**
 * Waits for the page of a session of [station]: it has no test tag of its own, so it is known by
 * its station's name and Listen, under a header with Back, while no History page shows.
 */
fun ComposeTestRule.showsSessionPage(app: WholeApp, station: String) {
    waitForNode(hasText(app.string(R.string.history_listen)) and hasClickAction())
    waitForNoNode(historyPage())
    waitForNode(hasText(station))
    onNode(hasContentDescription(app.string(R.string.back))).assertExists()
}

/** Waits for the Stations page with its tab selected. */
fun ComposeTestRule.showsStations(app: WholeApp) {
    showsPage(Destination.Stations)
    assertTabSelected(app, R.string.tab_stations)
}

/** The app's activity on screen, or null. */
fun WholeApp.resumedActivity(): Activity? = onMain {
    ActivityLifecycleMonitorRegistry.getInstance()
        .getActivitiesInStage(Stage.RESUMED)
        .singleOrNull()
}

/**
 * Opens the app as the launcher does (action MAIN, category LAUNCHER, a new task, reset if needed),
 * which brings back the app's task if Android still has it, and returns its screen.
 */
fun WholeApp.openFromTheLauncher(): Activity {
    shell(
        "am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER " +
            "-f 0x10200000 -n ${application.packageName}/${MainActivity::class.java.name}",
    )
    waitFor("the app on screen") { resumedActivity() != null }
    return checkNotNull(resumedActivity())
}

/** Sends Back from the system, and waits for the app to leave the screen. */
fun WholeApp.backLeavesTheApp() {
    systemBack()
    waitFor("the app to leave the screen") { resumedActivity() == null }
}

/**
 * Leaves the app for the home screen and opens it again from the launcher, with "Don't keep
 * activities" on ([WholeApp.keepActivities]), which the caller turns on: the screen is destroyed
 * once the user has left it, its state saved and its view models cleared, as when Android ends the
 * app in the background, and a new one is made from the saved state. Checks both, and returns the
 * new screen.
 *
 * It stands in for the process ended in the background, which cannot be made in one instrumented
 * run: Android force-stops an instrumented app when its process dies, which removes its tasks and
 * their saved state. The process stays, so what lives outside the screen, such as the player and
 * the database, stays too.
 */
fun WholeApp.endInTheBackgroundAndComeBack(): Activity {
    val left = checkNotNull(resumedActivity())
    shell("input keyevent KEYCODE_HOME")
    waitFor("the screen destroyed in the background") { onMain { left.isDestroyed } }
    check(!left.isChangingConfigurations) { "Destroyed for a configuration change" }
    val back = openFromTheLauncher()
    check(back !== left) { "The same screen came back: it was not destroyed" }
    return back
}

/**
 * Turns the phone to [rotation], one of UiAutomation's `ROTATION_FREEZE_` values, and waits for the
 * new screen Android makes for it in [orientation] (`Configuration.ORIENTATION_LANDSCAPE` or
 * `ORIENTATION_PORTRAIT`): the app handles no configuration change itself.
 */
fun WholeApp.turn(rotation: Int, orientation: Int) {
    val before = resumedActivity()
    rotate(rotation)
    waitFor("the screen made again for the new orientation") {
        val now = resumedActivity()
        now != null && now !== before && now.resources.configuration.orientation == orientation
    }
}

/**
 * Makes the window [widthDp] by [heightDp] ([WholeApp.setWindow]) and waits for the screen to take
 * the new width, less the system bars at its sides, if any. Android makes the screen again for some
 * changes and only hands the new configuration to it for others, as from 1,280 to 1,000 dp wide on
 * Android 16; either way the frame lays itself out for the new size.
 */
fun WholeApp.resizeWindow(widthDp: Int, heightDp: Int) {
    setWindow(widthDp, heightDp)
    try {
        waitFor("the screen at $widthDp by $heightDp dp") {
            resumedActivity()?.resources?.configuration?.screenWidthDp in widthDp - 64..widthDp
        }
    } catch (e: TimeoutException) {
        throw AssertionError(
            "Not $widthDp by $heightDp dp: ${resumedActivity()?.resources?.configuration}, " +
                "wm: ${shell("wm size")} ${shell("wm density")}",
            e,
        )
    }
}

/** The MainActivity records Android keeps, as `dumpsys activity activities` lists them. */
fun WholeApp.mainActivityRecords(): List<String> =
    shell("dumpsys activity activities")
        .lines()
        .filter { "Hist" in it && "/.ui.MainActivity" in it }
        .map { it.trim() }

/**
 * A station row, read as one clickable item; not the mini player or the pane, which show the name
 * too.
 */
fun stationRow(name: String, substring: Boolean = false): SemanticsMatcher =
    hasText(name, substring = substring) and hasClickAction() and !inPlayer()

/** The Stations search bar, whatever it holds. */
fun searchBar(): SemanticsMatcher = hasSetTextAction()

/** Types [text] in the Stations search bar and searches for it from the keyboard. */
fun ComposeTestRule.searchStations(text: String) {
    waitForNode(searchBar())
    onNode(searchBar()).performTextInput(text)
    onNode(searchBar()).performImeAction()
}

/**
 * Opens the full list of Popular worldwide from its section's header, and waits for its first
 * station.
 */
fun ComposeTestRule.openPopularWorldwide(app: WholeApp) {
    val title = app.string(R.string.stations_popular_worldwide)
    val header = isHeading() and hasText(title) and hasClickAction()
    scrollHomeTo(header)
    onNode(header).performClick()
    showsPage(Destination.StationList(ListKey.PopularWorldwide))
    waitForNode(stationRow(popularWorldwide(app, 1)))
}

/**
 * Scrolls the Stations home page until [node] is there, as the user scrolls to it: on a small phone
 * a section's header lies below the window, under the stations before it, and the page's list
 * composes only what shows. The home's sections come as their lists are read, so on a busy phone
 * [node] may not be in the list yet: the scroll is tried again until it finds it, for as long as
 * [waitForNode] waits.
 */
fun ComposeTestRule.scrollHomeTo(node: SemanticsMatcher, millis: Long = 10_000) {
    val home = hasScrollToIndexAction() and onPage(Destination.Stations)
    waitForNode(home)
    waitUntil(millis) {
        runCatching { onNode(home).performScrollToNode(node) }.isSuccess
    }
}

/** The name of the station at [position] in Popular worldwide, "World Radio 1" and so on. */
fun popularWorldwide(app: WholeApp, position: Int): String =
    app.directory.station(app.directory.popularWorldwide(), position).name

/** The start of the names of Popular worldwide's stations. */
const val WORLDWIDE_NAMES = "World Radio "

/**
 * Scrolls the full list on screen until the station at [position] in Popular worldwide is its first
 * row. With [position] - 1 even it starts a line of the grid in one column and in two. Its page may
 * not be fetched yet, and the list fetches a page only as the user nears the end of what it has, so
 * until the row is there it swipes on towards the end, as the user does.
 */
fun ComposeTestRule.scrollPopularWorldwideTo(app: WholeApp, position: Int) {
    waitUntil(30_000) {
        try {
            onNode(hasScrollToIndexAction()).performScrollToIndex(position - 1)
            waitForIdle()
            firstStationShown(WORLDWIDE_NAMES) == popularWorldwide(app, position)
        } catch (_: AssertionError) {
            false
        } catch (_: IllegalArgumentException) {
            onNode(hasScrollToIndexAction()).performTouchInput { swipeUp() }
            waitForIdle()
            false
        }
    }
}

/**
 * The name of the first station row wholly shown in the list on screen, the top one, leftmost in
 * its line, among the stations whose names start with [prefix].
 */
fun ComposeTestRule.firstStationShown(prefix: String): String? {
    val list = onAllNodes(hasScrollToIndexAction()).fetchSemanticsNodes().singleOrNull()
    val area = list?.boundsInRoot ?: return null
    return onAllNodes(stationRow(prefix, substring = true))
        .fetchSemanticsNodes()
        .filter { it.boundsInRoot.top >= area.top - 1 && it.boundsInRoot.bottom <= area.bottom + 1 }
        .minWithOrNull(compareBy({ it.boundsInRoot.top }, { it.boundsInRoot.left }))
        ?.config
        ?.getOrNull(SemanticsProperties.Text)
        ?.firstOrNull { it.text.startsWith(prefix) }
        ?.text
}

/** Opens the Stations filters, sets the filter called [filter] to [choice], and closes them. */
fun ComposeTestRule.chooseFilter(app: WholeApp, @StringRes filter: Int, choice: String) {
    val choices =
        hasScrollToIndexAction() and
            SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup)
    val choiceRow =
        hasText(choice) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)
    val close = hasContentDescription(app.string(R.string.stations_close))
    onNode(hasContentDescription(app.string(R.string.stations_filters))).performClick()
    tapWhenShown(hasText(app.string(filter)) and hasClickAction())
    waitForNode(choices)
    onNode(choices).performScrollToNode(choiceRow)
    onNode(choiceRow).performClick()
    waitForNoNode(choices)
    onNode(close).performClick()
    waitForNoNode(close)
}

/** A filter's chip over the search results, which clears it. */
fun filterChip(label: String): SemanticsMatcher =
    hasText(label) and
        hasClickAction() and
        !SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)

/**
 * Stores a listening session of [station] that ended an hour ago, with the song "Artist Two - Song
 * Two", as the history rules would have kept it (docs/data.md, history).
 */
fun WholeApp.givenPastSession(station: StationEntity) {
    val start = System.currentTimeMillis() - 90 * 60_000
    val end = start + 30 * 60_000
    execSql(
        "INSERT INTO sessions (station_id, started_at, ended_at, last_heard_at, sent_song_info) " +
            "VALUES ('${station.id}', $start, $end, $end, 1)",
    )
    execSql(
        "INSERT INTO tracks (station_id, session_id, played_at, text, artist, title) " +
            "VALUES ('${station.id}', last_insert_rowid(), ${start + 60_000}, " +
            "'Artist Two - Song Two', 'Artist Two', 'Song Two')",
    )
}

/** Plays [station], arranged through the player, until its song is stored. */
fun WholeApp.playUntilItsSong(station: StationEntity) {
    play(station)
    waitFor("the song of ${station.name}", WholeApp.SONG_SAVED_SECONDS) {
        rows("SELECT id FROM tracks WHERE station_id = '${station.id}'").isNotEmpty()
    }
}

/**
 * From Now playing, opens History › Tracks filtered to [station], the one playing, by its song
 * (docs/features/player.md), and waits for the chip that names it.
 */
fun ComposeTestRule.openTracksFromNowPlaying(app: WholeApp, station: String) {
    tapWhenShown(onClickLabelled(app.string(R.string.player_show_songs_played, station)))
    waitForNode(tracksFilter(app, station))
}

/** The chip over Tracks naming the station it is filtered to, which clears the filter. */
fun tracksFilter(app: WholeApp, station: String): SemanticsMatcher =
    hasText(station) and onClickLabelled(app.string(R.string.clear_filter))

/** Checks that History's own tab labelled [label] is the chosen one. */
fun ComposeTestRule.assertHistoryTab(app: WholeApp, @StringRes label: Int) {
    onNode(
            hasText(app.string(label)) and
                SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected) and
                !inNavigation(),
        )
        .assertIsSelected()
}

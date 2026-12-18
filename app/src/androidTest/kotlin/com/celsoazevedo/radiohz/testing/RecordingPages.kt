package com.celsoazevedo.radiohz.testing

import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.ui.format.TimeFormats
import com.celsoazevedo.radiohz.ui.format.formatCount
import com.celsoazevedo.radiohz.ui.navigation.Destination
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals

/*
 * Helpers for the whole-app tests of recordings and history: History's tabs and the questions as
 * the user does, arranging the times history compares, and the texts the
 * History and Recordings pages show, made with the app's own formats.
 */

/**
 * Runs [sql], a write, on the app's database, to arrange what a test needs, such as the stored
 * times the history rules compare. Room's lists see it with the app's next write to the table.
 */
fun WholeApp.execSql(sql: String) = database.openHelper.writableDatabase.execSQL(sql)

/** The app's time formats, as its lists make them for today in the phone's settings. */
fun WholeApp.timeFormats(): TimeFormats =
    TimeFormats(
        application.resources,
        application.resources.configuration.locales[0],
        ZoneId.systemDefault(),
        DateFormat.is24HourFormat(application),
        LocalDate.now(),
    )

/**
 * A session's second line in Listening (docs/features/history.md, Listening): "start - end · n
 * songs", "No song info" in place of the count when its station sent none, the span alone when it
 * sent some but none are counted, and "start - now" while in progress.
 */
fun WholeApp.sessionLine(start: Instant, end: Instant?, sentSongInfo: Boolean, songs: Int): String {
    val span = timeFormats().range(start, end)
    return when {
        !sentSongInfo ->
            string(R.string.history_span_and_songs, span, string(R.string.no_song_info))
        songs == 0 -> span
        else ->
            string(
                R.string.history_span_and_songs,
                span,
                formatCount(application.resources, R.plurals.history_songs, songs),
            )
    }
}

/** An instant stored by the app's database, which keeps milliseconds since the epoch. */
fun stored(millis: String?): Instant = Instant.ofEpochMilli(checkNotNull(millis).toLong())

/** Whether a node, or one of its parents, can be scrolled, so that it can be scrolled into view. */
private fun SemanticsNodeInteraction.inScrollable(): Boolean {
    var parent = fetchSemanticsNode().parent
    while (parent != null) {
        if (parent.config.contains(SemanticsActions.ScrollBy)) return true
        parent = parent.parent
    }
    return false
}

/**
 * Scrolls the node into view if it is in a list or a page that scrolls, as in a short window, and
 * taps it.
 */
fun SemanticsNodeInteraction.tap() {
    if (inScrollable()) performScrollTo()
    performClick()
}

/** Waits for the node [matcher] finds and taps it, scrolled into view. */
fun ComposeTestRule.tapWhenShown(matcher: SemanticsMatcher, millis: Long = 10_000) {
    waitForNode(matcher, millis)
    onAllNodes(matcher)[0].tap()
}

/**
 * Scrolls the lazy list on screen until the item [matcher] finds is shown, and taps it: a list
 * composes only the items in view, so one below a short window is not there to find until then. The
 * list is the one that scrolls down, not the row of tabs' pages around it, which scrolls sideways.
 */
fun ComposeTestRule.tapInList(matcher: SemanticsMatcher, millis: Long = 10_000) {
    waitUntil(millis) {
        val lists =
            onAllNodes(
                hasScrollToNodeAction() and
                    SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange),
            )
        lists.fetchSemanticsNodes().isNotEmpty() &&
            try {
                lists[0].performScrollToNode(matcher)
                true
            } catch (_: AssertionError) {
                false
            }
    }
    onAllNodes(matcher)[0].tap()
}

/** Taps the button labelled [text] in the dialog on screen. */
fun ComposeTestRule.tapInDialog(text: String) =
    tapWhenShown(hasText(text) and hasClickAction() and hasAnyAncestor(isDialog()))

/**
 * Presses Record in Now playing once the player knows the stream can be recorded, and Record in the
 * question it asks, "Start recording?": the recording starts only then.
 */
fun ComposeTestRule.pressRecord(app: WholeApp) {
    tapWhenShown(hasContentDescription(app.string(R.string.player_record)) and isEnabled(), 20_000)
    waitForNode(hasText(app.string(R.string.player_start_recording_title)))
    assertEquals(RecordingState.Available, app.player.state.value.recording)
    tapInDialog(app.string(R.string.player_record))
    app.waitFor("recording") { app.player.state.value.recording == RecordingState.InProgress }
}

/** A tab, in the bar or the rail, or one of a page's tabs, labelled by [label]. */
private fun tabLabelled(app: WholeApp, @StringRes label: Int): SemanticsMatcher =
    hasText(app.string(label)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)

/**
 * Opens History from its tab and chooses its tab labelled [tab]: `R.string.history_tab_listening`,
 * `history_tab_tracks` or `history_tab_recordings`.
 */
fun ComposeTestRule.openHistory(app: WholeApp, @StringRes tab: Int) {
    tapWhenShown(tabLabelled(app, R.string.tab_history))
    tapWhenShown(tabLabelled(app, tab))
    waitForIdle()
}

/** Chooses History's tab labelled [tab], on the History page already open. */
fun ComposeTestRule.chooseHistoryTab(app: WholeApp, @StringRes tab: Int) {
    tapWhenShown(tabLabelled(app, tab))
    waitForIdle()
}

/** Opens Settings from the open page's three-dot menu. */
fun ComposeTestRule.openSettings(app: WholeApp) {
    tapWhenShown(hasContentDescription(app.string(R.string.more_options)))
    tapWhenShown(hasText(app.string(R.string.menu_settings)) and hasClickAction())
    showsPage(Destination.Settings)
}

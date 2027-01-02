package com.celsoazevedo.radiohz.ui.history

import android.content.res.Resources
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.paging.compose.LazyPagingItems
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.continuesSession
import com.celsoazevedo.radiohz.data.model.Session
import com.celsoazevedo.radiohz.data.model.Track
import com.celsoazevedo.radiohz.ui.components.CopyButton
import com.celsoazevedo.radiohz.ui.components.GroupPlace
import com.celsoazevedo.radiohz.ui.components.ListRow
import com.celsoazevedo.radiohz.ui.components.LocalPlayerActions
import com.celsoazevedo.radiohz.ui.components.LocalStationActivity
import com.celsoazevedo.radiohz.ui.components.PlayingIcon
import com.celsoazevedo.radiohz.ui.components.PrefetchLogos
import com.celsoazevedo.radiohz.ui.components.StationLogo
import com.celsoazevedo.radiohz.ui.components.loaded
import com.celsoazevedo.radiohz.ui.components.rememberNow
import com.celsoazevedo.radiohz.ui.format.LocalClock
import com.celsoazevedo.radiohz.ui.format.TimeFormats
import com.celsoazevedo.radiohz.ui.format.copyText
import com.celsoazevedo.radiohz.ui.format.formatCount
import com.celsoazevedo.radiohz.ui.format.isolated
import com.celsoazevedo.radiohz.ui.format.rememberTimeFormats
import com.celsoazevedo.radiohz.ui.format.songTitle
import com.celsoazevedo.radiohz.ui.theme.CrossfadeContent
import com.celsoazevedo.radiohz.ui.theme.Dimens
import java.time.Instant
import java.time.LocalTime

/**
 * How a list's rows are selected (docs/features/history.md, selecting): [selected] holds the IDs
 * selected while the list is selecting, and is null otherwise; press and hold on a row starts
 * selecting with it, by [onStart], and while selecting a tap or press and hold on a row selects it
 * or leaves it out, by [onToggle].
 */
internal class RowSelection(
    val selected: Set<Long>?,
    val onStart: (Long) -> Unit,
    val onToggle: (Long) -> Unit,
)

/**
 * What a row does for [selection]: whether it is ticked, null while its list is not selecting; and
 * its tap, which is [tap] unless selecting, labelled [tapLabel], and press and hold, each with what
 * screen readers say they do. A row that [canBeSelected] says cannot be, as the session with sound,
 * has no tick, and does nothing on a tap while selecting.
 */
private class RowPresses(
    val ticked: Boolean?,
    val onClick: (() -> Unit)?,
    val onClickLabel: String?,
    val onLongClick: (() -> Unit)?,
    val onLongClickLabel: String?,
)

@Composable
private fun rowPresses(
    id: Long,
    selection: RowSelection?,
    canBeSelected: Boolean,
    tap: (() -> Unit)?,
    tapLabel: String?,
): RowPresses {
    val selected = selection?.selected
    val select = stringResource(R.string.select)
    val deselect = stringResource(R.string.deselect)
    return when {
        selection == null -> RowPresses(null, tap, tapLabel, null, null)
        !canBeSelected ->
            if (selected == null) RowPresses(null, tap, tapLabel, null, null)
            else RowPresses(null, null, null, null, null)
        selected == null -> RowPresses(null, tap, tapLabel, { selection.onStart(id) }, select)
        else -> {
            val ticked = id in selected
            val toggle = { selection.onToggle(id) }
            val label = if (ticked) deselect else select
            RowPresses(ticked, toggle, label, toggle, label)
        }
    }
}

/**
 * The sessions, newest first, under day headings, each day a group, loaded a page at a time.
 * [chosenId] is the session highlighted as the one whose songs show beside the list; a tap calls
 * [onOpen]. With [selection], press and hold selects. [retryLabel] labels the Retry at the end when
 * the next page cannot be read ([PagedRows]).
 */
@Composable
internal fun SessionList(
    sessions: LazyPagingItems<Session>,
    listState: LazyListState,
    chosenId: Long?,
    onOpen: (Long) -> Unit,
    modifier: Modifier = Modifier.fillMaxSize(),
    selection: RowSelection? = null,
    retryLabel: String? = null,
) {
    val formats = rememberTimeFormats()
    val resources = LocalResources.current
    PrefetchLogos(listState, Dimens.listRowLogo) { sessions.loaded(it)?.station }
    DayList(sessions, listState, Session::id, Session::startedAt, modifier, retryLabel) { session ->
        val end = shownEnd(session, sessions::isNextOfItsStation)
        val line = sessionLine(resources, formats, session, end)
        SessionRow(session, inProgress = end == null, line, chosenId, onOpen, selection)
    }
}

/**
 * When [session] ended, as History shows it: null, shown as "now", for the session in progress
 * (docs/features/history.md). That is the session with sound, and, since the player's writes end a
 * session each time the sound stops, also one whose station is still loaded, paused, connecting or
 * failed, for as long as playing it would go on with it: with [isNext], the one of its station that
 * can go on ([isNextOfItsStation]), and by the time ([continuesSession]). The time is read again as
 * each minute begins, so it ends by itself, within a minute after that. A session that could not go
 * on when it was first shown is not looked at again while it shows, whatever the clock is set to,
 * so that the station's old sessions read no time.
 */
@Composable
internal fun shownEnd(session: Session, isNext: (Session) -> Boolean = { true }): Instant? {
    val endedAt = session.endedAt ?: return null
    val activity = LocalStationActivity.current
    val stationId = session.station.id
    // Read as an answer, so that what the player does with a station composes no row again.
    val loaded by
        remember(activity, stationId) {
            derivedStateOf { activity.value?.stationId == stationId }
        }
    if (!loaded) return endedAt
    val clock = LocalClock.current
    val old = remember(endedAt, clock) { !continuesSession(endedAt, clock.instant()) }
    if (old || !isNext(session)) return endedAt
    // Read anew for each end, since the time last read can be from before it.
    val now = key(endedAt) { rememberNow(clock) }
    return endedAt.takeUnless { continuesSession(it, now) }
}

/**
 * Whether [session] is the one of its station that has the sound or, when none has, that playing it
 * can go on with: its last, by the time it started, as these sessions list them. It looks only at
 * those loaded, and loads none: newer ones not loaded, as in a list read again far from its top,
 * are not seen. So one of a station's sessions at most is in progress, also when several ended a
 * moment ago, as after an import or after the clock was set back.
 */
internal fun LazyPagingItems<Session>.isNextOfItsStation(session: Session): Boolean {
    val ofStation = itemSnapshotList.items.filter { it.station.id == session.station.id }
    val next = ofStation.firstOrNull { it.endedAt == null } ?: ofStation.firstOrNull()
    return next == null || next.id == session.id
}

/**
 * A session: the logo, the station, the span and the songs heard, as [line] says them; a play
 * button, or for the session [inProgress] the playing icon and its span in the accent colour. The
 * one whose songs show beside the list is highlighted and outlined, so that it stands apart from
 * the session in progress, which it may be too. A tap shows its songs, and screen readers say so
 * ("Show songs"). While selecting it shows its tick in place of its play button, but for the
 * session with sound, which cannot be selected.
 */
@Composable
private fun SessionRow(
    session: Session,
    inProgress: Boolean,
    line: String,
    chosenId: Long?,
    onOpen: (Long) -> Unit,
    selection: RowSelection?,
) {
    val actions = LocalPlayerActions.current
    val selected = session.id == chosenId
    val presses =
        rowPresses(
            session.id,
            selection,
            canBeSelected = session.endedAt != null,
            tap = { onOpen(session.id) },
            tapLabel = stringResource(R.string.history_show_songs),
        )
    ListRow(
        headline = session.station.name,
        supporting = line,
        summary = true,
        accent = inProgress,
        selected = selected,
        outlined = true,
        leading = { StationLogo(session.station, Modifier.size(Dimens.listRowLogo)) },
        trailing = {
            // The playing icon and the play button replace each other in place as the session
            // starts and ends.
            val playButton: @Composable () -> Unit = {
                IconButton(
                    onClick = { actions.playStation(session.station.id) },
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_play_arrow_filled),
                        contentDescription =
                            stringResource(
                                R.string.history_play_station,
                                isolated(session.station.name),
                            ),
                        tint = sessionIconColour(MaterialTheme.colorScheme, false, selected),
                    )
                }
            }
            // The playing icon sits in the play button's own room, where the button would be. The
            // word "now" in the span says the same for screen readers, so the icon is decorative.
            CrossfadeContent(inProgress, room = playButton) { playing ->
                if (playing) {
                    PlayingIcon(
                        stationId = session.station.id,
                        tint = sessionIconColour(MaterialTheme.colorScheme, true, selected),
                    )
                } else {
                    playButton()
                }
            }
        },
        onClick = presses.onClick,
        onClickLabel = presses.onClickLabel,
        onLongClick = presses.onLongClick,
        onLongClickLabel = presses.onLongClickLabel,
        ticked = presses.ticked,
    )
}

/**
 * The colour of a session's playing icon, for the session in progress, or of its play button, in
 * its group: on a highlight, the highlight's own colour, since the highlights are too dark for the
 * others at medium and high contrast (docs/design-system.md, which colour roles to use). The
 * [selected] row's highlight is the selected row's; otherwise the session in progress has the
 * playing highlight.
 */
internal fun sessionIconColour(scheme: ColorScheme, inProgress: Boolean, selected: Boolean): Color =
    when {
        selected -> scheme.onSecondaryContainer
        inProgress -> scheme.onPrimaryContainer
        else -> scheme.onSurfaceVariant
    }

/**
 * A session's second line, ending at [end] ([shownEnd]): "18:20 - 19:05 · 7 songs"; "No song info"
 * in place of the count when the station sent none; the span alone when it sent some but they were
 * cleared.
 */
private fun sessionLine(
    resources: Resources,
    formats: TimeFormats,
    session: Session,
    end: Instant?,
): String {
    val span = formats.range(session.startedAt, end)
    return when {
        !session.sentSongInfo ->
            resources.getString(
                R.string.history_span_and_songs,
                span,
                resources.getString(R.string.no_song_info),
            )
        session.songCount == 0 -> span
        else ->
            resources.getString(
                R.string.history_span_and_songs,
                span,
                formatCount(resources, R.plurals.history_songs, session.songCount),
            )
    }
}

/**
 * Every song heard, newest first, under day headings, each day a group, loaded a page at a time.
 * With [selection], press and hold selects.
 */
@Composable
internal fun TrackList(
    tracks: LazyPagingItems<Track>,
    listState: LazyListState,
    selection: RowSelection? = null,
) {
    val formats = rememberTimeFormats()
    val timeWidth = rememberTimeWidth(formats)
    val resources = LocalResources.current
    DayList(tracks, listState, Track::id, Track::playedAt, Modifier.fillMaxSize()) { track ->
        SongRow(
            track,
            formats,
            timeWidth,
            selection = selection,
            supporting =
                track.song.artist?.let {
                    resources.getString(
                        R.string.history_artist_and_station,
                        isolated(it),
                        isolated(track.stationName),
                    )
                } ?: track.stationName,
        )
    }
}

/**
 * [items], loaded a page at a time, each drawn by [row] under the day heading of [time] when it
 * starts a day, or held by a placeholder while its page loads, in [PagedRows], each day a group,
 * with [retryLabel] for its Retry at the end.
 */
@Composable
private fun <T : Any> DayList(
    items: LazyPagingItems<T>,
    listState: LazyListState,
    key: (T) -> Long,
    time: (T) -> Instant,
    modifier: Modifier,
    retryLabel: String? = null,
    row: @Composable (T) -> Unit,
) {
    val formats = rememberTimeFormats()
    PagedRows(
        items,
        listState,
        key,
        modifier,
        heading = { items.dayHeading(it, formats, time) },
        row,
        groupPlace = {
            GroupPlace.of(
                first = items.dayHeading(it, formats, time) != null,
                last =
                    endsDay(it, items.itemCount, items::peek) { item -> formats.day(time(item)) },
            )
        },
        retryLabel = retryLabel,
    )
}

/** The style of a song's time. */
private val songTimeStyle: TextStyle
    @Composable @ReadOnlyComposable get() = MaterialTheme.typography.bodyMediumEmphasized

/**
 * The width of the widest time of day [formats] writes, at the current text size: the room every
 * [SongRow] of a list gives its time, so that the titles start at one edge. A list works it out
 * once, from two texts of a time a line: the minutes of an hour, for the widest of them, since not
 * every font has figures of one width, as Burmese's; then the hours of the day at that minute.
 */
@Composable
internal fun rememberTimeWidth(formats: TimeFormats): Dp {
    val measurer = rememberTextMeasurer()
    val style = songTimeStyle
    val density = LocalDensity.current
    return remember(formats, measurer, style, density) {
        fun measured(times: List<LocalTime>) =
            measurer.measure(times.joinToString("\n") { formats.time(it) }, style)
        val minutes = measured(List(60) { LocalTime.of(0, it) }).multiParagraph
        val widest = (0 until minutes.lineCount).maxBy(minutes::getLineWidth)
        with(density) { measured(List(24) { LocalTime.of(it, widest) }).size.width.toDp() }
    }
}

/**
 * A song: the time it was heard, in a room of [timeWidth] ([rememberTimeWidth]), its title (or the
 * station's text when it could not be split), [supporting] under it, and the copy button, labelled
 * with the song. With [selection], press and hold selects it, and while selecting its tick stands
 * in place of the copy button; while it is ticked, its time is in the highlight's own colour, as
 * its title is.
 */
@Composable
internal fun SongRow(
    track: Track,
    formats: TimeFormats,
    timeWidth: Dp,
    supporting: String?,
    selection: RowSelection? = null,
) {
    val song = track.song
    val presses = rowPresses(track.id, selection, canBeSelected = true, tap = null, tapLabel = null)
    ListRow(
        headline = songTitle(song),
        supporting = supporting,
        summary = true,
        leading = {
            Box(Modifier.widthIn(min = timeWidth)) {
                Text(
                    text = formats.time(track.playedAt),
                    style = songTimeStyle,
                    color =
                        if (presses.ticked == true) MaterialTheme.colorScheme.onSecondaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        trailing = {
            CopyButton(
                text = copyText(song),
                contentDescription =
                    stringResource(R.string.history_copy_song, isolated(songTitle(song))),
            )
        },
        onClick = presses.onClick,
        onClickLabel = presses.onClickLabel,
        onLongClick = presses.onLongClick,
        onLongClickLabel = presses.onLongClickLabel,
        ticked = presses.ticked,
    )
}

/**
 * The day heading over the item at [index]: "Today", "Yesterday" or a date, when it is the first
 * item or the one before it, when loaded, is from another day; otherwise null. It looks only at the
 * two items, so headings never need more of the list than is loaded.
 */
private fun <T : Any> LazyPagingItems<T>.dayHeading(
    index: Int,
    formats: TimeFormats,
    time: (T) -> Instant,
): String? {
    val item = peek(index) ?: return null
    val day = formats.day(time(item))
    if (index == 0) return day
    val before = peek(index - 1) ?: return null
    return day.takeIf { it != formats.day(time(before)) }
}

/**
 * Whether the item at [index] of [count] is the last of its [day], and so of its group: the last
 * item, or one whose next item, when loaded, is from another day. It looks only at the two items,
 * through [peek], which for a paged list loads nothing, so a row whose next row is not loaded yet
 * counts as not the last; when that row loads, only its corners change, as an item is as tall at
 * every place.
 */
internal fun <T : Any> endsDay(
    index: Int,
    count: Int,
    peek: (Int) -> T?,
    day: (T) -> String,
): Boolean {
    val item = peek(index) ?: return false
    if (index == count - 1) return true
    val next = peek(index + 1) ?: return false
    return day(next) != day(item)
}

/**
 * Holds a row's place while its page loads: a row with one empty line of each text and an empty,
 * disabled icon button, as large as the row's own, so it is as tall as a row with one line of each
 * at the current text size and density. It shows nothing, and screen readers pass over it.
 */
@Composable
internal fun RowPlaceholder() {
    ListRow(
        headline = "",
        supporting = "",
        trailing = {
            IconButton(onClick = {}, shapes = IconButtonDefaults.shapes(), enabled = false) {}
        },
        modifier = Modifier.clearAndSetSemantics {},
    )
}

package com.celsoazevedo.radiohz.ui.history

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.LazyPagingItems
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Session
import com.celsoazevedo.radiohz.data.model.Track
import com.celsoazevedo.radiohz.ui.components.ErrorState
import com.celsoazevedo.radiohz.ui.components.GroupPlace
import com.celsoazevedo.radiohz.ui.components.ListStateContent
import com.celsoazevedo.radiohz.ui.components.LoadingState
import com.celsoazevedo.radiohz.ui.components.LocalPageEnd
import com.celsoazevedo.radiohz.ui.components.LocalPlayerActions
import com.celsoazevedo.radiohz.ui.components.LocalWindowLayout
import com.celsoazevedo.radiohz.ui.components.StationLogo
import com.celsoazevedo.radiohz.ui.components.SubPage
import com.celsoazevedo.radiohz.ui.components.collectAsLazyPagingItemsWhileStarted
import com.celsoazevedo.radiohz.ui.components.listState
import com.celsoazevedo.radiohz.ui.components.withoutBottom
import com.celsoazevedo.radiohz.ui.format.rememberTimeFormats
import com.celsoazevedo.radiohz.ui.navigation.ClosePage
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.FadeThroughContent
import com.celsoazevedo.radiohz.ui.theme.startEdge

/**
 * A listening session's songs on their own page (compact and medium windows), under a header titled
 * History with Back. When the session no longer exists, as after Delete history, the page closes.
 */
@Composable
fun SessionScreen(model: SessionViewModel, navigator: Navigator) {
    val state by model.state.collectAsStateWithLifecycle()
    val tracks = model.tracks.collectAsLazyPagingItemsWhileStarted()
    if (state == SessionState.Gone) ClosePage(navigator::back)
    SubPage(
        Destination.Session(model.sessionId),
        stringResource(R.string.tab_history),
        navigator::back,
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding.withoutBottom()).consumeWindowInsets(padding),
        ) {
            // Beside a rail the header starts level with what stands beside the page
            // (docs/design-system.md, the shared lines).
            val top = if (LocalWindowLayout.current.rail) 0.dp else 8.dp
            SessionDetail(state, tracks, model::retry, top = top)
        }
    }
}

/**
 * A session's detail, on its own page or beside the list: the station's logo and name, the day and
 * span, Listen, which plays the station, then the session's songs, newest first, each with the time
 * it was heard, its title, its artist and a copy button. Nothing shows for a session that no longer
 * exists. One state replaces another in place, by fade-through. Beside the list, whose own Retry
 * can show at the same time, [retryLabel] is what screen readers read for its Retry; without
 * [tracks], as while it gives way to another session's, it shows its header alone. [top] is the
 * space over the header. [isNext] tells the list's session in progress from the others of its
 * station ([shownEnd]); a session's own page, with no list, takes its session for it.
 */
@Composable
internal fun SessionDetail(
    state: SessionState,
    tracks: LazyPagingItems<Track>?,
    onRetry: () -> Unit,
    retryLabel: String? = null,
    top: Dp = 8.dp,
    isNext: (Session) -> Boolean = { true },
) {
    // One state replaces another in place, by kind, as a list's states do (ListStateContent): the
    // session read again, as when a song is heard, is not a new state. The loading indicator goes
    // at once, so that a quick read never shows it longer than the read takes.
    FadeThroughContent(
        state,
        Modifier.fillMaxSize(),
        contentKey = { it::class },
        hideLeaving = false,
        goesAtOnce = { it == SessionState.Loading },
    ) { shown ->
        when (shown) {
            SessionState.Loading -> LoadingState(Modifier.fillMaxSize())
            SessionState.Error ->
                ErrorState(
                    stringResource(R.string.history_listening_error),
                    onRetry,
                    Modifier.fillMaxSize(),
                    retryLabel,
                )
            SessionState.Gone -> Unit
            is SessionState.Showing -> SessionSongs(shown.session, tracks, retryLabel, top, isNext)
        }
    }
}

/** The station's logo and name, the day and span, then Listen. */
@Composable
private fun SessionHeader(session: Session, top: Dp, isNext: (Session) -> Boolean) {
    val formats = rememberTimeFormats()
    val actions = LocalPlayerActions.current
    Column(Modifier.padding(start = Dimens.pageMargin, end = Dimens.pageMargin, top = top)) {
        // The station and the day and span read as one item, the heading of the songs under it.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.semantics(mergeDescendants = true) { heading() },
        ) {
            StationLogo(session.station, Modifier.size(48.dp))
            Spacer(Modifier.width(Dimens.rowGap))
            Column(Modifier.weight(1f)) {
                Text(
                    text = session.station.name,
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = startEdge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = formats.dayAndRange(session.startedAt, shownEnd(session, isNext)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        // Under the name rather than beside it, so that it fits however narrow the pane is.
        FilledTonalButton(
            onClick = { actions.playStation(session.station.id) },
            shapes = ButtonDefaults.shapes(),
            contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
            modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
        ) {
            Icon(
                painterResource(R.drawable.ic_play_arrow_filled),
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.IconSize),
            )
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(stringResource(R.string.history_listen))
        }
    }
}

/**
 * The session's header, then its songs, one group, loaded a page at a time, in their list states.
 * Each song's place in the group comes from its index and the number of songs alone. On short
 * windows the header scrolls with the songs, as the first item of their list, so that the songs can
 * be reached however little height the window leaves; elsewhere it stays above them.
 */
@Composable
private fun SessionSongs(
    session: Session,
    tracks: LazyPagingItems<Track>?,
    retryLabel: String?,
    top: Dp,
    isNext: (Session) -> Boolean,
) {
    if (tracks == null) return SessionHeader(session, top, isNext)
    val formats = rememberTimeFormats()
    val timeWidth = rememberTimeWidth(formats)
    val songs = tracks.listState
    val short = LocalWindowLayout.current.short
    val headerInList = short && songs is ListState.Showing
    // On short windows the songs' other states scroll with the header above them.
    val scroll =
        if (short && !headerInList)
            Modifier.verticalScroll(rememberScrollState()).padding(bottom = LocalPageEnd.current)
        else Modifier
    // Songs that give way to another state fade out in this column as it scrolls, where a list
    // needs
    // a height of its own.
    val window = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    Column(Modifier.fillMaxSize().then(scroll)) {
        if (!headerInList) SessionHeader(session, top, isNext)
        ListStateContent(
            state = songs,
            emptyText =
                stringResource(
                    if (session.sentSongInfo) R.string.history_session_no_songs
                    else R.string.no_song_info,
                ),
            errorText = stringResource(R.string.history_listening_error),
            onRetry = tracks::retry,
            modifier = Modifier.fillMaxSize(),
            retryLabel = retryLabel,
        ) { items ->
            PagedRows(
                items,
                rememberLazyListState(),
                Track::id,
                Modifier.heightIn(max = window).fillMaxSize(),
                row = { SongRow(it, formats, timeWidth, supporting = it.song.artist) },
                header = if (headerInList) ({ SessionHeader(session, top, isNext) }) else null,
                groupPlace = { GroupPlace.of(it, items.itemCount) },
                retryLabel = retryLabel,
            )
        }
    }
}

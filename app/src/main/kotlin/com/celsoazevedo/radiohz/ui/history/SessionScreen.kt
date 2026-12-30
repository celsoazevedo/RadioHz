package com.celsoazevedo.radiohz.ui.history

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.LazyPagingItems
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Session
import com.celsoazevedo.radiohz.data.model.Track
import com.celsoazevedo.radiohz.ui.components.ErrorState
import com.celsoazevedo.radiohz.ui.components.ListStateContent
import com.celsoazevedo.radiohz.ui.components.LoadingState
import com.celsoazevedo.radiohz.ui.components.LocalPlayerActions
import com.celsoazevedo.radiohz.ui.components.LocalWindowLayout
import com.celsoazevedo.radiohz.ui.components.StationLogo
import com.celsoazevedo.radiohz.ui.components.SubPage
import com.celsoazevedo.radiohz.ui.components.collectAsLazyPagingItemsWhileStarted
import com.celsoazevedo.radiohz.ui.components.listState
import com.celsoazevedo.radiohz.ui.format.rememberTimeFormats
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.FadeThroughContent

/**
 * A listening session's songs on their own page (compact and medium windows), under a header titled
 * History with Back. When the session no longer exists, as after Delete history, the page closes.
 */
@Composable
fun SessionScreen(model: SessionViewModel, navigator: Navigator) {
    val state by model.state.collectAsStateWithLifecycle()
    val tracks = model.tracks.collectAsLazyPagingItemsWhileStarted()
    if (state == SessionState.Gone) LaunchedEffect(Unit) { navigator.back() }
    SubPage(
        Destination.Session(model.sessionId),
        stringResource(R.string.tab_history),
        navigator::back,
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
            SessionDetail(state, tracks, model::retry)
        }
    }
}

/**
 * A session's detail, on its own page or beside the list: the station's logo and name, the day and
 * span, Listen, which plays the station, then the session's songs, newest first, each with the time
 * it was heard, its title, its artist and a copy button. Nothing shows for a session that no longer
 * exists. One state replaces another in place, by fade-through. Beside the list, whose own Retry
 * can show at the same time, [retryLabel] is what screen readers read for its Retry; without
 * [tracks], as while it gives way to another session's, it shows its header alone.
 */
@Composable
internal fun SessionDetail(
    state: SessionState,
    tracks: LazyPagingItems<Track>?,
    onRetry: () -> Unit,
    retryLabel: String? = null,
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
            is SessionState.Showing -> SessionSongs(shown.session, tracks, retryLabel)
        }
    }
}

/** The station's logo and name, the day and span, then Listen. */
@Composable
private fun SessionHeader(session: Session) {
    val formats = rememberTimeFormats()
    val actions = LocalPlayerActions.current
    Column(Modifier.padding(start = Dimens.pageMargin, end = Dimens.pageMargin, top = 8.dp)) {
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
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = formats.dayAndRange(session.startedAt, session.endedAt),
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
 * The session's header, then its songs, loaded a page at a time, in their list states. On short
 * windows the header scrolls with the songs, as the first item of their list, so that the songs can
 * be reached however little height the window leaves; elsewhere it stays above them.
 */
@Composable
private fun SessionSongs(session: Session, tracks: LazyPagingItems<Track>?, retryLabel: String?) {
    if (tracks == null) return SessionHeader(session)
    val formats = rememberTimeFormats()
    val timeWidth = rememberTimeWidth(formats)
    val songs = tracks.listState
    val short = LocalWindowLayout.current.short
    val headerInList = short && songs is ListState.Showing
    // On short windows the songs' other states scroll with the header above them.
    val scroll =
        if (short && !headerInList) Modifier.verticalScroll(rememberScrollState()) else Modifier
    Column(Modifier.fillMaxSize().then(scroll)) {
        if (!headerInList) SessionHeader(session)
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
                Modifier.fillMaxSize(),
                row = { SongRow(it, formats, timeWidth, supporting = it.song.artist) },
                header = if (headerInList) ({ SessionHeader(session) }) else null,
                retryLabel = retryLabel,
            )
        }
    }
}

package com.celsoazevedo.radiohz.ui.history

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.LazyPagingItems
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Session
import com.celsoazevedo.radiohz.ui.components.ConfirmDialog
import com.celsoazevedo.radiohz.ui.components.DeleteHistoryDialogs
import com.celsoazevedo.radiohz.ui.components.DeleteHistoryViewModel
import com.celsoazevedo.radiohz.ui.components.ListStateContent
import com.celsoazevedo.radiohz.ui.components.LocalSelectionHost
import com.celsoazevedo.radiohz.ui.components.LocalWindowLayout
import com.celsoazevedo.radiohz.ui.components.PageHeader
import com.celsoazevedo.radiohz.ui.components.PageTabs
import com.celsoazevedo.radiohz.ui.components.RemovableChip
import com.celsoazevedo.radiohz.ui.components.Selection
import com.celsoazevedo.radiohz.ui.components.SelectionHost
import com.celsoazevedo.radiohz.ui.components.SnackbarMessage
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.WithPageEnd
import com.celsoazevedo.radiohz.ui.components.collectAsLazyPagingItemsWhileStarted
import com.celsoazevedo.radiohz.ui.components.listState
import com.celsoazevedo.radiohz.ui.components.retryNamed
import com.celsoazevedo.radiohz.ui.components.withoutBottom
import com.celsoazevedo.radiohz.ui.format.formatCount
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.HistoryTab
import com.celsoazevedo.radiohz.ui.navigation.LocalFeatures
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.navigation.PageBackHandler
import com.celsoazevedo.radiohz.ui.navigation.Tab
import com.celsoazevedo.radiohz.ui.navigation.TabReselectHandler
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.FadeThroughContent
import com.celsoazevedo.radiohz.ui.theme.Motion
import com.celsoazevedo.radiohz.ui.theme.rememberLastNonNull
import kotlin.math.abs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch

/**
 * The History page (docs/features/history.md): the title with the app menu, the Listening, Tracks
 * and Recordings tabs, opening on [initialTab], and the tabs' contents side by side in a pager, so
 * that a sideways swipe on the content moves to the next or previous tab, as a tap on a tab does.
 * Which tab is shown is the page's own saved state, the pager's, so Back leaves the page rather
 * than stepping through tabs. Each value of [reopened], the page asked for again, shows
 * [initialTab] and the station filter the page was opened with again. [recordings] is the
 * Recordings tab's content, which the Recordings feature draws.
 *
 * Only the tabs the History and Recording switches leave are there ([LocalFeatures]): a tab that
 * goes or comes leaves the one shown in place, if it stays, and otherwise the nearest that stays
 * shows; a hidden [initialTab] opens the first. With Recordings alone the page is titled
 * "Recordings" and has no tabs.
 *
 * On compact and medium windows a session's songs open on their own page; on expanded windows they
 * show beside the sessions. Each tab keeps its state, its scroll position included, while another
 * tab is shown. The History tab tapped while the page shows scrolls the tab shown to its top.
 */
@Composable
fun HistoryScreen(
    model: HistoryViewModel,
    deleteHistory: DeleteHistoryViewModel,
    navigator: Navigator,
    initialTab: HistoryTab,
    recordings: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    reopened: Flow<Unit> = emptyFlow(),
) {
    val state by model.state.collectAsStateWithLifecycle()
    val features = LocalFeatures.current
    val tabs = features.historyTabs
    // With both switches off the frame takes the page away; until then it shows nothing.
    if (tabs.isEmpty()) return
    // The tabs as the pager has them: its page count, its keys and its pages all read them here, so
    // that they agree in every frame. The pager is composed in the Scaffold's content, after this,
    // so tabs it captured there could still be the old ones while its page count is the new.
    val pagerTabs = remember { mutableStateOf(tabs) }
    // From the pager's tabs, so that the reopening below, which keeps the first composition's
    // function, finds the tab among the tabs as they are when it is reopened.
    fun pageOf(tab: HistoryTab) = pagerTabs.value.indexOf(tab).coerceAtLeast(0)
    val pager = rememberPagerState(initialPage = pageOf(initialTab)) { pagerTabs.value.size }
    // A tab switched on or off leaves the tab shown in place, if it stays, and otherwise shows the
    // nearest that stays, before the pager is next laid out.
    SideEffect {
        val before = pagerTabs.value
        if (before != tabs) {
            val shown = before[pager.currentPage.coerceIn(before.indices)]
            pagerTabs.value = tabs
            pager.requestScrollToPage(
                tabs.indices.minBy { abs(tabs[it].ordinal - shown.ordinal) },
            )
        }
    }
    // The Recordings tab, another feature's, puts its selection here for the header.
    val selectionHost = remember { SelectionHost() }
    val tab = tabs[pager.currentPage.coerceIn(tabs.indices)]
    // The tab whose selected items Delete is asking about, kept through a rotation.
    var deleting by rememberSaveable { mutableStateOf<HistoryTab?>(null) }
    val deleteLabel = stringResource(R.string.delete)
    val selection =
        when (tab) {
            HistoryTab.Listening ->
                state.selectedSessions
                    .takeIf { it.isNotEmpty() }
                    ?.let {
                        Selection(
                            it.size,
                            model::endSelection,
                            model::selectAllSessions,
                            deleteLabel,
                        ) {
                            deleting = HistoryTab.Listening
                        }
                    }
            HistoryTab.Tracks ->
                state.selectedTracks
                    .takeIf { it.isNotEmpty() }
                    ?.let {
                        Selection(
                            it.size,
                            model::endSelection,
                            model::selectAllTracks,
                            deleteLabel,
                        ) {
                            deleting = HistoryTab.Tracks
                        }
                    }
            HistoryTab.Recordings -> selectionHost.selection
        }
    SnackbarMessage(state.message, model::messageShown)
    // Back ends the selection, before it can leave the page.
    PageBackHandler(enabled = selection != null) { selection?.onClose?.invoke() }
    DeleteHistoryDialogs(deleteHistory)
    DeleteSelectedQuestion(deleting, state, model) { deleting = null }
    // At once, with no slide from the tab shown, as the page opens on its tab.
    LaunchedEffect(reopened) {
        reopened.collect {
            model.filterAsOpened()
            pager.scrollToPage(pageOf(initialTab))
        }
    }
    val scope = rememberCoroutineScope()
    // Each tab's saved state while its content is not composed, and after the process ends.
    val tabStates = rememberSaveableStateHolder()
    val listening = rememberLazyListState()
    val tracks = rememberLazyListState()
    val stationTracks = rememberLazyListState()
    // The History tab tapped while the page shows: the tab shown scrolls to its top, and stays.
    // Recordings, another feature's content, scrolls its own list (RecordingsScreen).
    TabReselectHandler(Tab.History) {
        when (tab) {
            HistoryTab.Listening -> Motion.scrollToTop(listening)
            HistoryTab.Tracks -> Motion.scrollToTop(if (state.filtered) stationTracks else tracks)
            HistoryTab.Recordings -> Unit
        }
    }
    val titles = tabs.map {
        stringResource(
            when (it) {
                HistoryTab.Listening -> R.string.history_tab_listening
                HistoryTab.Tracks -> R.string.history_tab_tracks
                HistoryTab.Recordings -> R.string.history_tab_recordings
            },
        )
    }
    // Transparent, so the frame's background shows, as on every page.
    Scaffold(
        modifier = modifier,
        containerColor = Color.Transparent,
        topBar = {
            PageHeader(stringResource(features.label(Tab.History)), selection = selection) {
                IconButton(onClick = deleteHistory::open, shapes = IconButtonDefaults.shapes()) {
                    Icon(
                        painterResource(R.drawable.ic_delete),
                        stringResource(R.string.delete_history),
                    )
                }
            }
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding.withoutBottom()).consumeWindowInsets(padding),
        ) {
            if (tabs.size > 1) {
                PageTabs(
                    titles,
                    selected = pager.currentPage,
                    onSelect = {
                        // Selecting is per tab: another tab ends it.
                        if (it != pager.currentPage) selection?.onClose?.invoke()
                        scope.launch { pager.animateScrollToPage(it) }
                    },
                    // Beside a rail as wide as the cards under them; on a phone, edge to edge.
                    modifier =
                        if (LocalWindowLayout.current.rail)
                            Modifier.padding(horizontal = Dimens.pageMargin)
                        else Modifier,
                    position = { pager.currentPage + pager.currentPageOffsetFraction },
                )
            }
            // While a tab is selecting, a swipe does not change tab: the tabs do, ending it.
            HorizontalPager(
                pager,
                Modifier.weight(1f),
                userScrollEnabled = selection == null,
                // By tab, so that a tab's page keeps its content as the tabs around it change.
                key = { pagerTabs.value[it].name },
            ) { page ->
                // A tab's content is composed only while it is on screen: the pager also composes
                // the page beyond the one swiped to, ahead of time, which would read its lists and
                // start its work unseen, and would leave it for screen readers and the keyboard.
                val shown by
                    remember(page) {
                        derivedStateOf {
                            page == pager.currentPage ||
                                pager.layoutInfo.visiblePagesInfo.any { it.index == page }
                        }
                    }
                if (shown) {
                    CompositionLocalProvider(LocalSelectionHost provides selectionHost) {
                        WithPageEnd(padding) {
                            // Saved by tab, not by page, as the pages follow the switches.
                            val pageTab = pagerTabs.value[page]
                            tabStates.SaveableStateProvider(pageTab.name) {
                                when (pageTab) {
                                    HistoryTab.Listening ->
                                        ListeningTab(model, state, navigator, listening)
                                    HistoryTab.Tracks ->
                                        TracksTab(model, state, tracks, stationTracks)
                                    HistoryTab.Recordings -> recordings()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Listening: the sessions, and beside them on expanded windows the chosen session's songs. */
@Composable
private fun ListeningTab(
    model: HistoryViewModel,
    state: HistoryState,
    navigator: Navigator,
    listState: LazyListState,
) {
    val sessions = model.sessions.collectAsLazyPagingItemsWhileStarted()
    val expanded = LocalWindowLayout.current.width == WidthClass.Expanded
    // Beside the songs, on expanded windows, the list's Retry and theirs can show at once.
    val retryLabel = retryNamed(stringResource(R.string.history_tab_listening))
    if (state.selectedSessions.isNotEmpty()) {
        LeaveOutSessionWithSound(sessions, state.selectedSessions, model::leaveOutSession)
    }
    ListStateContent(
        state = sessions.listState,
        emptyText = stringResource(R.string.history_listening_empty),
        errorText = stringResource(R.string.history_listening_error),
        onRetry = sessions::retry,
        modifier = Modifier.fillMaxSize(),
        retryLabel = retryLabel,
    ) { items ->
        val selection =
            RowSelection(
                state.selectedSessions.takeIf { it.isNotEmpty() },
                model::selectSession,
                model::toggleSession,
            )
        if (expanded) {
            ListAndDetail(model, state, items, listState, selection, retryLabel)
        } else {
            SessionList(
                items,
                listState,
                chosenId = null,
                onOpen = { navigator.navigate(Destination.Session(it)) },
                selection = selection,
                retryLabel = retryLabel,
            )
        }
    }
}

/**
 * Takes a session [selected] while its sound had stopped out of the selection, by [leaveOut], once
 * its sound is back, as its row then has no tick to leave it out by. It is looked for among the
 * rows loaded; far down the list, where it is not, Delete keeps it all the same.
 */
@Composable
private fun LeaveOutSessionWithSound(
    sessions: LazyPagingItems<Session>,
    selected: Set<Long>,
    leaveOut: (Long) -> Unit,
) {
    val withSound = sessions.itemSnapshotList.items.find { it.endedAt == null }?.id ?: return
    if (withSound in selected) SideEffect { leaveOut(withSound) }
}

/**
 * The sessions beside the chosen session's songs (expanded windows). Until one is chosen, or when
 * the chosen one no longer exists, the newest is chosen. [retryLabel] names the sessions' Retry
 * apart from the songs'.
 */
@Composable
private fun ListAndDetail(
    model: HistoryViewModel,
    state: HistoryState,
    sessions: LazyPagingItems<Session>,
    listState: LazyListState,
    selection: RowSelection,
    retryLabel: String,
) {
    val needsChoice = state.chosenId == null || state.chosen == SessionState.Gone
    // The newest is the first row. After a refresh deep in a long list it is a placeholder, not
    // loaded; reading it with get, unlike peek, has the list load it, and only when it is needed.
    val newest = if (needsChoice && sessions.itemCount > 0) sessions[0]?.id else null
    LaunchedEffect(needsChoice, newest) {
        if (needsChoice && newest != null) model.choose(newest)
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val listWidth = minOf(ListPaneWidth, maxWidth / 2)
        Row(Modifier.fillMaxSize()) {
            SessionList(
                sessions,
                listState,
                // The newest is highlighted with the first rows, as it is about to be chosen.
                chosenId = if (needsChoice) newest else state.chosenId,
                onOpen = model::choose,
                modifier = Modifier.width(listWidth).fillMaxHeight(),
                selection = selection,
                retryLabel = retryLabel,
            )
            VerticalDivider()
            val tracks = model.chosenTracks.collectAsLazyPagingItemsWhileStarted()
            // Another session's songs replace the chosen one's in place, each with a list position
            // of its own.
            FadeThroughContent(
                state.chosenId to state.chosen,
                Modifier.weight(1f).fillMaxHeight().testTag(SONGS_BESIDE),
                contentKey = { (id, _) -> id },
            ) { (id, chosen) ->
                if (id != null && chosen != null) {
                    SessionDetail(
                        chosen,
                        // What leaves shows its header alone: the songs read now are those of the
                        // session that replaces it.
                        tracks.takeIf { id == state.chosenId },
                        model::retryChosen,
                        retryLabel = stringResource(R.string.history_retry_beside),
                        isNext = sessions::isNextOfItsStation,
                    )
                }
            }
        }
    }
}

/** The test tag of the chosen session's songs beside the list. */
internal const val SONGS_BESIDE = "songs_beside"

/** The widest the sessions list grows beside a session's songs. */
private val ListPaneWidth = 360.dp

/**
 * Tracks: every song heard, or with a filter only those heard on one station, which a chip under
 * the tabs names; clearing it shows every song again, from the top. The two are lists of their own,
 * each with its place in [listState] and [stationListState]: one list whose rows changed would keep
 * a song of the station in place, away from the top.
 */
@Composable
private fun TracksTab(
    model: HistoryViewModel,
    state: HistoryState,
    listState: LazyListState,
    stationListState: LazyListState,
) {
    // Every song is read while the filter is set too, so that it shows at once when it is cleared.
    val every = model.tracks.collectAsLazyPagingItemsWhileStarted()
    val ofStation = model.stationTracks.collectAsLazyPagingItemsWhileStarted()
    Column(Modifier.fillMaxSize()) {
        val station = state.filterStation?.takeIf { state.filtered }
        // The chip names the station while it closes, after the filter is cleared.
        val name = rememberLastNonNull(station?.name)
        // The chip opens its room once the station is read, and closes it when the filter is
        // cleared, the songs under it moving with its edge.
        AnimatedVisibility(station != null, enter = Motion.expand, exit = Motion.collapse) {
            if (name != null) {
                RemovableChip(
                    label = name,
                    onRemove = model::clearFilter,
                    modifier = Modifier.padding(horizontal = Dimens.pageMargin, vertical = 4.dp),
                )
            }
        }
        // Every song replaces the station's in place when the filter is cleared: a list of its
        // own for each, read by screen readers with its own number of rows.
        FadeThroughContent(state.filtered, Modifier.weight(1f).fillMaxSize()) { filtered ->
            val tracks = if (filtered) ofStation else every
            ListStateContent(
                state = tracks.listState,
                emptyText =
                    stringResource(
                        if (filtered) R.string.history_tracks_empty_station
                        else R.string.history_tracks_empty,
                    ),
                errorText = stringResource(R.string.history_tracks_error),
                onRetry = tracks::retry,
                modifier = Modifier.fillMaxSize(),
            ) { items ->
                TrackList(
                    items,
                    if (filtered) stationListState else listState,
                    RowSelection(
                        state.selectedTracks.takeIf { it.isNotEmpty() },
                        model::selectTrack,
                        model::toggleTrack,
                    ),
                )
            }
        }
    }
}

/**
 * The question before the items selected in [tab], Listening or Tracks, are deleted: "Delete 3
 * items from listening history?" or "Delete 3 songs?", "They will be deleted from this device. This
 * cannot be undone.", Cancel and Delete. [onDone] closes it. When nothing is selected there, as
 * after Android ended the app, which does not keep a selection, it shows nothing and closes, so
 * that a selection made later is not asked about.
 */
@Composable
private fun DeleteSelectedQuestion(
    tab: HistoryTab?,
    state: HistoryState,
    model: HistoryViewModel,
    onDone: () -> Unit,
) {
    val count =
        when (tab) {
            HistoryTab.Listening -> state.selectedSessions.size
            HistoryTab.Tracks -> state.selectedTracks.size
            else -> 0
        }
    if (count == 0) {
        if (tab != null) SideEffect(onDone)
        return
    }
    val resources = LocalResources.current
    ConfirmDialog(
        title =
            formatCount(
                resources,
                if (tab == HistoryTab.Listening) R.plurals.history_delete_sessions_title
                else R.plurals.history_delete_tracks_title,
                count,
            ),
        text = pluralStringResource(R.plurals.history_delete_selected_text, count),
        confirmLabel = stringResource(R.string.delete),
        onConfirm = {
            onDone()
            if (tab == HistoryTab.Listening) model.deleteSelectedSessions()
            else model.deleteSelectedTracks()
        },
        onDismiss = onDone,
    )
}

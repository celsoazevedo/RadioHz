package com.celsoazevedo.radiohz.ui.recordings

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.playback.RecordingStorage
import com.celsoazevedo.radiohz.playback.recording.RECORDINGS_FOLDER
import com.celsoazevedo.radiohz.ui.components.ConfirmDialog
import com.celsoazevedo.radiohz.ui.components.FilledPlayPauseButton
import com.celsoazevedo.radiohz.ui.components.GroupHeader
import com.celsoazevedo.radiohz.ui.components.GroupItem
import com.celsoazevedo.radiohz.ui.components.GroupPlace
import com.celsoazevedo.radiohz.ui.components.ListRow
import com.celsoazevedo.radiohz.ui.components.ListStateContent
import com.celsoazevedo.radiohz.ui.components.LocalPageEnd
import com.celsoazevedo.radiohz.ui.components.LocalPlayerActions
import com.celsoazevedo.radiohz.ui.components.LocalSnackbarHostState
import com.celsoazevedo.radiohz.ui.components.LocalWindowLayout
import com.celsoazevedo.radiohz.ui.components.MenuEntry
import com.celsoazevedo.radiohz.ui.components.MoreOptionsButton
import com.celsoazevedo.radiohz.ui.components.PlayerButtonSizes
import com.celsoazevedo.radiohz.ui.components.RECORDING_SKIP
import com.celsoazevedo.radiohz.ui.components.RecordedSoFar
import com.celsoazevedo.radiohz.ui.components.RecordingPosition
import com.celsoazevedo.radiohz.ui.components.Selection
import com.celsoazevedo.radiohz.ui.components.ShowSelection
import com.celsoazevedo.radiohz.ui.components.SkipButton
import com.celsoazevedo.radiohz.ui.components.SnackbarMessage
import com.celsoazevedo.radiohz.ui.components.StationLogo
import com.celsoazevedo.radiohz.ui.components.TotalCard
import com.celsoazevedo.radiohz.ui.components.startOtherApp
import com.celsoazevedo.radiohz.ui.format.TimeFormats
import com.celsoazevedo.radiohz.ui.format.formatClock
import com.celsoazevedo.radiohz.ui.format.formatCount
import com.celsoazevedo.radiohz.ui.format.formatSize
import com.celsoazevedo.radiohz.ui.format.isolated
import com.celsoazevedo.radiohz.ui.format.rememberTimeFormats
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.navigation.Tab
import com.celsoazevedo.radiohz.ui.navigation.TabReselectHandler
import com.celsoazevedo.radiohz.ui.theme.DISABLED_ALPHA
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.FadeThroughContent
import com.celsoazevedo.radiohz.ui.theme.Motion
import com.celsoazevedo.radiohz.ui.theme.movesInTheList
import com.celsoazevedo.radiohz.ui.theme.startEdge
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The inline player's buttons: the player's shapes at the least side that keeps a 48 dp touch
 * target, which leaves Play or Pause about 121 by 68 dp.
 */
private val InlineButtons = PlayerButtonSizes(side = 48.dp)

/**
 * The Recordings tab's content: the list in its states, with the total card, the recording in
 * progress and the saved recordings, one of which may be open in the inline player. Which recording
 * is open, and which one Delete is asking about, are kept with the screen's saved state. A
 * recording's menu opens its details with [navigator].
 */
@Composable
internal fun RecordingsScreen(model: RecordingsViewModel, navigator: Navigator) {
    val state by model.state.collectAsStateWithLifecycle()
    // The place may be changed, or an SD card or a USB drive put in or taken out, while the tab is
    // not in front.
    LifecycleEventEffect(Lifecycle.Event.ON_START) { model.readStorage() }
    SnackbarMessage(state.message, model::messageShown)
    var openId by rememberSaveable { mutableStateOf<Long?>(null) }
    // The recording whose player is closing as another opens, until its room has closed.
    var closingId by remember { mutableStateOf<Long?>(null) }
    var deletingId by rememberSaveable { mutableStateOf<Long?>(null) }
    // Whether Delete is asking about the recordings selected, kept through a rotation.
    var deletingSelected by rememberSaveable { mutableStateOf(false) }
    val formats = rememberTimeFormats()
    val list = state.list
    // History's header shows the selection bar, the tab being another feature's.
    val deleteLabel = stringResource(R.string.recordings_delete)
    ShowSelection(
        state.selected
            .takeIf { it.isNotEmpty() }
            ?.let {
                Selection(
                    it.size,
                    model::endSelection,
                    model::selectAll,
                    deleteLabel,
                ) {
                    deletingSelected = true
                }
            },
    )
    ListStateContent(
        state = list,
        emptyText = stringResource(R.string.recordings_empty),
        emptyDetail = stringResource(R.string.recordings_empty_detail),
        errorText = stringResource(R.string.recordings_error),
        onRetry = model::retry,
        modifier = Modifier.fillMaxSize(),
    ) { recordings ->
        Recordings(
            recordings = recordings,
            state = state,
            model = model,
            formats = formats,
            openId = openId,
            closingId = closingId,
            onOpen = {
                closingId = openId?.takeIf { open -> it != null && open != it }
                openId = it
            },
            onClosed = { closingId = null },
            onDetails = { navigator.navigate(Destination.RecordingDetails(it)) },
            onDelete = { deletingId = it },
            onSelect = {
                // The player closes, so that every saved recording is a row with its tick.
                openId = null
                closingId = null
                model.select(it)
            },
        )
    }
    if (deletingSelected && state.selected.isNotEmpty()) {
        val count = state.selected.size
        ConfirmDialog(
            title =
                formatCount(
                    LocalResources.current,
                    R.plurals.recordings_delete_selected_title,
                    count,
                ),
            text = pluralStringResource(R.plurals.recordings_delete_selected_text, count),
            confirmLabel = stringResource(R.string.recordings_delete),
            onConfirm = {
                deletingSelected = false
                model.deleteSelected()
            },
            onDismiss = { deletingSelected = false },
        )
    } else if (deletingSelected) {
        // Nothing left to ask about, as after Android ended the app, which keeps no selection.
        SideEffect { deletingSelected = false }
    }
    val deleting = (list as? ListState.Showing)?.items?.saved?.find { it.id == deletingId }
    if (deleting != null) {
        val (name, time) = deleting.labelParts(formats)
        ConfirmDialog(
            title = stringResource(R.string.recordings_delete_title),
            text = stringResource(R.string.recordings_delete_text, name, time),
            confirmLabel = stringResource(R.string.recordings_delete),
            onConfirm = {
                deletingId = null
                model.delete(deleting.id)
            },
            onDismiss = { deletingId = null },
        )
    }
}

/**
 * The list: the total card, the recording in progress, then "Saved" and the saved recordings, in
 * one group, their times shown in [formats]. The one open in the inline player is [openId], which
 * opens inside its item; [onOpen] opens another, or with null closes it. While another opens, the
 * one closing is [closingId], until its room has closed, which [onClosed] tells. On a window with
 * the Now playing pane, the pane is the player: no row opens one, a tap plays or pauses its
 * recording, and the one playing is marked as playing. A recording's menu opens its details with
 * [onDetails] and asks before deleting it with [onDelete].
 */
@Composable
private fun Recordings(
    recordings: RecordingsList,
    state: RecordingsState,
    model: RecordingsViewModel,
    formats: TimeFormats,
    openId: Long?,
    closingId: Long?,
    onOpen: (Long?) -> Unit,
    onClosed: () -> Unit,
    onDetails: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onSelect: (Long) -> Unit,
) {
    val context = LocalContext.current
    val selecting = state.selected.isNotEmpty()
    val pane = LocalWindowLayout.current.pane
    val actions = LocalPlayerActions.current
    // The third tab tapped while History shows this tab, alone or among the others: back to the
    // top. Composed only while History shows it (HistoryScreen).
    val list = rememberLazyListState()
    TabReselectHandler(Tab.History) { Motion.scrollToTop(list) }
    LazyColumn(
        Modifier.fillMaxSize(),
        state = list,
        contentPadding = PaddingValues(bottom = LocalPageEnd.current + Dimens.groupsEnd),
    ) {
        item(key = "total", contentType = "total") {
            Total(recordings, model.recorded, movesInTheList())
        }
        recordings.inProgress?.let { recording ->
            item(key = "in progress", contentType = "in progress") {
                InProgress(recording, model.recorded, actions::stopRecording, movesInTheList())
            }
        }
        if (recordings.saved.isNotEmpty()) {
            item(key = "saved", contentType = "heading") {
                GroupHeader(
                    stringResource(R.string.recordings_saved),
                    movesInTheList(),
                    overGroup = true,
                )
            }
        }
        itemsIndexed(recordings.saved, key = { _, it -> it.id }) { index, recording ->
            val reachable = recordings.reachable(recording)
            val open = recording.id == openId && reachable && !pane
            val closing = recording.id == closingId
            // One left in progress on storage that went cannot be selected, as the one in progress.
            val selectable = !recording.inProgress
            // One player opening as another closes: their rooms change in step.
            val inStep = closingId != null
            // Whether its player was opened by a tap here, so that it fades in; composed open, as
            // after a rotation or scrolled back into view, it shows at once.
            var tapped by remember { mutableStateOf(false) }
            // The row stays as it is while the player opens under it and closes, so that nothing
            // it shows changes. Opened alone, the item takes its new height at once, the items
            // below move steadily to their new places, and only then does the player fade in, so
            // that they never cross it; closed alone, it goes at once. Opened as another closes,
            // the two rooms change together on one spring, so that the sum of their heights stays
            // as it is: the rows between them move with the rooms, and those below them not at
            // all. The list then moves nothing by itself, which would follow the rooms a step
            // behind.
            GroupItem(GroupPlace.of(index, recordings.saved.size), movesInTheList(!inStep)) {
                Column {
                    SavedRow(
                        recording,
                        formats,
                        reachable = reachable,
                        open = open,
                        inPane = pane,
                        playing =
                            pane && state.loaded?.takeIf { it.id == recording.id }?.playing == true,
                        onOpen = {
                            when {
                                open -> onOpen(null)
                                pane && reachable ->
                                    model.playOrPause(recording.id, actions::playRecording)
                                reachable -> {
                                    tapped = true
                                    onOpen(recording.id)
                                }
                                else -> model.notReachable(recording)
                            }
                        },
                        selecting = selecting,
                        ticked =
                            if (selecting && selectable) recording.id in state.selected else null,
                        onSelect = if (selectable) ({ onSelect(recording.id) }) else null,
                        onToggle = { model.toggle(recording.id) },
                        menu = {
                            RecordingMenu(
                                recording,
                                formats,
                                reachable = reachable,
                                onShare = { shareRecording(context, recording) },
                                onOpenWith = { openRecording(context, recording) },
                                onDetails = { onDetails(recording.id) },
                                onDelete = { onDelete(recording.id) },
                            )
                        },
                    )
                    // Closed alone, left out at once, so that it goes with its room on that frame:
                    // an exit transition, even none, keeps it for frames after, and another row
                    // opened meanwhile is then not there at once with animations removed.
                    if (open || closing) {
                        val shown = remember { MutableTransitionState(!tapped) }
                        shown.targetState = open
                        if (closing) {
                            LaunchedEffect(shown) {
                                snapshotFlow { shown.isIdle && !shown.currentState }.first { it }
                                onClosed()
                            }
                        }
                        AnimatedVisibility(
                            shown,
                            enter = Motion.openInStep(inStep),
                            exit = Motion.closeInStep,
                        ) {
                            InlinePlayer(
                                recording = recording,
                                loaded = state.loaded?.takeIf { it.id == recording.id },
                                model = model,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * The total card: every recording's size, count and length, the one in progress with the player's
 * live count, read only while there is one; and the place recordings go to, "Music/RadioHz", "SD
 * card · Music/RadioHz" or a chosen folder's name, with its free space, or that it is not
 * available, which a tap opens in the phone's file manager. When no app opens the folder itself,
 * the snackbar says where to go: "Open the Files app and go to Music/RadioHz".
 */
@Composable
private fun Total(
    recordings: RecordingsList,
    recorded: Flow<RecordedSoFar>,
    modifier: Modifier = Modifier,
) {
    val live =
        if (recordings.inProgress != null) {
            val value by recorded.collectAsStateWithLifecycle(initialValue = null)
            value
        } else {
            null
        }
    val totals = recordings.totals(live)
    val context = LocalContext.current
    val snackbars = LocalSnackbarHostState.current
    val scope = rememberCoroutineScope()
    // Until the storage is read, or when it cannot be, the phone's folder, with no free space.
    val storage = recordings.storage ?: RecordingStorage()
    val folder = storage.folderLabel()
    val goThere = stringResource(R.string.recordings_open_files_app, isolated(folder))
    TotalCard(
        totalBytes = totals.bytes,
        files = totals.files,
        duration = totals.duration,
        freeBytes = storage.freeBytes,
        folder = folder,
        notAvailable = !storage.available,
        onOpenFolder = {
            if (!openFolder(context, storage.folderDocument)) {
                scope.launch { snackbars.showSnackbar(goThere) }
            }
        },
        modifier =
            modifier
                .padding(horizontal = LocalWindowLayout.current.groupMargin)
                .padding(top = 12.dp),
    )
}

/**
 * The recording in progress, in the recording colours: the record dot, the station and "Recording ·
 * 12:48" from the player's count, once a second, read as one item; then Stop, labelled "Stop
 * recording", which calls [onStop], the player actions' Stop, which asks first. Recording is shown
 * by the dot and the word as well as the colour.
 */
@Composable
private fun InProgress(
    recording: Recording,
    recorded: Flow<RecordedSoFar>,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colours = LiveRecordingColours(MaterialTheme.colorScheme)
    val live by recorded.collectAsStateWithLifecycle(initialValue = null)
    val time = formatClock(recording.soFar(live).time, LocalConfiguration.current.locales[0])
    Surface(
        color = colours.card,
        contentColor = colours.content,
        shape = MaterialTheme.shapes.largeIncreased,
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = LocalWindowLayout.current.groupMargin)
                .padding(top = 10.dp, bottom = 4.dp),
    ) {
        // Stop moves under the text when the text would otherwise have to break inside a word, as
        // in a narrow window or with large text: the text's narrowest width is its longest word.
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f).semantics(mergeDescendants = true) {},
            ) {
                Icon(
                    painterResource(R.drawable.ic_fiber_manual_record_filled),
                    contentDescription = null,
                    tint = colours.dot,
                    modifier = Modifier.size(Dimens.listRowLogo),
                )
                Spacer(Modifier.width(Dimens.rowGap))
                Column {
                    Text(
                        text = recording.station.name,
                        style = MaterialTheme.typography.titleSmall,
                        textAlign = startEdge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(R.string.recording_time, time),
                        style = MaterialTheme.typography.bodyMediumEmphasized,
                    )
                }
            }
            val label = stringResource(R.string.stop_recording)
            Button(
                onClick = onStop,
                shapes = ButtonDefaults.shapes(),
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = colours.stop,
                        contentColor = colours.stopLabel,
                    ),
                contentPadding = PaddingValues(start = 12.dp, end = 16.dp),
                modifier = Modifier.semantics { contentDescription = label },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clearAndSetSemantics {},
                ) {
                    Icon(
                        painterResource(R.drawable.ic_stop_filled),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.stop))
                }
            }
        }
    }
}

/**
 * The colours of the recording in progress, in the recording colours: its [card], the [content] and
 * the record [dot] on it, and the Stop button's fill, [stop], and its [stopLabel]. Everything on
 * the card is the card's own "on" colour: the recording red, which the player's Stop is filled with
 * on the page, has too little contrast on the card at medium and high contrast
 * (docs/design-system.md, which colour roles to use). Stop takes the same two colours the other way
 * round.
 */
internal class LiveRecordingColours(scheme: ColorScheme) {
    val card = scheme.errorContainer
    val content = scheme.onErrorContainer
    val dot = scheme.onErrorContainer
    val stop = scheme.onErrorContainer
    val stopLabel = scheme.errorContainer
}

/**
 * A saved recording: its logo, station, "Today, 18:32 · 32:10 · 23MB" and its three-dot [menu]. A
 * tap opens its player under it, by [onOpen], and screen readers say so ("Open the player"); while
 * the player is [open], a tap closes it ("Close the player"). With [inPane], on a window with the
 * Now playing pane, a tap plays or pauses it instead, by [onOpen], and says so ("Play", "Pause");
 * while [playing], it is highlighted in the playing colour and its second line reads "Playing now",
 * which fades through in place, as the playing station's row does. Press and hold starts selecting
 * with it, by [onSelect]. While the tab is [selecting], its tick, [ticked], stands in place of the
 * menu, and a tap or press and hold selects it or leaves it out, by [onToggle]; one that cannot be
 * selected has no [onSelect] and no tick, and a tap does nothing. A recording whose storage is not
 * [reachable] is dimmed: its logo faded, and "Today, 18:32 · SD card not available" in place of its
 * length and size; a tap, by [onOpen], says what to connect.
 */
@Composable
private fun SavedRow(
    recording: Recording,
    formats: TimeFormats,
    reachable: Boolean,
    open: Boolean,
    inPane: Boolean,
    playing: Boolean,
    onOpen: () -> Unit,
    selecting: Boolean,
    ticked: Boolean?,
    onSelect: (() -> Unit)?,
    onToggle: () -> Unit,
    menu: @Composable () -> Unit,
) {
    val selectLabel = stringResource(R.string.select)
    val toggleLabel = if (ticked == true) stringResource(R.string.deselect) else selectLabel
    ListRow(
        headline = recording.station.name,
        supporting =
            when {
                playing -> stringResource(R.string.playing_now)
                reachable -> recording.whenAndLength(formats)
                else -> recording.whenAndMissing(formats)
            },
        summary = true,
        supportingChanges = inPane,
        accent = playing,
        leading = {
            // Not alpha(), which has no layer at 1f: a layer added and taken away while the row is
            // not placed, as one the list makes ready below the window, leaves the logo dimmed.
            StationLogo(
                recording.station,
                Modifier.size(Dimens.listRowLogo)
                    .graphicsLayer(alpha = if (reachable) 1f else DISABLED_ALPHA, clip = true),
            )
        },
        trailing = menu,
        onClick =
            when {
                ticked != null -> onToggle
                selecting -> null
                else -> onOpen
            },
        onClickLabel =
            when {
                ticked != null -> toggleLabel
                inPane && reachable ->
                    stringResource(if (playing) R.string.pause else R.string.play)
                open -> stringResource(R.string.recordings_close_player)
                reachable -> stringResource(R.string.recordings_open_player)
                else -> null
            },
        onLongClick = if (ticked == null) onSelect else onToggle,
        onLongClickLabel = if (ticked == null) selectLabel else toggleLabel,
        ticked = ticked,
    )
}

/**
 * The inline player, under the recording's row in its group's item: in a panel inset in the item,
 * the slider with the time played and the stored length, Back 10 seconds, Play or Pause, Forward 10
 * seconds, and, when the player could not play it, a line that says so. While the player does not
 * have the recording [loaded], the slider and the 10-second buttons are disabled at the start; Play
 * loads it.
 */
@Composable
private fun InlinePlayer(
    recording: Recording,
    loaded: LoadedRecording?,
    model: RecordingsViewModel,
) {
    val actions = LocalPlayerActions.current
    Column(Modifier.padding(top = 6.dp, bottom = 12.dp)) {
        Surface(
            color = recordingPanel(MaterialTheme.colorScheme),
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        ) {
            Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 14.dp)) {
                val position = remember(model, recording.id) { model.position(recording) }
                RecordingPosition(
                    recording = recording,
                    position = if (loaded != null) position else null,
                    startAt = model.positionNow(recording),
                    onSeek = { model.seekTo(recording, it) },
                )
                // Media controls follow the direction of the recording played, not of the
                // language, so they are not mirrored right to left: back on the left.
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Controls(
                        loaded = loaded,
                        onBack = { model.skip(recording, -RECORDING_SKIP) },
                        onPlayOrPause = {
                            model.playOrPause(recording.id, actions::playRecording)
                        },
                        onForward = { model.skip(recording, RECORDING_SKIP) },
                    )
                }
                // One polite live region, there before it says anything, since a live region
                // is read when what it holds changes, not when it first appears. Not merged,
                // so that it is no stop for a screen reader while it is empty. The line's own
                // room is kept, so that it comes and goes in place, by fade-through, and
                // moves nothing.
                FadeThroughContent(
                    loaded?.failed == true,
                    Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                    room = { CouldNotPlay() },
                ) { failed ->
                    if (failed) CouldNotPlay()
                }
            }
        }
    }
}

/**
 * The fill of the inline player's panel in [scheme]: `surfaceContainerHigh`, one tonal step from
 * the group's item (`surfaceContainer`), so that the panel reads as inset in it in every mode, pure
 * black included (docs/design-system.md, which colour roles to use).
 */
internal fun recordingPanel(scheme: ColorScheme): Color = scheme.surfaceContainerHigh

/** "Could not play this recording", under the inline player's controls. */
@Composable
private fun CouldNotPlay() {
    Text(
        text = stringResource(R.string.recording_could_not_play),
        style = MaterialTheme.typography.bodyMediumEmphasized,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
}

/**
 * Back 10 seconds, Play or Pause, Forward 10 seconds, in the player's button shapes: Play or Pause
 * a wide pill in the accent colour between two tonal rounded squares. The 10-second buttons are
 * disabled while the player does not have the recording [loaded]. In a window too narrow for all
 * three at their size, Play or Pause narrows, and the 10-second buttons keep theirs.
 */
@Composable
private fun Controls(
    loaded: LoadedRecording?,
    onBack: () -> Unit,
    onPlayOrPause: () -> Unit,
    onForward: () -> Unit,
) {
    val sizes = InlineButtons
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    ) {
        SkipButton(forward = false, enabled = loaded != null, onClick = onBack, sizes)
        FilledPlayPauseButton(
            offersPause = loaded?.playing == true,
            onClick = onPlayOrPause,
            sizes = sizes,
            modifier = Modifier.weight(1f, fill = false),
        )
        SkipButton(forward = true, enabled = loaded != null, onClick = onForward, sizes)
    }
}

/**
 * A saved recording's three-dot button, labelled with the recording, and its menu: Share, calling
 * [onShare], Open with another app, calling [onOpenWith], and Details, calling [onDetails]; then,
 * in a section of its own, Delete, calling [onDelete], which asks first. A recording whose storage
 * is not [reachable] has no file to share or open, and one still in progress, as one left on
 * storage that went, cannot be deleted: Stop comes first.
 */
@Composable
internal fun RecordingMenu(
    recording: Recording,
    formats: TimeFormats,
    reachable: Boolean,
    onShare: () -> Unit,
    onOpenWith: () -> Unit,
    onDetails: () -> Unit,
    onDelete: () -> Unit,
) {
    val (name, time) = recording.labelParts(formats)
    MoreOptionsButton(
        contentDescription = stringResource(R.string.recordings_more_options, name, time),
    ) { close ->
        fun entry(text: String, icon: Int, destructive: Boolean = false, action: () -> Unit) =
            MenuEntry(text, icon, destructive = destructive) {
                close()
                action()
            }
        listOfNotNull(
            listOfNotNull(
                if (reachable) {
                    entry(
                        stringResource(R.string.recordings_menu_share),
                        R.drawable.ic_share,
                        action = onShare,
                    )
                } else {
                    null
                },
                if (reachable) {
                    entry(
                        stringResource(R.string.recordings_open_with),
                        R.drawable.ic_open_in_new,
                        action = onOpenWith,
                    )
                } else {
                    null
                },
                entry(
                    stringResource(R.string.recordings_details),
                    R.drawable.ic_description,
                    action = onDetails,
                ),
            ),
            if (recording.inProgress) {
                null
            } else {
                listOf(
                    entry(
                        stringResource(R.string.recordings_delete),
                        R.drawable.ic_delete,
                        destructive = true,
                        action = onDelete,
                    ),
                )
            },
        )
    }
}

/**
 * "Today, 18:32 · 32:10 · 23MB": when the recording started, in [formats], its stored length and
 * its size, with no space that could break the line inside it.
 */
@Composable
private fun Recording.whenAndLength(formats: TimeFormats): String =
    stringResource(
        R.string.recordings_when_length_size,
        formats.dayAndTime(startedAt),
        formatClock(duration, LocalConfiguration.current.locales[0]),
        formatSize(LocalResources.current, sizeBytes),
    )

/**
 * "Today, 18:32 · SD card not available": when the recording started, in [formats], and which
 * storage it is on that cannot be reached: the SD card, the USB drive, or for a chosen folder the
 * storage.
 */
@Composable
private fun Recording.whenAndMissing(formats: TimeFormats): String =
    stringResource(R.string.recordings_when_length, formats.dayAndTime(startedAt), missingStorage())

/**
 * Which storage the recording is on, while it cannot be reached: "SD card not available", "USB
 * drive not available", or for a chosen folder "Storage not available".
 */
@Composable
internal fun Recording.missingStorage(): String =
    stringResource(
        when (place) {
            RecordingPlace.SdCard -> R.string.recordings_sd_card_not_available
            RecordingPlace.UsbDrive -> R.string.recordings_usb_drive_not_available
            RecordingPlace.Phone,
            RecordingPlace.Folder -> R.string.recordings_storage_not_available
        },
    )

/**
 * The place recordings go to, as the storage card names it: `Music/RadioHz` on the phone, "SD card
 * · Music/RadioHz" or "USB drive · Music/RadioHz", or the chosen folder's name.
 */
@Composable
private fun RecordingStorage.folderLabel(): String =
    when (place) {
        RecordingPlace.Phone -> RECORDINGS_FOLDER
        RecordingPlace.SdCard ->
            stringResource(
                R.string.recordings_place_folder,
                stringResource(R.string.recording_place_sd_card),
                RECORDINGS_FOLDER,
            )
        RecordingPlace.UsbDrive ->
            stringResource(
                R.string.recordings_place_folder,
                stringResource(R.string.recording_place_usb_drive),
                RECORDINGS_FOLDER,
            )
        RecordingPlace.Folder -> folderName.orEmpty()
    }

/**
 * The station's name, isolated, and "Today, 18:32", in [formats], which name the recording in
 * labels and the question (docs/text.md, translation).
 */
@Composable
internal fun Recording.labelParts(formats: TimeFormats): Pair<String, String> =
    isolated(station.name) to formats.dayAndTime(startedAt)

/**
 * Opens Android's share sheet with [recording]'s file, by its address and MIME type, granting the
 * app chosen read access to that file alone (docs/playback.md, sharing). The address goes in the
 * clip data too, which is what carries the grant through the share sheet to the app chosen. The
 * share sheet says itself when no app can take the file.
 */
internal fun shareRecording(context: Context, recording: Recording) {
    val uri = recording.uri.toUri()
    val send =
        Intent(Intent.ACTION_SEND)
            .setType(recording.format.mimeType)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(recording.station.name, uri)
    startOtherApp(context, Intent.createChooser(send, null))
}

/**
 * Opens the folder whose document ID in the storage's documents provider is [document], such as
 * `primary:Music/RadioHz`, in the phone's file manager, and returns whether an app took it.
 * Android's Files app opens a folder from its document address, which needs no permission. With no
 * app for that, or no [document], as for storage that is not there, it opens the Files app at the
 * top of the phone's shared storage instead, where an app takes that, and returns false, so that
 * the screen says where to go.
 */
internal fun openFolder(context: Context, document: String?): Boolean {
    if (document != null) {
        val folder = DocumentsContract.buildDocumentUri(SHARED_STORAGE, document)
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(folder, Document.MIME_TYPE_DIR)
        if (startOtherApp(context, view)) return true
    }
    val top = DocumentsContract.buildRootUri(SHARED_STORAGE, PRIMARY)
    startOtherApp(context, Intent(Intent.ACTION_VIEW).setDataAndType(top, Root.MIME_TYPE_ITEM))
    return false
}

/** The documents provider of the phone's storage, and the ID of its primary volume. */
private const val SHARED_STORAGE = "com.android.externalstorage.documents"
private const val PRIMARY = "primary"

/**
 * Opens [recording]'s file in an app the user picks, by its address and MIME type, with the same
 * read access as Share. The chooser says itself when no app can open it.
 */
internal fun openRecording(context: Context, recording: Recording) {
    val view =
        Intent(Intent.ACTION_VIEW)
            .setDataAndType(recording.uri.toUri(), recording.format.mimeType)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    startOtherApp(context, Intent.createChooser(view, null))
}

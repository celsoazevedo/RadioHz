package com.celsoazevedo.radiohz.ui.alarms

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.StationAlarm
import com.celsoazevedo.radiohz.playback.AlarmObstacle
import com.celsoazevedo.radiohz.ui.components.ListStateContent
import com.celsoazevedo.radiohz.ui.components.LocalWindowLayout
import com.celsoazevedo.radiohz.ui.components.MenuEntry
import com.celsoazevedo.radiohz.ui.components.PageHeader
import com.celsoazevedo.radiohz.ui.components.Selection
import com.celsoazevedo.radiohz.ui.components.SnackbarMessage
import com.celsoazevedo.radiohz.ui.components.SubPage
import com.celsoazevedo.radiohz.ui.components.TimeDialog
import com.celsoazevedo.radiohz.ui.components.WithPageEnd
import com.celsoazevedo.radiohz.ui.components.rememberNow
import com.celsoazevedo.radiohz.ui.components.withoutBottom
import com.celsoazevedo.radiohz.ui.format.LocalClock
import com.celsoazevedo.radiohz.ui.format.TimeFormats
import com.celsoazevedo.radiohz.ui.format.rememberTimeFormats
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.LocalFeatures
import com.celsoazevedo.radiohz.ui.navigation.LocalPagePlace
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.navigation.PageBackHandler
import com.celsoazevedo.radiohz.ui.navigation.Tab
import com.celsoazevedo.radiohz.ui.navigation.TabReselectHandler
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.Motion
import com.celsoazevedo.radiohz.ui.theme.movesInTheList
import java.time.ZonedDateTime
import kotlinx.coroutines.delay

/**
 * Alarms (docs/features/alarms.md), at [destination]: the page itself, or Set alarm's, over the
 * page a station's menu was opened on. When the next alarm rings, or a card that says alarms cannot
 * ring, with Allow, in its place; a card for each other thing in the way of them; then a card for
 * each alarm, by time of day, which a tap opens, to change it where it is. Add alarm is in the
 * header. With no alarm, the page says what they are for. As a tab, it has the main pages' header
 * in place of the back button, and its tab tapped while it shows scrolls it to its top. An alarm's
 * station is chosen from [stations], in a sheet over the page. While alarms are selected, the
 * selection bar stands in the header's place, and Back ends selecting.
 */
@Composable
fun AlarmsScreen(
    model: AlarmsViewModel,
    stations: AlarmStationViewModel,
    destination: Destination,
    navigator: Navigator,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val frame = LocalAlarmsFrame.current
    val place = LocalPagePlace.current
    LifecycleResumeEffect(model) {
        model.readObstacles()
        onPauseOrDispose {}
    }
    // Whether the page has been without alarms, so that the first to come is a new one.
    var wasEmpty by remember { mutableStateOf(false) }
    if (state.alarms == ListState.Empty) SideEffect { wasEmpty = true }
    SnackbarMessage(state.message?.let { stringResource(it) }, model::messageShown)
    val onSet = { alarm: Alarm, first: Boolean ->
        frame?.set(listOf(alarm), first)
        Unit
    }
    val selecting = state.selected.isNotEmpty()
    PageBackHandler(enabled = selecting, onBack = model::endSelection)
    Box(Modifier.notTheSecondTap(selecting)) {
        AlarmsPage(destination, navigator, { model.add() }, selection(state, model)) { padding ->
            ListStateContent(
                state = state.alarms,
                emptyText = stringResource(R.string.alarms_empty),
                errorText = stringResource(R.string.alarms_unread),
                onRetry = model::retry,
                modifier = Modifier.fillMaxSize().padding(padding.withoutBottom()),
                emptyDetail = stringResource(R.string.alarms_empty_detail),
                emptyAction = { AddFirst { model.add() } },
            ) { alarms ->
                Alarms(alarms, state, model, wasEmpty, padding.calculateBottomPadding())
            }
        }
    }
    state.timeFor?.let { asked ->
        val clock = LocalClock.current
        val now = rememberNow(clock).atZone(clock.zone)
        val formats = rememberTimeFormats()
        val resources = LocalResources.current
        TimeDialog(
            title =
                stringResource(
                    if (asked.alarmId == null) R.string.alarms_add else R.string.alarms_edit,
                ),
            hour = asked.hour,
            minute = asked.minute,
            detail = { hour, minute -> timeText(resources, formats, now, asked, hour, minute) },
            confirmLabel = stringResource(R.string.alarms_save),
            onConfirm = { hour, minute -> model.timeChosen(hour, minute, onSet) },
            onDismiss = {
                model.timeNotChosen()
                if (asked.setAlarm && place.onTop) navigator.back()
            },
        )
    }
    state.stationFor?.let { asked ->
        AlarmStationSheet(
            stations,
            asked,
            onChosen = { model.stationChosen(it, onSet) },
            onDismiss = model::stationNotChosen,
        )
    }
}

/**
 * The selection bar's part of the page, or null while no alarm is selected: Delete, and Turn on and
 * Turn off in its menu, each while there is an alarm to turn. Each ends selecting.
 */
@Composable
private fun selection(state: AlarmsState, model: AlarmsViewModel): Selection? {
    val frame = LocalAlarmsFrame.current
    if (state.selected.isEmpty()) return null
    // In the order shown.
    val chosen =
        (state.alarms as? ListState.Showing)
            ?.items
            .orEmpty()
            .map { it.alarm }
            .filter { it.id in state.selected }
    val turn = { on: Boolean ->
        model.endSelection()
        model.setOn(chosen.filter { it.on != on }.map { it.id }, on) { frame?.set(it) }
    }
    return Selection(
        count = state.selected.size,
        onClose = model::endSelection,
        onSelectAll = model::selectAll,
        actionLabel = stringResource(R.string.delete),
        onAction = {
            model.endSelection()
            model.delete(chosen.map { it.id }) { frame?.deleted(it) }
        },
        more = { close ->
            fun entry(text: String, icon: Int, on: Boolean) =
                MenuEntry(text, icon) {
                        close()
                        turn(on)
                    }
                    .takeIf { chosen.any { alarm -> alarm.on != on } }
            listOf(
                listOfNotNull(
                    entry(stringResource(R.string.alarms_turn_on), R.drawable.ic_alarm, true),
                    entry(stringResource(R.string.alarms_turn_off), R.drawable.ic_alarm_off, false),
                ),
            )
        },
    )
}

/**
 * Keeps presses from the page once [selecting] ends, for as long as the second tap of a double tap
 * may take: it would land on what took the place of what the first one tapped, as Add alarm in
 * Delete's, or an alarm's switch in its tick's.
 */
@Composable
private fun Modifier.notTheSecondTap(selecting: Boolean): Modifier {
    val now = rememberUpdatedState(selecting)
    val before = remember { mutableStateOf(selecting) }
    LaunchedEffect(selecting) {
        if (!selecting) delay(SECOND_TAP)
        before.value = selecting
    }
    return notPressedWhile(before) { before.value && !now.value }
}

/**
 * The page's frame around its [content]: a tab's while Alarms is one, or a page's of the menu, with
 * the bar of the [selection], while there is one, in its header's place.
 */
@Composable
private fun AlarmsPage(
    destination: Destination,
    navigator: Navigator,
    onAdd: () -> Unit,
    selection: Selection?,
    content: @Composable (PaddingValues) -> Unit,
) {
    val title = stringResource(R.string.alarms_title)
    val add =
        @Composable {
            IconButton(onClick = onAdd, shapes = IconButtonDefaults.shapes()) {
                Icon(painterResource(R.drawable.ic_add), stringResource(R.string.alarms_add))
            }
        }
    if (destination == Destination.Alarms && Tab.Alarms in LocalFeatures.current.tabs) {
        Scaffold(
            modifier = Modifier.testTag(destination.toString()),
            containerColor = Color.Transparent,
            topBar = { PageHeader(title, selection = selection, actions = add) },
        ) { padding ->
            WithPageEnd(padding) { content(padding) }
        }
    } else {
        SubPage(
            destination,
            title,
            navigator::back,
            actions = add,
            selection = selection,
            content = content,
        )
    }
}

/** Add alarm under "No alarms yet". */
@Composable
private fun AddFirst(onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        shapes = ButtonDefaults.shapes(),
        contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
    ) {
        Icon(
            painterResource(R.drawable.ic_alarm),
            contentDescription = null,
            modifier = Modifier.size(ButtonDefaults.IconSize),
        )
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(stringResource(R.string.alarms_add))
    }
}

/**
 * The page with alarms on it: what comes first, then the alarms, one card open at a time. A card
 * that opens, as a new alarm's does, or takes another place with its time, is scrolled into view;
 * one open as the page comes is not, unless it is the user's [first].
 */
@Composable
private fun Alarms(
    alarms: List<StationAlarm>,
    state: AlarmsState,
    model: AlarmsViewModel,
    first: Boolean,
    bottom: Dp,
) {
    val clock = LocalClock.current
    val now = rememberNow(clock).atZone(clock.zone)
    val formats = rememberTimeFormats()
    val frame = LocalAlarmsFrame.current
    val fix = rememberObstacleFix()
    // Nothing stands in the way of alarms that are off, and notifications come before what they
    // may do.
    val obstacles =
        state.obstacles.filterTo(HashSet()) {
            alarms.any { alarm -> alarm.alarm.on } &&
                (it != AlarmObstacle.NoFullScreen ||
                    AlarmObstacle.NoNotifications !in state.obstacles)
        }
    // The alarm whose card is closing as another opens, until it has closed.
    var closing by remember { mutableStateOf<Long?>(null) }
    val inStep = alarms.any { it.alarm.id == closing }
    // Whether the open card changes its height by itself, as its choices open and close: the cards
    // below then move with its edge.
    var resizing by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    TabReselectHandler(Tab.Alarms) { Motion.scrollToTop(list) }
    val open = alarms.indexOfFirst { it.alarm.id == state.open }
    var before by remember { mutableIntStateOf(if (first) -1 else open) }
    LaunchedEffect(state.open, open, inStep) {
        if (open >= 0 && open != before && !inStep) {
            // The list has the card's place and size once it has been laid out with it.
            withFrameNanos {}
            list.scrollIntoView(open + 1)
        }
        if (!inStep) before = open
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        state = list,
        contentPadding = PaddingValues(bottom = bottom + Dimens.groupsEnd),
    ) {
        item(key = "first", contentType = "first") {
            Column {
                if (AlarmObstacle.NotAllowed !in obstacles)
                    NextAlarm(alarms, state.ringing, now, formats)
                // In the order the enum gives them, the one that stops every alarm first.
                AlarmObstacle.entries.forEach { Room(it in obstacles) { ObstacleCard(it, fix) } }
            }
        }
        items(alarms, key = { it.alarm.id }, contentType = { "alarm" }) { alarm ->
            val set = alarm.alarm
            AlarmCard(
                alarm,
                ringing = set.id == state.ringing,
                now,
                formats,
                CardPlace(
                    open = set.id == state.open,
                    closing = set.id == closing,
                    inStep = inStep,
                    onClosed = { if (closing == set.id) closing = null },
                    onResizing = { resizing = it },
                ),
                AlarmCardActions(
                    onOpen = { opens ->
                        // One scrolled out of view has no room to close.
                        val drawn = list.layoutInfo.visibleItemsInfo.any { it.key == state.open }
                        closing = state.open.takeIf { opens && drawn }
                        model.open(set.id.takeIf { opens })
                    },
                    onSwitch = { on -> model.setOn(listOf(set.id), on) { frame?.set(it) } },
                    onTime = { model.changeTime(set) },
                    onStation = { model.changeStation(set) },
                    onChange = { model.change(set.id, it) },
                    onTry = { frame?.tryIt(set) },
                    onDelete = { model.delete(listOf(set.id)) { frame?.deleted(it) } },
                    onSelect = { model.select(set.id) },
                    onTick = { model.toggle(set.id) },
                ),
                ticked = if (state.selected.isEmpty()) null else set.id in state.selected,
                movesInTheList(!inStep && !resizing),
            )
        }
    }
}

/**
 * Scrolls the item at [index] into view, no further than it must; one taller than the list, to its
 * top.
 */
private suspend fun LazyListState.scrollIntoView(index: Int) {
    val item = layoutInfo.visibleItemsInfo.find { it.index == index } ?: return scrollToItem(index)
    val end = layoutInfo.viewportEndOffset - layoutInfo.afterContentPadding
    val under = (item.offset + item.size - end).coerceAtLeast(0)
    val by = minOf(under, item.offset)
    if (by != 0) animateScrollBy(by.toFloat(), Motion.spatial())
}

/**
 * The page's first line: how long until the next alarm, when it rings, or that all are off. An
 * alarm for once that is [ringing] is on until it is over, but has no next time: with no other on,
 * there is no line.
 */
@Composable
private fun NextAlarm(
    alarms: List<StationAlarm>,
    ringing: Long?,
    now: ZonedDateTime,
    formats: TimeFormats,
) {
    val (over, others) = alarms.partition { it.alarm.id == ringing && it.alarm.days.isEmpty() }
    val next = others.mapNotNull { it.alarm.nextRing(now) }.minOrNull()
    if (next == null && over.isNotEmpty()) return
    Text(
        if (next == null) {
            stringResource(R.string.alarms_all_off)
        } else {
            ringText(
                LocalResources.current,
                formats,
                now,
                next,
                R.string.alarms_next_in,
                R.string.alarms_next_at,
            )
        },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier =
            Modifier.padding(
                horizontal = Dimens.pageMargin + LocalWindowLayout.current.groupMargin,
            ),
    )
}

package com.celsoazevedo.radiohz.ui.alarms

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.StationAlarm
import com.celsoazevedo.radiohz.playback.AlarmObstacle
import com.celsoazevedo.radiohz.ui.components.Group
import com.celsoazevedo.radiohz.ui.components.ListStateContent
import com.celsoazevedo.radiohz.ui.components.PageButton
import com.celsoazevedo.radiohz.ui.components.PageHeader
import com.celsoazevedo.radiohz.ui.components.SnackbarMessage
import com.celsoazevedo.radiohz.ui.components.StationLogo
import com.celsoazevedo.radiohz.ui.components.SubPage
import com.celsoazevedo.radiohz.ui.components.itemClickable
import com.celsoazevedo.radiohz.ui.components.rememberNow
import com.celsoazevedo.radiohz.ui.format.LocalClock
import com.celsoazevedo.radiohz.ui.format.TimeFormats
import com.celsoazevedo.radiohz.ui.format.rememberTimeFormats
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.LocalFeatures
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.navigation.Tab
import com.celsoazevedo.radiohz.ui.navigation.TabReselectHandler
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.Motion
import java.time.ZonedDateTime

/**
 * Alarms (docs/features/alarms.md): when the next alarm rings, or a card that says alarms cannot
 * ring, with Allow, in its place; a card for each other thing in the way of them; the alarms, one
 * group, by time of day; then Add alarm. With no alarm, the page says what they are for. As a tab,
 * it has the main pages' header in place of the back button, and its tab tapped while it shows
 * scrolls it to its top.
 */
@Composable
fun AlarmsScreen(model: AlarmsViewModel, navigator: Navigator) {
    val state by model.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(model) {
        model.readObstacles()
        onPauseOrDispose {}
    }
    SnackbarMessage(state.message?.let { stringResource(it) }, model::messageShown)
    val add = { navigator.navigate(Destination.AlarmForm()) }
    AlarmsPage(navigator) { padding ->
        ListStateContent(
            state = state.alarms,
            emptyText = stringResource(R.string.alarms_empty),
            errorText = stringResource(R.string.alarms_unread),
            onRetry = model::retry,
            modifier = Modifier.fillMaxSize().padding(padding),
            emptyDetail = stringResource(R.string.alarms_empty_detail),
            emptyAction = { AddFirst(add) },
        ) { alarms ->
            Alarms(alarms, state, model, navigator, add)
        }
    }
}

/** The page's frame around its [content]: a tab's while Alarms is one, or a page's of the menu. */
@Composable
private fun AlarmsPage(navigator: Navigator, content: @Composable (PaddingValues) -> Unit) {
    val title = stringResource(R.string.alarms_title)
    if (Tab.Alarms in LocalFeatures.current.tabs) {
        Scaffold(
            modifier = Modifier.testTag(Destination.Alarms.toString()),
            containerColor = Color.Transparent,
            topBar = { PageHeader(title) },
            content = content,
        )
    } else {
        SubPage(Destination.Alarms, title, navigator::back, content = content)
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

/** The page with alarms on it: what comes first, the alarms, and Add alarm. */
@Composable
private fun Alarms(
    alarms: List<StationAlarm>,
    state: AlarmsState,
    model: AlarmsViewModel,
    navigator: Navigator,
    onAdd: () -> Unit,
) {
    val clock = LocalClock.current
    val now = rememberNow(clock).atZone(clock.zone)
    val formats = rememberTimeFormats()
    val frame = LocalAlarmsFrame.current
    val fix = rememberObstacleFix()
    val obstacles = state.obstacles
    // One saved or turned on since it began to ring is a new alarm, and rings at its next time.
    val setAnew = frame?.setAnew?.collectAsStateWithLifecycle()?.value
    val ringing = state.ringing?.takeIf { it != setAnew }
    val scroll = rememberScrollState()
    TabReselectHandler(Tab.Alarms) { Motion.scrollToTop(scroll) }
    Column(
        Modifier.fillMaxSize().verticalScroll(scroll).padding(bottom = Dimens.groupsEnd),
    ) {
        if (AlarmObstacle.NotAllowed !in obstacles) NextAlarm(alarms, ringing, now, formats)
        // In the order the enum gives them, the one that stops every alarm first.
        AlarmObstacle.entries.filter { it in obstacles }.forEach { ObstacleCard(it, fix) }
        Group {
            alarms.forEach { alarm ->
                item {
                    AlarmRow(
                        alarm,
                        alarm.alarm.id == ringing,
                        now,
                        formats,
                        onClick = {
                            navigator.navigate(Destination.AlarmForm(alarmId = alarm.alarm.id))
                        },
                        onSwitch = { on ->
                            model.setOn(alarm.alarm, on) { frame?.set(it) }
                        },
                    )
                }
            }
        }
        PageButton(
            label = stringResource(R.string.alarms_add),
            onClick = onAdd,
            colors = ButtonDefaults.filledTonalButtonColors(),
            icon = R.drawable.ic_alarm,
            top = 16.dp,
        )
    }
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
        modifier = Modifier.padding(horizontal = Dimens.pageMargin + Dimens.groupMargin),
    )
}

/**
 * An alarm: its time, large, its days, or that it is [ringing] or the end of its snooze, its
 * station, and its switch, named by the time for screen readers. A tap opens Edit alarm. One that
 * is off is in the quieter colour.
 */
@Composable
private fun AlarmRow(
    alarm: StationAlarm,
    ringing: Boolean,
    now: ZonedDateTime,
    formats: TimeFormats,
    onClick: () -> Unit,
    onSwitch: (Boolean) -> Unit,
) {
    val colours = MaterialTheme.colorScheme
    val (set, station) = alarm
    val time = formats.time(set.time)
    val next = set.nextRing(now)
    val snoozed = set.snoozedUntil?.takeIf { set.on && it.isAfter(now.toInstant()) }
    val name = stringResource(R.string.alarms_switch, time)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.rowGap),
        modifier =
            Modifier.fillMaxWidth()
                .itemClickable(onClick, stringResource(R.string.alarms_row_edit))
                .padding(horizontal = Dimens.pageMargin, vertical = 12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                time,
                style = MaterialTheme.typography.displaySmall,
                color = if (set.on) colours.onSurface else colours.onSurfaceVariant,
            )
            Text(
                if (ringing) {
                    stringResource(R.string.alarms_ringing)
                } else if (snoozed != null) {
                    stringResource(R.string.alarms_snoozed, formats.time(snoozed))
                } else {
                    daysText(
                        LocalResources.current,
                        LocalConfiguration.current.locales[0],
                        set.days,
                        now,
                        next,
                    )
                },
                style = MaterialTheme.typography.bodyMedium,
                color =
                    if (ringing || snoozed != null) colours.primary else colours.onSurfaceVariant,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 8.dp),
            ) {
                StationLogo(station, Modifier.size(24.dp))
                Text(
                    station.name,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (set.on) colours.onSurface else colours.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Switch(
            checked = set.on,
            onCheckedChange = onSwitch,
            modifier = Modifier.semantics { contentDescription = name },
        )
    }
}

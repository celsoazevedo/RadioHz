package com.celsoazevedo.radiohz.ui.alarms

import android.content.res.Resources
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePickerSelectionMode
import androidx.compose.material3.isInputValid
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.playback.AlarmObstacle
import com.celsoazevedo.radiohz.ui.components.CentredTimeInput
import com.celsoazevedo.radiohz.ui.components.ChoiceDialog
import com.celsoazevedo.radiohz.ui.components.ConfirmDialog
import com.celsoazevedo.radiohz.ui.components.ErrorState
import com.celsoazevedo.radiohz.ui.components.Group
import com.celsoazevedo.radiohz.ui.components.GroupHeader
import com.celsoazevedo.radiohz.ui.components.ListRow
import com.celsoazevedo.radiohz.ui.components.PageButton
import com.celsoazevedo.radiohz.ui.components.SnackbarMessage
import com.celsoazevedo.radiohz.ui.components.StationLogo
import com.celsoazevedo.radiohz.ui.components.SubPage
import com.celsoazevedo.radiohz.ui.components.SwitchRow
import com.celsoazevedo.radiohz.ui.components.TonalIcon
import com.celsoazevedo.radiohz.ui.components.rememberNow
import com.celsoazevedo.radiohz.ui.format.LocalClock
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.LocalPagePlace
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.navigation.PageBackHandler
import com.celsoazevedo.radiohz.ui.settings.GroupNote
import com.celsoazevedo.radiohz.ui.settings.OptionRow
import com.celsoazevedo.radiohz.ui.theme.Dimens
import java.time.DayOfWeek
import java.time.format.TextStyle

/** A choice of the form that opens a window. */
private enum class AlarmChoice {
    Snooze,
    SnoozeLimit,
    Rise,
    Length,
}

/**
 * Add alarm and Edit alarm (docs/features/alarms.md): the time, the seven days, the station, the
 * snooze, the volume, the length and the vibration; what would keep it from being heard; Try it and
 * Save, and on Edit alarm Delete alarm. The page closes once the alarm is saved or deleted, and the
 * frame says so. [choice] holds the station chosen on the page the Station row opens.
 */
@Composable
fun AlarmFormScreen(
    model: AlarmFormViewModel,
    destination: Destination.AlarmForm,
    choice: StationChoice,
    navigator: Navigator,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val frame = LocalAlarmsFrame.current
    val place = LocalPagePlace.current
    LifecycleResumeEffect(model) {
        model.readObstacles()
        onPauseOrDispose {}
    }
    SnackbarMessage(state.message?.let { stringResource(it) }, model::messageShown)
    LaunchedEffect(state.end) {
        when (val end = state.end ?: return@LaunchedEffect) {
            is AlarmFormEnd.Saved -> frame?.set(end.alarm, end.first)
            is AlarmFormEnd.Deleted -> end.alarm?.let { frame?.deleted(it) }
        }
        // Back may have come first.
        if (place.onTop) navigator.back()
    }
    val editing = destination.alarmId != null
    // Back, from the device or the header, asks before it loses a change; Save and Delete have
    // ended the form when they leave it.
    var timeChanged by remember { mutableStateOf(false) }
    var asking by rememberSaveable { mutableStateOf(false) }
    val changed = (state.changed || timeChanged) && state.end == null
    PageBackHandler(enabled = changed) { asking = true }
    if (asking) {
        ConfirmDialog(
            title = stringResource(R.string.alarms_discard_title),
            text = stringResource(R.string.alarms_discard_text),
            confirmLabel = stringResource(R.string.alarms_discard),
            onConfirm = {
                asking = false
                navigator.back()
            },
            onDismiss = { asking = false },
        )
    }
    SubPage(
        destination,
        stringResource(if (editing) R.string.alarms_edit else R.string.alarms_add),
        onBack = { if (changed) asking = true else navigator.back() },
    ) { padding ->
        val alarm = state.alarm
        if (state.unread) {
            ErrorState(
                stringResource(R.string.alarms_form_unread),
                onRetry = model::retry,
                Modifier.fillMaxSize().padding(padding),
            )
        } else if (alarm != null) {
            // Only with the alarm read: before, there is none to give the station to.
            LaunchedEffect(choice.stationId) {
                val chosen = choice.stationId ?: return@LaunchedEffect
                model.change { it.copy(stationId = chosen) }
                choice.stationId = null
            }
            Column(
                Modifier.fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(top = 8.dp, bottom = Dimens.groupsEnd),
            ) {
                Form(alarm, state, model, navigator, editing) { timeChanged = it }
            }
        }
    }
}

@Composable
private fun Form(
    alarm: Alarm,
    state: AlarmFormState,
    model: AlarmFormViewModel,
    navigator: Navigator,
    editing: Boolean,
    onTimeChanged: (Boolean) -> Unit,
) {
    val frame = LocalAlarmsFrame.current
    val resources = LocalResources.current
    val locale = LocalConfiguration.current.locales[0]
    val clock = LocalClock.current
    val time = rememberTimePickerState(initialHour = alarm.hour, initialMinute = alarm.minute)
    // Material's hour field, chosen at first, moves on to the minutes when it is touched while
    // chosen, and what is typed for the hour would go into the minutes (Material 3 1.5.0,
    // `TimeInputTransformation`). With the minutes chosen first, touching the hour chooses it.
    remember(time) { time.also { it.selection = TimePickerSelectionMode.Minute } }
    // The alarm's own time stays the one the form started with.
    val timeChanged = time.hour != alarm.hour || time.minute != alarm.minute || !time.isInputValid
    SideEffect { onTimeChanged(timeChanged) }
    var open by rememberSaveable { mutableStateOf<AlarmChoice?>(null) }

    // Material's time input takes the focus as it is composed, which would raise the keyboard over
    // the form as it opens and each time it comes back: it can take it once it is there.
    var there by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withFrameNanos {}
        there = true
    }
    Box(Modifier.focusProperties { canFocus = there }) { CentredTimeInput(time) }
    GroupHeader(stringResource(R.string.alarms_days), overGroup = true)
    DayButtons(alarm.days) { day, on ->
        model.change { it.copy(days = if (on) it.days + day else it.days - day) }
    }
    val now = rememberNow(clock).atZone(clock.zone)
    val next = alarm.copy(hour = time.hour, minute = time.minute, on = true, snoozedUntil = null)
    Text(
        daysText(resources, locale, alarm.days, now, next.nextRing(now)),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.pageMargin, vertical = 8.dp),
    )
    Group(heading = stringResource(R.string.alarms_alarm)) {
        item {
            StationChoiceRow(state.station) {
                navigator.navigate(Destination.AlarmStation(state.station?.id))
            }
        }
        item {
            val value = snoozeText(resources, alarm.snoozeMinutes)
            OptionRow(R.string.alarms_snooze, value, R.drawable.ic_snooze) {
                open = AlarmChoice.Snooze
            }
        }
        item {
            val value = snoozeLimitText(resources, alarm.snoozeLimit)
            OptionRow(R.string.alarms_snooze_limit, value, R.drawable.ic_event_repeat) {
                open = AlarmChoice.SnoozeLimit
            }
        }
        item {
            val value = riseText(resources, alarm.riseSeconds)
            OptionRow(R.string.alarms_rise, value, R.drawable.ic_volume_up) {
                open = AlarmChoice.Rise
            }
        }
        item {
            val value = lengthText(resources, alarm.playMinutes)
            OptionRow(R.string.alarms_play_for, value, R.drawable.ic_timer) {
                open = AlarmChoice.Length
            }
        }
        item {
            SwitchRow(
                label = stringResource(R.string.alarms_vibrate),
                checked = alarm.vibrate,
                onCheckedChange = { on -> model.change { it.copy(vibrate = on) } },
                icon = R.drawable.ic_vibration,
            )
        }
    }
    GroupNote(AnnotatedString(stringResource(R.string.alarms_volume_note)))
    val fix = rememberObstacleFix()
    // Those that keep an alarm from being heard, which the user can set right here; the page of
    // alarms has the rest, and Save asks for the permission.
    listOf(AlarmObstacle.LowVolume, AlarmObstacle.DoNotDisturb)
        .filter { it in state.obstacles }
        .forEach { ObstacleCard(it, fix) }
    if (state.station != null) {
        Group {
            item {
                ListRow(
                    headline = stringResource(R.string.alarms_try),
                    supporting = stringResource(R.string.alarms_try_detail),
                    leading = { TonalIcon(R.drawable.ic_alarm) },
                    // The time input keeps the last time that is one behind what it shows.
                    onClick = {
                            frame?.tryIt(alarm.copy(hour = time.hour, minute = time.minute))
                            Unit
                        }
                            .takeIf { time.isInputValid },
                )
            }
        }
    }
    PageButton(
        label = stringResource(R.string.alarms_save),
        onClick = { model.save(time.hour, time.minute) },
        enabled = state.station != null && time.isInputValid,
    )
    if (editing) DeleteButton(model::delete)

    open?.let { shown -> ChoiceWindow(shown, alarm, model) { open = null } }
}

/** The window of one of the form's choices, which a choice sets and closes. */
@Composable
private fun ChoiceWindow(
    choice: AlarmChoice,
    alarm: Alarm,
    model: AlarmFormViewModel,
    onClose: () -> Unit,
) {
    when (choice) {
        AlarmChoice.Snooze ->
            Choices(
                R.string.alarms_snooze,
                Alarm.SNOOZES,
                alarm.snoozeMinutes,
                ::snoozeText,
                onClose,
            ) { value ->
                model.change { it.copy(snoozeMinutes = value) }
            }
        AlarmChoice.SnoozeLimit ->
            Choices(
                R.string.alarms_snooze_limit,
                Alarm.SNOOZE_LIMITS,
                alarm.snoozeLimit,
                ::snoozeLimitText,
                onClose,
            ) { value ->
                model.change { it.copy(snoozeLimit = value) }
            }
        AlarmChoice.Rise ->
            Choices(
                R.string.alarms_rise,
                Alarm.RISES,
                alarm.riseSeconds,
                ::riseText,
                onClose,
            ) { value ->
                model.change { it.copy(riseSeconds = value) }
            }
        AlarmChoice.Length ->
            Choices(
                R.string.alarms_play_for,
                Alarm.LENGTHS,
                alarm.playMinutes,
                ::lengthText,
                onClose,
            ) { value ->
                model.change { it.copy(playMinutes = value) }
            }
    }
}

/** A window of [values], each named by [text], with [selected] chosen. */
@Composable
private fun <T> Choices(
    title: Int,
    values: List<T>,
    selected: T,
    text: (Resources, T) -> String,
    onClose: () -> Unit,
    onChoose: (T) -> Unit,
) {
    val resources = LocalResources.current
    ChoiceDialog(
        title = stringResource(title),
        choices = values.map { text(resources, it) },
        selected = values.indexOf(selected),
        onSelect = {
            onChoose(values[it])
            onClose()
        },
        onDismiss = onClose,
    )
}

/** The Station row: the station's logo and name, or "Choose a station" while none is chosen. */
@Composable
private fun StationChoiceRow(station: Station?, onClick: () -> Unit) {
    ListRow(
        headline = stringResource(R.string.alarms_station),
        supporting = station?.name ?: stringResource(R.string.alarms_choose_station),
        leading = {
            if (station == null) TonalIcon(R.drawable.ic_radio)
            else StationLogo(station, Modifier.size(Dimens.listRowLogo))
        },
        onClick = onClick,
        onClickLabel = stringResource(R.string.alarms_choose),
    )
}

/**
 * The seven days as Material's icon toggle buttons, from the first day of the locale's week, each
 * with the day's letter, read in full, across the page and no wider than on a phone. [onChange]
 * turns a day on or off.
 */
@Composable
private fun DayButtons(chosen: Set<DayOfWeek>, onChange: (DayOfWeek, Boolean) -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val colours = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Row(Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(horizontal = 8.dp)) {
            weekDays(locale).forEach { day ->
                val full = day.getDisplayName(TextStyle.FULL, locale)
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    FilledIconToggleButton(
                        checked = day in chosen,
                        onCheckedChange = { onChange(day, it) },
                        shapes = IconButtonDefaults.toggleableShapes(),
                        colors =
                            IconButtonDefaults.filledIconToggleButtonColors(
                                containerColor = colours.surfaceContainerHighest,
                                contentColor = colours.onSurfaceVariant,
                                checkedContainerColor = colours.primary,
                                checkedContentColor = colours.onPrimary,
                            ),
                        modifier = Modifier.semantics { contentDescription = full },
                    ) {
                        Text(
                            day.getDisplayName(TextStyle.NARROW, locale),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/** Delete alarm, a text button in the error colour under Save. */
@Composable
private fun DeleteButton(onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().padding(horizontal = Dimens.groupMargin, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        TextButton(
            onClick = onClick,
            shapes = ButtonDefaults.shapes(),
            contentPadding = ButtonDefaults.TextButtonContentPadding,
            colors =
                ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
        ) {
            Text(stringResource(R.string.alarms_delete))
        }
    }
}

package com.celsoazevedo.radiohz.ui.player

import android.app.AlarmManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.TrialAlarm
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.nextTimeOfDay
import com.celsoazevedo.radiohz.ui.components.Sheet
import com.celsoazevedo.radiohz.ui.format.LocalClock
import com.celsoazevedo.radiohz.ui.format.isolated
import com.celsoazevedo.radiohz.ui.format.rememberTimeFormats
import com.celsoazevedo.radiohz.ui.theme.Dimens
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.time.temporal.WeekFields

/**
 * The alarm's sheet over Now playing while [open] is true, for the live station [state] has loaded;
 * it closes when a saved recording or nothing is loaded. Nothing shows until the state is known.
 */
@Composable
internal fun AlarmSheetWhenOpen(
    state: NowPlayingState?,
    model: NowPlayingViewModel,
    open: MutableState<Boolean>,
) {
    if (!open.value || state == null) return
    val station = (state.item as? PlayerItem.LiveStation)?.station
    if (station == null) {
        SideEffect { open.value = false }
        return
    }
    AlarmSheet(
        alarm = state.alarm,
        stationName = station.name,
        onSet = { hour, minute, days ->
            model.setAlarm(station.id, hour, minute, days)
            open.value = false
        },
        onTurnOff = {
            model.turnOffAlarm()
            open.value = false
        },
        onClose = { open.value = false },
    )
}

/**
 * The alarm's sheet (docs/features/alarm.md): headed "Alarm", with Material's drag handle. The
 * time, in the sleep timer's time input, the days as seven chips from the locale's first day of the
 * week (none chosen rings once), when it rings next and the station it plays; without Android's
 * Alarms & reminders permission, a note that says so, with Allow; then Set alarm, and Turn off
 * alarm while one is set. It starts from the alarm as stored, and keeps its choices across
 * rotation.
 */
@Composable
private fun AlarmSheet(
    alarm: TrialAlarm,
    stationName: String,
    onSet: (hour: Int, minute: Int, days: Set<DayOfWeek>) -> Unit,
    onTurnOff: () -> Unit,
    onClose: () -> Unit,
) {
    val title = stringResource(R.string.player_alarm)
    val time = rememberTimePickerState(initialHour = alarm.hour, initialMinute = alarm.minute)
    var days by rememberSaveable { mutableStateOf(alarm.days.map { it.value }.toSet()) }
    val chosen = days.map(DayOfWeek::of).toSet()
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(true) }
    // Checked each time the app comes back, as from Android's setting.
    LifecycleResumeEffect(Unit) {
        allowed =
            Build.VERSION.SDK_INT < 31 ||
                context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
        onPauseOrDispose {}
    }
    Sheet(title = title, onDismissRequest = onClose, dragHandle = true) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = Dimens.pageMargin)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                modifier =
                    Modifier.padding(horizontal = Dimens.pageMargin)
                        .padding(bottom = 16.dp)
                        .semantics { heading() },
            )
            CentredTimeInput(time)
            DayChips(chosen) { day, on -> days = if (on) days + day.value else days - day.value }
            val clock = LocalClock.current
            val next =
                nextTimeOfDay(
                        ZonedDateTime.now(clock),
                        LocalTime.of(time.hour, time.minute),
                        chosen,
                    )
                    .toInstant()
            Note(
                stringResource(
                    if (chosen.isEmpty()) R.string.player_alarm_once
                    else R.string.player_alarm_repeats,
                    rememberTimeFormats().dayAndTime(next),
                    isolated(stationName),
                ),
            )
            // Android 12 and later only: before, the permission is granted at install.
            if (!allowed && Build.VERSION.SDK_INT >= 31) {
                Note(stringResource(R.string.player_alarm_permission))
                OutlinedButton(
                    onClick = {
                        val settings =
                            Intent(
                                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                "package:${context.packageName}".toUri(),
                            )
                        try {
                            context.startActivity(settings)
                        } catch (_: ActivityNotFoundException) {
                            // A phone without the setting's page: nothing to open.
                        }
                    },
                    shapes = ButtonDefaults.shapes(),
                    contentPadding = ButtonDefaults.ContentPadding,
                    modifier = Modifier.padding(horizontal = Dimens.pageMargin).padding(top = 8.dp),
                ) {
                    Text(stringResource(R.string.player_alarm_allow))
                }
            }
            MainButton(
                label = stringResource(R.string.player_alarm_set),
                icon = R.drawable.ic_alarm,
                onClick = { onSet(time.hour, time.minute, chosen) },
            )
            if (alarm.on) {
                OutlinedButton(
                    onClick = onTurnOff,
                    shapes = ButtonDefaults.shapes(),
                    contentPadding = ButtonDefaults.ContentPadding,
                    modifier =
                        Modifier.fillMaxWidth()
                            .padding(horizontal = Dimens.pageMargin)
                            .padding(top = 8.dp),
                ) {
                    Text(stringResource(R.string.player_alarm_turn_off))
                }
            }
        }
    }
}

/**
 * The seven days as Material's filter chips, from the first day of the week of the locale, each
 * with the day's short name, read in full; [onChange] turns a day on or off.
 */
@Composable
private fun DayChips(chosen: Set<DayOfWeek>, onChange: (DayOfWeek, Boolean) -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val first = WeekFields.of(locale).firstDayOfWeek
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        modifier =
            Modifier.fillMaxWidth().padding(horizontal = Dimens.pageMargin).padding(top = 16.dp),
    ) {
        (0L until 7L)
            .map { first.plus(it) }
            .forEach { day ->
                val full = day.getDisplayName(TextStyle.FULL, locale)
                FilterChip(
                    selected = day in chosen,
                    onClick = { onChange(day, day !in chosen) },
                    label = { Text(day.getDisplayName(TextStyle.SHORT, locale)) },
                    modifier = Modifier.semantics { contentDescription = full },
                )
            }
    }
}

/** A line of quiet text across the sheet. */
@Composable
private fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Dimens.pageMargin).padding(top = 12.dp),
    )
}

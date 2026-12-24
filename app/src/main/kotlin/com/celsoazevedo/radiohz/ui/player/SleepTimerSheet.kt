package com.celsoazevedo.radiohz.ui.player

import android.icu.text.MeasureFormat.FormatWidth.NARROW
import android.icu.text.MeasureFormat.FormatWidth.SHORT
import android.icu.text.MeasureFormat.FormatWidth.WIDE
import android.icu.text.NumberFormat
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePickerState
import androidx.compose.material3.isInputValid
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
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.SLEEP_TIMER_MINUTES
import com.celsoazevedo.radiohz.playback.LONGEST_SLEEP_TIMER
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.nextTimeOfDay
import com.celsoazevedo.radiohz.ui.components.CentredTimeInput
import com.celsoazevedo.radiohz.ui.components.ChoiceButtonGroup
import com.celsoazevedo.radiohz.ui.components.ChoiceTiles
import com.celsoazevedo.radiohz.ui.components.Group
import com.celsoazevedo.radiohz.ui.components.NumberDialog
import com.celsoazevedo.radiohz.ui.components.Sheet
import com.celsoazevedo.radiohz.ui.components.SideBySideOrElse
import com.celsoazevedo.radiohz.ui.components.offersPause
import com.celsoazevedo.radiohz.ui.components.rememberNow
import com.celsoazevedo.radiohz.ui.format.LocalClock
import com.celsoazevedo.radiohz.ui.format.TimeFormats
import com.celsoazevedo.radiohz.ui.format.formatClock
import com.celsoazevedo.radiohz.ui.format.formatDuration
import com.celsoazevedo.radiohz.ui.format.rememberTimeFormats
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.LocalFeatures
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.FadeThroughContent
import java.time.Clock
import java.time.Instant
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.toJavaDuration
import kotlin.time.toKotlinDuration

/** The sleep timer's lengths after a time, in minutes, before Custom (docs/playback.md). */
internal val SLEEP_TIMER_PRESETS = listOf(15, 30, 45, 60, 90, 120)

/** What the sleep timer's sheet's buttons add to the time left, in minutes. */
private val SLEEP_TIMER_ADDS = listOf(5, 15, 30)

/** The two ways the sleep timer's sheet sets the timer. */
internal enum class SleepTimerWay {
    /** After a length of time. */
    After,

    /** At a time of day. */
    AtATime,
}

/**
 * The sleep timer set at [time] of day, as a length from [now]: to the next time the clock shows
 * that time, today, or tomorrow for a time already past or the minute it is now, worked out in
 * [now]'s time zone, so that a night the clocks change is counted as it is; at most
 * [LONGEST_SLEEP_TIMER] (docs/playback.md, sleep timer).
 */
internal fun sleepTimerUntil(now: ZonedDateTime, time: LocalTime): Duration =
    java.time.Duration.between(now, nextTimeOfDay(now, time))
        .toKotlinDuration()
        .coerceAtMost(LONGEST_SLEEP_TIMER)

/**
 * The sleep timer's sheet over Now playing while [open] is true, for what [state] has loaded: a
 * live station only, so that it closes when a saved recording or nothing is loaded. Nothing shows
 * until the state is known, as after Android ended the process, when it comes back open.
 */
@Composable
internal fun SleepTimerSheetWhenOpen(
    state: NowPlayingState?,
    model: NowPlayingViewModel,
    navigator: Navigator,
    open: MutableState<Boolean>,
) {
    if (!open.value || state == null) return
    val item = state.item
    if (item !is PlayerItem.LiveStation) {
        SideEffect { open.value = false }
        return
    }
    SleepTimerSheet(
        counting = state.sleepTimerCountsThroughPauses || state.status.offersPause,
        set = state.sleepTimerSet,
        model = model,
        onSetAlarm = {
            open.value = false
            navigator.navigate(Destination.SetAlarm(item.station.id))
        },
        onClose = { open.value = false },
    )
}

/**
 * The sleep timer's sheet (docs/features/player.md, the sleep timer): headed "Sleep timer", with
 * Material's drag handle. While the timer is [set], it shows the time left, when it stops while it
 * is [counting] (or that it holds), +5, +15 and +30 minutes, and Turn off, Change and Done;
 * otherwise, or after Change, the two ways to set it, After and At a time, with Start. Its choices
 * are kept across rotation, and after Android ends the process; under them all, while alarms are
 * on, Set alarm closes it and asks for the time of an alarm with the station ([onSetAlarm]), for
 * who falls asleep to it; it starts at After, with the length the timer was last started with after
 * a time chosen. [onClose] closes it.
 *
 * It keeps the room of the tallest of what it can show, laid out and not drawn, so that it never
 * changes height: Material's sheet follows a change of its content's height a frame late, which
 * would shake what is in it. The two replace each other by fade-through; the running timer has its
 * buttons at the foot of that room.
 */
@Composable
private fun SleepTimerSheet(
    counting: Boolean,
    set: Boolean,
    model: NowPlayingViewModel,
    onSetAlarm: () -> Unit,
    onClose: () -> Unit,
) {
    val remembered by model.sleepTimerMinutes.collectAsStateWithLifecycle()
    val lastMinutes = remembered ?: return
    val title = stringResource(R.string.player_sleep_timer)
    var changing by rememberSaveable { mutableStateOf(false) }
    val choice = rememberSleepTimerChoice(lastMinutes)
    // Read only while set, so that nothing redraws each second otherwise.
    val left =
        if (set) {
            val value by
                model.sleepTimerLeft.collectAsStateWithLifecycle(
                    initialValue = model.sleepTimerLeftNow(),
                )
            value
        } else {
            null
        }
    val page =
        if (left != null && !changing) SleepTimerPage.Running(left, counting)
        else SleepTimerPage.Setting
    val actions =
        RunningActions(
            onAdd = model::extendSleepTimer,
            onTurnOff = {
                model.setSleepTimer(null)
                onClose()
            },
            onChange = { changing = true },
            onDone = onClose,
        )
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
            AtLeastAsTallAs(
                room = {
                    Box {
                        Column { Running(SleepTimerPage.Running(LONGEST_SLEEP_TIMER, true), null) }
                        Column { Setting(choice, model, onClose, measureOnly = true) }
                    }
                },
            ) {
                // What leaves shows what it showed, the time left as it was, while it fades.
                FadeThroughContent(
                    page,
                    Modifier.fillMaxWidth(),
                    contentKey = { it is SleepTimerPage.Running },
                ) { shown ->
                    when (shown) {
                        is SleepTimerPage.Running -> Running(shown, actions)
                        SleepTimerPage.Setting -> Column { Setting(choice, model, onClose) }
                    }
                }
            }
            if (LocalFeatures.current.alarms) SetAlarm(onSetAlarm)
        }
    }
}

/** Set alarm, a text button at the sheet's foot, whatever it shows. */
@Composable
private fun SetAlarm(onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier.fillMaxWidth().padding(horizontal = Dimens.pageMargin).padding(top = 4.dp),
    ) {
        TextButton(
            onClick = onClick,
            shapes = ButtonDefaults.shapes(),
            contentPadding = ButtonDefaults.TextButtonWithIconContentPadding,
        ) {
            Icon(
                painterResource(R.drawable.ic_alarm),
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.IconSize),
            )
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(stringResource(R.string.alarms_set))
        }
    }
}

/** What the sleep timer's sheet shows: the timer running, or the ways to set it. */
private sealed interface SleepTimerPage {
    /** The timer running, with the time [left], and whether it [counting], or holds. */
    data class Running(val left: Duration, val counting: Boolean) : SleepTimerPage

    data object Setting : SleepTimerPage
}

/** What the running timer's buttons do: add time, Turn off, Change and Done. */
private class RunningActions(
    val onAdd: (Duration) -> Unit,
    val onTurnOff: () -> Unit,
    val onChange: () -> Unit,
    val onDone: () -> Unit,
)

/**
 * [content], at least as tall as [room], which is laid out and never placed, so neither drawn nor
 * read: the sheet's room for the tallest of what it shows.
 */
@Composable
private fun AtLeastAsTallAs(room: @Composable () -> Unit, content: @Composable () -> Unit) {
    Layout(
        content = {
            Box(Modifier.clearAndSetSemantics {}) { room() }
            content()
        },
    ) { measurables, constraints ->
        val roomHeight = measurables[0].measure(constraints.copy(minHeight = 0)).height
        val shown =
            measurables[1].measure(
                constraints.copy(minHeight = maxOf(constraints.minHeight, roomHeight)),
            )
        layout(shown.width, shown.height) { shown.placeRelative(0, 0) }
    }
}

/**
 * What the sleep timer's sheet is set to while it sets the timer: the [way], the length chosen
 * after a time ([minutes]), the [time] of day, and whether Custom's window is open
 * ([askingCustom]), each kept across rotation.
 */
private class SleepTimerChoice(
    way: MutableState<SleepTimerWay>,
    minutes: MutableState<Int>,
    askingCustom: MutableState<Boolean>,
    val time: TimePickerState,
) {
    var way by way
    var minutes by minutes
    var askingCustom by askingCustom
}

/**
 * The sheet's choice as it opens: After, [lastMinutes] chosen, and at a time the time that length
 * would stop at, to the next whole minute.
 */
@Composable
private fun rememberSleepTimerChoice(lastMinutes: Int): SleepTimerChoice {
    val clock = LocalClock.current
    val stop = ZonedDateTime.now(clock).plusMinutes(lastMinutes.toLong()).plusSeconds(59)
    return SleepTimerChoice(
        way = rememberSaveable { mutableStateOf(SleepTimerWay.After) },
        minutes = rememberSaveable { mutableStateOf(lastMinutes) },
        askingCustom = rememberSaveable { mutableStateOf(false) },
        time = rememberTimePickerState(initialHour = stop.hour, initialMinute = stop.minute),
    )
}

/**
 * The two ways to set the timer, After and At a time, as the app's choice buttons; under them the
 * lengths, as tiles, or the time, as Material's time input, which replace each other by
 * fade-through in the room of both; then when it would stop, and Start, which sets it, replacing
 * one that runs, and closes the sheet. [measureOnly] lays it out for the sheet's room alone:
 * without Custom's window, the clock read once, and the room of both ways in place of either.
 */
@Composable
private fun Setting(
    choice: SleepTimerChoice,
    model: NowPlayingViewModel,
    onClose: () -> Unit,
    measureOnly: Boolean = false,
) {
    val clock = LocalClock.current
    val now = if (measureOnly) clock.instant() else rememberNow(clock)
    val formats = rememberTimeFormats()
    val resources = LocalResources.current
    ChoiceButtonGroup(
        choices =
            listOf(
                stringResource(R.string.player_sleep_timer_after),
                stringResource(R.string.player_sleep_timer_at_a_time),
            ),
        selected = choice.way.ordinal,
        onSelect = { choice.way = SleepTimerWay.entries[it] },
        modifier = Modifier.padding(horizontal = Dimens.pageMargin),
    )
    val ways = Modifier.fillMaxWidth().padding(top = 16.dp)
    if (measureOnly) {
        Box(ways) { WaysRoom(choice) }
    } else {
        FadeThroughContent(choice.way, ways, room = { WaysRoom(choice) }) { way ->
            when (way) {
                SleepTimerWay.After -> Lengths(choice)
                SleepTimerWay.AtATime -> CentredTimeInput(choice.time)
            }
        }
    }
    val length = choice.length(now, clock)
    FadeThroughContent(
        stringResource(
            R.string.player_sleep_timer_stops,
            formats.stopsAt(now, length),
            formatDuration(resources, length),
        ),
        Modifier.fillMaxWidth().padding(horizontal = Dimens.pageMargin).padding(top = 8.dp),
    ) { line ->
        // In a box, at its start, so that it stands at the sheet's start whatever its own
        // direction, as the title does.
        Box {
            Text(
                line,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    MainButton(
        label = stringResource(R.string.player_sleep_timer_start),
        icon = R.drawable.ic_timer,
        // The time input keeps the last time that is one behind what it shows.
        enabled = choice.way == SleepTimerWay.After || choice.time.isInputValid,
        onClick = {
            when (choice.way) {
                SleepTimerWay.After -> model.setSleepTimerAfter(choice.minutes)
                SleepTimerWay.AtATime ->
                    model.setSleepTimer(
                        choice.length(clock.instant(), clock),
                        countsThroughPauses = true,
                    )
            }
            onClose()
        },
    )
    if (choice.askingCustom && !measureOnly) {
        val number = NumberFormat.getIntegerInstance(LocalConfiguration.current.locales[0])
        NumberDialog(
            title = stringResource(R.string.player_sleep_timer_custom),
            label = stringResource(R.string.player_sleep_timer_minutes),
            detail =
                stringResource(
                    R.string.player_sleep_timer_minutes_range,
                    number.format(SLEEP_TIMER_MINUTES.first),
                    number.format(SLEEP_TIMER_MINUTES.last),
                ),
            range = SLEEP_TIMER_MINUTES,
            initial = choice.minutes,
            confirmLabel = stringResource(R.string.player_sleep_timer_set),
            onConfirm = {
                choice.minutes = it
                choice.askingCustom = false
            },
            onDismiss = { choice.askingCustom = false },
        )
    }
}

/**
 * The room of both ways, the lengths and the time input, laid out and not drawn: the time input
 * here has a state of its own, and takes no focus, which Material's asks for as it is composed.
 */
@Composable
private fun WaysRoom(choice: SleepTimerChoice) {
    val is24Hour = choice.time.is24hour
    val state = remember(is24Hour) { TimePickerState(0, 0, is24Hour) }
    Box(Modifier.focusProperties { canFocus = false }) {
        Lengths(choice)
        CentredTimeInput(state)
    }
}

/**
 * The timer's length as chosen, from [now]: the length chosen, or the time from now to the time.
 */
private fun SleepTimerChoice.length(now: Instant, clock: Clock): Duration =
    when (way) {
        SleepTimerWay.After -> minutes.minutes
        SleepTimerWay.AtATime ->
            sleepTimerUntil(now.atZone(clock.zone), LocalTime.of(time.hour, time.minute))
    }

/**
 * The lengths after a time, as one group of tiles, 15 minutes to 2 hours, each in the widest of the
 * locale's forms in [TILE_WIDTHS] that keeps every tile to one line, and read in full; under them
 * Custom length, a text button, which opens a window for any number of minutes, and reads "Custom:
 * 50 mins" while such a length is chosen, when no tile is.
 */
@Composable
private fun Lengths(choice: SleepTimerChoice) {
    val resources = LocalResources.current
    val chosen = SLEEP_TIMER_PRESETS.indexOf(choice.minutes)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.pageMargin),
    ) {
        ChoiceTiles(
            forms =
                TILE_WIDTHS.map { width ->
                    SLEEP_TIMER_PRESETS.map { formatDuration(resources, it.minutes, width) }
                },
            descriptions = SLEEP_TIMER_PRESETS.map { formatDuration(resources, it.minutes, WIDE) },
            selected = chosen.takeIf { it >= 0 },
            onSelect = { choice.minutes = SLEEP_TIMER_PRESETS[it] },
        )
        TextButton(
            onClick = { choice.askingCustom = true },
            shapes = ButtonDefaults.shapes(),
            contentPadding = ButtonDefaults.TextButtonWithIconContentPadding,
            modifier = Modifier.padding(top = 8.dp),
        ) {
            Icon(
                painterResource(R.drawable.ic_edit),
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.IconSize),
            )
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(
                if (chosen < 0) {
                    stringResource(
                        R.string.player_sleep_timer_custom_length,
                        formatDuration(resources, choice.minutes.minutes),
                    )
                } else {
                    stringResource(R.string.player_sleep_timer_custom)
                },
            )
        }
    }
}

/**
 * The forms of the tiles' lengths, widest first: "1 hour, 30 minutes", "1 hr, 30 mins", "1h 30m".
 */
private val TILE_WIDTHS = listOf(WIDE, SHORT, NARROW)

/**
 * The timer while it runs, as [page] has it: the time left, with when it stops, or that it holds
 * while paused; +5, +15 and +30 minutes; then Turn off, which turns it off and closes the sheet,
 * and Change, which shows the ways to set it again, and under them Done, at the foot of the room it
 * is given, as [actions] do. Without [actions], it is laid out for the sheet's room alone.
 */
@Composable
private fun Running(page: SleepTimerPage.Running, actions: RunningActions?) {
    val shownLeft = page.left
    val resources = LocalResources.current
    Column(verticalArrangement = Arrangement.SpaceBetween) {
        Group {
            item {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier =
                        Modifier.fillMaxWidth()
                            .padding(horizontal = Dimens.pageMargin, vertical = 20.dp),
                ) {
                    TimeLeft(shownLeft)
                    val formats = rememberTimeFormats()
                    FadeThroughContent(
                        if (page.counting) {
                            val now = LocalClock.current.instant()
                            stringResource(
                                R.string.player_sleep_timer_stops_at,
                                formats.stopsAt(now, shownLeft),
                            )
                        } else {
                            stringResource(R.string.player_sleep_timer_held)
                        },
                    ) { line ->
                        Text(
                            line,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            item {
                FlowRow(
                    horizontalArrangement =
                        Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    modifier = Modifier.fillMaxWidth().padding(Dimens.groupMargin),
                ) {
                    SLEEP_TIMER_ADDS.forEach { minutes ->
                        val label =
                            pluralStringResource(
                                R.plurals.player_sleep_timer_add_minutes,
                                minutes,
                                NumberFormat.getIntegerInstance(resources.configuration.locales[0])
                                    .format(minutes),
                            )
                        FilledTonalButton(
                            onClick = { actions?.onAdd?.invoke(minutes.minutes) },
                            shapes = ButtonDefaults.shapes(),
                            contentPadding = ButtonDefaults.ContentPadding,
                            enabled = shownLeft + minutes.minutes <= LONGEST_SLEEP_TIMER,
                        ) {
                            // The label is on the text, read in place of it: on the button, it
                            // would
                            // be read as well as the text.
                            Text(
                                stringResource(
                                    R.string.player_sleep_timer_add,
                                    formatDuration(resources, minutes.minutes),
                                ),
                                Modifier.semantics { contentDescription = label },
                            )
                        }
                    }
                }
            }
        }
        Column {
            TurnOffAndChange(actions)
            MainButton(
                label = stringResource(R.string.player_sleep_timer_done),
                onClick = { actions?.onDone?.invoke() },
                top = 8.dp,
            )
        }
    }
}

/**
 * Turn off and Change, as [actions] do: Material's outlined buttons, side by side, each half the
 * width less the gap between them, or, when a label does not fit its half on one line, as at large
 * text sizes, one above the other, each across the sheet.
 */
@Composable
private fun TurnOffAndChange(actions: RunningActions?) {
    val buttons =
        listOf<Pair<Int, () -> Unit>>(
            R.string.player_sleep_timer_turn_off to { actions?.onTurnOff?.invoke() },
            R.string.player_sleep_timer_change to { actions?.onChange?.invoke() },
        )
    val button: @Composable (Int, Modifier) -> Unit = { index, modifier ->
        val (label, onClick) = buttons[index]
        OutlinedButton(
            onClick = onClick,
            shapes = ButtonDefaults.shapes(),
            contentPadding = ButtonDefaults.ContentPadding,
            modifier = modifier,
        ) {
            Text(stringResource(label), textAlign = TextAlign.Center)
        }
    }
    SideBySideOrElse(
        count = buttons.size,
        // Measured at the width of its label on one line, so that a label that would wrap stacks
        // the buttons instead.
        item = { button(it, Modifier.width(IntrinsicSize.Max)) },
        gap = RunningButtonGap,
        modifier = Modifier.padding(horizontal = Dimens.pageMargin).padding(top = 16.dp),
        sideBySide = {
            Row(horizontalArrangement = Arrangement.spacedBy(RunningButtonGap)) {
                buttons.indices.forEach { button(it, Modifier.weight(1f)) }
            }
        },
        otherwise = {
            Column(verticalArrangement = Arrangement.spacedBy(RunningButtonGap)) {
                buttons.indices.forEach { button(it, Modifier.fillMaxWidth()) }
            }
        },
    )
}

/** The space between Turn off and Change. */
private val RunningButtonGap = 8.dp

/**
 * The time left, as a clock reads it ("29:59"), in the player's largest type. Screen readers read
 * it in minutes, rounded up ("30 mins left"), and, as a polite live region whose text changes only
 * with the minute, hear it once a minute at most, never each second. The region takes the whole
 * width, so that its size, which a new size would announce again, does not change with the digits.
 */
@Composable
private fun TimeLeft(left: Duration) {
    val resources = LocalResources.current
    val minutes = left.inWholeSeconds.plus(59) / 60
    val spoken =
        stringResource(
            R.string.player_sleep_timer_time_left,
            formatDuration(resources, minutes.minutes),
        )
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier.fillMaxWidth().clearAndSetSemantics {
                contentDescription = spoken
                liveRegion = LiveRegionMode.Polite
            },
    ) {
        Text(
            formatClock(left, LocalConfiguration.current.locales[0]),
            style = MaterialTheme.typography.headlineSmall,
        )
    }
}

/**
 * The sheet's one strong action at its foot, Start or Done: a filled button in the accent colour
 * across the sheet, at Material's medium size, [top] below what is above it, its [icon] before its
 * [label] when given, unavailable unless [enabled].
 */
@Composable
internal fun MainButton(
    label: String,
    onClick: () -> Unit,
    @DrawableRes icon: Int? = null,
    top: Dp = 24.dp,
    enabled: Boolean = true,
) {
    val height = ButtonDefaults.MediumContainerHeight
    Button(
        onClick = onClick,
        enabled = enabled,
        shapes = ButtonDefaults.shapesFor(height),
        contentPadding = ButtonDefaults.contentPaddingFor(height, hasStartIcon = icon != null),
        modifier =
            Modifier.fillMaxWidth()
                .padding(horizontal = Dimens.pageMargin)
                .padding(top = top)
                .heightIn(min = height),
    ) {
        if (icon != null) {
            Icon(
                painterResource(icon),
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.iconSizeFor(height)),
            )
            Spacer(Modifier.width(ButtonDefaults.iconSpacingFor(height)))
        }
        Text(label, style = ButtonDefaults.textStyleFor(height))
    }
}

/**
 * The time of day a timer of [length] set at [now] stops at, as the phone shows times, to the
 * nearest minute.
 */
private fun TimeFormats.stopsAt(now: Instant, length: Duration): String =
    time(now.plus(length.toJavaDuration()).plusSeconds(30))

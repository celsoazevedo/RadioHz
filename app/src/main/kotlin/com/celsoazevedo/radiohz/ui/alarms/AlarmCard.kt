package com.celsoazevedo.radiohz.ui.alarms

import android.content.res.Resources
import android.icu.text.MeasureFormat.FormatWidth
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconToggleButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.StationAlarm
import com.celsoazevedo.radiohz.ui.components.ChoiceDialog
import com.celsoazevedo.radiohz.ui.components.ListRow
import com.celsoazevedo.radiohz.ui.components.StationLogo
import com.celsoazevedo.radiohz.ui.format.TimeFormats
import com.celsoazevedo.radiohz.ui.theme.DISABLED_ALPHA
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.Motion
import java.time.DayOfWeek
import java.time.ZonedDateTime
import java.time.format.TextStyle
import kotlinx.coroutines.flow.first

/** What the parts of an alarm's card do. */
internal class AlarmCardActions(
    /** Opens the card, or closes the open one. */
    val onOpen: (Boolean) -> Unit,
    val onSwitch: (Boolean) -> Unit,
    /** Asks for another time. */
    val onTime: () -> Unit,
    /** Opens Choose a station. */
    val onStation: () -> Unit,
    /** Changes the alarm's choices, from those stored. */
    val onChange: ((Alarm) -> Alarm) -> Unit,
    val onTry: () -> Unit,
    val onDelete: () -> Unit,
)

/** Where an alarm's card is between closed and open. */
internal class CardPlace(
    val open: Boolean,
    /** Whether it closes as another opens. */
    val closing: Boolean,
    /** Whether any card closes as another opens, so that their rooms change together. */
    val inStep: Boolean,
    /** The card that was [closing] has closed. */
    val onClosed: () -> Unit,
)

/**
 * An alarm: its time, large, and its switch, named by the time for screen readers. Closed, its
 * station too, and its days for reading, with what else there is to say of when it rings; a tap
 * opens it where it is, with every choice inside, each changed at once, and a tap on its top closes
 * it. One that is off is quieter. Its time is counted from [now]; [ringing] says whether it rings.
 */
@Composable
internal fun AlarmCard(
    alarm: StationAlarm,
    ringing: Boolean,
    now: ZonedDateTime,
    formats: TimeFormats,
    place: CardPlace,
    actions: AlarmCardActions,
    modifier: Modifier = Modifier,
) {
    val colours = MaterialTheme.colorScheme
    val open = place.open
    val card by
        animateColorAsState(
            if (open) colours.surfaceContainerHigh else colours.surfaceContainer,
            Motion.effects(),
        )
    val words = words(alarm.alarm, ringing, now, formats)
    val toggle = { actions.onOpen(!open) }
    val edit = stringResource(R.string.alarms_row_edit)
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = Dimens.groupMargin)
            .padding(top = 8.dp)
            .clip(MaterialTheme.shapes.largeIncreased)
            .background(card)
            .then(
                if (open) Modifier
                else
                    Modifier.clickable(onClickLabel = edit, onClick = toggle).semantics {
                        expand {
                            toggle()
                            true
                        }
                    },
            ),
    ) {
        CardTop(alarm, formats.time(alarm.alarm.time), open, actions, toggle)
        Room(!open, place.inStep) { DaysToRead(alarm.alarm, words) }
        Room(open, place.inStep, onGone = place.onClosed.takeIf { place.closing }) {
            Inside(alarm, words, actions)
        }
    }
}

/**
 * The room of [content] in a card, while it is [visible]. Alone, it is there at once, and its
 * content fades in once the cards below have moved; it goes at once. [inStep] with another card's,
 * it opens and closes on the same spring, so that the cards move with the rooms and never apart
 * from them. Composed visible, as with the page, it shows at once. [onGone] hears once it closed.
 */
@Composable
private fun Room(
    visible: Boolean,
    inStep: Boolean,
    onGone: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val drawn = remember { booleanArrayOf(false) }
    if (visible || inStep) {
        val shown = remember { MutableTransitionState(visible && !drawn[0]) }
        shown.targetState = visible
        if (onGone != null) {
            LaunchedEffect(shown) {
                snapshotFlow { shown.isIdle && !shown.currentState }.first { it }
                onGone()
            }
        }
        AnimatedVisibility(
            shown,
            enter = Motion.openInStep(inStep),
            exit = Motion.closeInStep,
        ) {
            content()
        }
    }
    SideEffect { drawn[0] = true }
}

/**
 * The card's top, the same closed and open but for its end: the [time], the station or, open, the
 * arrow that closes the card, and the switch. Open, the time asks for another, and a tap on the
 * rest closes the card. The station goes under the time when a word of it would not fit beside it,
 * as with large text.
 */
@Composable
private fun CardTop(
    alarm: StationAlarm,
    time: String,
    open: Boolean,
    actions: AlarmCardActions,
    onClose: () -> Unit,
) {
    val colours = MaterialTheme.colorScheme
    val on = alarm.alarm.on
    val name = stringResource(R.string.alarms_switch, time)
    val edit = stringResource(R.string.alarms_row_edit)
    val text = if (on) colours.onSurface else colours.onSurfaceVariant
    val opened by animateFloatAsState(if (open) 1f else 0f, Motion.fastEffects())
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier =
            Modifier.fillMaxWidth()
                .then(
                    if (open)
                        Modifier.clickable(onClick = onClose).semantics {
                            contentDescription = name
                            collapse {
                                onClose()
                                true
                            }
                        }
                    else Modifier,
                )
                .padding(horizontal = CardPadding)
                .padding(top = 8.dp, bottom = 2.dp),
    ) {
        BesideOrUnder(
            time = {
                Text(
                    time,
                    style = MaterialTheme.typography.displaySmall,
                    color = text,
                    modifier =
                        Modifier.clip(MaterialTheme.shapes.small)
                            .then(
                                if (open)
                                    Modifier.clickable(
                                        onClickLabel = edit,
                                        onClick = actions.onTime,
                                    )
                                else Modifier,
                            )
                            .heightIn(min = 48.dp)
                            .wrapContentHeight(),
                )
            },
            // Kept while the card is open, unseen, so that nothing beside it moves.
            station = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier =
                        Modifier.alpha(1f - opened)
                            .then(if (open) Modifier.clearAndSetSemantics {} else Modifier),
                ) {
                    StationLogo(
                        alarm.station,
                        Modifier.size(24.dp).alpha(if (on) 1f else DISABLED_ALPHA),
                    )
                    Text(
                        alarm.station.name,
                        style = MaterialTheme.typography.bodyMedium,
                        color = text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            arrow = { Arrow(Modifier.rotate(180f).alpha(opened)) },
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = on,
            onCheckedChange = actions.onSwitch,
            modifier = Modifier.semantics { contentDescription = name },
        )
    }
}

/**
 * The [time], and the [station] at the other end beside it, or under it when its longest word does
 * not fit there; the [arrow] is at the end of the station's line, in the same room.
 */
@Composable
private fun BesideOrUnder(
    time: @Composable () -> Unit,
    station: @Composable () -> Unit,
    arrow: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Layout(listOf(time, station, arrow), modifier) { (times, stations, arrows), constraints ->
        val width = constraints.maxWidth
        val loose = Constraints(maxWidth = width)
        val first = times.single().measure(loose)
        val left = width - first.width - 12.dp.roundToPx()
        val under = stations.single().minIntrinsicWidth(Constraints.Infinity) > left
        val second = stations.single().measure(if (under) loose else Constraints(maxWidth = left))
        val turned = arrows.single().measure(loose)
        val line = maxOf(second.height, turned.height)
        val height = if (under) first.height + line else maxOf(first.height, line)
        layout(width, height) {
            fun middle(of: Int) = if (under) first.height + (line - of) / 2 else (height - of) / 2
            first.placeRelative(0, if (under) 0 else middle(first.height))
            second.placeRelative(if (under) 0 else width - second.width, middle(second.height))
            turned.placeRelative(width - turned.width, middle(turned.height))
        }
    }
}

/** The arrow that says a card opens, downwards; turned, that it closes. The card itself acts. */
@Composable
private fun Arrow(modifier: Modifier = Modifier) {
    Icon(painterResource(R.drawable.ic_keyboard_arrow_down), contentDescription = null, modifier)
}

/** What a card says of when its alarm rings, in words. */
private class Words(
    /** Its days, or that it rings once and when. */
    val days: String,
    /** That it rings now, or the end of its snooze, in place of its days. */
    val now: String?,
)

@Composable
private fun words(
    alarm: Alarm,
    ringing: Boolean,
    now: ZonedDateTime,
    formats: TimeFormats,
): Words {
    val snoozed = alarm.snoozedUntil?.takeIf { alarm.on && it.isAfter(now.toInstant()) }
    return Words(
        days =
            daysText(
                LocalResources.current,
                LocalConfiguration.current.locales[0],
                alarm.days,
                now,
                alarm.nextRing(now),
            ),
        now =
            when {
                ringing -> stringResource(R.string.alarms_ringing)
                snoozed != null -> stringResource(R.string.alarms_snoozed, formats.time(snoozed))
                else -> null
            },
    )
}

/**
 * The seven days of a closed card as letters, from the first day of the user's week, those the
 * alarm rings on in a circle, read in words; then what the letters do not say, that it rings once,
 * now or at the end of its snooze, and the arrow. It goes under the letters when it does not fit
 * beside them.
 */
@Composable
private fun DaysToRead(alarm: Alarm, words: Words) {
    val colours = MaterialTheme.colorScheme
    val locale = LocalConfiguration.current.locales[0]
    // As large as its letter needs, but seven fit in a card on the narrowest phone.
    val size = with(LocalDensity.current) { 26.sp.toDp() }.coerceAtMost(36.dp)
    val beside = words.now ?: words.days.takeIf { alarm.days.isEmpty() }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
        // A letter without its circle starts about where the time does.
        modifier =
            Modifier.fillMaxWidth()
                .padding(start = CardPadding - 4.dp, end = CardPadding - 4.dp, bottom = 12.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier =
                Modifier.clearAndSetSemantics {
                    if (beside != words.days) text = AnnotatedString(words.days)
                },
        ) {
            weekDays(locale).forEach { day ->
                val rings = day in alarm.days
                Box(
                    contentAlignment = Alignment.Center,
                    modifier =
                        Modifier.size(size)
                            .background(
                                when {
                                    !rings -> Color.Transparent
                                    alarm.on -> colours.primaryContainer
                                    else -> colours.surfaceContainerHighest
                                },
                                CircleShape,
                            ),
                ) {
                    Text(
                        day.getDisplayName(TextStyle.NARROW, locale),
                        style = MaterialTheme.typography.labelMedium,
                        color =
                            if (rings && alarm.on) colours.onPrimaryContainer
                            else colours.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.weight(1f),
        ) {
            Text(
                beside.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                color = if (words.now != null) colours.primary else colours.onSurfaceVariant,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f),
            )
            Arrow()
        }
    }
}

/**
 * What an open card holds under its top: the days, as buttons, and when it rings, in words; its
 * station; its other choices; Delete and Try it.
 */
@Composable
private fun Inside(alarm: StationAlarm, words: Words, actions: AlarmCardActions) {
    val colours = MaterialTheme.colorScheme
    val (set, station) = alarm
    Column(Modifier.fillMaxWidth()) {
        DayButtons(set.days) { day ->
            actions.onChange {
                it.copy(days = if (day in it.days) it.days - day else it.days + day)
            }
        }
        Text(
            words.now ?: words.days,
            style = MaterialTheme.typography.bodyMedium,
            color = if (words.now != null) colours.primary else colours.onSurfaceVariant,
            modifier =
                Modifier.padding(horizontal = CardPadding).padding(top = 6.dp, bottom = 10.dp),
        )
        StationChoiceRow(station, actions.onStation)
        AlarmChoices(set, actions.onChange)
        FlowRow(
            horizontalArrangement = Arrangement.SpaceBetween,
            // The buttons' own padding ends where the card's does.
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
        ) {
            TextButton(
                onClick = actions.onDelete,
                shapes = ButtonDefaults.shapes(),
                contentPadding = ButtonDefaults.TextButtonContentPadding,
                colors = ButtonDefaults.textButtonColors(contentColor = colours.error),
            ) {
                Text(stringResource(R.string.delete))
            }
            TextButton(
                onClick = actions.onTry,
                shapes = ButtonDefaults.shapes(),
                contentPadding = ButtonDefaults.TextButtonContentPadding,
            ) {
                Text(stringResource(R.string.alarms_try))
            }
        }
    }
}

/** The alarm's station, which opens Choose a station, on a surface of its own. */
@Composable
private fun StationChoiceRow(station: Station, onClick: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.padding(horizontal = CardPadding).padding(bottom = 8.dp),
    ) {
        ListRow(
            headline = station.name,
            supporting = stringResource(R.string.alarms_station),
            leading = { StationLogo(station, Modifier.size(Dimens.listRowLogo)) },
            trailing = { Icon(painterResource(R.drawable.ic_chevron_right), null) },
            onClick = onClick,
            onClickLabel = stringResource(R.string.alarms_choose),
        )
    }
}

/**
 * The seven days as Material's icon toggle buttons, from the first day of the locale's week, each
 * with the day's letter, read in full. They keep to the card's padding where the card is wide
 * enough for each to be a 48 dp target, and are no further apart than on a phone. [onToggle] turns
 * a day on or off.
 */
@Composable
private fun DayButtons(chosen: Set<DayOfWeek>, onToggle: (DayOfWeek) -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val colours = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val days = weekDays(locale)
        val side = ((maxWidth - 48.dp * days.size) / 2).coerceIn(0.dp, CardPadding - 4.dp)
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.padding(horizontal = side).widthIn(max = 420.dp).fillMaxWidth(),
        ) {
            days.forEach { day ->
                val full = day.getDisplayName(TextStyle.FULL, locale)
                Box(Modifier.weight(1f, fill = false), contentAlignment = Alignment.Center) {
                    OutlinedIconToggleButton(
                        checked = day in chosen,
                        onCheckedChange = { onToggle(day) },
                        shapes = IconButtonDefaults.toggleableShapes(),
                        colors =
                            IconButtonDefaults.outlinedIconToggleButtonColors(
                                contentColor = colours.onSurfaceVariant,
                                checkedContainerColor = colours.primary,
                                checkedContentColor = colours.onPrimary,
                            ),
                        border = BorderStroke(1.dp, colours.outline).takeIf { day !in chosen },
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

/** A choice of an alarm that opens a window, with its [title] and [icon]. */
private enum class AlarmChoice(val title: Int, @DrawableRes val icon: Int) {
    Snooze(R.string.alarms_snooze, R.drawable.ic_snooze),
    SnoozeLimit(R.string.alarms_snooze_limit, R.drawable.ic_event_repeat),
    Rise(R.string.alarms_rise, R.drawable.ic_volume_up),
    Length(R.string.alarms_play_for, R.drawable.ic_timer);

    /** What [alarm] has chosen, its length of time as long as [width] says. */
    fun text(resources: Resources, alarm: Alarm, width: FormatWidth = FormatWidth.WIDE): String =
        when (this) {
            Snooze -> snoozeText(resources, alarm.snoozeMinutes, width)
            SnoozeLimit -> snoozeLimitText(resources, alarm.snoozeLimit)
            Rise -> riseText(resources, alarm.riseSeconds, width)
            Length -> lengthText(resources, alarm.playMinutes, width)
        }

    /** What the window offers, each as it changes an alarm. */
    val changes: List<(Alarm) -> Alarm>
        get() =
            when (this) {
                Snooze -> Alarm.SNOOZES.map { value -> { it.copy(snoozeMinutes = value) } }
                SnoozeLimit -> Alarm.SNOOZE_LIMITS.map { value -> { it.copy(snoozeLimit = value) } }
                Rise -> Alarm.RISES.map { value -> { it.copy(riseSeconds = value) } }
                Length -> Alarm.LENGTHS.map { value -> { it.copy(playMinutes = value) } }
            }
}

/**
 * The alarm's other choices, as chips: those with a window, each its name and what is chosen, and
 * Vibrate, turned on and off by a tap. [onChange] changes the alarm.
 */
@Composable
private fun AlarmChoices(alarm: Alarm, onChange: ((Alarm) -> Alarm) -> Unit) {
    val resources = LocalResources.current
    val colours = MaterialTheme.colorScheme
    var asking by rememberSaveable { mutableStateOf<AlarmChoice?>(null) }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(horizontal = CardPadding),
    ) {
        AlarmChoice.entries.forEach { choice ->
            AssistChip(
                onClick = { asking = choice },
                label = {
                    ChipLabel(
                        stringResource(choice.title),
                        choice.text(resources, alarm, FormatWidth.SHORT),
                        choice.text(resources, alarm),
                    )
                },
                leadingIcon = {
                    Icon(
                        painterResource(choice.icon),
                        contentDescription = null,
                        modifier = Modifier.size(AssistChipDefaults.IconSize),
                    )
                },
                colors =
                    AssistChipDefaults.assistChipColors(
                        leadingIconContentColor = colours.onSurfaceVariant,
                    ),
                modifier = Modifier.heightIn(min = ChipHeight),
            )
        }
        FilterChip(
            selected = alarm.vibrate,
            onClick = { onChange { it.copy(vibrate = !it.vibrate) } },
            label = { Text(stringResource(R.string.alarms_vibrate)) },
            leadingIcon = {
                Icon(
                    painterResource(
                        if (alarm.vibrate) R.drawable.ic_check else R.drawable.ic_vibration,
                    ),
                    contentDescription = null,
                    modifier = Modifier.size(FilterChipDefaults.IconSize),
                )
            },
            colors = FilterChipDefaults.filterChipColors(iconColor = colours.onSurfaceVariant),
            modifier = Modifier.heightIn(min = ChipHeight),
        )
    }
    asking?.let { choice ->
        val offered = choice.changes.map { change -> change(alarm) }
        ChoiceDialog(
            title = stringResource(choice.title),
            choices = offered.map { choice.text(resources, it) },
            selected = offered.indexOf(alarm),
            onSelect = {
                asking = null
                onChange(choice.changes[it])
            },
            onDismiss = { asking = null },
        )
    }
}

/**
 * A chip's label: the choice's [name], quieter, then the [value] chosen, under it when the two do
 * not fit on a line. The value is read in full, as [spoken].
 */
@Composable
private fun ChipLabel(name: String, value: String, spoken: String) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            name,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { contentDescription = name },
        )
        Text(value, Modifier.semantics { contentDescription = spoken })
    }
}

/** The padding of a card's sides. */
private val CardPadding = 16.dp

/**
 * The height of a chip, in a 48 dp target: taller than Material's, as they are lines of their own.
 */
private val ChipHeight = 40.dp

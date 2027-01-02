package com.celsoazevedo.radiohz.ui.alarms

import android.content.res.Resources
import android.icu.text.MeasureFormat.FormatWidth
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconToggleButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.selected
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
import com.celsoazevedo.radiohz.data.model.AlarmChoices
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.StationAlarm
import com.celsoazevedo.radiohz.ui.components.ChoiceTiles
import com.celsoazevedo.radiohz.ui.components.Group
import com.celsoazevedo.radiohz.ui.components.Headline
import com.celsoazevedo.radiohz.ui.components.ItemMenu
import com.celsoazevedo.radiohz.ui.components.ListRow
import com.celsoazevedo.radiohz.ui.components.LocalWindowLayout
import com.celsoazevedo.radiohz.ui.components.MenuEntry
import com.celsoazevedo.radiohz.ui.components.SelectionTick
import com.celsoazevedo.radiohz.ui.components.SideBySideOrElse
import com.celsoazevedo.radiohz.ui.components.StationLogo
import com.celsoazevedo.radiohz.ui.components.itemClickable
import com.celsoazevedo.radiohz.ui.components.menuPlace
import com.celsoazevedo.radiohz.ui.components.rememberMenuPlace
import com.celsoazevedo.radiohz.ui.format.TimeFormats
import com.celsoazevedo.radiohz.ui.theme.CrossfadeContent
import com.celsoazevedo.radiohz.ui.theme.DISABLED_ALPHA
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.KeptRoom
import com.celsoazevedo.radiohz.ui.theme.Motion
import com.celsoazevedo.radiohz.ui.theme.RingShape
import com.celsoazevedo.radiohz.ui.theme.WithFocusRing
import com.celsoazevedo.radiohz.ui.theme.startEdge
import java.time.DayOfWeek
import java.time.ZonedDateTime
import java.time.format.TextStyle
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first

/** What the parts of an alarm's card do. */
internal class AlarmCardActions(
    /** Opens the card, or closes the open one. */
    val onOpen: (Boolean) -> Unit,
    val onSwitch: (Boolean) -> Unit,
    /** Asks for another time. */
    val onTime: () -> Unit,
    /** Opens the sheet that chooses the station. */
    val onStation: () -> Unit,
    /** Changes the alarm's choices, from those stored. */
    val onChange: ((Alarm) -> Alarm) -> Unit,
    val onTry: () -> Unit,
    val onDelete: () -> Unit,
    /** Starts selecting, with this alarm selected. */
    val onSelect: () -> Unit,
    /** While selecting, selects the alarm or leaves it out. */
    val onTick: () -> Unit,
)

/** Where an alarm's card is between closed and open. */
internal class CardPlace(
    val open: Boolean,
    /** Whether it closes as another opens. */
    val closing: Boolean,
    /** Whether any card closes as another opens, so that their rooms change together. */
    val inStep: Boolean,
    /** The card that was [closing] has closed, or has gone from the page. */
    val onClosed: () -> Unit,
    /** The open card begins, or has ended, to change its height as its choices open and close. */
    val onResizing: (Boolean) -> Unit,
)

/**
 * An alarm: its time, large, and its switch, named by the time for screen readers. Closed, its
 * station too, and its days for reading, with what else there is to say of when it rings; a tap
 * opens it where it is, with every choice inside, each changed at once, and a tap on its top closes
 * it. Press and hold, or a right-click, on the closed card or the open one's top opens its menu:
 * Select, Try it, Delete. One that is off is quieter. Its time is counted from [now]; [ringing]
 * says whether it rings. While [ticked] is not null, the page is selecting: the card, closed, shows
 * its tick in place of its switch, is highlighted while ticked, and a tap, or press and hold,
 * selects it or leaves it out.
 */
@Composable
internal fun AlarmCard(
    alarm: StationAlarm,
    ringing: Boolean,
    now: ZonedDateTime,
    formats: TimeFormats,
    place: CardPlace,
    actions: AlarmCardActions,
    ticked: Boolean?,
    modifier: Modifier = Modifier,
) {
    val colours = MaterialTheme.colorScheme
    val open = place.open
    val words = words(alarm.alarm, ringing, now, formats)
    val toggle = { actions.onOpen(!open) }
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    val menuPlace = rememberMenuPlace()
    val openMenu = {
        menuPlace.takePress()
        menuOpen = true
    }
    val tapLabel =
        stringResource(
            when (ticked) {
                null -> R.string.alarms_row_edit
                true -> R.string.deselect
                false -> R.string.select
            },
        )
    val holdLabel = if (ticked != null) tapLabel else stringResource(R.string.open_menu)
    Box(
        modifier
            .fillMaxWidth()
            .padding(horizontal = LocalWindowLayout.current.groupMargin)
            .padding(top = 8.dp)
            .menuPlace(menuPlace, onOpen = { if (ticked == null) menuOpen = true }),
    ) {
        Column(
            Modifier.fillMaxWidth()
                .clip(MaterialTheme.shapes.largeIncreased)
                .background(
                    when {
                        ticked == true -> colours.secondaryContainer
                        open -> colours.surfaceContainerHigh
                        else -> colours.surfaceContainer
                    },
                )
                .then(
                    if (open) Modifier
                    else
                        Modifier.itemClickable(
                                onClick = if (ticked != null) actions.onTick else toggle,
                                onClickLabel = tapLabel,
                                onLongClick = if (ticked != null) actions.onTick else openMenu,
                                onLongClickLabel = holdLabel,
                                ringShape = MaterialTheme.shapes.largeIncreased,
                            )
                            .semantics {
                                if (ticked != null) selected = ticked
                                else
                                    expand {
                                        toggle()
                                        true
                                    }
                            },
                ),
        ) {
            CardTop(
                alarm,
                formats.time(alarm.alarm.time),
                place,
                actions,
                ticked,
                onClose = toggle,
                onHold = openMenu,
            )
            Room(!open, place.inStep) { DaysToRead(alarm.alarm, words, ticked == true) }
            Room(open, place.inStep, onGone = place.onClosed.takeIf { place.closing }) {
                Inside(alarm, words, place.onResizing, actions)
            }
        }
        ItemMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
            place = menuPlace,
            sections = cardMenu(actions) { menuOpen = false },
        )
    }
}

/** The press-and-hold menu of an alarm's card. [close] closes it. */
@Composable
private fun cardMenu(actions: AlarmCardActions, close: () -> Unit): List<List<MenuEntry>> {
    fun entry(text: String, icon: Int, destructive: Boolean = false, action: () -> Unit) =
        MenuEntry(text, icon, destructive = destructive) {
            close()
            action()
        }
    return listOf(
        listOf(
            entry(
                stringResource(R.string.select),
                R.drawable.ic_check_circle,
                action = actions.onSelect,
            ),
            entry(
                stringResource(R.string.alarms_try),
                R.drawable.ic_alarm,
                action = actions.onTry,
            ),
        ),
        listOf(
            entry(
                stringResource(R.string.delete),
                R.drawable.ic_delete,
                destructive = true,
                action = actions.onDelete,
            ),
        ),
    )
}

/**
 * The room of [content] in a list of cards, while it is [visible]. Alone, it is there at once, and
 * its content fades in once the cards below have moved; it goes at once. [inStep] with another
 * card's, it opens and closes on the same spring, so that the cards move with the rooms and never
 * apart from them. Composed visible, as with the page, it shows at once. [onGone] hears once it
 * closed, or left the page before it had.
 */
@Composable
internal fun Room(
    visible: Boolean,
    inStep: Boolean = false,
    onGone: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val drawn = remember { booleanArrayOf(false) }
    if (visible || inStep) {
        val shown = remember { MutableTransitionState(visible && !drawn[0]) }
        shown.targetState = visible
        if (onGone != null) {
            LaunchedEffect(shown) {
                try {
                    snapshotFlow { shown.isIdle && !shown.currentState }.first { it }
                } finally {
                    onGone()
                }
            }
        }
        AnimatedVisibility(
            shown,
            modifier = Modifier.notPressedWhile(shown) { !shown.isIdle },
            enter = Motion.openInStep(inStep),
            exit = Motion.closeInStep,
        ) {
            content()
        }
    }
    SideEffect { drawn[0] = true }
}

/**
 * Keeps presses from this while [held], which reads the state [of]: the second tap of a double tap
 * would land on what came under the finger, unseen, as Delete. A drag still scrolls.
 */
internal fun Modifier.notPressedWhile(of: Any, held: () -> Boolean): Modifier =
    pointerInput(of) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (held()) event.changes.filter { it.changedToDown() }.forEach { it.consume() }
            }
        }
    }

/**
 * The card's top: the [time], the arrow that says whether the card opens or closes, closed the
 * station, and the switch. The arrow keeps to the time, away from the switch: a finger that misses
 * it must not turn the alarm off. Open, the time asks for another, and a tap on the rest closes the
 * card, and press and hold calls [onHold]. The station goes under the time when a word of it would
 * not fit beside it, as with large text. While [ticked] is not null, the tick is in the switch's
 * room, and the arrow is hidden.
 */
@Composable
private fun CardTop(
    alarm: StationAlarm,
    time: String,
    place: CardPlace,
    actions: AlarmCardActions,
    ticked: Boolean?,
    onClose: () -> Unit,
    onHold: () -> Unit,
) {
    val colours = MaterialTheme.colorScheme
    val open = place.open
    val on = alarm.alarm.on
    val name = stringResource(R.string.alarms_switch, time)
    val edit = stringResource(R.string.alarms_row_edit)
    val menu = stringResource(R.string.open_menu)
    val text =
        when {
            ticked == true -> colours.onSecondaryContainer
            on -> colours.onSurface
            else -> colours.onSurfaceVariant
        }
    // As the rooms of the card's content, so that the cards below move with this one too.
    val line = animateFloatAsState(if (open) 0f else 1f, Motion.lineInStep(place.inStep))
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier =
            Modifier.fillMaxWidth()
                .then(
                    if (open)
                        Modifier.itemClickable(
                                onClick = onClose,
                                onLongClick = onHold,
                                onLongClickLabel = menu,
                                ringShape = MaterialTheme.shapes.largeIncreased,
                            )
                            .semantics {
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    // A little wider than the time, whose figures are at its edges.
                    WithFocusRing(
                        RingShape(corner = 12.dp, sides = (-8).dp),
                        Modifier.weight(1f, fill = false),
                    ) { interactions ->
                        Text(
                            time,
                            style = MaterialTheme.typography.displaySmall,
                            color = text,
                            modifier =
                                Modifier.clip(MaterialTheme.shapes.small)
                                    .then(
                                        if (open)
                                            Modifier.itemClickable(
                                                onClick = actions.onTime,
                                                onClickLabel = edit,
                                                onLongClick = onHold,
                                                onLongClickLabel = menu,
                                                interactionSource = interactions,
                                            )
                                        else Modifier,
                                    ),
                        )
                    }
                    // Its room is kept, so that the time keeps its lines.
                    CrossfadeContent(ticked == null, room = { Arrow(open) }) {
                        if (it) Arrow(open)
                    }
                }
            },
            station = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = if (open) Modifier.clearAndSetSemantics {} else Modifier,
                ) {
                    // Not alpha(), which has no layer at 1f: a layer added and taken away while the
                    // station is not placed, in an open card, leaves the logo dimmed.
                    StationLogo(
                        alarm.station,
                        Modifier.size(24.dp).graphicsLayer(alpha = if (on) 1f else DISABLED_ALPHA),
                    )
                    Text(
                        alarm.station.name,
                        style = MaterialTheme.typography.bodyMedium,
                        color = text,
                        textAlign = startEdge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            stationShown = !open,
            line = { line.value },
            modifier = Modifier.weight(1f),
        )
        CrossfadeContent(
            ticked,
            contentKey = { it != null },
            room = { Switch(on, {}) },
        ) {
            if (it != null) SelectionTick(it)
            else
                Switch(
                    checked = on,
                    onCheckedChange = actions.onSwitch,
                    modifier = Modifier.semantics { contentDescription = name },
                )
        }
    }
}

/** The arrow of a card: down when a tap opens it, up when it closes the [open] one. */
@Composable
private fun Arrow(open: Boolean) {
    Icon(
        painterResource(R.drawable.ic_keyboard_arrow_down),
        contentDescription = null,
        modifier = Modifier.rotate(if (open) 180f else 0f),
    )
}

/**
 * The [time], and the [station] at the other end beside it, or under it when its longest word does
 * not fit there. Not [stationShown], it still has its room beside the time, so that the time keeps
 * its place; under it, its line has as much of its height as [line] says, from 0 to 1.
 */
@Composable
private fun BesideOrUnder(
    time: @Composable () -> Unit,
    station: @Composable () -> Unit,
    stationShown: Boolean,
    line: () -> Float,
    modifier: Modifier = Modifier,
) {
    Layout(listOf(time, station), modifier.clipToBounds()) { (times, stations), constraints ->
        val width = constraints.maxWidth
        val loose = Constraints(maxWidth = width)
        val first = times.single().measure(loose)
        val left = width - first.width - 12.dp.roundToPx()
        val under = stations.single().minIntrinsicWidth(Constraints.Infinity) > left
        val second = stations.single().measure(if (under) loose else Constraints(maxWidth = left))
        val height =
            if (under) first.height + (second.height * line()).roundToInt()
            else maxOf(first.height, second.height)
        layout(width, height) {
            first.placeRelative(0, if (under) 0 else (height - first.height) / 2)
            if (stationShown && under) second.placeRelative(0, first.height)
            else if (stationShown)
                second.placeRelative(width - second.width, (height - second.height) / 2)
        }
    }
}

/** What a card says of when its alarm rings, in words. */
private class Words(
    /** Its days, or that it rings once and when. */
    val days: String,
    /** What [days] is once the alarm is switched on or off. */
    val daysSwitched: String,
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
    val resources = LocalResources.current
    val locale = LocalConfiguration.current.locales[0]
    fun days(alarm: Alarm) = daysText(resources, locale, alarm.days, now, alarm.nextRing(now))
    return Words(
        days = days(alarm),
        daysSwitched = days(alarm.copy(on = !alarm.on)),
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
 * now or at the end of its snooze. It goes under the letters when it does not fit beside them. On a
 * [highlighted] card all but the letters in a circle is in the highlight's own colour.
 */
@Composable
private fun DaysToRead(alarm: Alarm, words: Words, highlighted: Boolean) {
    val colours = MaterialTheme.colorScheme
    val quiet = if (highlighted) colours.onSecondaryContainer else colours.onSurfaceVariant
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
                .padding(start = CardPadding - 4.dp, end = CardPadding, bottom = 12.dp),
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
                                    // The highlight is too near the usual circle.
                                    alarm.on && highlighted -> colours.secondary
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
                            when {
                                !rings -> quiet
                                alarm.on && highlighted -> colours.onSecondary
                                alarm.on -> colours.onPrimaryContainer
                                else -> colours.onSurfaceVariant
                            },
                        maxLines = 1,
                    )
                }
            }
        }
        if (beside != null) {
            val style = MaterialTheme.typography.bodyMedium
            // Room for what it says of an alarm that rings once both on and off, so that it stays
            // beside the letters, or under them, as the alarm is switched.
            KeptRoom(
                room = {
                    if (alarm.days.isEmpty()) {
                        Text(words.days, style = style)
                        Text(words.daysSwitched, style = style)
                    }
                },
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    beside,
                    style = style,
                    color = if (words.now != null && !highlighted) colours.primary else quiet,
                    textAlign = TextAlign.End,
                )
            }
        }
    }
}

/**
 * What an open card holds under its top: the days, as buttons, and when it rings, in words; a group
 * of its station and its other choices; Delete and Try it.
 */
@Composable
private fun Inside(
    alarm: StationAlarm,
    words: Words,
    onResizing: (Boolean) -> Unit,
    actions: AlarmCardActions,
) {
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
                Modifier.padding(horizontal = CardPadding).padding(top = 6.dp, bottom = 2.dp),
        )
        AlarmChoices(set, station, onResizing, actions)
        CardButtons(actions.onDelete, actions.onTry)
    }
}

/**
 * Delete and Try it, tonal, each half the card, or one above the other when a label does not fit
 * its half on one line, as at large text sizes.
 */
@Composable
private fun CardButtons(onDelete: () -> Unit, onTry: () -> Unit) {
    val colours = MaterialTheme.colorScheme
    val button =
        @Composable { index: Int, modifier: Modifier ->
            val delete = index == 0
            Button(
                onClick = if (delete) onDelete else onTry,
                shapes = ButtonDefaults.shapes(),
                contentPadding = ButtonDefaults.ContentPadding,
                colors =
                    ButtonDefaults.buttonColors(
                        if (delete) colours.errorContainer else colours.primaryContainer,
                        if (delete) colours.onErrorContainer else colours.onPrimaryContainer,
                    ),
                modifier = modifier,
            ) {
                Text(stringResource(if (delete) R.string.delete else R.string.alarms_try))
            }
        }
    SideBySideOrElse(
        count = 2,
        // Measured at the width of its label on one line.
        item = { button(it, Modifier.width(IntrinsicSize.Max)) },
        gap = ButtonGap,
        modifier = Modifier.padding(horizontal = CardPadding).padding(top = 8.dp, bottom = 12.dp),
        sideBySide = {
            Row(horizontalArrangement = Arrangement.spacedBy(ButtonGap)) {
                repeat(2) { button(it, Modifier.weight(1f)) }
            }
        },
        otherwise = { Column { repeat(2) { button(it, Modifier.fillMaxWidth()) } } },
    )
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
                    ) {
                        // The day in place of its letter: the button's own would be read before it.
                        Text(
                            day.getDisplayName(TextStyle.NARROW, locale),
                            modifier = Modifier.semantics { contentDescription = full },
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/** One of the choices of how an alarm rings, with its [title] and [icon]. */
internal enum class AlarmChoice(val title: Int, @DrawableRes val icon: Int) {
    Snooze(R.string.alarms_snooze, R.drawable.ic_snooze),
    SnoozeLimit(R.string.alarms_snooze_limit, R.drawable.ic_event_repeat),
    Rise(R.string.alarms_rise, R.drawable.ic_volume_up),
    Length(R.string.alarms_play_for, R.drawable.ic_timer);

    /** What [chosen] says of it, a length of time as long as [width] says. */
    fun text(
        resources: Resources,
        chosen: AlarmChoices,
        width: FormatWidth = FormatWidth.WIDE,
    ): String =
        when (this) {
            Snooze -> snoozeText(resources, chosen.snoozeMinutes, width)
            SnoozeLimit -> snoozeLimitText(resources, chosen.snoozeLimit)
            Rise -> riseText(resources, chosen.riseSeconds, width)
            Length -> lengthText(resources, chosen.playMinutes, width)
        }

    /** What there is to choose from, each as it changes the choices. */
    val changes: List<(AlarmChoices) -> AlarmChoices>
        get() =
            when (this) {
                Snooze -> Alarm.SNOOZES.map { value -> { it.copy(snoozeMinutes = value) } }
                SnoozeLimit -> Alarm.SNOOZE_LIMITS.map { value -> { it.copy(snoozeLimit = value) } }
                Rise -> Alarm.RISES.map { value -> { it.copy(riseSeconds = value) } }
                Length -> Alarm.LENGTHS.map { value -> { it.copy(playMinutes = value) } }
            }
}

/**
 * The alarm's [station], which opens the sheet that chooses it, and its other choices, a group of
 * rows on the card, each choice with what is chosen at its end. A tap on one opens what there is to
 * choose from under it, as tiles, and closes any other; it stays open as one is chosen. Vibrate is
 * a switch. [onResizing] hears as the rows begin and end to move.
 */
@Composable
private fun AlarmChoices(
    alarm: Alarm,
    station: Station,
    onResizing: (Boolean) -> Unit,
    actions: AlarmCardActions,
) {
    var open by rememberSaveable { mutableStateOf<AlarmChoice?>(null) }
    val rooms =
        AlarmChoice.entries.map { choice ->
            val room = remember { MutableTransitionState(open == choice) }
            room.apply { targetState = open == choice }
        }
    val intoView = remember { BringIntoViewRequester() }
    val first = remember { booleanArrayOf(true) }
    // Not as another row is tapped before the rooms are still, which goes on resizing the card.
    DisposableEffect(Unit) { onDispose { onResizing(false) } }
    LaunchedEffect(open) {
        snapshotFlow { rooms.all { it.isIdle } }.first { it }
        onResizing(false)
        if (open != null && !first[0]) intoView.bringIntoView()
        first[0] = false
    }
    Group(
        Modifier.padding(horizontal = CardPadding),
        margin = 0.dp,
        colour = MaterialTheme.colorScheme.surface,
    ) {
        item {
            ListRow(
                headline = station.name,
                supporting = stringResource(R.string.alarms_station),
                leading = { StationLogo(station, Modifier.size(Dimens.listRowLogo)) },
                trailing = { Icon(painterResource(R.drawable.ic_chevron_right), null) },
                onClick = actions.onStation,
                onClickLabel = stringResource(R.string.alarms_choose),
            )
        }
        AlarmChoice.entries.forEachIndexed { index, choice ->
            item {
                Column(
                    if (open == choice) Modifier.bringIntoViewRequester(intoView) else Modifier,
                ) {
                    ChoiceHead(choice, alarm, open == choice) {
                        onResizing(true)
                        open = choice.takeIf { it != open }
                    }
                    AnimatedVisibility(
                        rooms[index],
                        modifier = Modifier.notPressedWhile(rooms[index]) { !rooms[index].isIdle },
                        enter = Motion.openInStep(true),
                        exit = Motion.closeInStep,
                    ) {
                        ChoiceValues(choice, alarm, actions.onChange)
                    }
                }
            }
        }
        item {
            CardRow(
                R.drawable.ic_vibration,
                Modifier.toggleable(alarm.vibrate, role = Role.Switch) {
                    actions.onChange { it.copy(vibrate = !it.vibrate) }
                },
            ) {
                Headline(
                    stringResource(R.string.alarms_vibrate),
                    Modifier.weight(1f),
                    maxLines = Int.MAX_VALUE,
                )
                Switch(checked = alarm.vibrate, onCheckedChange = null)
            }
        }
    }
}

/**
 * The row of a [choice]: its name, and what [alarm] has chosen at the row's end, read in full, or
 * under the name when the two do not fit on a line. A tap calls [onToggle], which opens it or, when
 * it is [open], closes it, as screen readers hear.
 */
@Composable
private fun ChoiceHead(
    choice: AlarmChoice,
    alarm: Alarm,
    open: Boolean,
    onToggle: () -> Unit,
) {
    val resources = LocalResources.current
    val spoken = choice.text(resources, alarm.choices)
    CardRow(
        choice.icon,
        Modifier.clickable(role = Role.Button, onClick = onToggle).semantics {
            val toggle = {
                onToggle()
                true
            }
            if (open) collapse(action = toggle) else expand(action = toggle)
        },
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f),
        ) {
            Headline(
                stringResource(choice.title),
                Modifier.padding(end = 12.dp),
                maxLines = Int.MAX_VALUE,
            )
            Text(
                choice.text(resources, alarm.choices, FormatWidth.SHORT),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.semantics { contentDescription = spoken },
            )
        }
    }
}

/** What there is to choose from for [choice], as tiles, the one [alarm] has chosen. */
@Composable
private fun ChoiceValues(
    choice: AlarmChoice,
    alarm: Alarm,
    onChange: ((Alarm) -> Alarm) -> Unit,
) {
    val resources = LocalResources.current
    val offered = choice.changes.map { change -> change(alarm.choices) }
    ChoiceTiles(
        forms = listOf(offered.map { choice.text(resources, it, FormatWidth.SHORT) }),
        descriptions = offered.map { choice.text(resources, it) },
        selected = offered.indexOf(alarm.choices),
        onSelect = { chosen -> onChange { it.with(choice.changes[chosen](it.choices)) } },
        modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 12.dp),
    )
}

/** A row of the card's group: [icon], then [content]; [modifier] says what a tap does. */
@Composable
private fun CardRow(
    @DrawableRes icon: Int,
    modifier: Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        content()
    }
}

/** The padding of a card's sides. */
private val CardPadding = 16.dp

/** The space between Delete and Try it. */
private val ButtonGap = 8.dp

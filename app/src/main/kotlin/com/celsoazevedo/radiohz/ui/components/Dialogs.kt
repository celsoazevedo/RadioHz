package com.celsoazevedo.radiohz.ui.components

import android.icu.text.NumberFormat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLengthReject
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.then
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.TimePickerDialogDefaults
import androidx.compose.material3.TimePickerDisplayMode
import androidx.compose.material3.TimePickerLayoutType
import androidx.compose.material3.TimePickerSelectionMode
import androidx.compose.material3.TimePickerState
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.validation.webAddressOrNull

/**
 * Asks before doing something that cannot be taken back: [title], marked as a heading, [text], a
 * button labelled [dismissLabel], Cancel unless given, that calls [onDismiss], and a button
 * labelled [confirmLabel] that calls [onConfirm]. Delete history's question, Delete, deleting what
 * is selected, Import and Record's "Start recording?" use it, and so does saving a station the user
 * adds after a problem is found, with Edit and Save anyway; ending a recording uses
 * [EndRecordingDialog].
 */
@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismissLabel: String = stringResource(R.string.cancel),
) {
    DialogFrame(
        title = title,
        onDismiss = onDismiss,
        dismissLabel = dismissLabel,
        confirmButton = {
            DialogButton(confirmLabel, onConfirm)
        },
    ) {
        Text(text)
    }
}

/**
 * Asks before an action would end the recording in progress (docs/playback.md, ending a recording):
 * Exit, playing another station or playing a saved recording, when `PlayerState.wouldEndRecording`
 * says so, Stop, and casting ([endingRecording]). [confirmLabel] names the action: "Exit", "Play",
 * "Stop", "Cast", "Turn off". Cancelling leaves everything as it was.
 */
@Composable
fun EndRecordingDialog(confirmLabel: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    ConfirmDialog(
        title = stringResource(R.string.end_recording_title),
        text = stringResource(R.string.end_recording_text),
        confirmLabel = confirmLabel,
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

/**
 * [act], which asks first with [EndRecordingDialog] while it [ends] the recording in progress, and
 * otherwise acts at once. The question stays through a rotation, and goes without acting once there
 * is no recording for [act] to end. For what casting ends; the player's own commands ask through
 * [PlayerActions].
 */
@Composable
fun endingRecording(ends: Boolean, confirmLabel: String, act: () -> Unit): () -> Unit {
    var asking by rememberSaveable { mutableStateOf(false) }
    if (asking && ends) {
        EndRecordingDialog(
            confirmLabel = confirmLabel,
            onConfirm = {
                asking = false
                act()
            },
            onDismiss = { asking = false },
        )
    } else if (asking) {
        SideEffect { asking = false }
    }
    return { if (ends) asking = true else act() }
}

/**
 * One choice among a few, as a window: [title], marked as a heading, then each of [choices] as a
 * [ChoiceRow] in the window's group of options ([DialogOptions]), [selected] chosen and
 * highlighted, read as one group of radio buttons; and Cancel, which calls [onDismiss], as Back and
 * a tap outside do. Tapping a row calls [onSelect] with its index; the caller closes the window. A
 * choice with a detail in [details], at its index, shows it under its name, as Start page's
 * Automatic does. A [note] about all the choices goes over them, as Converted format's does.
 * Settings' Start page and Keep history, the choices of Settings › Playback and Settings ›
 * Recording options, and Sources' Update the list use it.
 */
@Composable
fun ChoiceDialog(
    title: String,
    choices: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
    details: List<String?> = emptyList(),
    note: String? = null,
) {
    DialogFrame(title = title, onDismiss = onDismiss, confirmButton = {}) {
        if (note != null) Text(note, Modifier.padding(bottom = NoteGap))
        DialogOptions(choices, Modifier.selectableGroup()) { index, choice ->
            ChoiceRow(
                label = choice,
                selected = index == selected,
                onClick = { onSelect(index) },
                detail = details.getOrNull(index),
            )
        }
    }
}

/** The space between a window's note and its choices. */
private val NoteGap = 16.dp

/**
 * A whole number from [range], as a window: [title], marked as a heading, then Material's outlined
 * field labelled [label], holding [initial] as it opens, or nothing when it is null, with [detail]
 * under it, in the error colour while the field holds a number outside [range]. The field takes
 * digits only, no more than [range]'s last has, and the focus as the window opens, so that the
 * keyboard, of digits, comes up. Then Cancel, which calls [onDismiss], as Back and a tap outside
 * do, and a button labelled [confirmLabel], which calls [onConfirm] with the number and is enabled
 * only while the field holds one from [range]; the keyboard's Done does the same. What is typed is
 * kept across rotation. The sleep timer's Custom length uses it.
 */
@Composable
fun NumberDialog(
    title: String,
    label: String,
    detail: String,
    range: IntRange,
    initial: Int?,
    confirmLabel: String,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    val digits =
        remember(locale) {
            NumberFormat.getIntegerInstance(locale).apply { isGroupingUsed = false }
        }
    val field = rememberTextFieldState(initial?.let(digits::format).orEmpty())
    val number = field.text.toString().toIntOrNull()?.takeIf { it in range }
    val confirm: () -> Unit = { if (number != null) onConfirm(number) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    DialogFrame(
        title = title,
        onDismiss = onDismiss,
        confirmButton = {
            DialogButton(confirmLabel, confirm, number != null)
        },
    ) {
        OutlinedTextField(
            state = field,
            // Its outline in the window's secondary text colour, which stands 4.5:1 from the
            // window, as the text it holds is judged; Material's outline does not.
            colors =
                OutlinedTextFieldDefaults.colors(
                    unfocusedBorderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            label = { Text(label) },
            supportingText = { Text(detail) },
            isError = field.text.isNotEmpty() && number == null,
            lineLimits = TextFieldLineLimits.SingleLine,
            inputTransformation =
                InputTransformation.maxLengthReject(range.last.toString().length).then {
                    if (!asCharSequence().all(Char::isDigit)) revertAllChanges()
                },
            keyboardOptions =
                KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            onKeyboardAction = { confirm() },
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
        )
    }
}

/**
 * A time of day, as a window: [title], marked as a heading, then [detail] of the time chosen, in
 * words, then Material's clock, starting at [hour]:[minute], the hour first; then Cancel, which
 * calls [onDismiss], as Back and a tap outside do, and a button labelled [confirmLabel], which
 * calls [onConfirm] with the time. Material's switch, beside [detail], puts its time input in the
 * clock's place, for typing: the clock's numbers are five minutes apart, and the minutes between
 * them need a drag. A window without the room for the clock ([clockFits]) has the input alone.
 * While what is typed is not a time, the input shows the error, [detail] is empty and the button is
 * unavailable; the clock then starts from the last time that was one. The time and the way it is
 * given are kept across rotation and when Android ends the app in the background. The page of
 * alarms uses it.
 */
@Composable
fun TimeDialog(
    title: String,
    hour: Int,
    minute: Int,
    detail: (hour: Int, minute: Int) -> String,
    confirmLabel: String,
    onConfirm: (hour: Int, minute: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val time = rememberTimePickerState(initialHour = hour, initialMinute = minute)
    var typing by rememberSaveable { mutableStateOf(false) }
    val clockFits = clockFits(time.is24hour)
    DialogFrame(
        title = title,
        onDismiss = onDismiss,
        confirmButton = {
            DialogButton(confirmLabel, { onConfirm(time.hour, time.minute) }, time.isInputValid)
        },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        ) {
            Text(
                if (time.isInputValid) detail(time.hour, time.minute) else "",
                Modifier.weight(1f),
            )
            if (clockFits) {
                TimePickerDialogDefaults.DisplayModeToggle(
                    onDisplayModeChange = {
                        // Material keeps what was typed apart from the time its clock shows, and
                        // it would still be no time: setting the time puts it in its place.
                        time.hour = time.hour
                        time.minute = time.minute
                        typing = !typing
                    },
                    displayMode =
                        if (typing) TimePickerDisplayMode.Input else TimePickerDisplayMode.Picker,
                )
            }
        }
        // Into the window's own padding: on the narrowest phone AM and PM would not fit beside the
        // hour and the minute between it.
        Box(
            Modifier.layout { input, constraints ->
                val more = 12.dp.roundToPx()
                val wider = constraints.copy(maxWidth = constraints.maxWidth + 2 * more)
                val placed = input.measure(wider)
                layout(constraints.maxWidth, placed.height) { placed.place(-more, 0) }
            },
        ) {
            if (clockFits && !typing) {
                CentredClock(time)
            } else {
                TypedTime(time)
            }
        }
    }
}

/** Material's time input for [time], which comes without the keyboard, the minutes chosen. */
@Composable
private fun TypedTime(time: TimePickerState) {
    // Material's hour field, while it is chosen, moves on to the minutes when it is touched, and
    // what is typed for the hour would go into the minutes (Material 3 1.5.0,
    // `TimeInputTransformation`). With the minutes chosen first, touching the hour chooses it.
    remember(time) { time.also { it.selection = TimePickerSelectionMode.Minute } }
    // Material's time input takes the focus as it is composed, which would raise the keyboard over
    // the window: it can take it once it is there.
    var there by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withFrameNanos {}
        there = true
    }
    Box(Modifier.focusProperties { canFocus = there }) { CentredTimeInput(time) }
}

/**
 * Material's clock for [state], centred, in its standard colours. With 12-hour times in the form
 * whose AM and PM are 56 by 56 dp: in the standard one they are 52 by 38 dp, too small a target
 * (Material 3 1.5.0, `VerticalClockDisplay`).
 */
@Composable
private fun CentredClock(state: TimePickerState) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        if (state.is24hour) {
            TimePicker(state, layoutType = TimePickerLayoutType.Vertical)
        } else {
            TimePicker(
                state,
                TimePickerDefaults.shapes(),
                colors = TimePickerDefaults.colors(),
                layoutType = TimePickerLayoutType.Vertical,
            )
        }
    }
}

/**
 * Whether the window has room for the whole clock between its title and its buttons and, with
 * 12-hour times, for AM and PM beside the hour and the minute, and for their text in them.
 */
@Composable
private fun clockFits(is24hour: Boolean): Boolean {
    val window = LocalConfiguration.current
    return window.screenHeightDp >= CLOCK_HEIGHT_DP &&
        (is24hour ||
            window.screenWidthDp >= CLOCK_12_WIDTH_DP && window.fontScale <= CLOCK_12_FONT_SCALE)
}

private const val CLOCK_HEIGHT_DP = 600
private const val CLOCK_12_WIDTH_DP = 360
private const val CLOCK_12_FONT_SCALE = 1.3f

/**
 * A web address, as a window: [title], marked as a heading, then Material's outlined field labelled
 * [label], as [NumberDialog]'s, holding [initial] as it opens, the cursor at its end, and taking
 * the focus, so that the keyboard for web addresses comes up. Then Cancel, which calls [onDismiss],
 * as Back and a tap outside do, and a button labelled [confirmLabel], which checks the address: one
 * the address check accepts goes to [onConfirm] in its canonical form; otherwise, an empty field
 * included, [error] shows under the field, in the error colour, read with it, until the text
 * changes. The keyboard's Done does the same. What is typed, and the error, are kept across
 * rotation and when Android ends the app in the background. The station form's From the web uses
 * it.
 */
@Composable
fun AddressDialog(
    title: String,
    label: String,
    initial: String,
    error: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val field = rememberTextFieldState(initial)
    // The text last refused, so that the error shows until the text changes.
    var refused by rememberSaveable { mutableStateOf<String?>(null) }
    val text = field.text.toString()
    val confirm: () -> Unit = {
        val address = webAddressOrNull(text)
        if (address != null) onConfirm(address.toString()) else refused = text
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    DialogFrame(
        title = title,
        onDismiss = onDismiss,
        confirmButton = {
            DialogButton(confirmLabel, confirm)
        },
    ) {
        OutlinedTextField(
            state = field,
            colors =
                OutlinedTextFieldDefaults.colors(
                    unfocusedBorderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            label = { Text(label) },
            supportingText = if (text == refused) ({ Text(error) }) else null,
            isError = text == refused,
            lineLimits = TextFieldLineLimits.SingleLine,
            keyboardOptions =
                KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
            onKeyboardAction = { confirm() },
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
        )
    }
}

/**
 * Some of a few, as a window: [title], marked as a heading, then each of [options] as a checkbox
 * row in the window's group of options ([DialogOptions]), ticked as [checked] says, each read as a
 * checkbox with its state, the whole row toggling it and calling [onCheck] with its index and its
 * new state; then Cancel, which calls [onDismiss], as Back and a tap outside do, and a button
 * labelled [confirmLabel], which calls [onConfirm] and needs something ticked. Delete history uses
 * it.
 */
@Composable
fun CheckboxDialog(
    title: String,
    options: List<String>,
    checked: List<Boolean>,
    onCheck: (Int, Boolean) -> Unit,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    DialogFrame(
        title = title,
        onDismiss = onDismiss,
        confirmButton = {
            DialogButton(confirmLabel, onConfirm, checked.any { it })
        },
    ) {
        DialogOptions(options) { index, option ->
            val ticked = checked[index]
            ListRow(
                headline = option,
                leading = { Checkbox(checked = ticked, onCheckedChange = null) },
                onClick = { onCheck(index, !ticked) },
                modifier =
                    Modifier.semantics {
                        role = Role.Checkbox
                        toggleableState = ToggleableState(ticked)
                    },
            )
        }
    }
}

/**
 * The one frame of every window in the app (docs/design-system.md, states, messages and dialogs):
 * Material's alert dialog in its own colours, shape and type, with [title] as its heading, then
 * [content], which scrolls inside the window when the window is too short for it, as at large text
 * sizes, while the title and the buttons stay; then the buttons: [confirmButton], at the end, and
 * Cancel, or [dismissLabel], beside it, which calls [onDismiss], as Back and a tap outside do.
 */
@Composable
private fun DialogFrame(
    title: String,
    onDismiss: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissLabel: String = stringResource(R.string.cancel),
    content: @Composable () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, Modifier.semantics { heading() }) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { content() } },
        confirmButton = confirmButton,
        dismissButton = {
            DialogButton(dismissLabel, onDismiss)
        },
    )
}

/** A window's button: Material's text button labelled [label], which calls [onClick]. */
@Composable
private fun DialogButton(label: String, onClick: () -> Unit, enabled: Boolean = true) {
    TextButton(
        onClick = onClick,
        shapes = ButtonDefaults.shapes(),
        contentPadding = ButtonDefaults.TextButtonContentPadding,
        enabled = enabled,
    ) {
        Text(label)
    }
}

/**
 * The options of a window, the one look of a window's choices: a [Group] with an item for each of
 * [options], drawn by [row] from its index and text, inset only by the window's own padding.
 */
@Composable
private fun DialogOptions(
    options: List<String>,
    modifier: Modifier = Modifier,
    row: @Composable (Int, String) -> Unit,
) {
    Group(modifier, margin = 0.dp) {
        options.forEachIndexed { index, option -> item { row(index, option) } }
    }
}

package com.celsoazevedo.radiohz.ui.components

import android.content.ClipData
import android.os.Build
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.ui.format.formatCount
import java.text.BreakIterator
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/**
 * The app's one snackbar host, which the frame shows above the mini player and the bottom bar, on
 * whichever page is open. Screens show their messages with it, for example "Harbour Jazz removed
 * from favourites" with Undo: `showSnackbar(message, actionLabel = undo)`.
 */
val LocalSnackbarHostState =
    staticCompositionLocalOf<SnackbarHostState> {
        error("The app frame provides the snackbar host")
    }

/**
 * A message in the app's snackbar host: Material's snackbar in the menus' look, their colour, their
 * edge, their shape and their shadow ([snackbarColours], [EdgedSnackbar]), with its action on a
 * line of its own under the message where the message's longest word would not fit beside the
 * action, as with large text on a small phone, so that the message wraps only between words.
 * Whether it fits is measured, not worked out from Material's layout: the snackbar with its action
 * beside the message is measured first, never shown and hidden from screen readers, with the
 * message laid out apart in the width Material's layout gives its text. A long message goes after
 * [LONG_MESSAGE_MILLIS] rather than Material's 10 seconds, lengthened as Material does when
 * Android's Time to take action setting asks for longer; a short one keeps Material's 4 seconds.
 */
@Composable
fun MessageSnackbar(data: SnackbarData) {
    val accessibility = LocalAccessibilityManager.current
    if (data.visuals.duration == SnackbarDuration.Long) {
        LaunchedEffect(data) {
            val hasAction = data.visuals.actionLabel != null
            delay(
                accessibility?.calculateRecommendedTimeoutMillis(
                    LONG_MESSAGE_MILLIS,
                    containsIcons = true,
                    containsText = true,
                    containsControls = hasAction,
                ) ?: LONG_MESSAGE_MILLIS,
            )
            data.dismiss()
        }
    }
    val label =
        data.visuals.actionLabel ?: return EdgedSnackbar(Modifier) { Text(data.visuals.message) }
    val message = data.visuals.message
    val room = remember { WordRoom() }
    val measured: @Composable () -> Unit = {
        ActionSnackbar(data, label, onNewLine = false, Modifier.clearAndSetSemantics {}) {
            WordsWhole(message, room)
        }
    }
    val beside: @Composable () -> Unit = {
        ActionSnackbar(data, label, onNewLine = false) { Text(message) }
    }
    val onNewLine: @Composable () -> Unit = {
        ActionSnackbar(data, label, onNewLine = true) { Text(message) }
    }
    SubcomposeLayout { constraints ->
        subcompose(SnackbarSlot.Measured, measured).forEach { it.measure(constraints) }
        val shown =
            if (room.fits) subcompose(SnackbarSlot.Beside, beside)
            else subcompose(SnackbarSlot.OnNewLine, onNewLine)
        val placeables = shown.map { it.measure(constraints) }
        layout(placeables.maxOf { it.width }, placeables.maxOf { it.height }) {
            placeables.forEach { it.place(0, 0) }
        }
    }
}

/** How long a long message shows, before Android's Time to take action setting. */
private const val LONG_MESSAGE_MILLIS = 6_000L

/**
 * The snackbar for [data], whose action [label] is a text button beside the message or, if
 * [onNewLine], under it ([EdgedSnackbar]).
 */
@Composable
private fun ActionSnackbar(
    data: SnackbarData,
    label: String,
    onNewLine: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colours = snackbarColours()
    EdgedSnackbar(
        modifier,
        action = {
            TextButton(
                onClick = data::performAction,
                shapes = ButtonDefaults.shapes(),
                contentPadding = ButtonDefaults.TextButtonContentPadding,
                colors = ButtonDefaults.textButtonColors(contentColor = colours.action),
            ) {
                Text(label)
            }
        },
        actionOnNewLine = onNewLine,
        content = content,
    )
}

/**
 * Material's snackbar in the snackbar's colours ([snackbarColours]), in the shape of a menu's group
 * alone (`MenuDefaults.standaloneGroupShape`), with the menus' edge around it, following its shape
 * ([menuEdge]), and their shadow (`MenuDefaults.ShadowElevation`, 3 dp); 12 dp around it, as
 * Material's own snackbar for a [SnackbarData] has. The edge is drawn over the snackbar's
 * container, as Material's snackbar takes no border of its own. Material's snackbar casts a deeper
 * shadow of its own (6 dp) and takes no other: the menus' shadow is cast around it, clipped to its
 * shape, which hides Material's.
 */
@Composable
private fun EdgedSnackbar(
    modifier: Modifier,
    action: (@Composable () -> Unit)? = null,
    actionOnNewLine: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colours = snackbarColours()
    val shape = MenuDefaults.standaloneGroupShape
    Snackbar(
        modifier =
            modifier
                .padding(12.dp)
                .shadow(MenuDefaults.ShadowElevation, shape, clip = true)
                .border(menuEdge(), shape),
        action = action,
        actionOnNewLine = actionOnNewLine,
        shape = shape,
        containerColor = colours.container,
        contentColor = colours.content,
        content = content,
    )
}

/** The snackbar's colours in the theme shown ([snackbarColours]). */
@Composable
private fun snackbarColours(): SnackbarColours = snackbarColours(MaterialTheme.colorScheme)

/**
 * The snackbar's colours in [scheme], from its roles, so that the snackbar follows the theme, the
 * mode, pure black and the contrast level (docs/design-system.md, which colour roles to use): the
 * menus' fill ([menuFill]); its text in `onSecondaryContainer` and its action in the accent of the
 * app menu's Exit, the strongest that reads on the fill ([menuAccentColour]).
 */
internal fun snackbarColours(scheme: ColorScheme): SnackbarColours =
    SnackbarColours(menuFill(scheme), scheme.onSecondaryContainer, menuAccentColour(scheme))

/** The colours of [MessageSnackbar]: its [container], its text ([content]) and its [action]. */
internal class SnackbarColours(val container: Color, val content: Color, val action: Color)

/**
 * Takes no room and shows nothing: records in [room] whether [message], in the text style and the
 * width it is given, breaks its lines only where a line may break, never inside a word.
 */
@Composable
private fun WordsWhole(message: String, room: WordRoom) {
    val measurer = rememberTextMeasurer()
    val style = LocalTextStyle.current
    Layout { _, constraints ->
        val lines = measurer.measure(message, style, constraints = constraints.copy(minWidth = 0))
        val breaks = BreakIterator.getLineInstance().apply { setText(message) }
        room.fits = (0 until lines.lineCount - 1).all { breaks.isBoundary(lines.getLineEnd(it)) }
        layout(0, 0) {}
    }
}

/** Whether a message keeps its words whole beside its action, as last measured. */
private class WordRoom {
    var fits = true
}

/** The parts [MessageSnackbar] composes: the one measured, and the one shown. */
private enum class SnackbarSlot {
    Measured,
    Beside,
    OnNewLine,
}

/**
 * What the frame's snackbars keep clear of at the bottom of the page shown, besides the mini player
 * and the bottom bar: [aboveBottom] pixels from the page's bottom edge. Now playing, whose controls
 * are at its bottom, sets it to the height from the top of its controls down, so that a message
 * sits above them; it is 0 for every other page. The frame provides one with
 * [LocalSnackbarHostState]; a screen shown without the frame has none.
 */
@Stable
class SnackbarRoom {
    var aboveBottom by mutableIntStateOf(0)
}

/** The frame's [SnackbarRoom], or null without the frame. */
val LocalSnackbarRoom = staticCompositionLocalOf<SnackbarRoom?> { null }

/**
 * Shows each message [owed] gives in [snackbars], as its [text], one at a time, for the snackbar's
 * long duration, while the app is on screen, and calls [onShown] with it once its snackbar has
 * gone, whether its action was taken or not. A message with an [actionLabel] shows that action,
 * which calls [onAction] with it. One cut short because the app left the screen shows again next
 * time. The frame's messages that outlast a page: the player's, the database's replacement and the
 * backup transfers' outcomes.
 */
@Composable
fun <T : Any> OwedMessages(
    owed: Flow<T?>,
    snackbars: SnackbarHostState,
    text: (T) -> Int,
    onShown: suspend (T) -> Unit,
    actionLabel: (T) -> Int? = { null },
    onAction: (T) -> Unit = {},
) {
    val resources = LocalResources.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // The latest, as whether a message has an action may change while the app is shown.
    val label by rememberUpdatedState(actionLabel)
    val act by rememberUpdatedState(onAction)
    LaunchedEffect(owed, snackbars, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            owed.filterNotNull().collect { message ->
                val result =
                    snackbars.showSnackbar(
                        resources.getString(text(message)),
                        actionLabel = label(message)?.let(resources::getString),
                        duration = SnackbarDuration.Long,
                    )
                if (result == SnackbarResult.ActionPerformed) act(message)
                onShown(message)
            }
        }
    }
}

/**
 * Shows [message], a screen's one-off message such as "Could not make the change.", in the app's
 * snackbar while it is not null, then calls [onShown], which clears it in the view model's state
 * (docs/architecture.md, screens and view models). A message cut short because the screen left
 * stays in the state and shows again when it returns.
 */
@Composable
fun SnackbarMessage(message: String?, onShown: () -> Unit) {
    val snackbars = LocalSnackbarHostState.current
    val shown by rememberUpdatedState(onShown)
    LaunchedEffect(message) {
        if (message != null) {
            snackbars.showSnackbar(message)
            shown()
        }
    }
}

/**
 * A screen's one-off message in its view model's state, which [SnackbarMessage] shows: a [Text],
 * such as "Could not make the change. Please try again.", or a [Count] with its noun, such as "3
 * songs deleted", from a plural resource whose placeholder is the count.
 */
sealed interface ScreenMessage {
    data class Text(@get:StringRes val text: Int) : ScreenMessage

    data class Count(@get:PluralsRes val noun: Int, val count: Int) : ScreenMessage
}

/** Shows [message] in the app's snackbar while it is not null, as the one for a string does. */
@Composable
fun SnackbarMessage(message: ScreenMessage?, onShown: () -> Unit) {
    val resources = LocalResources.current
    SnackbarMessage(
        when (message) {
            null -> null
            is ScreenMessage.Text -> stringResource(message.text)
            is ScreenMessage.Count -> formatCount(resources, message.noun, message.count)
        },
        onShown,
    )
}

/**
 * The copy button on a song (docs/features/history.md, copying): puts [text] on the clipboard and
 * shows a tick for 2 seconds. Android 13 and later confirm a copy themselves; on Android 10 to 12
 * the app shows "Copied" in a snackbar. [contentDescription] names the action and what it copies,
 * for example "Copy Low Tide", since a list shows many; while the tick shows, TalkBack reads
 * "Copied" as its state.
 */
@Composable
fun CopyButton(text: String, contentDescription: String, modifier: Modifier = Modifier) {
    val clipboard = LocalClipboard.current
    val snackbars = LocalSnackbarHostState.current
    val copiedMessage = stringResource(R.string.copied)
    val scope = rememberCoroutineScope()
    var copied by rememberSaveable(text) { mutableStateOf(false) }
    if (copied) {
        LaunchedEffect(Unit) {
            delay(COPIED_TICK_MILLIS)
            copied = false
        }
    }
    IconButton(
        onClick = {
            copied = true
            scope.launch {
                clipboard.setClipEntry(ClipData.newPlainText(text, text).toClipEntry())
                if (Build.VERSION.SDK_INT < 33) {
                    snackbars.showSnackbar(copiedMessage, duration = SnackbarDuration.Short)
                }
            }
        },
        shapes = IconButtonDefaults.shapes(),
        modifier = modifier.semantics { if (copied) stateDescription = copiedMessage },
    ) {
        Icon(
            painterResource(if (copied) R.drawable.ic_check else R.drawable.ic_content_copy),
            contentDescription = contentDescription,
            tint =
                if (copied) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** How long the copy button shows its tick. */
private const val COPIED_TICK_MILLIS = 2000L

/**
 * A small node that screen readers hear [text] from once, as it is set, without the focus moving: a
 * polite live region, there before [text] is, since a live region is announced when what it holds
 * changes, not when it appears. Clearing [text] says nothing. For something starting that the page
 * shows in other ways too, as a backup transfer or an update of the Icecast directory's list, where
 * a live region on what shows it would be read again at each change. Laid beside a row rather than
 * in it, it stays its own item, so the row does not take it in.
 */
@Composable
fun Announcement(text: String?, modifier: Modifier = Modifier) {
    Box(
        modifier.size(ANNOUNCEMENT_SIZE).clearAndSetSemantics {
            liveRegion = LiveRegionMode.Polite
            if (text != null) contentDescription = text
        },
    )
}

/** The side of an [Announcement]: the height of the backup transfer's line, which holds one. */
private val ANNOUNCEMENT_SIZE = 4.dp

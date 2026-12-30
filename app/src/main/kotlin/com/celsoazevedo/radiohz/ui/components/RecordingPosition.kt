package com.celsoazevedo.radiohz.ui.components

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerProgress
import com.celsoazevedo.radiohz.playback.PlayerState
import com.celsoazevedo.radiohz.playback.RadioPlayer
import com.celsoazevedo.radiohz.ui.format.formatClock
import com.celsoazevedo.radiohz.ui.theme.DISABLED_ALPHA
import com.celsoazevedo.radiohz.ui.theme.focusFromKeyboard
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull

/** How far the buttons either side of Play move a saved recording. */
val RECORDING_SKIP = 10.seconds

/** The test tag of [RecordingPosition], the slider and its times, which follow the recording. */
const val RECORDING_POSITION_TAG = "recording_position"

/**
 * The position in [recording], four times a second while it plays, only while the player has it
 * loaded: once another item is loaded it sends nothing more, so that a player still showing the
 * recording, as one fading out, keeps its last position rather than the next item's zero. The
 * player publishes a new item before its progress. It ticks, so it stays out of a view model's
 * state, and only the position collects it.
 */
fun RadioPlayer.recordingPosition(recording: Recording): Flow<Duration> =
    combine(state, progress) { state, progress -> positionIn(recording, state, progress) }
        .filterNotNull()
        .distinctUntilChanged()

/**
 * Where [recording] is now, read at once: the position [recordingPosition] sends, or zero while the
 * player does not have it loaded. A slider composed at once, as after a rotation, starts here.
 */
fun RadioPlayer.recordingPositionNow(recording: Recording): Duration =
    positionIn(recording, state.value, progress.value) ?: Duration.ZERO

/** The position in [recording] that [progress] gives, or null when [state] has not loaded it. */
private fun positionIn(recording: Recording, state: PlayerState, progress: PlayerProgress) =
    progress.position.takeIf {
        (state.item as? PlayerItem.SavedRecording)?.recording?.id == recording.id
    }

/**
 * Moves [recording] to [position], kept within its stored length; only while the player has it
 * loaded, so that a slider let go after another item was loaded moves nothing.
 */
fun RadioPlayer.seekRecording(recording: Recording, position: Duration) {
    val item = state.value.item as? PlayerItem.SavedRecording
    if (item?.recording?.id != recording.id) return
    seekTo(position.coerceIn(Duration.ZERO, recording.duration))
}

/**
 * Moves [recording] [by] from where it is now, as the slider shows it: back 10 seconds, or forward
 * 10 seconds ([RECORDING_SKIP]), no further than the start or the stored end.
 */
fun RadioPlayer.skipRecording(recording: Recording, by: Duration) =
    seekRecording(recording, minOf(progress.value.position, recording.duration) + by)

/**
 * A plain slider over the [recording]'s stored length, with the time played and the length under
 * it, read by screen readers as "16:42 of 32:10". [position] is the player's ([recordingPosition]),
 * collected only while the player has the recording loaded; null otherwise, when the slider is
 * disabled at the start. [startAt] is where the player is as the slider is composed
 * ([recordingPositionNow]), so that its first frame shows that rather than the start; only its
 * value when [position] is first collected counts. While dragged it shows the time asked for, and
 * [onSeek] moves there when it is let go. It is not mirrored right to left: a position in a
 * recording follows the direction of the recording, not of the language, so the start is on the
 * left.
 */
@Composable
fun RecordingPosition(
    recording: Recording,
    position: Flow<Duration>?,
    startAt: Duration,
    onSeek: (Duration) -> Unit,
    modifier: Modifier = Modifier,
) {
    val played =
        if (position != null) {
            val value by position.collectAsStateWithLifecycle(initialValue = startAt)
            value
        } else {
            Duration.ZERO
        }
    val length = recording.duration
    var dragged by remember(recording.id) { mutableStateOf<Float?>(null) }
    val shown = dragged?.let { (it * 1000).toLong().milliseconds } ?: played.coerceAtMost(length)
    val locale = LocalConfiguration.current.locales[0]
    val shownText = formatClock(shown, locale)
    val lengthText = formatClock(length, locale)
    val label = stringResource(R.string.recording_position)
    val where = stringResource(R.string.recording_position_of, shownText, lengthText)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(modifier.testTag(RECORDING_POSITION_TAG)) {
            val slider =
                rememberSliderState(
                    trackRange = 0f..(length.inWholeMilliseconds / 1000f).coerceAtLeast(1f),
                )
            slider.value = shown.inWholeMilliseconds / 1000f
            Slider(
                state = slider,
                onValueChange = { dragged = it },
                onValueChangeFinished = {
                    dragged?.let { onSeek((it * 1000).toLong().milliseconds) }
                    dragged = null
                },
                enabled = position != null,
                modifier =
                    Modifier.fillMaxWidth()
                        .focusFromKeyboard()
                        // Disabled, the slider takes no drag of its own; this still holds a drag
                        // along it, so that a drag meant for the slider does not change a pager's
                        // page, as History's tab.
                        .draggable(
                            rememberDraggableState {},
                            Orientation.Horizontal,
                            enabled = position == null,
                        )
                        .semantics {
                            contentDescription = label
                            stateDescription = where
                        },
            )
            // The slider reads these, so they are not read again.
            Row(Modifier.fillMaxWidth().clearAndSetSemantics {}) {
                Text(
                    text = shownText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = lengthText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * Back 10 seconds, or with [forward] Forward 10 seconds, labelled so; disabled unless [enabled]. A
 * side button of a player's [sizes]: a rounded square filled in the tonal buttons' colours, whether
 * enabled or not.
 */
@Composable
fun SkipButton(forward: Boolean, enabled: Boolean, onClick: () -> Unit, sizes: PlayerButtonSizes) {
    val scheme = MaterialTheme.colorScheme
    IconButton(
        onClick = onClick,
        enabled = enabled,
        colors =
            IconButtonDefaults.iconButtonColors(
                containerColor = scheme.secondaryContainer,
                contentColor = scheme.onSecondaryContainer,
                disabledContainerColor = scheme.secondaryContainer,
                disabledContentColor = scheme.onSecondaryContainer.copy(alpha = DISABLED_ALPHA),
            ),
        shapes = sizes.sideShapes,
        modifier = Modifier.size(sizes.side),
    ) {
        Icon(
            painterResource(if (forward) R.drawable.ic_forward_10 else R.drawable.ic_replay_10),
            contentDescription =
                stringResource(
                    if (forward) R.string.recording_forward_10 else R.string.recording_back_10,
                ),
            modifier = Modifier.size(sizes.sideIcon),
        )
    }
}

package com.celsoazevedo.radiohz.ui.alarms

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.ui.theme.Motion
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Stop, as a button in the middle of a track that slides to either side (docs/features/alarms.md):
 * let go near an end it stops the alarm, and before that it goes back, so that no brush of the hand
 * stops it. For who cannot drag, a tap asks for a second one, and the second stops; a screen reader
 * has a plain button. The line under it, in [hintColour], says what to do next.
 */
@Composable
internal fun StopSlider(onStop: () -> Unit, hintColour: Color, modifier: Modifier = Modifier) {
    val colours = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    var trackWidth by remember { mutableIntStateOf(0) }
    var buttonWidth by remember { mutableIntStateOf(0) }
    val edge = with(LocalDensity.current) { EdgeGap.toPx() }
    val reach = ((trackWidth - buttonWidth) / 2f - edge).coerceAtLeast(0f)
    var offset by remember { mutableFloatStateOf(0f) }
    var goingBack by remember { mutableStateOf<Job?>(null) }
    val past by
        remember(reach) { derivedStateOf { reach > 0 && abs(offset) >= reach * FAR_ENOUGH } }
    var tapped by remember { mutableStateOf(false) }
    LaunchedEffect(past) {
        if (past) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
    }
    LaunchedEffect(tapped) {
        if (tapped) {
            delay(SECOND_TAP_MS)
            tapped = false
        }
    }
    val track by
        animateColorAsState(
            if (past) colours.primary else colours.primaryContainer,
            Motion.fastEffects(),
            label = "track",
        )
    val button by
        animateColorAsState(
            if (past) colours.onPrimary else colours.primary,
            Motion.fastEffects(),
            label = "button",
        )
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier.fillMaxWidth()
                    .heightIn(min = TrackHeight)
                    .background(track, CircleShape)
                    .onSizeChanged { trackWidth = it.width },
        ) {
            Arrows(if (past) colours.onPrimary else colours.onPrimaryContainer)
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier.padding(horizontal = LeastTravel)
                        .absoluteOffset { IntOffset(offset.roundToInt(), 0) }
                        .onSizeChanged { buttonWidth = it.width }
                        .heightIn(min = TrackHeight - EdgeGap * 2)
                        .widthIn(min = 156.dp)
                        .clip(CircleShape)
                        .background(button)
                        .draggable(
                            rememberDraggableState { delta ->
                                offset = (offset + delta).coerceIn(-reach, reach)
                            },
                            Orientation.Horizontal,
                            onDragStarted = {
                                goingBack?.cancel()
                                tapped = false
                            },
                            onDragStopped = {
                                if (past) {
                                    onStop()
                                } else {
                                    goingBack = launch {
                                        animate(offset, 0f, animationSpec = Motion.spatial()) {
                                            value,
                                            _ ->
                                            offset = value
                                        }
                                    }
                                }
                            },
                        )
                        // One press of a screen reader or a switch is meant: it needs no second.
                        .semantics {
                            onClick {
                                onStop()
                                true
                            }
                        }
                        .clickable(role = Role.Button) { if (tapped) onStop() else tapped = true }
                        .padding(horizontal = 24.dp),
            ) {
                Text(
                    stringResource(R.string.stop),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (past) colours.primary else colours.onPrimary,
                    // A long word at a large text size becomes smaller rather than cut.
                    autoSize = TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = 26.sp),
                    maxLines = 1,
                )
            }
        }
        Text(
            stringResource(
                when {
                    past -> R.string.alarms_let_go
                    tapped -> R.string.alarms_tap_again
                    else -> R.string.alarms_slide
                },
            ),
            style = MaterialTheme.typography.bodyLarge,
            color = hintColour,
            textAlign = TextAlign.Center,
            // It speaks of sliding, which a screen reader's button does not need.
            modifier = Modifier.padding(top = 12.dp).clearAndSetSemantics {},
        )
    }
}

/** The arrows at both ends, fading outwards; they point the same way in every language. */
@Composable
private fun Arrows(colour: Color) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        ) {
            ArrowsRight(colour, Modifier.rotate(180f))
            ArrowsRight(colour)
        }
    }
}

@Composable
private fun ArrowsRight(colour: Color, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy((-12).dp)) {
        listOf(1f, 0.65f, 0.35f).forEach { alpha ->
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = colour,
                modifier = Modifier.size(24.dp).alpha(alpha),
            )
        }
    }
}

private val TrackHeight = 96.dp

/** Between the button and the track's edge. */
private val EdgeGap = 8.dp

/** The room at each side that the longest word leaves the button to slide in. */
private val LeastTravel = 60.dp

/** How much of the way to an end stops the alarm once let go. */
private const val FAR_ENOUGH = 0.8f

/** How long a tap waits for the second. */
private const val SECOND_TAP_MS = 3_000L

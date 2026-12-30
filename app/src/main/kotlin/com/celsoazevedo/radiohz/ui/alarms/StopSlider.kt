package com.celsoazevedo.radiohz.ui.alarms

import android.animation.ValueAnimator
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.preferredFrameRate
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
import androidx.compose.ui.util.lerp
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
    val reach by rememberUpdatedState(((trackWidth - buttonWidth) / 2f - edge).coerceAtLeast(0f))
    var offset by remember { mutableFloatStateOf(0f) }
    var goingBack by remember { mutableStateOf<Job?>(null) }
    val past by remember {
        derivedStateOf { reach > 0 && abs(offset) >= reach * FAR_ENOUGH }
    }
    val stop by rememberUpdatedState(onStop)
    val scope = rememberCoroutineScope()
    fun goBack() {
        goingBack = scope.launch {
            animate(offset, 0f, animationSpec = Motion.spatial()) { value, _ -> offset = value }
        }
    }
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
        )
    val button by
        animateColorAsState(
            if (past) colours.onPrimary else colours.primary,
            Motion.fastEffects(),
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
                        // Not draggable(), which ends a drag Android took away as one let go.
                        .pointerInput(Unit) {
                            detectHorizontalDragGestures(
                                onDragStart = {
                                    goingBack?.cancel()
                                    tapped = false
                                },
                                onDragEnd = { if (past) stop() else goBack() },
                                onDragCancel = ::goBack,
                            ) { _, by ->
                                offset = (offset + by).coerceIn(-reach, reach)
                            }
                        }
                        // One press of a screen reader or a switch is meant: it needs no second.
                        .semantics {
                            onClick {
                                onStop()
                                true
                            }
                        }
                        .clickable(
                            interactionSource = null,
                            indication = ripple(focusRingShape = CircleShape),
                            role = Role.Button,
                        ) {
                            if (tapped) onStop() else tapped = true
                        }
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

/**
 * The arrows at both ends, which glide from the button towards the edges, the way it slides, and
 * are still with Android's animations off. They point the same way in every language.
 */
@Composable
private fun Arrows(colour: Color) {
    val moves = ValueAnimator.areAnimatorsEnabled()
    val turn =
        if (moves) rememberInfiniteTransition().animateFloat(0f, 1f, Motion.arrows()) else null
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier =
                Modifier.fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .preferredFrameRate(if (moves) 30f else 0f)
                    .graphicsLayer(),
        ) {
            ArrowsRight(colour, { turn?.value ?: 0f }, Modifier.rotate(180f))
            ArrowsRight(colour, { turn?.value ?: 0f })
        }
    }
}

/**
 * Three arrows to the right, each fainter than the one before. In a [turn], from 0 to 1, each moves
 * on to the next one's place as another appears behind them and the last fades out, so that a turn
 * ends where the next begins. The turn is read only as they are drawn.
 */
@Composable
private fun ArrowsRight(colour: Color, turn: () -> Float, modifier: Modifier = Modifier) {
    val arrow = painterResource(R.drawable.ic_chevron_right)
    Spacer(
        modifier.size(width = ArrowSize + ArrowStep * 2, height = ArrowSize).drawBehind {
            val tint = ColorFilter.tint(colour)
            repeat(ArrowAlphas.size - 1) {
                val alpha = lerp(ArrowAlphas[it], ArrowAlphas[it + 1], turn())
                translate(left = ArrowStep.toPx() * (it - 1 + turn())) {
                    with(arrow) { draw(Size(size.height, size.height), alpha, tint) }
                }
            }
        },
    )
}

private val ArrowSize = 36.dp

/** From one arrow to the next. */
private val ArrowStep = 16.dp

/** How strong an arrow is at each place, from behind the first to past the last. */
private val ArrowAlphas = floatArrayOf(0f, 1f, 0.65f, 0.35f, 0f)

private val TrackHeight = 96.dp

/** Between the button and the track's edge. */
private val EdgeGap = 8.dp

/** The room at each side that the longest word leaves the button to slide in. */
private val LeastTravel = 60.dp

/** How much of the way to an end stops the alarm once let go. */
private const val FAR_ENOUGH = 0.8f

/** How long a tap waits for the second. */
private const val SECOND_TAP_MS = 3_000L

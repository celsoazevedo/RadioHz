package com.celsoazevedo.radiohz.ui.theme

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.LocalRippleThemeConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RippleConfiguration
import androidx.compose.material3.RippleDefaults
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.awaitCancellation

/**
 * Shows the keyboard's focus in [content] as Material's focus ring in place of its faint grey
 * (docs/design-system.md, the keyboard's focus): a line in `secondary` with one in `onSecondary`
 * inside it, so that one of the two stands out from whatever it is drawn on. Material's own
 * components draw it in their own shapes. What the app makes clickable itself takes it from
 * `LocalIndication`: rounded as Material's medium shape, unless a shared component gives its own.
 */
@Composable
internal fun FocusRings(content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalRippleThemeConfiguration provides RippleDefaults.InsetFocusRingThemeConfiguration,
        LocalIndication provides ripple(focusRingShape = MaterialTheme.shapes.medium),
        content = content,
    )
}

/**
 * [shape] as one shape for as long as it is used, for the focus ring of what changes its shape
 * while it has the focus, as the corners of a group's item do: Material's ripple with another shape
 * is another ripple, which would not know of the focus.
 */
@Composable
internal fun rememberRingShape(shape: Shape): Shape {
    val current by rememberUpdatedState(shape)
    return remember {
        object : Shape {
            override fun createOutline(
                size: Size,
                layoutDirection: LayoutDirection,
                density: Density,
            ): Outline = current.createOutline(size, layoutDirection, density)
        }
    }
}

/**
 * [shape] for a focus ring that keeps [sides] from the left and the right of what has the focus and
 * [ends] from its top and bottom, or with less than 0 is drawn that far outside it. A path, since
 * Material's ring ignores the place of a rounded rectangle (`BorderLogic`, material3-ripple 1.5.0).
 */
internal data class RingShape(val shape: Shape, val sides: Dp = 0.dp, val ends: Dp = 0.dp) : Shape {
    constructor(
        corner: Dp,
        sides: Dp = 0.dp,
        ends: Dp = 0.dp,
    ) : this(RoundedCornerShape(corner), sides, ends)

    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val left = with(density) { sides.toPx() }
        val top = with(density) { ends.toPx() }
        val within =
            Size(
                (size.width - left * 2).coerceAtLeast(0f),
                (size.height - top * 2).coerceAtLeast(0f),
            )
        val path =
            Path().apply { addOutline(shape.createOutline(within, layoutDirection, density)) }
        path.translate(Offset(left, top))
        return Outline.Generic(path)
    }
}

/**
 * [content] with its focus ring in [shape], drawn round it here, where it would draw the ring wrong
 * itself: a component of Material's that has it as a square block to its edges, or what is cut to
 * its own bounds. The content takes the interactions it is given.
 */
@Composable
internal fun WithFocusRing(
    shape: Shape,
    modifier: Modifier = Modifier,
    content: @Composable (MutableInteractionSource) -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    Box(
        modifier.indication(
            interactions,
            ripple(
                focusRingShape = shape,
                enablePressIndication = false,
                enableHoverIndication = false,
                enableDragIndication = false,
            ),
        ),
        propagateMinConstraints = true,
    ) {
        CompositionLocalProvider(LocalRippleConfiguration provides NoRing) { content(interactions) }
    }
}

/** Material's ripple with its focus ring not drawn. */
private val NoRing =
    RippleConfiguration(
        RippleConfiguration.Focus.InsetRing(
            outerStrokeColor = Color.Transparent,
            innerStrokeColor = Color.Transparent,
        ),
    )

/**
 * Lets what follows take the focus from the keyboard only, as what can be tapped does: Compose's
 * plain `focusable()` keeps it, and so its ring, once the user goes on by touch.
 */
@Composable
internal fun Modifier.focusFromKeyboard(): Modifier {
    val input = LocalInputModeManager.current
    return focusProperties { canFocus = input.inputMode != InputMode.Touch }
}

/**
 * The focus ring of a text field with no focus look of its own, in [shape], from the field's
 * [interactions]: a tap gives a field the focus too, and shows no ring.
 */
@Composable
internal fun Modifier.fieldFocusRing(interactions: InteractionSource, shape: Shape): Modifier {
    val focused by interactions.collectIsFocusedAsState()
    val shown = focused && LocalInputModeManager.current.inputMode != InputMode.Touch
    return indication(rememberFocusWhile(shown), ripple(focusRingShape = shape))
}

/**
 * Lets the keyboard's focus stop at a block of plain text, so that a page of them scrolls by key,
 * and shows it there as anything else does. It says nothing of it to screen readers, unlike
 * Compose's `focusable()`, with which they would read the block, its heading included, as one item.
 */
@Composable
internal fun Modifier.readingStop(): Modifier {
    val place = remember { BringIntoViewRequester() }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(focused) { if (focused) place.bringIntoView() }
    return bringIntoViewRequester(place)
        .focusFromKeyboard()
        .onFocusChanged { focused = it.isFocused }
        .focusTarget()
        .indication(rememberFocusWhile(focused), LocalIndication.current)
}

/** Interactions that have the focus while it is [shown], for a focus ring drawn from them. */
@Composable
private fun rememberFocusWhile(shown: Boolean): InteractionSource {
    val interactions = remember { MutableInteractionSource() }
    LaunchedEffect(shown) {
        if (!shown) return@LaunchedEffect
        val focus = FocusInteraction.Focus()
        interactions.emit(focus)
        try {
            awaitCancellation()
        } finally {
            interactions.tryEmit(FocusInteraction.Unfocus(focus))
        }
    }
    return interactions
}

package com.celsoazevedo.radiohz.ui.components

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import com.celsoazevedo.radiohz.ui.theme.focusFromKeyboard

/**
 * Makes a row or tile respond to a tap with [onClick] and, when [onLongClick] is given, to press
 * and hold and to a right-click with [onLongClick] (docs/quality.md: right-click acts as press and
 * hold). Both are TalkBack actions, labelled with [onClickLabel] and [onLongClickLabel]. The ripple
 * shows the pressed and hovered states, and the keyboard's focus as a ring in [ringShape], or else
 * in the shape of the group item it is in, or the theme's (docs/design-system.md, the keyboard's
 * focus).
 */
fun Modifier.itemClickable(
    onClick: () -> Unit,
    onClickLabel: String? = null,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    ringShape: Shape? = null,
    interactionSource: MutableInteractionSource? = null,
): Modifier {
    val clickable =
        if (ringShape == null) {
            Modifier.combinedClickable(
                onClickLabel = onClickLabel,
                onLongClick = onLongClick,
                onLongClickLabel = onLongClickLabel,
                interactionSource = interactionSource,
                onClick = onClick,
            )
        } else {
            Modifier.combinedClickable(
                interactionSource = interactionSource,
                indication = ripple(focusRingShape = ringShape),
                onClickLabel = onClickLabel,
                onLongClick = onLongClick,
                onLongClickLabel = onLongClickLabel,
                onClick = onClick,
            )
        }
    if (onLongClick == null) return then(clickable)
    return rightClick(onLongClick).then(clickable)
}

/**
 * Makes a row that a tap does nothing on respond to press and hold, and to a right-click, with
 * [onLongClick], which screen readers offer as its long click action, labelled [onLongClickLabel].
 * It takes the keyboard's focus and shows it as [itemClickable] does, and the menu key or Shift+F10
 * does the same as press and hold. It reads as one item, with no click action, since a tap does
 * nothing.
 */
@Composable
fun Modifier.itemLongClickable(
    onLongClick: () -> Unit,
    onLongClickLabel: String? = null,
): Modifier {
    val interactions = remember { MutableInteractionSource() }
    return semantics(mergeDescendants = true) {
            onLongClick(onLongClickLabel) {
                onLongClick()
                true
            }
        }
        .rightClick(onLongClick)
        .pointerInput(onLongClick) { detectTapGestures(onLongPress = { onLongClick() }) }
        .onKeyEvent { event ->
            val menuKey = event.key == Key.Menu || (event.key == Key.F10 && event.isShiftPressed)
            if (menuKey && event.type == KeyEventType.KeyDown) onLongClick()
            menuKey
        }
        .focusFromKeyboard()
        .focusable(interactionSource = interactions)
        .indication(interactions, LocalIndication.current)
}

/**
 * Android reports a right-click as a press like a tap's. This sees it first and consumes it, so the
 * tap never starts, and calls [onLongClick], as right-click acts as press and hold.
 */
private fun Modifier.rightClick(onLongClick: () -> Unit): Modifier =
    pointerInput(onLongClick) {
        awaitEachGesture {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                event.changes.forEach { it.consume() }
                onLongClick()
            }
        }
    }

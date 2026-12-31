package com.celsoazevedo.radiohz.ui.components

import android.view.KeyEvent
import android.view.View
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.invalidateSemantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.startEdge
import kotlinx.coroutines.launch

/**
 * Every bottom sheet of the app (docs/design-system.md, states, messages and dialogs): Material's
 * modal bottom sheet in its own colours (`surfaceContainerLow`) and shape, its top rounded, opened
 * whole, with no stop half way, and named [title] for accessibility services, as its pane title. It
 * is centred, at most Material's widest and clear of the system bars and display cut-outs at the
 * window's sides. However tall its content, it stops short of the window's top, so that the scrim
 * above it, "Close sheet", can always be tapped and reached by accessibility services
 * ([sheetSpaceAbove]); content taller than that scrolls in it. Back, a tap outside and a swipe down
 * call [onDismissRequest]; so does Escape once it is let go, which Material's sheet ignores, or
 * [onEscape] when given. With [dragHandle], Material's drag handle heads it. The caller removes it
 * to close it; [content] can have it slide away first, as those do, with the function it is given,
 * which then calls [onDismissRequest].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(
    title: String,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    onEscape: () -> Unit = onDismissRequest,
    dragHandle: Boolean = false,
    content: @Composable ColumnScope.(hide: () -> Unit) -> Unit,
) {
    val sheetState =
        rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )
    val scope = rememberCoroutineScope()
    val hide: () -> Unit = {
        scope
            .launch { sheetState.hide() }
            .invokeOnCompletion { if (!sheetState.isVisible) onDismissRequest() }
    }
    // Escape its dialog takes as cancel(), which the sheet ignores (Dialog.onKeyDown, Android 16;
    // ModalBottomSheetDialogWrapper.cancel, Material3 1.5.0).
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        sheetMaxWidth = sheetWidthClearOfTheSides(),
        dragHandle = if (dragHandle) ({ BottomSheetDefaults.DragHandle() }) else null,
        // Never under the bars at the window's top, its content keeps clear of those at the bottom.
        contentWindowInsets = { BottomSheetDefaults.standardWindowInsets },
        modifier = modifier.sheetPaneTitle(title).padding(top = sheetSpaceAbove()),
    ) {
        OnEscape(onEscape)
        content(hide)
    }
}

/**
 * The top of a sheet, or of a page of one: [icon], a button labelled [iconLabel], then the [title].
 * With a keyboard, the button takes the focus as its page opens, so that Tab and Enter go on from
 * there.
 */
@Composable
fun SheetHeader(
    title: String,
    @DrawableRes icon: Int,
    iconLabel: String,
    onIconClick: () -> Unit,
) {
    val inputMode = LocalInputModeManager.current
    val button = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (inputMode.inputMode == InputMode.Keyboard) button.requestFocus() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(start = Dimens.iconButtonEnd, end = Dimens.pageMargin, top = 8.dp),
    ) {
        IconButton(
            onClick = onIconClick,
            shapes = IconButtonDefaults.shapes(),
            modifier = Modifier.focusRequester(button),
        ) {
            Icon(painterResource(icon), iconLabel)
        }
        Spacer(Modifier.width(4.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
    }
}

/**
 * The top of a page of a sheet: [icon], a button labelled [iconLabel], then the [title], with
 * [supporting] under it when given. With a keyboard, the button takes the focus as its page opens,
 * so that Tab and Enter go on from there.
 */
@Composable
internal fun SheetHeader(
    title: String,
    @DrawableRes icon: Int,
    iconLabel: String,
    onIconClick: () -> Unit,
    supporting: String? = null,
) {
    val inputMode = LocalInputModeManager.current
    val button = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (inputMode.inputMode == InputMode.Keyboard) button.requestFocus() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(start = Dimens.iconButtonEnd, end = Dimens.pageMargin, top = 8.dp),
    ) {
        IconButton(
            onClick = onIconClick,
            shapes = IconButtonDefaults.shapes(),
            modifier = Modifier.focusRequester(button),
        ) {
            Icon(painterResource(icon), iconLabel)
        }
        Spacer(Modifier.width(4.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() },
            )
            if (supporting != null) {
                Text(
                    text = supporting,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = startEdge,
                )
            }
        }
    }
}

/**
 * The widest the sheet may be: Material's widest, but narrower than the window by the system bars
 * and display cut-outs at its sides, the wider of the two at each side, so that the sheet, which
 * Material centres in the window, lies under neither, as on a phone held sideways with the
 * navigation bar at one side. The sheet's own insets are its bottom only, and [sheetSpaceAbove]
 * keeps it below those at the top.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun sheetWidthClearOfTheSides(): Dp {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val insets = WindowInsets.safeDrawing
    val side = maxOf(insets.getLeft(density, direction), insets.getRight(density, direction))
    val window = LocalWindowInfo.current.containerSize.width
    return with(density) { minOf(BottomSheetDefaults.SheetMaxWidth, (window - 2 * side).toDp()) }
}

/**
 * The least room the sheet leaves above itself: the system bars and display cut-outs at the
 * window's top, and under them Material's least touch target, 48 dp, of the scrim. Given as padding
 * above the sheet, it shortens the room Material lays the sheet out in, whose height is also where
 * the sheet hides, and moves that room down by as much, so that the sheet still hides at the
 * window's bottom. The scrim fills the whole window under the sheet (ModalBottomSheet and
 * BottomSheet in Material3 1.5.0).
 */
@Composable
private fun sheetSpaceAbove(): Dp {
    val top = with(LocalDensity.current) { WindowInsets.safeDrawing.getTop(this).toDp() }
    return top + LocalMinimumInteractiveComponentSize.current
}

/**
 * Calls [action] when Escape is released in the window this is composed in, such as a sheet's,
 * unless something in it used the key. Its window gets the key whether or not anything in it has
 * the focus, which after a tap nothing has, where Compose's own key handlers see only the keys sent
 * to what has the focus. Android gives a window's listeners for unhandled keys the keys its views
 * did not use, before its dialog's own handling (DecorView.superDispatchKeyEvent, Android 16).
 */
@Composable
private fun OnEscape(action: () -> Unit) {
    val view = LocalView.current
    val current by rememberUpdatedState(action)
    DisposableEffect(view) {
        val listener = View.OnUnhandledKeyEventListener { _, event ->
            val escape = event.keyCode == KeyEvent.KEYCODE_ESCAPE
            if (escape && event.action == KeyEvent.ACTION_UP && !event.isCanceled) current()
            escape
        }
        view.addOnUnhandledKeyEventListener(listener)
        onDispose { view.removeOnUnhandledKeyEventListener(listener) }
    }
}

/**
 * Names a Material sheet [title] for accessibility services, as its pane title, in place of
 * Material's "Bottom sheet". Given as the sheet's modifier, it comes before Material's own
 * semantics on the sheet's node, so it is applied after them and replaces their pane title. It does
 * not count for the node's bounds: the first semantics on the node would otherwise give services
 * the sheet's bounds before the sheet is moved up into place, over the scrim above it
 * ([SemanticsModifierNode.isImportantForBounds]; BottomSheet in Material3 1.5.0).
 */
private fun Modifier.sheetPaneTitle(title: String): Modifier = this then SheetPaneTitle(title)

/** The element of [sheetPaneTitle], which makes and updates its node. */
private data class SheetPaneTitle(val title: String) : ModifierNodeElement<SheetPaneTitleNode>() {
    override fun create() = SheetPaneTitleNode(title)

    override fun update(node: SheetPaneTitleNode) {
        node.title = title
        node.invalidateSemantics()
    }
}

/** The semantics of [sheetPaneTitle]: the pane title, and nothing for the node's bounds. */
private class SheetPaneTitleNode(var title: String) : Modifier.Node(), SemanticsModifierNode {
    override val isImportantForBounds: Boolean
        get() = false

    override fun SemanticsPropertyReceiver.applySemantics() {
        paneTitle = title
    }
}

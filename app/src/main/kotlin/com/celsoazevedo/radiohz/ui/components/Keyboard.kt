package com.celsoazevedo.radiohz.ui.components

import android.os.Build
import android.view.ViewTreeObserver
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Whether the phone's keyboard is up: from when it starts to rise until it starts to go down. Read
 * in composition, it shows the change as it comes (Country's line); read in a callback, it decides
 * there (Stations' Back).
 *
 * From Android 11, Compose has it from the window's insets as the keyboard moves. Android 10 gives
 * the window no inset for it: the activity sets no soft input mode, and with no view that scrolls
 * as Android's views do, Android pans the window over the keyboard rather than resizing it, so the
 * window's insets, and Compose's, stay as they were. There it is read from the window's visible
 * frame, which the keyboard cuts, after each layout, which Android runs as the keyboard comes and
 * goes.
 */
@Composable
internal fun rememberKeyboardUp(): State<Boolean> {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val target = WindowInsets.imeAnimationTarget
        val density = LocalDensity.current
        return remember(target, density) { derivedStateOf { target.getBottom(density) > 0 } }
    }
    val view = LocalView.current
    val shown = {
        ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.ime()) == true
    }
    val up = remember(view) { mutableStateOf(shown()) }
    DisposableEffect(view) {
        val listener = ViewTreeObserver.OnGlobalLayoutListener { up.value = shown() }
        view.viewTreeObserver.addOnGlobalLayoutListener(listener)
        onDispose { view.viewTreeObserver.removeOnGlobalLayoutListener(listener) }
    }
    return up
}

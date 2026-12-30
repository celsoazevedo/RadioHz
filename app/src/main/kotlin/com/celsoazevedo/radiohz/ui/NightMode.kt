package com.celsoazevedo.radiohz.ui

import android.app.UiModeManager
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.celsoazevedo.radiohz.data.model.Mode

/**
 * Tells Android the app's [mode], which it keeps for the next start: the window it shows as the app
 * starts, before the app has drawn anything, is then light or dark as the app is, not as the phone
 * is (docs/design-system.md, mode). Told as the app opens, so that a mode chosen before the app
 * told it is told too, and then only as it changes. Android 12 and later: before, Android has no
 * such call.
 */
@Composable
internal fun TellAndroidTheMode(mode: Mode) {
    if (Build.VERSION.SDK_INT < 31) return
    val context = LocalContext.current
    // Kept through a rotation, and when Android ends the app, as Android keeps what it was told.
    var told by rememberSaveable { mutableStateOf<Mode?>(null) }
    LaunchedEffect(mode) {
        if (told == mode) return@LaunchedEffect
        context
            .getSystemService(UiModeManager::class.java)
            .setApplicationNightMode(
                when (mode) {
                    // Gives the app the phone's own mode again (UiModeManagerService: any mode
                    // but NO and YES leaves the app's configuration without one of its own).
                    Mode.System -> UiModeManager.MODE_NIGHT_AUTO
                    Mode.Light -> UiModeManager.MODE_NIGHT_NO
                    Mode.Dark -> UiModeManager.MODE_NIGHT_YES
                },
            )
        told = mode
    }
}

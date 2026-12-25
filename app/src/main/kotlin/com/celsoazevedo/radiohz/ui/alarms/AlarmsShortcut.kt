package com.celsoazevedo.radiohz.ui.alarms

import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.playback.ACTION_SHOW_ALARMS
import com.celsoazevedo.radiohz.playback.showIntent

/**
 * Keeps the shortcut to Alarms on the launcher's icon while alarms are [on], and takes it away
 * while they are off, which Android allows only for a shortcut the app adds as it runs. One the
 * user put on the home screen stays there, and then only opens the app.
 */
@Composable
fun AlarmsShortcut(on: Boolean) {
    val context = LocalContext.current
    val label = stringResource(R.string.alarms_title)
    LaunchedEffect(context, on, label) {
        val shortcut =
            ShortcutInfo.Builder(context, SHORTCUT_ID)
                .setShortLabel(label)
                .setIcon(Icon.createWithResource(context, R.drawable.ic_shortcut_alarms))
                .setIntent(showIntent(context, ACTION_SHOW_ALARMS))
                .build()
        context.getSystemService(ShortcutManager::class.java).dynamicShortcuts =
            listOfNotNull(shortcut.takeIf { on })
    }
}

/** The shortcut's ID, which the launcher keeps it by. */
internal const val SHORTCUT_ID = "show_alarms"

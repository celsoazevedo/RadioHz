package com.celsoazevedo.radiohz.ui.alarms

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.core.net.toUri
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.playback.AlarmObstacle
import com.celsoazevedo.radiohz.ui.theme.Dimens

/** What a card says of an obstacle, and the label of its button. */
private val AlarmObstacle.text: Int
    get() =
        when (this) {
            AlarmObstacle.NotAllowed -> R.string.alarms_not_allowed
            AlarmObstacle.DoNotDisturb -> R.string.alarms_do_not_disturb
            AlarmObstacle.LowVolume -> R.string.alarms_low_volume
            AlarmObstacle.PausedWhenUnused -> R.string.alarms_paused
            AlarmObstacle.NoNotifications -> R.string.alarms_no_notifications
            AlarmObstacle.NoFullScreen -> R.string.alarms_no_full_screen
        }

private val AlarmObstacle.fix: Int
    get() =
        when (this) {
            AlarmObstacle.NotAllowed -> R.string.alarms_allow
            AlarmObstacle.LowVolume -> R.string.alarms_change_volume
            else -> R.string.alarms_open_settings
        }

/**
 * A card that says what [obstacle] does to alarms, with the button that opens Android's setting for
 * it through [onFix]. The one without which no alarm rings is in the error colours.
 */
@Composable
internal fun ObstacleCard(obstacle: AlarmObstacle, onFix: (AlarmObstacle) -> Unit) {
    val colours = MaterialTheme.colorScheme
    val stops = obstacle == AlarmObstacle.NotAllowed
    Surface(
        color = if (stops) colours.errorContainer else colours.secondaryContainer,
        contentColor = if (stops) colours.onErrorContainer else colours.onSecondaryContainer,
        shape = MaterialTheme.shapes.large,
        modifier =
            Modifier.fillMaxWidth().padding(horizontal = Dimens.groupMargin).padding(top = 8.dp),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
            Text(
                stringResource(obstacle.text),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(end = 8.dp),
            )
            TextButton(
                onClick = { onFix(obstacle) },
                shapes = ButtonDefaults.shapes(),
                contentPadding = ButtonDefaults.TextButtonContentPadding,
                colors =
                    ButtonDefaults.textButtonColors(
                        contentColor =
                            if (stops) colours.onErrorContainer else colours.onSecondaryContainer,
                    ),
                modifier = Modifier.align(Alignment.End),
            ) {
                Text(stringResource(obstacle.fix))
            }
        }
    }
}

/**
 * Opens Android's own page for an obstacle: the permission, the settings of Do Not Disturb, the
 * volumes over the page, or the app's page or its notifications. A phone without the page opens the
 * app's page in Android's settings instead.
 */
@Composable
internal fun rememberObstacleFix(): (AlarmObstacle) -> Unit {
    val context = LocalContext.current
    return remember(context) {
        { obstacle ->
            try {
                context.startActivity(obstacle.settings(context))
            } catch (_: ActivityNotFoundException) {
                try {
                    context.startActivity(appSettings(context))
                } catch (_: ActivityNotFoundException) {
                    // Nothing to open.
                }
            }
        }
    }
}

private fun AlarmObstacle.settings(context: Context): Intent {
    val app = "package:${context.packageName}".toUri()
    return when (this) {
        AlarmObstacle.NotAllowed ->
            if (Build.VERSION.SDK_INT >= 31) {
                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, app)
            } else {
                appSettings(context)
            }
        AlarmObstacle.DoNotDisturb -> Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS)
        AlarmObstacle.LowVolume -> Intent(Settings.Panel.ACTION_VOLUME)
        AlarmObstacle.PausedWhenUnused ->
            IntentCompat.createManageUnusedAppRestrictionsIntent(context, context.packageName)
        AlarmObstacle.NoNotifications ->
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        AlarmObstacle.NoFullScreen ->
            if (Build.VERSION.SDK_INT >= 34) {
                Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, app)
            } else {
                appSettings(context)
            }
    }
}

/** The app's own page in Android's settings. */
private fun appSettings(context: Context) =
    Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        "package:${context.packageName}".toUri(),
    )

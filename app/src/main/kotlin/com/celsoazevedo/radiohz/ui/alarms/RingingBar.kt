package com.celsoazevedo.radiohz.ui.alarms

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.playback.AlarmControls
import com.celsoazevedo.radiohz.playback.RingingAlarm
import com.celsoazevedo.radiohz.ui.format.isolated
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.Motion
import com.celsoazevedo.radiohz.ui.theme.rememberLastNonNull

/**
 * The ringing alarm over the top of the app, on every page (docs/features/alarms.md): "Alarm" and
 * what plays, with Stop, Snooze while the alarm may be snoozed, and Keep listening while its
 * station plays, which goes on in Now playing ([openPlayer]). It pushes the pages down as it comes,
 * and goes once nothing rings.
 */
@Composable
fun RingingBar(
    controls: AlarmControls,
    openPlayer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ringing by controls.ringing.collectAsStateWithLifecycle()
    AnimatedVisibility(
        visible = ringing != null,
        modifier = modifier,
        enter = Motion.expand,
        exit = Motion.collapse,
    ) {
        // What it showed, while it goes.
        val shown = rememberLastNonNull(ringing) ?: return@AnimatedVisibility
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            // The status bar's icons are in the colour for the page, so it stays behind them.
            modifier =
                Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                    .fillMaxWidth(),
        ) {
            Column(
                Modifier.windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
                    )
                    .padding(horizontal = Dimens.pageMargin, vertical = 8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Dimens.rowGap),
                    modifier =
                        Modifier.semantics(mergeDescendants = true) {
                            liveRegion = LiveRegionMode.Polite
                        },
                ) {
                    Icon(painterResource(R.drawable.ic_alarm), contentDescription = null)
                    Column {
                        Text(
                            stringResource(shown.title),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.semantics { heading() },
                        )
                        whatPlays(shown).forEach {
                            Text(it, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                Choices(shown, controls, openPlayer)
            }
        }
    }
}

@Composable
private fun Choices(ringing: RingingAlarm, controls: AlarmControls, openPlayer: () -> Unit) {
    val colours = MaterialTheme.colorScheme
    val keepListening = {
        if (controls.ringing.value?.canKeep == true) {
            controls.keepListening()
            openPlayer()
        }
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(top = 4.dp),
    ) {
        Button(
            onClick = controls::stop,
            shapes = ButtonDefaults.shapes(),
            contentPadding = ButtonDefaults.ContentPadding,
        ) {
            Text(stringResource(R.string.stop))
        }
        val others =
            listOfNotNull(
                (R.string.alarms_snooze to controls::snooze).takeIf { ringing.canSnooze },
                (R.string.alarms_keep_listening to keepListening).takeIf {
                    ringing.canKeep
                },
            )
        others.forEach { (label, action) ->
            OutlinedButton(
                onClick = { action() },
                shapes = ButtonDefaults.shapes(),
                contentPadding = ButtonDefaults.ContentPadding,
                colors =
                    ButtonDefaults.outlinedButtonColors(contentColor = colours.onPrimaryContainer),
            ) {
                Text(stringResource(label))
            }
        }
    }
}

/** "Alarm", or that it is one started with Try it. */
internal val RingingAlarm.title: Int
    get() = if (trial) R.string.alarms_trial else R.string.alarms_alarm

/**
 * The station's name, or that it could not play, and that the device's own sound does. Nothing
 * until one of them is known.
 */
@Composable
internal fun whatPlays(ringing: RingingAlarm): List<String> {
    val station = ringing.station
    val sound = stringResource(R.string.alarms_device_sound)
    return when {
        ringing.phoneSound != true -> listOfNotNull(station?.name)
        station == null -> listOf(sound)
        else ->
            listOf(
                stringResource(R.string.alarms_could_not_play, isolated(station.name)),
                sound,
            )
    }
}

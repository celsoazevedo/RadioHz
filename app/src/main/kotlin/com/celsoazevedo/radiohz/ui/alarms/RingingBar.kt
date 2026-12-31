package com.celsoazevedo.radiohz.ui.alarms

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.playback.AlarmControls
import com.celsoazevedo.radiohz.playback.RingingAlarm
import com.celsoazevedo.radiohz.ui.components.LocalWindowLayout
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.format.isolated
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.Motion
import com.celsoazevedo.radiohz.ui.theme.rememberLastNonNull
import com.celsoazevedo.radiohz.ui.theme.startEdge

/**
 * The ringing alarm over the top of the app, on every page (docs/features/alarms.md): a card that
 * says "Alarm" and what plays, with Snooze, while the alarm may be snoozed, Stop, and Keep
 * listening while its station plays, which goes on in Now playing ([openPlayer]). It pushes the
 * pages down as it comes, and goes once nothing rings. What is behind it, the status bar too, is
 * the frame's.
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
        val keepListening = {
            if (controls.ringing.value?.canKeep == true) {
                controls.keepListening()
                openPlayer()
            }
        }
        Surface(
            color = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            shape = MaterialTheme.shapes.extraLarge,
            modifier =
                Modifier.windowInsetsPadding(
                        WindowInsets.safeDrawing.only(
                            WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
                        ),
                    )
                    .padding(horizontal = Dimens.pageMargin, vertical = 8.dp)
                    .fillMaxWidth(),
        ) {
            if (LocalWindowLayout.current.width == WidthClass.Compact) {
                InColumn(shown, controls, keepListening)
            } else {
                InRow(shown, controls, keepListening)
            }
        }
    }
}

/**
 * Snooze and Stop share a line, half each, or Stop has it alone; at large text, where a word would
 * not fit its half, each has its own. Keep listening is under them, so that they stay in place when
 * it comes, once the station sounds.
 */
@Composable
private fun InColumn(ringing: RingingAlarm, controls: AlarmControls, keepListening: () -> Unit) {
    Column(Modifier.padding(16.dp)) {
        WhatRings(ringing)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(ButtonGap),
            verticalArrangement = Arrangement.spacedBy(ButtonGap),
            modifier = Modifier.padding(top = 12.dp),
        ) {
            if (ringing.canSnooze) Snooze(controls::snooze, Modifier.weight(1f))
            Stop(controls::stop, Modifier.weight(1f))
        }
        AnimatedVisibility(
            visible = ringing.canKeep,
            enter = Motion.expand,
            exit = Motion.collapse,
        ) {
            KeepListening(keepListening, Modifier.padding(top = ButtonGap).fillMaxWidth())
        }
    }
}

/**
 * In one line, where the window has the width for it: the buttons at its end, Stop last, and Keep
 * listening before them, so that they stay in place here too. At large text they go to further
 * lines.
 */
@Composable
private fun InRow(ringing: RingingAlarm, controls: AlarmControls, keepListening: () -> Unit) {
    FlowRow(
        itemVerticalAlignment = Alignment.CenterVertically,
        verticalArrangement = Arrangement.spacedBy(ButtonGap),
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        WhatRings(ringing, Modifier.weight(1f).padding(end = Dimens.rowGap))
        AnimatedVisibility(
            visible = ringing.canKeep,
            enter = Motion.expandAcross,
            exit = Motion.collapseAcross,
        ) {
            KeepListening(keepListening, Modifier.padding(end = ButtonGap))
        }
        if (ringing.canSnooze) Snooze(controls::snooze, Modifier.padding(end = ButtonGap))
        Stop(controls::stop)
    }
}

@Composable
private fun WhatRings(ringing: RingingAlarm, modifier: Modifier = Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.rowGap),
        modifier =
            modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
    ) {
        Icon(painterResource(R.drawable.ic_alarm), contentDescription = null)
        Column {
            Text(
                stringResource(ringing.title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            whatPlays(ringing).forEach {
                Text(it, style = MaterialTheme.typography.bodyMedium, textAlign = startEdge)
            }
        }
    }
}

@Composable
private fun Snooze(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colours = MaterialTheme.colorScheme
    Button(
        onClick = onClick,
        shapes = ButtonDefaults.shapes(),
        contentPadding = ButtonDefaults.ContentPadding,
        colors =
            ButtonDefaults.buttonColors(
                containerColor = ringingSnoozeColour(colours),
                contentColor = colours.onPrimary,
            ),
        modifier = modifier.heightIn(min = ButtonHeight),
    ) {
        Text(stringResource(R.string.alarms_snooze), textAlign = TextAlign.Center)
    }
}

/** The page's own filled button turned round, since the card has its colour. */
@Composable
private fun Stop(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colours = MaterialTheme.colorScheme
    Button(
        onClick = onClick,
        shapes = ButtonDefaults.shapes(),
        contentPadding = ButtonDefaults.ContentPadding,
        colors =
            ButtonDefaults.buttonColors(
                containerColor = colours.onPrimary,
                contentColor = colours.primary,
            ),
        modifier = modifier.heightIn(min = ButtonHeight),
    ) {
        Text(stringResource(R.string.stop), textAlign = TextAlign.Center)
    }
}

@Composable
private fun KeepListening(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colours = MaterialTheme.colorScheme
    OutlinedButton(
        onClick = onClick,
        shapes = ButtonDefaults.shapes(),
        contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = colours.onPrimary),
        border = BorderStroke(1.dp, colours.onPrimary.copy(alpha = 0.4f)),
        modifier = modifier.heightIn(min = ButtonHeight),
    ) {
        Icon(
            painterResource(R.drawable.ic_play_arrow_filled),
            contentDescription = null,
            modifier = Modifier.size(ButtonDefaults.IconSize),
        )
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(stringResource(R.string.alarms_keep_listening), textAlign = TextAlign.Center)
    }
}

/**
 * The fill of Snooze on the ringing alarm's card: a tone between the card and Stop, on which the
 * card's text keeps its contrast in every theme.
 */
internal fun ringingSnoozeColour(scheme: ColorScheme): Color =
    scheme.onPrimary.copy(alpha = 0.12f).compositeOver(scheme.primary)

private val ButtonHeight = 48.dp

private val ButtonGap = 8.dp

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

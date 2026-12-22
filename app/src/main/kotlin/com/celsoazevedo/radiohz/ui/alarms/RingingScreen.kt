package com.celsoazevedo.radiohz.ui.alarms

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.playback.RingingAlarm
import com.celsoazevedo.radiohz.ui.components.StationLogo
import com.celsoazevedo.radiohz.ui.components.rememberNow
import com.celsoazevedo.radiohz.ui.format.LocalClock
import com.celsoazevedo.radiohz.ui.format.rememberTimeFormats
import com.celsoazevedo.radiohz.ui.format.songLine

/**
 * The page of the alarm that rings (docs/features/alarms.md): "Alarm", the time now, the station's
 * logo and name and its [song], or that the device's own alarm sound plays in its place; then
 * Snooze and Stop, tall, for a hand that is half asleep, and Keep listening. On a window too short
 * for them all the buttons are beside the rest, and what still does not fit scrolls.
 */
@Composable
internal fun RingingScreen(
    ringing: RingingAlarm,
    song: Song?,
    onSnooze: () -> Unit,
    onStop: () -> Unit,
    onKeepListening: () -> Unit,
) {
    val title = stringResource(ringing.title)
    Surface(Modifier.fillMaxSize().semantics { paneTitle = title }) {
        BoxWithConstraints(Modifier.windowInsetsPadding(WindowInsets.safeDrawing)) {
            val about: @Composable ColumnScope.() -> Unit = { About(title, ringing, song) }
            val buttons: @Composable ColumnScope.() -> Unit = {
                Buttons(ringing, onSnooze, onStop, onKeepListening)
            }
            if (maxHeight < ShortHeight && maxWidth > maxHeight) {
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    Part(Modifier.weight(1f), about)
                    Part(Modifier.weight(1f), buttons)
                }
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween,
                    modifier =
                        Modifier.fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .heightIn(min = maxHeight)
                            .padding(vertical = 24.dp),
                ) {
                    Part(content = about)
                    Part(content = buttons)
                }
            }
        }
    }
}

/** Below this height the buttons go beside the rest, as on a phone held sideways. */
private val ShortHeight = 480.dp

/** One half of the page: centred, no wider than reads well, scrolling when it is beside another. */
@Composable
private fun Part(modifier: Modifier? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content,
        modifier =
            (modifier?.verticalScroll(rememberScrollState()) ?: Modifier)
                .padding(horizontal = 24.dp)
                .widthIn(max = 440.dp),
    )
}

@Composable
private fun ColumnScope.About(title: String, ringing: RingingAlarm, song: Song?) {
    val clock = LocalClock.current
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Text(title, style = MaterialTheme.typography.titleMedium, color = quiet)
    Text(
        rememberTimeFormats().time(rememberNow(clock)),
        style = MaterialTheme.typography.displayLarge,
        textAlign = TextAlign.Center,
    )
    Spacer(Modifier.size(24.dp))
    ringing.station?.let { StationLogo(it, Modifier.size(150.dp)) }
    Spacer(Modifier.size(16.dp))
    // The station failing while it rings changes these, which is worth hearing.
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier =
            Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
                liveRegion = LiveRegionMode.Polite
            },
    ) {
        whatPlays(ringing).forEachIndexed { index, line ->
            Text(
                line,
                style =
                    if (index == 0) MaterialTheme.typography.titleLarge
                    else MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
            )
        }
    }
    if (song != null && !ringing.phoneSound) {
        Text(
            songLine(LocalResources.current, song),
            style = MaterialTheme.typography.bodyLarge,
            color = quiet,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun ColumnScope.Buttons(
    ringing: RingingAlarm,
    onSnooze: () -> Unit,
    onStop: () -> Unit,
    onKeepListening: () -> Unit,
) {
    val colours = MaterialTheme.colorScheme
    Spacer(Modifier.size(16.dp))
    if (ringing.canSnooze) {
        LargeButton(
            stringResource(R.string.alarms_snooze),
            onSnooze,
            ButtonDefaults.buttonColors(
                containerColor = colours.secondaryContainer,
                contentColor = colours.onSecondaryContainer,
            ),
        )
        Spacer(Modifier.size(12.dp))
    }
    LargeButton(stringResource(R.string.stop), onStop, ButtonDefaults.buttonColors())
    if (ringing.canKeep) {
        TextButton(
            onClick = onKeepListening,
            shapes = ButtonDefaults.shapes(),
            contentPadding = ButtonDefaults.TextButtonContentPadding,
            modifier = Modifier.padding(top = 8.dp).heightIn(min = 48.dp),
        ) {
            Text(stringResource(R.string.alarms_keep_listening))
        }
    }
}

/** A button across the page, at Material's large size. */
@Composable
private fun LargeButton(label: String, onClick: () -> Unit, colours: ButtonColors) {
    val height = ButtonDefaults.LargeContainerHeight
    Button(
        onClick = onClick,
        shapes = ButtonDefaults.shapesFor(height),
        contentPadding = ButtonDefaults.contentPaddingFor(height),
        colors = colours,
        modifier = Modifier.fillMaxWidth().heightIn(min = height),
    ) {
        Text(label, style = ButtonDefaults.textStyleFor(height), textAlign = TextAlign.Center)
    }
}

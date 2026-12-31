package com.celsoazevedo.radiohz.ui.alarms

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.playback.RingingAlarm
import com.celsoazevedo.radiohz.ui.components.LocalWindowLayout
import com.celsoazevedo.radiohz.ui.components.StationLogo
import com.celsoazevedo.radiohz.ui.components.WidthClass
import com.celsoazevedo.radiohz.ui.components.rememberNow
import com.celsoazevedo.radiohz.ui.format.LocalClock
import com.celsoazevedo.radiohz.ui.format.rememberTimeFormats
import com.celsoazevedo.radiohz.ui.format.songLine
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.Motion
import com.celsoazevedo.radiohz.ui.theme.startEdge
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * The page of the alarm that rings (docs/features/alarms.md), over a sky for the time of day: the
 * day, the time, large; the station's card, with its logo, its name, its [song] and Keep listening,
 * or that the device's own alarm sound plays in its place; then Snooze over Stop, which slides. The
 * sun comes up over the card as the volume rises. Half open on a table, a foldable has its fold in
 * the gap between the card and the buttons. On a window too short for them all the buttons are
 * beside the rest, without the sun, and what still does not fit scrolls.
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
    val clock = LocalClock.current
    val now = rememberNow(clock)
    val sky = Sky.at(now.atZone(clock.zone).toLocalTime())
    val risen = rememberRisen(ringing, clock)
    var day by remember { mutableStateOf(Rect.Zero) }
    var time by remember { mutableStateOf(Rect.Zero) }
    val clockText: @Composable () -> Unit = {
        Time(title, now, onDayPlaced = { day = it }, onTimePlaced = { time = it })
    }
    val card: @Composable () -> Unit = { StationCard(ringing, song, sky, onKeepListening) }
    val buttons: @Composable () -> Unit = { Buttons(ringing, sky, onSnooze, onStop) }
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        BoxWithConstraints(
            Modifier.fillMaxSize()
                .semantics { paneTitle = title }
                .sky(sky, day = { day }, time = { time })
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            if (maxHeight < ShortHeight && maxWidth > maxHeight) {
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    Part(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                        clockText()
                        Spacer(Modifier.height(12.dp))
                        card()
                    }
                    Part(Modifier.weight(1f).verticalScroll(rememberScrollState())) { buttons() }
                }
            } else {
                val layout = LocalWindowLayout.current
                val fold = foldAt(maxHeight)
                // On a phone, but for one half open on a table, whatever fits of the sun shows.
                val leastRoom =
                    if (layout.width == WidthClass.Compact && !layout.tabletop) 0.dp else SunRoom
                val aboveTheButtons: @Composable ColumnScope.() -> Unit = {
                    clockText()
                    Spacer(Modifier.fillMaxWidth().weight(1f).overTheCard(sky, leastRoom, risen))
                    card()
                }
                Part(
                    Modifier.align(Alignment.TopCenter)
                        .verticalScroll(rememberScrollState())
                        .heightIn(min = maxHeight)
                        .padding(vertical = PageEnds),
                ) {
                    if (layout.tabletop) {
                        // The card ends just over the fold; the buttons stay where they are.
                        Column(
                            Modifier.heightIn(min = fold - PageEnds - OverTheFold),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            content = aboveTheButtons,
                        )
                    } else {
                        // The room left over is shared, so that the card is half way to the
                        // buttons.
                        aboveTheButtons()
                    }
                    Spacer(Modifier.weight(1f))
                    Spacer(Modifier.height(16.dp))
                    buttons()
                }
            }
        }
    }
}

/** Below this height the buttons go beside the rest, as on a phone held sideways. */
private val ShortHeight = 480.dp

/** The room over the page's first text and under its last. */
private val PageEnds = 24.dp

/**
 * The least room over the station's card for the sun or the moon on a foldable or a tablet: in
 * less, as on a foldable open and held sideways, only a sliver of it would show.
 */
private val SunRoom = 24.dp

/** The room between the station's card and the fold of a foldable half open on a table. */
private val OverTheFold = 16.dp

/**
 * How far down the page, [height] tall between the system bars, the fold is, half open on a table:
 * it runs across the middle of the window.
 */
@Composable
private fun foldAt(height: Dp): Dp {
    val bars = WindowInsets.safeDrawing.asPaddingValues()
    return (height + bars.calculateBottomPadding() - bars.calculateTopPadding()) / 2
}

/** The page, or one half of it: centred, no wider than reads well. */
@Composable
private fun Part(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content,
        modifier = modifier.padding(horizontal = 20.dp).widthIn(max = 440.dp),
    )
}

/**
 * How far the volume of [ringing] has risen, by time, from 0 to 1: 1 at once when it does not rise,
 * and with Android's animations off.
 */
@Composable
private fun rememberRisen(ringing: RingingAlarm, clock: Clock): () -> Float {
    val risen =
        remember(ringing.since) {
            val length = ringing.alarm.riseSeconds * 1_000f
            val gone = Duration.between(ringing.since, clock.instant()).toMillis()
            Animatable(if (gone >= length) 1f else (gone / length).coerceAtLeast(0f))
        }
    LaunchedEffect(risen) {
        val left = (1 - risen.value) * ringing.alarm.riseSeconds * 1_000
        risen.animateTo(1f, Motion.withTheVolume(left.toInt()))
    }
    return { risen.value }
}

/**
 * [title] and the day, over the time at [now]; [onDayPlaced] and [onTimePlaced] hear where they
 * are.
 */
@Composable
private fun Time(
    title: String,
    now: Instant,
    onDayPlaced: (Rect) -> Unit,
    onTimePlaced: (Rect) -> Unit,
) {
    val formats = rememberTimeFormats()
    Text(
        stringResource(R.string.alarms_ringing_day, title, formats.date(now)),
        style = MaterialTheme.typography.titleMedium,
        textAlign = TextAlign.Center,
        modifier = Modifier.onGloballyPositioned { onDayPlaced(it.boundsInRoot()) },
    )
    Text(
        withSmallLetters(formats.time(now)),
        // Larger and thinner than any of Material's styles: read from across a room.
        style =
            MaterialTheme.typography.displayLarge.copy(
                fontWeight = FontWeight.Light,
                letterSpacing = (-0.03).em,
                lineHeight = 1.125.em,
            ),
        autoSize = TextAutoSize.StepBased(minFontSize = 40.sp, maxFontSize = 96.sp),
        maxLines = 1,
        textAlign = TextAlign.Center,
        modifier = Modifier.onGloballyPositioned { onTimePlaced(it.boundsInRoot()) },
    )
}

/** [time] with "am" or "pm", in any language, much smaller than its digits. */
private fun withSmallLetters(time: String): AnnotatedString = buildAnnotatedString {
    append(time)
    time.forEachIndexed { index, char ->
        if (!char.isDigit() && char != ':' && char != '.') {
            addStyle(
                SpanStyle(fontSize = 0.34.em, fontWeight = FontWeight.Normal),
                index,
                index + 1,
            )
        }
    }
}

/**
 * What plays, on a card: the station's logo, name and [song], with Keep listening, or that it could
 * not play. Empty for the moment until either is known.
 */
@Composable
private fun StationCard(
    ringing: RingingAlarm,
    song: Song?,
    sky: Sky,
    onKeepListening: () -> Unit,
) {
    val lines = whatPlays(ringing)
    Column(
        Modifier.fillMaxWidth().background(sky.card, RoundedCornerShape(CardCorner)).padding(18.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Dimens.rowGap),
            modifier = Modifier.heightIn(min = 72.dp),
        ) {
            ringing.station?.let { StationLogo(it, Modifier.size(72.dp)) }
            Column {
                // The station failing while it rings changes these, which is worth hearing.
                Column(
                    Modifier.semantics(mergeDescendants = true) {
                        liveRegion = LiveRegionMode.Polite
                    },
                ) {
                    lines.forEachIndexed { index, line ->
                        if (index == 0) {
                            Text(
                                line,
                                style = MaterialTheme.typography.titleLarge,
                                textAlign = startEdge,
                            )
                        } else {
                            Detail(line, sky)
                        }
                    }
                }
                if (song != null && ringing.phoneSound != true) {
                    Detail(songLine(LocalResources.current, song), sky)
                }
            }
        }
        if (ringing.canKeep) {
            Button(
                onClick = onKeepListening,
                shapes = ButtonDefaults.shapes(),
                contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                colors = quiet(sky),
                modifier = Modifier.padding(top = 18.dp).fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Icon(
                    painterResource(R.drawable.ic_play_arrow_filled),
                    contentDescription = null,
                    modifier = Modifier.size(ButtonDefaults.IconSize),
                )
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.alarms_keep_listening))
            }
        }
    }
}

@Composable
private fun Detail(text: String, sky: Sky) {
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        color = sky.soft,
        textAlign = startEdge,
        modifier = Modifier.padding(top = 2.dp),
    )
}

/** Snooze, across the page at Material's large size, over Stop. */
@Composable
private fun Buttons(
    ringing: RingingAlarm,
    sky: Sky,
    onSnooze: () -> Unit,
    onStop: () -> Unit,
) {
    if (ringing.canSnooze) {
        val height = ButtonDefaults.LargeContainerHeight
        Button(
            onClick = onSnooze,
            shapes = ButtonDefaults.shapesFor(height),
            contentPadding = ButtonDefaults.contentPaddingFor(height),
            colors = quiet(sky),
            modifier = Modifier.fillMaxWidth().heightIn(min = height),
        ) {
            Text(
                stringResource(R.string.alarms_snooze),
                style = ButtonDefaults.textStyleFor(height),
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(12.dp))
    }
    StopSlider(onStop, hintColour = sky.soft)
}

/** The colours of every button but Stop: a tone of the [sky], so that Stop comes first. */
@Composable
private fun quiet(sky: Sky): ButtonColors =
    ButtonDefaults.buttonColors(containerColor = sky.button, contentColor = Color.White)

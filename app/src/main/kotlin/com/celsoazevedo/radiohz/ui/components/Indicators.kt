package com.celsoazevedo.radiohz.ui.components

import android.animation.ValueAnimator
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.ui.format.isolated
import com.celsoazevedo.radiohz.ui.theme.CrossfadeContent
import com.celsoazevedo.radiohz.ui.theme.Motion
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.sin

/**
 * The heart: adds a station to favourites or removes it. Filled in the accent colour when the
 * station is a favourite, outlined when not, so its state does not rest on colour; labelled with
 * the action it performs. On a row or tile, one of many, give [stationName], so that the label
 * names the station ("Add Harbour Jazz to favourites"); alone, as in the player, leave it out ("Add
 * to favourites"). [tint], when given, colours the heart in both states, for a heart on a
 * highlight.
 */
@Composable
fun FavouriteButton(
    isFavourite: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    stationName: String? = null,
    tint: Color = Color.Unspecified,
) {
    val label =
        when {
            stationName == null ->
                stringResource(
                    if (isFavourite) R.string.remove_from_favourites
                    else R.string.add_to_favourites,
                )
            isFavourite ->
                stringResource(R.string.remove_station_from_favourites, isolated(stationName))
            else -> stringResource(R.string.add_station_to_favourites, isolated(stationName))
        }
    // Labelled on the button, so that it reads one label while the heart cross-fades from one
    // state to the other.
    IconButton(
        onClick = onClick,
        shapes = IconButtonDefaults.shapes(),
        modifier = modifier.semantics { contentDescription = label },
    ) {
        CrossfadeContent(isFavourite) { favourite ->
            Icon(
                painterResource(
                    if (favourite) R.drawable.ic_favorite_filled else R.drawable.ic_favorite,
                ),
                contentDescription = null,
                tint =
                    tint.takeOrElse {
                        if (favourite) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    },
            )
        }
    }
}

/**
 * Recording text in the recording red, after a dot, so recording is shown by the dot and the words
 * as well as the colour: "Recording · 12:48 · 12.3 MB". With [contained], for a timer on a coloured
 * container such as the mini player's, it is drawn in a small pill of the recording colour instead,
 * which keeps its contrast at every contrast level. [contentDescription], when given, is read
 * instead of [text], for a timer shown without words.
 */
@Composable
fun RecordingLabel(
    text: String,
    modifier: Modifier = Modifier,
    contained: Boolean = false,
    contentDescription: String? = null,
) {
    val colours = MaterialTheme.colorScheme
    val colour = if (contained) colours.onErrorContainer else colours.error
    val semantics =
        if (contentDescription == null) Modifier
        else Modifier.clearAndSetSemantics { this.contentDescription = contentDescription }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier =
            modifier
                .then(semantics)
                .then(
                    if (contained) {
                        Modifier.background(colours.errorContainer, CircleShape)
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    } else {
                        Modifier
                    },
                ),
    ) {
        Box(Modifier.size(8.dp).background(colour, CircleShape))
        Text(text = text, style = MaterialTheme.typography.bodyMediumEmphasized, color = colour)
    }
}

/** The playing line's test tag, by which tests name what moves by itself. */
internal const val PLAYING_LINE_TAG = "playing_line"

/**
 * The playing line (docs/design-system.md): Material's wavy line under the song, calmer than
 * Material's own: half its height, a longer wave, and a third of its speed. It moves while
 * [playing], and is still when paused, when Android's animations are off, and on a window with the
 * Now playing pane, which is then the only place it shows: the pane is always on screen, and a
 * moving line would redraw the window on every frame. While it moves it asks for a modest frame
 * rate, which Android 15 and later take into account. It is decorative and carries no progress
 * meaning for TalkBack.
 */
@Composable
fun PlayingLine(playing: Boolean, modifier: Modifier = Modifier) {
    val moving = playing && !LocalWindowLayout.current.pane && ValueAnimator.areAnimatorsEnabled()
    // Cleared on a parent, so the indicator's own progress semantics go too. The slow decorative
    // wave needs no more than 30 frames a second, which divides the usual refresh rates of 60, 90
    // and 120 Hz; 0 clears the request while it is still.
    Box(
        modifier
            .clearAndSetSemantics { testTag = PLAYING_LINE_TAG }
            .preferredFrameRate(if (moving) 30f else 0f),
    ) {
        LinearWavyProgressIndicator(
            progress = { 1f },
            amplitude = { PLAYING_LINE_AMPLITUDE },
            wavelength = PLAYING_LINE_WAVELENGTH,
            waveSpeed =
                if (moving) PLAYING_LINE_WAVELENGTH / PLAYING_LINE_SECONDS_PER_WAVE else 0.dp,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Half of Material's wave height, so that a station playing reads as calm. */
private const val PLAYING_LINE_AMPLITUDE = 0.5f

/** The playing line's wavelength: Material's, drawn out by 1.6, for a gentler wave. */
private val PLAYING_LINE_WAVELENGTH =
    WavyProgressIndicatorDefaults.LinearDeterminateWavelength * 1.6f

/** The seconds a wave takes to move by its own length, where Material's takes one. */
private const val PLAYING_LINE_SECONDS_PER_WAVE = 3

/** The loading ring's test tag, by which tests name what moves by itself. */
internal const val LOADING_RING_TAG = "loading_ring"

/**
 * The loading ring (docs/design-system.md): Material's indeterminate circular progress indicator,
 * in [colour], as large as [modifier] makes it, its line [strokeWidth] wide, on no track. It shows
 * that the player is loading ([PlayerStatus.loading]), around the mini player's Play or Pause, in
 * Now playing's status line and in place of the playing icon. Its turn is read only where it is
 * drawn, in a layer of its own, so that each frame redraws the ring alone and composes nothing;
 * while it moves it asks for 30 frames a second, as the playing line does. With Android's
 * animations off Compose ends its turn at once: it is still, a ring nearly closed. It is
 * decorative: the status line says what the player is doing.
 */
@Composable
fun LoadingRing(colour: Color, modifier: Modifier = Modifier, strokeWidth: Dp = 2.dp) {
    val moving = ValueAnimator.areAnimatorsEnabled()
    // Cleared on a parent, so the indicator's own progress semantics go too.
    Box(
        modifier
            .clearAndSetSemantics { testTag = LOADING_RING_TAG }
            .preferredFrameRate(if (moving) 30f else 0f)
            .graphicsLayer(),
    ) {
        CircularProgressIndicator(
            Modifier.fillMaxSize(),
            color = colour,
            strokeWidth = strokeWidth,
        )
    }
}

/** The playing icon's test tag, by which tests name what moves by itself. */
internal const val PLAYING_ICON_TAG = "playing_icon"

/**
 * The playing icon (docs/design-system.md, the playing station), in [tint], as large as [modifier]
 * makes it, or 24 dp. On the station with [stationId] while the player has sound from it
 * ([LocalStationActivity]) it is Material Symbols' graphic_eq, five rounded bars, rising and
 * falling as an equaliser's; while the station loads it is the loading ring ([LoadingRing]) in the
 * glyph's room, the two replacing each other by a cross-fade; otherwise it is still, the glyph
 * itself: while the station is paused or failed, when Android's animations are off, and with
 * [stationId] null, as in a room laid out and not drawn. The turn is read only where the icon is
 * drawn, in a layer of its own, so that each frame redraws the icon alone and composes nothing;
 * while it moves it asks for 30 frames a second, as the playing line does. It is decorative: screen
 * readers get nothing.
 */
@Composable
fun PlayingIcon(stationId: String?, tint: Color, modifier: Modifier = Modifier) {
    val activity = LocalStationActivity.current.value?.takeIf { it.stationId == stationId }
    val loading = activity?.loading == true
    CrossfadeContent(
        loading,
        modifier.size(24.dp).clearAndSetSemantics { testTag = PLAYING_ICON_TAG },
    ) { ring ->
        // The ring as large as the glyph's bars are tall, 20 of its 24.
        if (ring) LoadingRing(tint, Modifier.fillMaxSize(GLYPH_LIVE))
        else EqualiserIcon(moving = activity != null && !activity.loading, tint)
    }
}

/**
 * The playing icon's glyph, filling its room, its bars rising and falling while [moving] and
 * Android's animations are on, still otherwise.
 */
@Composable
private fun EqualiserIcon(moving: Boolean, tint: Color) {
    val moves = moving && ValueAnimator.areAnimatorsEnabled()
    // Only the icon that moves runs a turn.
    val turn =
        if (moves) rememberInfiniteTransition().animateFloat(0f, 1f, Motion.equaliser()) else null
    val glyph = painterResource(R.drawable.ic_graphic_eq)
    Spacer(
        Modifier.fillMaxSize()
            .preferredFrameRate(if (moves) 30f else 0f)
            .graphicsLayer()
            .drawWithCache {
                val glyphTint = ColorFilter.tint(tint)
                val bars = Path()
                onDrawBehind {
                    // At the start and the end of a turn the bars are the glyph's, so the glyph is
                    // drawn, as an icon draws it.
                    val at = turn?.value ?: 0f
                    if (at == 0f || at == 1f) {
                        with(glyph) { draw(size, colorFilter = glyphTint) }
                    } else {
                        bars.rewind()
                        equaliserBars(bars, at, size)
                        drawPath(bars, tint)
                    }
                }
            },
    )
}

/** The share of the glyph's side its bars take: 800 of its 960, 20 dp of 24. */
private const val GLYPH_LIVE = 800f / 960f

/**
 * Adds to [path] the playing icon's five bars at [turn] (0 to 1) of the equaliser's turn, centred
 * in [size]: Material Symbols' graphic_eq, on its grid of 960, each bar 80 wide with round ends, as
 * the glyph draws them. Each bar's height swings between a dot and the tallest bar's, through its
 * height in the glyph, which it has at the start and the end of the turn.
 */
private fun equaliserBars(path: Path, turn: Float, size: Size) {
    val scale = minOf(size.width, size.height) / GLYPH
    val left = (size.width - GLYPH * scale) / 2
    val top = (size.height - GLYPH * scale) / 2
    fun x(at: Float) = left + at * scale
    fun y(at: Float) = top + at * scale
    EqualiserBars.forEach { bar ->
        val height = BAR_MIDDLE + BAR_SWING * sin(2 * PI.toFloat() * bar.turns * turn + bar.phase)
        val l = bar.left
        val r = l + BAR_WIDTH
        val t = GLYPH / 2 - height / 2
        val b = GLYPH / 2 + height / 2
        // The glyph's own outline: straight sides, and each end a half circle of quadratic curves.
        path.moveTo(x(l), y(b - 40f))
        path.lineTo(x(l), y(t + 40f))
        path.quadraticTo(x(l), y(t + 23f), x(l + 11.5f), y(t + 11.5f))
        path.quadraticTo(x(l + 23f), y(t), x(l + 40f), y(t))
        path.quadraticTo(x(l + 57f), y(t), x(l + 68.5f), y(t + 11.5f))
        path.quadraticTo(x(r), y(t + 23f), x(r), y(t + 40f))
        path.lineTo(x(r), y(b - 40f))
        path.quadraticTo(x(r), y(b - 23f), x(l + 68.5f), y(b - 11.5f))
        path.quadraticTo(x(l + 57f), y(b), x(l + 40f), y(b))
        path.quadraticTo(x(l + 23f), y(b), x(l + 11.5f), y(b - 11.5f))
        path.quadraticTo(x(l), y(b - 23f), x(l), y(b - 40f))
        path.close()
    }
}

/**
 * One of the playing icon's bars: its [left] edge on the glyph's grid, its height there, [rest],
 * and how many times it rises and falls in a turn, [turns]. It starts the turn [rising] from its
 * height at rest, or falling.
 */
private class EqualiserBar(val left: Float, rest: Float, val turns: Int, rising: Boolean) {
    /** Where its swing starts, so that it is at [rest] at the start and the end of the turn. */
    val phase: Float =
        asin((rest - BAR_MIDDLE) / BAR_SWING).let { if (rising) it else PI.toFloat() - it }
}

/** The glyph's grid, its viewport: 960 by 960. */
private const val GLYPH = 960f

/** A bar's width on the glyph's grid, its ends half circles of half that. */
private const val BAR_WIDTH = 80f

/** The middle of a bar's swing: between a dot, 80 high, and the tallest bar, 800 high. */
private const val BAR_MIDDLE = 440f

/** How far a bar's height swings either side of [BAR_MIDDLE]. */
private const val BAR_SWING = 360f

/**
 * The five bars, as the glyph has them (160, 480, 800, 480, 160 high), each at its own pace, the
 * two of a pair going opposite ways.
 */
private val EqualiserBars =
    listOf(
        EqualiserBar(left = 120f, rest = 160f, turns = 4, rising = true),
        EqualiserBar(left = 280f, rest = 480f, turns = 3, rising = false),
        EqualiserBar(left = 440f, rest = 800f, turns = 2, rising = false),
        EqualiserBar(left = 600f, rest = 480f, turns = 3, rising = true),
        EqualiserBar(left = 760f, rest = 160f, turns = 4, rising = false),
    )

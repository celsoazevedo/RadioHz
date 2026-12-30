package com.celsoazevedo.radiohz.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.ZeroCornerSize
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.RadioPlayer
import com.celsoazevedo.radiohz.playback.SongState
import com.celsoazevedo.radiohz.playback.station
import com.celsoazevedo.radiohz.ui.format.formatClock
import com.celsoazevedo.radiohz.ui.format.rememberTimeFormats
import com.celsoazevedo.radiohz.ui.format.songLine
import com.celsoazevedo.radiohz.ui.theme.CrossfadeContent
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.FadeThroughContent
import com.celsoazevedo.radiohz.ui.theme.Motion
import com.celsoazevedo.radiohz.ui.theme.rememberLastNonNull
import kotlin.time.Duration

/**
 * Whether the player is playing or trying to: Pause is the action it offers. Paused and Error offer
 * Play, which is also Retry after an error.
 */
val PlayerStatus.offersPause: Boolean
    get() = this != PlayerStatus.Paused && this != PlayerStatus.Error

/**
 * Whether the player is trying to play and has no sound yet: it connects, reconnects or waits for
 * the network. The loading ring shows it ([LoadingRing]).
 */
val PlayerStatus.loading: Boolean
    get() =
        this == PlayerStatus.Connecting ||
            this == PlayerStatus.Reconnecting ||
            this == PlayerStatus.WaitingForNetwork

/** Play or Pause, as the Play or Pause button and the Space key do. */
fun RadioPlayer.playOrPause() {
    if (state.value.item == null) return
    if (state.value.status.offersPause) pause() else play()
}

/**
 * The mini player (docs/features/frame-and-navigation.md): what is loaded, as [item]; for a
 * station, its song as "Artist · Title" once known; the recording timer while [recorded] is not
 * null; and Play or Pause. A saved recording shows "Saved recording" and its date instead of a
 * song. The name and the second line take one line each, ending in an ellipsis when longer; screen
 * readers get them in full. While the station plays on another device, the second line is that
 * device's name, [castingTo], with its icon. The picture at [songArtwork], which the station sends
 * for the song on air, takes the place of its logo ([PlayerLogo]). Tapping it calls [onClick],
 * which opens Now playing; it reads as one item, and its button is labelled with the action it
 * performs. It is attached to what lies below it, the bottom bar or the window's edge, so only its
 * top corners are rounded; beside a rail its logo starts in line with the page's cards over it; its
 * colour reaches under [windowInsets], which its content keeps clear of, and a tap there does not
 * open the player.
 */
@Composable
fun MiniPlayer(
    item: PlayerItem,
    status: PlayerStatus,
    song: SongState,
    recorded: Duration?,
    onClick: () -> Unit,
    onPlayPause: () -> Unit,
    modifier: Modifier = Modifier,
    windowInsets: WindowInsets = WindowInsets(0),
    castingTo: CastingTo? = null,
    songArtwork: String? = null,
) {
    val resources = LocalResources.current
    val times = rememberTimeFormats()
    val subtitle =
        when (item) {
            is PlayerItem.SavedRecording ->
                stringResource(
                    R.string.saved_recording_when,
                    times.dayAndTime(item.recording.startedAt),
                )
            is PlayerItem.LiveStation ->
                if (castingTo != null) castingTo.name
                else
                    when (song) {
                        SongState.NotKnownYet -> null
                        SongState.None -> stringResource(R.string.no_song_info)
                        is SongState.Known -> songLine(resources, song.song)
                    }
        }
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape =
            MaterialTheme.shapes.large.copy(
                bottomStart = ZeroCornerSize,
                bottomEnd = ZeroCornerSize,
            ),
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier.windowInsetsPadding(windowInsets)
                    .fillMaxWidth()
                    .itemClickable(
                        onClick = onClick,
                        onClickLabel = stringResource(R.string.open_player),
                        ringShape = MaterialTheme.shapes.large,
                    )
                    .heightIn(min = 56.dp)
                    .padding(
                        start = if (LocalWindowLayout.current.rail) Dimens.pageMargin else 8.dp,
                        end = Dimens.iconButtonEnd,
                        top = 8.dp,
                        bottom = 8.dp,
                    ),
        ) {
            // The logo is outside what fades through, as it changes by a fade of its own.
            PlayerLogo(item.station, songArtwork, Modifier.size(Dimens.listRowLogo))
            Spacer(Modifier.width(12.dp))
            // The lines fade through as one when another station or recording is loaded, so that
            // one station's name never shows with another's song; what leaves is drawn from what it
            // showed. Within them, a new song replaces the last in place.
            FadeThroughContent(
                Shown(
                    item,
                    subtitle,
                    castingTo = castingTo.takeIf { item is PlayerItem.LiveStation },
                ),
                Modifier.weight(1f),
                contentKey = { it.item.identity },
                alignment = Alignment.CenterStart,
            ) { shown ->
                Column {
                    val name = MaterialTheme.typography.titleSmall
                    LineInRoom(name) {
                        Text(
                            text = shown.item.station.name,
                            style = name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    // The second line keeps its room until the song is known, so that the mini
                    // player keeps its height, and a new song replaces the last in place.
                    LineInRoom(MaterialTheme.typography.bodyMedium) {
                        // The line fades through as its text changes, or casting starts or
                        // ends; a change of the way it is cast changes the icon alone.
                        FadeThroughContent(
                            shown.subtitle to shown.castingTo,
                            contentKey = { (line, castingTo) -> line to (castingTo != null) },
                        ) { (line, castingTo) ->
                            if (line != null) SecondLine(line, castingTo)
                        }
                    }
                }
            }
            // The timer opens its room beside the lines, which narrow with it, and closes it again;
            // as it goes it shows the last time it had.
            val time = recorded?.let { formatClock(it, LocalConfiguration.current.locales[0]) }
            val shownTime = rememberLastNonNull(time).orEmpty()
            AnimatedVisibility(
                visible = time != null,
                enter = Motion.expandAcross,
                exit = Motion.collapseAcross,
            ) {
                Row {
                    Spacer(Modifier.width(8.dp))
                    RecordingLabel(
                        text = shownTime,
                        contained = true,
                        contentDescription = stringResource(R.string.recording_time, shownTime),
                    )
                }
            }
            PlayPauseButton(status.offersPause, status.loading, onPlayPause)
        }
    }
}

/**
 * What is loaded, as one key for what replaces it as a whole: the station, or the saved recording.
 */
val PlayerItem.identity: Any
    get() =
        when (this) {
            is PlayerItem.LiveStation -> station.id
            is PlayerItem.SavedRecording -> recording.id
        }

/**
 * What the mini player's lines show of [item]: its name, and the [subtitle] under it, which is the
 * device's name while it is cast, [castingTo].
 */
private data class Shown(val item: PlayerItem, val subtitle: String?, val castingTo: CastingTo?)

/**
 * [line] in the room of a line of [style], a space laid out in it and never drawn nor read, centred
 * in it. A name or a song in a script that Android sets in a taller font than the app's, as Arabic,
 * is drawn over the room's edges, into the mini player's padding, rather than making the mini
 * player taller: its height never depends on what is loaded (docs/design-system.md, motion).
 */
@Composable
private fun LineInRoom(style: TextStyle, line: @Composable () -> Unit) {
    Layout(
        content = {
            Text(" ", Modifier.clearAndSetSemantics {}, style = style, maxLines = 1)
            Box { line() }
        },
    ) { measurables, constraints ->
        val room = measurables[0].measure(constraints.copy(minWidth = 0))
        val shown =
            measurables[1].measure(
                constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity),
            )
        val width = constraints.constrainWidth(shown.width)
        layout(width, room.height) { shown.place(0, (room.height - shown.height) / 2) }
    }
}

/**
 * The mini player's second line, on one line: the song, or a saved recording's date; or while
 * casting, the device's name after the icon of [castingTo], which screen readers hear as its label.
 */
@Composable
private fun SecondLine(text: String, castingTo: CastingTo?) {
    val line: @Composable (Modifier) -> Unit = {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = LocalContentColor.current,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = it,
        )
    }
    if (castingTo == null) return line(Modifier)
    val label = castingTo.label
    Row(verticalAlignment = Alignment.CenterVertically) {
        CrossfadeContent(castingTo.icon) {
            Icon(painterResource(it), contentDescription = null, modifier = Modifier.size(16.dp))
        }
        Spacer(Modifier.width(6.dp))
        line(Modifier.clearAndSetSemantics { contentDescription = label })
    }
}

/**
 * Play or Pause as an icon button, labelled with the action it performs; while [loading], the
 * loading ring around it, which takes no tap, so that Pause stays where it is and reachable.
 */
@Composable
private fun PlayPauseButton(offersPause: Boolean, loading: Boolean, onClick: () -> Unit) {
    // Labelled on the button, so that it reads one label while its icon cross-fades.
    val label = stringResource(if (offersPause) R.string.pause else R.string.play)
    Box(contentAlignment = Alignment.Center) {
        IconButton(
            onClick = onClick,
            shapes = IconButtonDefaults.shapes(),
            modifier = Modifier.semantics { contentDescription = label },
        ) {
            PlayPauseIcon(offersPause)
        }
        // As large as the button's container, Material's indicator at its own size and width.
        CrossfadeContent(loading) {
            if (it) {
                LoadingRing(
                    LocalContentColor.current,
                    Modifier.size(IconButtonDefaults.smallContainerSize().height),
                    strokeWidth = ProgressIndicatorDefaults.CircularStrokeWidth,
                )
            }
        }
    }
}

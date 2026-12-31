package com.celsoazevedo.radiohz.ui.player

import android.icu.text.DecimalFormatSymbols
import androidx.annotation.StringRes
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonShapes
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.playback.LONGEST_SLEEP_TIMER
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.RecordingState
import com.celsoazevedo.radiohz.playback.SongState
import com.celsoazevedo.radiohz.playback.station
import com.celsoazevedo.radiohz.ui.components.FavouriteButton
import com.celsoazevedo.radiohz.ui.components.FilledPlayPauseButton
import com.celsoazevedo.radiohz.ui.components.LoadingRing
import com.celsoazevedo.radiohz.ui.components.LocalFavouriteActions
import com.celsoazevedo.radiohz.ui.components.LocalPlayerActions
import com.celsoazevedo.radiohz.ui.components.MenuEntry
import com.celsoazevedo.radiohz.ui.components.MoreOptionsButton
import com.celsoazevedo.radiohz.ui.components.PlayerButtonSizes
import com.celsoazevedo.radiohz.ui.components.PlayerLogo
import com.celsoazevedo.radiohz.ui.components.PlayingLine
import com.celsoazevedo.radiohz.ui.components.RECORDING_SKIP
import com.celsoazevedo.radiohz.ui.components.RecordedSoFar
import com.celsoazevedo.radiohz.ui.components.RecordingLabel
import com.celsoazevedo.radiohz.ui.components.RecordingPosition
import com.celsoazevedo.radiohz.ui.components.RetryButton
import com.celsoazevedo.radiohz.ui.components.SkipButton
import com.celsoazevedo.radiohz.ui.components.appMenuSections
import com.celsoazevedo.radiohz.ui.components.itemClickable
import com.celsoazevedo.radiohz.ui.components.offersPause
import com.celsoazevedo.radiohz.ui.components.retryNamed
import com.celsoazevedo.radiohz.ui.format.formatClock
import com.celsoazevedo.radiohz.ui.format.formatSize
import com.celsoazevedo.radiohz.ui.format.isolated
import com.celsoazevedo.radiohz.ui.format.rememberTimeFormats
import com.celsoazevedo.radiohz.ui.format.songTitle
import com.celsoazevedo.radiohz.ui.format.stationDetails
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Features
import com.celsoazevedo.radiohz.ui.navigation.LocalFeatures
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.navigation.editStationPage
import com.celsoazevedo.radiohz.ui.theme.CrossfadeContent
import com.celsoazevedo.radiohz.ui.theme.FadeThroughContent
import com.celsoazevedo.radiohz.ui.theme.Motion
import com.celsoazevedo.radiohz.ui.theme.RingShape
import com.celsoazevedo.radiohz.ui.theme.startEdge
import kotlin.time.Duration
import kotlinx.coroutines.flow.Flow

/**
 * What the parts of Now playing draw and do, for what is loaded, [item]: its [state], the [model]'s
 * commands, and [onOpenTracks], which opens History › Tracks for the station, offered only while
 * History is on, and Record only while Recording is on, as [features] say. With [announceSong], as
 * on the page, screen readers announce each new song; not in the pane, beside the page the user is
 * in. [sleepTimerOpen] and [menuOpen] say whether the sleep timer's sheet and the three-dot menu
 * are open, kept above the layouts so that they stay open when the window changes from one to
 * another; so is [castSheet], which the Cast button opens.
 */
internal class PlayerParts(
    val item: PlayerItem,
    val state: NowPlayingState,
    val model: NowPlayingViewModel,
    val announceSong: Boolean,
    val sleepTimerOpen: MutableState<Boolean>,
    val menuOpen: MutableState<Boolean>,
    val castSheet: CastSheetState,
    val features: Features,
    private val openTracks: () -> Unit,
) {
    /** Opens History › Tracks for the station; null while History is off, which hides Tracks. */
    val onOpenTracks: (() -> Unit)? = openTracks.takeIf { features.history }

    val station = item.station

    /** The station, when a live station is loaded; null for a saved recording. */
    val liveStation = (item as? PlayerItem.LiveStation)?.station

    /** The recording, when a saved recording is loaded. */
    val savedRecording: Recording? = (item as? PlayerItem.SavedRecording)?.recording
}

/** The test tag of the song's room in Now playing, in which one song replaces another. */
internal const val PLAYER_SONG_TAG = "player_song"

/**
 * The test tag of the line under the station's name in Now playing, in which the stream's details
 * replace the listing's.
 */
internal const val PLAYER_DETAILS_TAG = "player_details"

/**
 * The test tag of the part of Now playing that holds the station's name, in which one station
 * replaces another.
 */
internal const val PLAYER_STATION_TAG = "player_station"

/** The test tag of the status line in Now playing, in which one kind replaces another. */
internal const val PLAYER_STATUS_TAG = "player_status"

/** The test tag of Now playing's artwork, the logo with its chip. */
internal const val ARTWORK_TAG = "artwork"

/** The test tag of the chip on the artwork, which says "LIVE" or "REC". */
internal const val ARTWORK_CHIP_TAG = "artwork_chip"

/**
 * The sizes of the controls in each layout: the shared player buttons ([buttons]) from the side of
 * their rounded squares, and the [gap] between the controls.
 */
internal enum class ControlSize(val buttons: PlayerButtonSizes, val gap: Dp) {
    /** Short windows: the least side, which keeps every touch target 48 dp. */
    Small(PlayerButtonSizes(48.dp), 8.dp),

    /** As the design: 54 dp squares beside a pill of 136 by 76 dp. */
    Regular(PlayerButtonSizes(54.dp), 8.dp),

    /** The lower half of the tabletop posture. */
    Large(PlayerButtonSizes(64.dp), 14.dp),
}

/**
 * The picture the station sends for the song on air, or else its logo or the radio icon
 * ([PlayerLogo]), as the artwork, with the chip that says whether what is loaded is a live station
 * or a saved recording ([LiveOrRecordingChip]) over the middle of its lower edge, in the room
 * [modifier] gives: the logo as large as leaves room under it for the chip's lower half, so that
 * the chip covers nothing outside the artwork, which is as wide as the logo, or as the chip where
 * that is wider and the room allows. Decorative: the station's name reads what the chip says
 * ([StationLine]).
 */
@Composable
internal fun Artwork(parts: PlayerParts, modifier: Modifier) {
    Layout(
        content = {
            PlayerLogo(
                parts.station,
                parts.state.songArtwork,
                shape = RoundedCornerShape(percent = 16),
            )
            LiveOrRecordingChip(live = parts.liveStation != null)
        },
        modifier = modifier.testTag(ARTWORK_TAG),
    ) { (logo, chip), constraints ->
        val chipPlaceable = chip.measure(constraints.copy(minWidth = 0, minHeight = 0))
        val above = chipPlaceable.height / 2
        val below = chipPlaceable.height - above
        val side = minOf(constraints.maxWidth, constraints.maxHeight - below).coerceAtLeast(0)
        val logoPlaceable = logo.measure(Constraints.fixed(side, side))
        val width = constraints.constrainWidth(maxOf(side, chipPlaceable.width))
        val height = constraints.constrainHeight(side + below)
        layout(width, height) {
            val top = (height - side - below) / 2
            logoPlaceable.place((width - side) / 2, top)
            chipPlaceable.place((width - chipPlaceable.width) / 2, top + side - above)
        }
    }
}

/** The width of the ring around [LiveOrRecordingChip], which parts it from the logo. */
private val ChipRing = 3.dp

/**
 * The chip on the artwork: the radio tower and "LIVE" for a [live] station, or the tape and "REC"
 * for a saved recording, in the accent colour, in a pill with a ring around it in
 * `surfaceContainerHighest`, a step from the page's tone, lighter in dark mode and darker in light,
 * which parts it from the logo. Not read: the station's name reads what it says.
 */
@Composable
private fun LiveOrRecordingChip(live: Boolean) {
    val colours = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.clearAndSetSemantics { testTag = ARTWORK_CHIP_TAG }
                .background(colours.surfaceContainerHighest, CircleShape)
                .padding(ChipRing)
                .background(colours.primary, CircleShape)
                .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Icon(
            painterResource(if (live) R.drawable.ic_cell_tower else R.drawable.ic_voicemail),
            contentDescription = null,
            tint = colours.onPrimary,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text =
                stringResource(
                    if (live) R.string.player_chip_live else R.string.player_chip_recording,
                ),
            style = MaterialTheme.typography.labelSmallEmphasized,
            color = colours.onPrimary,
        )
    }
}

/**
 * The station's name and its line, with the heart for a live station; then, for a live station, the
 * device it is cast to, if any, and the song; and the status under them.
 */
@Composable
internal fun StationAndSong(parts: PlayerParts) {
    StationLine(parts)
    val live = parts.liveStation
    if (live != null) {
        CastChip(parts.castSheet, parts.state)
        val songComes = songComes(parts)
        // A polite live region, always there, so that each new song is announced once as it
        // replaces the last, as the status line's changes are.
        val announce =
            if (parts.announceSong) Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            else Modifier
        // Room for a song of a line of title and one of artist, laid out as the song is, with 8 dp
        // below it, kept while the song is not known, as while the player connects, so that the
        // station above stays where it is; a song that takes more lines, or fewer once one has,
        // changes the room smoothly.
        val held = remember(live.id) { IntArray(1) }
        val song = parts.state.song
        // Laid out in no more or less than its own height, whatever room the parts above it leave:
        // as that changed, with the chip coming or going, the song would be announced again.
        Box(Modifier.wrapContentHeight(Alignment.Top, unbounded = true)) {
            Box(
                Modifier.testTag(PLAYER_SONG_TAG)
                    .fillMaxWidth()
                    // The change of size cuts what is drawn to its edges, and the song's focus ring
                    // is drawn round its text.
                    .layout { box, constraints ->
                        val more = SongRingRoom.roundToPx()
                        val wider = constraints.maxWidth + more * 2
                        val placed = box.measure(constraints.copy(wider, wider))
                        layout(constraints.maxWidth, placed.height) { placed.place(-more, 0) }
                    }
                    .animateContentSize(Motion.spatial())
                    .keepHeightWhile(song == SongState.NotKnownYet, held, none = !songComes)
                    .then(announce)
                    .padding(horizontal = SongRingRoom),
            ) {
                FadeThroughContent(
                    song,
                    Modifier.fillMaxWidth(),
                    room = {
                        Box(Modifier.padding(bottom = 8.dp)) {
                            Song(SongState.Known(OneLineSong), live.name) {}
                        }
                    },
                ) {
                    Song(it, live.name, parts.onOpenTracks)
                }
            }
        }
    }
    Status(parts.state.status, live?.name, parts.model::retry)
}

/**
 * Whether songs may come: not while another device plays the station by itself, when the app never
 * reads its stream, and the chip that names the device takes the place of the song's room. It is
 * the way the station goes now that counts, which is through this device for a recording too,
 * whatever Settings says.
 */
@Composable
private fun songComes(parts: PlayerParts): Boolean {
    val casting by parts.castSheet.cast.state.collectAsStateWithLifecycle()
    return parts.state.castingTo(casting.device)?.throughPhone != false
}

/** How far outside the song's text its focus ring is drawn at each side. */
private val SongRingRoom = 8.dp

/** A song of one line of title and one of artist, laid out for the song's room. */
private val OneLineSong = Song(text = " ", artist = " ", title = " ")

/**
 * Keeps the height it was last measured at, in [held], while [hold], if that is more than its
 * content's, so that what is above it in a column laid out from the bottom stays where it is; or
 * with [none], no height at all while [hold].
 */
private fun Modifier.keepHeightWhile(hold: Boolean, held: IntArray, none: Boolean): Modifier =
    layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        if (!hold) held[0] = placeable.height
        val height =
            when {
                !hold -> placeable.height
                none -> 0
                else -> maxOf(held[0], placeable.height)
            }
        layout(placeable.width, constraints.constrainHeight(height)) { placeable.place(0, 0) }
    }

/**
 * The station name, at most three lines, marked as a heading; under it "place · format bitrate",
 * the stream's format and bitrate once the player has read them, with no label of where a saved
 * station came from, or for a saved recording "Saved recording · Today, 18:32"; and the heart, for
 * a live station whose favourite state is known. The heart adds the station to favourites, or asks
 * to remove it, through the favourite actions, each with Undo.
 */
@Composable
private fun StationLine(parts: PlayerParts) {
    val station = parts.station
    val resources = LocalResources.current
    val times = rememberTimeFormats()
    val recording = parts.savedRecording
    val chipDescription =
        stringResource(
            if (recording != null) R.string.player_chip_recording_description
            else R.string.player_chip_live_description,
        )
    val subtitle =
        if (recording != null) {
            stringResource(R.string.saved_recording_when, times.dayAndTime(recording.startedAt))
        } else {
            stationDetails(resources, station, parts.state.streamFormat)
        }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = station.name,
                style = MaterialTheme.typography.headlineSmall,
                textAlign = startEdge,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                // What the chip on the artwork says, read after the name, so that it is read in
                // its place in every layout, wherever the artwork is.
                modifier =
                    Modifier.semantics {
                        heading()
                        stateDescription = chipDescription
                    },
            )
            // The line keeps a line's room, empty or not, so that the name stays where it is when
            // the stream's details replace the listing's, which they do in place; a line of
            // another height changes the room smoothly.
            FadeThroughContent(
                subtitle,
                Modifier.testTag(PLAYER_DETAILS_TAG).fillMaxWidth(),
                resize = true,
                room = { Details(" ") },
            ) {
                if (it.isNotEmpty()) Details(it)
            }
        }
        // The heart's room is kept until the favourites have been read, so that the name keeps
        // its lines when the heart appears.
        val live = parts.liveStation
        if (live != null) {
            val isFavourite = parts.state.isFavourite
            val favourites = LocalFavouriteActions.current
            Spacer(Modifier.width(8.dp))
            CrossfadeContent(
                isFavourite,
                contentKey = { it != null },
                room = { FavouriteButton(isFavourite = false, onClick = {}) },
            ) { shown ->
                if (shown != null) {
                    FavouriteButton(shown, { favourites.toggle(live.id, live.name, shown) })
                }
            }
        }
    }
}

/**
 * The line under the station's name, at most two lines, at the start of the room it is given, in
 * the layout's direction whatever the text's own.
 */
@Composable
private fun Details(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.wrapContentWidth(Alignment.Start),
    )
}

/**
 * The song line: nothing until song information arrives; "No song info" when the station sends
 * none; or the title with the artist below and an arrow, which together open the songs played on
 * [stationName]; with no [onOpenTracks], as while History is off, the title and artist alone. A
 * song that could not be split shows the station's text as its title.
 */
@Composable
private fun Song(song: SongState, stationName: String, onOpenTracks: (() -> Unit)?) {
    when (song) {
        SongState.NotKnownYet -> Unit
        SongState.None ->
            Text(
                text = stringResource(R.string.no_song_info),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 16.dp),
            )
        is SongState.Known ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier.padding(top = 8.dp)
                        .fillMaxWidth()
                        .then(
                            if (onOpenTracks != null) {
                                Modifier.itemClickable(
                                    onClick = onOpenTracks,
                                    onClickLabel =
                                        stringResource(
                                            R.string.player_show_songs_played,
                                            isolated(stationName),
                                        ),
                                    // The text is at the edges of what is tapped.
                                    ringShape = RingShape(corner = 12.dp, sides = -SongRingRoom),
                                )
                            } else {
                                Modifier
                            },
                        )
                        .heightIn(min = 48.dp)
                        .padding(vertical = 4.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = songTitle(song.song),
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = startEdge,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    song.song.artist?.let { artist ->
                        Text(
                            text = artist,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = startEdge,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (onOpenTracks != null) {
                    Icon(
                        painterResource(R.drawable.ic_chevron_right),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
    }
}

/**
 * Under the song, for a live station: the playing line, moving while playing and still when paused;
 * "Connecting" or "Reconnecting" with a loading indicator; "Waiting for network", which is not an
 * error; or the error with Retry, which calls [onRetry] and is named with [stationName], since a
 * page beside the pane can show a Retry of its own. For a saved recording, with no [stationName],
 * nothing, unless it cannot be played: then it says so, and Play tries again.
 *
 * It is one polite live region, always there, so that screen readers announce each change: a live
 * region is read when what it holds changes, not when it first appears. The playing line reads as
 * nothing.
 */
@Composable
private fun Status(status: PlayerStatus, stationName: String?, onRetry: () -> Unit) {
    // Not merged, so that it is not a stop of its own for a screen reader when it shows only the
    // playing line. What it holds is replaced in place, by kind: the playing line stays as it goes
    // from playing to paused. For a station its room is that of the tallest of its kinds, the error
    // with its Retry, laid out as it would show, with a little space above and below, so that
    // nothing above it moves as the player connects, plays or fails; each kind is centred in it.
    val kind = statusKind(status, live = stationName != null)
    val room: (@Composable () -> Unit)? =
        if (stationName == null) null
        else {
            {
                Box(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    StatusContent(StatusKind.Error, status, stationName, onRetry = {})
                }
            }
        }
    // The live region is on the node that holds what is replaced, whose own clip, for its change
    // of size, is part of the same node.
    FadeThroughContent(
        kind,
        Modifier.fillMaxWidth().testTag(PLAYER_STATUS_TAG).semantics {
            liveRegion = LiveRegionMode.Polite
        },
        resize = true,
        alignment = Alignment.CenterStart,
        room = room,
    ) { shown ->
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
            StatusContent(shown, status, stationName.orEmpty(), onRetry)
        }
    }
}

/** What the status line shows of [kind], for [status], with Retry naming [stationName]. */
@Composable
private fun StatusContent(
    kind: StatusKind,
    status: PlayerStatus,
    stationName: String,
    onRetry: () -> Unit,
) {
    when (kind) {
        StatusKind.None -> Unit
        StatusKind.RecordingError ->
            StatusText(R.string.recording_could_not_play, Modifier.padding(top = 12.dp))
        StatusKind.Line -> PlayingLine(status == PlayerStatus.Playing)
        // In one row with its Retry, so that the error takes little more room than the playing
        // line and the controls stay in view on a small phone.
        StatusKind.Error ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusText(R.string.player_error, Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                RetryButton(onRetry, retryNamed(stationName))
            }
        StatusKind.Connecting,
        StatusKind.Reconnecting,
        StatusKind.WaitingForNetwork ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                // The text says what it is waiting for, so the ring itself is not read.
                LoadingRing(MaterialTheme.colorScheme.primary, Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                StatusText(
                    when (kind) {
                        StatusKind.Reconnecting -> R.string.player_reconnecting
                        StatusKind.WaitingForNetwork -> R.string.player_waiting_for_network
                        else -> R.string.player_connecting
                    },
                    Modifier,
                )
            }
    }
}

/** What the status line shows, each replaced by the next in place. */
private enum class StatusKind {
    None,
    RecordingError,
    Line,
    Error,
    Connecting,
    Reconnecting,
    WaitingForNetwork,
}

/** What the status line shows for [status], for a [live] station or a saved recording. */
private fun statusKind(status: PlayerStatus, live: Boolean): StatusKind =
    when {
        !live -> if (status == PlayerStatus.Error) StatusKind.RecordingError else StatusKind.None
        status == PlayerStatus.Playing || status == PlayerStatus.Paused -> StatusKind.Line
        status == PlayerStatus.Error -> StatusKind.Error
        status == PlayerStatus.Reconnecting -> StatusKind.Reconnecting
        status == PlayerStatus.WaitingForNetwork -> StatusKind.WaitingForNetwork
        else -> StatusKind.Connecting
    }

/** A line of the status, in its quiet style. */
@Composable
private fun StatusText(@StringRes text: Int, modifier: Modifier) {
    Text(
        text = stringResource(text),
        style = MaterialTheme.typography.bodyMediumEmphasized,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

/**
 * The controls: for a live station the sleep timer, Play or Pause and Record or Stop, whose room
 * stays empty while Recording is off, so that Play or Pause keeps its place; for a saved recording
 * its position, the slider with the time played and the length, above Back 10 seconds, Play or
 * Pause and Forward 10 seconds (under them on a tabletop), as in Recordings' own player. Under
 * them, while recording, "Recording · time · size", or, for a format that cannot be recorded, the
 * reason, in a space kept while neither shows, so that the controls keep their place when a
 * recording starts or ends. Every control keeps its place, and what is above them theirs, when the
 * sleep timer is set or cleared, as [ControlsRow] lays them out.
 */
@Composable
internal fun ControlsAndRecording(
    parts: PlayerParts,
    size: ControlSize,
    alignment: Alignment.Horizontal,
) {
    val state = parts.state
    val model = parts.model
    val live = parts.liveStation != null
    val saved = parts.savedRecording
    Column(Modifier.fillMaxWidth(), horizontalAlignment = alignment) {
        val centred = alignment == Alignment.CenterHorizontally
        // Above the buttons, but under them on a tabletop, which keeps Play or Pause in the middle
        // of its half and the rest under it.
        val positionFirst = size != ControlSize.Large
        if (saved != null && positionFirst) {
            SavedPosition(saved, model, Modifier.padding(bottom = size.gap))
        }
        // Back and forward, as media controls, follow the direction of the recording, not of the
        // language, so they are not mirrored right to left; a station's controls are.
        val direction = if (saved != null) LayoutDirection.Ltr else LocalLayoutDirection.current
        CompositionLocalProvider(LocalLayoutDirection provides direction) {
            ControlsRow(size, centred) {
                val buttons = size.buttons
                if (live) {
                    if (parts.features.recording) {
                        val actions = LocalPlayerActions.current
                        RecordButton(state.recording, actions::record, actions::stopRecording, size)
                    } else {
                        Spacer(Modifier.size(buttons.side))
                    }
                }
                if (saved != null) {
                    SkipButton(false, true, { model.skip(saved, -RECORDING_SKIP) }, buttons)
                }
                FilledPlayPauseButton(state.status.offersPause, model::playOrPause, buttons)
                if (live) {
                    // It keeps its edge beside Play or Pause as its width changes.
                    SleepTimerButton(
                        state.sleepTimerSet,
                        model.sleepTimerLeft,
                        size,
                        onClick = { parts.sleepTimerOpen.value = true },
                        Alignment.CenterStart,
                    )
                    SleepTimerRoom(size)
                }
                if (saved != null) {
                    SkipButton(true, true, { model.skip(saved, RECORDING_SKIP) }, buttons)
                }
            }
        }
        if (saved != null && !positionFirst) {
            SavedPosition(saved, model, Modifier.padding(top = size.gap))
        }
        val textAlign = if (alignment == Alignment.CenterHorizontally) TextAlign.Center else null
        // Collected here, only while recording, and read below only by the line itself, so that
        // nothing else redraws once a second; the line comes once the first value has.
        val recorded =
            if (live && state.recording == RecordingState.InProgress) {
                model.recorded.collectAsStateWithLifecycle(initialValue = null)
            } else {
                null
            }
        val recordedKnown by remember(recorded) { derivedStateOf { recorded?.value != null } }
        val line =
            when {
                !live || !parts.features.recording -> null
                state.recording == RecordingState.InProgress ->
                    if (recordedKnown) RecordingState.InProgress else null
                state.recording == RecordingState.UnsupportedFormat -> state.recording
                else -> null
            }
        // In place: the recording line comes and goes in its kept room, that of a line of it.
        FadeThroughContent(
            line,
            Modifier.padding(top = 12.dp),
            room = { RecordingLabel(text = " ") },
        ) { shown ->
            when (shown) {
                RecordingState.InProgress -> recorded?.let { RecordingLine(it) }
                RecordingState.UnsupportedFormat ->
                    Text(
                        text = stringResource(R.string.player_cannot_record),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = textAlign,
                    )
                else -> Unit
            }
        }
    }
}

/** A row of the controls: each control with its x in the row, and the row's width, in pixels. */
private class ControlLine(val controls: List<Pair<Placeable, Int>>, val width: Int)

/**
 * Lays out Record or Stop, Play or Pause and the sleep timer, or for a saved recording Back 10
 * seconds, Play or Pause and Forward 10 seconds, [centred] or from the start, so that setting or
 * clearing the sleep timer moves none of them, nor what is above them. Without a sleep timer the
 * controls are in one row, in turn, Play or Pause in the middle when centred, and wrap in turn when
 * they do not fit. The sleep timer has a slot as wide and as tall as the widest it can be, its room
 * ([SleepTimerRoom], laid out and never placed), which decides the rows whatever it shows now. It
 * sits at its slot's start, beside Play or Pause, and widens into the slot. In one row, centred,
 * the row is as wide before Record or Stop as the slot after Play or Pause, so that Play or Pause
 * is in the middle, or as near it as fits. When the slot does not fit beside them, the sleep timer
 * takes a row of its own: above the rest, since the player keeps its controls at its bottom; below
 * on a tabletop ([size] Large), which keeps Play or Pause in the middle of its half. When even the
 * square buttons do not fit in one row, the controls wrap in turn.
 */
@Composable
private fun ControlsRow(size: ControlSize, centred: Boolean, content: @Composable () -> Unit) {
    Layout(content) { measurables, constraints ->
        val gap = size.gap.roundToPx()
        val maxWidth = constraints.maxWidth
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val room = measurables.firstOrNull { it.layoutId == SleepTimerRoomId }?.measure(loose)
        val controls =
            measurables.filter { it.layoutId != SleepTimerRoomId }.map { it.measure(loose) }
        val sleepTimer = controls.last().takeIf { room != null }
        val slot =
            ControlSlots(
                width = { if (it === sleepTimer) maxOf(it.width, room!!.width) else it.width },
                centred = centred,
            )
        fun height(control: Placeable) =
            if (control === sleepTimer) maxOf(control.height, room!!.height) else control.height
        val lines =
            sleepTimer
                ?.let {
                    sleepTimerLines(controls, slot, size.buttons.side.roundToPx(), gap, maxWidth)
                }
                ?.let { if (size == ControlSize.Large) it.reversed() else it }
                ?: wrappedLines(controls, slot, gap, maxWidth)
        val width = maxOf(constraints.minWidth, lines.maxOf { it.width })
        val heights = lines.map { line -> line.controls.maxOf { height(it.first) } }
        layout(width, heights.sum() + gap * (lines.size - 1)) {
            var y = 0
            lines.forEachIndexed { index, line ->
                val start = if (centred) (width - line.width) / 2 else 0
                line.controls.forEach { (control, x) ->
                    control.placeRelative(start + x, y + (heights[index] - control.height) / 2)
                }
                y += heights[index] + gap
            }
        }
    }
}

/**
 * The slots of the controls in [ControlsRow]: each as wide as [width] gives, the sleep timer's as
 * its room, and each control at its slot's end when [centred], at its start otherwise.
 */
private class ControlSlots(val width: (Placeable) -> Int, val centred: Boolean) {
    /** Where [control] is in a slot [slotWidth] wide. */
    fun inset(control: Placeable, slotWidth: Int = width(control)) =
        if (centred) slotWidth - control.width else 0
}

/**
 * Record or Stop, Play or Pause and the sleep timer as [ControlsRow] lays them out in their
 * [slot]s: one row, or the sleep timer's row then the rest's, with Play or Pause before a slot
 * [square] wide, that of the square buttons; null when there are not three controls or the square
 * buttons do not fit in one row. The sleep timer is at its slot's start, beside Play or Pause.
 */
private fun sleepTimerLines(
    controls: List<Placeable>,
    slot: ControlSlots,
    square: Int,
    gap: Int,
    maxWidth: Int,
): List<ControlLine>? {
    if (controls.size != 3) return null
    val (record, play, sleepTimer) = controls
    fun line(last: Placeable?, lastSlot: Int): ControlLine {
        // Centred, as wide before Record or Stop as the slot after Play or Pause, as it fits.
        val lead =
            if (slot.centred) {
                maxOf(record.width, minOf(lastSlot, maxWidth - (gap + play.width + gap + lastSlot)))
            } else {
                record.width
            }
        val playX = lead + gap
        val lastX = playX + play.width + gap
        val placed = listOfNotNull(last?.let { it to lastX })
        return ControlLine(
            listOf(record to lead - record.width, play to playX) + placed,
            lastX + lastSlot,
        )
    }
    val oneRow = line(sleepTimer, maxOf(square, slot.width(sleepTimer)))
    if (oneRow.width <= maxWidth) return listOf(oneRow)
    val rest = line(null, square)
    if (rest.width > maxWidth) return null
    val own = ControlLine(listOf(sleepTimer to 0), slot.width(sleepTimer))
    return listOf(own, rest)
}

/** [controls] in their [slot]s, in rows as wide as [maxWidth] allows, in turn, [gap] apart. */
private fun wrappedLines(
    controls: List<Placeable>,
    slot: ControlSlots,
    gap: Int,
    maxWidth: Int,
): List<ControlLine> {
    val lines = mutableListOf<ControlLine>()
    var line = mutableListOf<Pair<Placeable, Int>>()
    var width = 0
    controls.forEach { control ->
        if (line.isNotEmpty() && width + gap + slot.width(control) > maxWidth) {
            lines += ControlLine(line, width)
            line = mutableListOf()
        }
        val x = if (line.isEmpty()) 0 else width + gap
        line += control to x + slot.inset(control)
        width = x + slot.width(control)
    }
    return lines + ControlLine(line, width)
}

/**
 * The sleep timer button, which opens the sleep timer's sheet through [onClick]. While the timer is
 * set it shows the time left, from [timeLeft], and screen readers read it. As its width changes,
 * the button keeps the edge [alignment] gives, the one [ControlsRow] holds it by.
 */
@Composable
internal fun SleepTimerButton(
    set: Boolean,
    timeLeft: Flow<Duration>,
    size: ControlSize,
    onClick: () -> Unit,
    alignment: Alignment = Alignment.Center,
) {
    // Read only while set, so the page does not redraw each second otherwise.
    val left =
        if (set) {
            val value by timeLeft.collectAsStateWithLifecycle(initialValue = null)
            value
        } else {
            null
        }
    // The icon and the time left cross-fade, and the button's width follows smoothly.
    CrossfadeContent(
        left,
        contentKey = { it == null },
        resize = true,
        alignment = alignment,
    ) { shownLeft ->
        if (shownLeft == null) {
            FilledTonalIconButton(
                onClick = onClick,
                shapes = size.buttons.sideShapes,
                modifier = Modifier.size(size.buttons.side),
            ) {
                Icon(
                    painterResource(R.drawable.ic_timer),
                    contentDescription = stringResource(R.string.player_sleep_timer),
                    modifier = Modifier.size(size.buttons.sideIcon),
                )
            }
        } else {
            val time = formatClock(shownLeft, LocalConfiguration.current.locales[0])
            val label = stringResource(R.string.player_sleep_timer_left, time)
            TimeLeftButton(
                time,
                size,
                Modifier.semantics { contentDescription = label },
                onClick = onClick,
            )
        }
    }
}

/**
 * The sleep timer button while it is set: the [time] left in place of its icon, so that, with room
 * for the longest time, it still fits beside Play or Pause on a small phone.
 */
@Composable
private fun TimeLeftButton(
    time: String,
    size: ControlSize,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val shapes = size.buttons.sideShapes
    FilledTonalButton(
        onClick = onClick,
        shapes = ButtonShapes(shapes.shape, shapes.pressedShape),
        contentPadding = PaddingValues(horizontal = 16.dp),
        modifier = modifier.sizeIn(minWidth = size.buttons.side, minHeight = size.buttons.side),
    ) {
        Text(
            time,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

/**
 * The sleep timer's room, for [ControlsRow]: the button as wide as it can be. The time left is
 * never more than [LONGEST_SLEEP_TIMER], but where the locale's digits are not all equally wide a
 * shorter time can be wider, so the room is the widest of the longest time with every digit made
 * each of the locale's ten in turn: no time it shows has more digits, nor a wider one. Laid out to
 * decide the controls' rows, and never placed, so neither drawn nor read.
 */
@Composable
internal fun SleepTimerRoom(size: ControlSize) {
    val locale = LocalConfiguration.current.locales[0]
    val longest = formatClock(LONGEST_SLEEP_TIMER, locale)
    // The box is as wide as the widest of the ten.
    Box(Modifier.layoutId(SleepTimerRoomId).clearAndSetSemantics {}) {
        DecimalFormatSymbols.getInstance(locale).digitStrings.forEach { digit ->
            val time = buildString {
                longest.codePoints().forEach {
                    if (Character.isDigit(it)) append(digit) else appendCodePoint(it)
                }
            }
            TimeLeftButton(time, size, Modifier, onClick = {})
        }
    }
}

/** The layout ID of [SleepTimerRoom]. */
private object SleepTimerRoomId

/**
 * The saved [recording]'s position, the shared [RecordingPosition], with the [model]'s position and
 * seek. The player shows only what is loaded, so the slider is always enabled; while the recording
 * fades out after another item is loaded, it keeps its last position.
 */
@Composable
private fun SavedPosition(recording: Recording, model: NowPlayingViewModel, modifier: Modifier) {
    val position = remember(model, recording.id) { model.position(recording) }
    RecordingPosition(
        recording = recording,
        position = position,
        startAt = model.positionNow(recording),
        onSeek = { model.seekTo(recording, it) },
        modifier = modifier.fillMaxWidth(),
    )
}

/**
 * Record, a filled tonal rounded square in the theme's colours, which calls [onRecord]; disabled
 * while the format is not known and for a format that cannot be recorded. While recording it is
 * Stop, filled in the recording red with the stop shape, so recording does not rest on colour
 * alone, which calls [onStop]. Each asks first, through the player actions.
 */
@Composable
private fun RecordButton(
    recording: RecordingState,
    onRecord: () -> Unit,
    onStop: () -> Unit,
    size: ControlSize,
) {
    CrossfadeContent(recording, contentKey = { it == RecordingState.InProgress }) {
        RecordOrStop(it, onRecord, onStop, size)
    }
}

/** Record or, while recording, Stop: see [RecordButton]. */
@Composable
private fun RecordOrStop(
    recording: RecordingState,
    onRecord: () -> Unit,
    onStop: () -> Unit,
    size: ControlSize,
) {
    val colours = MaterialTheme.colorScheme
    val buttons = size.buttons
    if (recording == RecordingState.InProgress) {
        FilledIconButton(
            onClick = onStop,
            shapes = buttons.sideShapes,
            colors =
                IconButtonDefaults.filledIconButtonColors(
                    containerColor = colours.error,
                    contentColor = colours.onError,
                ),
            modifier = Modifier.size(buttons.side),
        ) {
            Icon(
                painterResource(R.drawable.ic_stop_filled),
                contentDescription = stringResource(R.string.stop_recording),
                modifier = Modifier.size(buttons.sideIcon),
            )
        }
    } else {
        FilledTonalIconButton(
            onClick = onRecord,
            enabled = recording == RecordingState.Available,
            shapes = buttons.sideShapes,
            modifier = Modifier.size(buttons.side),
        ) {
            Icon(
                painterResource(R.drawable.ic_fiber_manual_record_filled),
                contentDescription = stringResource(R.string.player_record),
                modifier = Modifier.size(buttons.sideIcon),
            )
        }
    }
}

/**
 * "Recording · 12:48 · 12.3 MB", from [recorded], once a second, whether the recording copies the
 * stream or converts it.
 */
@Composable
private fun RecordingLine(recorded: State<RecordedSoFar?>) {
    val current = recorded.value ?: return
    val resources = LocalResources.current
    RecordingLabel(
        text =
            stringResource(
                R.string.player_recording_time_size,
                formatClock(current.time, LocalConfiguration.current.locales[0]),
                formatSize(resources, current.bytes),
            ),
    )
}

/** "Songs played on Harbour Jazz", a link to History › Tracks for the station, on a tabletop. */
@Composable
internal fun SongsPlayedLink(stationName: String, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        shapes = ButtonDefaults.shapes(),
        contentPadding = ButtonDefaults.TextButtonContentPadding,
    ) {
        Icon(
            painterResource(R.drawable.ic_queue_music),
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.player_songs_played, isolated(stationName)))
        Icon(
            painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
    }
}

/**
 * The player's three-dot menu for [item], what is loaded: in a section of their own, Station
 * details, Edit station and, while alarms are on, Set alarm, which asks for the time of an alarm
 * with it, for a live station, or Recording details for a saved recording, each opened with
 * [navigator]; then the app menu's sections. With nothing loaded, only the app menu's: a section
 * left empty is not shown. Open while [expanded] is true. Its button is labelled "More options for
 * Now playing", so that it reads apart from the three-dot button of the page beside the pane.
 */
@Composable
internal fun PlayerMenu(
    item: PlayerItem?,
    expanded: MutableState<Boolean>,
    navigator: Navigator,
) {
    val alarms = LocalFeatures.current.alarms
    MoreOptionsButton(
        contentDescription = stringResource(R.string.player_more_options),
        expanded = expanded,
    ) { close ->
        val station = item?.station
        val own =
            if (station == null) {
                emptyList()
            } else {
                listOfNotNull(
                    (item as? PlayerItem.LiveStation)?.let {
                        MenuEntry(
                            stringResource(R.string.player_station_details),
                            R.drawable.ic_description,
                        ) {
                            close()
                            navigator.navigate(Destination.StationDetails(station.id))
                        }
                    },
                    (item as? PlayerItem.LiveStation)?.let {
                        MenuEntry(stringResource(R.string.edit_station), R.drawable.ic_edit) {
                            close()
                            navigator.navigate(editStationPage(station))
                        }
                    },
                    (item as? PlayerItem.LiveStation)
                        ?.takeIf { alarms }
                        ?.let {
                            MenuEntry(stringResource(R.string.alarms_set), R.drawable.ic_alarm) {
                                close()
                                navigator.navigate(Destination.SetAlarm(station.id))
                            }
                        },
                    (item as? PlayerItem.SavedRecording)?.let {
                        MenuEntry(
                            stringResource(R.string.recording_details_title),
                            R.drawable.ic_description,
                        ) {
                            close()
                            navigator.navigate(Destination.RecordingDetails(it.recording.id))
                        }
                    },
                )
            }
        listOf(own) + appMenuSections(close)
    }
}

package com.celsoazevedo.radiohz.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.SongState
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.ui.format.flag
import com.celsoazevedo.radiohz.ui.format.rememberTimeFormats
import com.celsoazevedo.radiohz.ui.theme.Dimens
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/*
 * Every shared component in each of its states, with SampleData's awkward cases (no logo, no
 * place, unknown format, a very long name, a right-to-left name), grouped for the screenshot and
 * accessibility tests. Text the app would take from a feature's strings is written here as test
 * data.
 */

/** Station rows, list rows and grid tiles. */
@Composable
fun RowsGallery() {
    val times = rememberTimeFormats()
    Column {
        StationRow(SampleData.harbourJazz, isFavourite = true, onClick = {}, onFavouriteClick = {})
        StationRow(SampleData.meadowTalk, isFavourite = false, onClick = {}, onFavouriteClick = {})
        StationRow(SampleData.nowherePop, isFavourite = false, onClick = {}, onFavouriteClick = {})
        StationRow(
            SampleData.riversideClassical,
            isFavourite = false,
            onClick = {},
            onFavouriteClick = {},
        )
        StationRow(SampleData.longName, isFavourite = true, onClick = {}, onFavouriteClick = {})
        StationRow(SampleData.rightToLeft, isFavourite = true, onClick = {}, onFavouriteClick = {})
        StationRow(
            SampleData.harbourJazz,
            isFavourite = true,
            onClick = {},
            onFavouriteClick = {},
            showLabels = false,
            playing = true,
            onLongClick = {},
        )
        HorizontalDivider()
        val session = SampleData.sessionInProgress
        ListRow(
            headline = session.station.name,
            supporting = times.range(session.startedAt, session.endedAt) + " · 2 songs",
            summary = true,
            accent = true,
            leading = { StationLogo(session.station, Modifier.size(Dimens.listRowLogo)) },
            trailing = { PlayIcon() },
            onClick = {},
        )
        ListRow(
            headline = SampleData.sessionNoSongInfo.station.name,
            supporting =
                times.range(
                    SampleData.sessionNoSongInfo.startedAt,
                    SampleData.sessionNoSongInfo.endedAt,
                ) + " · No song info",
            summary = true,
            selected = true,
            leading = {
                StationLogo(SampleData.sessionNoSongInfo.station, Modifier.size(Dimens.listRowLogo))
            },
            onClick = {},
        )
        val track = SampleData.tracks.getValue(SampleData.sessionWithSongs)[1]
        ListRow(
            headline = track.song.title!!,
            supporting = track.song.artist + " · " + track.stationName,
            summary = true,
            leading = {
                Text(
                    times.time(track.playedAt),
                    style = MaterialTheme.typography.bodyMediumEmphasized,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            trailing = {
                CopyButton(track.song.text, contentDescription = "Copy " + track.song.text)
            },
        )
        val recording = SampleData.recordingLongName
        ListRow(
            headline = recording.station.name,
            supporting = times.dayAndTime(recording.startedAt) + " · 2:13:02",
            summary = true,
            leading = { StationLogo(recording.station, Modifier.size(Dimens.listRowLogo)) },
            trailing = {
                IconButton(onClick = {}) {
                    Icon(painterResource(R.drawable.ic_share), "Share " + recording.station.name)
                }
            },
            onClick = {},
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(Dimens.gridGap),
            modifier = Modifier.padding(Dimens.pageMargin),
        ) {
            listOf(SampleData.harbourJazz, SampleData.longName, SampleData.rightToLeft).forEach {
                StationTile(
                    it,
                    onClick = {},
                    playing = it == SampleData.harbourJazz,
                    onLongClick = {},
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** The playing icon a session in progress shows in place of its play button. */
@Composable
private fun PlayIcon() {
    Icon(
        painterResource(R.drawable.ic_graphic_eq),
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(12.dp),
    )
}

/** The mini player in each state, the playing line, the recording label and the total card. */
@Composable
fun PlayerGallery() {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(vertical = 8.dp),
    ) {
        val playing = SampleData.playing
        MiniPlayer(playing.item!!, playing.status, playing.song, null, {}, {})
        MiniPlayer(
            playing.item,
            playing.status,
            playing.song,
            SampleData.recordingProgress.recorded,
            {},
            {},
        )
        val connecting = SampleData.connecting
        MiniPlayer(connecting.item!!, connecting.status, connecting.song, null, {}, {})
        val quiet = SampleData.playingNoSongInfo
        MiniPlayer(quiet.item!!, PlayerStatus.Paused, quiet.song, null, {}, {})
        val saved = SampleData.playingRecording
        MiniPlayer(saved.item!!, saved.status, saved.song, null, {}, {})
        val longSong = SampleData.tracks.getValue(SampleData.sessionWithSongs)[1].song
        MiniPlayer(
            PlayerItem.LiveStation(SampleData.longName),
            PlayerStatus.Error,
            SongState.Known(longSong),
            1.hours + 2.minutes,
            {},
            {},
        )
        val line = Modifier.padding(horizontal = Dimens.pageMargin)
        PlayingLine(playing = true, modifier = line)
        PlayingLine(playing = false, modifier = line)
        RecordingLabel(
            text = "Recording · 12:48 · 12.3 MB",
            modifier = line,
        )
        TotalCard(
            totalBytes = 232_000_000,
            files = 5,
            duration = 2.hours + 45.minutes,
            freeBytes = 41_000_000_000,
            folder = "Music/RadioHz",
            onOpenFolder = {},
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        TotalCard(
            totalBytes = 12_300_000,
            files = 1,
            duration = 12.minutes,
            freeBytes = null,
            folder = "Music/RadioHz",
            onOpenFolder = {},
            modifier = Modifier.padding(horizontal = 12.dp),
        )
    }
}

/**
 * Headers, shortcuts, chips, tabs, the sort line, switches, choice rows, the choice group and
 * buttons.
 */
@Composable
fun ControlsGallery() {
    Column {
        PageHeader(stringResource(R.string.tab_stations))
        SubPageHeader("Appearance", onBack = {})
        SectionHeader("Popular worldwide", onClick = {})
        GroupHeader("Today")
        ShortcutRow {
            Shortcut("Portugal", onClick = {}, leading = flag(Country("PT")))
            Shortcut("Popular", onClick = {})
            Shortcut("Jazz", onClick = {})
            Shortcut("Classical", onClick = {})
            Shortcut("Electronic", onClick = {})
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = Dimens.pageMargin),
        ) {
            RemovableChip(SampleData.rightToLeft.name, onRemove = {})
        }
        PageTabs(listOf("Listening", "Tracks", "Recordings"), selected = 0, onSelect = {})
        SortLine(
            sorts = listOf("Your order", "Name", "Recently played", "Recently added"),
            selected = 0,
            onSort = {},
            count = "12 stations",
        ) {
            IconButton(onClick = {}) {
                Icon(painterResource(R.drawable.ic_grid_view), "Show as grid")
            }
        }
        SwitchRow(
            label = "Pure black",
            description = "Black backgrounds when dark",
            checked = true,
            onCheckedChange = {},
        )
        SwitchRow(label = "Pure black", checked = false, onCheckedChange = {})
        Column(Modifier.selectableGroup()) {
            ChoiceRow("Automatic", selected = true, onClick = {}, detail = "Portugal")
            ChoiceRow("France", selected = false, onClick = {})
        }
        ChoiceButtonGroup(
            choices = listOf("System", "Light", "Dark"),
            selected = 0,
            onSelect = {},
            modifier = Modifier.padding(horizontal = Dimens.pageMargin),
        )
        Row(Modifier.padding(horizontal = Dimens.pageMargin)) {
            FavouriteButton(isFavourite = true, onClick = {})
            FavouriteButton(isFavourite = false, onClick = {})
            CopyButton("Blue Pier Quartet - Low Tide", contentDescription = "Copy Low Tide")
            MoreOptionsButton()
        }
    }
}

/** The list states, each in a box of its own. */
@Composable
fun StatesGallery() {
    val box = Modifier.fillMaxWidth().heightIn(min = 180.dp)
    Column {
        ListStateContent(ListState.Loading, "", "", onRetry = {}, modifier = box) {}
        HorizontalDivider()
        EmptyState(
            "Nothing is playing",
            detail = "Choose a station to start listening.",
            modifier = box,
        )
        HorizontalDivider()
        ListStateContent(
            ListState.Error,
            emptyText = "",
            errorText = "Could not load stations",
            onRetry = {},
            modifier = box,
        ) {}
        HorizontalDivider()
        ListStateContent(
            ListState.Showing(listOf(SampleData.harbourJazz), refreshFailed = true),
            emptyText = "",
            errorText = "",
            onRetry = {},
        ) { stations ->
            stations.forEach {
                StationRow(it, isFavourite = true, onClick = {}, onFavouriteClick = {})
            }
        }
    }
}

/** A dialog over a page. */
@Composable
fun DialogGallery() {
    Box(Modifier.fillMaxSize()) {
        EndRecordingDialog(stringResource(R.string.menu_exit), onConfirm = {}, onDismiss = {})
    }
}

/** A window of one choice over a page, the second chosen. */
@Composable
fun ChoiceDialogGallery() {
    Box(Modifier.fillMaxSize()) {
        ChoiceDialog(
            "Keep history",
            listOf("Forever", "1 year", "6 months", "3 months", "1 month"),
            selected = 1,
            onSelect = {},
            onDismiss = {},
        )
    }
}

/** A window of checkboxes over a page, one not ticked. */
@Composable
fun CheckboxDialogGallery() {
    Box(Modifier.fillMaxSize()) {
        CheckboxDialog(
            "Delete history",
            listOf("Listening history", "Tracks", "Recordings"),
            listOf(true, false, true),
            onCheck = { _, _ -> },
            confirmLabel = "Delete",
            onConfirm = {},
            onDismiss = {},
        )
    }
}

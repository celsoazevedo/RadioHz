package com.celsoazevedo.radiohz.ui.components

import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.PlayerStatus
import com.celsoazevedo.radiohz.playback.SongState
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.ui.format.flag
import com.celsoazevedo.radiohz.ui.theme.Dimens
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** One component in one state, alone on screen, for the accessibility checks. */
class Case(private val name: String, val content: @Composable () -> Unit) {
    override fun toString() = name
}

/**
 * Every shared component in each of its states, each alone, with SampleData's awkward cases (no
 * logo, no place, unknown format, a very long name, a right-to-left name). Text the app would take
 * from a feature's strings is written here as test data.
 */
val componentCases: List<Case> =
    listOf(
        Case("station row") {
            StationRow(SampleData.harbourJazz, true, onClick = {}, onFavouriteClick = {})
        },
        Case("station row, long name, no logo") {
            StationRow(SampleData.longName, false, onClick = {}, onFavouriteClick = {})
        },
        Case("station row, right to left, no place") {
            StationRow(SampleData.rightToLeft, true, onClick = {}, onFavouriteClick = {})
        },
        Case("station row, unknown format, heart not known") {
            StationRow(SampleData.riversideClassical, null, onClick = {}, onFavouriteClick = {})
        },
        Case("station row, playing, with press and hold") {
            StationRow(
                SampleData.harbourJazz,
                true,
                onClick = {},
                onFavouriteClick = {},
                showLabels = false,
                playing = true,
                onLongClick = {},
                onLongClickLabel = "Open the menu",
            )
        },
        Case("list row, accent, clickable") {
            ListRow(
                "Harbour Jazz",
                supporting = "17:50 - now · 2 songs",
                accent = true,
                leading = {
                    StationLogo(SampleData.harbourJazz, Modifier.size(Dimens.listRowLogo))
                },
                trailing = {
                    IconButton(onClick = {}) {
                        Icon(painterResource(R.drawable.ic_share), "Share Harbour Jazz")
                    }
                },
                onClick = {},
            )
        },
        Case("list row, selected") {
            ListRow("FIP", supporting = "18:20 - 19:05 · 7 songs", selected = true, onClick = {})
        },
        Case("list row, long text, with press and hold") {
            ListRow(
                SampleData.longName.name,
                supporting = "Today, 16:30 · 2:13:02 · 191 MB · " + SampleData.longName.name,
                leading = { StationLogo(SampleData.longName, Modifier.size(Dimens.listRowLogo)) },
                onClick = {},
                onLongClick = {},
                onLongClickLabel = "Open the menu",
            )
        },
        Case("list row with a copy button") {
            ListRow(
                "Low Tide",
                supporting = "Blue Pier Quartet · Harbour Jazz",
                trailing = { CopyButton("Low Tide", contentDescription = "Copy Low Tide") },
            )
        },
        Case("choice rows") {
            Column(Modifier.selectableGroup()) {
                ChoiceRow("Automatic", selected = true, onClick = {}, detail = "Portugal")
                ChoiceRow("France", selected = false, onClick = {})
            }
        },
        Case("tile, playing") {
            StationTile(SampleData.longName, onClick = {}, playing = true, onLongClick = {})
        },
        Case("tile") { StationTile(SampleData.rightToLeft, onClick = {}) },
        Case("mini player, playing") {
            val state = SampleData.playing
            MiniPlayer(state.item!!, state.status, state.song, null, {}, {})
        },
        Case("mini player, connecting") {
            val state = SampleData.connecting
            MiniPlayer(state.item!!, state.status, state.song, null, {}, {})
        },
        Case("mini player, paused, no song info") {
            val state = SampleData.playingNoSongInfo
            MiniPlayer(state.item!!, PlayerStatus.Paused, state.song, null, {}, {})
        },
        Case("mini player, recording") {
            val state = SampleData.recording
            MiniPlayer(state.item!!, state.status, state.song, 12.minutes + 48.seconds, {}, {})
        },
        Case("mini player, saved recording") {
            val state = SampleData.playingRecording
            MiniPlayer(state.item!!, state.status, state.song, null, {}, {})
        },
        Case("mini player, error") {
            val state = SampleData.playingNoSongInfo
            MiniPlayer(state.item!!, PlayerStatus.Error, state.song, null, {}, {})
        },
        Case("mini player, long name and song, recording for hours") {
            MiniPlayer(
                PlayerItem.LiveStation(SampleData.longName),
                PlayerStatus.Playing,
                SongState.Known(SampleData.tracks.getValue(SampleData.sessionWithSongs)[1].song),
                10.hours + 2.minutes,
                {},
                {},
            )
        },
        Case("mini player, right-to-left name and song, recording") {
            MiniPlayer(
                PlayerItem.LiveStation(SampleData.rightToLeft),
                PlayerStatus.Playing,
                SongState.Known(Song("كريم حداد - أغنية الصباح", "كريم حداد", "أغنية الصباح")),
                1.minutes,
                {},
                {},
            )
        },
        Case("playing line, moving") { PlayingLine(playing = true) },
        Case("playing line, still") { PlayingLine(playing = false) },
        Case("recording label") { RecordingLabel("Recording · 12:48 · 12.3 MB") },
        Case("recording label, contained") {
            RecordingLabel("12:48", contained = true, contentDescription = "Recording · 12:48")
        },
        Case("filled play or pause button, play, the player's pill") {
            FilledPlayPauseButton(false, {}, PlayerButtonSizes(48.dp))
        },
        Case("filled play or pause button, pause") {
            FilledPlayPauseButton(true, {}, PlayerButtonSizes(54.dp))
        },
        Case("skip buttons, tonal rounded squares, disabled and enabled") {
            Row {
                val sizes = PlayerButtonSizes(48.dp)
                SkipButton(false, false, {}, sizes)
                SkipButton(true, true, {}, sizes)
            }
        },
        Case("total card") {
            TotalCard(232_000_000, 5, 2.hours, 41_000_000_000, "Music/RadioHz", {})
        },
        Case("total card, free space not known") {
            TotalCard(12_300_000, 1, 12.minutes, null, "Music/RadioHz", {})
        },
        Case("page header") { PageHeader("Favourites") },
        Case("page header with an action") {
            PageHeader("History") {
                IconButton(onClick = {}) { Icon(painterResource(R.drawable.ic_search), "Search") }
            }
        },
        Case("sub-page header") { SubPageHeader("Appearance", onBack = {}) },
        Case("section header") { SectionHeader("Popular worldwide", onClick = {}) },
        Case("group header") { GroupHeader("Yesterday") },
        Case("shortcut with a flag") {
            Shortcut("Portugal", onClick = {}, leading = flag(Country("PT")))
        },
        Case("shortcut") { Shortcut("Jazz", onClick = {}) },
        Case("shortcut row") {
            ShortcutRow {
                listOf("Pop", "Rock", "News").forEach {
                    Shortcut(it, onClick = {})
                }
            }
        },
        Case("removable chip") { RemovableChip(SampleData.longName.name, onRemove = {}) },
        Case("page tabs") {
            PageTabs(listOf("Listening", "Tracks", "Recordings"), 1, onSelect = {})
        },
        Case("sort line") {
            SortLine(listOf("Your order", "Name"), 0, onSort = {}, count = "12 stations") {
                IconButton(onClick = {}) {
                    Icon(painterResource(R.drawable.ic_grid_view), "Show as grid")
                }
            }
        },
        Case("switch row, on, with a description") {
            SwitchRow("Pure black", true, {}, description = "Black backgrounds when dark")
        },
        Case("switch row, off") { SwitchRow("Pure black", false, {}) },
        // Inset by the page's margins, as every page places it.
        Case("choice button group") {
            ChoiceButtonGroup(
                listOf("System", "Light", "Dark"),
                2,
                onSelect = {},
                modifier = Modifier.padding(horizontal = Dimens.pageMargin),
            )
        },
        Case("favourite button") { FavouriteButton(isFavourite = false, onClick = {}) },
        Case("favourite button, naming the station") {
            FavouriteButton(isFavourite = true, onClick = {}, stationName = "FIP")
        },
        Case("copy button") { CopyButton("Low Tide", contentDescription = "Copy Low Tide") },
        Case("dialog") { EndRecordingDialog("Exit", onConfirm = {}, onDismiss = {}) },
        Case("confirm dialog") {
            ConfirmDialog(
                "Clear listening history?",
                "Tracks, favourites, recordings and settings will be kept.",
                "Clear",
                onConfirm = {},
                onDismiss = {},
            )
        },
        Case("choice dialog") {
            ChoiceDialog(
                "Keep history",
                listOf("Forever", "1 year", "6 months"),
                selected = 1,
                onSelect = {},
                onDismiss = {},
            )
        },
        Case("checkbox dialog") {
            CheckboxDialog(
                "Delete history",
                listOf("Listening history", "Tracks", "Recordings"),
                listOf(true, false, true),
                onCheck = { _, _ -> },
                confirmLabel = "Delete",
                onConfirm = {},
                onDismiss = {},
            )
        },
        Case("menu") {
            Box {
                MoreOptionsButton()
                Menu(expanded = true, onDismissRequest = {}, sections = appMenuSections {})
            }
        },
        Case("menu of a row's own") {
            Box {
                Menu(
                    expanded = true,
                    onDismissRequest = {},
                    sections =
                        listOf(
                            listOf(
                                MenuEntry("Open with another app", R.drawable.ic_open_in_new) {},
                            ),
                            listOf(
                                MenuEntry("Delete", R.drawable.ic_delete, destructive = true) {},
                            ),
                        ),
                )
            }
        },
        Case("more options button") { MoreOptionsButton() },
        Case("more options button, naming the item") {
            MoreOptionsButton(contentDescription = "More options for Low Tide") { emptyList() }
        },
        Case("loading") { LoadingState() },
        Case("empty") { EmptyState("No favourites yet") },
        Case("empty, with detail") {
            EmptyState("Nothing is playing", detail = "Choose a station to start listening.")
        },
        Case("error") { ErrorState("Could not load stations", onRetry = {}) },
        Case("error, naming what it retries") {
            ErrorState(
                "Could not load stations",
                onRetry = {},
                retryLabel = "Retry Popular in Portugal",
            )
        },
        Case("could not update") {
            ListStateContent(
                ListState.Showing(Unit, refreshFailed = true),
                emptyText = "",
                errorText = "",
                onRetry = {},
            ) {}
        },
        Case("could not update, naming what it retries") {
            CouldNotUpdate(onRetry = {}, retryLabel = "Retry Jazz")
        },
        Case("could not load more, naming what it retries") {
            val opened = remember { MutableTransitionState(true) }
            CouldNotLoadMore(opened, onRetry = {}, retryLabel = "Retry Listening")
        },
    )

/** [componentCases] as the parameters of a parameterized Robolectric test. */
fun componentParameters(): List<Array<Any>> = componentCases.map { arrayOf(it) }

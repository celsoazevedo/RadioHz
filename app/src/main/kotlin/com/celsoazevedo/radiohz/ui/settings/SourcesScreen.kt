package com.celsoazevedo.radiohz.ui.settings

import android.icu.text.ListFormatter
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.data.model.IcecastStatus
import com.celsoazevedo.radiohz.data.model.IcecastUpdate
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.ui.alarms.time
import com.celsoazevedo.radiohz.ui.components.Announcement
import com.celsoazevedo.radiohz.ui.components.ChoiceDialog
import com.celsoazevedo.radiohz.ui.components.ConfirmDialog
import com.celsoazevedo.radiohz.ui.components.ErrorState
import com.celsoazevedo.radiohz.ui.components.Group
import com.celsoazevedo.radiohz.ui.components.GroupHeader
import com.celsoazevedo.radiohz.ui.components.GroupItem
import com.celsoazevedo.radiohz.ui.components.GroupPlace
import com.celsoazevedo.radiohz.ui.components.ListRow
import com.celsoazevedo.radiohz.ui.components.LocalAppMenuActions
import com.celsoazevedo.radiohz.ui.components.MenuEntry
import com.celsoazevedo.radiohz.ui.components.MoreOptionsButton
import com.celsoazevedo.radiohz.ui.components.SnackbarMessage
import com.celsoazevedo.radiohz.ui.components.StationLogo
import com.celsoazevedo.radiohz.ui.components.SubPage
import com.celsoazevedo.radiohz.ui.components.SwitchRow
import com.celsoazevedo.radiohz.ui.components.TonalIcon
import com.celsoazevedo.radiohz.ui.components.rememberWebPageOpener
import com.celsoazevedo.radiohz.ui.components.withoutBottom
import com.celsoazevedo.radiohz.ui.format.isolated
import com.celsoazevedo.radiohz.ui.format.rememberTimeFormats
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.theme.CrossfadeContent
import com.celsoazevedo.radiohz.ui.theme.Dimens

/**
 * Settings › Sources (docs/features/settings-and-menu.md, sources): radio-browser, whose switch is
 * always on, and the switch of the play reports sent to it; the Icecast directory's switch, and
 * while it is on, its settings, and when its list was last updated, with Update; then Your
 * stations: Add a station, which opens the page the app menu's Add a station opens, and the
 * stations the user added, each opening its form to edit it, with a menu to add it to radio-browser
 * in the browser or to delete it, asked first. Each of the three is a group. The page is a lazy
 * list, since backups can bring many stations the user added.
 */
@Composable
fun SourcesScreen(model: SourcesViewModel, navigator: Navigator) {
    val state by model.state.collectAsStateWithLifecycle()
    val menu = LocalAppMenuActions.current
    val openWebPage = rememberWebPageOpener()
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var choosingUpdate by rememberSaveable { mutableStateOf(false) }

    SnackbarMessage(
        when (val message = state.message) {
            null -> null
            is SourcesMessage.Text -> stringResource(message.text)
            is SourcesMessage.Deleted ->
                stringResource(R.string.sources_deleted, isolated(message.name))
        },
        model::messageShown,
    )

    SubPage(Destination.Sources, stringResource(R.string.settings_sources), navigator::back) {
        padding ->
        // Nothing shows before the settings are read, so that no row moves as they arrive.
        val icecast = state.icecast ?: return@SubPage
        val stations = (state.stations as? ListState.Showing)?.items.orEmpty()
        LazyColumn(
            Modifier.fillMaxSize().padding(padding.withoutBottom()),
            contentPadding =
                PaddingValues(bottom = padding.calculateBottomPadding() + Dimens.groupsEnd),
        ) {
            item(key = RADIO_BROWSER_KEY) {
                Group {
                    item {
                        SwitchRow(
                            label = stringResource(R.string.sources_radio_browser),
                            description = stringResource(R.string.sources_radio_browser_detail),
                            checked = true,
                            onCheckedChange = {},
                            enabled = false,
                            icon = R.drawable.ic_public,
                        )
                    }
                    item {
                        SwitchRow(
                            label = stringResource(R.string.sources_play_reports),
                            description = stringResource(R.string.sources_play_reports_detail),
                            checked = state.playReports,
                            onCheckedChange = model::setPlayReports,
                            icon = R.drawable.ic_upload,
                        )
                    }
                }
            }
            item(key = ICECAST_KEY) {
                IcecastGroup(
                    icecast,
                    state.icecastStatus,
                    state.icecastUpdated,
                    model,
                    onChooseUpdate = { choosingUpdate = true },
                )
            }
            // Your stations: Add a station, then each of the user's stations, one group.
            item(key = YOUR_STATIONS_KEY) {
                Column {
                    GroupHeader(stringResource(R.string.sources_your_stations), overGroup = true)
                    GroupItem(GroupPlace.of(0, stations.size + 1)) {
                        ListRow(
                            headline = stringResource(R.string.menu_add_station),
                            leading = { TonalIcon(R.drawable.ic_add) },
                            onClick = menu.addStation,
                            onClickLabel = stringResource(R.string.settings_open),
                        )
                    }
                }
            }
            itemsIndexed(stations, key = { _, station -> station.id }) { index, station ->
                GroupItem(GroupPlace.of(index + 1, stations.size + 1)) {
                    OwnStationRow(
                        station,
                        onEdit = { navigator.navigate(Destination.StationForm(station.id)) },
                        onAddToRadioBrowser = { openWebPage(RADIO_BROWSER_ADD_ADDRESS) },
                        onDelete = { deleting = station.id },
                    )
                }
            }
            if (state.stations == ListState.Error) {
                item(key = ERROR_KEY) {
                    ErrorState(stringResource(R.string.sources_error), model::retry)
                }
            }
        }
    }

    val icecast = state.icecast
    if (choosingUpdate && icecast?.on == true) {
        ChoiceDialog(
            title = stringResource(R.string.sources_icecast_update),
            choices = IcecastUpdate.entries.map { stringResource(it.label) },
            selected = icecast.update.ordinal,
            onSelect = {
                choosingUpdate = false
                model.setIcecastUpdate(IcecastUpdate.entries[it])
            },
            onDismiss = { choosingUpdate = false },
        )
    }

    val asked = (state.stations as? ListState.Showing)?.items?.firstOrNull { it.id == deleting }
    if (asked != null) {
        ConfirmDialog(
            title = stringResource(R.string.sources_delete_title),
            text =
                listOfNotNull(
                        stringResource(R.string.sources_delete_text, isolated(asked.name)),
                        alarmsDeletedToo(state.alarms[asked.id].orEmpty()),
                    )
                    .joinToString("\n\n"),
            confirmLabel = stringResource(R.string.sources_delete),
            onConfirm = {
                deleting = null
                model.delete(asked)
            },
            onDismiss = { deleting = null },
        )
    }
}

/**
 * One of the user's stations: its logo, its name and its stream address. A tap edits it; its menu
 * adds it to radio-browser, in the browser, or deletes it.
 */
@Composable
private fun OwnStationRow(
    station: Station,
    onEdit: () -> Unit,
    onAddToRadioBrowser: () -> Unit,
    onDelete: () -> Unit,
) {
    ListRow(
        headline = station.name,
        supporting = station.url,
        summary = true,
        leading = { StationLogo(station, Modifier.size(Dimens.listRowLogo)) },
        trailing = {
            MoreOptionsButton(
                contentDescription =
                    stringResource(R.string.sources_more_options, isolated(station.name)),
            ) { close ->
                listOf(
                    listOf(
                        MenuEntry(
                            stringResource(R.string.sources_add_to_radio_browser),
                            R.drawable.ic_public,
                        ) {
                            close()
                            onAddToRadioBrowser()
                        },
                    ),
                    listOf(
                        MenuEntry(
                            stringResource(R.string.sources_delete),
                            R.drawable.ic_delete,
                            destructive = true,
                        ) {
                            close()
                            onDelete()
                        },
                    ),
                )
            }
        },
        onClick = onEdit,
        onClickLabel = stringResource(R.string.sources_edit_action),
    )
}

/**
 * The Icecast directory's group: its switch, with what it does; while it is on, Update the list,
 * showing the interval chosen and opening the choice ([onChooseUpdate]), Only on Wi-Fi, and Last
 * updated, with when the list was last updated and the [UpdateButton]; while an update runs,
 * whichever started it, the row says so, and screen readers hear it once, as it starts. Once a list
 * is stored while the page is open ([updated]), the button fades out in its place, its room kept,
 * so that nothing moves. They open their room under the switch as it goes on, and close it as it
 * goes off.
 */
@Composable
private fun IcecastGroup(
    icecast: IcecastChoice,
    status: IcecastStatus,
    updated: Boolean,
    model: SourcesViewModel,
    onChooseUpdate: () -> Unit,
) {
    val times = rememberTimeFormats()
    Group {
        item {
            SwitchRow(
                label = stringResource(R.string.sources_icecast),
                description = stringResource(R.string.sources_icecast_detail),
                checked = icecast.on,
                onCheckedChange = model::setIcecast,
                icon = R.drawable.ic_radio,
            )
        }
        item(visible = icecast.on) {
            ListRow(
                headline = stringResource(R.string.sources_icecast_update),
                supporting = stringResource(icecast.update.label),
                leading = { TonalIcon(R.drawable.ic_event_repeat) },
                onClick = onChooseUpdate,
                onClickLabel = stringResource(R.string.sources_icecast_change_action),
                supportingChanges = true,
            )
        }
        item(visible = icecast.on) {
            SwitchRow(
                label = stringResource(R.string.sources_icecast_wifi_only),
                checked = icecast.wifiOnly,
                onCheckedChange = model::setIcecastWifiOnly,
                icon = R.drawable.ic_wifi,
            )
        }
        item(visible = icecast.on) {
            Box {
                ListRow(
                    headline = stringResource(R.string.sources_icecast_last_updated),
                    supporting =
                        if (status.updating) stringResource(R.string.sources_icecast_updating)
                        else
                            status.updatedAt?.let(times::dayAndTime)
                                ?: stringResource(R.string.sources_icecast_not_yet),
                    leading = { TonalIcon(R.drawable.ic_update) },
                    trailing = {
                        // The button as it goes keeps what it showed: the progress indicator.
                        CrossfadeContent(
                            target = status.updating.takeUnless { updated },
                            contentKey = { it != null },
                            room = { UpdateButton(updating = false, onClick = {}) },
                        ) { updating ->
                            if (updating != null) UpdateButton(updating, model::updateIcecast)
                        }
                    },
                    supportingChanges = true,
                )
                // Beside the row, not in it: the row's words change again as the update ends.
                Announcement(
                    if (status.updating) stringResource(R.string.sources_icecast_updating_announced)
                    else null,
                    Modifier.testTag(ICECAST_ANNOUNCEMENT_TAG),
                )
            }
        }
    }
}

/** The keys of the list's items other than the user's stations, which no station ID can be. */
private const val RADIO_BROWSER_KEY = "radio_browser"
private const val ICECAST_KEY = "icecast"
private const val YOUR_STATIONS_KEY = "your_stations"
private const val ERROR_KEY = "error"

/** The test tag of the node that announces an update of the Icecast directory's list. */
internal const val ICECAST_ANNOUNCEMENT_TAG = "icecast_announcement"

/** The test tag of the progress indicator in the Update button. */
internal const val ICECAST_SPINNER_TAG = "icecast_spinner"

/**
 * Update: Material's tonal button, a clear action of its own at the end of a row a tap does not act
 * on, which downloads the Icecast directory's list now. While an update runs ([updating]),
 * Material's circular progress indicator takes the place of its word, in the word's room, so the
 * button keeps its size, and it cannot be pressed, when screen readers read it as unavailable. It
 * is unavailable only while it works, so it keeps its colours, showing work under way rather than a
 * button out of use. It is called "Update" throughout.
 */
@Composable
private fun UpdateButton(updating: Boolean, onClick: () -> Unit) {
    val label = stringResource(R.string.sources_icecast_update_action)
    val colours = ButtonDefaults.filledTonalButtonColors()
    FilledTonalButton(
        onClick = onClick,
        shapes = ButtonDefaults.shapes(),
        contentPadding = ButtonDefaults.ContentPadding,
        enabled = !updating,
        colors =
            colours.copy(
                disabledContainerColor = colours.containerColor,
                disabledContentColor = colours.contentColor,
            ),
        modifier =
            Modifier.padding(start = Dimens.rowGap, end = Dimens.pageMargin - Dimens.iconButtonEnd)
                .semantics { contentDescription = label },
    ) {
        CrossfadeContent(updating, room = { Text(label) }) { running ->
            if (running) {
                CircularProgressIndicator(
                    // Not read: the row's line says the update is under way.
                    Modifier.size(ButtonDefaults.IconSize).clearAndSetSemantics {
                        testTag = ICECAST_SPINNER_TAG
                    },
                    color = LocalContentColor.current,
                    strokeWidth = 2.dp,
                )
            } else {
                Text(label)
            }
        }
    }
}

/** The name of each choice of how often the Icecast directory's list is downloaded. */
private val IcecastUpdate.label: Int
    get() =
        when (this) {
            IcecastUpdate.EveryWeek -> R.string.sources_icecast_every_week
            IcecastUpdate.EveryTwoWeeks -> R.string.sources_icecast_every_2_weeks
            IcecastUpdate.EveryMonth -> R.string.sources_icecast_every_month
        }

/**
 * Which [alarms] go with their station: "Its alarm at 07:00 will be deleted too."; null if none.
 */
@Composable
private fun alarmsDeletedToo(alarms: List<Alarm>): String? {
    if (alarms.isEmpty()) return null
    val formats = rememberTimeFormats()
    val times = alarms.map { formats.time(it.time) }
    val locale = LocalConfiguration.current.locales[0]
    return pluralStringResource(
        R.plurals.alarms_deleted_with_station,
        alarms.size,
        ListFormatter.getInstance(locale).format(times),
    )
}

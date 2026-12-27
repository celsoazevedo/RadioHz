package com.celsoazevedo.radiohz.ui.settings

import android.content.ActivityNotFoundException
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.Transfer
import com.celsoazevedo.radiohz.data.appVersionName
import com.celsoazevedo.radiohz.data.model.CountryChoice
import com.celsoazevedo.radiohz.data.model.KeepFor
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.StartPage
import com.celsoazevedo.radiohz.playback.cast.castSoundOf
import com.celsoazevedo.radiohz.ui.appLanguageName
import com.celsoazevedo.radiohz.ui.components.CastThroughPhoneMessage
import com.celsoazevedo.radiohz.ui.components.ChoiceDialog
import com.celsoazevedo.radiohz.ui.components.ConfirmDialog
import com.celsoazevedo.radiohz.ui.components.DeleteHistoryDialogs
import com.celsoazevedo.radiohz.ui.components.DeleteHistoryViewModel
import com.celsoazevedo.radiohz.ui.components.Group
import com.celsoazevedo.radiohz.ui.components.ListRow
import com.celsoazevedo.radiohz.ui.components.OptionRow
import com.celsoazevedo.radiohz.ui.components.SnackbarMessage
import com.celsoazevedo.radiohz.ui.components.SubPage
import com.celsoazevedo.radiohz.ui.components.SwitchRow
import com.celsoazevedo.radiohz.ui.components.TonalIcon
import com.celsoazevedo.radiohz.ui.components.TransferLine
import com.celsoazevedo.radiohz.ui.components.TransferProgress
import com.celsoazevedo.radiohz.ui.components.castThroughPhone
import com.celsoazevedo.radiohz.ui.format.countryName
import com.celsoazevedo.radiohz.ui.format.formatCount
import com.celsoazevedo.radiohz.ui.format.formatSize
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.navigation.Tab
import com.celsoazevedo.radiohz.ui.navigation.features
import com.celsoazevedo.radiohz.ui.offersLanguages
import com.celsoazevedo.radiohz.ui.theme.Dimens

/**
 * Settings (docs/features/settings-and-menu.md, settings): Appearance, Language while the app has
 * more than one, Country, Start page, Sources and Playback; History, with its switch, Keep history
 * while it is on, and Delete history, which opens the window [deleteHistory] shows, as History's
 * title bar does; Recording, with its switch, Recording options while it is on, which opens its
 * page, and Delete recordings, asked first; Alarms, with its switch, and the Alarms tab switch and
 * Alarm defaults while it is on; Cast, with Play through this device, and the audio format and
 * bitrate it sends while it is on; App data, with Clear cache, which does not ask, and Export
 * backup and Import backup, which open their pages and show a backup transfer running; and About,
 * under them all, with the app's version, which opens its page. Language opens its page; Start page
 * and Keep history each open a window of their choices.
 */
@Composable
fun SettingsScreen(
    model: SettingsViewModel,
    deleteHistory: DeleteHistoryViewModel,
    navigator: Navigator,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    val locale = LocalConfiguration.current.locales[0]
    val context = LocalContext.current
    // The app's languages, and the one chosen, which a new choice applies by creating the activity
    // again, so they are read once.
    val languages = remember(context) { Languages(context, locale) }
    val version = remember(context) { appVersionName(context) }
    // The window of choices open, and Delete recordings' question, kept through a rotation.
    var choosing by rememberSaveable { mutableStateOf<SettingsChoice?>(null) }
    var deletingRecordings by rememberSaveable { mutableStateOf(false) }

    CastThroughPhoneMessage(model.throughPhone)
    SnackbarMessage(
        when (val message = state.message) {
            null -> null
            is SettingsMessage.Text -> stringResource(message.text)
            is SettingsMessage.CacheCleared ->
                stringResource(
                    if (message.icecast) R.string.settings_cache_cleared_icecast
                    else R.string.settings_cache_cleared,
                    formatSize(resources, message.before),
                    formatSize(resources, message.after),
                )
            is SettingsMessage.RecordingsDeleted ->
                formatCount(
                    resources,
                    R.plurals.recordings_delete_selected_message,
                    message.count,
                )
        },
        model::messageShown,
    )

    SubPage(Destination.Settings, stringResource(R.string.menu_settings), navigator::back) { padding
        ->
        // Nothing shows before the settings and what the player offers for recordings are read,
        // so that no row moves as they arrive.
        val settings = state.settings ?: return@SubPage
        val recordingOffers = state.recordingOffers ?: return@SubPage
        val open = stringResource(R.string.settings_open)
        val clear = stringResource(R.string.settings_clear_action)
        val features = settings.features
        val appearance =
            stringResource(
                R.string.settings_appearance_summary,
                stringResource(
                    if (settings.wallpaperColours) R.string.appearance_wallpaper_colours
                    else settings.theme.label,
                ),
                stringResource(settings.mode.label),
            )
        val country =
            when (val choice = settings.country) {
                is CountryChoice.Chosen -> countryName(choice.country, locale)
                CountryChoice.Automatic ->
                    state.stationsCountry?.let {
                        stringResource(R.string.settings_country_automatic, countryName(it, locale))
                    } ?: stringResource(R.string.country_automatic)
            }
        val language =
            languages.chosen?.let { appLanguageName(it, languages.translations) }
                ?: stringResource(
                    R.string.settings_language_automatic,
                    appLanguageName(languages.shown, languages.translations),
                )
        val startTab =
            stringResource(
                features.label(features.startTab(settings.startPage, state.anyFavourite)),
            )
        val startPage =
            if (settings.startPage == StartPage.Automatic) {
                stringResource(R.string.settings_start_page_automatic, startTab)
            } else {
                startTab
            }
        Column(
            Modifier.fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = Dimens.groupsEnd),
        ) {
            Group(heading = stringResource(R.string.settings_general)) {
                item {
                    OptionRow(R.string.settings_appearance, appearance, R.drawable.ic_palette) {
                        navigator.navigate(Destination.Appearance)
                    }
                }
                item(visible = offersLanguages(languages.translations)) {
                    OptionRow(
                        R.string.settings_language,
                        language,
                        R.drawable.ic_language,
                        changes = false,
                    ) {
                        navigator.navigate(Destination.Language)
                    }
                }
                item {
                    OptionRow(R.string.settings_country, country, R.drawable.ic_flag) {
                        navigator.navigate(Destination.Country)
                    }
                }
                item {
                    OptionRow(R.string.settings_start_page, startPage, R.drawable.ic_home) {
                        choosing = SettingsChoice.StartPage
                    }
                }
                item {
                    OptionRow(
                        R.string.settings_sources,
                        stringResource(R.string.settings_sources_summary),
                        R.drawable.ic_radio,
                        changes = false,
                    ) {
                        navigator.navigate(Destination.Sources)
                    }
                }
                item {
                    OptionRow(
                        R.string.settings_playback,
                        stringResource(R.string.settings_playback_summary),
                        R.drawable.ic_network_check,
                        changes = false,
                    ) {
                        navigator.navigate(Destination.Playback)
                    }
                }
            }

            Group(heading = stringResource(R.string.settings_history)) {
                item {
                    SwitchRow(
                        label = stringResource(R.string.settings_history),
                        checked = settings.history,
                        onCheckedChange = model::setHistory,
                        description = stringResource(R.string.settings_history_note),
                        icon = R.drawable.ic_history,
                    )
                }
                // Shown whatever the switch, since Keep history applies while History is off too.
                item {
                    OptionRow(
                        R.string.settings_keep_history,
                        stringResource(settings.keepHistory.label),
                        R.drawable.ic_auto_delete,
                    ) {
                        choosing = SettingsChoice.KeepHistory
                    }
                }
                item {
                    OptionRow(
                        R.string.delete_history,
                        null,
                        R.drawable.ic_delete,
                        changes = false,
                        onClick = deleteHistory::open,
                    )
                }
            }

            Group(heading = stringResource(R.string.settings_recording)) {
                item {
                    SwitchRow(
                        label = stringResource(R.string.settings_recording),
                        checked = settings.recording,
                        onCheckedChange = model::setRecording,
                        description = stringResource(R.string.settings_recording_note),
                        icon = R.drawable.ic_fiber_manual_record_filled,
                    )
                }
                // Shown whatever the switch, since Keep recordings applies while Recording is off
                // too.
                item {
                    OptionRow(
                        R.string.settings_recording_options,
                        recordingOptionsSummary(settings, recordingOffers),
                        R.drawable.ic_instant_mix,
                    ) {
                        navigator.navigate(Destination.RecordingOptions)
                    }
                }
                item {
                    val any = state.anySavedRecording
                    ListRow(
                        headline = stringResource(R.string.settings_delete_recordings),
                        supporting =
                            if (any) null
                            else stringResource(R.string.settings_no_saved_recordings),
                        leading = { TonalIcon(R.drawable.ic_delete) },
                        onClick = if (any) ({ deletingRecordings = true }) else null,
                        onClickLabel = open,
                        supportingChanges = true,
                        modifier = Modifier.semantics { if (!any) disabled() },
                    )
                }
            }

            Group(heading = stringResource(R.string.alarms_title)) {
                item {
                    SwitchRow(
                        label = stringResource(R.string.alarms_title),
                        checked = settings.alarms,
                        onCheckedChange = model::setAlarms,
                        description = stringResource(R.string.settings_alarms_note),
                        icon = R.drawable.ic_alarm,
                    )
                }
                // Neither means anything while there are no alarms.
                item(visible = settings.alarms) {
                    SwitchRow(
                        label = stringResource(R.string.settings_alarms_tab),
                        checked = features.alarmsTab,
                        onCheckedChange = model::setAlarmsTab,
                        description = stringResource(R.string.settings_alarms_tab_note),
                        icon = R.drawable.ic_bottom_navigation,
                    )
                }
                item(visible = settings.alarms) {
                    OptionRow(
                        R.string.settings_alarm_defaults,
                        stringResource(R.string.settings_alarm_defaults_summary),
                        R.drawable.ic_instant_mix,
                        changes = false,
                    ) {
                        navigator.navigate(Destination.AlarmDefaults)
                    }
                }
            }

            Group(heading = stringResource(R.string.cast_title)) {
                castThroughPhone(
                    model.throughPhone,
                    settings.castThroughPhone,
                    castSoundOf(settings),
                    icons = true,
                )
            }

            Group(heading = stringResource(R.string.settings_app_data)) {
                item {
                    ListRow(
                        headline = stringResource(R.string.settings_clear_cache),
                        supporting =
                            state.cacheBytes?.let {
                                stringResource(
                                    R.string.settings_cache_used,
                                    formatSize(resources, it),
                                )
                            },
                        leading = { TonalIcon(R.drawable.ic_delete_sweep) },
                        onClick = model::clearCache,
                        onClickLabel = clear,
                        supportingChanges = true,
                    )
                }
                item {
                    TransferRow(
                        text = stringResource(R.string.settings_export),
                        icon = R.drawable.ic_upload,
                        running = state.transfer?.takeIf { it.kind == Transfer.Kind.Export },
                        onClick = { navigator.navigate(Destination.ExportBackup) },
                    )
                }
                item {
                    TransferRow(
                        text = stringResource(R.string.settings_import),
                        icon = R.drawable.ic_download,
                        running = state.transfer?.takeIf { it.kind != Transfer.Kind.Export },
                        onClick = { navigator.navigate(Destination.ImportBackup) },
                    )
                }
            }

            Group {
                item {
                    OptionRow(
                        R.string.menu_about,
                        stringResource(R.string.about_version, version),
                        R.drawable.ic_info_i,
                        changes = false,
                    ) {
                        navigator.navigate(Destination.About)
                    }
                }
            }
        }
    }

    DeleteHistoryDialogs(deleteHistory)
    state.settings?.let { settings ->
        Choices(
            choosing,
            settings,
            state.anyFavourite,
            model,
            onDone = { choosing = null },
        )
    }
    if (deletingRecordings) {
        ConfirmDialog(
            title = stringResource(R.string.settings_delete_recordings_title),
            text = stringResource(R.string.settings_delete_recordings_text),
            confirmLabel = stringResource(R.string.delete),
            onConfirm = {
                deletingRecordings = false
                model.deleteRecordings()
            },
            onDismiss = { deletingRecordings = false },
        )
    }
}

/** The settings Settings chooses in a window of their own. */
private enum class SettingsChoice {
    StartPage,
    KeepHistory,
}

/**
 * The window of [choosing]'s choices, if one is open: Start page's Automatic, then its tabs, as the
 * bar shows them, the page in use chosen by what it gives with [anyFavourite]; or the periods of
 * Keep history. A choice is written at once and closes it with [onDone].
 */
@Composable
private fun Choices(
    choosing: SettingsChoice?,
    settings: Settings,
    anyFavourite: Boolean,
    model: SettingsViewModel,
    onDone: () -> Unit,
) {
    when (choosing) {
        null -> Unit
        SettingsChoice.StartPage -> {
            val features = settings.features
            val tabs = features.tabs
            val pages = listOf(StartPage.Automatic) + tabs.map { it.startPage }
            val inUse =
                if (settings.startPage == StartPage.Automatic) StartPage.Automatic
                else features.startTab(settings.startPage, anyFavourite).startPage
            ChoiceDialog(
                title = stringResource(R.string.settings_start_page),
                choices =
                    listOf(stringResource(R.string.start_page_automatic)) +
                        tabs.map { stringResource(features.label(it)) },
                details = listOf(stringResource(R.string.start_page_automatic_detail)),
                selected = pages.indexOf(inUse),
                onSelect = {
                    onDone()
                    model.setStartPage(pages[it])
                },
                onDismiss = onDone,
            )
        }
        SettingsChoice.KeepHistory ->
            ChoiceDialog(
                title = stringResource(R.string.settings_keep_history),
                choices = KeepFor.entries.map { stringResource(it.label) },
                selected = settings.keepHistory.ordinal,
                onSelect = {
                    onDone()
                    val keep = KeepFor.entries[it]
                    if (keep != settings.keepHistory) model.setKeepHistory(keep)
                },
                onDismiss = onDone,
            )
    }
}

/** The start page that opens on [Tab]. */
private val Tab.startPage: StartPage
    get() =
        when (this) {
            Tab.Stations -> StartPage.Stations
            Tab.Favourites -> StartPage.Favourites
            Tab.History -> StartPage.History
            Tab.Alarms -> StartPage.Alarms
        }

/** Each period's name. */
@get:StringRes
internal val KeepFor.label: Int
    get() =
        when (this) {
            KeepFor.Forever -> R.string.keep_forever
            KeepFor.OneYear -> R.string.keep_one_year
            KeepFor.SixMonths -> R.string.keep_six_months
            KeepFor.ThreeMonths -> R.string.keep_three_months
            KeepFor.OneMonth -> R.string.keep_one_month
        }

/**
 * Export backup or Import backup, which [onClick] opens: [text]; while a transfer of its page runs,
 * [running], what it does and how far it has gone ([transferText]) over a linear progress indicator
 * showing the same. The share done goes up in place. The frame announces the transfer as it starts
 * ([TransferLine]), so the row is not a live region, which would read each new share.
 */
@Composable
private fun TransferRow(
    text: String,
    @DrawableRes icon: Int,
    running: Transfer?,
    onClick: () -> Unit,
) {
    ListRow(
        headline = text,
        supporting = running?.let { transferText(it) },
        leading = { TonalIcon(icon) },
        onClick = onClick,
        onClickLabel = stringResource(R.string.settings_open),
        supportingChanges = true,
        supportingKey = running?.kind,
        // Close under the text, so that the row keeps its least height at the standard text size
        // and the rows below stay still as the line comes and goes, as they did without it.
        below = running?.let { { TransferProgress(it.percent) } },
    )
}

/** Opens a file, folder or image picker with [launch]; a phone with none says so with [onNone]. */
internal fun openPicker(onNone: () -> Unit, launch: () -> Unit) {
    try {
        launch()
    } catch (_: ActivityNotFoundException) {
        onNone()
    }
}

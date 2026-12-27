package com.celsoazevedo.radiohz.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.ConvertedFormat
import com.celsoazevedo.radiohz.data.model.KeepFor
import com.celsoazevedo.radiohz.data.model.RecordingConversion
import com.celsoazevedo.radiohz.data.model.RecordingLimit
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.playback.RecordingStorage
import com.celsoazevedo.radiohz.playback.recording.RECORDINGS_FOLDER
import com.celsoazevedo.radiohz.ui.components.ChoiceDialog
import com.celsoazevedo.radiohz.ui.components.ConfirmDialog
import com.celsoazevedo.radiohz.ui.components.Group
import com.celsoazevedo.radiohz.ui.components.OptionRow
import com.celsoazevedo.radiohz.ui.components.SnackbarMessage
import com.celsoazevedo.radiohz.ui.components.SubPage
import com.celsoazevedo.radiohz.ui.components.SwitchRow
import com.celsoazevedo.radiohz.ui.format.bitrateLabel
import com.celsoazevedo.radiohz.ui.format.label
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.rememberLastNonNull

/**
 * Settings › Recording options (docs/features/settings-and-menu.md, recording options): Keep
 * recordings and Save recordings to; then Recording limit and the Continue after a pause switch,
 * which decide when a recording ends; then, when the phone can convert, a note on what converting
 * is, and the recording format, the converted format and its bitrate, none for FLAC. Each but the
 * switch is a row with its value under its name, which opens a window of its choices; a choice
 * applies at once and closes it. A period of Keep recordings other than Forever is asked first, and
 * Choose a folder… opens the system's folder picker.
 */
@Composable
fun RecordingOptionsScreen(model: RecordingOptionsViewModel, navigator: Navigator) {
    val state by model.state.collectAsStateWithLifecycle()
    // The window of choices open, and the period Keep recordings asks about, kept through a
    // rotation.
    var choosing by rememberSaveable { mutableStateOf<RecordingChoice?>(null) }
    var keepRecordingsAsked by rememberSaveable { mutableStateOf<KeepFor?>(null) }
    val folderPicker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
            model.chooseFolder(it?.toString())
        }

    SnackbarMessage(state.message?.let { stringResource(it) }, model::messageShown)

    SubPage(
        Destination.RecordingOptions,
        stringResource(R.string.settings_recording_options),
        navigator::back,
    ) { padding ->
        // Nothing shows before the settings and what the player offers are read, so that no row
        // moves as they arrive.
        val settings = state.settings ?: return@SubPage
        val offers = state.offers ?: return@SubPage
        val resources = LocalResources.current
        val formats = offers.convertedFormats
        val converted = settings.convertedFormat.orFallback(formats)
        // The bitrate's last value, which it shows as it goes when FLAC is chosen.
        val bitrate =
            rememberLastNonNull(
                converted
                    ?.takeIf { it.bitrates.isNotEmpty() }
                    ?.let { bitrateLabel(resources, settings.bitrateOf(it)) },
            )
        Column(
            Modifier.fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = Dimens.groupsEnd),
        ) {
            Group {
                item {
                    OptionRow(
                        R.string.settings_keep_recordings,
                        stringResource(settings.keepRecordings.label),
                        R.drawable.ic_auto_delete,
                    ) {
                        choosing = RecordingChoice.KeepRecordings
                    }
                }
                item {
                    OptionRow(
                        R.string.settings_recording_place,
                        placeValue(settings.recordingPlace, offers.storage),
                        R.drawable.ic_folder,
                    ) {
                        choosing = RecordingChoice.Place
                    }
                }
            }
            Group {
                item {
                    OptionRow(
                        R.string.settings_recording_limit,
                        stringResource(settings.recordingLimit.label),
                        R.drawable.ic_timer,
                    ) {
                        choosing = RecordingChoice.Limit
                    }
                }
                item {
                    SwitchRow(
                        label = stringResource(R.string.settings_continue_after_pause),
                        checked = settings.continueAfterPause,
                        onCheckedChange = model::setContinueAfterPause,
                        description = stringResource(R.string.settings_continue_after_pause_note),
                        icon = R.drawable.ic_resume,
                    )
                }
            }
            if (converted != null) {
                GroupNote(
                    AnnotatedString(stringResource(R.string.settings_recording_formats_explained)),
                )
                Group {
                    item {
                        OptionRow(
                            R.string.settings_recording_format,
                            stringResource(settings.recordingConversion.label),
                            R.drawable.ic_sync_alt,
                        ) {
                            choosing = RecordingChoice.Conversion
                        }
                    }
                    item {
                        OptionRow(
                            R.string.settings_converted_format,
                            stringResource(converted.label),
                            R.drawable.ic_audio_file,
                        ) {
                            choosing = RecordingChoice.ConvertedFormat
                        }
                    }
                    item(visible = converted.bitrates.isNotEmpty()) {
                        OptionRow(R.string.settings_bitrate, bitrate, R.drawable.ic_speed) {
                            choosing = RecordingChoice.Bitrate
                        }
                    }
                }
            }
        }
    }

    val settings = state.settings
    val offers = state.offers
    if (settings != null && offers != null) {
        Choices(
            choosing,
            settings,
            offers,
            model,
            onAsk = { keepRecordingsAsked = it },
            onChooseFolder = {
                openPicker(model::noFolderPicker) {
                    folderPicker.launch(settings.recordingFolder?.toUri())
                }
            },
            onDone = { choosing = null },
        )
    }
    keepRecordingsAsked?.let { keep ->
        ConfirmDialog(
            title = stringResource(R.string.settings_keep_recordings_title),
            text = stringResource(keep.question),
            confirmLabel = stringResource(R.string.delete),
            onConfirm = {
                keepRecordingsAsked = null
                model.setKeepRecordings(keep)
            },
            onDismiss = { keepRecordingsAsked = null },
        )
    }
}

/** The choices Recording options makes in a window of their own. */
private enum class RecordingChoice {
    KeepRecordings,
    Place,
    Limit,
    Conversion,
    ConvertedFormat,
    Bitrate,
}

/**
 * The window of [choosing]'s choices, if one is open, each written at once and closing it with
 * [onDone]: the periods of Keep recordings, a period other than Forever, which deletes, handed to
 * [onAsk] for the question first; the places, Choose a folder… opening the system's folder picker
 * with [onChooseFolder]; the lengths Recording limit allows; the recording formats, each with its
 * line under it; the converted formats among those the phone can convert to, with the note about
 * converting over them and each one's line under it; or the converted format's bitrates.
 */
@Composable
private fun Choices(
    choosing: RecordingChoice?,
    settings: Settings,
    offers: RecordingOffers,
    model: RecordingOptionsViewModel,
    onAsk: (KeepFor) -> Unit,
    onChooseFolder: () -> Unit,
    onDone: () -> Unit,
) {
    val resources = LocalResources.current
    val formats = offers.convertedFormats
    val converted = settings.convertedFormat.orFallback(formats)
    when (choosing) {
        null -> Unit
        RecordingChoice.KeepRecordings -> {
            val kept = settings.keepRecordings
            ChoiceDialog(
                title = stringResource(R.string.settings_keep_recordings),
                choices = KeepFor.entries.map { stringResource(it.label) },
                selected = kept.ordinal,
                onSelect = {
                    onDone()
                    val keep = KeepFor.entries[it]
                    when {
                        keep == kept -> Unit
                        keep == KeepFor.Forever -> model.setKeepRecordings(keep)
                        else -> onAsk(keep)
                    }
                },
                onDismiss = onDone,
            )
        }
        RecordingChoice.Place -> {
            val chosen = settings.recordingPlace
            val storage = offers.storage
            val offered = offeredPlaces(chosen, storage)
            ChoiceDialog(
                title = stringResource(R.string.settings_recording_place),
                choices = offered.map { stringResource(it.label) },
                details =
                    offered.map { place ->
                        when {
                            place == chosen && storage.missing(chosen) ->
                                stringResource(R.string.storage_not_available)
                            place != RecordingPlace.Folder -> RECORDINGS_FOLDER
                            place == chosen -> storage.folderName
                            else -> null
                        }
                    },
                selected = offered.indexOf(chosen),
                onSelect = {
                    onDone()
                    val place = offered[it]
                    if (place == RecordingPlace.Folder) onChooseFolder()
                    else model.setRecordingPlace(place)
                },
                onDismiss = onDone,
            )
        }
        RecordingChoice.Limit ->
            ChoiceDialog(
                title = stringResource(R.string.settings_recording_limit),
                choices = RecordingLimit.entries.map { stringResource(it.label) },
                selected = settings.recordingLimit.ordinal,
                onSelect = {
                    onDone()
                    model.setRecordingLimit(RecordingLimit.entries[it])
                },
                onDismiss = onDone,
            )
        RecordingChoice.Conversion ->
            ChoiceDialog(
                title = stringResource(R.string.settings_recording_format),
                choices = RecordingConversion.entries.map { stringResource(it.label) },
                details = RecordingConversion.entries.map { stringResource(it.note) },
                selected = settings.recordingConversion.ordinal,
                onSelect = {
                    onDone()
                    model.setRecordingConversion(RecordingConversion.entries[it])
                },
                onDismiss = onDone,
            )
        RecordingChoice.ConvertedFormat ->
            ChoiceDialog(
                title = stringResource(R.string.settings_converted_format),
                note = stringResource(R.string.settings_converting_note),
                choices = formats.map { stringResource(it.label) },
                details = formats.map { stringResource(it.note) },
                selected = formats.indexOf(converted),
                onSelect = {
                    onDone()
                    model.setConvertedFormat(formats[it])
                },
                onDismiss = onDone,
            )
        RecordingChoice.Bitrate -> {
            // None for FLAC, whose row has gone: a window left open as it went closes.
            if (converted == null || converted.bitrates.isEmpty()) return
            ChoiceDialog(
                title = stringResource(R.string.settings_bitrate),
                choices = converted.bitrates.map { bitrateLabel(resources, it).orEmpty() },
                selected = converted.bitrates.indexOf(settings.bitrateOf(converted)),
                onSelect = {
                    onDone()
                    model.setBitrate(converted, converted.bitrates[it])
                },
                onDismiss = onDone,
            )
        }
    }
}

/**
 * The places offered to save recordings to: the phone and a folder always, an SD card and a USB
 * drive while [storage] has one, or while [chosen].
 */
private fun offeredPlaces(chosen: RecordingPlace, storage: RecordingStorage): List<RecordingPlace> =
    RecordingPlace.entries.filter {
        when (it) {
            RecordingPlace.Phone,
            RecordingPlace.Folder -> true
            RecordingPlace.SdCard -> it == chosen || storage.sdCard
            RecordingPlace.UsbDrive -> it == chosen || storage.usbDrive
        }
    }

/**
 * Whether [chosen], the place chosen, is not there now, as an SD card taken out or a folder
 * deleted.
 */
private fun RecordingStorage.missing(chosen: RecordingPlace): Boolean =
    place == chosen && !available

/**
 * Save recordings to's value: the place and its folder, "On this device · Music/RadioHz", "SD card
 * · Music/RadioHz", or the chosen folder's name; "Not available" while the place is not there.
 */
@Composable
private fun placeValue(chosen: RecordingPlace, storage: RecordingStorage): String? =
    when {
        storage.missing(chosen) -> stringResource(R.string.storage_not_available)
        chosen == RecordingPlace.Folder -> storage.folderName
        else ->
            stringResource(
                R.string.recordings_place_folder,
                stringResource(chosen.label),
                RECORDINGS_FOLDER,
            )
    }

/**
 * Settings' Recording options item's line: how long recordings are kept, where they are saved and,
 * when the phone can convert, the recording format, as "Forever · On this device · Automatic". The
 * place is named alone, or by the chosen folder's name, or says which is not there.
 */
@Composable
internal fun recordingOptionsSummary(settings: Settings, offers: RecordingOffers): String {
    val keep = stringResource(settings.keepRecordings.label)
    val storage = offers.storage
    val chosen = settings.recordingPlace
    val notThere =
        when (chosen) {
            RecordingPlace.SdCard -> R.string.recordings_sd_card_not_available
            RecordingPlace.UsbDrive -> R.string.recordings_usb_drive_not_available
            RecordingPlace.Phone,
            RecordingPlace.Folder -> R.string.recordings_storage_not_available
        }
    val place =
        when {
            storage.missing(chosen) -> stringResource(notThere)
            chosen == RecordingPlace.Folder -> storage.folderName ?: stringResource(notThere)
            else -> stringResource(chosen.label)
        }
    return if (offers.convertedFormats.isEmpty()) {
        stringResource(R.string.settings_recording_options_summary_no_format, keep, place)
    } else {
        stringResource(
            R.string.settings_recording_options_summary,
            keep,
            place,
            stringResource(settings.recordingConversion.label),
        )
    }
}

/** The question before Keep recordings is set to this period, which it names; never Forever. */
@get:StringRes
private val KeepFor.question: Int
    get() =
        when (this) {
            KeepFor.OneYear -> R.string.settings_keep_recordings_one_year
            KeepFor.SixMonths -> R.string.settings_keep_recordings_six_months
            KeepFor.ThreeMonths -> R.string.settings_keep_recordings_three_months
            KeepFor.OneMonth,
            KeepFor.Forever -> R.string.settings_keep_recordings_one_month
        }

/** Each place's name, as Save recordings to offers it. */
@get:StringRes
private val RecordingPlace.label: Int
    get() =
        when (this) {
            RecordingPlace.Phone -> R.string.recording_place_phone
            RecordingPlace.SdCard -> R.string.recording_place_sd_card
            RecordingPlace.UsbDrive -> R.string.recording_place_usb_drive
            RecordingPlace.Folder -> R.string.recording_place_folder
        }

@get:StringRes
private val RecordingConversion.label: Int
    get() =
        when (this) {
            RecordingConversion.Automatic -> R.string.settings_recording_automatic
            RecordingConversion.AlwaysConvert -> R.string.settings_recording_always_convert
        }

/** What each recording format does, under its name in the window of the recording formats. */
@get:StringRes
private val RecordingConversion.note: Int
    get() =
        when (this) {
            RecordingConversion.Automatic -> R.string.settings_recording_automatic_note
            RecordingConversion.AlwaysConvert -> R.string.settings_recording_always_convert_note
        }

@get:StringRes
private val ConvertedFormat.label: Int
    get() =
        when (this) {
            ConvertedFormat.Opus -> R.string.format_opus
            ConvertedFormat.Aac -> R.string.format_aac
            ConvertedFormat.Flac -> R.string.format_flac
        }

/** What each converted format is for, under its name in the window of the converted formats. */
@get:StringRes
private val ConvertedFormat.note: Int
    get() =
        when (this) {
            ConvertedFormat.Opus -> R.string.settings_opus_note
            ConvertedFormat.Aac -> R.string.settings_aac_note
            ConvertedFormat.Flac -> R.string.settings_flac_note
        }

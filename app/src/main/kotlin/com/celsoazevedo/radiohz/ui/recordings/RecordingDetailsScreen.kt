package com.celsoazevedo.radiohz.ui.recordings

import android.provider.DocumentsContract
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Recording
import com.celsoazevedo.radiohz.data.model.RecordingFormat
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.data.model.SourceFormat
import com.celsoazevedo.radiohz.playback.recording.RECORDINGS_FOLDER
import com.celsoazevedo.radiohz.ui.components.ConfirmDialog
import com.celsoazevedo.radiohz.ui.components.ErrorState
import com.celsoazevedo.radiohz.ui.components.Group
import com.celsoazevedo.radiohz.ui.components.GroupScope
import com.celsoazevedo.radiohz.ui.components.ListRow
import com.celsoazevedo.radiohz.ui.components.LocalSnackbarHostState
import com.celsoazevedo.radiohz.ui.components.PageButton
import com.celsoazevedo.radiohz.ui.components.SnackbarMessage
import com.celsoazevedo.radiohz.ui.components.StationLogo
import com.celsoazevedo.radiohz.ui.components.SubPage
import com.celsoazevedo.radiohz.ui.format.TimeFormats
import com.celsoazevedo.radiohz.ui.format.bitrateLabel
import com.celsoazevedo.radiohz.ui.format.formatClock
import com.celsoazevedo.radiohz.ui.format.formatSize
import com.celsoazevedo.radiohz.ui.format.isolated
import com.celsoazevedo.radiohz.ui.format.rememberTimeFormats
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.Motion
import com.celsoazevedo.radiohz.ui.theme.rememberLastNonNull
import java.text.NumberFormat
import kotlinx.coroutines.launch

/**
 * A recording's details (docs/features/recordings.md, a recording's details), opened from its menu
 * in Recordings: in groups, the station with its logo, when it was recorded, its length, size and
 * status; under "Audio", its format, with what it was converted from if it was, average bitrate,
 * and the sample rate and channels its file gives; under "File", its file name and where it is
 * saved, and when that storage is not there, which storage is missing. At the end, Delete, not
 * offered for a recording in progress, asks as Recordings' Delete does, then deletes it and returns
 * to Recordings, saying "Recording deleted". The page closes too when the recording goes otherwise.
 */
@Composable
internal fun RecordingDetailsScreen(
    destination: Destination.RecordingDetails,
    model: RecordingDetailsViewModel,
    navigator: Navigator,
) {
    val state by model.state.collectAsStateWithLifecycle()
    SnackbarMessage(state.message, model::messageShown)
    val formats = rememberTimeFormats()
    LeavesWhenGone(state.leaving, navigator)
    SubPage(destination, stringResource(R.string.recording_details_title), navigator::back) {
        padding ->
        // Once the recording has gone, the page shows it as it was while it leaves.
        val shown = rememberLastNonNull((state.content as? DetailsContent.Showing)?.details)
        when {
            state.content == DetailsContent.Error ->
                ErrorState(
                    stringResource(R.string.recordings_error),
                    onRetry = model::retry,
                    Modifier.fillMaxSize().padding(padding),
                )
            shown != null -> Details(shown, formats, model::delete, Modifier.padding(padding))
        }
    }
}

/**
 * Closes the page once its recording has gone, [leaving] saying why: deleted here, it says
 * "Recording deleted" in the app's snackbar, from the activity's scope, so that the message stays
 * on as the page leaves, over Recordings.
 */
@Composable
private fun LeavesWhenGone(leaving: Leaving?, navigator: Navigator) {
    if (leaving == null) return
    val snackbars = LocalSnackbarHostState.current
    val activity = LocalActivity.current as? ComponentActivity
    val deleted = stringResource(R.string.recordings_delete_message)
    val why by rememberUpdatedState(leaving)
    LaunchedEffect(Unit) {
        if (why == Leaving.Deleted)
            activity?.lifecycleScope?.launch { snackbars.showSnackbar(deleted) }
        navigator.back()
    }
}

/** The details of [details]'s recording, in [formats], and Delete, which calls [onDelete]. */
@Composable
private fun Details(
    details: RecordingDetails,
    formats: TimeFormats,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val recording = details.recording
    val resources = LocalResources.current
    val locale = LocalConfiguration.current.locales[0]
    // A label over its value, read as one item; with [visible], one that comes and goes.
    fun GroupScope.value(
        label: Int,
        value: String,
        leading: (@Composable () -> Unit)? = null,
        below: (@Composable () -> Unit)? = null,
        visible: Boolean? = null,
    ) =
        item(visible) {
            ListRow(
                headline = stringResource(label),
                supporting = value,
                leading = leading,
                below = below,
            )
        }
    // The values first, since a group's items are given outside composition.
    val recorded = formats.dayAndTime(recording.startedAt)
    val status =
        stringResource(
            if (recording.inProgress) R.string.recording_details_in_progress
            else R.string.recording_details_finished,
        )
    val format = stringResource(recording.format.label)
    val convertedFrom = recording.convertedFrom?.let { convertedFromLabel(it) }
    val bitrate = averageKbps(recording)?.let { bitrateLabel(resources, it) }
    // Read from the file, they may come once the page shows: their rows then open their room, and
    // keep their text as they close it.
    val sampleRate =
        details.audio?.let {
            val kilohertz =
                NumberFormat.getNumberInstance(locale)
                    .apply { maximumFractionDigits = 3 }
                    .format(it.sampleRate / 1000.0)
            stringResource(R.string.recording_details_kilohertz, kilohertz)
        }
    val channels =
        details.audio?.let {
            when (it.channels) {
                1 -> stringResource(R.string.recording_details_mono)
                2 -> stringResource(R.string.recording_details_stereo)
                else ->
                    pluralStringResource(
                        R.plurals.recording_details_channel_count,
                        it.channels,
                        NumberFormat.getIntegerInstance(locale).format(it.channels),
                    )
            }
        }
    val place = recording.placeLabel()
    val missing = if (details.reachable == false) recording.missingStorage() else null
    val lastSampleRate = rememberLastNonNull(sampleRate).orEmpty()
    val lastChannels = rememberLastNonNull(channels).orEmpty()
    val lastMissing = rememberLastNonNull(missing).orEmpty()
    var asking by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = Dimens.groupsEnd),
    ) {
        Group {
            value(
                R.string.recording_details_station,
                recording.station.name,
                leading = { StationLogo(recording.station, Modifier.size(Dimens.listRowLogo)) },
            )
            value(R.string.recording_details_recorded, recorded)
            value(R.string.recording_details_length, formatClock(recording.duration, locale))
            value(R.string.recording_details_size, formatSize(resources, recording.sizeBytes))
            value(R.string.recording_details_status, status)
        }
        Group(heading = stringResource(R.string.recording_details_audio)) {
            value(
                R.string.recording_details_format,
                format,
                // What a converted recording was converted from.
                below = convertedFrom?.let { { LineBelow(it) } },
            )
            if (bitrate != null) value(R.string.recording_details_bitrate, bitrate)
            value(
                R.string.recording_details_sample_rate,
                lastSampleRate,
                visible = sampleRate != null,
            )
            value(R.string.recording_details_channels, lastChannels, visible = channels != null)
        }
        Group(heading = stringResource(R.string.recording_details_file)) {
            value(R.string.recording_details_file_name, recording.fileName)
            value(
                R.string.recording_details_place,
                place,
                // Which storage is missing, once read, opening its room under the place.
                below = {
                    AnimatedVisibility(
                        missing != null,
                        enter = Motion.expandUnder,
                        exit = Motion.collapseUnder,
                    ) {
                        LineBelow(lastMissing)
                    }
                },
            )
        }
        // The recording in progress cannot be deleted: Stop comes first.
        if (!recording.inProgress) {
            PageButton(
                label = stringResource(R.string.recordings_delete),
                onClick = { asking = true },
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
            )
        }
    }
    if (asking) {
        val (name, time) = recording.labelParts(formats)
        ConfirmDialog(
            title = stringResource(R.string.recordings_delete_title),
            text = stringResource(R.string.recordings_delete_text, name, time),
            confirmLabel = stringResource(R.string.recordings_delete),
            onConfirm = {
                asking = false
                onDelete()
            },
            onDismiss = { asking = false },
        )
    }
}

/**
 * [recording]'s average bitrate in kilobits per second, its size over its length, or null while it
 * has no length.
 */
private fun averageKbps(recording: Recording): Int? {
    val millis = recording.duration.inWholeMilliseconds
    if (millis <= 0) return null
    // Bits per millisecond are kilobits per second.
    return (recording.sizeBytes * 8.0 / millis).let { Math.round(it).toInt() }
}

/** The name of a recording's format, as the player names formats. */
private val RecordingFormat.label: Int
    get() =
        when (this) {
            RecordingFormat.Mp3 -> R.string.format_mp3
            RecordingFormat.Aac -> R.string.format_aac
            RecordingFormat.Opus -> R.string.format_opus
            RecordingFormat.Vorbis -> R.string.format_vorbis
            RecordingFormat.Flac -> R.string.format_flac
        }

/** A line under a row's value that says more of it, in the style of the value. */
@Composable
private fun LineBelow(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * What a converted recording was converted from: "Converted from AAC", by the names the Format row
 * gives formats, or "Converted from another format" for one the app has no name for.
 */
@Composable
private fun convertedFromLabel(source: SourceFormat): String {
    val name =
        when (source) {
            SourceFormat.Mp3 -> R.string.format_mp3
            SourceFormat.Aac -> R.string.format_aac
            SourceFormat.AacPlus -> R.string.format_aac_plus
            SourceFormat.Vorbis -> R.string.format_vorbis
            SourceFormat.Opus -> R.string.format_opus
            SourceFormat.Flac -> R.string.format_flac
            SourceFormat.Other ->
                return stringResource(R.string.recording_details_converted_from_other)
        }
    return stringResource(R.string.recording_details_converted_from, isolated(stringResource(name)))
}

/**
 * Where the recording is saved: "On this device · Music/RadioHz", "SD card · Music/RadioHz", "USB
 * drive · Music/RadioHz", or in a chosen folder its path on its storage, read from the file's
 * document address, as "Music/Shows", or "A folder you chose" when the address does not give it.
 */
@Composable
private fun Recording.placeLabel(): String {
    val storage =
        when (place) {
            RecordingPlace.Phone -> R.string.recording_place_phone
            RecordingPlace.SdCard -> R.string.recording_place_sd_card
            RecordingPlace.UsbDrive -> R.string.recording_place_usb_drive
            RecordingPlace.Folder ->
                return folderPath(uri) ?: stringResource(R.string.recording_details_chosen_folder)
        }
    return stringResource(
        R.string.recordings_place_folder,
        stringResource(storage),
        RECORDINGS_FOLDER,
    )
}

/**
 * The path of the folder holding the document at [uri] on its storage, from its document ID in the
 * storage's documents provider, as `primary:Music/Shows/20261206-2114_KEXP.opus` gives
 * "Music/Shows"; null when the address is not a document's, or the file is at the storage's top.
 */
private fun folderPath(uri: String): String? =
    try {
        DocumentsContract.getDocumentId(uri.toUri())
            .substringAfter(':')
            .substringBeforeLast('/', missingDelimiterValue = "")
            .takeIf { it.isNotEmpty() }
    } catch (_: IllegalArgumentException) {
        null
    }

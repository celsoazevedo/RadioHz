package com.celsoazevedo.radiohz.ui.settings

import androidx.annotation.DrawableRes
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.BackupRepository
import com.celsoazevedo.radiohz.data.BackupType
import com.celsoazevedo.radiohz.data.Transfer
import com.celsoazevedo.radiohz.ui.components.CheckboxRow
import com.celsoazevedo.radiohz.ui.components.TransferLine
import com.celsoazevedo.radiohz.ui.components.TransferProgress
import com.celsoazevedo.radiohz.ui.format.formatCount
import com.celsoazevedo.radiohz.ui.format.formatPercent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The type a backup is saved as. */
internal const val BACKUP_TYPE = "application/json"

/**
 * The types a backup is opened from: any, since some providers do not report a JSON file as JSON. A
 * file that is not a backup is refused, and the app says so.
 */
internal const val ANY_TYPE = "*/*"

/**
 * The backup transfers a page starts, through [backup], one at a time. [shown] is the transfer
 * [backup] runs, wherever it was started, so that a page opened again while it runs shows it; or
 * the one this page is starting, until [backup] runs it. Files are opened and read on [io].
 */
internal class PageTransfers(
    private val backup: BackupRepository,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
) {
    private val started = MutableStateFlow<Transfer?>(null)

    val shown: Flow<Transfer?> =
        combine(backup.transfer, started) { running, starting -> running ?: starting }

    /** Whether a transfer runs, or this page is starting one. */
    val busy: Boolean
        get() = started.value != null || backup.transfer.value != null

    /**
     * Runs [block], as [transfer], unless one runs already. With [toTheEnd] it runs to its end even
     * if the page is left meanwhile, so that an export is never left half written and an import the
     * user confirmed is never dropped; otherwise leaving the page cancels it. One started elsewhere
     * before [block] reached [backup] is refused there, which keeps a failure as its outcome.
     */
    fun run(transfer: Transfer, toTheEnd: Boolean, block: suspend () -> Unit) {
        if (busy) return
        started.value = transfer
        scope.launch {
            try {
                withContext(if (toTheEnd) io + NonCancellable else io) { block() }
            } finally {
                started.value = null
            }
        }
    }
}

/**
 * One type a backup can hold, as a checkbox row with its tonal icon: its name, and [count], how
 * many records of it there are, when it has one (all but Settings); the user's edits of stations
 * say what they hold instead. Ticked as [ticked] says, and [onTick] called with its new state. Not
 * [enabled] while a transfer runs.
 */
@Composable
internal fun BackupTypeRow(
    type: BackupType,
    count: Int?,
    ticked: Boolean,
    enabled: Boolean,
    onTick: (Boolean) -> Unit,
) {
    val resources = LocalResources.current
    CheckboxRow(
        label = stringResource(type.label),
        checked = ticked,
        onCheckedChange = onTick,
        description =
            if (type == BackupType.StationEdits) {
                stringResource(R.string.backup_type_station_edits_detail)
            } else {
                type.counted?.let { noun -> count?.let { formatCount(resources, noun, it) } }
            },
        enabled = enabled,
        icon = type.icon,
    )
}

/**
 * In a backup page's button's place while a transfer runs: what it does and how far it has gone
 * ([transferText]), over Material's linear progress indicator showing the same
 * ([TransferProgress]), determinate while the share is known. The frame announces the transfer as
 * it starts ([TransferLine]), so the text is not a live region, which would read each new share.
 */
@Composable
internal fun TransferUnderWay(transfer: Transfer) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            transferText(transfer),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        TransferProgress(transfer.percent)
    }
}

/** The name of each type a backup can hold. */
@get:StringRes
private val BackupType.label: Int
    get() =
        when (this) {
            BackupType.Favourites -> R.string.backup_type_favourites
            BackupType.OwnStations -> R.string.backup_type_own_stations
            BackupType.StationEdits -> R.string.backup_type_station_edits
            BackupType.Alarms -> R.string.backup_type_alarms
            BackupType.History -> R.string.backup_type_history
            BackupType.Tracks -> R.string.backup_type_tracks
            BackupType.Settings -> R.string.backup_type_settings
        }

/** The icon of each type, one of the app's set, each its own meaning. */
@get:DrawableRes
private val BackupType.icon: Int
    get() =
        when (this) {
            BackupType.Favourites -> R.drawable.ic_favorite
            BackupType.OwnStations -> R.drawable.ic_radio
            BackupType.StationEdits -> R.drawable.ic_edit
            BackupType.Alarms -> R.drawable.ic_alarm
            BackupType.History -> R.drawable.ic_history
            BackupType.Tracks -> R.drawable.ic_queue_music
            BackupType.Settings -> R.drawable.ic_settings
        }

/**
 * What a count of each type counts, or null for Settings, which has none, and for the user's edits
 * of stations, whose row says what they are instead.
 */
@get:PluralsRes
private val BackupType.counted: Int?
    get() =
        when (this) {
            BackupType.Favourites,
            BackupType.OwnStations -> R.plurals.favourites_stations
            BackupType.Alarms -> R.plurals.backup_alarms
            BackupType.History -> R.plurals.backup_history_items
            BackupType.Tracks -> R.plurals.history_songs
            BackupType.StationEdits,
            BackupType.Settings -> null
        }

/**
 * What [transfer] is doing and how far it has gone, as Settings' backup items and the backup pages
 * show it: "Exporting · 45%", "Reading the file · 45%", or "Reading the file" alone while that is
 * not known, or "Importing · 45%". An export counts its records as it starts, and an import reads a
 * copy of known size, so their share is always known.
 */
@Composable
internal fun transferText(transfer: Transfer): String {
    val percent = formatPercent(LocalResources.current, transfer.percent ?: 0)
    return when (transfer.kind) {
        Transfer.Kind.Export -> stringResource(R.string.settings_exporting, percent)
        Transfer.Kind.Read ->
            if (transfer.percent == null) stringResource(R.string.settings_reading_unknown)
            else stringResource(R.string.settings_reading, percent)
        Transfer.Kind.Import -> stringResource(R.string.settings_importing, percent)
    }
}

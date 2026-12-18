package com.celsoazevedo.radiohz.ui.settings

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.BackupRepository
import com.celsoazevedo.radiohz.data.ImportResult
import com.celsoazevedo.radiohz.data.TransferOutcome
import com.celsoazevedo.radiohz.ui.components.OwedMessages
import kotlinx.coroutines.flow.map

/**
 * Tells the user how each backup transfer ended (docs/features/settings-and-menu.md, backup
 * transfers): shows [backup]'s outcomes in [snackbars], one at a time, while the app is on screen,
 * and marks each shown once its snackbar has gone. The frame calls it, so an outcome shows on
 * whichever page is open, the Settings page left during the transfer or not. One cut short because
 * the app left the screen shows again next time.
 */
@Composable
fun TransferMessages(backup: BackupRepository, snackbars: SnackbarHostState) {
    // The first of the whole list, not made distinct: two equal outcomes in a row are two to show.
    val owed = remember(backup) { backup.outcomes.map { it.firstOrNull() } }
    OwedMessages(owed, snackbars, TransferOutcome::text, backup::outcomeShown)
}

/** The text of each outcome. */
private val TransferOutcome.text: Int
    get() =
        when (this) {
            TransferOutcome.Exported -> R.string.settings_exported
            TransferOutcome.ExportFailed -> R.string.settings_export_failed
            TransferOutcome.ImportFailed -> R.string.change_failed
            is TransferOutcome.Import ->
                when (result) {
                    ImportResult.Imported -> R.string.settings_imported
                    ImportResult.NotABackup -> R.string.settings_import_not_a_backup
                    ImportResult.TooLarge -> R.string.settings_import_too_large
                    ImportResult.NewerVersion -> R.string.settings_import_newer_version
                    ImportResult.Unreadable -> R.string.settings_import_unreadable
                    ImportResult.NotEnoughSpace -> R.string.settings_import_no_space
                }
        }

package com.celsoazevedo.radiohz.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.BackupType
import com.celsoazevedo.radiohz.data.backupFileName
import com.celsoazevedo.radiohz.ui.components.Group
import com.celsoazevedo.radiohz.ui.components.PageButton
import com.celsoazevedo.radiohz.ui.components.SnackbarMessage
import com.celsoazevedo.radiohz.ui.components.SubPage
import com.celsoazevedo.radiohz.ui.format.LocalClock
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.theme.Dimens
import java.time.LocalDateTime

/**
 * Settings › Export backup (docs/features/settings-and-menu.md, export backup): under "What to back
 * up", each type a backup can hold as a checkbox row with its icon and its count, all ticked at
 * first; then Export backup, which opens the system file picker to save the backup, suggesting
 * `RadioHz_Backup_YYYYMMDD-HHMMSS.json`, and is unavailable while nothing is ticked. While a
 * transfer runs, what it does and how far it has gone take the button's place, and the rows cannot
 * be changed.
 */
@Composable
fun ExportBackupScreen(model: ExportBackupViewModel, navigator: Navigator) {
    val state by model.state.collectAsStateWithLifecycle()
    val clock = LocalClock.current
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(BACKUP_TYPE)) {
            model.export(it?.toString())
        }

    SnackbarMessage(state.message?.let { stringResource(it) }, model::messageShown)

    SubPage(
        Destination.ExportBackup,
        stringResource(R.string.settings_export),
        navigator::back,
    ) { padding ->
        // Nothing shows before the counts are read, so that no row moves as they arrive.
        val counts = state.counts ?: return@SubPage
        val transfer = state.transfer
        Column(
            Modifier.fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = Dimens.groupsEnd),
        ) {
            Group(heading = stringResource(R.string.backup_export_what)) {
                BackupType.entries.forEach { type ->
                    item {
                        BackupTypeRow(
                            type,
                            counts[type],
                            ticked = type in state.ticked,
                            enabled = transfer == null,
                            onTick = { model.tick(type, it) },
                        )
                    }
                }
            }
            PageButton(
                label = stringResource(R.string.settings_export),
                onClick = {
                    openPicker(model::noFilePicker) {
                        picker.launch(backupFileName(LocalDateTime.now(clock)))
                    }
                },
                enabled = state.ticked.isNotEmpty(),
                busy = transfer?.let { { TransferUnderWay(it) } },
            )
        }
    }
}

package com.celsoazevedo.radiohz.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.BackupType
import com.celsoazevedo.radiohz.data.Transfer
import com.celsoazevedo.radiohz.ui.components.ConfirmDialog
import com.celsoazevedo.radiohz.ui.components.Group
import com.celsoazevedo.radiohz.ui.components.PageButton
import com.celsoazevedo.radiohz.ui.components.SnackbarMessage
import com.celsoazevedo.radiohz.ui.components.SubPage
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.theme.Motion
import com.celsoazevedo.radiohz.ui.theme.rememberLastNonNull

/**
 * Settings › Import backup (docs/features/settings-and-menu.md, import backup): a line about the
 * file to choose, then Choose a file, which opens the system file picker. Once a file is chosen and
 * read whole, what follows opens its room under the button: under the file's name, each type the
 * file holds as a checkbox row with its icon and its count, all ticked at first; then Import, which
 * asks first and is unavailable while nothing is ticked. The button reads Choose another file once
 * one is chosen; the file chosen next replaces it. While the file is read, what that does and how
 * far it has gone take Choose a file's place, and while it is imported, Import's.
 */
@Composable
fun ImportBackupScreen(model: ImportBackupViewModel, navigator: Navigator) {
    val state by model.state.collectAsStateWithLifecycle()
    // The question, kept through a rotation.
    var asking by rememberSaveable { mutableStateOf(false) }
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
            model.choose(it?.toString())
        }

    SnackbarMessage(state.message?.let { stringResource(it) }, model::messageShown)

    SubPage(
        Destination.ImportBackup,
        stringResource(R.string.settings_import),
        navigator::back,
    ) { padding ->
        val transfer = state.transfer
        // What was chosen stays while its room closes.
        val shown = rememberLastNonNull(state.chosen)
        Column(
            Modifier.fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = Dimens.groupsEnd),
        ) {
            GroupNote(AnnotatedString(stringResource(R.string.backup_import_intro)))
            // Choose a file, under the page's first line, tonal, with the folder icon, as the
            // station form's From this device is.
            PageButton(
                label =
                    if (state.chosen == null) stringResource(R.string.backup_import_choose)
                    else stringResource(R.string.backup_import_choose_another),
                onClick = { openPicker(model::noFilePicker) { picker.launch(arrayOf(ANY_TYPE)) } },
                enabled = transfer == null,
                colors = ButtonDefaults.filledTonalButtonColors(),
                icon = R.drawable.ic_folder,
                top = 12.dp,
                busy =
                    transfer
                        ?.takeIf { it.kind == Transfer.Kind.Read }
                        ?.let { { TransferUnderWay(it) } },
            )
            AnimatedVisibility(
                state.chosen != null,
                enter = Motion.expand,
                exit = Motion.collapse,
            ) {
                val chosen = shown ?: return@AnimatedVisibility
                Column {
                    Group(
                        heading = chosen.name ?: stringResource(R.string.backup_import_unnamed),
                    ) {
                        BackupType.entries
                            .filter { it in chosen.holds }
                            .forEach { type ->
                                item {
                                    BackupTypeRow(
                                        type,
                                        chosen.holds[type],
                                        ticked = type in state.ticked,
                                        enabled = transfer == null,
                                        onTick = { model.tick(type, it) },
                                    )
                                }
                            }
                    }
                    PageButton(
                        label = stringResource(R.string.settings_import_confirm),
                        onClick = { asking = true },
                        enabled = state.ticked.isNotEmpty() && transfer == null,
                        busy =
                            transfer
                                ?.takeIf { it.kind == Transfer.Kind.Import }
                                ?.let { { TransferUnderWay(it) } },
                    )
                }
            }
        }
    }

    if (asking && state.chosen != null) {
        val adds = BackupType.OwnStations in state.ticked
        val replaces = (state.ticked - BackupType.OwnStations).isNotEmpty()
        ConfirmDialog(
            title = stringResource(R.string.settings_import_title),
            text =
                when {
                    adds && replaces -> stringResource(R.string.backup_import_replaces_and_adds)
                    adds -> stringResource(R.string.backup_import_adds)
                    else -> stringResource(R.string.backup_import_replaces)
                },
            confirmLabel = stringResource(R.string.settings_import_confirm),
            onConfirm = {
                asking = false
                model.import()
            },
            onDismiss = { asking = false },
        )
    }
}

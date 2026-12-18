package com.celsoazevedo.radiohz.ui.settings

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.BackupFile
import com.celsoazevedo.radiohz.data.BackupRepository
import com.celsoazevedo.radiohz.data.BackupType
import com.celsoazevedo.radiohz.data.ReadResult
import com.celsoazevedo.radiohz.data.Transfer
import com.celsoazevedo.radiohz.ui.components.stateForPage
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive

/** What the Import backup page shows (docs/features/settings-and-menu.md, import backup). */
data class ImportBackupState(
    /**
     * The file chosen and read whole, with what it holds; null before one is, and once imported.
     */
    val chosen: ChosenBackup? = null,
    /** The types to import: those the file holds, until the user unticks some. */
    val ticked: Set<BackupType> = emptySet(),
    /** The backup transfer running, with how far it has gone: one runs at a time. */
    val transfer: Transfer? = null,
    /** A one-off message for the snackbar; null once it has shown. */
    @StringRes val message: Int? = null,
)

/** A backup file chosen and read: its [name], when its provider gives one, and what it [holds]. */
data class ChosenBackup(val name: String?, val holds: Map<BackupType, Int>)

/**
 * The logic of the Import backup page: a file chosen with the file picker, opened through
 * [documents] on [io], read whole by [backup] to tell whether it is a backup and what it holds,
 * every type it holds ticked at first; then the import of those ticked, which the screen asks about
 * first. Reading a file is given up, and its copy deleted, when the page is left, and a file read
 * is forgotten when another is chosen or the page is left; an import runs to its end even if the
 * page is left. How a transfer went is the frame's to tell ([TransferMessages]).
 */
class ImportBackupViewModel(
    private val backup: BackupRepository,
    private val documents: Documents,
    io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val transfers = PageTransfers(backup, viewModelScope, io)

    private val local = MutableStateFlow(ImportBackupState())

    /** The file read and not yet imported or forgotten. */
    private val file = AtomicReference<BackupFile?>(null)

    val state: StateFlow<ImportBackupState> =
        combine(local, transfers.shown) { local, transfer -> local.copy(transfer = transfer) }
            .stateForPage(viewModelScope, ImportBackupState())

    /**
     * Reads the document at [address], which the file picker gave, in place of any file chosen
     * before; null when the picker was closed without one, which does nothing. A file that is not a
     * backup, or cannot be read, shows nothing more: the frame says why.
     */
    fun choose(address: String?) {
        if (address == null || transfers.busy) return
        forget()
        transfers.run(Transfer(Transfer.Kind.Read), toTheEnd = false) {
            val read =
                try {
                    backup.read(documents.size(address)) { documents.openInput(address) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // A failure is an outcome too, which the backup keeps for the frame to show.
                    return@run
                }
            if (read !is ReadResult.Read) return@run
            if (!currentCoroutineContext().isActive) {
                backup.forget(read.file)
                return@run
            }
            file.set(read.file)
            val chosen = ChosenBackup(documents.name(address), read.file.holds)
            local.update { it.copy(chosen = chosen, ticked = chosen.holds.keys) }
        }
    }

    /** Ticks [type], or unticks it. */
    fun tick(type: BackupType, ticked: Boolean) {
        local.update { it.copy(ticked = if (ticked) it.ticked + type else it.ticked - type) }
    }

    /**
     * Imports the types ticked of the file chosen, once the user has confirmed, then shows the page
     * as before a file was chosen.
     */
    fun import() {
        val types = local.value.ticked
        if (types.isEmpty() || transfers.busy) return
        val chosen = file.getAndSet(null) ?: return
        transfers.run(Transfer(Transfer.Kind.Import, 0), toTheEnd = true) {
            try {
                backup.import(chosen, types)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // A failure is an outcome too, which the backup keeps for the frame to show.
            }
            local.update { it.copy(chosen = null, ticked = emptySet()) }
        }
    }

    /** The device has no file picker to choose a backup with. */
    fun noFilePicker() {
        local.update { it.copy(message = R.string.settings_no_file_picker) }
    }

    /** The message has shown. */
    fun messageShown() {
        local.update { it.copy(message = null) }
    }

    override fun onCleared() = forget()

    /** Forgets the file read, if any, which deletes its copy, and shows none. */
    private fun forget() {
        file.getAndSet(null)?.let(backup::forget)
        local.update { it.copy(chosen = null, ticked = emptySet()) }
    }
}

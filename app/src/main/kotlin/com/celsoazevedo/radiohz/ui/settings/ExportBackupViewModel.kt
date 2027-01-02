package com.celsoazevedo.radiohz.ui.settings

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.BackupRepository
import com.celsoazevedo.radiohz.data.BackupType
import com.celsoazevedo.radiohz.data.FavouriteRepository
import com.celsoazevedo.radiohz.data.Transfer
import com.celsoazevedo.radiohz.ui.components.readOrNull
import com.celsoazevedo.radiohz.ui.components.stateForPage
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** What the Export backup page shows (docs/features/settings-and-menu.md, export backup). */
data class ExportBackupState(
    /** How many records of each type with a count the phone has; null until read. */
    val counts: Map<BackupType, Int>? = null,
    /** The types the backup will hold: all, until the user unticks some. */
    val ticked: Set<BackupType> = BackupType.entries.toSet(),
    /** The backup transfer running, with how far it has gone: one runs at a time. */
    val transfer: Transfer? = null,
    /** A one-off message for the snackbar; null once it has shown. */
    @StringRes val message: Int? = null,
)

/**
 * The logic of the Export backup page: the types the backup holds, each with how many records of it
 * the phone has, all ticked at first, read again as the page comes to the front ([readCounts]) and
 * as the [favourites] change, which Now playing's pane can do beside the page, and as an import
 * ends; and the export of those ticked through [backup] to the document the file picker gives,
 * opened through [documents] on [io]. An export runs to its end even if the page is left; how it
 * went is the frame's to tell ([TransferMessages]).
 */
class ExportBackupViewModel(
    private val backup: BackupRepository,
    favourites: FavouriteRepository,
    private val documents: Documents,
    io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val transfers = PageTransfers(backup, viewModelScope, io)

    private val local = MutableStateFlow(ExportBackupState())

    /** How many times the page has come to the front, each of which reads the counts. */
    private val countReads = MutableStateFlow(0)

    private val counts: Flow<Map<BackupType, Int>> =
        combine(
            countReads,
            favourites.ids.catch { emit(emptySet()) },
            // An import, begun on its own page, can end here; an export changes no count.
            backup.transfer.map { it?.kind == Transfer.Kind.Import }.distinctUntilChanged(),
        ) { _, _, _ ->
            // Counts that cannot be read leave the rows without them.
            readOrNull { backup.counts() } ?: emptyMap()
        }

    val state: StateFlow<ExportBackupState> =
        combine(local, transfers.shown, counts) { local, transfer, counts ->
                local.copy(transfer = transfer, counts = counts)
            }
            .stateForPage(viewModelScope, ExportBackupState())

    /** Reads the counts again, as the page comes to the front. */
    fun readCounts() {
        countReads.update { it + 1 }
    }

    /** Ticks [type], or unticks it. */
    fun tick(type: BackupType, ticked: Boolean) {
        local.update { it.copy(ticked = if (ticked) it.ticked + type else it.ticked - type) }
    }

    /**
     * Writes the types ticked to the document at [address], which the file picker gave; null when
     * the picker was closed without one, which does nothing. An export that fails deletes the
     * document it opened, so no partial backup is left, and one the picker made for it, which is
     * empty; a file the user chose to replace, which the export did not open, is kept as it was.
     */
    fun export(address: String?) {
        if (address == null) return
        val types = local.value.ticked
        if (types.isEmpty()) return
        transfers.run(Transfer(Transfer.Kind.Export, 0), toTheEnd = true) {
            // A document of a size not known may hold a backup: it is kept unless opened.
            val made = documents.size(address) == 0L
            var opened = false
            try {
                backup.export(types) { documents.openOutput(address).also { opened = true } }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (made || opened) documents.delete(address)
            }
        }
    }

    /** The device has no file picker to save a backup with. */
    fun noFilePicker() {
        local.update { it.copy(message = R.string.settings_no_file_picker) }
    }

    /** The message has shown. */
    fun messageShown() {
        local.update { it.copy(message = null) }
    }
}

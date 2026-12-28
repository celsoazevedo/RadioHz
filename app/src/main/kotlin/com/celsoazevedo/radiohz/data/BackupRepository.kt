package com.celsoazevedo.radiohz.data

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Export and import of the backup file (docs/data.md, backup). The data layer owns both, with their
 * checks, and keeps how each ended until the user has been told; the pages give it the way to open
 * the file the system file picker chose, and the types the user ticked.
 */
interface BackupRepository {
    /**
     * The export, the reading of a file to import, or the import running now, with how far it has
     * gone, or null. One runs at a time: while one runs, [export], [read] and [import] throw
     * [IllegalStateException] at once and change nothing.
     */
    val transfer: StateFlow<Transfer?>

    /**
     * How the transfers that have ended went, oldest first, each kept until [outcomeShown] says the
     * user has been told. A transfer adds its outcome as it ends, however it ends, but for a file
     * read whole, which adds none, and one refused because another runs adds a failure; one
     * cancelled adds none, since its caller gave it up. Kept in memory only, so none outlives the
     * process.
     */
    val outcomes: StateFlow<List<TransferOutcome>>

    /**
     * How many records of each type the phone has now, for the types that have a count: all but
     * [BackupType.Settings].
     */
    suspend fun counts(): Map<BackupType, Int>

    /**
     * Writes the records of [types] as one JSON backup to the stream [open] opens, and closes it,
     * with the stations those records refer to. Throws if the stream cannot be opened or written.
     * Its progress is the share of the records counted as it starts that it has written.
     */
    suspend fun export(types: Set<BackupType>, open: () -> OutputStream)

    /**
     * Copies the file the stream [open] opens whole to the phone, closes the stream, and reads the
     * copy through to tell whether it is a backup and what it holds: gives the file, kept to be
     * imported, or why it is refused, which is also its outcome. A stream that cannot be opened is
     * [ImportResult.Unreadable]. Nothing changes. Its progress is the share of the reading done of
     * the file's [size] in bytes, the copy and the check each half; with no size, as from a
     * provider that gives none, it is not known until the copy is made.
     */
    suspend fun read(size: Long?, open: () -> InputStream): ReadResult

    /**
     * Imports [types] of [file], those it holds, in one transaction: favourites, the user's edits
     * of stations, alarms, history, tracks and settings take the place of the phone's, and the
     * stations the user added are added to the phone's; then deletes the file's copy. Keep
     * recordings is never made shorter, and recordings and their index are never touched; on any
     * failure nothing changes. Imported sessions with no end time are ended at their last-heard
     * time. Playback goes on: the player's session may be replaced, and its next history write
     * starts a new one. Its progress is the share of the copy read.
     */
    suspend fun import(file: BackupFile, types: Set<BackupType>): ImportResult

    /** Deletes the copy of [file], unless an import of it runs, which deletes it as it ends. */
    fun forget(file: BackupFile)

    /** Removes [outcome], the first of [outcomes], once the user has been told of it. */
    fun outcomeShown(outcome: TransferOutcome)
}

/**
 * What a backup may hold, each of which export and import let the user choose, in the order the
 * backup pages show them.
 */
enum class BackupType {
    Favourites,
    OwnStations,

    /** The user's edits of stations from radio-browser and the Icecast directory. */
    StationEdits,
    Alarms,
    History,
    Tracks,
    Settings,
}

/**
 * A backup file read whole and kept on the phone as its [copy], ready to be imported: the types it
 * [holds], each with how many records of it the file has.
 */
class BackupFile internal constructor(val holds: Map<BackupType, Int>, internal val copy: File)

/** What reading a file chosen to import gave. */
sealed interface ReadResult {
    /** The file is a backup, kept to be imported. */
    data class Read(val file: BackupFile) : ReadResult

    /** The file is refused, as [result] says. */
    data class Refused(val result: ImportResult) : ReadResult
}

/**
 * A backup transfer running: an export, the reading of a file to import, or an import, and the
 * share of it done in whole [percent], or null while that is not known.
 */
data class Transfer(val kind: Kind, val percent: Int? = null) {
    enum class Kind {
        Export,
        Read,
        Import,
    }
}

/** How a backup transfer ended, for the user to be told. */
sealed interface TransferOutcome {
    /** The backup was written whole. */
    data object Exported : TransferOutcome

    /** The backup could not be written, or another transfer was running. */
    data object ExportFailed : TransferOutcome

    /** The file read, or imported, gave [result]: a refusal of the file, or its import. */
    data class Import(val result: ImportResult) : TransferOutcome

    /**
     * The file could not be copied, or the import could not make the change, or another transfer
     * was running.
     */
    data object ImportFailed : TransferOutcome
}

/**
 * Runs one backup transfer at a time, says which runs and how far it has gone
 * ([BackupRepository.transfer]), and keeps the outcomes not yet shown
 * ([BackupRepository.outcomes]).
 */
internal class OneTransfer {
    private val current = MutableStateFlow<Transfer?>(null)

    private val owed = MutableStateFlow(emptyList<TransferOutcome>())

    val running: StateFlow<Transfer?> = current.asStateFlow()

    val outcomes: StateFlow<List<TransferOutcome>> = owed.asStateFlow()

    /** Runs [block] as an export, from 0%; see [run]. */
    suspend fun export(block: suspend () -> Unit) =
        run(
            Transfer(Transfer.Kind.Export, 0),
            { TransferOutcome.Exported },
            TransferOutcome.ExportFailed,
            block,
        )

    /**
     * Runs [block] as the reading of a file, from 0% when its progress will be [known], and with
     * none shown otherwise; a file read whole is no outcome to tell, and a refused one is its
     * import's outcome. See [run].
     */
    suspend fun read(known: Boolean, block: suspend () -> ReadResult): ReadResult =
        run(
            Transfer(Transfer.Kind.Read, if (known) 0 else null),
            { (it as? ReadResult.Refused)?.result?.let(TransferOutcome::Import) },
            TransferOutcome.ImportFailed,
            block,
        )

    /** Runs [block] as an import, from 0%: it reads a copy whose size is known. See [run]. */
    suspend fun import(block: suspend () -> ImportResult): ImportResult =
        run(
            Transfer(Transfer.Kind.Import, 0),
            TransferOutcome::Import,
            TransferOutcome.ImportFailed,
            block,
        )

    /**
     * Says that the transfer running has done [done] of [total], in whole percent, so that what
     * shows it changes at most a hundred times however many records or bytes there are.
     */
    fun progress(done: Long, total: Long) {
        if (total <= 0) return
        val running = current.value ?: return
        val percent = (done.coerceIn(0, total) * 100 / total).toInt()
        if (running.percent != percent) current.value = running.copy(percent = percent)
    }

    /**
     * Removes the first outcome equal to [outcome]. The first is the one shown, so of two equal
     * outcomes the later stays.
     */
    fun shown(outcome: TransferOutcome) = owed.update { it - outcome }

    /**
     * Runs [block] as [transfer], which shows in [running] until it ends, however it ends, and adds
     * its outcome: [outcome] of what it returns, when there is one, or [failure] if it throws.
     * While another transfer runs, adds [failure] and throws [IllegalStateException] at once,
     * without running [block]. Each start and end goes in the debug log.
     */
    private suspend fun <T> run(
        transfer: Transfer,
        outcome: (T) -> TransferOutcome?,
        failure: TransferOutcome,
        block: suspend () -> T,
    ): T {
        val kind = transfer.kind
        if (!current.compareAndSet(null, transfer)) {
            DebugLog.add("backup: $kind refused: another transfer runs")
            owed.update { it + failure }
            throw IllegalStateException("A backup transfer is running")
        }
        DebugLog.add("backup: $kind started")
        try {
            val result = block()
            val told = outcome(result)
            val how = if (told is TransferOutcome.Import) told.result else told
            DebugLog.add("backup: $kind ended" + how?.let { ": $it" }.orEmpty())
            told?.let { owed.update { it + told } }
            return result
        } catch (e: CancellationException) {
            DebugLog.add("backup: $kind cancelled")
            throw e
        } catch (e: Exception) {
            DebugLog.add("backup: $kind failed: ${e.javaClass.simpleName}")
            owed.update { it + failure }
            throw e
        } finally {
            current.value = null
        }
    }
}

/** What an import did. */
enum class ImportResult {
    Imported,

    /** The file is not a backup, or is damaged. Nothing changed. */
    NotABackup,

    /** One record of the file, or its settings records together, are over their cap. */
    TooLarge,

    /** The file comes from a newer version of the app. Nothing changed. */
    NewerVersion,

    /** The file could not be opened, or not read to its end. Nothing changed. */
    Unreadable,

    /** The space free on the phone would not take the file's copy or its data. Nothing changed. */
    NotEnoughSpace,
}

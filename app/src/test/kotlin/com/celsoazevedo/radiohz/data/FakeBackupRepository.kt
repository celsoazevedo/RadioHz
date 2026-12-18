package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.model.Favourite
import com.celsoazevedo.radiohz.data.model.Settings
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Backup over the settings and favourites fakes. [export] keeps a copy of the settings and the
 * favourites, and of the types asked for, and writes a short file naming it; reading that file
 * gives a file that holds those types, the favourites counted, and importing it puts back the
 * settings and the favourites, each when ticked, and returns [ImportResult.Imported]. Any other
 * file is [ImportResult.NotABackup], read only as far as the file's mark, so an endless file is
 * refused too; both change nothing. A test forces another result of reading with [importResult],
 * for example [ImportResult.NewerVersion]; a forced failure also changes nothing. A stream that
 * cannot be opened is [ImportResult.Unreadable]. A test makes each export fail with
 * [exportFailure], and each import with [importFailure]. History is not copied. One transfer runs
 * at a time, and outcomes are kept, as in the real repository; a test keeps one running with
 * [hold], and moves it on with [progress]. [counts] are those a test sets.
 */
class FakeBackupRepository(
    private val settings: FakeSettingsRepository = FakeSettingsRepository(),
    private val favourites: FakeFavouriteRepository = FakeFavouriteRepository(),
) : BackupRepository {
    private class Copy(
        val settings: Settings,
        val favourites: List<Favourite>,
        val types: Set<BackupType>,
    )

    private val copies = CopyOnWriteArrayList<Copy>()

    /** The result every reading gives from now on, whatever the file; null to read the file. */
    var importResult: ImportResult? = null

    /** When set, each import, once running, throws it, as a failure to make the change would. */
    var importFailure: Exception? = null

    /** When set, each export, once running, throws it before opening its stream. */
    var exportFailure: Exception? = null

    /**
     * When set, each export, reading and import, once running, waits for it to complete before it
     * reads or writes.
     */
    var hold: CompletableDeferred<Unit>? = null

    /** What [counts] gives. */
    var phoneCounts: Map<BackupType, Int> = emptyMap()

    /** How many exports, readings and imports ran; one refused while another ran is not counted. */
    var exports = 0
        private set

    var reads = 0
        private set

    var imports = 0
        private set

    /** The types the last export or import was asked for. */
    var lastTypes: Set<BackupType>? = null
        private set

    /** The files read and not yet imported or forgotten, by their copy's name. */
    val kept = mutableSetOf<String>()

    private val oneTransfer = OneTransfer()

    override val transfer: StateFlow<Transfer?> = oneTransfer.running

    override val outcomes: StateFlow<List<TransferOutcome>> = oneTransfer.outcomes

    override suspend fun counts(): Map<BackupType, Int> = phoneCounts

    override suspend fun export(types: Set<BackupType>, open: () -> OutputStream) =
        oneTransfer.export {
            exports++
            lastTypes = types
            hold?.await()
            exportFailure?.let { throw it }
            copies += Copy(settings.settings.value, favourites.current, types)
            open().use { it.write("$HEADER${copies.lastIndex}".toByteArray()) }
        }

    override suspend fun read(size: Long?, open: () -> InputStream): ReadResult =
        oneTransfer.read(known = size != null && size > 0) { readFile(open) }

    override suspend fun import(file: BackupFile, types: Set<BackupType>): ImportResult =
        oneTransfer.import {
            imports++
            lastTypes = types
            kept -= file.copy.name
            hold?.await()
            importFailure?.let { throw it }
            val copy = copies[file.copy.name.toInt()]
            if (BackupType.Settings in types) settings.settings.value = copy.settings
            if (BackupType.Favourites in types) favourites.put(copy.favourites)
            ImportResult.Imported
        }

    override fun forget(file: BackupFile) {
        kept -= file.copy.name
    }

    /** Says that the transfer running, held with [hold], has done [done] of [total]. */
    fun progress(done: Long, total: Long) = oneTransfer.progress(done, total)

    /**
     * Starts an export in [scope], running from now on at [percent] until the [hold] it sets is
     * completed, which the caller does.
     */
    fun runningExport(scope: CoroutineScope, percent: Int): CompletableDeferred<Unit> {
        val held = CompletableDeferred<Unit>().also { hold = it }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            export(BackupType.entries.toSet()) { ByteArrayOutputStream() }
        }
        progress(percent.toLong(), 100)
        return held
    }

    override fun outcomeShown(outcome: TransferOutcome) = oneTransfer.shown(outcome)

    private suspend fun readFile(open: () -> InputStream): ReadResult {
        reads++
        hold?.await()
        val from =
            try {
                open()
            } catch (_: Exception) {
                return ReadResult.Refused(ImportResult.Unreadable)
            }
        // No more than the mark and an index: anything longer is no file this fake wrote.
        val text = from.use {
            val start = ByteArray(MARK)
            String(start, 0, it.readNBytes(start, 0, MARK))
        }
        importResult?.let {
            return ReadResult.Refused(it)
        }
        val index =
            text.removePrefix(HEADER).toIntOrNull()?.takeIf { text.startsWith(HEADER) }
                ?: return ReadResult.Refused(ImportResult.NotABackup)
        val copy = copies.getOrNull(index) ?: return ReadResult.Refused(ImportResult.NotABackup)
        kept += "$index"
        val holds =
            copy.types.associateWith {
                when (it) {
                    BackupType.Favourites -> copy.favourites.size
                    BackupType.Settings -> 1
                    else -> 0
                }
            }
        return ReadResult.Read(BackupFile(holds, File("$index")))
    }

    private companion object {
        const val HEADER = "RadioHz fake backup "

        /** How much of a file the fake reads at most: its mark and an index. */
        const val MARK = 32
    }
}

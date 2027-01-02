package com.celsoazevedo.radiohz.ui.settings

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.BackupRepository
import com.celsoazevedo.radiohz.data.BackupType
import com.celsoazevedo.radiohz.data.ReadResult
import com.celsoazevedo.radiohz.data.Transfer
import com.celsoazevedo.radiohz.data.TransferOutcome
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.TestAppGraph
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The Export backup page's logic, against the app graph's fakes (docs/testing.md, view models): the
 * counts and the types ticked, the export of those ticked, the documents a failed export deletes or
 * keeps, one transfer at a time, and the page left meanwhile.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ExportBackupViewModelTest {
    private val graph = TestAppGraph().withSampleData()

    private val documents = FakeDocuments()

    private val main = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(main)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** A view model whose state is collected, as the screen does, until the test ends. */
    private fun TestScope.model(backup: BackupRepository = graph.backup): ExportBackupViewModel {
        val model = ExportBackupViewModel(backup, graph.favourites, documents, main)
        backgroundScope.launch { model.state.collect {} }
        runCurrent()
        return model
    }

    /** The outcomes the backup keeps for the frame to show. */
    private val outcomes
        get() = graph.backup.outcomes.value

    @Test
    fun showsTheCountsWithEveryTypeTicked() = runTest {
        val counts = mapOf(BackupType.Favourites to 12, BackupType.Tracks to 340)
        graph.backup.phoneCounts = counts
        val model = model()

        assertEquals(counts, model.state.value.counts)
        assertEquals(BackupType.entries.toSet(), model.state.value.ticked)
        assertNull(model.state.value.transfer)
    }

    /** Counts that cannot be read leave the rows without them; the page still shows. */
    @Test
    fun countsThatCannotBeReadShowNone() = runTest {
        val failing =
            object : BackupRepository by graph.backup {
                override suspend fun counts(): Map<BackupType, Int> = throw IOException()
            }
        val model = model(backup = failing)

        assertEquals(emptyMap<BackupType, Int>(), model.state.value.counts)
    }

    /** Favourites that cannot be read tell of no change; the counts still show. */
    @Test
    fun favouritesThatCannotBeReadLeaveTheCounts() = runTest {
        val counts = mapOf(BackupType.Tracks to 340)
        graph.backup.phoneCounts = counts
        graph.favourites.reads.value = Reads.Fail

        assertEquals(counts, model().state.value.counts)
    }

    /** An import runs on when its page is left, so it can end while this page shows. */
    @Test
    fun anImportThatEndsWhileThePageShowsIsCounted() = runTest {
        val written = ByteArrayOutputStream()
        graph.backup.export(setOf(BackupType.Tracks)) { written }
        val read = graph.backup.read(null) { written.toByteArray().inputStream() }
        val hold = CompletableDeferred<Unit>()
        graph.backup.hold = hold
        graph.backup.phoneCounts = mapOf(BackupType.Tracks to 20)
        launch { graph.backup.import((read as ReadResult.Read).file, setOf(BackupType.Tracks)) }
        val model = model()
        assertEquals(mapOf(BackupType.Tracks to 20), model.state.value.counts)

        val imported = mapOf(BackupType.Tracks to 340)
        graph.backup.phoneCounts = imported
        hold.complete(Unit)
        runCurrent()

        assertEquals(imported, model.state.value.counts)
    }

    /** An export changes nothing that is counted, so nothing is read for it. */
    @Test
    fun anExportDoesNotReadTheCountsAgain() = runTest {
        var reads = 0
        val counting =
            object : BackupRepository by graph.backup {
                override suspend fun counts(): Map<BackupType, Int> {
                    reads++
                    return emptyMap()
                }
            }
        val model = model(backup = counting)
        val before = reads

        model.export(BACKUP)
        runCurrent()

        assertEquals(1, graph.backup.exports)
        assertEquals(before, reads)
    }

    @Test
    fun exportWritesTheTypesTickedToTheChosenDocument() = runTest {
        val model = model()
        model.tick(BackupType.Tracks, false)
        model.tick(BackupType.History, false)

        model.export(BACKUP)
        runCurrent()

        assertEquals(
            setOf(
                BackupType.Favourites,
                BackupType.OwnStations,
                BackupType.StationEdits,
                BackupType.Alarms,
                BackupType.Settings,
            ),
            graph.backup.lastTypes,
        )
        assertTrue(documents.files.getValue(BACKUP).isNotEmpty())
        assertNull(model.state.value.transfer)
        assertEquals(listOf(TransferOutcome.Exported), outcomes)
    }

    @Test
    fun aPickerClosedWithoutADocumentOrNothingTickedExportsNothing() = runTest {
        val model = model()

        model.export(null)
        BackupType.entries.forEach { model.tick(it, false) }
        model.export(BACKUP)
        runCurrent()

        assertEquals(0, graph.backup.exports)
        assertEquals(emptyList<TransferOutcome>(), outcomes)
    }

    @Test
    fun aDocumentThatCannotBeOpenedFailsTheExportAndThePickersIsDeleted() = runTest {
        documents.pickerMade(BACKUP)
        documents.unopenable += BACKUP
        val model = model()

        model.export(BACKUP)
        runCurrent()

        assertEquals(listOf(TransferOutcome.ExportFailed), outcomes)
        assertNull(model.state.value.transfer)
        // The picker made the document before the app could open it.
        assertEquals(listOf(BACKUP), documents.deleted)
    }

    /**
     * A document the export opened is deleted when it fails, whatever it held before: opened, it
     * was emptied, so what is left is part of a backup.
     */
    @Test
    fun aStreamThatFailsLeavesNoPartialBackup() = runTest {
        documents.files[BACKUP] = "An older backup".toByteArray()
        documents.breaking += BACKUP
        val model = model()

        model.export(BACKUP)
        runCurrent()

        assertEquals(listOf(BACKUP), documents.deleted)
        assertEquals(null, documents.files[BACKUP])
        assertEquals(listOf(TransferOutcome.ExportFailed), outcomes)
    }

    /**
     * docs/data.md, export: a file the user chose to replace, which a failed export did not open,
     * is kept as it was; so is a file whose provider does not give its size, which may hold a
     * backup; an empty one the picker made is deleted.
     */
    @Test
    fun aFailedExportKeepsAFileItDidNotOpenUnlessThePickerMadeIt() = runTest {
        graph.backup.exportFailure = IOException()
        val older = "An older backup".toByteArray()
        documents.files[BACKUP] = older
        documents.files[OTHER] = ByteArray(0)
        documents.unsized += OTHER
        documents.pickerMade(MADE)
        val model = model()

        for (address in listOf(BACKUP, OTHER, MADE)) {
            model.export(address)
            runCurrent()
        }

        assertEquals(listOf(MADE), documents.deleted)
        assertEquals(older.toList(), documents.files[BACKUP]?.toList())
        assertEquals(List(3) { TransferOutcome.ExportFailed }, outcomes)
    }

    /**
     * A transfer started on another page before this one reached the backup is refused there (the
     * backup keeps a failure as its outcome), and the document the picker made is deleted.
     */
    @Test
    fun aTransferRefusedByTheBackupLeavesNoFile() = runTest {
        documents.pickerMade(BACKUP)
        val busy =
            object : BackupRepository by graph.backup {
                override suspend fun export(types: Set<BackupType>, open: () -> OutputStream) =
                    throw IllegalStateException("A backup transfer is running")
            }
        val model = model(backup = busy)

        model.export(BACKUP)
        runCurrent()

        assertEquals(listOf(BACKUP), documents.deleted)
        assertNull(model.state.value.transfer)
    }

    /** One runs at a time; the page shows how far the one running has gone. */
    @Test
    fun oneTransferRunsAtATimeAndShowsHowFarItHasGone() = runTest {
        val hold = CompletableDeferred<Unit>()
        graph.backup.hold = hold
        val model = model()

        model.export(BACKUP)
        runCurrent()
        model.export(OTHER)
        graph.backup.progress(45, 100)
        runCurrent()

        assertEquals(1, graph.backup.exports)
        assertEquals(Transfer(Transfer.Kind.Export, 45), model.state.value.transfer)
        hold.complete(Unit)
        runCurrent()
        assertNull(model.state.value.transfer)
        assertEquals(setOf(BACKUP), documents.files.keys)
    }

    @Test
    fun anExportFinishesWhenThePageIsLeftAndShowsOnThePageOpenedAgain() = runTest {
        val hold = CompletableDeferred<Unit>()
        graph.backup.hold = hold
        val store = ViewModelStore()

        pageModel(store).export(BACKUP)
        runCurrent()
        store.clear()
        val again = model()

        assertEquals(Transfer(Transfer.Kind.Export, 0), again.state.value.transfer)
        hold.complete(Unit)
        runCurrent()
        assertTrue(documents.files.getValue(BACKUP).isNotEmpty())
        assertNull(again.state.value.transfer)
        assertEquals(listOf(TransferOutcome.Exported), outcomes)
    }

    @Test
    fun aDeviceWithNoFilePickerSaysSo() = runTest {
        val model = model()

        model.noFilePicker()
        runCurrent()
        assertEquals(R.string.settings_no_file_picker, model.state.value.message)
        model.messageShown()
        runCurrent()

        assertNull(model.state.value.message)
    }

    /** A view model held in [store], as the page's entry holds it, so that clearing it ends it. */
    private fun pageModel(store: ViewModelStore): ExportBackupViewModel =
        ViewModelProvider.create(
                store,
                viewModelFactory {
                    initializer {
                        ExportBackupViewModel(graph.backup, graph.favourites, documents, main)
                    }
                },
            )[ExportBackupViewModel::class]

    private companion object {
        const val BACKUP = "content://documents/backup.json"
        const val OTHER = "content://documents/other.json"
        const val MADE = "content://documents/made.json"
    }
}

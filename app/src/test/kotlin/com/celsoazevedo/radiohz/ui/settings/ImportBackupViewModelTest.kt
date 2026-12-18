package com.celsoazevedo.radiohz.ui.settings

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.celsoazevedo.radiohz.data.BackupType
import com.celsoazevedo.radiohz.data.ImportResult
import com.celsoazevedo.radiohz.data.Transfer
import com.celsoazevedo.radiohz.data.TransferOutcome
import com.celsoazevedo.radiohz.data.export
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.Theme
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * The Import backup page's logic, against the app graph's fakes (docs/testing.md, view models): a
 * file chosen and read, with what it holds, all ticked; another chosen in its place; the import of
 * those ticked; a file refused; one transfer at a time; and the page left, which forgets the file
 * read but lets an import end.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ImportBackupViewModelTest {
    private val graph = TestAppGraph().withSampleData()

    private val documents = FakeDocuments()

    private val main = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(main)
        documents.files[BACKUP] =
            runBlocking {
                ByteArrayOutputStream().also { graph.backup.export { it } }.toByteArray()
            }
                .also { graph.backup.outcomeShown(TransferOutcome.Exported) }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** A view model whose state is collected, as the screen does, until the test ends. */
    private fun TestScope.model(): ImportBackupViewModel {
        val model = ImportBackupViewModel(graph.backup, documents, main)
        backgroundScope.launch { model.state.collect {} }
        runCurrent()
        return model
    }

    /** The outcomes the backup keeps for the frame to show. */
    private val outcomes
        get() = graph.backup.outcomes.value

    @Test
    fun aFileChosenShowsItsNameAndWhatItHoldsAllTicked() = runTest {
        val model = model()

        model.choose(BACKUP)
        runCurrent()

        val chosen = model.state.value.chosen
        assertEquals("backup.json", chosen?.name)
        assertEquals(BackupType.entries.toSet(), chosen?.holds?.keys)
        assertEquals(SampleData.favourites.size, chosen?.holds?.get(BackupType.Favourites))
        assertEquals(BackupType.entries.toSet(), model.state.value.ticked)
        assertEquals(setOf("0"), graph.backup.kept)
        assertEquals(emptyList<TransferOutcome>(), outcomes)
    }

    @Test
    fun aPickerClosedWithoutADocumentChoosesNothing() = runTest {
        val model = model()

        model.choose(null)
        runCurrent()

        assertEquals(0, graph.backup.reads)
        assertNull(model.state.value.chosen)
    }

    /** A file refused shows nothing more; the frame says why, from the backup's outcome. */
    @Test
    fun aFileThatIsNotABackupShowsNothingMore() = runTest {
        documents.files[OTHER] = "Not a backup".toByteArray()
        val model = model()

        model.choose(OTHER)
        runCurrent()

        assertNull(model.state.value.chosen)
        assertEquals(listOf(TransferOutcome.Import(ImportResult.NotABackup)), outcomes)
    }

    @Test
    fun anotherFileChosenTakesThePlaceOfTheFirst() = runTest {
        documents.files[OTHER] = documents.files.getValue(BACKUP)
        val model = model()
        model.choose(BACKUP)
        runCurrent()

        model.choose(OTHER)
        runCurrent()

        assertEquals("other.json", model.state.value.chosen?.name)
        assertEquals(2, graph.backup.reads)
        // The first file was forgotten; the second is the one kept.
        assertEquals(setOf("0"), graph.backup.kept)
    }

    @Test
    fun importImportsTheTypesTickedThenShowsThePageAsBefore() = runTest {
        graph.settings.settings.value = Settings(theme = Theme.Pink)
        graph.favourites.put(emptyList())
        val model = model()
        model.choose(BACKUP)
        runCurrent()
        model.tick(BackupType.Settings, false)

        model.import()
        runCurrent()

        assertEquals(BackupType.entries.toSet() - BackupType.Settings, graph.backup.lastTypes)
        assertEquals(SampleData.favourites.size, graph.favourites.current.size)
        assertEquals(Theme.Pink, graph.settings.settings.value.theme)
        assertNull(model.state.value.chosen)
        assertNull(model.state.value.transfer)
        assertEquals(listOf(TransferOutcome.Import(ImportResult.Imported)), outcomes)
    }

    @Test
    fun nothingTickedImportsNothing() = runTest {
        val model = model()
        model.choose(BACKUP)
        runCurrent()
        BackupType.entries.forEach { model.tick(it, false) }

        model.import()
        runCurrent()

        assertEquals(0, graph.backup.imports)
    }

    /** The backup keeps a failure as the outcome; the page shows nothing itself, and is ready. */
    @Test
    fun aFailedImportLeavesThePageReady() = runTest {
        graph.backup.importFailure = IOException()
        val model = model()
        model.choose(BACKUP)
        runCurrent()

        model.import()
        runCurrent()

        assertEquals(listOf(TransferOutcome.ImportFailed), outcomes)
        assertNull(model.state.value.chosen)
        assertNull(model.state.value.transfer)
    }

    /**
     * Reading a file shows from its start, then how far the backup says it has gone, by the share
     * of the document read, its size given by the document's provider; one of no known size shows
     * no share. Another file is not read meanwhile.
     */
    @Test
    fun readingAFileShowsHowFarItHasGoneAndIsTheOneTransfer() = runTest {
        val hold = CompletableDeferred<Unit>()
        graph.backup.hold = hold
        val model = model()

        model.choose(BACKUP)
        runCurrent()
        assertEquals(Transfer(Transfer.Kind.Read, 0), model.state.value.transfer)
        model.choose(OTHER)
        graph.backup.progress(45, 100)
        runCurrent()

        assertEquals(Transfer(Transfer.Kind.Read, 45), model.state.value.transfer)
        assertEquals(1, graph.backup.reads)
        hold.complete(Unit)
        runCurrent()
        assertNull(model.state.value.transfer)
    }

    @Test
    fun aFileOfNoKnownSizeShowsNoShare() = runTest {
        documents.unsized += BACKUP
        val hold = CompletableDeferred<Unit>()
        graph.backup.hold = hold
        val model = model()

        model.choose(BACKUP)
        runCurrent()

        assertEquals(Transfer(Transfer.Kind.Read, null), model.state.value.transfer)
        hold.complete(Unit)
        runCurrent()
    }

    /** The page left forgets the file read, whose copy the backup then deletes. */
    @Test
    fun thePageLeftForgetsTheFileRead() = runTest {
        val store = ViewModelStore()
        pageModel(store).choose(BACKUP)
        runCurrent()
        assertEquals(setOf("0"), graph.backup.kept)

        store.clear()

        assertEquals(emptySet<String>(), graph.backup.kept)
    }

    /** An import confirmed runs to its end, and is told, though the page is left meanwhile. */
    @Test
    fun anImportFinishesWhenThePageIsLeft() = runTest {
        graph.favourites.put(emptyList())
        val store = ViewModelStore()
        val model = pageModel(store)
        model.choose(BACKUP)
        runCurrent()
        val hold = CompletableDeferred<Unit>()
        graph.backup.hold = hold

        model.import()
        runCurrent()
        store.clear()
        hold.complete(Unit)
        runCurrent()

        assertEquals(1, graph.backup.imports)
        assertEquals(SampleData.favourites.size, graph.favourites.current.size)
        assertNull(graph.backup.transfer.value)
        assertEquals(listOf(TransferOutcome.Import(ImportResult.Imported)), outcomes)
    }

    /** A view model held in [store], as the page's entry holds it, so that clearing it ends it. */
    private fun pageModel(store: ViewModelStore): ImportBackupViewModel =
        ViewModelProvider.create(
                store,
                viewModelFactory {
                    initializer { ImportBackupViewModel(graph.backup, documents, main) }
                },
            )[ImportBackupViewModel::class]

    private companion object {
        const val BACKUP = "content://documents/backup.json"
        const val OTHER = "content://documents/other.json"
    }
}

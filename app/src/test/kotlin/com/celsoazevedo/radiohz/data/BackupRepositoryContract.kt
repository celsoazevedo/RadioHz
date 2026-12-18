package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.model.FavouritesSort
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.Theme
import com.celsoazevedo.radiohz.testing.SampleData
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the settings screen relies on from a [BackupRepository]: the KDoc of the interface and
 * docs/data.md, backup. Written once, run against the fake and the real repository
 * (docs/testing.md, contract tests). History, the format and hostile files are the real
 * repository's own tests.
 */
abstract class BackupRepositoryContract {
    protected abstract val backup: BackupRepository

    /** The settings and favourites of the same data, to see what export and import do. */
    protected abstract val settings: SettingsRepository

    protected abstract val favourites: FavouriteRepository

    /** Stores [stations] as rows the app knows. */
    protected abstract suspend fun givenStored(vararg stations: Station)

    @Test
    fun importingAnExportPutsBackTheSettingsAndFavourites() = runTest {
        givenStored(SampleData.harbourJazz, SampleData.meadowTalk)
        settings.update { it.copy(theme = Theme.Pink) }
        favourites.add(SampleData.harbourJazz.id)
        val file = ByteArrayOutputStream().also { backup.export { it } }.toByteArray()
        settings.update { it.copy(theme = Theme.Orange) }
        favourites.remove(SampleData.harbourJazz.id)
        favourites.add(SampleData.meadowTalk.id)

        val result = backup.import { ByteArrayInputStream(file) }

        assertEquals(ImportResult.Imported, result)
        assertEquals(Theme.Pink, settings.settings.first { it.theme == Theme.Pink }.theme)
        assertEquals(
            listOf(SampleData.harbourJazz),
            favourites.favourites(FavouritesSort.YourOrder).first().map { it.station },
        )
    }

    /**
     * A file read holds the types exported, each with its count, and only the types ticked are
     * imported: the others stay as the phone has them.
     */
    @Test
    fun onlyTheTypesTickedAreExportedAndImported() = runTest {
        givenStored(SampleData.harbourJazz, SampleData.meadowTalk)
        settings.update { it.copy(theme = Theme.Pink) }
        favourites.add(SampleData.harbourJazz.id)
        val types = setOf(BackupType.Favourites, BackupType.Settings)
        val file = ByteArrayOutputStream().also { backup.export(types) { it } }.toByteArray()
        settings.update { it.copy(theme = Theme.Orange) }
        favourites.remove(SampleData.harbourJazz.id)
        favourites.add(SampleData.meadowTalk.id)

        val read = backup.read(file.size.toLong()) { ByteArrayInputStream(file) }
        val chosen = (read as ReadResult.Read).file
        val result = backup.import(chosen, setOf(BackupType.Favourites, BackupType.Tracks))

        assertEquals(mapOf(BackupType.Favourites to 1, BackupType.Settings to 1), chosen.holds)
        assertEquals(ImportResult.Imported, result)
        assertEquals(Theme.Orange, settings.settings.first().theme)
        assertEquals(
            listOf(SampleData.harbourJazz),
            favourites.favourites(FavouritesSort.YourOrder).first().map { it.station },
        )
        // A file read whole is no outcome to tell; its import is.
        assertEquals(
            listOf(TransferOutcome.Exported, TransferOutcome.Import(ImportResult.Imported)),
            backup.outcomes.value,
        )
    }

    @Test
    fun aFileThatIsNotABackupChangesNothing() = runTest {
        settings.update { it.copy(theme = Theme.Teal) }

        val result = backup.import { ByteArrayInputStream("Not a backup".toByteArray()) }

        assertEquals(ImportResult.NotABackup, result)
        assertEquals(Settings(theme = Theme.Teal), settings.settings.first())
    }

    @Test
    fun anExportIsNotEmpty() = runTest {
        val file = ByteArrayOutputStream().also { backup.export { it } }.toByteArray()

        assertTrue(file.isNotEmpty())
    }

    @Test
    fun whileAnExportRunsItShowsAndASecondTransferIsRefused() = runTest {
        givenStored(SampleData.harbourJazz)
        favourites.add(SampleData.harbourJazz.id)
        val file = ByteArrayOutputStream().also { backup.export { it } }.toByteArray()
        favourites.remove(SampleData.harbourJazz.id)
        assertNull(backup.transfer.value)
        val held = HeldStreams()

        val export = launch(Dispatchers.IO) { backup.export { held.output } }
        held.awaitHeld()

        assertEquals(Transfer.Kind.Export, backup.transfer.value?.kind)
        assertRefused { backup.export { ByteArrayOutputStream() } }
        assertRefused { backup.import { ByteArrayInputStream(file) } }
        assertEquals(Transfer.Kind.Export, backup.transfer.value?.kind)
        held.release()
        export.join()
        assertNull(backup.transfer.value)
        // The refused import changed nothing.
        assertEquals(emptyList<Any>(), favourites.favourites(FavouritesSort.YourOrder).first())
        // Each refused transfer is owed as a failure, after the first export and before the held
        // one.
        assertEquals(
            listOf(
                TransferOutcome.Exported,
                TransferOutcome.ExportFailed,
                TransferOutcome.ImportFailed,
                TransferOutcome.Exported,
            ),
            backup.outcomes.value,
        )
    }

    @Test
    fun whileAFileIsReadItShowsAndASecondTransferIsRefused() = runTest {
        val held = HeldStreams()

        val import = launch(Dispatchers.IO) { backup.import { held.input } }
        held.awaitHeld()

        assertEquals(Transfer.Kind.Read, backup.transfer.value?.kind)
        assertRefused { backup.export { ByteArrayOutputStream() } }
        assertRefused { backup.import { ByteArrayInputStream(ByteArray(0)) } }
        assertEquals(Transfer.Kind.Read, backup.transfer.value?.kind)
        held.release()
        import.join()
        assertNull(backup.transfer.value)
    }

    /** An export knows how many records it writes, so how far it has gone always shows. */
    @Test
    fun anExportShowsHowFarItHasGone() = runTest {
        val held = HeldStreams()

        val export = launch(Dispatchers.IO) { backup.export { held.output } }
        held.awaitHeld()

        assertTrue("${backup.transfer.value}", backup.transfer.value?.percent in 0..100)
        held.release()
        export.join()
    }

    /** Reading a file whose size is known starts at 0%, before it has read a byte. */
    @Test
    fun aFileOfAKnownSizeShowsHowFarItIsRead() = runTest {
        val held = HeldStreams()

        val import = launch(Dispatchers.IO) { backup.import(size = 1_000) { held.input } }
        held.awaitHeld()

        assertEquals(Transfer(Transfer.Kind.Read, 0), backup.transfer.value)
        held.release()
        import.join()
    }

    /** Without the file's size, as from a provider that gives none, the share read is not known. */
    @Test
    fun aFileOfNoKnownSizeShowsNoShare() = runTest {
        val held = HeldStreams()

        val import = launch(Dispatchers.IO) { backup.import(size = null) { held.input } }
        held.awaitHeld()

        assertEquals(Transfer(Transfer.Kind.Read, null), backup.transfer.value)
        held.release()
        import.join()
    }

    @Test
    fun aFailedTransferLeavesNoneRunning() = runTest {
        val failing =
            object : OutputStream() {
                override fun write(b: Int) = throw IOException("The provider failed")
            }

        val failure = runCatching { backup.export { failing } }.exceptionOrNull()

        assertTrue("Expected the stream's failure, got $failure", failure is IOException)
        assertNull(backup.transfer.value)
        assertEquals(listOf(TransferOutcome.ExportFailed), backup.outcomes.value)
        assertTrue(ByteArrayOutputStream().also { backup.export { it } }.size() > 0)
    }

    @Test
    fun aCancelledTransferLeavesNoneRunning() = runTest {
        val held = HeldStreams()
        val export = launch(Dispatchers.IO) { backup.export { held.output } }
        held.awaitHeld()

        export.cancel()
        held.release()
        export.join()

        assertTrue(export.isCancelled)
        assertNull(backup.transfer.value)
        assertTrue(ByteArrayOutputStream().also { backup.export { it } }.size() > 0)
    }

    @Test
    fun eachTransferIsOwedItsOutcomeUntilShown() = runTest {
        assertEquals(emptyList<TransferOutcome>(), backup.outcomes.value)
        val file = ByteArrayOutputStream().also { backup.export { it } }.toByteArray()
        backup.import { ByteArrayInputStream("Not a backup".toByteArray()) }
        backup.import { ByteArrayInputStream(file) }
        val notABackup = TransferOutcome.Import(ImportResult.NotABackup)
        val imported = TransferOutcome.Import(ImportResult.Imported)
        assertEquals(
            listOf(TransferOutcome.Exported, notABackup, imported),
            backup.outcomes.value,
        )

        backup.outcomeShown(TransferOutcome.Exported)
        assertEquals(listOf(notABackup, imported), backup.outcomes.value)
        backup.outcomeShown(notABackup)
        backup.outcomeShown(imported)
        assertEquals(emptyList<TransferOutcome>(), backup.outcomes.value)
    }

    /** Two exports that end alike are two outcomes: the first shown leaves the second owed. */
    @Test
    fun twoEqualOutcomesAreBothOwed() = runTest {
        backup.export { ByteArrayOutputStream() }
        backup.export { ByteArrayOutputStream() }

        backup.outcomeShown(TransferOutcome.Exported)

        assertEquals(listOf(TransferOutcome.Exported), backup.outcomes.value)
    }

    @Test
    fun aFileThatCannotBeOpenedFailsTheExportAndIsUnreadableToImport() = runTest {
        settings.update { it.copy(theme = Theme.Teal) }

        val failure = runCatching {
            backup.export { throw FileNotFoundException("Gone") }
        }
            .exceptionOrNull()
        val result = backup.import { throw FileNotFoundException("Gone") }

        assertTrue("Expected the opening failure, got $failure", failure is IOException)
        assertEquals(ImportResult.Unreadable, result)
        assertEquals(
            listOf(TransferOutcome.ExportFailed, TransferOutcome.Import(ImportResult.Unreadable)),
            backup.outcomes.value,
        )
        assertNull(backup.transfer.value)
        assertEquals(Settings(theme = Theme.Teal), settings.settings.first())
    }

    /** An import that fails other than by its file is owed as a failure to make the change. */
    @Test
    fun anImportThatFailsOtherwiseIsOwedAsAFailure() = runTest {
        val failing =
            object : InputStream() {
                override fun read(): Int = throw IllegalStateException("Something else failed")
            }

        val failure = runCatching { backup.import { failing } }.exceptionOrNull()

        assertTrue("Expected the failure, got $failure", failure is IllegalStateException)
        assertEquals(listOf(TransferOutcome.ImportFailed), backup.outcomes.value)
        assertNull(backup.transfer.value)
    }

    private suspend fun assertRefused(transfer: suspend () -> Unit) {
        val failure = runCatching { transfer() }.exceptionOrNull()
        assertTrue("Expected a refusal, got $failure", failure is IllegalStateException)
    }

    /**
     * Streams whose first write or read blocks, as a slow file picker's provider would, until
     * [release]; [awaitHeld] returns once one blocks.
     */
    private class HeldStreams {
        private val held = CountDownLatch(1)
        private val released = CountDownLatch(1)

        private fun hold() {
            held.countDown()
            check(released.await(WAIT_SECONDS, TimeUnit.SECONDS)) { "Never released" }
        }

        val output =
            object : OutputStream() {
                override fun write(b: Int) = hold()
            }

        /** An empty file, once released. */
        val input =
            object : InputStream() {
                override fun read(): Int {
                    hold()
                    return -1
                }
            }

        fun awaitHeld() = check(held.await(WAIT_SECONDS, TimeUnit.SECONDS)) { "Never held" }

        fun release() = released.countDown()
    }

    private companion object {
        const val WAIT_SECONDS = 30L
    }
}

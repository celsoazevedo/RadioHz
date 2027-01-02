package com.celsoazevedo.radiohz.ui.settings

import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.BackupRepository
import com.celsoazevedo.radiohz.data.CacheRepository
import com.celsoazevedo.radiohz.data.ImportResult
import com.celsoazevedo.radiohz.data.Transfer
import com.celsoazevedo.radiohz.data.TransferOutcome
import com.celsoazevedo.radiohz.data.model.ConvertedFormat
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.CountryChoice
import com.celsoazevedo.radiohz.data.model.IcecastStatus
import com.celsoazevedo.radiohz.data.model.KeepFor
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.StartPage
import com.celsoazevedo.radiohz.data.model.Theme
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer.Command
import com.celsoazevedo.radiohz.playback.RadioPlayer
import com.celsoazevedo.radiohz.playback.RecordingStorage
import com.celsoazevedo.radiohz.testing.ReadFailure
import com.celsoazevedo.radiohz.testing.Reads
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The Settings page's logic, against the app graph's fakes (docs/testing.md, view models): what it
 * shows, clearing the cache, deleting recordings, and the backup transfer running. Export and
 * import are their pages' own: ExportBackupViewModelTest and ImportBackupViewModelTest.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    private val graph = TestAppGraph().withSampleData()

    private val main = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(main)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /**
     * A view model whose state is collected, and the storage read as the page opens, as the screen
     * does, until the test ends.
     */
    private fun TestScope.model(
        cache: CacheRepository = graph.cache,
        backup: BackupRepository = graph.backup,
    ): SettingsViewModel {
        val model =
            SettingsViewModel(
                graph.settings,
                graph.favourites,
                cache,
                graph.icecast,
                backup,
                graph.recordings,
                graph.player,
            )
        backgroundScope.launch { model.state.collect {} }
        model.readStorage()
        runCurrent()
        return model
    }

    private val SettingsViewModel.message
        get() = state.value.message

    private fun text(id: Int) = SettingsMessage.Text(id)

    /** The outcomes the backup keeps for the frame to show. */
    private val outcomes
        get() = graph.backup.outcomes.value

    private fun imported(result: ImportResult) = TransferOutcome.Import(result)

    @Test
    fun showsTheSettingsTheCountryAndTheSpaceUsed() = runTest {
        graph.settings.settings.value = Settings(theme = Theme.Green)
        graph.settings.automaticCountry.value = Country("PT")
        graph.logoStore.usedBytes.value = 12_300_000
        val model = model()

        assertEquals(Theme.Green, model.state.value.settings?.theme)
        assertEquals(Country("PT"), model.state.value.stationsCountry)
        assertEquals(12_300_000L, model.state.value.cacheBytes)
        assertNull(model.state.value.transfer)
        assertNull(model.message)
    }

    @Test
    fun theCountryFollowsAChoice() = runTest {
        val model = model()

        graph.settings.settings.value = Settings(country = CountryChoice.Chosen(Country("IE")))
        runCurrent()

        assertEquals(Country("IE"), model.state.value.stationsCountry)
    }

    /** What the Automatic start page gives follows the favourites: the last removed, Stations. */
    @Test
    fun whetherThereIsAFavouriteFollowsTheFavourites() = runTest {
        val model = model()
        assertTrue(model.state.value.anyFavourite)

        graph.favourites.put(emptyList())
        runCurrent()
        assertFalse(model.state.value.anyFavourite)

        graph.favourites.add(SampleData.favourites.first().station.id)
        runCurrent()
        assertTrue(model.state.value.anyFavourite)
    }

    /** Favourites that cannot be read give Stations, as when the app opens, and the page shows. */
    @Test
    fun favouritesThatCannotBeReadCountAsNone() = runTest {
        graph.favourites.reads.value = Reads.Fail
        val model = model()

        assertNotNull(model.state.value.settings)
        assertFalse(model.state.value.anyFavourite)
    }

    /** docs/settings.md: each switch and choice is written at once. */
    @Test
    fun theSwitchesStartPageAndKeepHistoryAreWrittenAtOnce() = runTest {
        val model = model()

        model.setHistory(false)
        model.setRecording(false)
        model.setStartPage(StartPage.Favourites)
        model.setKeepHistory(KeepFor.OneYear)
        runCurrent()

        val settings = graph.settings.settings.value
        assertFalse(settings.history)
        assertFalse(settings.recording)
        assertEquals(StartPage.Favourites, settings.startPage)
        assertEquals(KeepFor.OneYear, settings.keepHistory)
        assertEquals(SampleData.recordings, graph.recordingIndex.current)
    }

    /**
     * docs/features/settings-and-menu.md, Delete recordings: deletes every saved recording through
     * the player, keeping the one in progress, then says how many; with none left, there is none to
     * delete.
     */
    @Test
    fun deleteRecordingsDeletesTheSavedOnesThroughThePlayer() = runTest {
        val model = model()
        assertTrue(model.state.value.anySavedRecording)
        val saved = graph.recordingIndex.current.filterNot { it.inProgress }

        model.deleteRecordings()
        runCurrent()

        assertEquals(
            saved.map { Command.DeleteRecording(it.id) },
            graph.player.commands.filterIsInstance<Command.DeleteRecording>(),
        )
        assertEquals(listOf(SampleData.recordingInProgress), graph.recordingIndex.current)
        assertEquals(SettingsMessage.RecordingsDeleted(saved.size), model.message)
        assertFalse(model.state.value.anySavedRecording)
    }

    /** The recording in progress alone is no saved recording to delete. */
    @Test
    fun theRecordingInProgressIsNoSavedRecording() = runTest {
        graph.recordingIndex.current
            .filterNot { it.inProgress }
            .forEach { graph.recordingIndex.remove(it.id) }
        val model = model()

        assertNotNull(model.state.value.settings)
        assertFalse(model.state.value.anySavedRecording)
    }

    /**
     * docs/data.md, damage to each store: logos whose space cannot be read, as in a damaged
     * database, show no space, and the page shows.
     */
    @Test
    fun aCacheWhoseSpaceCannotBeReadShowsNone() = runTest {
        val unread =
            object : CacheRepository by graph.cache {
                override val usedBytes: Flow<Long> = flow { throw ReadFailure() }
            }
        val model = model(cache = unread)

        assertNotNull(model.state.value.settings)
        assertNull(model.state.value.cacheBytes)
    }

    @Test
    fun recordingsThatCannotBeReadGiveNoneToDelete() = runTest {
        graph.recordingIndex.reads.value = Reads.Fail
        val model = model()

        assertNotNull(model.state.value.settings)
        assertFalse(model.state.value.anySavedRecording)
    }

    @Test
    fun aDeleteRecordingsThatFailsSaysSo() = runTest {
        val model =
            SettingsViewModel(
                graph.settings,
                graph.favourites,
                graph.cache,
                graph.icecast,
                graph.backup,
                graph.recordings,
                object : RadioPlayer by graph.player {
                    override suspend fun deleteRecording(recordingId: Long) = throw IOException()
                },
            )
        backgroundScope.launch { model.state.collect {} }
        runCurrent()

        model.deleteRecordings()
        runCurrent()

        assertEquals(text(R.string.change_failed), model.message)
        assertEquals(SampleData.recordings, graph.recordingIndex.current)
    }

    /**
     * What the player offers for recordings, for the Recording options item: read as the page
     * opens, and the storage again when the place chosen changes and as the page comes to the
     * front.
     */
    @Test
    fun theRecordingOffersAreReadAndTheStorageAgainAsItMayHaveChanged() = runTest {
        graph.player.converted = listOf(ConvertedFormat.Aac)
        graph.player.storage = RecordingStorage(sdCard = true)
        val model = model()
        val offers = model.state.value.recordingOffers
        assertEquals(listOf(ConvertedFormat.Aac), offers?.convertedFormats)
        assertEquals(true, offers?.storage?.sdCard)

        graph.player.storage = RecordingStorage(place = RecordingPlace.SdCard, available = false)
        graph.settings.settings.value = Settings(recordingPlace = RecordingPlace.SdCard)
        runCurrent()

        assertEquals(false, model.state.value.recordingOffers?.storage?.available)

        graph.player.storage = RecordingStorage(place = RecordingPlace.SdCard, sdCard = true)
        model.readStorage()
        runCurrent()

        assertEquals(true, model.state.value.recordingOffers?.storage?.available)
    }

    @Test
    fun clearCacheSaysTheSpaceUsedBeforeAndAfter() = runTest {
        graph.logoStore.usedBytes.value = 12_300_000
        graph.logoStore.keptBytes = 1_200_000
        val model = model()

        model.clearCache()
        runCurrent()

        assertEquals(1, graph.cache.clears)
        assertEquals(SettingsMessage.CacheCleared(12_300_000, 1_200_000, false), model.message)
        assertEquals(1_200_000L, model.state.value.cacheBytes)
    }

    /** With an Icecast directory's list stored, the message says it went too. */
    @Test
    fun clearCacheSaysWhenItDeletedTheIcecastList() = runTest {
        graph.icecast.status.value = IcecastStatus(updatedAt = SampleData.NOW)
        val model = model()

        model.clearCache()
        runCurrent()

        assertEquals(SettingsMessage.CacheCleared(0, 0, true), model.message)
        assertEquals(IcecastStatus(), graph.icecast.status.value)
    }

    @Test
    fun aFailedClearCacheSaysTheChangeCouldNotBeMade() = runTest {
        val failing =
            object : CacheRepository by graph.cache {
                override suspend fun clear() = throw IOException()
            }
        val model = model(cache = failing)

        model.clearCache()
        runCurrent()

        assertEquals(text(R.string.change_failed), model.message)
    }

    @Test
    fun theMessageGoesOnceShown() = runTest {
        val model = model()
        model.clearCache()
        runCurrent()

        model.messageShown()
        runCurrent()

        assertNull(model.message)
    }

    /** The transfer the backup runs shows, wherever it was started, as it goes on. */
    @Test
    fun showsTheTransferTheBackupRuns() = runTest {
        val model = model()

        val held = graph.backup.runningExport(backgroundScope, 45)
        runCurrent()

        assertEquals(Transfer(Transfer.Kind.Export, 45), model.state.value.transfer)
        held.complete(Unit)
        runCurrent()
        assertNull(model.state.value.transfer)
    }
}

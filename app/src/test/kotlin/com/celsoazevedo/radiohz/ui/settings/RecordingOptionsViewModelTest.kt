package com.celsoazevedo.radiohz.ui.settings

import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.SettingsRepository
import com.celsoazevedo.radiohz.data.model.ConvertedFormat
import com.celsoazevedo.radiohz.data.model.KeepFor
import com.celsoazevedo.radiohz.data.model.RecordingConversion
import com.celsoazevedo.radiohz.data.model.RecordingLimit
import com.celsoazevedo.radiohz.data.model.RecordingPlace
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer.Command
import com.celsoazevedo.radiohz.playback.RadioPlayer
import com.celsoazevedo.radiohz.playback.RecordingStorage
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import java.io.IOException
import java.time.Clock
import java.time.ZoneOffset
import kotlin.time.Duration.Companion.days
import kotlin.time.toJavaDuration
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Settings › Recording options' logic, against the app graph's fakes (docs/testing.md, view
 * models): what the player offers, read as the page opens, each choice written at once, Keep
 * recordings deleting what it no longer keeps, and a folder the player takes or refuses.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RecordingOptionsViewModelTest {
    private val graph = TestAppGraph().withSampleData()

    private val main = StandardTestDispatcher()

    private val clock = Clock.fixed(SampleData.NOW, ZoneOffset.UTC)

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
        settings: SettingsRepository = graph.settings,
        player: RadioPlayer = graph.player,
    ): RecordingOptionsViewModel {
        val model = RecordingOptionsViewModel(settings, graph.recordings, player, clock)
        backgroundScope.launch { model.state.collect {} }
        model.readStorage()
        runCurrent()
        return model
    }

    private val RecordingOptionsViewModel.message
        get() = state.value.message

    @Test
    fun showsTheSettingsAndWhatThePlayerOffers() = runTest {
        graph.settings.settings.value = Settings(keepRecordings = KeepFor.OneYear)
        graph.player.converted = listOf(ConvertedFormat.Aac, ConvertedFormat.Flac)
        graph.player.storage = RecordingStorage(usbDrive = true)
        val model = model()

        val state = model.state.value
        assertEquals(KeepFor.OneYear, state.settings?.keepRecordings)
        assertEquals(
            listOf(ConvertedFormat.Aac, ConvertedFormat.Flac),
            state.offers?.convertedFormats,
        )
        assertEquals(true, state.offers?.storage?.usbDrive)
        assertNull(state.message)
    }

    /**
     * A phone whose codecs cannot be read offers no conversion, and storage that cannot be read
     * offers the phone and a folder, with the place chosen there: the page still shows.
     */
    @Test
    fun whatCannotBeReadOffersTheLeast() = runTest {
        graph.settings.settings.value = Settings(recordingPlace = RecordingPlace.SdCard)
        val model =
            model(
                player =
                    object : RadioPlayer by graph.player {
                        override suspend fun convertedFormats() = throw IllegalStateException()

                        override suspend fun recordingStorage() = throw SecurityException()
                    },
            )

        val offers = model.state.value.offers
        assertEquals(emptyList<ConvertedFormat>(), offers?.convertedFormats)
        assertEquals(RecordingStorage(RecordingPlace.SdCard), offers?.storage)
    }

    /**
     * The storage is read as the page opens, and again when the place chosen changes and as the
     * page comes to the front.
     */
    @Test
    fun theStorageIsReadAgainWhenThePlaceChangesAndAsThePageComesBack() = runTest {
        graph.player.storage = RecordingStorage(sdCard = true)
        val model = model()
        assertEquals(true, model.state.value.offers?.storage?.sdCard)

        graph.player.storage = RecordingStorage(place = RecordingPlace.SdCard, available = false)
        model.setRecordingPlace(RecordingPlace.SdCard)
        runCurrent()

        assertEquals(false, model.state.value.offers?.storage?.available)

        graph.player.storage = RecordingStorage(place = RecordingPlace.SdCard, sdCard = true)
        model.readStorage()
        runCurrent()

        assertEquals(true, model.state.value.offers?.storage?.available)
    }

    /** What was read stays while the storage is read again: nothing goes, and no guess shows. */
    @Test
    fun whatWasReadStaysWhileTheStorageIsReadAgain() = runTest {
        val there = RecordingStorage(place = RecordingPlace.SdCard, sdCard = true)
        val gone = RecordingStorage(place = RecordingPlace.SdCard, available = false)
        graph.settings.settings.value = Settings(recordingPlace = RecordingPlace.SdCard)
        var read = CompletableDeferred(there)
        val model =
            model(
                player =
                    object : RadioPlayer by graph.player {
                        override suspend fun recordingStorage() = read.await()
                    },
            )
        assertEquals(there, model.state.value.offers?.storage)

        read = CompletableDeferred()
        model.readStorage()
        runCurrent()
        assertEquals(there, model.state.value.offers?.storage)

        read.complete(gone)
        runCurrent()
        assertEquals(gone, model.state.value.offers?.storage)
    }

    /** docs/settings.md: each choice is written at once. */
    @Test
    fun eachChoiceIsWrittenAtOnce() = runTest {
        val model = model()

        model.setRecordingPlace(RecordingPlace.UsbDrive)
        model.setRecordingLimit(RecordingLimit.TwelveHours)
        model.setContinueAfterPause(true)
        model.setRecordingConversion(RecordingConversion.AlwaysConvert)
        model.setConvertedFormat(ConvertedFormat.Aac)
        model.setBitrate(ConvertedFormat.Aac, 160)
        model.setBitrate(ConvertedFormat.Opus, 64)
        model.setBitrate(ConvertedFormat.Flac, 320)
        runCurrent()

        val settings = graph.settings.settings.value
        assertEquals(RecordingPlace.UsbDrive, settings.recordingPlace)
        assertEquals(RecordingLimit.TwelveHours, settings.recordingLimit)
        assertTrue(settings.continueAfterPause)
        assertEquals(RecordingConversion.AlwaysConvert, settings.recordingConversion)
        assertEquals(ConvertedFormat.Aac, settings.convertedFormat)
        assertEquals(160, settings.aacBitrate)
        assertEquals(64, settings.opusBitrate)
        assertNull(model.message)
    }

    @Test
    fun aChoiceThatFailsSaysSo() = runTest {
        val model =
            model(
                settings =
                    object : SettingsRepository by graph.settings {
                        override suspend fun update(transform: (Settings) -> Settings) =
                            throw IOException()
                    },
            )

        model.setConvertedFormat(ConvertedFormat.Flac)
        runCurrent()

        assertEquals(R.string.change_failed, model.message)
        assertEquals(ConvertedFormat.Opus, graph.settings.settings.value.convertedFormat)
        model.messageShown()
        runCurrent()
        assertNull(model.message)
    }

    /**
     * docs/data.md, retention: a period chosen for Keep recordings deletes at once, through the
     * player, the saved recordings older than it, never the one in progress; Forever deletes none.
     */
    @Test
    fun keepRecordingsDeletesTheOlderOnesAtOnce() = runTest {
        val old =
            SampleData.recordingAac.copy(
                id = 90,
                startedAt = SampleData.NOW.minus(40.days.toJavaDuration()),
            )
        val oldInProgress =
            SampleData.recordingInProgress.copy(
                id = 91,
                startedAt = SampleData.NOW.minus(40.days.toJavaDuration()),
            )
        graph.recordingIndex.put(old, oldInProgress)
        val model = model()

        model.setKeepRecordings(KeepFor.Forever)
        runCurrent()
        assertEquals(SampleData.recordings.size + 2, graph.recordingIndex.current.size)

        model.setKeepRecordings(KeepFor.OneMonth)
        runCurrent()

        assertEquals(KeepFor.OneMonth, graph.settings.settings.value.keepRecordings)
        assertEquals(
            (SampleData.recordings + oldInProgress).map { it.id }.toSet(),
            graph.recordingIndex.current.map { it.id }.toSet(),
        )
        assertEquals(Command.DeleteRecording(90), graph.player.commands.last())
        assertNull(model.message)
    }

    @Test
    fun aKeepRecordingsThatFailsSaysSo() = runTest {
        val model =
            model(
                settings =
                    object : SettingsRepository by graph.settings {
                        override suspend fun update(transform: (Settings) -> Settings) =
                            throw IOException()
                    },
            )

        model.setKeepRecordings(KeepFor.OneMonth)
        runCurrent()

        assertEquals(R.string.change_failed, model.message)
        assertEquals(SampleData.recordings, graph.recordingIndex.current)
    }

    /**
     * docs/features/settings-and-menu.md: a folder the player takes is chosen, with its tree; one
     * it refuses, as a cloud service's, changes nothing and says so; no folder does nothing.
     */
    @Test
    fun aFolderThePlayerTakesIsChosenAndAnyOtherIsRefused() = runTest {
        val model = model()
        val tree = "content://com.android.externalstorage.documents/tree/primary%3AMusic"

        model.chooseFolder(null)
        runCurrent()
        assertTrue(graph.player.commands.none { it is Command.ChooseRecordingFolder })

        graph.player.takesFolders = false
        model.chooseFolder("content://com.example.cloud/tree/a")
        runCurrent()
        assertEquals(RecordingPlace.Phone, graph.settings.settings.value.recordingPlace)
        assertEquals(R.string.settings_folder_refused, model.message)

        graph.player.takesFolders = true
        model.chooseFolder(tree)
        runCurrent()
        val settings = graph.settings.settings.value
        assertEquals(RecordingPlace.Folder, settings.recordingPlace)
        assertEquals(tree, settings.recordingFolder)
        assertEquals(Command.ChooseRecordingFolder(tree), graph.player.commands.last())
    }

    @Test
    fun aPhoneWithNoFolderPickerSaysSo() = runTest {
        val model = model()
        assertNotNull(model.state.value.settings)

        model.noFolderPicker()
        runCurrent()

        assertEquals(R.string.settings_no_file_picker, model.message)
    }
}

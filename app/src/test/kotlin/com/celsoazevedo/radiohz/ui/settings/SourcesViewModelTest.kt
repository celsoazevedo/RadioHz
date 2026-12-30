package com.celsoazevedo.radiohz.ui.settings

import androidx.lifecycle.SavedStateHandle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.SettingsRepository
import com.celsoazevedo.radiohz.data.model.IcecastStatus
import com.celsoazevedo.radiohz.data.model.IcecastUpdate
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import java.io.IOException
import java.time.Duration
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The Icecast directory's part of Settings › Sources (docs/features/settings-and-menu.md, Settings
 * › Sources), against the app graph's fakes (docs/testing.md, view models).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SourcesViewModelTest {
    private val graph = TestAppGraph()
    private val main = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(main)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun model(
        settings: SettingsRepository = graph.settings,
        savedState: SavedStateHandle = SavedStateHandle(),
    ) = SourcesViewModel(graph.ownStations, settings, graph.icecast, graph.alarms, savedState)

    /** docs/settings.md: off, Every 2 weeks, and Only on Wi-Fi off. */
    @Test
    fun theIcecastDirectoryIsOffByDefaultAndNothingUntilTheSettingsAreRead() = runTest {
        val model = model()
        assertNull(model.state.value.icecast)
        backgroundScope.launch { model.state.collect {} }
        runCurrent()

        assertEquals(
            IcecastChoice(on = false, update = IcecastUpdate.EveryTwoWeeks, wifiOnly = false),
            model.state.value.icecast,
        )
        assertEquals(IcecastStatus(), model.state.value.icecastStatus)
    }

    @Test
    fun eachIcecastChoiceIsWrittenAtOnce() = runTest {
        val model = model()
        backgroundScope.launch { model.state.collect {} }

        model.setIcecast(true)
        runCurrent()
        model.setIcecastUpdate(IcecastUpdate.EveryMonth)
        runCurrent()
        model.setIcecastWifiOnly(true)
        runCurrent()

        assertEquals(
            Settings(
                icecastDirectory = true,
                icecastUpdate = IcecastUpdate.EveryMonth,
                icecastWifiOnly = true,
            ),
            graph.settings.settings.value,
        )
        assertEquals(
            IcecastChoice(on = true, update = IcecastUpdate.EveryMonth, wifiOnly = true),
            model.state.value.icecast,
        )
    }

    /** docs/settings.md: Send play reports is on by default, and written at once. */
    @Test
    fun playReportsAreOnByDefaultAndSwitchedAtOnce() = runTest {
        val model = model()
        backgroundScope.launch { model.state.collect {} }
        runCurrent()
        assertTrue(model.state.value.playReports)

        model.setPlayReports(false)
        runCurrent()

        assertEquals(Settings(playReports = false), graph.settings.settings.value)
        assertFalse(model.state.value.playReports)
    }

    @Test
    fun aFailedWriteSaysTheChangeCouldNotBeMade() = runTest {
        val failing =
            object : SettingsRepository by graph.settings {
                override suspend fun update(transform: (Settings) -> Settings) = throw IOException()
            }
        val model = model(failing)
        backgroundScope.launch { model.state.collect {} }

        model.setIcecast(true)
        runCurrent()

        assertEquals(SourcesMessage.Text(R.string.change_failed), model.state.value.message)
    }

    @Test
    fun updateNowSaysHowItEndedAndTheTimeShows() = runTest {
        graph.settings.settings.value = Settings(icecastDirectory = true)
        val model = model()
        backgroundScope.launch { model.state.collect {} }

        model.updateIcecast()
        runCurrent()

        assertEquals(
            SourcesMessage.Text(R.string.sources_icecast_updated),
            model.state.value.message,
        )
        assertEquals(SampleData.NOW, model.state.value.icecastStatus.updatedAt)
        model.messageShown()
        graph.icecast.updates = false
        model.updateIcecast()
        runCurrent()
        assertEquals(
            SourcesMessage.Text(R.string.sources_icecast_update_failed),
            model.state.value.message,
        )
        assertEquals(2, graph.icecast.updatesNow)
    }

    /**
     * The user's update shows as running from the tap, before the repository says so, until it
     * ends; a second tap meanwhile does nothing, so one message says how it ended.
     */
    @Test
    fun theUsersUpdateRunsFromTheTapAndASecondTapIsIgnored() = runTest {
        graph.settings.settings.value = Settings(icecastDirectory = true)
        val held = CompletableDeferred<Unit>()
        graph.icecast.held = held
        val model = model()
        backgroundScope.launch { model.state.collect {} }

        model.updateIcecast()
        runCurrent()
        assertEquals(IcecastStatus(updating = true), model.state.value.icecastStatus)
        model.updateIcecast()
        runCurrent()
        assertEquals(1, graph.icecast.updatesNow)

        held.complete(Unit)
        runCurrent()
        assertEquals(IcecastStatus(updatedAt = SampleData.NOW), model.state.value.icecastStatus)
        assertEquals(
            SourcesMessage.Text(R.string.sources_icecast_updated),
            model.state.value.message,
        )
        model.updateIcecast()
        runCurrent()
        assertEquals(2, graph.icecast.updatesNow)
    }

    /** An update that fails ends as one that succeeds does: no longer running, and said. */
    @Test
    fun aFailedUpdateEndsAndSaysSo() = runTest {
        graph.settings.settings.value = Settings(icecastDirectory = true)
        graph.icecast.updates = false
        val model = model()
        backgroundScope.launch { model.state.collect {} }

        model.updateIcecast()
        runCurrent()

        assertEquals(IcecastStatus(), model.state.value.icecastStatus)
        assertEquals(
            SourcesMessage.Text(R.string.sources_icecast_update_failed),
            model.state.value.message,
        )
    }

    @Test
    fun anUpdateThatRunsShowsAsUpdating() = runTest {
        val model = model()
        backgroundScope.launch { model.state.collect {} }

        graph.icecast.status.value = IcecastStatus(updatedAt = null, updating = true)
        runCurrent()

        assertEquals(IcecastStatus(updating = true), model.state.value.icecastStatus)
    }

    // Update going once a list is stored.

    /** The list as the page opens: stored a day before the update the tests make. */
    private val stored = IcecastStatus(updatedAt = SampleData.NOW - Duration.ofDays(1))

    @Test
    fun updateGoesOnceTheUsersUpdateStoresAList() = runTest {
        graph.settings.settings.value = Settings(icecastDirectory = true)
        graph.icecast.status.value = stored
        val held = CompletableDeferred<Unit>()
        graph.icecast.held = held
        val model = model()
        backgroundScope.launch { model.state.collect {} }
        runCurrent()
        assertFalse(model.state.value.icecastUpdated)

        model.updateIcecast()
        runCurrent()
        assertFalse(model.state.value.icecastUpdated)

        held.complete(Unit)
        runCurrent()
        assertTrue(model.state.value.icecastUpdated)
        assertEquals(SampleData.NOW, model.state.value.icecastStatus.updatedAt)
    }

    @Test
    fun updateStaysAfterAFailedUpdate() = runTest {
        graph.settings.settings.value = Settings(icecastDirectory = true)
        graph.icecast.status.value = stored
        graph.icecast.updates = false
        val model = model()
        backgroundScope.launch { model.state.collect {} }

        model.updateIcecast()
        runCurrent()

        assertFalse(model.state.value.icecastUpdated)
        assertEquals(
            SourcesMessage.Text(R.string.sources_icecast_update_failed),
            model.state.value.message,
        )
    }

    /** The app's own update, while the page shows: Update goes once it has stored the list. */
    @Test
    fun updateGoesOnceTheAppsUpdateStoresAList() = runTest {
        graph.icecast.status.value = stored
        val model = model()
        backgroundScope.launch { model.state.collect {} }
        runCurrent()

        graph.icecast.status.value = stored.copy(updating = true)
        runCurrent()
        assertFalse(model.state.value.icecastUpdated)
        graph.icecast.status.value = IcecastStatus(updatedAt = SampleData.NOW)
        runCurrent()

        assertTrue(model.state.value.icecastUpdated)
    }

    /** The app's own update failing changes nothing: the list keeps its time. */
    @Test
    fun updateStaysAfterTheAppsUpdateFails() = runTest {
        graph.icecast.status.value = stored
        val model = model()
        backgroundScope.launch { model.state.collect {} }
        runCurrent()

        graph.icecast.status.value = stored.copy(updating = true)
        runCurrent()
        graph.icecast.status.value = stored
        runCurrent()

        assertFalse(model.state.value.icecastUpdated)
    }

    /**
     * Update stays gone while the page is open: through a rotation, which keeps the view model, and
     * through Android ending the app in the background, which makes the view model again from the
     * page's saved state.
     */
    @Test
    fun updateStaysGoneWhileThePageIsOpen() = runTest {
        graph.settings.settings.value = Settings(icecastDirectory = true)
        graph.icecast.status.value = stored
        val savedState = SavedStateHandle()
        val model = model(savedState = savedState)
        val shown = backgroundScope.launch { model.state.collect {} }
        runCurrent()
        model.updateIcecast()
        runCurrent()
        assertTrue(model.state.value.icecastUpdated)

        shown.cancel()
        backgroundScope.launch { model.state.collect {} }
        runCurrent()
        assertTrue(model.state.value.icecastUpdated)

        val restored = model(savedState = savedState)
        backgroundScope.launch { restored.state.collect {} }
        runCurrent()
        assertTrue(restored.state.value.icecastUpdated)
    }

    /** Opening the page again, with a new view model and saved state, shows Update again. */
    @Test
    fun updateIsBackWhenThePageOpensAgain() = runTest {
        graph.settings.settings.value = Settings(icecastDirectory = true)
        graph.icecast.status.value = stored
        val model = model()
        backgroundScope.launch { model.state.collect {} }
        runCurrent()
        model.updateIcecast()
        runCurrent()
        assertTrue(model.state.value.icecastUpdated)

        val again = model()
        backgroundScope.launch { again.state.collect {} }
        runCurrent()

        assertFalse(again.state.value.icecastUpdated)
        assertEquals(SampleData.NOW, again.state.value.icecastStatus.updatedAt)
    }

    /**
     * The switch going off deletes the list and its time, which brings Update back, so that an
     * update that then fails leaves it to try again; one that stores a list takes it away.
     */
    @Test
    fun aListDeletedBringsUpdateBack() = runTest {
        graph.settings.settings.value = Settings(icecastDirectory = true)
        graph.icecast.status.value = stored
        val model = model()
        backgroundScope.launch { model.state.collect {} }
        runCurrent()
        model.updateIcecast()
        runCurrent()
        assertTrue(model.state.value.icecastUpdated)

        graph.icecast.status.value = IcecastStatus()
        runCurrent()
        assertFalse(model.state.value.icecastUpdated)

        graph.icecast.status.value = IcecastStatus(updatedAt = SampleData.NOW)
        runCurrent()
        assertTrue(model.state.value.icecastUpdated)
    }
}

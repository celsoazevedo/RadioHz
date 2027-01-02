package com.celsoazevedo.radiohz.ui.settings

import android.graphics.ImageDecoder
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.OwnStationRepository
import com.celsoazevedo.radiohz.data.image.TestImages
import com.celsoazevedo.radiohz.data.model.FavouritesSort
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.playback.StreamCheck
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.SnapshotWrites
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.throughAParcel
import java.nio.ByteBuffer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The logic of the form of a station the user adds or edits (docs/features/settings-and-menu.md,
 * add a station), against the app graph's fakes.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class StationFormViewModelTest {
    @get:Rule val snapshotWrites = SnapshotWrites()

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

    private fun TestScope.form(
        stationId: String? = null,
        saved: SavedStateHandle = SavedStateHandle(),
        ownStations: OwnStationRepository = graph.ownStations,
        streamCheck: StreamCheck = graph.streamCheck,
    ): StationFormViewModel {
        val model = StationFormViewModel(stationId, ownStations, streamCheck, saved)
        backgroundScope.launch { model.state.collect {} }
        runCurrent()
        return model
    }

    private fun TestScope.fill(model: StationFormViewModel) {
        model.name.setTextAndPlaceCursorAtEnd("Harbour Jazz")
        model.streamAddress.setTextAndPlaceCursorAtEnd("https://jazz.example/live")
        runCurrent()
    }

    @Test
    fun aStationIsTriedThenAddedToTheFavourites() = runTest {
        val model = form()
        fill(model)
        model.website.setTextAndPlaceCursorAtEnd("https://jazz.example")
        model.useLogoAddress("https://jazz.example/logo.png")

        model.save()
        runCurrent()

        assertEquals(listOf("https://jazz.example/live"), graph.checkedStreams)
        assertEquals(FormStep.Saved("Harbour Jazz", added = true), model.state.value.step)
        val station = graph.ownStations.stations.first().single()
        assertEquals("Harbour Jazz", station.name)
        assertEquals("https://jazz.example/live", station.url)
        assertEquals("https://jazz.example/", station.homepage)
        assertEquals("https://jazz.example/logo.png", station.favicon)
        assertEquals(StationSource.Own, station.source)
        assertEquals(
            listOf(station.id),
            graph.favourites.favourites(FavouritesSort.YourOrder).first().map { it.station.id },
        )
    }

    @Test
    fun theRequiredFieldsAndTheAddressesAreChecked() = runTest {
        val model = form()
        model.name.setTextAndPlaceCursorAtEnd("   ")
        model.streamAddress.setTextAndPlaceCursorAtEnd("jazz.example/live")
        model.website.setTextAndPlaceCursorAtEnd("ftp://jazz.example")
        runCurrent()

        model.save()
        runCurrent()

        assertEquals(
            setOf(
                FormField.Name,
                FormField.StreamAddress,
                FormField.Website,
            ),
            model.state.value.wrong,
        )
        assertEquals(FormStep.Editing, model.state.value.step)
        assertEquals(emptyList<String>(), graph.checkedStreams)

        model.name.setTextAndPlaceCursorAtEnd("A")
        runCurrent()
        assertEquals(emptySet<FormField>(), model.state.value.wrong)
    }

    @Test
    fun anAddressThatDoesNotPlayIsAskedAboutAndSavedAnyway() = runTest {
        graph.playable["https://jazz.example/live"] = false
        val model = form()
        fill(model)

        model.save()
        runCurrent()
        assertEquals(FormStep.Unplayable, model.state.value.step)
        assertEquals(emptyList<Any>(), graph.ownStations.stations.first())

        model.saveAnyway()
        runCurrent()
        assertEquals(FormStep.Saved("Harbour Jazz", added = true), model.state.value.step)
        assertEquals(1, graph.ownStations.stations.first().size)
    }

    /** Back while the address is tried leaves the form as Cancel would: nothing is saved. */
    @Test
    fun leavingWhileTheAddressIsTriedSavesNothing() = runTest {
        val hold = CompletableDeferred<Boolean>()
        val model = form(streamCheck = { hold.await() })
        fill(model)
        model.save()
        runCurrent()
        assertEquals(FormStep.Checking, model.state.value.step)

        leave(model)
        hold.complete(true)
        runCurrent()

        assertEquals(emptyList<Any>(), graph.ownStations.stations.first())
    }

    /** Once the address has played, the station is saved, also when the page is left meanwhile. */
    @Test
    fun leavingWhileTheStationIsStoredStillSavesIt() = runTest {
        val hold = CompletableDeferred<Unit>()
        val slow =
            object : OwnStationRepository by graph.ownStations {
                override suspend fun add(
                    name: String,
                    streamAddress: String,
                    logo: String,
                    website: String,
                ): String {
                    hold.await()
                    return graph.ownStations.add(name, streamAddress, logo, website)
                }
            }
        val model = form(ownStations = slow)
        fill(model)
        model.save()
        runCurrent()

        leave(model)
        hold.complete(Unit)
        runCurrent()

        assertEquals("Harbour Jazz", graph.ownStations.stations.first().single().name)
    }

    /** Saved stations that cannot be compared with fail the save, and the form stays as it was. */
    @Test
    fun aSaveWhoseStationsCannotBeReadSaysSo() = runTest {
        val model = form()
        fill(model)
        graph.ownStations.unreadable = true

        model.save()
        runCurrent()

        assertEquals(FormStep.Editing, model.state.value.step)
        assertEquals(R.string.change_failed, model.state.value.message)
        assertEquals(emptyList<String>(), graph.checkedStreams)
    }

    @Test
    fun editAfterAQuestionGoesBackToTheFormAsItWas() = runTest {
        graph.playable["https://jazz.example/live"] = false
        val model = form()
        fill(model)
        model.save()
        runCurrent()

        model.edit()
        runCurrent()

        assertEquals(FormStep.Editing, model.state.value.step)
        assertEquals("Harbour Jazz", model.state.value.name)
        assertEquals(emptyList<Any>(), graph.ownStations.stations.first())
    }

    @Test
    fun anAddressAFavouritePlaysFromIsPointedOut() = runTest {
        val favourite = SampleData.favourites.first().station
        graph.favourites.put(listOf(SampleData.favourites.first()))
        val model = form()
        model.name.setTextAndPlaceCursorAtEnd("Mine")
        model.streamAddress.setTextAndPlaceCursorAtEnd(favourite.url)
        runCurrent()

        model.save()
        runCurrent()
        assertEquals(
            FormStep.SameAddress(SampleData.favourites.first().station.name),
            model.state.value.step,
        )
        assertEquals(emptyList<String>(), graph.checkedStreams)

        model.saveAnyway()
        runCurrent()
        assertEquals(listOf(favourite.url), graph.checkedStreams)
        assertTrue(model.state.value.step is FormStep.Saved)
    }

    /**
     * docs/data.md, damage to each store: a station to edit that cannot be read, as in a damaged
     * database, is the form's error state, not a failure that ends the app; Retry reads it again.
     */
    @Test
    fun aStationThatCannotBeReadIsAnErrorWithRetry() = runTest {
        val id = graph.ownStations.add("Harbour Jazz", "https://jazz.example/live", "", "")
        graph.ownStations.unreadable = true
        val model = form(stationId = id)

        assertTrue(model.state.value.unread)
        assertFalse(model.state.value.loaded)

        graph.ownStations.unreadable = false
        model.retry()
        runCurrent()

        assertFalse(model.state.value.unread)
        assertEquals("Harbour Jazz", model.state.value.name)
    }

    @Test
    fun editingLoadsTheStationAndChangesItWithoutPointingAtItself() = runTest {
        val id =
            graph.ownStations.add(
                "Harbour Jazz",
                "https://jazz.example/live",
                "https://jazz.example/logo.png",
                "",
            )
        val model = form(stationId = id)
        assertEquals("Harbour Jazz", model.state.value.name)
        assertEquals("https://jazz.example/logo.png", model.state.value.logoAddress)

        model.name.setTextAndPlaceCursorAtEnd("Harbour Jazz FM")
        runCurrent()
        model.save()
        runCurrent()

        assertEquals(FormStep.Saved("Harbour Jazz FM", added = false), model.state.value.step)
        assertEquals("Harbour Jazz FM", graph.ownStations.stations.first().single().name)
    }

    @Test
    fun anImageFromTheDeviceReplacesTheLogoAddressAndAnAddressReplacesTheImage() = runTest {
        val model = form()
        fill(model)
        model.useLogoAddress("https://jazz.example/logo.png")

        model.useImage(image())
        runCurrent()
        val image = checkNotNull(model.state.value.image)
        assertEquals("", model.state.value.logoAddress)

        model.save()
        runCurrent()
        assertEquals(image, graph.ownStations.stations.first().single().favicon)

        val other = form()
        other.useImage(image())
        runCurrent()
        other.useLogoAddress("https://jazz.example/logo.png")
        runCurrent()
        assertNull(other.state.value.image)
        assertEquals("https://jazz.example/logo.png", other.state.value.logoAddress)
    }

    @Test
    fun removeLogoRemovesAnImageOrAnAddress() = runTest {
        val model = form()
        model.useImage(image())
        runCurrent()

        model.removeLogo()
        runCurrent()
        assertNull(model.state.value.image)

        model.useLogoAddress("https://jazz.example/logo.png")
        model.removeLogo()
        runCurrent()
        assertEquals("", model.state.value.logoAddress)
    }

    @Test
    fun anImageThatCannotBeUsedSaysSo() = runTest {
        graph.ownStations.logoFails = true
        val model = form()

        model.useImage(image())
        runCurrent()

        assertNull(model.state.value.image)
        assertEquals(R.string.station_form_image_failed, model.state.value.message)
    }

    /** The fields and the logo come back after Android ended the app in the background. */
    @Test
    fun theFieldsAreKeptInTheSavedState() = runTest {
        val saved = SavedStateHandle()
        val model = form(saved = saved)
        fill(model)
        model.useImage(image())
        runCurrent()
        val image = model.state.value.image

        val restored = form(saved = throughAParcel(saved))

        assertEquals("Harbour Jazz", restored.state.value.name)
        assertEquals("https://jazz.example/live", restored.state.value.streamAddress)
        assertEquals(image, restored.state.value.image)
    }

    /** Ends [model], as leaving its page does. */
    private fun leave(model: StationFormViewModel) {
        ViewModelStore().apply { put("page", model) }.clear()
    }

    private fun image() = ImageDecoder.createSource(ByteBuffer.wrap(TestImages.png(8, 8)))
}

package com.celsoazevedo.radiohz.ui.settings

import android.database.sqlite.SQLiteDatabaseCorruptException
import android.graphics.ImageDecoder
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.StationEditRepository
import com.celsoazevedo.radiohz.data.image.TestImages
import com.celsoazevedo.radiohz.data.model.EditedStation
import com.celsoazevedo.radiohz.data.model.StationEdit
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.SnapshotWrites
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.throughAParcel
import java.io.IOException
import java.nio.ByteBuffer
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The logic of the Edit station page (docs/features/settings-and-menu.md, edit station), against
 * the app graph's fakes.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class StationEditViewModelTest {
    @get:Rule val snapshotWrites = SnapshotWrites()

    private val graph = TestAppGraph()
    private val main = StandardTestDispatcher()

    /** A station from Radio Browser with no logo, as the design's. */
    private val riverside =
        SampleData.meadowTalk.copy(
            name = "Riverside FM 96.4 - Best Hits!",
            homepage = "https://riverside.example/",
        )

    @Before
    fun setUp() {
        Dispatchers.setMain(main)
        graph.stations.put(riverside)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.page(
        stationId: String = riverside.id,
        saved: SavedStateHandle = SavedStateHandle(),
        edits: StationEditRepository = graph.stationEdits,
    ): StationEditViewModel {
        val model = StationEditViewModel(stationId, edits, graph.ownStations, saved)
        backgroundScope.launch { model.state.collect {} }
        runCurrent()
        return model
    }

    private fun edit() = graph.stationEdits.edits.value[riverside.id]

    @Test
    fun theFieldsStartAsTheStationShowsWithNothingDiffering() = runTest {
        val model = page()

        val state = model.state.value
        assertTrue(state.loaded)
        assertEquals("Riverside FM 96.4 - Best Hits!", state.name)
        assertEquals("https://riverside.example/", state.website)
        assertEquals("", state.logoAddress)
        assertNull(state.image)
        assertFalse(state.nameDiffers)
        assertFalse(state.logoDiffers)
        assertFalse(state.websiteDiffers)
        assertFalse(state.edited)
    }

    @Test
    fun anEditedStationStartsWithItsEditAndTheSourcesValues() = runTest {
        graph.stationEdits.put(
            StationEdit(riverside.id, name = "Riverside", favicon = "https://r.example/logo.png"),
        )
        val model = page()

        val state = model.state.value
        assertEquals("Riverside", state.name)
        assertEquals("https://r.example/logo.png", state.logoAddress)
        assertEquals(riverside, state.original)
        assertTrue(state.edited)
        assertTrue(state.nameDiffers)
        assertTrue(state.logoDiffers)
        assertFalse(state.websiteDiffers)
    }

    /**
     * A field differs from the source's as it is typed: not when it is the source's once cleaned or
     * made canonical, nor an empty name, which Save leaves as the source's.
     */
    @Test
    fun whatDiffersFollowsTheFields() = runTest {
        val model = page()

        model.name.setTextAndPlaceCursorAtEnd("Riverside")
        model.website.setTextAndPlaceCursorAtEnd("https://other.example")
        runCurrent()
        assertTrue(model.state.value.nameDiffers)
        assertTrue(model.state.value.websiteDiffers)

        model.name.setTextAndPlaceCursorAtEnd("  Riverside FM 96.4 - Best Hits!  ")
        model.website.setTextAndPlaceCursorAtEnd("HTTPS://Riverside.example")
        runCurrent()
        assertFalse(model.state.value.nameDiffers)
        assertFalse(model.state.value.websiteDiffers)

        model.name.setTextAndPlaceCursorAtEnd("")
        model.website.setTextAndPlaceCursorAtEnd("")
        runCurrent()
        assertFalse(model.state.value.nameDiffers)
        assertTrue(model.state.value.websiteDiffers)

        model.useLogoAddress("https://r.example/logo.png")
        runCurrent()
        assertTrue(model.state.value.logoDiffers)
    }

    @Test
    fun eachResetPutsTheSourcesValueBack() = runTest {
        graph.stationEdits.put(
            StationEdit(
                riverside.id,
                name = "Riverside",
                favicon = "https://r.example/logo.png",
                homepage = "",
            ),
        )
        val model = page()

        model.useSourceName()
        model.useSourceWebsite()
        model.useSourceLogo()
        runCurrent()

        val state = model.state.value
        assertEquals(riverside.name, state.name)
        assertEquals(riverside.homepage, state.website)
        assertEquals("", state.logoAddress)
        assertFalse(state.nameDiffers || state.logoDiffers || state.websiteDiffers)
        // Nothing is stored until Save.
        assertEquals("Riverside", edit()?.name)
    }

    @Test
    fun saveStoresTheEditAndCloses() = runTest {
        val model = page()
        model.name.setTextAndPlaceCursorAtEnd("Riverside")
        model.useImage(image())
        runCurrent()
        val image = checkNotNull(model.state.value.image)
        assertTrue(model.state.value.logoDiffers)

        model.save()
        runCurrent()

        assertEquals(StationEdit(riverside.id, name = "Riverside", favicon = image), edit())
        assertEquals(FormStep.Saved("Riverside", added = false), model.state.value.step)
    }

    /** An empty name is the source's: Save keeps it, without complaining. */
    @Test
    fun anEmptyNameIsSavedAsTheSources() = runTest {
        graph.stationEdits.put(StationEdit(riverside.id, name = "Riverside"))
        val model = page()
        model.name.setTextAndPlaceCursorAtEnd("")
        runCurrent()

        model.save()
        runCurrent()

        assertNull(edit())
        assertEquals(FormStep.Saved(riverside.name, added = false), model.state.value.step)
    }

    @Test
    fun aWebsiteThatIsNotAnAddressSaysSoAndIsNotSaved() = runTest {
        val model = page()
        model.website.setTextAndPlaceCursorAtEnd("riverside.example")
        runCurrent()

        model.save()
        runCurrent()

        assertTrue(model.state.value.websiteWrong)
        assertEquals(FormStep.Editing, model.state.value.step)
        assertNull(edit())

        model.website.setTextAndPlaceCursorAtEnd("https://riverside.example/new")
        runCurrent()
        assertFalse(model.state.value.websiteWrong)
    }

    @Test
    fun anEmptyWebsiteIsSavedAsNone() = runTest {
        val model = page()
        model.website.setTextAndPlaceCursorAtEnd("")
        runCurrent()

        model.save()
        runCurrent()

        assertEquals(StationEdit(riverside.id, homepage = ""), edit())
    }

    @Test
    fun aSaveThatFailsSaysSoAndStays() = runTest {
        val failing =
            object : StationEditRepository by graph.stationEdits {
                override suspend fun save(
                    stationId: String,
                    name: String,
                    logo: String,
                    website: String,
                ) = throw IOException()
            }
        val model = page(edits = failing)
        model.name.setTextAndPlaceCursorAtEnd("Riverside")
        runCurrent()

        model.save()
        runCurrent()

        assertEquals(R.string.change_failed, model.state.value.message)
        assertEquals(FormStep.Editing, model.state.value.step)
        assertEquals("Riverside", model.state.value.name)
    }

    /**
     * Use Radio Browser's details removes every edit at once and puts the source's values in the
     * fields; Undo puts the edit back, and the fields as they were.
     */
    @Test
    fun useTheSourcesDetailsRemovesEveryEditAndUndoPutsThemBack() = runTest {
        val stored = StationEdit(riverside.id, name = "Riverside", homepage = "")
        graph.stationEdits.put(stored)
        val model = page()
        model.useImage(image())
        runCurrent()
        val image = model.state.value.image

        model.useSourceDetails()
        runCurrent()

        assertNull(edit())
        var state = model.state.value
        assertEquals(stored, state.removed)
        assertFalse(state.edited)
        assertEquals(riverside.name, state.name)
        assertEquals(riverside.homepage, state.website)
        assertNull(state.image)
        assertEquals(FormStep.Editing, state.step)

        model.undo(stored)
        model.removedShown(stored)
        runCurrent()

        assertEquals(stored, edit())
        state = model.state.value
        assertTrue(state.edited)
        assertNull(state.removed)
        assertEquals("Riverside", state.name)
        assertEquals("", state.website)
        assertEquals(image, state.image)
    }

    /** A double tap on Use Radio Browser's details removes the edit once, and keeps its Undo. */
    @Test
    fun aSecondUseOfTheSourcesDetailsKeepsTheFirstsUndo() = runTest {
        val stored = StationEdit(riverside.id, name = "Riverside", homepage = "")
        graph.stationEdits.put(stored)
        val model = page()

        model.useSourceDetails()
        model.useSourceDetails()
        runCurrent()

        assertNull(edit())
        assertEquals(stored, model.state.value.removed)

        // A tap after the first has finished, before the page hides the button, finds no edit.
        model.useSourceDetails()
        runCurrent()

        assertEquals(stored, model.state.value.removed)
        model.undo(stored)
        runCurrent()
        assertEquals(stored, edit())
    }

    @Test
    fun anImageThatCannotBeUsedSaysSo() = runTest {
        graph.ownStations.logoFails = true
        val model = page()

        model.useImage(image())
        runCurrent()

        assertNull(model.state.value.image)
        assertEquals(R.string.station_form_image_failed, model.state.value.message)
    }

    /** The fields come back after Android ended the app in the background. */
    @Test
    fun theFieldsAreKeptInTheSavedState() = runTest {
        val saved = SavedStateHandle()
        val model = page(saved = saved)
        model.name.setTextAndPlaceCursorAtEnd("Riverside")
        model.useImage(image())
        runCurrent()
        val image = model.state.value.image

        val restored = page(saved = throughAParcel(saved))

        assertEquals("Riverside", restored.state.value.name)
        assertEquals(image, restored.state.value.image)
        assertTrue(restored.state.value.nameDiffers)
    }

    /**
     * docs/data.md, damage to each store: a station that cannot be read is the error state, not a
     * failure that ends the app; Retry reads it again.
     */
    @Test
    fun aStationThatCannotBeReadIsAnErrorWithRetry() = runTest {
        var unreadable = true
        val edits =
            object : StationEditRepository by graph.stationEdits {
                override fun station(stationId: String): Flow<EditedStation?> =
                    if (unreadable) flow { throw SQLiteDatabaseCorruptException() }
                    else graph.stationEdits.station(stationId)
            }
        val model = page(edits = edits)

        assertTrue(model.state.value.unread)
        assertFalse(model.state.value.loaded)

        unreadable = false
        model.retry()
        runCurrent()

        assertFalse(model.state.value.unread)
        assertEquals(riverside.name, model.state.value.name)
    }

    /** A station the phone does not have, or one the user added, is not read either. */
    @Test
    fun aStationNotStoredOrAddedByTheUserIsNotRead() = runTest {
        graph.stations.put(
            SampleData.harbourJazz.copy(id = "own", source = StationSource.Own),
        )

        assertTrue(page(stationId = "missing").state.value.unread)
        assertTrue(page(stationId = "own").state.value.unread)
    }

    private fun image() = ImageDecoder.createSource(ByteBuffer.wrap(TestImages.png(8, 8)))
}

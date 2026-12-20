package com.celsoazevedo.radiohz.ui.player

import android.app.Application
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.assertAccessible
import com.celsoazevedo.radiohz.testing.screenReaderStops
import com.celsoazevedo.radiohz.ui.components.clipboardText
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * A station's details page (docs/features/player.md, station details): its groups and fields, the
 * fields of radio-browser's record coming as it arrives, a saved station's two groups, copying,
 * View on Radio Browser and Back. The clock is at [SampleData.NOW] in UTC.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
class StationDetailsScreenTest {
    @get:Rule val compose = createComposeRule()

    private val graph = TestAppGraph().withSampleData()
    private val navigator = RecordingNavigator()
    private val station = SampleData.harbourJazz

    private fun show(stationId: String = station.id) =
        compose.showStationDetails(graph, stationId, navigator)

    /** The row of the field named [name], with its [value], scrolled into view. */
    private fun field(name: String, value: String) =
        compose.onNode(hasText(name) and hasText(value)).also {
            compose.onNode(hasScrollAction()).performScrollToNode(hasText(name) and hasText(value))
        }

    @Test
    fun theStoredFieldsShowUnderTheStationsName() {
        show()

        compose
            .onNode(
                hasText("Harbour Jazz") and
                    SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading),
            )
            .assertIsDisplayed()
        field("Name", "Harbour Jazz").assertIsDisplayed()
        field("Logo address", "https://logos.example/harbour-jazz.png").assertIsDisplayed()
        field("Website", "https://stations.example/0001").assertIsDisplayed()
        field("Tags", "jazz, swing, bebop").assertIsDisplayed()
        field("Country", "United Kingdom").assertIsDisplayed()
        field("Region", "Bristol").assertIsDisplayed()
        field("Stream address", "https://streams.example/0001").assertIsDisplayed()
        field("Resolved address", "https://streams.example/0001/live").assertIsDisplayed()
        field("Format", "MP3").assertIsDisplayed()
        field("Bitrate", "128 kbps").assertIsDisplayed()
        field("HLS", "No").assertIsDisplayed()
        field("Station ID", station.id).assertIsDisplayed()
        compose.onNodeWithText("View on Radio Browser").performScrollTo().assertIsDisplayed()
        compose.assertAccessible()
    }

    /**
     * The groups are headed Station, Stream and Radio Browser, in that order, as headings. On a
     * window tall enough for every row, as a row scrolled out of sight is read by where it is
     * clipped.
     */
    @Test
    @Config(qualifiers = "+h1400dp")
    fun theFieldsAreInThreeGroups() {
        show()

        val stops = compose.screenReaderStops()
        val headings =
            listOf("Station", "Stream", "Radio Browser").map { stops.indexOf("$it [heading]") }
        assertTrue(stops.joinToString("\n"), headings.none { it < 0 })
        assertEquals(headings.sorted(), headings)
        assertTrue(stops.indexOf("Name, Harbour Jazz") in headings[0]..headings[1])
        assertTrue(stops.indexOf("Format, MP3") in headings[1]..headings[2])
        assertTrue(stops.indexOf("Station ID, ${station.id}") > headings[2])
    }

    /** Radio-browser's record comes after the stored fields, and its fields take their rows. */
    @Test
    fun theRecordsFieldsComeAsItArrives() {
        graph.stations.details[station.id] = SampleData.harbourJazzDetails
        val arrive = CompletableDeferred<Unit>()
        graph.stations.detailsArrive = arrive
        show()

        compose.onNodeWithText("Votes").assertDoesNotExist()
        compose.onNodeWithText("Languages").assertDoesNotExist()
        field("Name", "Harbour Jazz").assertIsDisplayed()

        arrive.complete(Unit)
        compose.waitForIdle()

        field("Languages", "english").assertIsDisplayed()
        field("Votes", "1,250").assertIsDisplayed()
        field("Clicks", "318").assertIsDisplayed()
        field("Last check", "Today, 15:30").assertIsDisplayed()
        field("Last check passed", "Yes").assertIsDisplayed()
        field("Last passed check", "Today, 15:30").assertIsDisplayed()
        field("Last changed", "Tue 27 Oct, 18:30").assertIsDisplayed()
        field("Latitude", "51.4545").assertIsDisplayed()
        field("Longitude", "-2.5879").assertIsDisplayed()
        compose.assertAccessible()
    }

    /** Offline, or when the request fails, the stored fields show alone and nothing is said. */
    @Test
    fun withNoRecordTheStoredFieldsShowAlone() {
        show()

        field("Station ID", station.id).assertIsDisplayed()
        listOf("Languages", "Votes", "Clicks", "Last check", "Latitude").forEach {
            compose.onNodeWithText(it).assertDoesNotExist()
        }
    }

    /** A saved station has no Radio Browser group and no link there; nothing is asked for it. */
    @Test
    fun aSavedStationShowsItsStationAndStreamAlone() {
        val own = station.copy(source = StationSource.Own)
        graph.stations.put(own)
        show()

        field("Stream address", "https://streams.example/0001").assertIsDisplayed()
        compose.onNodeWithText("Radio Browser").assertDoesNotExist()
        compose.onNodeWithText("Station ID").assertDoesNotExist()
        compose.onNodeWithText("View on Radio Browser").assertDoesNotExist()
        compose.assertAccessible()
    }

    /** A field with no value is left out: Meadow Talk has no logo and no region. */
    @Test
    fun aFieldWithNoValueIsLeftOut() {
        show(SampleData.meadowTalk.id)

        field("Country", "Ireland").assertIsDisplayed()
        compose.onNodeWithText("Logo address").assertDoesNotExist()
        compose.onNodeWithText("Region").assertDoesNotExist()
    }

    @Test
    fun beforeTheStationIsReadThePageIsHeadedStationDetails() {
        show("0a1b2c3d-0000-4000-8000-00000000ffff")

        compose.onNodeWithText("Station details").assertIsDisplayed()
        compose.onNodeWithText("Name").assertDoesNotExist()
    }

    @Test
    fun eachCopyButtonCopiesItsFieldsValue() {
        show()

        compose.onNodeWithContentDescription("Copy Stream address").performClick()
        compose.waitForIdle()

        assertEquals("https://streams.example/0001", clipboardText())
        compose.onNodeWithContentDescription("Copy Tags").performClick()
        compose.waitForIdle()
        assertEquals("jazz, swing, bebop", clipboardText())
    }

    /** Each row reads its name and value as one item, then its copy button. */
    @Test
    fun eachRowReadsAsOneItemThenItsButton() {
        show()

        val stops = compose.screenReaderStops()
        val row = stops.indexOf("Stream address, https://streams.example/0001")
        assertTrue(stops.joinToString("\n"), row >= 0)
        assertEquals("Copy Stream address [button] {click}", stops[row + 1])
    }

    /** View on Radio Browser comes first on the page, above the Station group. */
    @Test
    fun viewOnRadioBrowserComesBeforeTheFields() {
        show()

        val link = compose.onNodeWithText("View on Radio Browser").fetchSemanticsNode()
        val station = compose.onNodeWithText("Station").fetchSemanticsNode()
        assertTrue(link.positionInRoot.y < station.positionInRoot.y)
    }

    @Test
    fun viewOnRadioBrowserOpensTheStationsPageThere() {
        show()

        compose.onNodeWithText("View on Radio Browser").performScrollTo().performClick()

        val started =
            shadowOf(ApplicationProvider.getApplicationContext<Application>()).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals("https://www.radio-browser.info/history/${station.id}", started.dataString)
    }

    @Test
    fun backReturnsToNowPlaying() {
        show()

        compose.onNodeWithContentDescription("Back").performClick()

        assertEquals(listOf(RecordingNavigator.BACK), navigator.calls)
    }

    @Test
    @Config(fontScale = 2f)
    fun atLargeTextEveryValueShowsWhole() {
        graph.stations.details[station.id] = SampleData.harbourJazzDetails
        show()

        field("Resolved address", "https://streams.example/0001/live").assertIsDisplayed()
        compose.assertAccessible()
    }
}

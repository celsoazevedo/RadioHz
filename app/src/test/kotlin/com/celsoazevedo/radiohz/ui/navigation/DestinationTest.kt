package com.celsoazevedo.radiohz.ui.navigation

import android.os.Parcel
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.serialization.NavBackStackSerializer
import androidx.navigation3.runtime.serialization.NavKeySerializer
import androidx.savedstate.serialization.decodeFromSavedState
import androidx.savedstate.serialization.encodeToSavedState
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.Language
import com.celsoazevedo.radiohz.data.model.ListKey
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.ui.appEntries
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The navigation keys are a frozen contract: each is saved with the back stack and has a screen.
 */
@RunWith(AndroidJUnit4::class)
class DestinationTest {
    /**
     * Saves a back stack holding every destination the way rememberNavBackStack does on Android
     * (NavBackStackSerializer over NavKeySerializer), through a parcel as when the process dies,
     * and reads it back.
     */
    @Test
    fun everyDestinationSurvivesBeingSavedAndRestored() {
        val serializer = NavBackStackSerializer(elementSerializer = NavKeySerializer<NavKey>())
        val saved = encodeToSavedState(serializer, NavBackStack<NavKey>(*SAMPLES.toTypedArray()))

        val parcel = Parcel.obtain()
        val restored =
            try {
                parcel.writeBundle(saved)
                parcel.setDataPosition(0)
                checkNotNull(parcel.readBundle(javaClass.classLoader))
            } finally {
                parcel.recycle()
            }

        assertEquals(SAMPLES, decodeFromSavedState(serializer, restored).toList())
    }

    /**
     * Each destination is registered once (building the entries throws on a second registration)
     * and has an entry (asking for a key without one throws "Unknown screen").
     */
    @Test
    fun everyDestinationHasAnEntry() {
        val entries = appEntries(TestAppGraph(), RecordingNavigator())

        SAMPLES.forEach { key -> assertNotNull(entries(key)) }
    }

    /** Adding a destination fails here until a sample of it is added to SAMPLES. */
    @Test
    fun samplesCoverEveryDestination() {
        val destinations =
            Destination::class
                .java
                .declaredClasses
                .filter { Destination::class.java.isAssignableFrom(it) }
                .toSet()

        assertEquals(destinations, SAMPLES.map { it.javaClass }.toSet())
    }

    /** docs/architecture.md, navigation: search results are part of the Stations page. */
    @Test
    fun searchResultsAreNotADestination() {
        val search = ListKey.Search(text = "kexp", language = Language("en", "english"))

        assertThrows(IllegalArgumentException::class.java) { Destination.StationList(search) }
    }

    /** A saved back stack holding a search key cannot be restored either. */
    @Test
    fun aSavedSearchDestinationCannotBeRestored() {
        val saved =
            """{"type":"${Destination.StationList::class.qualifiedName}","list":""" +
                """{"type":"${ListKey.Search::class.qualifiedName}","tag":"jazz"}}"""

        val failure = runCatching { Json.decodeFromString<Destination>(saved) }.exceptionOrNull()

        assertTrue("Restored a search destination", failure is IllegalArgumentException)
    }

    private companion object {
        /** One of each destination, with every argument set where it has one. */
        val SAMPLES: List<Destination> =
            listOf(
                Destination.Stations,
                Destination.Genres,
                Destination.Countries,
                Destination.StationList(ListKey.PopularInCountry(Country("PT"))),
                Destination.StationList(ListKey.PopularWorldwide),
                Destination.StationList(ListKey.PopularInLanguage(Language("pt", "portuguese"))),
                Destination.StationList(ListKey.MostVoted),
                Destination.StationList(ListKey.NewStations),
                Destination.StationList(ListKey.Genre("jazz")),
                Destination.YourStations,
                Destination.Favourites,
                Destination.History(),
                Destination.History(HistoryTab.Tracks, stationId = "960e57c5"),
                Destination.Session(sessionId = 42),
                Destination.RecordingDetails(recordingId = 7),
                Destination.NowPlaying,
                Destination.StationDetails("960e57c5-0601-11e8-ae97-52543be04c81"),
                Destination.Alarms,
                Destination.AlarmForm(),
                Destination.AlarmForm(alarmId = 3),
                Destination.AlarmForm(stationId = "960e57c5-0601-11e8-ae97-52543be04c81"),
                Destination.AlarmStation("960e57c5-0601-11e8-ae97-52543be04c81"),
                Destination.Settings,
                Destination.Appearance,
                Destination.Language,
                Destination.Country,
                Destination.Sources,
                Destination.Playback,
                Destination.RecordingOptions,
                Destination.ExportBackup,
                Destination.ImportBackup,
                Destination.AddStation,
                Destination.StationForm(),
                Destination.StationForm("960e57c5-0601-11e8-ae97-52543be04c81"),
                Destination.EditStation("960e57c5-0601-11e8-ae97-52543be04c81"),
                Destination.Help,
                Destination.About,
                Destination.Licences,
                Destination.LicenceText("Apache-2.0"),
            )
    }
}

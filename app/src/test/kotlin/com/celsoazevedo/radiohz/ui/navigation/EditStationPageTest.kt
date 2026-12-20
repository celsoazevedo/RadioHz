package com.celsoazevedo.radiohz.ui.navigation

import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.testing.SampleData
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Where Edit station goes (docs/features/player.md, actions): a station the user added opens its
 * own form, one from radio-browser or the Icecast directory the Edit station page.
 */
class EditStationPageTest {
    private val station = SampleData.harbourJazz

    @Test
    fun aRadioBrowserStationOpensTheEditStationPage() {
        assertEquals(
            Destination.EditStation(station.id),
            editStationPage(station.copy(source = StationSource.RadioBrowser)),
        )
    }

    @Test
    fun anIcecastStationOpensTheEditStationPage() {
        assertEquals(
            Destination.EditStation(station.id),
            editStationPage(station.copy(source = StationSource.Icecast)),
        )
    }

    @Test
    fun aStationTheUserAddedOpensItsForm() {
        assertEquals(
            Destination.StationForm(station.id),
            editStationPage(station.copy(source = StationSource.Own)),
        )
    }
}

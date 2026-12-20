package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.model.EditedStation
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.model.StationEdit
import com.celsoazevedo.radiohz.data.model.StationSource
import com.celsoazevedo.radiohz.testing.SampleData
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * What the edit page and Station details rely on from a [StationEditRepository]: the KDoc of the
 * interface and docs/data.md, station edits. Written once, run against the fake and the real
 * repository (docs/testing.md, contract tests). Each test starts with no station stored.
 */
abstract class StationEditRepositoryContract {
    protected abstract val repository: StationEditRepository

    /** Stores [stations] as rows the app knows, as their sources have them. */
    protected abstract suspend fun givenStored(vararg stations: Station)

    private val station =
        SampleData.harbourJazz.copy(
            homepage = "https://harbour.example/",
            favicon = "https://harbour.example/logo.png",
        )

    @Test
    fun aStationNotEditedIsAsItsSourceHasItAndOneNotStoredIsNull() = runTest {
        givenStored(station)

        assertEquals(EditedStation(station, null), repository.station(station.id).first())
        assertEquals(station, repository.station(station.id).first()?.shown)
        assertNull(repository.station(SampleData.meadowTalk.id).first())
    }

    @Test
    fun eachFieldEditedShowsInPlaceOfTheSources() = runTest {
        givenStored(station)

        repository.save(station.id, "  Harbour   ", "https://LOGO.example/a.png", "")

        val edited = repository.station(station.id).first()
        assertEquals(
            StationEdit(station.id, "Harbour", "https://logo.example/a.png", ""),
            edited?.edit,
        )
        assertEquals(station, edited?.original)
        assertEquals(
            station.copy(name = "Harbour", favicon = "https://logo.example/a.png", homepage = ""),
            edited?.shown,
        )
    }

    /**
     * A field that is the source's value, an empty name and an empty logo are kept as the source
     * has them; with all three so, the station has no edit.
     */
    @Test
    fun whatTheSourceHasTheSameIsNoEdit() = runTest {
        givenStored(station)
        repository.save(station.id, "Harbour", "", "https://mine.example/")

        repository.save(station.id, "", " ", "https://mine.example/")
        assertEquals(
            StationEdit(station.id, homepage = "https://mine.example/"),
            repository.station(station.id).first()?.edit,
        )

        repository.save(station.id, station.name, station.favicon, "https://harbour.example")
        assertNull(repository.station(station.id).first()?.edit)
    }

    /** A logo from the phone is kept as the name the logo store gave it. */
    @Test
    fun aLogoFromThePhoneIsKeptByItsName() = runTest {
        givenStored(station)

        repository.save(station.id, "", OWN_LOGO, "https://harbour.example/")

        assertEquals(
            StationEdit(station.id, favicon = OWN_LOGO),
            repository.station(station.id).first()?.edit,
        )
    }

    @Test
    fun resetRemovesEveryEditAndRestorePutsItBack() = runTest {
        givenStored(station)
        repository.save(station.id, "Harbour", "", "")
        val edit = repository.station(station.id).first()?.edit

        val removed = repository.reset(station.id)

        assertEquals(edit, removed)
        assertNull(repository.station(station.id).first()?.edit)
        assertNull(repository.reset(station.id))
        repository.restore(checkNotNull(removed))
        assertEquals(edit, repository.station(station.id).first()?.edit)
    }

    /** A station the user added changes in its own form; one not stored has nothing to edit. */
    @Test
    fun aStationTheUserAddedOrNotStoredIsNeverEdited() = runTest {
        val own = station.copy(source = StationSource.Own)
        givenStored(own)

        repository.save(own.id, "Mine", "", "")
        repository.restore(StationEdit(own.id, name = "Mine"))
        repository.save(SampleData.meadowTalk.id, "Mine", "", "")
        repository.restore(StationEdit(SampleData.meadowTalk.id, name = "Mine"))

        assertNull(repository.station(own.id).first()?.edit)
        assertNull(repository.station(SampleData.meadowTalk.id).first())
    }

    /** An Icecast copy is edited as radio-browser's stations are. */
    @Test
    fun anIcecastCopyIsEdited() = runTest {
        val copy = station.copy(source = StationSource.Icecast, favicon = "", homepage = "")
        givenStored(copy)

        repository.save(copy.id, "Owl", "", "https://owl.example/")

        assertEquals(
            StationEdit(copy.id, name = "Owl", homepage = "https://owl.example/"),
            repository.station(copy.id).first()?.edit,
        )
    }

    private companion object {
        val OWN_LOGO = "own-logo:" + "b".repeat(64)
    }
}

package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.model.Country
import com.celsoazevedo.radiohz.data.model.CountryChoice
import com.celsoazevedo.radiohz.data.model.FavouritesSort
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.data.model.Settings
import com.celsoazevedo.radiohz.data.model.Theme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * What screens and the player rely on from a [SettingsRepository]: the KDoc of the interface and
 * docs/settings.md. Written once, run against the fake and the real repository (docs/testing.md,
 * contract tests). Each test starts from nothing stored.
 */
abstract class SettingsRepositoryContract {
    protected abstract val repository: SettingsRepository

    /** Makes [country] the SIM's, network's or phone's country, the one Automatic gives. */
    protected abstract fun givenPhoneCountry(country: Country?)

    @Test
    fun startsWithEveryDefault() = runTest {
        assertEquals(Settings(), repository.settings.first())
        assertEquals(emptySet<String>(), repository.pendingMessages.first())
        assertEquals(false, repository.debugLog.first())
    }

    @Test
    fun updatesApplyAndAddUp() = runTest {
        repository.update { it.copy(theme = Theme.Green, mode = Mode.Dark) }
        repository.update { it.copy(favouritesSort = FavouritesSort.Name) }

        assertEquals(
            Settings(theme = Theme.Green, mode = Mode.Dark, favouritesSort = FavouritesSort.Name),
            repository.settings.first { it.favouritesSort == FavouritesSort.Name },
        )
    }

    @Test
    fun aChosenCountryIsTheStationsCountry() = runTest {
        repository.update { it.copy(country = CountryChoice.Chosen(Country("PT"))) }

        assertEquals(Country("PT"), repository.stationsCountry.first { it == Country("PT") })
    }

    @Test
    fun automaticsCountryIsKnownWhileAnotherIsChosen() = runTest {
        givenPhoneCountry(Country("IE"))
        repository.update { it.copy(country = CountryChoice.Chosen(Country("PT"))) }
        repository.stationsCountry.first { it == Country("PT") }

        assertEquals(Country("IE"), repository.automaticCountry.first())
        givenPhoneCountry(null)
        assertNull(repository.automaticCountry.first())
    }

    @Test
    fun pendingMessagesChangeInOneWrite() = runTest {
        repository.updatePendingMessages { it + "low_space" + "recording_lost" }
        repository.updatePendingMessages { it - "low_space" }

        assertEquals(setOf("recording_lost"), repository.pendingMessages.first { it.size == 1 })
    }

    /** The debug log's switch goes on and off apart from the settings, which it leaves alone. */
    @Test
    fun theDebugLogSwitchesOnAndOff() = runTest {
        repository.update { it.copy(theme = Theme.Green) }

        repository.setDebugLog(true)
        assertEquals(true, repository.debugLog.first { it })
        repository.setDebugLog(false)
        assertEquals(false, repository.debugLog.first { !it })
        assertEquals(Settings(theme = Theme.Green), repository.settings.first())
    }
}
